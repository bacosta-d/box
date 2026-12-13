package com.bacosta.d.box.podcast

import com.bacosta.d.box.core.BoxAgents
import com.bacosta.d.box.core.BoxFormat
import com.bacosta.d.box.core.BoxHttp
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader

/**
 * 播客数据源。
 *
 * 「发现」沿用 podium（GPL-3.0, aimok04/podium）的三条 Apple Podcasts 接口：
 * - 搜索  https://itunes.apple.com/search?media=podcast&country=..&term=..
 * - 详情  https://itunes.apple.com/lookup?id=..           （拿 feedUrl）
 * - 榜单  https://itunes.apple.com/{cc}/rss/toppodcasts/limit=../.../json
 *
 * 订阅内容一律从 RSS / Atom feed 解析（Android 内置 XmlPullParser，无新依赖）。
 * 网络层用 core 的共享 OkHttp 客户端，JSON 用 org.json —— 与 box 其它工具一致。
 */
object PodcastApi {

    private val client = BoxHttp.withTimeouts(connectMs = 12_000, readMs = 25_000)

    /** 只保留中国大陆一个源；Apple 按国家码返回不同目录。 */
    val regions = listOf(PodcastRegion("cn", "中国大陆"))
    const val DEFAULT_REGION = "cn"

    /** Apple 官方分类 id（podium Genre）。 */
    val genres = listOf(
        "" to "全部",
        "1301" to "艺术",
        "1321" to "商业",
        "1303" to "喜剧",
        "1324" to "文化",
        "1304" to "教育",
        "1512" to "健康与健身",
        "1489" to "新闻",
        "1310" to "音乐",
        "1533" to "科学",
        "1545" to "体育",
        "1318" to "科技",
        "1488" to "真实犯罪",
        "1309" to "电视与电影",
    )

    // --------------------------------------------------------------- 发现 / 搜索

    /** 搜索节目。genreId 非空时按 Apple 分类过滤；offset/limit 用于滚动分页。 */
    fun search(
        term: String,
        region: String,
        genreId: String = "",
        offset: Int = 0,
        limit: Int = 24,
    ): List<PodcastPreview> {
        val genreParam = if (genreId.isBlank()) "" else "&genreId=${BoxFormat.urlEncode(genreId)}"
        val url = "https://itunes.apple.com/search" +
            "?media=podcast&entity=podcast&country=$region&limit=$limit&offset=$offset" +
            "&term=${BoxFormat.urlEncode(term)}$genreParam"
        val root = getJson(url) ?: return emptyList()
        val results = root.optJSONArray("results") ?: return emptyList()
        return (0 until results.length()).mapNotNull { i ->
            results.optJSONObject(i)?.let { parseSearchResult(it) }
        }
    }

    private fun parseSearchResult(o: JSONObject): PodcastPreview? {
        // 没有 feedUrl 的结果（音乐 track 之类）直接丢掉——订阅无从下手。
        val feed = o.optString("feedUrl", "").ifBlank { return null }
        val title = o.optString("collectionName", "").ifBlank { o.optString("trackName", "") }
            .ifBlank { return null }
        val image = o.optString("artworkUrl600", "").ifBlank { o.optString("artworkUrl100", "") }
        return PodcastPreview(
            fetchUrl = feed,
            title = title,
            author = o.optString("artistName", ""),
            imageUrl = image,
            description = o.optString("description", "").ifBlank { o.optString("releaseDate", "") },
            link = o.optString("collectionViewUrl", "").ifBlank { o.optString("trackViewUrl", "") },
            genre = o.optString("primaryGenreName", ""),
            language = o.optString("country", "").lowercase(),
        )
    }

    /**
     * 榜单。条目只有 Apple id（fetchUrl = itunes-lookup:<id>），
     * 真正订阅时用 [resolveFeedUrl] 换成 RSS 地址。
     */
    fun top(region: String, genreId: String = "", limit: Int = 200): List<PodcastPreview> {
        val genre = if (genreId.isBlank()) "" else "genre=$genreId/"
        val url = "https://itunes.apple.com/$region/rss/toppodcasts/limit=$limit/$genre" +
            "explicit=true/json"
        val root = getJson(url) ?: return emptyList()
        val entries = root.optJSONObject("feed")?.optJSONArray("entry") ?: return emptyList()
        return (0 until entries.length()).mapNotNull { i ->
            entries.optJSONObject(i)?.let { parseTopEntry(it) }
        }
    }

