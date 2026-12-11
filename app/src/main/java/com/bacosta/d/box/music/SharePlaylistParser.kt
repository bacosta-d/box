package com.bacosta.d.box.music

import com.bacosta.d.box.core.BoxAgents
import com.bacosta.d.box.core.BoxFormat
import com.bacosta.d.box.core.BoxHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * 歌单解析：把各音乐平台「歌单分享链接」里的曲目解析出来。
 *
 * 做法参考 [Bistutu/GoMusic](https://github.com/Bistutu/GoMusic)（MIT）：
 * 识别链接所属平台 → 调各平台的公开只读歌单接口 → 返回歌名 + 歌手。
 * GoMusic 支持八家平台，这里只收 box 的四个来源里能直接用上的三家
 * （网易云、QQ 音乐、汽水音乐），其余平台 box 本来就搜不到，解析出来也没意义。
 *
 * ★ 解析只给「歌名 + 歌手」，**不返回音频**：汽水音乐的公开接口只给 60 秒试听片段
 * （`audition_info`），完整音频要 App 登录态。拿到曲目后由 [ShareImporter]
 * 去 box 的四个来源里搜，搜不到就跳过（用户要求：不用完全匹配）。
 *
 * 各平台链路（均实测直连可用、无需登录）：
 * - 网易云：`163cn.tv` 短链 302 出 `id` → `POST /api/v6/playlist/detail`（一次拿全）
 * - QQ 音乐：`c.y.qq.com/v8/fcg-bin/fcg_v8_playlist_cp.fcg`（免签名的备用接口）
 * - 汽水音乐：`POST /luna/playlist/detail`（游标分页），分享页 `_ROUTER_DATA` 兜底
 */
object SharePlaylistParser {

    private val client = BoxHttp.withTimeouts(connectMs = 12_000, readMs = 30_000)
    private val jsonType = "application/json".toMediaType()

    /** 解析出来的一首待匹配的歌。 */
    data class Item(val title: String, val artist: String)

    /** 解析结果：平台 + 歌单名 + 待匹配的曲目。 */
    data class Parsed(
        val platform: String,
        val name: String,
        val items: List<Item>,
        /** 上游声明的总数；拿不到时为 -1。 */
        val total: Int = -1,
    ) {
        val count: Int get() = items.size
        /** 解析到的条数是否比上游声明的少（分页没走完）。 */
        val incomplete: Boolean get() = total > 0 && items.size < total
    }

    // ------------------------------------------------------------ 链接识别

    private enum class Platform(val label: String, val hosts: Set<String>) {
        NETEASE(
            "网易云音乐",
            setOf("music.163.com", "y.music.163.com", "163cn.tv", "163cn.com"),
        ),
        QQ(
            "QQ 音乐",
            setOf("y.qq.com", "i.y.qq.com", "i2.y.qq.com", "c6.y.qq.com", "c.y.qq.com", "u.y.qq.com", "u6.y.qq.com"),
        ),
        QISHUI(
            "汽水音乐",
            setOf("qishui.douyin.com", "music.douyin.com", "beta-luna.douyin.com", "api.qishui.com", "api5-lf.qishui.com"),
        );

        companion object {
            fun of(host: String): Platform? {
                val h = host.lowercase()
                return entries.firstOrNull { p -> p.hosts.any { h == it || h.endsWith(".$it") } }
            }
        }
    }

    // 分享文案里的链接；前后缀（歌单｜ … @汽水音乐）与中英文标点都要挡在外面
    private val URL_IN_TEXT =
        Regex("""https?://[^\s<>"'　，。；！、（）【】《》〉,;!()\]]+""")
    // 平台自己的短链（不带 http），如 163cn.tv/zoIxm3
    private val BARE_LINK =
        Regex("""(?i)(?:^|[^a-z0-9@./:-])([a-z0-9-]+(?:\.[a-z0-9-]+)+/[^\s<>"'，。；！、）】》〉,;!()]+)""")

    private val NETEASE_ID = Regex("""[?&]id=(\d+)""")
    private val QQ_ID = Regex("""[?&]id=(\d+)""")
    private val QQ_PLAYLIST_PATH = Regex("""/playlist/(\d+)""")
    private val QISHUI_ID = Regex("""[?&]playlist_id=(\d+)""")

    /** 文案里是否含可识别的歌单链接。 */
    fun looksSupported(text: String): Boolean = findUrl(text) != null

    private fun findUrl(text: String): String? {
        URL_IN_TEXT.find(text)?.value?.let { url ->
            if (Platform.of(hostOf(url)) != null) return url
        }
        // 裸链：先补协议再判一次
        BARE_LINK.find(text)?.groupValues?.getOrNull(1)?.let { bare ->
            val url = "https://$bare"
            if (Platform.of(hostOf(url)) != null) return url
        }
        return null
    }

    private fun hostOf(url: String): String =
        url.substringAfter("://").substringBefore('/').substringBefore(':')

    // ------------------------------------------------------------ 入口

    /**
     * 解析一段分享文案（纯链接或带前后缀的整段文字）。
     *
     * @throws IllegalArgumentException 链接认不出、歌单未公开或页面里没有歌单数据
     */
    suspend fun parse(text: String): Parsed = withContext(Dispatchers.IO) {
        val url = findUrl(text)
            ?: throw IllegalArgumentException("没认出歌单链接，支持网易云、QQ 音乐、汽水音乐")
        when (Platform.of(hostOf(url))) {
            Platform.NETEASE -> netease(url)
            Platform.QQ -> qq(url)
            Platform.QISHUI -> qishui(url)
            null -> throw IllegalArgumentException("没认出歌单链接，支持网易云、QQ 音乐、汽水音乐")
        }
    }

    // ------------------------------------------------------------ 网易云

    private fun netease(url: String): Parsed {
        val id = resolveId(url) { finalUrl ->
            NETEASE_ID.find(finalUrl)?.groupValues?.getOrNull(1)
        } ?: throw IllegalArgumentException("这条网易云链接里没有歌单 id")
        val body = postForm(
            "https://music.163.com/api/v6/playlist/detail",
            mapOf("id" to id, "n" to "100000"),
            mapOf("Referer" to "https://music.163.com/"),
        )
        val root = runCatching { JSONObject(body) }.getOrNull()
            ?: throw IllegalArgumentException("网易云返回了无效数据")
        val code = root.optInt("code", -1)
        if (code == 401 || code == 403) {
            throw IllegalArgumentException("这个网易云歌单未公开，请先设为公开")
        }
        val playlist = root.optJSONObject("playlist")
            ?: throw IllegalArgumentException("网易云歌单不存在或未公开（code=$code）")
        val name = playlist.optString("name").trim()
        if (name.isEmpty()) throw IllegalArgumentException("网易云歌单不存在或未公开（code=$code）")

        val total = playlist.optInt("trackCount", 0)
        // trackIds 才是完整清单；tracks 只是内嵌的前若干首（实测 113 首的歌单只给 10 首）
        val trackIds = playlist.optJSONArray("trackIds")
        val ids = (0 until (trackIds?.length() ?: 0))
            .mapNotNull { trackIds?.optJSONObject(it)?.opt("id")?.toString() }
            .filter { it.isNotBlank() && it != "0" }

        val items = mutableListOf<Item>()
        val seen = mutableSetOf<String>()
        fun addSong(song: JSONObject?) {
            val title = song?.optString("name")?.trim().orEmpty()
            if (title.isEmpty()) return
            // 新版字段是 ar，老版是 artists
            val artist = artistNames(song?.optJSONArray("ar") ?: song?.optJSONArray("artists"))
            if (seen.add("$title|$artist")) items += Item(title, artist)
        }

        val tracks = playlist.optJSONArray("tracks")
        for (i in 0 until (tracks?.length() ?: 0)) addSong(tracks?.optJSONObject(i))

        // 内嵌的不足 trackIds 时，按 GoMusic 的做法用 song/detail 分批补齐
        if (ids.size > items.size) {
            ids.chunked(NETEASE_BATCH).forEach { chunk ->
                val body = get(
                    "https://music.163.com/api/song/detail?ids=%5B" + chunk.joinToString(",") + "%5D",
                    mapOf("Referer" to "https://music.163.com/"),
                )
                val songs = runCatching { JSONObject(body) }.getOrNull()?.optJSONArray("songs")
                for (i in 0 until (songs?.length() ?: 0)) addSong(songs?.optJSONObject(i))
            }
        }

        if (items.isEmpty()) throw IllegalArgumentException("这个网易云歌单是空的，或没有可读的歌曲")
        return Parsed(
            platform = Platform.NETEASE.label,
            name = name,
            items = items,
            total = maxOf(total, items.size),
        )
    }

    // ------------------------------------------------------------ QQ 音乐

    /**
     * QQ 音乐用 v8 备用接口：免签名、一次返回整份歌单。
     *
     * GoMusic 的主接口要算 sign（`u6.y.qq.com/cgi-bin/musics.fcg`），
     * 这里不引签名算法，直接用它的 fallback —— 实测直连可用。
     */
    private fun qq(url: String): Parsed {
        val id = resolveId(url) { finalUrl ->
            QQ_ID.find(finalUrl)?.groupValues?.getOrNull(1)
                ?: QQ_PLAYLIST_PATH.find(finalUrl)?.groupValues?.getOrNull(1)
        } ?: throw IllegalArgumentException("这条 QQ 音乐链接里没有歌单 id")
        val body = get(
            "https://c.y.qq.com/v8/fcg-bin/fcg_v8_playlist_cp.fcg" +
                "?id=$id&format=json&newsong=1&platform=yqq&g_tk=5381&uin=0",
            mapOf("Referer" to "https://y.qq.com/"),
        )
        val root = runCatching { JSONObject(body) }.getOrNull()
            ?: throw IllegalArgumentException("QQ 音乐返回了无效数据")
        val cd = root.optJSONObject("data")?.optJSONArray("cdlist")?.optJSONObject(0)
            ?: throw IllegalArgumentException("这个 QQ 音乐歌单未公开或不存在")
        val name = cd.optString("dissname").trim()
        if (name.isEmpty()) throw IllegalArgumentException("这个 QQ 音乐歌单未公开或不存在")

        val songlist = cd.optJSONArray("songlist")
        val items = mutableListOf<Item>()
        for (i in 0 until (songlist?.length() ?: 0)) {
            val song = songlist?.optJSONObject(i) ?: continue
            // v8 接口用 name（songname 是老字段），两个都试一下
            val title = song.optString("name").ifBlank { song.optString("songname") }.trim()
            if (title.isEmpty()) continue
            items += Item(title, artistNames(song.optJSONArray("singer")))
        }
        if (items.isEmpty()) throw IllegalArgumentException("这个 QQ 音乐歌单是空的，或没有可读的歌曲")
        return Parsed(
            platform = Platform.QQ.label,
            name = name,
            items = items,
            total = maxOf(cd.optInt("song_count", 0), cd.optInt("cur_song_num", 0), items.size),
        )
    }

    // ------------------------------------------------------------ 汽水音乐

    /**
     * 网易云 song/detail 一批的条数。
     *
     * GoMusic 记着上游会静默截断过大的批量（它的 issue #18），所以取 200 以内。
     */
    private const val NETEASE_BATCH = 200

    /** 汽水的三个公开端点（GoMusic 同款），按顺序试。 */
    private val qishuiEndpoints = listOf(
        "https://api.qishui.com/luna/playlist/detail",
        "https://api5-lf.qishui.com/luna/playlist/detail",
        "https://beta-luna.douyin.com/luna/playlist/detail",
    )

    private fun qishui(url: String): Parsed {
        val id = resolveId(url) { finalUrl ->
            QISHUI_ID.find(finalUrl)?.groupValues?.getOrNull(1)
        } ?: throw IllegalArgumentException("这条汽水链接里没有歌单 id")

        // 先走分页 API（能拿全），失败再退回分享页里内嵌的数据
        val viaApi = runCatching { qishuiApi(id) }.getOrNull()
        if (viaApi != null && viaApi.items.isNotEmpty()) return viaApi

        val shareUrl = "https://music.douyin.com/qishui/share/playlist?playlist_id=$id"
        val html = get(shareUrl, mapOf("User-Agent" to BoxAgents.CHROME_MOBILE))
        val page = extractRouterData(html)?.optJSONObject("loaderData")?.optJSONObject("playlist_page")
            ?: throw IllegalArgumentException("这个汽水链接不是歌单，或歌单未公开")
        val medias = page.optJSONArray("medias")
        val items = mutableListOf<Item>()
        for (i in 0 until (medias?.length() ?: 0)) {
            val media = medias?.optJSONObject(i) ?: continue
            // GoMusic：type 不是 track 的条目（视频等）要跳过
            if (media.optString("type") != "track") continue
            val entity = media.optJSONObject("entity") ?: continue
            val track = entity.optJSONObject("track")
                ?: entity.optJSONObject("track_wrapper")?.optJSONObject("track")
                ?: continue
            val title = track.optString("name").trim()
            if (title.isEmpty()) continue
            items += Item(title, artistNames(track.optJSONArray("artists")))
        }
        if (items.isEmpty()) throw IllegalArgumentException("这个汽水歌单是空的，或没有可读的歌曲")
        val info = page.optJSONObject("playlistInfo")
        return Parsed(
            platform = Platform.QISHUI.label,
            name = info?.optString("title")?.trim()?.ifBlank { null } ?: "导入的歌单",
            items = items,
            total = info?.optString("count_tracks")?.toIntOrNull() ?: -1,
        )
    }

    /** 游标分页拉全量；GoMusic 上限 100 页，这里收紧到 20 页（足够 4000 首）。 */
    private fun qishuiApi(id: String): Parsed {
        val seen = mutableSetOf<String>()
        val titles = mutableSetOf<String>()
        val items = mutableListOf<Item>()
        var cursor = "0"
        var name: String? = null
        var total = -1
        var host = 0
        repeat(20) {
            val payload = JSONObject()
                .put("playlist_id", id)
                .put("cursor", cursor)
                .put("count", 200)
                .toString()
            val body = postJson(
                qishuiEndpoints[host % qishuiEndpoints.size],
                payload,
                mapOf("User-Agent" to "Luna/19.1.0 Android"),
            )
            val root = runCatching { JSONObject(body) }.getOrNull() ?: return@repeat
            val playlist = root.optJSONObject("playlist")
            if (playlist == null || playlist.optString("title").isBlank()) return@repeat
            name = playlist.optString("title").trim()
            playlist.optString("count_tracks").toIntOrNull()?.let { total = maxOf(total, it) }

            val medias = root.optJSONArray("media_resources")
            var added = 0
            for (i in 0 until (medias?.length() ?: 0)) {
                val media = medias?.optJSONObject(i) ?: continue
                if (media.optString("type") != "track") continue
                val entity = media.optJSONObject("entity") ?: continue
                val track = entity.optJSONObject("track")
                    ?: entity.optJSONObject("track_wrapper")?.optJSONObject("track")
                    ?: continue
                val title = track.optString("name").trim()
                if (title.isEmpty()) continue
                val artist = artistNames(track.optJSONArray("artists"))
                // 同名同歌手的去重：分页接口偶尔会重复给同一首
                val key = "$title|$artist"
                if (!titles.add(key)) continue
                items += Item(title, artist)
                added++
            }
            val next = root.opt("next_cursor")?.toString().orEmpty()
            if (added == 0 || next.isEmpty() || next == cursor || !seen.add(next)) return@repeat
            cursor = next
            host++
        }
        val finalName = name ?: throw IllegalArgumentException("这个汽水歌单未公开或不存在")
        if (items.isEmpty()) throw IllegalArgumentException("这个汽水歌单是空的")
        return Parsed(Platform.QISHUI.label, finalName, items, total)
    }

    // ------------------------------------------------------------ 公共

    private fun artistNames(array: org.json.JSONArray?): String =
        (0 until (array?.length() ?: 0))
            .mapNotNull { array?.optJSONObject(it)?.optString("name")?.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" ")

    /**
     * 短链要先跟跳转拿到带 id 的最终地址。
     *
     * 网易云与汽水的短链（`163cn.tv/xxx`、`qishui.douyin.com/s/xxx`）都不带 id，
     * 302 之后才有；[extract] 从最终地址里取 id。
     */
    private fun resolveId(url: String, extract: (String) -> String?): String? {
        extract(url)?.let { return it }
        val finalUrl = finalUrlOf(url)
        return extract(finalUrl)
    }

    private fun finalUrlOf(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", BoxAgents.CHROME_MOBILE)
            .build()
        return runCatching {
            client.newCall(request).execute().use { response -> response.request.url.toString() }
        }.getOrDefault(url)
    }

    private fun get(url: String, headers: Map<String, String> = emptyMap()): String {
        val builder = Request.Builder().url(url).header("User-Agent", BoxAgents.CHROME_MOBILE)
        headers.forEach { (k, v) -> builder.header(k, v) }
        return runCatching {
            client.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) "" else response.body?.string().orEmpty()
            }
        }.getOrDefault("")
    }

    private fun postForm(url: String, form: Map<String, String>, headers: Map<String, String>): String {
        val body = FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
        return post(url, body, headers)
    }

    private fun postJson(url: String, json: String, headers: Map<String, String>): String =
        post(url, json.toRequestBody(jsonType), headers)

    private fun post(url: String, body: okhttp3.RequestBody, headers: Map<String, String>): String {
        val builder = Request.Builder().url(url).post(body).header("User-Agent", BoxAgents.CHROME_MOBILE)
        headers.forEach { (k, v) -> builder.header(k, v) }
        return runCatching {
            client.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) "" else response.body?.string().orEmpty()
            }
        }.getOrDefault("")
    }

    /**
     * 页面里 `_ROUTER_DATA = {…}` 这一段是整块 JSON（汽水分享页兜底用）。
     *
     * 用括号配对截取而不是正则贪婪匹配：JSON 里嵌着大量 `{}`，正则不可靠；
     * 字符串里的引号与转义要跳过，否则歌词里的花括号会把配对算错。
     */
    private fun extractRouterData(html: String): JSONObject? {
        val marker = "_ROUTER_DATA"
        var from = html.indexOf(marker)
        while (from >= 0) {
            val assign = html.indexOf('=', from + marker.length)
            val start = html.indexOf('{', assign)
            // 只认「标识符 = {」这种赋值，后面的 console.info 之类的引用要跳过
            if (assign in 0 until start && start - assign < 8) {
                val end = matchBrace(html, start)
                if (end > start) {
                    runCatching { JSONObject(html.substring(start, end + 1)) }.getOrNull()
                        ?.let { return it }
                }
            }
            from = html.indexOf(marker, from + marker.length)
        }
        return null
    }

    /** 返回与 [start] 处 `{` 配对的 `}` 下标；配不上返回 -1。 */
    private fun matchBrace(text: String, start: Int): Int {
        var depth = 0
        var inString = false
        var escaped = false
        var i = start
        while (i < text.length) {
            val c = text[i]
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
            } else {
                when (c) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return i
                    }
                }
            }
            i++
        }
        return -1
    }
}
