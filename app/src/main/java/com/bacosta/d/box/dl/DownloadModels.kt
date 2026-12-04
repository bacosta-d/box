package com.bacosta.d.box.dl

import java.util.Locale
import kotlin.math.max

/**
 * 下载任务的数据模型。移植自 ADM-COUI 的 `model/Downloads.kt`，
 * 新增 [DownloadItem.headers]：解析直链要带的每任务请求头（夸克 / UC 游客 Cookie、
 * 视频平台 Referer / UA），引擎在建连接时逐个带上。
 */
enum class FileKind(val label: String) {
    Video("视频"),
    Music("音乐"),
    Image("图片"),
    Document("文档"),
    Archive("压缩包"),
    Program("应用"),
    Other("其他"),
}

enum class DownloadStatus(val label: String) {
    Downloading("下载中"),
    Queued("排队中"),
    Stopped("已暂停"),
    Finished("已完成"),
    Error("失败"),
    Creating("创建文件"),
}

data class DownloadItem(
    val id: Long,
    val name: String,
    val url: String,
    val path: String,
    val sizeBytes: Long,
    val downloadedBytes: Long,
    val status: DownloadStatus,
    val kind: FileKind,
    val speedBps: Long = 0L,
    val addedAt: Long = System.currentTimeMillis(),
    val message: String? = null,
    /** 0..1 进度 of 每条连接，用于分段进度条。 */
    val slots: List<Float> = emptyList(),
    /** 本任务的请求头（Cookie / Referer / UA…），引擎会逐个 set 到连接上。 */
    val headers: Map<String, String> = emptyMap(),
    /** 本任务的下载线程数；0 = 跟随全局设置（设置 → 下载器）。 */
    val threads: Int = 0,
    /** 本任务的分片大小（字节）；0 = 跟随全局设置。 */
    val chunkBytes: Long = 0L,
) {
    val progress: Float
        get() = if (sizeBytes <= 0L) 0f else (downloadedBytes.toFloat() / sizeBytes).coerceIn(0f, 1f)

    val remainingBytes: Long
        get() = max(0L, sizeBytes - downloadedBytes)

    val etaSeconds: Long?
        get() = if (status == DownloadStatus.Downloading && speedBps > 0L) remainingBytes / speedBps else null
}

fun formatSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = -1
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    return if (value >= 100) {
        String.format(Locale.US, "%.0f %s", value, units[unit])
    } else {
        String.format(Locale.US, "%.1f %s", value, units[unit])
    }
}

fun formatSpeed(bytesPerSecond: Long): String =
    if (bytesPerSecond <= 0L) "0 KB/s" else "${formatSize(bytesPerSecond)}/s"

fun formatDuration(seconds: Long?): String {
    if (seconds == null) return "--:--"
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}

/** 从 URL 尽力取文件名：去 query/fragment 并百分号解码最后一段。 */
fun fileNameFromUrl(url: String): String {
    val path = runCatching { android.net.Uri.parse(url).path }.getOrNull().orEmpty()
    val last = path.substringAfterLast('/').substringBefore('?').substringBefore('#')
    val decoded = runCatching { android.net.Uri.decode(last) }.getOrDefault(last).trim()
    return decoded.ifBlank { "download.bin" }
}

fun kindForName(name: String): FileKind {
    val ext = name.substringAfterLast('.', "").lowercase()
    return when (ext) {
        "mp4", "mkv", "avi", "mov", "webm", "ts", "flv", "m4v" -> FileKind.Video
        "mp3", "flac", "wav", "m4a", "ogg", "aac", "opus" -> FileKind.Music
        "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic" -> FileKind.Image
        "zip", "rar", "7z", "tar", "gz", "bz2", "xz", "iso", "zst" -> FileKind.Archive
        "apk", "exe", "msi", "dmg", "deb", "rpm", "jar", "aab" -> FileKind.Program
        "pdf", "doc", "docx", "txt", "md", "xls", "xlsx", "ppt", "pptx", "csv" -> FileKind.Document
        else -> FileKind.Other
    }
}
