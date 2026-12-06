package com.bacosta.d.box.wall

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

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
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    /** 大图内存缓存（约 48 MiB）。 */
    private val fullMemory = object : LruCache<String, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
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
            trimDisk()
        }
        return bytes
    }

    /** 直接下载。 */
    private fun download(url: String): ByteArray? {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", com.bacosta.d.box.core.BoxAgents.BOX)
            setRequestProperty("Accept", "image/webp,image/jpeg,image/png,*/*")
        }
        return try {
            val code = connection.responseCode
            if (code !in 200..299) return null
            connection.inputStream.use { it.readBytes() }
        } catch (e: Exception) {
            null
        } finally {
            connection.disconnect()
        }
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

    /** 清理超出上限的旧文件。 */
    private fun trimDisk() {
        val dir = cacheDir()
        val files = dir.listFiles()?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (file in files) {
            if (total <= DISK_LIMIT) break
            total -= file.length()
            file.delete()
        }
    }

    /** URL 的稳定哈希，用作缓存文件名。 */
    private fun hash(url: String): String {
        val digest = java.security.MessageDigest.getInstance("MD5").digest(url.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }
}
