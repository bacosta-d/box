package com.bacosta.d.box.notes

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import com.bacosta.d.box.core.BoxPaths
import java.io.File
import java.util.UUID

/**
 * 笔记的存储目录与图片处理。
 *
 * 笔记以 `.md` 文件保存到公共目录 `/sdcard/Download/box/notes/`（跟随设置里的输出根目录），
 * 图片保存到 `notes/images/`，markdown 里用相对路径 `images/xxx.jpg` 引用，方便整目录拷走。
 * 没有「所有文件访问权限」时退回 App 私有目录 `files/notes/`，保证功能不断；
 * 之前版本留在私有 `files/note-images/` 的绝对路径图片仍然兼容。
 */
object NoteImages {
    private const val MAX_SIDE = 1024
    private const val MAX_BYTES = 4 * 1024 * 1024

    /** 是否已具备写入公共笔记目录的权限（Android 11+ 需要所有文件访问）。 */
    fun hasPublicAccess(context: Context): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Environment.isExternalStorageManager()
            } else {
                context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                    PackageManager.PERMISSION_GRANTED
            }
        } catch (_: Throwable) {
            false
        }
    }

    /** 公共目录的规范路径（用于界面提示）。 */
    fun publicNotesPath(context: Context): String = BoxPaths.sub(context, "notes")

    /** 当前生效的笔记根目录：有权限用公共目录，否则退回私有目录。 */
    fun baseDir(context: Context): File {
        if (hasPublicAccess(context)) {
            val pub = runCatching {
                BoxPaths.ensureDir(BoxPaths.sub(context, "notes"))
            }.getOrNull()
            if (pub != null) return pub
        }
        return File(context.applicationContext.filesDir, "notes").apply { mkdirs() }
    }

    fun imagesDir(context: Context): File {
        val dir = File(baseDir(context), "images")
        return if (dir.isDirectory) dir else runCatching { dir.mkdirs() }.let { dir }
    }

    /**
     * 把系统选择器返回的图片复制进笔记目录，返回可在 markdown 中引用的路径。
     *
     * 在笔记目录内时返回相对路径 `images/<uuid>.<ext>`；退回私有目录时也保持同样布局，
     * 这样预览与以后迁移都能按同一个规则解析。
     */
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
        val name = UUID.randomUUID().toString() + "." + ext
        val file = File(imagesDir(context), name)
        return runCatching {
            file.writeBytes(bytes)
            "images/$name"
        }.getOrNull()
    }

    /** 把 markdown 里的图片地址解析成文件：支持绝对路径、file:// 与相对笔记目录的路径。 */
    fun resolve(context: Context, path: String): File? {
        val p = path.trim().removeSurrounding("<", ">")
        if (p.isEmpty() || p.startsWith("http://", true) || p.startsWith("https://", true)) return null
        val direct = when {
            p.startsWith("file://") -> Uri.parse(p).path?.let { File(it) }
            p.startsWith("/") -> File(p)
            else -> null
        }
        if (direct != null) return direct
        // 相对路径：优先笔记目录，其次私有目录（无权限时的回退位置）
        val candidates = listOf(
            File(baseDir(context), p),
            File(context.applicationContext.filesDir, "notes/$p"),
        )
        return candidates.firstOrNull { it.isFile } ?: candidates.first()
    }

    /** 按最长边采样解码本地图片，避免大图撑爆内存。 */
    fun decode(context: Context, path: String): Bitmap? {
        val file = resolve(context, path) ?: return null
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
