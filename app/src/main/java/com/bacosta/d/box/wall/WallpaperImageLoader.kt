package com.bacosta.d.box.wall

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.bacosta.d.box.core.BoxAgents
import com.bacosta.d.box.core.BoxHttp
import java.io.File
import java.security.MessageDigest
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 壁纸列表用的图片加载器。
 *
 * box 里没有 Coil，这个工具需要同时显示缩略图网格和大图预览，
 * 所以自己维护一份「内存 LRU + 磁盘缓存 + 磁盘线程池」：
 *
 * - 内存缓存按字节算，缩略图和大图分开存，避免大图把缩略图挤掉；
 * - 磁盘缓存存原始字节，文件名是 URL 的 MD5，解码时再按目标尺寸采样，
 *   同一张图在网格和小图两种尺寸下只下一次。
 */
object WallpaperImageLoader {

    /** 缩略图内存缓存（约 24 MiB）。 */
    private val thumbMemory = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        // 按字节计；至少记 1，否则解码出 0 字节的图会被 LruCache 直接丢掉。
        override fun sizeOf(key: String, value: Bitmap): Int = maxOf(1, value.byteCount)
    }

    /** 大图内存缓存（约 48 MiB）。 */
    private val fullMemory = object : LruCache<String, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = maxOf(1, value.byteCount)
    }

    /** 磁盘缓存上限 64 MiB。 */
    private const val DISK_LIMIT = 64L * 1024 * 1024

    /** 磁盘缓存目录（app 私有目录，不占公共存储）。 */
    @Volatile
    private var cacheRoot: File? = null

    /** 初始化缓存目录，首次加载图片前调用一次即可。 */
    fun init(context: android.content.Context) {
        if (cacheRoot == null) {
            cacheRoot = File(context.applicationContext.cacheDir, "wallpaper-images").apply { mkdirs() }
        }
    }

    /**
     * 加载一张缩略图。
     *
     * @param urls 依次尝试的地址（第一个是站内代理，后面是备选）。
     * @param maxSide 目标最长边，采样用。
     */
    suspend fun thumbnail(urls: List<String>, maxSide: Int = 480): Bitmap? =
        load(urls, maxSide, thumbMemory, diskName = "t")

    /**
     * 预热：把一批缩略图先拉进内存/磁盘。
     *
     * 网格是一格一格出现的，每张图单独走一次网络要 1.5–3 秒，
     * 用户滚动时就会一直「看着灰块等」。进列表时先把首屏十几张并发拉下来，
     * 真正滚到那里时直接命中缓存。
     */
    suspend fun prefetch(urls: List<String>, maxSide: Int = 480) {
        val first = urls.firstOrNull { it.isNotBlank() } ?: return
        if (thumbMemory.get(first) != null) return
        runCatching { load(urls, maxSide, thumbMemory, diskName = "t") }
    }

    /** 加载一张大图。 */
    suspend fun full(urls: List<String>, maxSide: Int = 2048): Bitmap? =
        load(urls, maxSide, fullMemory, diskName = "f")

    private suspend fun load(
        urls: List<String>,
        maxSide: Int,
        memory: LruCache<String, Bitmap>,
        diskName: String,
    ): Bitmap? = withContext(Dispatchers.IO) {
        val first = urls.firstOrNull { it.isNotBlank() } ?: return@withContext null
        memory.get(first)?.let { return@withContext it }

        val bytes = fetchBytes(urls, diskName) ?: return@withContext null
        val bitmap = decodeScaled(bytes, maxSide) ?: return@withContext null
        memory.put(first, bitmap)
        bitmap
    }

    /** 依次尝试各地址拉取字节。 */
    private fun fetchBytes(urls: List<String>, diskName: String): ByteArray? {
        for (url in urls) {
            if (url.isBlank()) continue
            runCatching { readThrough(url, diskName) }.getOrNull()?.let { return it }
        }
        return null
    }

    /** 走磁盘缓存读取。 */
    private fun readThrough(url: String, diskName: String): ByteArray? {
        val key = hash(url)
        val file = File(cacheDir(), "$diskName-$key")
        if (file.exists() && file.length() > 0) {
            return file.readBytes()
        }
        val bytes = download(url) ?: return null
        runCatching {
            file.writeBytes(bytes)
            synchronized(diskLock) {
                if (diskTotalBytes >= 0) diskTotalBytes += bytes.size
            }
            trimDisk()
        }
        return bytes
    }

    /**
     * 直接下载。
     *
     * 走全局共享的 OkHttpClient：同一图床的缩略图与原图能复用同一条连接，
     * 不用每次重连。超时比普通接口宽（图更大）。
     */
    private fun download(url: String): ByteArray? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", BoxAgents.BOX)
            .header("Accept", "image/webp,image/jpeg,image/png,*/*")
            .build()
        return try {
            imageClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                response.body?.bytes()
            }
        } catch (e: Exception) {
            null
        }
    }

    /** 图片下载用的客户端：超时比接口宽，共享连接池。 */
    private val imageClient: OkHttpClient by lazy {
        BoxHttp.withTimeouts(connectMs = 12_000, readMs = 30_000)
    }

    /** 按目标尺寸采样解码。 */
    private fun decodeScaled(bytes: ByteArray, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxSide)
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    /** 计算采样倍数。 */
    private fun sampleSize(width: Int, height: Int, maxSide: Int): Int {
        var sample = 1
        var w = width
        var h = height
        while (w / 2 >= maxSide && h / 2 >= maxSide) {
            w /= 2
            h /= 2
            sample *= 2
        }
        return sample
    }

    /** 缓存目录。 */
    private fun cacheDir(): File {
        val dir = cacheRoot ?: File(System.getProperty("java.io.tmpdir"), "box-wp-cache")
        dir.mkdirs()
        return dir
    }

    /**
     * 清理超出上限的旧文件。
     *
     * 每写一张图都全量扫目录算总量是 O(n)，图多了以后每张图都要扫一遍。
     * 这里记一个上次统计的总量，写入后只累加增量；只有真的超了上限
     * 才重新全量扫一遍并按最旧优先删。
     */
    private fun trimDisk() {
        val dir = cacheDir()
        synchronized(diskLock) {
            if (diskTotalBytes < 0) {
                diskTotalBytes = dir.listFiles()?.sumOf { it.length() } ?: 0
            }
            if (diskTotalBytes <= DISK_LIMIT) return
            val files = dir.listFiles()?.sortedBy { it.lastModified() } ?: return
            var total = files.sumOf { it.length() }
            for (file in files) {
                if (total <= DISK_LIMIT) break
                total -= file.length()
                if (file.delete()) diskTotalBytes -= file.length()
            }
            diskTotalBytes = total
        }
    }

    /** 磁盘缓存目录的锁：写缓存与统计总量共用一把。 */
    private val diskLock = Any()

    /** 磁盘缓存当前总量；-1 表示还没统计过。 */
    private var diskTotalBytes = -1L

    /** URL 的稳定哈希，用作缓存文件名。 */
    private fun hash(url: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(url.toByteArray())
        // 自己拼十六进制：String.format("%02x") 每次都要建 Formatter，
        // 网格滚动时每张图都要算一次，开销明显。
        val out = CharArray(digest.size * 2)
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            out[i * 2] = HEX[v ushr 4]
            out[i * 2 + 1] = HEX[v and 0x0F]
        }
        return String(out)
    }

    private val HEX = "0123456789abcdef".toCharArray()
}
