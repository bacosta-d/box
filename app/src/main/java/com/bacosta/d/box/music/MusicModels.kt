package com.bacosta.d.box.music

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

/**
 * 音乐工具的数据模型。
 *
 * 来源：CharlesPikachu/musicsquare（单页 Web 站）。上游把四个平台（网易云 / QQ /
 * 酷我 / JOOX）的搜索与详情都写在 index.html 里，这里按同样的接口与字段搬成 Kotlin，
 * 另外补了免登录可播的汽水音乐（QISHUI）。
 * 播放与下载改走 box 自己的 ExoPlayer 与下载器。
 */
enum class MusicSource(val id: String, val label: String) {
    NETEASE("netease", "网易云"),
    QQ("qq", "QQ 音乐"),
    KUWO("kuwo", "酷我"),
    JOOX("joox", "JOOX"),
    QISHUI("qishui", "汽水音乐");

    companion object {
        fun of(id: String?): MusicSource? = entries.firstOrNull { it.id == id }
    }
}

/** 播放模式：与上游 playMode 的 list / single / shuffle 一一对应。 */
enum class PlayMode(val label: String) {
    LIST("列表循环"),
    SINGLE("单曲循环"),
    SHUFFLE("随机播放"),
}

/**
 * 一首歌。
 *
 * [keyword] 与 [index] 是酷我 / JOOX 详情接口要用的「搜索关键词 + 结果序号」：
 * 它们的详情接口不给 songId，只给序号，所以搜索时必须原样记下来。
 *
 * [audioUrl] / [lrc] 不进歌单持久化（上游 serializeTrack 同样把它们置空）——
 * 直链带签名会过期，下次播放重新解析。
 */
data class MusicTrack(
    val uid: String,
    val source: MusicSource,
    val songId: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val cover: String? = null,
    val durationSec: Long = 0L,
    val keyword: String = "",
    val index: Int = 0,
    val audioUrl: String? = null,
    val lrc: String? = null,
    val quality: String? = null,
    val pageUrl: String? = null,
    val badge: String? = null,
    val loaded: Boolean = false,
) {
    val displayTitle: String get() = title.ifBlank { "未知歌曲" }
    val displayArtist: String get() = artist.ifBlank { "未知歌手" }
}

/**
 * 交给播放器的媒体项。
 *
 * ★ **必须显式给 MIME**：直链是 `http://.../Q00000.flac?guid=...&vkey=...` 这种
 * 带长 query 的地址，ExoPlayer 光靠 URL 猜容器会把 FLAC 误判成别的格式，
 * 报 `ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED`（实测 QQ 的 PQ/FLAC 档必现）。
 * 按直链路径里的扩展名写死 MIME，让它直接选对应的 extractor。
 */
private fun audioMime(url: String?): String? {
    if (url.isNullOrBlank()) return null
    val lower = url.lowercase()
    // 汽水直链 /video/tos/.../?...&mime_type=audio_mp4 没有扩展名，靠 URL 标记 MIME
    if (lower.contains("mime_type=audio_mp4") || lower.contains("mime_type=audio_m4a")) return "audio/mp4"
    if (lower.contains("mime_type=audio_mp3")) return "audio/mpeg"
    val path = url.substringBefore('?').substringBefore('#').lowercase()
    return when {
        path.endsWith(".flac") -> "audio/flac"
        path.endsWith(".m4a") || path.endsWith(".mp4") -> "audio/mp4"
        path.endsWith(".mp3") -> "audio/mpeg"
        path.endsWith(".ogg") -> "audio/ogg"
        path.endsWith(".opus") -> "audio/opus"
        // ★ ADTS AAC 的 MIME 必须是 audio/mp4a-latm：Media3 的 MimeTypes 里没有
        // audio/aac，写成 audio/aac 会被当成不支持的容器，播放时报
        // ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED（酷我标准档的 .aac 直链实测必现）。
        path.endsWith(".aac") -> "audio/mp4a-latm"
        path.endsWith(".wav") -> "audio/wav"
        path.endsWith(".webm") -> "audio/webm"
        else -> null
    }
}

/** 交给播放器的媒体项：没解析出直链时只有 mediaId，轮到它时再补。 */
fun MusicTrack.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(uid)
    .setUri(audioUrl)
    .setMimeType(audioMime(audioUrl))
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(displayTitle)
            .setArtist(displayArtist)
            .setAlbumTitle(album.ifBlank { null })
            .setArtworkUri(cover?.takeIf { it.isNotBlank() }?.let { android.net.Uri.parse(it) })
            .build(),
    )
    .build()

/** 一行 LRC 歌词。 */
data class LrcLine(val time: Double, val text: String)

/** 上游 parseLRC 的等价实现：`[mm:ss.SSS]文本`，只取每行第一个时间标签。 */
private val LRC_TAG = Regex("""\[(\d{1,2}):(\d{1,2})(?:\.(\d{1,3}))?]""")

fun parseLrc(text: String?): List<LrcLine> {
    if (text.isNullOrBlank()) return emptyList()
    val out = mutableListOf<LrcLine>()
    text.split('\n').forEach { raw ->
        val line = raw.trim()
        val match = LRC_TAG.find(line) ?: return@forEach
        val min = match.groupValues[1].toIntOrNull() ?: 0
        val sec = match.groupValues[2].toIntOrNull() ?: 0
        val ms = match.groupValues[3].padEnd(3, '0').toIntOrNull() ?: 0
        val body = line.replaceFirst(LRC_TAG, "").trim()
        if (body.isNotEmpty()) out += LrcLine(min * 60 + sec + ms / 1000.0, body)
    }
    return out.sortedBy { it.time }
}
