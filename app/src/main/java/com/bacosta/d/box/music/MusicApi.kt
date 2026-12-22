package com.bacosta.d.box.music

import com.bacosta.d.box.core.BoxAgents
import com.bacosta.d.box.core.BoxFormat
import com.bacosta.d.box.core.BoxHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * 四个平台的搜索与详情。
 *
 * 接口与字段按 CharlesPikachu/musicsquare 的 index.html 搬过来，
 * 但有两处与上游不同，都是实测后改的：
 *
 * 1. **网易云**：上游走 `api.qijieya.cn/meting`，该站的 search 现在恒返回 `[]`、
 *    type=url 也返回空（实测 2026-12）。改用网易云官方 web 接口
 *    （`music.163.com/api/search/get/web` + `song/detail` + `song/lyric`），
 *    播放地址用 `song/media/outer/url`（302 到 CDN，实测 206 可播）。
 * 2. **酷我**：上游固定 `br=1`（无损 flac），oiapi 给的 `kw-er.kuwo.cn` 直链实测 410 Gone。
 *    改用 `br=0`（ogg/aac/mp3 100k 档），实测 206 可播；歌词接口没有，返回空。
 *    另外**详情接口的 `n` 序号与搜索列表顺序对不上**（实测搜「周杰伦」列表首条是「晴天」，
 *    `n=1` 却返回「发如雪」；搜「夜曲」列表首条是原版，`n=1` 是「夜曲&周杰伦」合唱版）。
 *    直接照上游那样用搜索序号取详情会取到别的歌，所以改成用「歌名 + 歌手」重新查，
 *    并在候选里按 rid 匹配，匹配上才用（见 [kuwoDetails]）。
 * 3. **JOOX**：上游对每个候选直链先 HEAD 再 Range GET 探测可用性（11 个候选 × 2 次请求），
 *    慢且容易被 CDN 拒；这里直接按音质优先级取第一个可用的，不再逐个探测。
 */
object MusicApi {

    private const val JOOX_TOKEN = "f84ao9lMF_q7husBWRfgUw"
    private const val JOOX_BR = 4

    /** 每页条数；酷我 limit=4 实测会「歌曲搜索失败」，10 稳定。 */
    private const val PAGE_SIZE = 10

    /** 酷我详情按 rid 匹配时最多往后看几条。 */
    private const val KUWO_DETAIL_SCAN = 6

    /** 酷我搜索一次拉多少条（本地再分页）。 */
    private const val KUWO_FETCH = 30

    /** 换源兜底时，每个来源最多试几首候选（探测要发网络请求，不能无限试）。 */
    private const val FALLBACK_TRIES = 3

    private val client = BoxHttp.withTimeouts(connectMs = 10_000, readMs = 20_000)

    // 音质优先级（上游 pickBestPlayUrl / pickJooxPlayUrl 的顺序）
    private val QQ_QUALITY = listOf(
        Triple("song_play_url_sq", "SQ", "LOSSLESS"),
        Triple("song_play_url_pq", "PQ", "LOSSLESS"),
        Triple("song_play_url_accom", "ACCOM", "HQ"),
        Triple("song_play_url_hq", "HQ", "HQ"),
        Triple("song_play_url_standard", "STD", "STD"),
        Triple("song_play_url_fq", "FQ", "LOW"),
    )

    private val JOOX_QUALITY = listOf(
        "母带无损", "无损FLAC", "Hi-Res无损", "Atmos全景声",
        "OGG 320", "MP3 320", "AAC 192", "OGG 192", "MP3 128", "AAC 96", "AAC 48",
    )

    // ---------------------------------------------------------------- 榜单（发现页）

    /** 发现页「榜单」tab 的网易云官方榜：歌单号 → 名称。 */
    val charts = listOf(
        "3778678" to "热歌榜",
        "3779629" to "新歌榜",
        "19723756" to "飙升榜",
        "2884035" to "原创榜",
        "2250011882" to "抖音排行榜",
    )