    private fun parseTopEntry(o: JSONObject): PodcastPreview? {
        val id = o.optJSONObject("id")?.optJSONObject("attributes")?.optString("im:id", "") ?: ""
        if (id.isBlank()) return null
        val images = o.optJSONArray("im:image")
        val image = if (images != null && images.length() > 0) {
            images.optJSONObject(images.length() - 1)?.optString("label", "") ?: ""
        } else ""
        val label = { key: String -> o.optJSONObject(key)?.optString("label", "") ?: "" }
        val href = o.optJSONObject("link")?.optJSONObject("attributes")?.optString("href", "") ?: ""
        val genre = o.optJSONObject("category")?.optJSONObject("attributes")?.optString("label", "") ?: ""
        return PodcastPreview(
            fetchUrl = "${PodcastPreview.LOOKUP_PREFIX}$id",
            title = label("im:name"),
            author = label("im:artist"),
            imageUrl = image,
            description = label("summary"),
            link = href,
            genre = genre,
        )
    }

    /** itunes-lookup:<id> → 真 feedUrl。普通 http(s) 地址原样返回。 */
    fun resolveFeedUrl(fetchUrl: String): String {
        if (!fetchUrl.startsWith(PodcastPreview.LOOKUP_PREFIX)) return fetchUrl
        val id = fetchUrl.removePrefix(PodcastPreview.LOOKUP_PREFIX)
        val root = getJson("https://itunes.apple.com/lookup?id=${BoxFormat.urlEncode(id)}") ?: return ""
        val results = root.optJSONArray("results") ?: return ""
        return results.optJSONObject(0)?.optString("feedUrl", "") ?: ""
    }

    // --------------------------------------------------------------- RSS / Atom

    /**
     * 拉取并解析 feed。带 If-None-Match / If-Modified-Since 做增量：
     * 服务端 304 时 [ParsedFeed.episodes] 为空，调用方据此跳过覆盖缓存。
     * 新增订阅传空 eTag/lastModified 即可走全量。
     */
    fun fetch(
        origin: String,
        eTag: String = "",
        lastModified: String = "",
    ): FetchResult {
        return try {
            val builder = Request.Builder()
                .url(origin)
                .header("User-Agent", BoxAgents.CHROME_DESKTOP)
                .header("Accept", "application/rss+xml, application/xml, text/xml, */*")
                .header("Accept-Encoding", "identity")
            if (eTag.isNotBlank()) builder.header("If-None-Match", eTag)
            if (lastModified.isNotBlank()) builder.header("If-Modified-Since", lastModified)
            client.newCall(builder.build()).execute().use { response ->
                if (response.code == 304) return FetchResult.NotModified
                if (!response.isSuccessful) {
                    return FetchResult.Error("HTTP ${response.code}")
                }
                val xml = response.body?.string().orEmpty()
                if (xml.isBlank()) return FetchResult.Error("feed 为空")

                // ★ 源站可能返回 HTML（403 拦截页、反爬页、登录页）而不是 RSS。
                // 直接喂给 XmlPullParser 会抛 「Unexpected < (START_DOCUMENT)」 这种
                // 看不懂的异常（实测小宇宙 feed.xyzfm.space 302 到一个 403 HTML 页）。
                // 解析前先判断正文根节点，给出明确原因，不再把 HTML 当 XML 解析。
                val head = xml.take(512).trimStart().lowercase()
                if (head.startsWith("<!doctype html") || head.startsWith("<html") ||
                    head.startsWith("<head") || head.contains("<title>403") ||
                    head.contains("<title>404")
                ) {
                    return FetchResult.Error("源站返回了网页而非订阅内容（可能被限制访问），无法订阅")
                }
                if (!head.startsWith("<?xml") && !head.startsWith("<rss") &&
                    !head.startsWith("<feed")
                ) {
                    return FetchResult.Error("订阅地址返回的不是有效的 RSS / Atom 内容")
                }

                val parsed = try {
                    parseFeed(xml)
                } catch (e: Exception) {
                    return FetchResult.Error("订阅内容格式错误，无法解析")
                }
                if (parsed.episodes.isEmpty() && parsed.title.isBlank()) {
                    return FetchResult.Error("订阅内容为空或格式不受支持")
                }
                FetchResult.Success(
                    parsed.copy(
                        eTag = response.header("ETag") ?: "",
                        lastModified = response.header("Last-Modified") ?: "",
                    )
                )
            }
        } catch (e: Exception) {
            FetchResult.Error(e.message ?: e.javaClass.simpleName)
        }
    }

