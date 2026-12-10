package com.bacosta.d.box.wall

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.bacosta.d.box.ui.MediaIndexer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.bacosta.d.box.core.BoxAgents
import com.bacosta.d.box.core.BoxHttp
import java.io.File
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 壁纸的落盘与设为壁纸。
 *
 * 两条路：
 * - **下载原图**：把原图写到统一产物目录，登记进相册；
 * - **设为壁纸**：直接下载原图并解码，按屏幕尺寸裁剪后交给系统 [WallpaperManager]。
 */
object WallpaperActions {

    /** 单次解码的字节上限（32 MiB，ARGB_8888）。 */
    private const val MAX_DECODE_BYTES = 32L * 1024 * 1024

    /** 原图下载用的客户端：读超时放宽到 120 秒（大图慢），共享连接池。 */
    private val imageClient: OkHttpClient by lazy {
        BoxHttp.withTimeouts(connectMs = 15_000, readMs = 120_000)
    }

    /** 文件名里不能出现的字符。 */
    private val ILLEGAL_NAME_CHARS = Regex("[\\\\/:*?\"<>|]")

    /** 连续空白压成一个空格。 */
    private val WHITESPACE = Regex("\\s+")

    /** 下载原图到产物目录，返回文件路径。 */
    suspend fun downloadOriginal(
        context: Context,
        wallpaper: Wallpaper,
        onProgress: ((Long, Long) -> Unit)? = null,
    ): String = withContext(Dispatchers.IO) {
        val urls = buildList {
            WallpaperRepository.imageUrl(wallpaper, WallpaperRepository.Kind.ORIGINAL)
                .takeIf { it.isNotBlank() }?.let { add(it) }
            addAll(WallpaperRepository.fallbackUrls(wallpaper, WallpaperRepository.Kind.ORIGINAL))
        }
        val file = File(WallpaperGalleryOutput.dir(context), outputName(wallpaper))
        var lastReported = 0L
        val ok = downloadTo(urls, file) { written, total ->
            if (total > 0 && written - lastReported >= 256 * 1024) {
                lastReported = written
                onProgress?.invoke(written, total)
            }
        }
        if (!ok) throw IllegalStateException("下载失败")
        MediaIndexer.scanImage(context, file.absolutePath)
        file.absolutePath
    }

    /**
     * 下载原图并设为壁纸。
     *
     * 桌面壁纸与锁屏壁纸分开设置；系统对锁屏壁纸有单独权限，
     * 失败时只返回失败原因，不影响桌面壁纸。
     */
    suspend fun applyAsWallpaper(
        context: Context,
        wallpaper: Wallpaper,
        alsoLockScreen: Boolean = false,
        onProgress: ((Long, Long) -> Unit)? = null,
    ): String = withContext(Dispatchers.IO) {
        val urls = buildList {
            WallpaperRepository.imageUrl(wallpaper, WallpaperRepository.Kind.ORIGINAL)
                .takeIf { it.isNotBlank() }?.let { add(it) }
            addAll(WallpaperRepository.fallbackUrls(wallpaper, WallpaperRepository.Kind.ORIGINAL))
        }
        val cache = File(context.cacheDir, "wallpaper-apply.tmp")
        val ok = downloadTo(urls, cache, onProgress)
        if (!ok) {
            cache.delete()
            throw IllegalStateException("下载原图失败")
        }
        val bitmap = decodeForScreen(context, cache)
        if (bitmap == null) {
            cache.delete()
            throw IllegalStateException("原图解码失败")
        }
        val manager = WallpaperManager.getInstance(context)
        val applied = runCatching { manager.setBitmap(bitmap) }.isSuccess
        var lockApplied = false
        if (applied && alsoLockScreen) {
            lockApplied = runCatching { manager.setBitmap(bitmap, null, true) }.isSuccess
        }
        cache.delete()
        when {
            !applied -> throw IllegalStateException("系统拒绝了设壁纸")
            alsoLockScreen && !lockApplied -> "已设为桌面壁纸，锁屏壁纸设置失败"
            else -> "已设为壁纸"
        }
    }