    /**
     * 拉取一个网易云官方榜，转成统一的 [MusicTrack]。
     *
     * 榜单详情自带封面（album.picUrl）、歌手、专辑与时长，不用再走 song/detail 补封面；
     * 直链和歌词仍由 [ensureDetails] 在播放时按 songId 解析（neteaseDetails 只用 songId）。
     */
    suspend fun topChart(chartId: String, limit: Int = 200, force: Boolean = false): List<MusicTrack> =
        withContext(Dispatchers.IO) {
            if (!force) {
                runCatching { MusicCache.readCharts(chartId) }.getOrNull()?.let { raw ->
                    runCatching {
                        val array = JSONArray(raw)
                        (0 until array.length()).mapNotNull { i ->
                            array.optJSONObject(i)?.let(::chartTrackFromJson)
                        }
                    }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { cached ->
                        return@withContext cached.take(limit)
                    }
                }
            }
            val songs = getJson("https://music.163.com/api/playlist/detail?id=$chartId")
                ?.optJSONObject("result")?.optJSONArray("tracks") ?: return@withContext emptyList()
            val tracks = (0 until minOf(songs.length(), limit)).mapNotNull { i ->
                val song = songs.optJSONObject(i) ?: return@mapNotNull null
                val id = song.optLong("id", 0L)
                if (id == 0L) return@mapNotNull null
                val artists = song.optJSONArray("artists")
                val artist = (0 until (artists?.length() ?: 0))
                    .mapNotNull { k -> artists?.optJSONObject(k)?.optString("name") }
                    .filter { it.isNotBlank() }
                    .joinToString(" / ")
                val album = song.optJSONObject("album")
                MusicTrack(
                    uid = "netease-$id",
                    source = MusicSource.NETEASE,
                    songId = id.toString(),
                    title = song.optString("name"),
                    artist = artist,
                    album = album?.optString("name").orEmpty(),
                    cover = album?.optString("picUrl")?.takeIf { p -> p.isNotBlank() },
                    durationSec = song.optLong("duration", 0L) / 1000L,
                    index = i + 1,
                )
            }
            if (tracks.isNotEmpty()) {
                val array = JSONArray()
                tracks.forEach { array.put(trackToJson(it)) }
                MusicCache.writeCharts(chartId, array.toString())
            }
            tracks
        }

    // ---------------------------------------------------------------- 搜索

    /**
     * 并发搜四个来源，再按上游 getInterleavedSearchList 的方式交错合并
     * （网易云、QQ、酷我、JOOX 各出一条轮着排），而不是把某个平台的结果全堆在前面。
     */
    suspend fun search(keyword: String, sources: Set<MusicSource>): List<MusicTrack> =
        withContext(Dispatchers.IO) {
            val kw = keyword.trim()
            if (kw.isEmpty() || sources.isEmpty()) return@withContext emptyList()
            val grouped = coroutineScope {
                sources.associateWith { source ->
                    async { runCatching { searchSource(source, kw) }.getOrDefault(emptyList()) }
                }.mapValues { (_, deferred) -> deferred.await() }
            }
            interleave(grouped)
        }

    /** 加载更多：上游的做法是各来源把 limit 加大后重搜；这里改成按页取。 */
    suspend fun searchMore(keyword: String, sources: Set<MusicSource>, page: Int): List<MusicTrack> =
        withContext(Dispatchers.IO) {
            val kw = keyword.trim()
            if (kw.isEmpty() || sources.isEmpty()) return@withContext emptyList()
            val grouped = coroutineScope {
                sources.associateWith { source ->
                    async { runCatching { searchSource(source, kw, page) }.getOrDefault(emptyList()) }
                }.mapValues { (_, deferred) -> deferred.await() }
            }
            interleave(grouped)
        }

