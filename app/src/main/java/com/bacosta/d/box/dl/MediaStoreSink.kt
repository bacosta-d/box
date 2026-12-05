package com.bacosta.d.box.dl

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import com.bacosta.d.box.core.BoxPaths
import java.io.File

/**
 * MediaStore sink：把下载写进公共集合（`Download/`、`Movies/`…），文件管理器可见。
 * 移植自 ADM-COUI 的 `MediaStoreSink.kt`，逻辑未改。
 */
class MediaStoreSink private constructor(
    private val context: Context,
    val uri: Uri,
    val displayPath: String,
    private val legacyTarget: File?,
    private val pfd: ParcelFileDescriptor?,
    private val isPending: Boolean,
) {
    fun openOutput(): ParcelFileDescriptor? = pfd

    /** 把临时文件落到最终位置。 */
    fun publish(tempFile: File) {
        val legacyTarget = this.legacyTarget
        if (legacyTarget != null) {
            legacyTarget.parentFile?.mkdirs()
            tempFile.copyTo(legacyTarget, overwrite = true)
            tempFile.delete()
            return
        }
        if (isPending) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            runCatching { context.contentResolver.update(uri, values, null, null) }
        }
    }

    fun abort() {
        pfd?.let { runCatching { it.close() } }
        val target = legacyTarget
        if (target != null) {
            runCatching { target.delete() }
        } else {
            runCatching { context.contentResolver.delete(uri, null, null) }
        }
    }

    companion object {
        /** 下载可落的公共集合，键是设置里的目录名。 */
        val PUBLIC_FOLDERS = listOf(
            "Download" to Environment.DIRECTORY_DOWNLOADS,
            "Movies" to Environment.DIRECTORY_MOVIES,
            "Music" to Environment.DIRECTORY_MUSIC,
            "Pictures" to Environment.DIRECTORY_PICTURES,
            "Documents" to Environment.DIRECTORY_DOCUMENTS,
        )

        fun isPublic(context: Context, path: String): Boolean =
            runCatching {
                val publicRoot = Environment.getExternalStoragePublicDirectory("").absolutePath
                path.startsWith(publicRoot) &&
                    !path.startsWith(context.getExternalFilesDir(null)?.absolutePath ?: "\u0000")
            }.getOrDefault(false)

        private fun collectionFor(directory: String): Uri =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                when (directory) {
                    Environment.DIRECTORY_DOWNLOADS -> MediaStore.Downloads.EXTERNAL_CONTENT_URI
                    else -> MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                }
            } else {
                MediaStore.Files.getContentUri("external")
            }

        private fun mimeOf(fileName: String): String {
            val ext = fileName.substringAfterLast('.', "").lowercase()
            return when (ext) {
                "mp4" -> "video/mp4"
                "mkv" -> "video/x-matroska"
                "webm" -> "video/webm"
                "mp3" -> "audio/mpeg"
                "flac" -> "audio/flac"
                "m4a" -> "audio/mp4"
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "pdf" -> "application/pdf"
                "zip" -> "application/zip"
                "apk" -> "application/vnd.android.package-archive"
                else -> "application/octet-stream"
            }
        }

        /** 删除此前写入的公共文件（连同 MediaStore 行）。 */
        fun deletePublic(context: Context, path: String): Boolean {
            val file = File(path)
            val parent = BoxPaths.canonicalize(file.parentFile?.absolutePath ?: return false)
            val relative = parent.removePrefix(BoxPaths.PUBLIC_PREFIX).trim('/') + "/"
            val collection = collectionFor(relative.substringBefore('/'))
            val selection = "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND " +
                "${MediaStore.MediaColumns.RELATIVE_PATH}=?"
            val deleted = runCatching {
                context.contentResolver.delete(collection, selection, arrayOf(file.name, relative))
            }.getOrDefault(0)
            val removed = runCatching { file.delete() }.getOrDefault(false)
            return deleted > 0 || removed
        }

        /**
         * 文件被挪了位置后，把 MediaStore 行也搬到新位置。
         *
         * 旧路径的行删掉，新路径重新建一行——文件管理器里看到的还是同一个文件，
         * 只是位置对了。
         *
         * 注意不能复用 [create]：它会 `openFileDescriptor(uri, "rwt")` 截断文件，
         * 把刚搬过来的内容清空。这里只登记行，不碰文件内容。
         */
        fun republish(context: Context, oldPath: String, newPath: String) {
            val oldFile = File(oldPath)
            val newFile = File(newPath)
            if (!newFile.exists()) return
            deletePublic(context, oldPath)

            val folderPath = BoxPaths.canonicalize(
                runCatching { newFile.parentFile?.canonicalPath }.getOrNull() ?: return,
            )
            val relative = folderPath.removePrefix(BoxPaths.PUBLIC_PREFIX).trim('/')
            if (relative.isBlank() || relative.startsWith("sdcard/") || relative.contains("..")) return
            val directory = relative.substringBefore('/')

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, newFile.name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(newFile.name))
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
                }
                runCatching {
                    context.contentResolver.insert(collectionFor(directory), values)
                }
            }
            // 再让系统扫一遍，保证图库 / 文件管理器立刻看到
            runCatching {
                android.media.MediaScannerConnection.scanFile(
                    context,
                    arrayOf(newFile.absolutePath),
                    null,
                    null,
                )
            }
            oldFile.delete()
        }

        /**
         * 在 [folderPath]（如 `/storage/emulated/0/Download/box/dl`）里为 [fileName]
         * 建条目；MediaStore 拒绝时返回 null，调用方回落到应用目录。
         */
        fun create(context: Context, folderPath: String, fileName: String): MediaStoreSink? {
            // canonical 化：MediaStore 的 RELATIVE_PATH 只认规范路径。
            // RELATIVE_PATH 只认 /storage/emulated/0 下的规范路径。
            val folder = runCatching { File(folderPath).canonicalFile }.getOrDefault(File(folderPath))
            val canonicalFolder = BoxPaths.canonicalize(folder.absolutePath)
            var relative = canonicalFolder.removePrefix(BoxPaths.PUBLIC_PREFIX).trim('/')
            if (relative.isBlank()) {
                relative = Environment.DIRECTORY_DOWNLOADS
            }
            // 规范化后仍不在公共存储里（防御）：不建 MediaStore 行，让调用方直写文件。
            if (relative.startsWith("sdcard/") || relative.contains("..")) {
                return null
            }
            val directory = relative.substringBefore('/')

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // 上一次（暂停 / 被杀）可能留下 pending 或已完成的同名行，先清掉。
                runCatching {
                    context.contentResolver.delete(
                        collectionFor(directory),
                        "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND " +
                            "${MediaStore.MediaColumns.RELATIVE_PATH}=?",
                        arrayOf(fileName, relative.trimEnd('/') + "/"),
                    )
                }
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(fileName))
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = runCatching {
                    context.contentResolver.insert(collectionFor(directory), values)
                }.getOrNull() ?: return null
                // "rwt" 截断复用的旧文件；"rw" 会留下同名旧文件的多余尾巴。
                val pfd = runCatching { context.contentResolver.openFileDescriptor(uri, "rwt") }
                    .getOrNull() ?: run {
                        runCatching { context.contentResolver.delete(uri, null, null) }
                        return null
                    }
                return MediaStoreSink(context, uri, relative, null, pfd, isPending = true)
            }

            // API 26–28：先写应用目录，再拷进公共目录。
            @Suppress("DEPRECATION")
            if (context.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                return null
            }
            val target = File(folder, fileName)
            return MediaStoreSink(context, Uri.fromFile(target), relative, target, null, false)
        }
    }
}
