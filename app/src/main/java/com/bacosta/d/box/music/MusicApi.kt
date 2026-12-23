package com.bacosta.d.box.music

import com.bacosta.d.box.core.BoxAgents
import com.bacosta.d.box.core.BoxFormat
import com.bacosta.d.box.core.BoxHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.random.Random

/**
 * 五个平台的搜索与详情。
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
 * 4. **汽水音乐**：公开车机搜索接口 `open.douyin.com/api/luna/v1/platform/search/`
 *    （POST，带车机公共参数与 UA），详情走 `beta-luna.douyin.com/luna/h5/seo_track`，
 *    直链在 `track_player.video_model` 的 `main_url`（audio/mp4），免登录可用。
 *    歌词是 QRC 时间轴 `[开始,时长]<...>`，按 [qishuiLrc] 转成普通 LRC。
 */
object MusicApi {

    private const val JOOX_TOKEN = "f84ao9lMF_q7husBWRfgUw"
    private const val JOOX_BR = 4

    /** 每页条数；酷我 limit=4 实测会「歌曲搜索失败」，10 稳定。 */
    private const val PAGE_SIZE = 10

    /** 酷我详情按 rid 匹配时最多往后看几条（每轮会依次试下面的音质档）。 */
    private const val KUWO_DETAIL_SCAN = 4

    /** 酷我搜索一次拉多少条（本地再分页）。 */
    private const val KUWO_FETCH = 30

    /**
     * 酷我详情按这个顺序试音质档。
     *
     * 优先标准档：无损直链体积是标准档的 5~10 倍，手机上加载明显更慢，
     * 而且实测（2026-12）oiapi 的 br=1（flac）大量 410 Gone，标准档反而稳定。
     * 每档都要真实探测直链，能播才用。
     */
    private val KUWO_QUALITY = listOf(0, 2, 1)

    /** 换源兜底时，每个来源最多试几首候选（探测要发网络请求，不能无限试）。 */
    private const val FALLBACK_TRIES = 3

    private val client = BoxHttp.withTimeouts(connectMs = 10_000, readMs = 20_000)
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    // 音质优先级：同样优先标准档，无损只作最后选择
    private val QQ_QUALITY = listOf(
        Triple("song_play_url_standard", "STD", "STD"),
        Triple("song_play_url_hq", "HQ", "HQ"),
        Triple("song_play_url_accom", "ACCOM", "HQ"),
        Triple("song_play_url_sq", "SQ", "LOSSLESS"),
        Triple("song_play_url_pq", "PQ", "LOSSLESS"),
        Triple("song_play_url_fq", "FQ", "LOW"),
    )