    /** 保存当前预览图为本地图片（已登记相册）。 */
    suspend fun saveBitmap(context: Context, bitmap: Bitmap, baseName: String): String =
        withContext(Dispatchers.IO) {
            val file = File(WallpaperGalleryOutput.dir(context), "$baseName.png")
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            MediaIndexer.scanImage(context, file.absolutePath)
            file.absolutePath
        }

    /**
     * 把本地相册里的图片设为壁纸。
     *
     * 交给系统的 [WallpaperManager.setStream]：它自己完成解码、裁剪与缩放，
     * 比先解成 Bitmap 再 setBitmap 更省内存（8K 原图也不会 OOM）。
     */
    suspend fun applyLocalImage(context: Context, uri: android.net.Uri): String =
        withContext(Dispatchers.IO) {
            val stream = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("读不到这张图片")
            try {
                stream.use { WallpaperManager.getInstance(context).setStream(it) }
            } catch (e: Exception) {
                throw IllegalStateException("设壁纸失败：${e.message ?: "系统拒绝"}", e)
            }
            "已设为壁纸"
        }

    /**
     * 按屏幕尺寸解码，避免 8K 原图直接进内存。
     *
     * 目标边长取「屏幕长边」与「原图长边」里较小的那个，再按目标把采样倍数压到
     * 解码后不超过 [MAX_DECODE_BYTES]：4K/5K 原图（5120×2880）按原尺寸解是 59 MB，
     * 低内存机型会直接 OOM，所以这里必须按字节预算让步。
     */
    private fun decodeForScreen(context: Context, file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0) return null
        val screen = runCatching {
            val metrics = context.resources.displayMetrics
            maxOf(metrics.widthPixels, metrics.heightPixels)
        }.getOrDefault(1080)
        val target = minOf(maxOf(screen, 1080), 2560)
        var sample = 1
        var w = bounds.outWidth
        var h = bounds.outHeight
        while (w / 2 >= target && h / 2 >= target) {
            w /= 2
            h /= 2
            sample *= 2
        }
        // 字节预算：ARGB_8888 每像素 4 字节，超过上限就继续加倍采样。
        while (sample < 16 && w.toLong() * h * 4 > MAX_DECODE_BYTES) {
            w /= 2
            h /= 2
            sample *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeFile(file.absolutePath, options)
    }

    /** 下载到文件，逐个地址重试。 */
    private fun downloadTo(
        urls: List<String>,
        target: File,
        onProgress: ((Long, Long) -> Unit)? = null,
    ): Boolean {
        for (url in urls) {
            if (url.isBlank()) continue
            // 走共享的 OkHttpClient：原图有时几十 MB，和同图床的其它请求
            // 复用同一条连接，省掉重复握手。
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", BoxAgents.BOX)
                .build()
            try {
                imageClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use
                    val body = response.body ?: return@use
                    val total = body.contentLength()
                    body.byteStream().use { input ->
                        target.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var written = 0L
                            while (true) {
                                val read = input.read(buffer)
                                if (read <= 0) break
                                output.write(buffer, 0, read)
                                written += read
                                onProgress?.invoke(written, total)
                            }
                        }
                    }
                }
                return target.length() > 0
            } catch (e: Exception) {
                // 换下一个地址重试
            }
        }
        return false
    }

    /** 输出文件名：显示名 + 扩展名。 */
    private fun outputName(wallpaper: Wallpaper): String {
        val raw = wallpaper.displayName
            .replace(ILLEGAL_NAME_CHARS, "-")
            .replace(WHITESPACE, " ")
            .trim()
            .ifBlank { "wallpaper" }
        val extension = wallpaper.format.lowercase()
            .let { if (it == "jpeg") "jpg" else it }
            .ifBlank { "jpg" }
        return "$raw.$extension"
    }
}

/** 壁纸图库的产物目录。 */
object WallpaperGalleryOutput {

    /** 子目录名，跟 box 其它工具的产物分区一致。 */
    private const val SUB_DIR = "wallpaper-gallery"

    /** 产物目录（绝对路径，已创建）。 */
    fun dir(context: Context): String {
        val path = com.bacosta.d.box.core.BoxPaths.sub(context, SUB_DIR)
        com.bacosta.d.box.core.BoxPaths.ensureDir(path)
        return path
    }
}
