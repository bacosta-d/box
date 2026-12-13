package com.bacosta.d.box.podcast

/**
 * 播客工具的数据模型。
 *
 * 订阅以 RSS / Atom feed 的地址（origin）为唯一标识，和 podium 的做法一致：
 * Apple Podcasts 只用来「发现」节目并拿到 feedUrl，真正的剧集始终从 feed 解析，
 * 这样换设备、换发现渠道都不会丢订阅。
 */

/** Apple 发现结果 / 搜索结果的一个节目预览。 */
data class PodcastPreview(
    /** feed 地址；排行榜条目是 itunes-lookup:<id>，订阅前先 lookup 换成真地址。 */
    val fetchUrl: String,
    val title: String,
    val author: String,
    val imageUrl: String,
    val description: String,
    val link: String,
    val genre: String = "",
    val language: String = "",
) {
    val isLookupRef: Boolean get() = fetchUrl.startsWith(LOOKUP_PREFIX)

    companion object {
        const val LOOKUP_PREFIX = "itunes-lookup:"
    }
}

/** 一集节目。 */
data class PodcastEpisode(
    /** guid / id，订阅内唯一；缺失时回退到 enclosure url。 */
    val guid: String,
    val title: String,
    /** 音频直链（enclosure）。 */
    val enclosureUrl: String,
    val durationSec: Long = 0L,
    val pubDate: String = "",
    val description: String = "",
    val imageUrl: String = "",
    val mimeType: String = "",
    val fileSize: Long = 0L,
) {
    /** 播放/下载用的稳定 id：优先 guid，否则用直链。 */
    val uid: String get() = guid.ifBlank { enclosureUrl }
}

/** 一个订阅（feed 元数据 + 已解析的剧集 + 增量校验信息）。 */
data class PodcastFeed(
    /** feed 地址，订阅的唯一 id。 */
    val origin: String,
    val title: String,
    val author: String = "",
    val imageUrl: String = "",
    val description: String = "",
    val link: String = "",
    val language: String = "",
    val episodes: List<PodcastEpisode> = emptyList(),
    /** 上次拉取时间（毫秒），用于 UI 显示与刷新策略。 */
    val fetchedAt: Long = 0L,
    val eTag: String = "",
    val lastModified: String = "",
    /** 已听过的剧集 uid。 */
    val played: Set<String> = emptySet(),
    /** 每集的续播位置（uid -> 毫秒）。 */
    val positions: Map<String, Long> = emptyMap(),
) {
    /** 未播放的集数。 */
    val unplayedCount: Int get() = episodes.count { it.uid !in played }
}

/** Apple Podcasts 的国家/地区，搜索与排行榜都要带。 */
data class PodcastRegion(val code: String, val label: String)

/** feed 解析结果。 */
data class ParsedFeed(
    val title: String,
    val author: String,
    val imageUrl: String,
    val description: String,
    val link: String,
    val language: String,
    val episodes: List<PodcastEpisode>,
    val eTag: String = "",
    val lastModified: String = "",
)