    private val JOOX_QUALITY = listOf(
        "MP3 320", "OGG 320", "AAC 192", "OGG 192", "MP3 128", "AAC 96", "AAC 48",
        "无损FLAC", "Hi-Res无损", "母带无损", "Atmos全景声",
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
     * 并发搜五个来源，再按上游 getInterleavedSearchList 的方式交错合并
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
            mergeSameSong(interleave(grouped))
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
            mergeSameSong(interleave(grouped))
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

    /**
     * 同歌合并：同一个「歌名 + 歌手」在多个平台搜出来时只留排在最前面的那一条。
     *
     * 交错合并后同一首歌往往紧挨着（网易云、QQ、酷我、JOOX 各一条），
     * 逐个平台各显示一次既重复，点哪条效果都一样。比对用归一化后的歌名与歌手：
     * 去掉括号 / 破折号里的版本说明、标点与空格，忽略大小写（简繁不转换）。
     * 保留第一条：各平台已按交错顺序排好，先出现的就是用户搜索时先看到的那个源。
     */
    private fun mergeSameSong(tracks: List<MusicTrack>): List<MusicTrack> {
        val seen = HashSet<String>(tracks.size * 2)
        return tracks.filter { seen.add(songKey(it.title, it.artist)) }
    }

    private fun songKey(title: String, artist: String): String =
        "${normalizeSongText(title)}|${normalizeSongText(artist)}"

    /** 括号与破折号里的版本说明：`(Live)`、`（女声版）`、`- 原唱：周杰伦` 这类。 */
    private val VERSION_NOTE = Regex("""[(\\[【（][^)\\]】）]*[)\\]】）]|\\s-\\s[^-]*$""")
    private val NON_WORD = Regex("""[\\p{Punct}\\s·・、]+""")

    private fun normalizeSongText(raw: String): String =
        raw.replace(VERSION_NOTE, " ")
            .replace(NON_WORD, "")
            .lowercase()

    private suspend fun searchSource(source: MusicSource, keyword: String, page: Int = 1): List<MusicTrack> =
        when (source) {
            MusicSource.NETEASE -> searchNetease(keyword, page)
            MusicSource.QQ -> searchQQ(keyword, page)
            MusicSource.KUWO -> searchKuwo(keyword, page)
            MusicSource.JOOX -> searchJoox(keyword, page)
            MusicSource.QISHUI -> searchQishui(keyword, page)
        }

    /**
     * 网易云搜索。
     *
     * ★ `/api/search/get/web` 现在恒返回 `{"code":405,"操作频繁，请稍候再试"}`（2026-12 实测，
     * 换 HTTP / Cookie / Referer 都一样），换成新版 `/api/cloudsearch/pc`：
     * 字段基本兼容（songs[].ar 为歌手数组、al 为专辑），翻页也是 limit + offset。
     */
    private fun searchNetease(keyword: String, page: Int): List<MusicTrack> {
        val offset = (page - 1) * PAGE_SIZE
        val url = "https://music.163.com/api/cloudsearch/pc?s=${BoxFormat.urlEncode(keyword)}" +
            "&type=1&limit=$PAGE_SIZE&offset=$offset"
        val songs = getJson(url)?.optJSONObject("result")?.optJSONArray("songs") ?: return emptyList()
        val list = (0 until songs.length()).mapNotNull { i ->
            val it = songs.optJSONObject(i) ?: return@mapNotNull null
            val id = it.optLong("id", 0L)
            if (id == 0L) return@mapNotNull null
            // cloudsearch 用 ar / al，旧接口用 artists / album；两种都认
            val artists = it.optJSONArray("ar") ?: it.optJSONArray("artists")
            val artist = (0 until (artists?.length() ?: 0))
                .mapNotNull { k -> artists?.optJSONObject(k)?.optString("name") }
                .filter { it.isNotBlank() }
                .joinToString(" / ")
            val album = it.optJSONObject("al") ?: it.optJSONObject("album")
            val durationMs = it.optLong("dt", 0L).takeIf { ms -> ms > 0L }
                ?: it.optLong("duration", 0L)
            MusicTrack(
                uid = "netease-$id",
                source = MusicSource.NETEASE,
                songId = id.toString(),
                title = it.optString("name"),
                artist = artist,
                album = album?.optString("name").orEmpty(),
                // 搜索结果不带封面（album.picUrl 为空），放进列表前用 song/detail 批量补
                cover = null,
                durationSec = durationMs / 1000L,
                keyword = keyword,
                index = offset + i + 1,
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

    /**
     * QQ 音乐搜索：接口暂时下线。
     *
     * 原来的 `tang.api.s01s.cn/music_open_api.php` 已经整站不通（2026-12 实测 http/https
     * 都连接超时，该站改版成 api.s01s.cn，新接口要付费 API Key）。搜索与详情一起摘掉，
     * 免得每次换源兜底都先在这里空等 10~30 秒；换源顺序也跳过了 QQ。
     * 恢复接口后把这里与 [qqDetails]、[fallbackSource] 的列表改回来即可。
     */
    @Suppress("UNUSED_PARAMETER")
    private fun searchQQ(keyword: String, page: Int): List<MusicTrack> = emptyList()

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

    /**
     * 汽水音乐搜索：车机公开接口，免登录。
     *
     * 必须保留路径末尾的 `/search/`（不是 `/search/track`），搜索类型放在 JSON body 的
     * `search_type=track`；同时带上查询串里的车机公共参数与小程序 UA / x-luna-* 头，
     * 否则会被重定向到开放平台 HTML 页。游标就是数字偏移量，指向下一批结果的起始条数。
     */
    private fun searchQishui(keyword: String, page: Int): List<MusicTrack> {
        val offset = (page - 1).coerceAtLeast(0) * PAGE_SIZE
        val query = listOf(
            "aid" to "765213",
            "app_id" to "765213",
            "app_name" to "luna_music_car",
            "version_code" to "101035",
            "version_name" to "1.1.35",
            "channel" to "byd",
            "sdk_aid" to "753999",
            "caller_name" to "luna_open_sdk",
            "luna_sdk_version_code" to "101033",
            "sdk_version_name" to "1.1.33",
            "sdk_channel" to "byd",
            "device_platform" to "android",
            "_timestamp" to (System.currentTimeMillis() / 1000L).toString(),
            "_nonce" to Random.nextInt(65536).toString(),
        ).joinToString("&") { "${it.first}=${BoxFormat.urlEncode(it.second)}" }
        val payload = JSONObject()
            .put("common_params", JSONObject().put("user_id", ""))
            .put("q", keyword)
            .put("search_type", "track")
            .put("cursor", offset.toString())
            .put("search_method", "input")
            .put("search_id", UUID.randomUUID().toString())
            .put("from_search_id", "")
            .put("search_scene", "main")
            .put("scene_name", "search")
        val body = postJson(
            "https://open.douyin.com/api/luna/v1/platform/search/?$query",
            payload.toString(),
            mapOf(
                "User-Agent" to "com.luna.music.car/1.1.33",
                "x-luna-teen-mode" to "0",
                "x-luna-is-background-req" to "0",
                "x-luna-background-type" to "0",
            ),
        ) ?: return emptyList()
        if (body.optInt("err_no", -1) != 0) return emptyList()
        val groups = body.optJSONObject("data")?.optJSONArray("result_groups") ?: return emptyList()
        val tracks = mutableListOf<MusicTrack>()
        for (g in 0 until groups.length()) {
            val items = groups.optJSONObject(g)?.optJSONArray("data") ?: continue
            for (i in 0 until items.length()) {
                val track = items.optJSONObject(i)?.optJSONObject("entity")
                    ?.optJSONObject("track") ?: continue
                val base = track.optJSONObject("base_info") ?: continue
                val id = base.optString("id")
                if (id.isBlank()) continue
                val related = track.optJSONObject("related_info")
                val links = related?.optJSONArray("artist_links")
                val artist = (0 until (links?.length() ?: 0))
                    .mapNotNull { k -> links?.optJSONObject(k)?.optString("name")?.takeIf { it.isNotBlank() } }
                    .joinToString(" / ")
                tracks += MusicTrack(
                    uid = "qishui-$id",
                    source = MusicSource.QISHUI,
                    songId = id,
                    title = base.optString("name"),
                    artist = artist,
                    album = related?.optJSONObject("album_link")?.optString("name").orEmpty(),
                    // 封面 URL 需要签名（拼接地址实测 400），先留空
                    cover = null,
                    durationSec = base.optLong("duration_ms", 0L) / 1000L,
                    keyword = keyword,
                    index = offset + tracks.size + 1,
                )
            }
        }
        return tracks.take(PAGE_SIZE)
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
                    MusicSource.QISHUI -> qishuiDetails(track)
                }
            }.getOrDefault(track)

            // 按当前来源解析到的直链必须真实探测：失效的（网易云 /404、酷我 410 等）
            // 按「歌名 + 歌手」去其它来源找可播的，当前来源排除在外。
            var playable = isPlayableUrl(resolved.audioUrl)
            if (!playable) {
                fallbackFromOtherSources(track, setOf(track.source))?.let {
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
     * 播放前确认曲目有可播直链。
     *
     * 恢复到队列里的曲目带着上次保存的旧直链，可能已经失效（例如网易云下架后
     * 外链会 302 到 `/404` 并返回 HTML，ExoPlayer 会报
     * `UnrecognizedInputFormatException` / `ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED`）。
     *
     * - 已有直链且真实探测可播：直接复用，只从缓存补歌词；
     * - 直链缺失或探测失效：强制走网络重解析（拿新签名），当前源不行自动换其它来源；
     * - 仍拿不到可播直链：返回 `audioUrl = null`，让调用方跳过这首歌。
     */
    suspend fun ensurePlayable(track: MusicTrack): MusicTrack = withContext(Dispatchers.IO) {
        if (!track.audioUrl.isNullOrBlank() && isPlayableUrl(track.audioUrl)) {
            if (track.lrc.isNullOrBlank()) {
                val cached = runCatching { cachedDetails(track) }.getOrNull()
                return@withContext if (cached?.lrc != null) {
                    track.copy(lrc = cached.lrc, loaded = true)
                } else {
                    track.copy(loaded = true)
                }
            }
            return@withContext track.copy(loaded = true)
        }
        val previous = runCatching { cachedDetails(track) }.getOrNull()
        val resolved = runCatching {
            ensureDetails(track.copy(audioUrl = null, loaded = false), force = true)
        }.getOrNull()
        if (resolved != null && !resolved.audioUrl.isNullOrBlank() &&
            isPlayableUrl(resolved.audioUrl)
        ) {
            if (resolved.lrc.isNullOrBlank() && previous?.lrc != null) {
                resolved.copy(lrc = previous.lrc)
            } else {
                resolved
            }
        } else {
            track.copy(audioUrl = null, loaded = false)
        }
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
     * 歌曲换源：按「歌名 + 歌手」在其余音源里找一首真实可播的，跳过 [triedSources]。
     *
     * 播放器报错时由 MusicPlayer 调用：每失败一次就把当前来源加进已失败集合，
     * 直到所有来源都试过仍没有可播直链，返回 null（调用方据此跳到下一首）。
     * 顺序按可用性排：汽水、JOOX、酷我、网易云，最后才是已下线的 QQ。
     */
    suspend fun fallbackFromOtherSources(
        track: MusicTrack,
        triedSources: Set<MusicSource>,
    ): MusicTrack? = withContext(Dispatchers.IO) {
        val keyword = "${track.title} ${track.artist}".trim().ifBlank { track.keyword }
        if (keyword.isBlank()) return@withContext null
        val order = listOf(
            MusicSource.QISHUI,
            MusicSource.JOOX,
            MusicSource.KUWO,
            MusicSource.NETEASE,
            MusicSource.QQ,
        ).filter { it !in triedSources }
        for (source in order) {
            val candidates = runCatching { search(keyword, setOf(source)) }.getOrDefault(emptyList())
            for (candidate in candidates.take(FALLBACK_TRIES)) {
                // 直接调详情函数，不要再走 ensureDetails（避免重复探测与递归兜底）
                val full = runCatching {
                    when (source) {
                        MusicSource.QQ -> qqDetails(candidate)
                        MusicSource.KUWO -> kuwoDetails(candidate)
                        MusicSource.JOOX -> jooxDetails(candidate)
                        MusicSource.NETEASE -> neteaseDetails(candidate)
                        MusicSource.QISHUI -> qishuiDetails(candidate)
                    }
                }.getOrNull() ?: continue
                if (isPlayableUrl(full.audioUrl)) return@withContext full
            }
        }
        null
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
     * 每条候选依次试 [KUWO_QUALITY] 里的音质档（标准档优先），直链必须真实探测能播。
     */
    private fun kuwoDetails(track: MusicTrack): MusicTrack {
        // 导入的曲目 keyword 为空，本来就是用「歌名 + 歌手」重查，所以不受影响
        val keyword = "${track.title} ${track.artist}".trim().ifBlank { track.keyword }
        if (keyword.isBlank()) throw IllegalStateException("酷我详情缺少关键词")
        val wanted = track.songId
        var fallback: JSONObject? = null
        for (n in 1..KUWO_DETAIL_SCAN) {
            for (br in KUWO_QUALITY) {
                val data = kuwoDetail(keyword, n, br) ?: continue
                if (data.optString("url").isBlank()) continue
                if (fallback == null) fallback = data
                if (data.optString("rid") == wanted && isPlayableUrl(data.optString("url"))) {
                    return mergeKuwo(track, data)
                }
                // 同一首只试一个音质档：标准档不行再换更高档，换完就换下一首候选
                break
            }
        }
        // 没匹配上 rid：宁可用「歌名 + 歌手」搜出来的首条，也不用搜索序号（会取到别的歌）
        return fallback?.let { mergeKuwo(track, it) }
            ?: throw IllegalStateException("酷我详情接口无数据")
    }

    /**
     * 酷我直链。
     *
     * [br] 对应 oiapi 的 `br`：0 = 标准（mp3/ogg），2 = 高品质 ogg，1 = 无损 flac。
     * 2026-12 实测 br=1 的 flac 大面积 410 Gone，br=0 基本都能 206。
     */
    private fun kuwoDetail(keyword: String, n: Int, br: Int): JSONObject? {
        val url = "https://oiapi.net/api/Kuwo?msg=${BoxFormat.urlEncode(keyword)}&n=$n&br=$br"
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

    /**
     * 汽水详情：公开 H5 元数据接口同时给出曲目信息、歌词与播放直链。
     *
     * `track_player.video_model` 是 JSON 字符串，里面 `video_list[0].main_url`
     * 就是可播的 M4A 直链（失败时用 backup_url）。VIP / 受限曲目可能没有直链，
     * 这里直接抛异常，让 [ensureDetails] 走换源兜底。
     */
    private fun qishuiDetails(track: MusicTrack): MusicTrack {
        val data = getJson(
            "https://beta-luna.douyin.com/luna/h5/seo_track?track_id=${BoxFormat.urlEncode(track.songId)}" +
                "&device_platform=web",
        ) ?: throw IllegalStateException("汽水详情接口无响应")
        val info = data.optJSONObject("seo_track")?.optJSONObject("track")
            ?: throw IllegalStateException("汽水详情接口缺少曲目信息")
        val id = info.optString("id")
        if (id.isNotBlank() && id != track.songId) throw IllegalStateException("汽水详情曲目 id 不匹配")
        val videoModel = data.optJSONObject("track_player")?.optString("video_model").orEmpty()
        val play = if (videoModel.isBlank()) {
            null
        } else {
            runCatching {
                JSONObject(videoModel).optJSONArray("video_list")?.optJSONObject(0)
            }.getOrNull()
        }
        val audio = play?.optString("main_url").orEmpty().ifBlank {
            play?.optString("backup_url").orEmpty()
        }
        if (audio.isBlank()) throw IllegalStateException("汽水没有可播直链")
        val artists = info.optJSONArray("artists")
        val artist = (0 until (artists?.length() ?: 0))
            .mapNotNull { i -> artists?.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() } }
            .joinToString(" / ")
        val rawLrc = data.optJSONObject("lyric")?.optString("content").orEmpty()
        val durationMs = info.optLong("duration", 0L)
        return track.copy(
            title = info.optString("name").ifBlank { track.title },
            artist = artist.ifBlank { track.artist },
            album = info.optJSONObject("album")?.optString("name").orEmpty().ifBlank { track.album },
            durationSec = if (durationMs > 0) durationMs / 1000L else track.durationSec,
            audioUrl = audio,
            lrc = qishuiLrc(rawLrc),
            quality = "M4A",
            loaded = true,
        )
    }

    private val QISHUI_LINE = Regex("""^\[(\d+),(\d+)](.*)$""")
    private val QISHUI_WORD = Regex("""<\d+,\d+(?:,\d+)?>""")
    private val QISHUI_META = Regex("""^(作词|作曲|编曲|制作人|监制|混音|母带|录音|演唱|歌手|艺人)[:：]""")

    /**
     * 汽水歌词转换。
     *
     * 汽水返回 QRC 风格：`[开始毫秒,时长毫秒]<相对毫秒,时长,?>字...`；
     * 这里去掉逐字标签合成整行，按普通 LRC `[mm:ss.SSS]` 输出，供现有 [parseLrc] 解析。
     * 没有 QRC 行（已是 LRC 或纯文本）就原样返回。
     */
    private fun qishuiLrc(raw: String): String? {
        if (raw.isBlank()) return null
        val rows = mutableListOf<Pair<Long, String>>()
        var timed = false
        raw.lineSequence().forEach { line ->
            val m = QISHUI_LINE.matchEntire(line.trim()) ?: return@forEach
            timed = true
            val startMs = m.groupValues[1].toLongOrNull() ?: return@forEach
            val text = QISHUI_WORD.replace(m.groupValues[3], "").trim()
            if (text.isBlank() || QISHUI_META.containsMatchIn(text)) return@forEach
            rows += startMs to text
        }
        if (!timed) return raw.trim().takeIf { it.isNotBlank() }
        if (rows.isEmpty()) return null
        return rows.sortedBy { it.first }.joinToString("\n") { (ms, text) ->
            val stamp = "%02d:%02d.%03d".format(
                ms / 60000,
                (ms % 60000) / 1000,
                ms % 1000,
            )
            "[$stamp]$text"
        }
    }

    // ---------------------------------------------------------------- HTTP

    private fun postJson(url: String, body: String, headers: Map<String, String>): JSONObject? {
        val builder = Request.Builder()
            .url(url)
            .post(body.toRequestBody(jsonType))
            .header("User-Agent", BoxAgents.CHROME_DESKTOP)
            .header("Accept", "application/json, text/plain, */*")
        headers.forEach { (key, value) -> builder.header(key, value) }
        return runCatching {
            client.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val text = response.body?.string().orEmpty()
                if (text.isBlank() || !text.trimStart().startsWith("{")) return@use null
                JSONObject(text)
            }
        }.getOrNull()
    }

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
