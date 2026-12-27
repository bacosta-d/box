package com.bacosta.d.box.dl

import com.bacosta.d.box.core.BoxFiles
import com.bacosta.d.box.core.BoxFormat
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
    /** 仅应用更新等受信任任务使用；普通下载保持为空。 */
    val integrity: DownloadIntegrity? = null,
) {
    val progress: Float
        get() = if (sizeBytes <= 0L) 0f else (downloadedBytes.toFloat() / sizeBytes).coerceIn(0f, 1f)

    val remainingBytes: Long
        get() = max(0L, sizeBytes - downloadedBytes)

    val etaSeconds: Long?
        get() = if (status == DownloadStatus.Downloading && speedBps > 0L) remainingBytes / speedBps else null
}

/** 下载完成时执行的包完整性约束。 */
data class DownloadIntegrity(
    val sha256: String,
    val packageName: String = "",
    val versionName: String = "",
)

/** 体积文案（`273 MB`）；实现见 [BoxFormat.bytes]。 */
fun formatSize(bytes: Long): String = BoxFormat.bytes(bytes)

/** 速度文案（`1.2 MB/s`）；实现见 [BoxFormat.speed]。 */
fun formatSpeed(bytesPerSecond: Long): String = BoxFormat.speed(bytesPerSecond)

/** 时长文案（`03:21`）；实现见 [BoxFormat.duration]。 */
fun formatDuration(seconds: Long?): String = BoxFormat.duration(seconds)

/** 从 URL 尽力取文件名：实现见 [BoxFiles.fileNameFromUrl]。 */
fun fileNameFromUrl(url: String): String = BoxFiles.fileNameFromUrl(url)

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