    sealed interface FetchResult {
        data class Success(val feed: ParsedFeed) : FetchResult
        data object NotModified : FetchResult
        data class Error(val message: String) : FetchResult
    }

    /** 解析 RSS 2.0 / Atom。两个格式字段不同，分别走两条分支。 */
    fun parseFeed(xml: String): ParsedFeed {
        val parser = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }.newPullParser()
        parser.setInput(StringReader(xml))
        var inChannel = false
        var inItem = false
        var isAtom = false
        var channelTitle = ""; var channelAuthor = ""; var channelImage = ""
        var channelDesc = ""; var channelLink = ""; var channelLang = ""
        val episodes = mutableListOf<PodcastEpisode>()

        var epTitle = ""; var epGuid = ""; var epUrl = ""; var epDuration = 0L
        var epDate = ""; var epDesc = ""; var epImage = ""; var epMime = ""; var epSize = 0L
        var textTarget = "" // 当前要收集文本的字段名
        var imageTagIsChannel = false // <image> 是频道封面还是单集封面

        fun resetEpisode() {
            epTitle = ""; epGuid = ""; epUrl = ""; epDuration = 0L
            epDate = ""; epDesc = ""; epImage = ""; epMime = ""; epSize = 0L
        }
        fun finishEpisode() {
            if (epUrl.isBlank()) return
            episodes += PodcastEpisode(
                guid = epGuid.ifBlank { epUrl },
                title = epTitle.ifBlank { "未命名单集" },
                enclosureUrl = epUrl,
                durationSec = epDuration,
                pubDate = epDate,
                description = stripTags(epDesc).trim(),
                imageUrl = epImage,
                mimeType = epMime,
                fileSize = epSize,
            )
            resetEpisode()
        }

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val name = parser.name.lowercase()
                    when (name) {
                        "feed" -> { isAtom = true; inChannel = true }
                        "channel" -> inChannel = true
                        "item", "entry" -> { inItem = true; resetEpisode() }
                        "enclosure" -> {
                            epUrl = parser.getAttributeValue(null, "url") ?: ""
                            epMime = parser.getAttributeValue(null, "type") ?: ""
                            epSize = parser.getAttributeValue(null, "length")?.toLongOrNull() ?: 0L
                        }
                        "link" -> {
                            val rel = parser.getAttributeValue(null, "rel") ?: ""
                            val href = parser.getAttributeValue(null, "href") ?: ""
                            if (href.isNotBlank()) {
                                if (inItem && (rel == "enclosure" || rel.isEmpty()) && epUrl.isBlank()) {
                                    epUrl = href
                                    epMime = parser.getAttributeValue(null, "type") ?: ""
                                    epSize = parser.getAttributeValue(null, "length")?.toLongOrNull() ?: 0L
                                } else if (!inItem && (rel.isBlank() || rel == "alternate") && channelLink.isBlank()) {
                                    channelLink = href
                                }
                            } else if (!inItem) {
                                // <link>https://..</link>（RSS 频道主页常见写法）
                                textTarget = "chLink"
                            }
                        }
                        // namespaceAware=false 时 name 带前缀：itunes:image / media:thumbnail 都要认
                        "image", "itunes:image", "logo", "media:thumbnail" -> {
                            val href = parser.getAttributeValue(null, "href")
                            if (!href.isNullOrBlank()) {
                                if (inItem) epImage = href else channelImage = href
                            } else {
                                // <image><url>https://..</url></image>（RSS 频道封面常见写法）
                                imageTagIsChannel = !inItem
                                textTarget = "imageUrl"
                            }
                        }
                        "url" -> if (textTarget == "imageUrl") textTarget = "imageUrl"
                        else -> textTarget = when (name) {
                            "title" -> if (inItem) "epTitle" else "chTitle"
                            "itunes:author", "author", "managingeditor" ->
                                if (inItem) "" else "chAuthor"
                            "description", "summary", "itunes:summary", "content:encoded" ->
                                if (inItem) "epDesc" else "chDesc"
                            "language" -> if (!inItem) "chLang" else ""
                            "guid", "id" -> if (inItem) "epGuid" else ""
                            "pubdate", "published", "updated", "dc:date" -> if (inItem) "epDate" else ""
                            "itunes:duration", "duration" -> if (inItem) "epDuration" else ""
                            else -> ""
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    val text = parser.text?.trim().orEmpty()
                    if (text.isNotBlank()) when (textTarget) {
                        "chTitle" -> if (channelTitle.isBlank()) channelTitle = text
                        "chAuthor" -> if (channelAuthor.isBlank()) channelAuthor = text
                        "chDesc" -> if (channelDesc.length < text.length) channelDesc = text
                        "chLang" -> if (channelLang.isBlank()) channelLang = text
                        "chLink" -> if (channelLink.isBlank() && text.startsWith("http")) channelLink = text
                        "epTitle" -> if (epTitle.isBlank()) epTitle = text
                        "epGuid" -> if (epGuid.isBlank()) epGuid = text
                        "epDate" -> if (epDate.isBlank()) epDate = text
                        "epDesc" -> if (epDesc.length < text.length) epDesc = text
                        "epDuration" -> if (epDuration == 0L) epDuration = parseDuration(text)
                        "imageUrl" -> if (imageTagIsChannel) {
                            if (channelImage.isBlank() && text.startsWith("http")) channelImage = text
                        } else if (epImage.isBlank() && text.startsWith("http")) epImage = text
                    }
                }
                XmlPullParser.END_TAG -> {
                    val name = parser.name.lowercase()
                    when (name) {
                        "item", "entry" -> { finishEpisode(); inItem = false }
                        "channel", "feed" -> inChannel = false
                    }
                    if (name == "image" || name == "logo") imageTagIsChannel = false
                    textTarget = ""
                }
            }
            event = parser.next()
        }
        finishEpisode()

        return ParsedFeed(
            title = channelTitle,
            author = channelAuthor,
            imageUrl = channelImage,
            description = stripTags(channelDesc).trim(),
            link = channelLink,
            language = channelLang,
            episodes = episodes,
        )
    }

    /** "01:02:03" / "02:03" / "123" → 秒。 */
    private fun parseDuration(text: String): Long {
        val parts = text.trim().split(":")
        return runCatching {
            when (parts.size) {
                3 -> parts[0].toLong() * 3600 + parts[1].toLong() * 60 + parts[2].toDouble().toLong()
                2 -> parts[0].toLong() * 60 + parts[1].toDouble().toLong()
                1 -> text.trim().toDouble().toLong()
                else -> 0L
            }
        }.getOrDefault(0L)
    }

    private fun stripTags(html: String): String {
        if (!html.contains('<')) return html
        return html.replace(Regex("<[^>]+>"), " ")
            .replace("&nbsp;", " ").replace("&amp;", "&")
            .replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&#39;", "'")
            .replace(Regex("\\s+"), " ")
    }

    // --------------------------------------------------------------- 内部

    private fun getJson(url: String): JSONObject? {
        val body = getText(url) ?: return null
        if (body.isBlank() || !body.trimStart().startsWith("{")) return null
        return runCatching { JSONObject(body) }.getOrNull()
    }

    private fun getText(url: String): String? = try {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", BoxAgents.CHROME_DESKTOP)
            .header("Accept", "application/json, */*")
            .header("Accept-Encoding", "identity")
            .build()
        client.newCall(request).execute().use { r ->
            if (r.isSuccessful) r.body?.string().orEmpty() else null
        }
    } catch (e: Exception) {
        null
    }
}