    private fun interleave(grouped: Map<MusicSource, List<MusicTrack>>): List<MusicTrack> {
        val order = MusicSource.entries
        val next = order.associateWith { 0 }.toMutableMap()
        val out = mutableListOf<MusicTrack>()
        var added = true
        while (added) {
            added = false
            order.forEach { source ->
                val list = grouped[source].orEmpty()
                val i = next[source] ?: 0
                if (i < list.size) {
                    out += list[i]
                    next[source] = i + 1
                    added = true
                }
            }
        }
        return out
    }

    private suspend fun searchSource(source: MusicSource, keyword: String, page: Int = 1): List<MusicTrack> =
        when (source) {
            MusicSource.NETEASE -> searchNetease(keyword, page)
            MusicSource.QQ -> searchQQ(keyword, page)
            MusicSource.KUWO -> searchKuwo(keyword, page)
            MusicSource.JOOX -> searchJoox(keyword, page)
        }

    private fun searchNetease(keyword: String, page: Int): List<MusicTrack> {
        val offset = (page - 1) * PAGE_SIZE
        val url = "https://music.163.com/api/search/get/web?s=${BoxFormat.urlEncode(keyword)}" +
            "&type=1&limit=$PAGE_SIZE&offset=$offset"
        val songs = getJson(url)?.optJSONObject("result")?.optJSONArray("songs") ?: return emptyList()
        val list = (0 until songs.length()).mapNotNull { i ->
            val it = songs.optJSONObject(i) ?: return@mapNotNull null
            val id = it.optLong("id", 0L)
            if (id == 0L) return@mapNotNull null
            val artists = it.optJSONArray("artists")
            val artist = (0 until (artists?.length() ?: 0))
                .mapNotNull { artists?.optJSONObject(it)?.optString("name") }
                .filter { it.isNotBlank() }
                .joinToString(" / ")
            MusicTrack(
                uid = "netease-$id",
                source = MusicSource.NETEASE,
                songId = id.toString(),
                title = it.optString("name"),
                artist = artist,
                album = it.optJSONObject("album")?.optString("name").orEmpty(),
                // 搜索结果不带封面（album.picUrl 为空），放进列表前用 song/detail 批量补
                cover = null,
                durationSec = it.optLong("duration", 0L) / 1000L,
                keyword = keyword,
                index = i + 1,
            )
        }
        return withCovers(list)
    }

    /** 网易云 song/detail 支持一次多首，把缺的封面批量补上。 */
    private fun withCovers(list: List<MusicTrack>): List<MusicTrack> {
        if (list.isEmpty()) return list
        val ids = list.joinToString(",") { it.songId }
        val songs = getJson("https://music.163.com/api/song/detail?ids=%5B$ids%5D")
            ?.optJSONArray("songs") ?: return list
        val covers = (0 until songs.length()).mapNotNull { i ->
            val it = songs.optJSONObject(i) ?: return@mapNotNull null
            val id = it.optLong("id", 0L).toString()
            val pic = it.optJSONObject("album")?.optString("picUrl").orEmpty()
            id to pic.takeIf { p -> p.isNotBlank() }
        }.toMap()
        return list.map { track -> covers[track.songId]?.let { track.copy(cover = it) } ?: track }
    }

    private fun searchQQ(keyword: String, page: Int): List<MusicTrack> {
        val url = "https://tang.api.s01s.cn/music_open_api.php" +
            "?msg=${BoxFormat.urlEncode(keyword)}&type=json"
        val body = getText(url)
        if (body.isBlank()) return emptyList()
        // 有的部署直接返回数组，有的包一层 {data:[...]}
        val data = runCatching {
            if (body.trimStart().startsWith("[")) JSONArray(body)
            else JSONObject(body).optJSONArray("data") ?: JSONArray()
        }.getOrDefault(JSONArray())
        val all = (0 until data.length()).mapNotNull { i ->
            val it = data.optJSONObject(i) ?: return@mapNotNull null
            val mid = it.optString("song_mid")
            if (mid.isBlank()) return@mapNotNull null
            MusicTrack(
                uid = "qq-$mid",
                source = MusicSource.QQ,
                songId = mid,
                title = it.optString("song_title"),
                artist = it.optString("singer_name"),
                keyword = keyword,
                index = i + 1,
                badge = it.optString("pay").takeIf { p -> p.isNotBlank() },
            )
        }
        // 该接口不分页，一页返回全部；上游按 limit 截断，这里按页切
        val from = (page - 1) * PAGE_SIZE
        return all.drop(from).take(PAGE_SIZE)
    }

