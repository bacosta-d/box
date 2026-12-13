package com.bacosta.d.box.radio

import com.bacosta.d.box.core.BoxAgents
import com.bacosta.d.box.core.BoxFormat
import com.bacosta.d.box.core.BoxHttp
import okhttp3.Request
import org.json.JSONArray

/**
 * 在线电台目录：radio-browser.info 的公开 JSON API。
 *
 * 只取国内数据：所有请求都固定带 `countrycode=CN`，界面上也不再出现
 * 国家 / 地区切换，避免混进海外电台。条目自带 `url_resolved`
 * （可直接播放的流地址），请求带一个标识 UA，符合该服务对客户端的要求。
 *
 * 服务在全球有多个镜像，任意一个可能临时不可用，所以 [request] 会按
 * 镜像列表逐个尝试，第一个成功的即返回。
 *
 * 无新依赖：网络层复用 core 的共享 OkHttp，JSON 用 org.json，与播客 / 音乐一致。
 */
object RadioApi {

    /** 固定的国内地区码。 */
    const val COUNTRY = "CN"

    /** 默认每页条数（过滤 HLS 后仍要凑满这么多）。 */
    const val PAGE = 24

    private val mirrors = listOf(
        "https://de1.api.radio-browser.info",
        "https://de2.api.radio-browser.info",
        "https://fi1.api.radio-browser.info",
        "https://nl1.api.radio-browser.info",
        "https://at1.api.radio-browser.info",
    )

    private val client = BoxHttp.withTimeouts(connectMs = 10_000, readMs = 15_000)
    private val UA = "${BoxAgents.BOX} (com.bacosta.d.box; Android)"

    /** 首页的快捷标签（国内台常用的几个类型）。 */
    val tags = listOf(
        "" to "全部",
        "music" to "音乐",
        "news" to "新闻",
        "talk" to "谈话",
        "pop" to "流行",
        "classical" to "古典",
        "jazz" to "爵士",
    )

    /** 国内点击量最高的电台，按 [offset] 已加载条数续页。 */
    fun top(offset: Int = 0, limit: Int = PAGE): List<RadioStation> =
        search(tag = "", offset = offset, limit = limit)

    /** 按标签取国内电台。 */
    fun byTag(tag: String, offset: Int = 0, limit: Int = PAGE): List<RadioStation> =
        search(tag = tag, offset = offset, limit = limit)

    /** 按名称在国内电台里检索。 */
    fun searchByName(name: String, tag: String = "", offset: Int = 0, limit: Int = PAGE): List<RadioStation> =
        search(name = name, tag = tag, offset = offset, limit = limit)

    /**
     * 检索国内电台。名称与标签都可选；全部留空即按点击量取一页。
     * 无论调用方传什么，国家条件始终是 [COUNTRY]。
     */
    fun search(
        name: String = "",
        tag: String = "",
        offset: Int = 0,
        limit: Int = PAGE,
    ): List<RadioStation> {
        return paged(limit) { pageOffset, pageLimit ->
            val query = mutableListOf<String>()
            if (name.isNotBlank()) query += "name=${BoxFormat.urlEncode(name)}"
            if (tag.isNotBlank()) query += "tag=${BoxFormat.urlEncode(tag)}"
            query += "countrycode=$COUNTRY"
            query += "hidebroken=true"
            query += "order=clickcount"
            query += "reverse=true"
            query += "offset=${offset + pageOffset}"
            query += "limit=$pageLimit"
            request("/json/stations/search?${query.joinToString("&")}")
        }
    }

    /**
     * 播放某台时上报一次点击，帮目录把失效台排下去。
     * 用 OkHttp 的异步 enqueue，不阻塞界面，也不用为它单开协程作用域。
     */
    fun notifyOpen(uuid: String) {
        if (uuid.isBlank()) return
        val request = Request.Builder()
            .url("${mirrors.first()}/json/url/${BoxFormat.urlEncode(uuid)}")
            .header("User-Agent", UA)
            .get()
            .build()
        runCatching {
            client.newCall(request).enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: java.io.IOException) = Unit
                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                    response.close()
                }
            })
        }
    }

    private fun request(path: String): List<RadioStation> {
        for (base in mirrors) {
            val array = runCatching { getJsonArray(base + path) }.getOrNull() ?: continue
            return parse(array)
        }
        return emptyList()
    }

    /**
     * 补拉直到凑满一页。
     *
     * 目录的一页里混着 HLS 流（本项目没有 media3-hls 扩展，必须丢掉）和没有流地址的条目，
     * 过滤后往往只剩一半甚至更少。原实现因此一页 24 条常常只剩 11 条，
     * 而且「返回不足一页即视为到底」会把这种**过滤造成的短页**误判成数据耗尽，
     * 于是出现「全部 11 个就到底、音乐分类反而 13 个」的怪现象。
     *
     * 这里按过滤前的原始条数推进 offset：只要目录还在返回整页数据，就继续往后要，
     * 直到本页可用条目凑够 [want] 或目录真的没货（原始页不满）。
     */
    private fun paged(
        want: Int,
        fetch: (offset: Int, limit: Int) -> List<RadioStation>,
    ): List<RadioStation> {
        val out = ArrayList<RadioStation>(want)
        var offset = 0
        var rounds = 0
        // 最多补给 6 轮：防止目录里整片 HLS 台把界面卡在一次加载里
        while (out.size < want && rounds < 6) {
            rounds++
            val raw = want - out.size
            val batch = fetch(offset, raw)
            out += batch
            // 目录这一页本身就取不满 → 真的到底了
            if (batch.size < raw) break
            offset += batch.size
        }
        return out
    }

    private fun getJsonArray(url: String): JSONArray {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept", "application/json")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            return JSONArray(response.body?.string().orEmpty())
        }
    }

    private fun parse(array: JSONArray): List<RadioStation> =
        (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val name = o.optString("name", "").trim().ifBlank { return@mapNotNull null }
            val stream = o.optString("url_resolved", "").ifBlank { o.optString("url", "") }
                .trim().ifBlank { return@mapNotNull null }
            // 没有 media3-hls 扩展，HLS 流（.m3u8）交给 ExoPlayer 只会报错，直接丢掉。
            if (o.optInt("hls", 0) == 1 || stream.contains(".m3u8", ignoreCase = true)) {
                return@mapNotNull null
            }
            RadioStation(
                uuid = o.optString("stationuuid", ""),
                name = name,
                streamUrl = stream,
                favicon = o.optString("favicon", ""),
                homepage = o.optString("homepage", ""),
                tags = o.optString("tags", ""),
                country = o.optString("country", ""),
                countryCode = o.optString("countrycode", ""),
                language = o.optString("language", ""),
                codec = o.optString("codec", ""),
                bitrate = runCatching { o.optString("bitrate", "0").toInt() }.getOrDefault(0),
                votes = runCatching { o.optString("votes", "0").toInt() }.getOrDefault(0),
                clickCount = runCatching { o.optString("clickcount", "0").toInt() }.getOrDefault(0),
            )
        }
}
