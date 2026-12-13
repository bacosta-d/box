package com.bacosta.d.box.music

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxAgents
import com.bacosta.d.box.core.BoxHttp
import io.github.prism.ui.LocalPrismColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * 封面加载：内存 LRU + 磁盘缓存 + 共享 OkHttp 连接池。
 *
 * 磁盘缓存放在 App 私有 cache 目录，重启后不再重新下载封面；内存 LRU 命中最快。
 * 缓存的是按显示档位采样后的小图（列表 512 / 大封面 1024），不是原图，省空间。
 *
 * ★ **必须按显示尺寸采样解码**。网易云给的封面原图是 3000×3000（实测），
 * 直接原样解码是 36 MB 一张；一屏只要凑够几张，绘制时就会抛
 * `Canvas: trying to draw too large(351750016bytes) bitmap` 把整个 App 带走。
 * 所以分两档：列表小图缩到 [MAX_SIDE_LIST]，播放器大封面缩到 [MAX_SIDE_FULL]。
 */
internal object CoverCache {

    /** 列表封面的解码上限（像素）。列表封面最大 88dp ≈ 264px，2 倍余量足够清晰。 */
    private const val MAX_SIDE_LIST = 512

    /** 播放器大封面的解码上限（像素）。整屏宽约 1080px，放大到 1024 才不虚。 */
    private const val MAX_SIDE_FULL = 1024

    /** 单张封面解码后的内存上限；超过就不显示（用占位图标代替）。 */
    private const val MAX_BITMAP_BYTES = 4 * 1024 * 1024

    /** 内存缓存上限；大封面 1024² RGB_565 约 2 MB，8 MB 只够放三张大图。 */
    private const val MEMORY_LIMIT_BYTES = 24 * 1024 * 1024

    private val memory = object : LruCache<String, Bitmap>(MEMORY_LIMIT_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = maxOf(1, value.byteCount)
    }

    /** 磁盘缓存目录；由 MusicPlayer.init / 首次使用注入，避免到处传 Context。 */
    @Volatile
    private var diskDir: java.io.File? = null

    fun init(context: android.content.Context) {
        if (diskDir != null) return
        diskDir = java.io.File(context.applicationContext.cacheDir, "cover-cache").apply { mkdirs() }
    }

    /** URL + 档位 → 文件名（用 hashCode 的十六进制，避免非法字符）。 */
    private fun diskFile(key: String): java.io.File? =
        diskDir?.let { java.io.File(it, key.hashCode().toUInt().toString(16) + ".png") }

    private fun readDisk(key: String): Bitmap? {
        val f = diskFile(key)?.takeIf { it.exists() } ?: return null
        return runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
    }

    private fun writeDisk(key: String, bitmap: Bitmap) {
        val f = diskFile(key) ?: return
        runCatching {
            java.io.FileOutputStream(f).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        }
    }

    /**
     * 封面加载并发上限：歌单页一屏十几行、一次导入上百首，
     * 不限流会同时发几百个请求并同时解码，首屏直接卡死。
     */
    private val gate = Semaphore(4)

    /**
     * url 允许为空：列表里有大量没有封面的歌（酷我 / JOOX 常见），
     * 传进来就直接返回 null，绝不能把 null 递给 OkHttp 的 `url()`——
     * 那会抛 `IllegalArgumentException: Expected URL scheme 'http' or 'https'`。
     */
    suspend fun load(url: String?, full: Boolean): Bitmap? = withContext(Dispatchers.IO) {
        if (url.isNullOrBlank()) return@withContext null
        val target = url.trim()
        if (!target.startsWith("http://", true) && !target.startsWith("https://", true)) {
            return@withContext null
        }
        // 两档尺寸的缓存键分开：列表小图和大封面不能互相顶掉
        val key = if (full) "f:$target" else "s:$target"
        memory.get(key)?.let { return@withContext it }
        // 内存没命中查磁盘：重启后不用再下载
        readDisk(key)?.let { cached ->
            memory.put(key, cached)
            return@withContext cached
        }
        val request = Request.Builder()
            .url(target)
            .header("User-Agent", BoxAgents.CHROME_DESKTOP)
            .header("Referer", "https://music.163.com/")
            .build()
        val bytes = gate.withPermit {
            runCatching {
                BoxHttp.client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) null else response.body?.bytes()
                }
            }.getOrNull()
        } ?: return@withContext null
        // 解码也要限流：BitmapFactory 是 CPU 密集操作，并发解码同样会卡住主线程调度
        val bitmap = gate.withPermit {
            runCatching { decodeScaled(bytes, if (full) MAX_SIDE_FULL else MAX_SIDE_LIST) }
                .getOrNull()
        } ?: return@withContext null
        memory.put(key, bitmap)
        writeDisk(key, bitmap)
        bitmap
    }

    /**
     * 先只读边界算采样倍数，再真正解码。
     *
     * 按**最长边**采样：早期版本要求宽高同时够大才降一级，
     * 遇到 9377×100 这种长条图一条都降不下来，解码出来照样撑爆画布。
     */
    private fun decodeScaled(bytes: ByteArray, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxSide)
            // 封面不需要透明通道，省一半内存
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        // 兜底：采样后仍超出预算就丢弃，宁可显示占位图标也不能让整页崩掉
        return if (bitmap.byteCount <= MAX_BITMAP_BYTES) bitmap else null
    }

    private fun sampleSize(width: Int, height: Int, maxSide: Int): Int {
        var sample = 1
        var longest = maxOf(width, height)
        while (longest / 2 >= maxSide) {
            longest /= 2
            sample *= 2
        }
        return sample
    }
}

/**
 * 封面；没封面或加载失败时显示一个音符占位。
 *
 * [fill] 为 true 时铺满 [modifier] 给的范围（播放器的大封面卡用），
 * 否则按 [size] 画成固定大小的方形（列表行用）。
 */
@Composable
fun MusicCover(
    url: String?,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    corner: Dp = 10.dp,
    fill: Boolean = false,
) {
    val colors = LocalPrismColors.current
    var bitmap by remember(url, fill) { mutableStateOf<Bitmap?>(null) }

    // fill 也是 key：同一张图在列表里是小图、在播放器里是大图，档位变了要重取
    LaunchedEffect(url, fill) {
        // 不要在 lambda 里依赖外层可空变量的 smart cast，直接把可空值传进去，
        // 由 load 自己挡住（见 load 的注释）。
        bitmap = CoverCache.load(url, fill)
    }

    // fill 模式下尺寸完全由调用方的 modifier 决定，内部不再写死 size
    val boxModifier = if (fill) modifier else modifier.size(size)

    Box(
        boxModifier
            .clip(RoundedCornerShape(corner))
            .background(colors.onSurface.copy(alpha = 0.08f)),
        contentAlignment = Alignment.Center,
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = if (fill) Modifier.fillMaxSize() else Modifier.size(size),
            )
        } else {
            Icon(
                Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(if (fill) 48.dp else size * 0.45f),
            )
        }
    }
}