    /**
     * 酷我搜索：一次拉 [KUWO_FETCH] 条，在本地按页切。
     *
     * 接口的 `page` 是翻页（不是 offset），`limit` 只能配 10/20/30/50 这类值
     * （实测 `limit=4` 直接报「歌曲搜索失败」）。所以这里固定拉 30 条再本地分页，
     * 免得「加载更多」时因为换页而丢失上一页已经显示过的条目。
     */
    private fun searchKuwo(keyword: String, page: Int): List<MusicTrack> {
        val url = "https://oiapi.net/api/Kuwo?msg=${BoxFormat.urlEncode(keyword)}" +
            "&page=1&limit=$KUWO_FETCH"
        val items = getJson(url)?.optJSONObject("data")?.optJSONArray("items") ?: return emptyList()
        val all = (0 until items.length()).mapNotNull { i ->
            val it = items.optJSONObject(i) ?: return@mapNotNull null
            val rid = it.opt("rid")?.toString().orEmpty()
            if (rid.isBlank()) return@mapNotNull null
            MusicTrack(
                uid = "kuwo-$rid",
                source = MusicSource.KUWO,
                songId = rid,
                title = it.optString("song"),
                artist = it.optString("singer"),
                album = it.optString("album"),
                cover = it.optString("picture").takeIf { p -> p.isNotBlank() },
                durationSec = it.optString("time").toLongOrNull() ?: 0L,
                keyword = keyword,
                index = i + 1,
            )
        }
        return all.drop((page - 1) * PAGE_SIZE).take(PAGE_SIZE)
    }

    private fun searchJoox(keyword: String, page: Int): List<MusicTrack> {
        val url = "https://apicx.asia/api/joox_music?msg=${BoxFormat.urlEncode(keyword)}" +
            "&token=$JOOX_TOKEN&br=$JOOX_BR"
        val songs = getJson(url)?.optJSONObject("data")?.optJSONArray("songs") ?: return emptyList()
        val all = (0 until songs.length()).mapNotNull { i ->
            val it = songs.optJSONObject(i) ?: return@mapNotNull null
            val mid = it.optString("songmid")
            val id = it.optString("歌曲ID").ifBlank { mid }
            if (id.isBlank()) return@mapNotNull null
            MusicTrack(
                uid = "joox-${mid.ifBlank { id }}",
                source = MusicSource.JOOX,
                songId = id,
                title = it.optString("歌曲名称"),
                artist = it.optString("歌手"),
                album = it.optString("专辑"),
                keyword = keyword,
                index = i + 1,
            )
        }
        // 同样不分页，按页切；JOOX 详情用全站序号，index 保持全量序号
        val from = (page - 1) * PAGE_SIZE
        return all.drop(from).take(PAGE_SIZE)
    }

    // ---------------------------------------------------------------- 详情

