package com.bacosta.d.box.core

import android.net.Uri
import android.webkit.MimeTypeMap

/**
 * 全 App 唯一的文件名 / MIME 规则。
 *
 * 以前有四份：`SystemDownload.sanitize`、`DownloadService.sanitizeFileName`、
 * `FileOpener.mimeOf`、`MediaStoreSink.mimeOf`，外加 `DownloadModels.fileNameFromUrl`
 * 与 `GitHub.fileNameFromUrl` 两个默认名不同的实现。落盘名和打开时用的 MIME
 * 不一致会让下载好的文件打不开，所以收成一处。
 */
object BoxFiles {

    const val FALLBACK_NAME = "download.bin"

    private val mimeOverrides = mapOf(
        "mkv" to "video/x-matroska",
        "webm" to "video/webm",
        "ts" to "video/mp2t",
        "flv" to "video/x-flv",
        "m4v" to "video/x-m4v",
        "flac" to "audio/flac",
        "m4a" to "audio/mp4",
        "ogg" to "audio/ogg",
        "opus" to "audio/ogg",
        "aac" to "audio/aac",
        "heic" to "image/heic",
        "apk" to "application/vnd.android.package-archive",
        "zip" to "application/zip",
        "7z" to "application/x-7z-compressed",
        "rar" to "application/vnd.rar",
        "pdf" to "application/pdf",
    )

    /** 文件名里不能出现的字符（路径分隔符与控制符）。 */
    private val ILLEGAL_NAME_CHARS = Regex("""[\\/:*?"<>|\r\n]""")

    /** 去掉路径与非法字符，截到 [maxLen]，空则回落 [fallback]。 */
    fun sanitizeName(raw: String, maxLen: Int = 180, fallback: String = FALLBACK_NAME): String =
        raw.substringAfterLast('/').substringAfterLast('\\')
            .replace(ILLEGAL_NAME_CHARS, "_")
            .trim().trim('.')
            .take(maxLen).ifBlank { fallback }

    /** 从 URL 尽力取文件名：去掉 query / fragment 并百分号解码最后一段。 */
    fun fileNameFromUrl(url: String, fallback: String = FALLBACK_NAME): String {
        val path = runCatching { Uri.parse(url).path }.getOrNull().orEmpty()
        val last = path.substringAfterLast('/').substringBefore('?').substringBefore('#')
        val decoded = runCatching { Uri.decode(last) }.getOrDefault(last).trim()
        return decoded.ifBlank { fallback }
    }

    /** 扩展名 → MIME；认不出给 octet-stream（调用方可据此转目录打开）。 */
    fun mimeOf(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext.isEmpty()) return "application/octet-stream"
        return mimeOverrides[ext]
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: "application/octet-stream"
    }

    /** 扩展名（小写，不带点），没有时为空串。 */
    fun extensionOf(fileName: String): String =
        fileName.substringAfterLast('.', "").lowercase()
}
