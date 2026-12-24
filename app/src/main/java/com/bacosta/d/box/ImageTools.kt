package com.bacosta.d.box

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.bacosta.d.box.core.BoxPaths
import com.bacosta.d.box.core.BoxShell
import com.bacosta.d.box.ui.MediaIndexer
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * 美化类工具（截图套壳 / 取色 / 调色板）共用的图片读写。
 *
 * 落盘口径与玻璃 Dock 一致：优先 root 写进设置里的统一输出目录并通知相册，
 * root 不可用时退回系统相册（Pictures/自用工具箱）。
 */
internal fun decodeOrientedBitmap(context: Context, uri: Uri, maxDim: Int = 3200): Bitmap? =
    runCatching {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return@runCatching null
        var sample = 1
        while (w / sample > maxDim || h / sample > maxDim) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: return@runCatching null
        val orientation = runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                android.media.ExifInterface(stream).getAttributeInt(
                    android.media.ExifInterface.TAG_ORIENTATION,
                    android.media.ExifInterface.ORIENTATION_NORMAL,
                )
            }
        }.getOrNull() ?: android.media.ExifInterface.ORIENTATION_NORMAL
        when (orientation) {
            android.media.ExifInterface.ORIENTATION_ROTATE_90 -> rotateBitmap(bitmap, 90f)
            android.media.ExifInterface.ORIENTATION_ROTATE_180 -> rotateBitmap(bitmap, 180f)
            android.media.ExifInterface.ORIENTATION_ROTATE_270 -> rotateBitmap(bitmap, 270f)
            else -> bitmap
        }
    }.getOrNull()

private fun rotateBitmap(src: Bitmap, degrees: Float): Bitmap {
    val matrix = Matrix().apply { postRotate(degrees) }
    return Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
}

/** 可分离盒式模糊，跑两遍逼近高斯；只用于缩小后的背景图。 */
internal fun boxBlurBitmap(src: Bitmap, radius: Int): Bitmap {
    val w = src.width
    val h = src.height
    if (radius < 1 || w < 3 || h < 3) return src
    val r = min(radius, min(w, h) / 2).coerceAtLeast(1)
    val pixels = IntArray(w * h)
    src.getPixels(pixels, 0, w, 0, 0, w, h)
    val temp = IntArray(w * h)
    repeat(2) {
        blurPass(pixels, temp, w, h, r, true)
        blurPass(temp, pixels, w, h, r, false)
    }
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    out.setPixels(pixels, 0, w, 0, 0, w, h)
    return out
}

private fun blurPass(
    src: IntArray,
    dst: IntArray,
    w: Int,
    h: Int,
    radius: Int,
    horizontal: Boolean,
) {
    val len = if (horizontal) w else h
    val lines = if (horizontal) h else w
    val count = radius * 2 + 1
    for (line in 0 until lines) {
        var a = 0
        var r = 0
        var g = 0
        var b = 0
        for (i in -radius..radius) {
            val idx = i.coerceIn(0, len - 1)
            val px = if (horizontal) src[line * w + idx] else src[idx * w + line]
            a += (px ushr 24) and 0xFF
            r += (px shr 16) and 0xFF
            g += (px shr 8) and 0xFF
            b += px and 0xFF
        }
        for (i in 0 until len) {
            val px = ((a / count) shl 24) or ((r / count) shl 16) or ((g / count) shl 8) or (b / count)
            if (horizontal) dst[line * w + i] = px else dst[i * w + line] = px
            val outIdx = (i - radius).coerceIn(0, len - 1)
            val inIdx = (i + radius + 1).coerceIn(0, len - 1)
            val outPx = if (horizontal) src[line * w + outIdx] else src[outIdx * w + line]
            val inPx = if (horizontal) src[line * w + inIdx] else src[inIdx * w + line]
            a += ((inPx ushr 24) and 0xFF) - ((outPx ushr 24) and 0xFF)
            r += ((inPx shr 16) and 0xFF) - ((outPx shr 16) and 0xFF)
            g += ((inPx shr 8) and 0xFF) - ((outPx shr 8) and 0xFF)
            b += (inPx and 0xFF) - (outPx and 0xFF)
        }
    }
}

/**
 * 保存图片到统一输出目录，返回给提示用的展示路径（/sdcard/...）。
 */
internal fun saveBitmapImage(
    context: Context,
    bitmap: Bitmap,
    destDir: String,
    prefix: String,
    format: Bitmap.CompressFormat = Bitmap.CompressFormat.PNG,
): String {
    val ext = if (format == Bitmap.CompressFormat.JPEG) "jpg" else "png"
    val mime = if (format == Bitmap.CompressFormat.JPEG) "image/jpeg" else "image/png"
    val name = "${prefix}_${bitmap.width}x${bitmap.height}_${System.currentTimeMillis()}.$ext"
    val dir = destDir.trim().trimEnd('/').ifBlank { BoxPaths.sub(context, prefix) }
    val tmp = File(context.cacheDir, name)
    val written = runCatching {
        tmp.outputStream().use { bitmap.compress(format, 100, it) }
    }.isSuccess
    if (written) {
        val target = "$dir/$name"
        val out = Root.exec(
            "mkdir -p ${BoxShell.quote(dir)} && cp -f ${BoxShell.quote(tmp.absolutePath)} " +
                "${BoxShell.quote(target)} && chown 1023:1023 ${BoxShell.quote(target)} && " +
                "chmod 644 ${BoxShell.quote(target)} && echo OK",
            30_000,
        )
        tmp.delete()
        if (out.lineSequence().any { it.trim() == "OK" }) {
            MediaIndexer.scanImage(context, target)
            return BoxPaths.displayPath(target)
        }
    } else {
        tmp.delete()
    }
    if (Build.VERSION.SDK_INT >= 29) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/自用工具箱")
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("系统拒绝创建媒体条目")
        context.contentResolver.openOutputStream(uri)?.use {
            bitmap.compress(format, 100, it)
        } ?: error("无法写入相册")
        return "相册/自用工具箱/$name"
    }
    val albumDir = File(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
        "自用工具箱",
    )
    albumDir.mkdirs()
    val file = File(albumDir, name)
    file.outputStream().use { bitmap.compress(format, 100, it) }
    return BoxPaths.displayPath(file.absolutePath)
}
