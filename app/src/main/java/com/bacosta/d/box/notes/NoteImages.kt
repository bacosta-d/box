package com.bacosta.d.box.notes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.util.UUID

/**
 * 笔记里插入的图片：复制到 App 私有目录 `files/note-images/` 保存，
 * markdown 中用绝对路径引用，避免系统选择器给的临时 URI 过期后图片失效。
 */
object NoteImages {
    private const val DIR = "note-images"
    private const val MAX_SIDE = 1024
    private const val MAX_BYTES = 4 * 1024 * 1024

    private fun dir(context: Context): File =
        File(context.applicationContext.filesDir, DIR).apply { mkdirs() }

    /** 把系统选择器返回的图片复制进私有目录，返回可在 markdown 中引用的绝对路径。 */
    fun import(context: Context, uri: Uri): String? {
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }.getOrNull() ?: return null
        if (bytes.isEmpty()) return null
        val ext = when {
            bytes.size > 8 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() -> "png"
            bytes.size > 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "jpg"
            bytes.size > 2 && bytes[0] == 0x47.toByte() && bytes[1] == 0x49.toByte() -> "gif"
            bytes.size > 8 && bytes[0] == 0x52.toByte() && bytes[1] == 0x49.toByte() -> "webp"
            else -> "img"
        }
        val file = File(dir(context), UUID.randomUUID().toString() + "." + ext)
        return runCatching {
            file.writeBytes(bytes)
            file.absolutePath
        }.getOrNull()
    }

    /** 把 markdown 里的图片地址解析成文件；不支持的远程地址返回 null。 */
    fun pathToFile(path: String): File? {
        val p = path.trim().removeSurrounding("<", ">")
        return when {
            p.startsWith("file://") -> Uri.parse(p).path?.let { File(it) }
            p.startsWith("/") -> File(p)
            else -> null
        }
    }

    /** 按最长边采样解码本地图片，避免大图撑爆内存。 */
    fun decode(path: String): Bitmap? {
        val file = pathToFile(path) ?: return null
        if (!file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        var longest = maxOf(bounds.outWidth, bounds.outHeight)
        while (longest / 2 >= MAX_SIDE) {
            longest /= 2
            sample *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val bitmap = runCatching { BitmapFactory.decodeFile(file.absolutePath, options) }.getOrNull()
            ?: return null
        return if (bitmap.byteCount <= MAX_BYTES) bitmap else null
    }
}
