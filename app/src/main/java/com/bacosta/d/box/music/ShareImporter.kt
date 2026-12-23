package com.bacosta.d.box.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * 把分享链接解析出的「歌名 + 歌手」逐首拿到五个来源里匹配。
 *
 * 用户的要求是**不用完全匹配**：能搜到就进歌单，搜不到就忽略。
 * 所以这里不做精确校验，只做三件保证可用性的事：
 *
 * 1. 五个来源并发搜，取第一个有结果的（优先级见 [SOURCE_ORDER]）；
 * 2. 歌名归一化后要能对上——各平台标题会带 `(Live)` / `feat.` 之类后缀，
 *    完全对不上就说明搜到的是别的歌，宁可跳过（否则歌单里全是错的）；
 * 3. 并发度限到 [CONCURRENCY]：91 首 × 4 个来源 = 364 次请求，
 *    不限流会把对方接口打挂，也容易触发风控。
 */
object ShareImporter {

    /** 匹配顺序：网易云与 QQ 曲库最全，酷我次之，JOOX 覆盖港台但大陆歌少，汽水兜底。 */
    private val SOURCE_ORDER = listOf(
        MusicSource.NETEASE,
        MusicSource.QQ,
        MusicSource.KUWO,
        MusicSource.JOOX,
        MusicSource.QISHUI,
    )

    private const val CONCURRENCY = 4

    /** 一首歌的匹配结果。 */
    data class Matched(val track: MusicTrack)

    data class Result(
        val playlistName: String,
        val platform: String,
        val matched: List<MusicTrack>,
        val skipped: Int,
    )

    /**
     * @param onProgress 已完成的条数 / 总条数（给界面做进度文案）
     */
    suspend fun import(
        parsed: SharePlaylistParser.Parsed,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): Result = withContext(Dispatchers.IO) {
        val total = parsed.items.size
        val gate = Semaphore(CONCURRENCY)
        var done = 0
        val results = coroutineScope {
            parsed.items.mapIndexed { index, item ->
                async {
                    gate.withPermit {
                        val track = match(item)
                        synchronized(this@ShareImporter) {
                            done++
                            onProgress(done, total)
                        }
                        track
                    }
                }
            }.map { it.await() }
        }
        Result(
            playlistName = parsed.name,
            platform = parsed.platform,
            matched = results.filterNotNull(),
            skipped = results.count { it == null },
        )
    }

    /** 按优先级在五个来源里搜，返回第一首「歌名对得上」的；都搜不到返回 null。 */
    private suspend fun match(item: SharePlaylistParser.Item): MusicTrack? {
        val wanted = normalize(item.title)
        if (wanted.isBlank()) return null
        // 搜索用「歌名 + 第一位歌手」：多歌手全带上会把结果收得太窄
        val keyword = listOf(item.title, item.artist.split(' ').firstOrNull().orEmpty())
            .filter { it.isNotBlank() }
            .joinToString(" ")
        for (source in SOURCE_ORDER) {
            val list = runCatching { MusicApi.search(keyword, setOf(source)) }.getOrDefault(emptyList())
            val hit = list.firstOrNull { normalize(it.title) == wanted }
                ?: list.firstOrNull { normalize(it.title).contains(wanted) && wanted.length >= 3 }
                ?: continue
            return hit
        }
        return null
    }

    /**
     * 标题归一化：去掉括注、feat. 之类后缀与全部标点空白，只留中英文数字。
     *
     * 各平台对同一首歌的写法差异很大（`晴天 (Live)` / `晴天(Live版)` /
     * `晴天 feat. XX`），不归一化会把大量本该匹配上的歌判成对不上。
     */
    private val BRACKET = Regex("""[（(【\[][^）)】\]]*[）)】\]]""")
    private val NOISE = Regex("""(?i)\b(feat|ft|with|remix|live|version|ver|ost|explicit)\b""")
    private val NON_WORD = Regex("""[^\p{L}\p{N}]""")

    internal fun normalize(title: String): String =
        title.lowercase()
            .replace(BRACKET, " ")
            .replace(NOISE, " ")
            .replace(NON_WORD, "")
            .trim()
}