    /**
     * 补齐直链与歌词。
     *
     * 三层取数，命中即返回（对齐上游 ensureTrackDetails 的「已补过就不再请求」）：
     * 1. 曲目本身已解析过；
     * 2. [MusicCache] 里的详情缓存（6 小时 TTL）；
     * 3. 详情接口。
     *
     * 缓存里存的是「解析结果」而不是原始响应：同一首歌的直链与歌词各来源字段名不同，
     * 存成统一的 JSON 省得下次再解析一遍字段。
     */
    suspend fun ensureDetails(track: MusicTrack, force: Boolean = false): MusicTrack =
        withContext(Dispatchers.IO) {
            // ★ 直链带签名（QQ vkey / 酷我 / JOOX），有效期远短于详情缓存的 6 小时。
            // 已解析曲目若直链已失效就不能直接返回，必须重新解析；播放失败重试时传
            // force=true 强制走网络拿一条全新签名。
            if (!force && track.loaded && isPlayableUrl(track.audioUrl)) return@withContext track

            val key = cacheKey(track)
            if (!force) {
                MusicCache.readDetails(key)?.let { cached ->
                    runCatching { trackFromJson(JSONObject(cached)) }.getOrNull()
                        // 信任 6 小时内的缓存，不再逐首发网络探测：否则每次进播放页
                        // 整队并发探测一遍，等于每次都重新加载。直链真过期时播放会报错，
                        // onPlayerError 会用 force=true 重新解析签名。
                        ?.takeIf { !it.audioUrl.isNullOrBlank() }
                        ?.let { return@withContext it }
                }
            }

            var resolved = runCatching {
                when (track.source) {
                    MusicSource.NETEASE -> neteaseDetails(track)
                    MusicSource.KUWO -> kuwoDetails(track)
                    MusicSource.JOOX -> jooxDetails(track)
                    MusicSource.QQ -> qqDetails(track)
                }
            }.getOrDefault(track)

            // ★ 任何来源解析出的直链都要探测：失效的（网易云 /404、酷我 410、
            // QQ vkey 过期等）按「歌名 + 歌手」到其它来源找一首能播的。
            // 之前只对网易云做兜底，酷我 / QQ / JOOX 的过期直链被直接交给播放器 →
            // ERROR_CODE_IO_BAD_HTTP_STATUS → 自动跳过，表现为很多歌播不了。
            var playable = isPlayableUrl(resolved.audioUrl)
            if (!playable) {
                fallbackSource(track)?.let {
                    resolved = it
                    playable = isPlayableUrl(it.audioUrl)
                }
            }

            // 只有真的探测出可播直链才缓存，避免把过期链接写回去继续坑后面
            if (resolved.loaded && playable) {
                MusicCache.writeDetails(key, trackToJson(resolved).toString())
            }
            resolved
        }

    /**
     * 只读本地详情缓存，不联网。
     *
     * 恢复上次播放的队列时用：曲目已经带着上次的直链，缺的是歌词；
     * 这时走 [ensureDetails] 会为了探测直链再联网一遍，正是开播要等的原因。
     * 缓存里没有就返回 null，调用方保留原曲目即可。
     */
    suspend fun cachedDetails(track: MusicTrack): MusicTrack? = withContext(Dispatchers.IO) {
        MusicCache.readDetails(cacheKey(track))
            ?.let { raw -> runCatching { trackFromJson(JSONObject(raw)) }.getOrNull() }
            ?.takeIf { !it.audioUrl.isNullOrBlank() }
    }

    /**
     * 直链可用性探测：发一个 Range 0-0 请求，只接受 2xx 且响应是音频。
     *
     * 网易云失效的外链会 302 到 `music.163.com/404` 并返回 HTML；
     * 光看状态码是 200，必须看 Content-Type。
     */
    private fun isPlayableUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", BoxAgents.CHROME_DESKTOP)
            .header("Range", "bytes=0-0")
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (response.code !in 200..299) return@use false
                val type = response.header("Content-Type").orEmpty().lowercase()
                type.contains("audio/") || type.contains("application/octet-stream")
            }
        }.getOrDefault(false)
    }

    /**
     * 网易云外链失效时的兜底：用「歌名 + 歌手」在其它三个来源里搜，
     * 取第一首有可播直链的，音质与来源信息按命中的来源改写。
     */
    private suspend fun fallbackSource(track: MusicTrack): MusicTrack? {
        val keyword = "${track.title} ${track.artist}".trim().ifBlank { track.keyword }
        if (keyword.isBlank()) return null
        for (source in listOf(MusicSource.QQ, MusicSource.KUWO, MusicSource.JOOX)) {
            val candidates = runCatching { search(keyword, setOf(source)) }.getOrDefault(emptyList())
            for (candidate in candidates.take(FALLBACK_TRIES)) {
                // 直接调详情函数，不要再走 ensureDetails（避免重复探测与递归兜底）
                val full = runCatching {
                    when (source) {
                        MusicSource.QQ -> qqDetails(candidate)
                        MusicSource.KUWO -> kuwoDetails(candidate)
                        MusicSource.JOOX -> jooxDetails(candidate)
                        MusicSource.NETEASE -> neteaseDetails(candidate)
                    }
                }.getOrDefault(candidate)
                if (isPlayableUrl(full.audioUrl)) return full
            }
        }
        return null
    }

    /** 缓存键：来源 + 歌曲 id 唯一确定一首歌（同一首歌不同来源的直链不同）。 */
    private fun cacheKey(track: MusicTrack): String = "${track.source.id}:${track.songId}"

    private fun trackToJson(track: MusicTrack): JSONObject = JSONObject()
        .put("uid", track.uid)
        .put("source", track.source.id)
        .put("songId", track.songId)
        .put("title", track.title)
        .put("artist", track.artist)
        .put("album", track.album)
        .put("cover", track.cover.orEmpty())
        .put("durationSec", track.durationSec)
        .put("keyword", track.keyword)
        .put("index", track.index)
        .put("audioUrl", track.audioUrl.orEmpty())
        .put("lrc", track.lrc.orEmpty())
        .put("quality", track.quality.orEmpty())
        .put("pageUrl", track.pageUrl.orEmpty())
        .put("badge", track.badge.orEmpty())
        .put("loaded", track.loaded)

    private fun trackFromJson(json: JSONObject): MusicTrack {
        val source = MusicSource.of(json.optString("source"))
            ?: throw IllegalArgumentException("缓存里的来源认不出")
        val audioUrl = json.optString("audioUrl")
        if (audioUrl.isBlank()) throw IllegalArgumentException("缓存里没有直链")
        return MusicTrack(
            uid = json.optString("uid"),
            source = source,
            songId = json.optString("songId"),
            title = json.optString("title"),
            artist = json.optString("artist"),
            album = json.optString("album"),
            cover = json.optString("cover").takeIf { it.isNotBlank() },
            durationSec = json.optLong("durationSec", 0L),
            keyword = json.optString("keyword"),
            index = json.optInt("index", 0),
            audioUrl = audioUrl,
            lrc = json.optString("lrc").takeIf { it.isNotBlank() },
            quality = json.optString("quality").takeIf { it.isNotBlank() },
            pageUrl = json.optString("pageUrl").takeIf { it.isNotBlank() },
            badge = json.optString("badge").takeIf { it.isNotBlank() },
            loaded = true,
        )
    }

    /** 榜单曲目不带直链，读榜单缓存时不要求 audioUrl 非空。 */
    private fun chartTrackFromJson(json: JSONObject): MusicTrack {
        val source = MusicSource.of(json.optString("source"))
            ?: throw IllegalArgumentException("缓存里的来源认不出")
        val uid = json.optString("uid")
        if (uid.isBlank()) throw IllegalArgumentException("缓存里缺少歌曲 id")
        return MusicTrack(
            uid = uid,
            source = source,
            songId = json.optString("songId"),
            title = json.optString("title"),
            artist = json.optString("artist"),
            album = json.optString("album"),
            cover = json.optString("cover").takeIf { it.isNotBlank() },
            durationSec = json.optLong("durationSec", 0L),
            keyword = json.optString("keyword"),
            index = json.optInt("index", 0),
            quality = json.optString("quality").takeIf { it.isNotBlank() },
            pageUrl = json.optString("pageUrl").takeIf { it.isNotBlank() },
            badge = json.optString("badge").takeIf { it.isNotBlank() },
        )
    }

    private fun neteaseDetails(track: MusicTrack): MusicTrack {
        val url = "https://music.163.com/song/media/outer/url?id=${track.songId}.mp3"
        val lrc = getJson(
            "https://music.163.com/api/song/lyric?id=${track.songId}&lv=1&kv=1&tv=-1",
        )?.optJSONObject("lrc")?.optString("lyric")?.takeIf { it.isNotBlank() }
        return track.copy(
            audioUrl = url,
            lrc = lrc,
            quality = "128K",
            loaded = true,
        )
    }

    private fun qqDetails(track: MusicTrack): MusicTrack {
        val msg = track.keyword.trim()
            .ifBlank { "${track.title} ${track.artist}".trim() }
        val url = "https://tang.api.s01s.cn/music_open_api.php" +
            "?msg=${BoxFormat.urlEncode(msg)}&type=json&mid=${BoxFormat.urlEncode(track.songId)}"
        val d = getJson(url) ?: throw IllegalStateException("QQ 详情接口无响应")
        if (d.optString("song_mid").isBlank()) throw IllegalStateException("QQ 详情接口返回异常")
        val best = QQ_QUALITY.firstNotNullOfOrNull { (key, text, label) ->
            d.optString(key).takeIf { it.isNotBlank() }?.let { Triple(it, text, label) }
        }
        return track.copy(
            title = d.optString("song_title").ifBlank { d.optString("song_name") }.ifBlank { track.title },
            artist = d.optString("singer_name").ifBlank { track.artist },
            album = d.optString("album_name").ifBlank { track.album },
            cover = d.optString("album_pic").takeIf { it.isNotBlank() }
                ?: d.optString("singer_pic").takeIf { it.isNotBlank() }
                ?: track.cover,
            durationSec = d.optLong("song_play_time", track.durationSec),
            audioUrl = best?.first ?: d.optString("song_play_url").takeIf { it.isNotBlank() },
            lrc = d.optString("song_lyric").takeIf { it.isNotBlank() },
            quality = best?.let { "${it.third} ${it.second}" } ?: track.quality,
            pageUrl = d.optString("song_h5_url").takeIf { it.isNotBlank() },
            loaded = true,
        )
    }

    /**
     * 酷我详情：接口只认「关键词 + 序号」，而序号与搜索列表的顺序对不上。
     *
     * 这里用「歌名 + 歌手」重新查，从 n=1 起逐条比对 rid：
     * 命中就取它（保证是搜索结果里那一首），一直找不到才退回第一页首条。
     */
    private fun kuwoDetails(track: MusicTrack): MusicTrack {
        // 导入的曲目 keyword 为空，本来就是用「歌名 + 歌手」重查，所以不受影响
        val keyword = "${track.title} ${track.artist}".trim().ifBlank { track.keyword }
        if (keyword.isBlank()) throw IllegalStateException("酷我详情缺少关键词")
        val wanted = track.songId
        var fallback: JSONObject? = null
        for (n in 1..KUWO_DETAIL_SCAN) {
            val data = kuwoDetail(keyword, n) ?: continue
            if (fallback == null) fallback = data
            if (data.optString("rid") == wanted) return mergeKuwo(track, data)
            // 接口对同一首歌可能只有前几条有直链，后面全是同名的其它版本
            if (data.optString("url").isBlank()) continue
        }
        // 没匹配上 rid：宁可用「歌名 + 歌手」搜出来的首条，也不用搜索序号（会取到别的歌）
        return fallback?.let { mergeKuwo(track, it) }
            ?: throw IllegalStateException("酷我详情接口无数据")
    }

    private fun kuwoDetail(keyword: String, n: Int): JSONObject? {
        // br=1（flac）与 br=0（ogg/aac）哪档可播上游会变：2026-12 实测 br=0 的
        // kw-er.kuwo.cn 直链大面积 410 Gone，br=1 反而稳定 206（audio/x-flac）。
        // 这里改回 br=1；ensureDetails 仍会对直链做可用性探测，万一再失效可兜底换源。
        val url = "https://oiapi.net/api/Kuwo?msg=${BoxFormat.urlEncode(keyword)}&n=$n&br=1"
        val data = getJson(url)?.optJSONObject("data") ?: return null
        return data.takeIf { it.optString("song").isNotBlank() }
    }

    private fun mergeKuwo(track: MusicTrack, d: JSONObject): MusicTrack {
        val audio = d.optString("url").takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("酷我详情接口无直链")
        return track.copy(
            title = d.optString("song").ifBlank { track.title },
            artist = d.optString("singer").ifBlank { track.artist },
            album = d.optString("album").ifBlank { track.album },
            cover = d.optString("picture").takeIf { it.isNotBlank() } ?: track.cover,
            durationSec = d.optString("time").toLongOrNull() ?: track.durationSec,
            audioUrl = audio,
            quality = "${d.optString("bitrate")}K ${d.optString("format").uppercase()}",
            loaded = true,
        )
    }

    private fun jooxDetails(track: MusicTrack): MusicTrack {
        // 导入的曲目没有搜索关键词与序号，退回「歌名 + 歌手」取第一条
        val keyword = track.keyword.trim().ifBlank { "${track.title} ${track.artist}".trim() }
        val index = if (track.index > 0) track.index else 1
        val url = "https://apicx.asia/api/joox_music?msg=${BoxFormat.urlEncode(keyword)}" +
            "&n=$index&token=$JOOX_TOKEN&br=$JOOX_BR"
        val data = getJson(url)?.optJSONObject("data")
        if (data == null || data.optString("歌曲名称").isBlank()) throw IllegalStateException("JOOX 详情接口无数据")
        // 与酷我同理：序号可能错位，songmid 对不上就按标题+歌手重新查首条
        if (track.songId.isNotBlank() && data.optString("songmid").isNotBlank() &&
            data.optString("songmid") != track.songId
        ) {
            val retry = getJson(
                "https://apicx.asia/api/joox_music?msg=${BoxFormat.urlEncode(track.title)}" +
                    "&n=1&token=$JOOX_TOKEN&br=$JOOX_BR",
            )?.optJSONObject("data")
            if (retry != null && retry.optString("songmid") == track.songId) {
                return mergeJoox(track, retry)
            }
        }
        return mergeJoox(track, data)
    }

    private fun mergeJoox(track: MusicTrack, data: JSONObject): MusicTrack {
        val links = data.optJSONObject("播放链接") ?: JSONObject()
        val best = JOOX_QUALITY.firstNotNullOfOrNull { name ->
            links.optString(name).takeIf { it.isNotBlank() }?.let { name to it }
        }
        return track.copy(
            title = data.optString("歌曲名称").ifBlank { track.title },
            artist = data.optString("歌手").ifBlank { track.artist },
            album = data.optString("专辑").ifBlank { track.album },
            audioUrl = best?.second,
            lrc = data.optString("歌词内容").takeIf { it.isNotBlank() },
            quality = best?.first,
            loaded = true,
        )
    }

    // ---------------------------------------------------------------- HTTP

    private fun getText(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", BoxAgents.CHROME_DESKTOP)
            .header("Accept", "application/json, text/plain, */*")
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use ""
                response.body?.string().orEmpty()
            }
        }.getOrDefault("")
    }

    private fun getJson(url: String): JSONObject? {
        val body = getText(url)
        if (body.isBlank() || !body.trimStart().startsWith("{")) return null
        return runCatching { JSONObject(body) }.getOrNull()
    }
}
