package com.bacosta.d.box.rss

import com.bacosta.d.box.core.BoxAgents
import com.bacosta.d.box.core.BoxHttp
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.IOException
import java.io.StringReader
import java.util.concurrent.TimeUnit
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import java.util.TimeZone

/**
 * RSS 阅读器的数据源。
 *
 * 只解析订阅本身的 RSS 2.0 / Atom 内容（Android 内置 XmlPullParser，无新依赖），
 * 网络层用 core 的共享 OkHttp 客户端。带 If-None-Match / If-Modified-Since 做增量，
 * 服务端 304 时不覆盖缓存。与播客工具的区别：这里盯的是 item 的 link 与正文，
 * 不要求 enclosure，所以普通资讯站点的 RSS 也能直接订阅。
 */
object RssApi {

    private val SCRIPT_STYLE = Regex("(?is)<(script|style)[^>]*>.*?</(?:script|style)>")
    private val BR_TAG = Regex("(?i)<br\\s*/?>")
    private val BLOCK_END = Regex("(?i)</(?:p|div|li|h[1-6]|tr|blockquote|section|article|header|footer|figure|figcaption)>")
    private val LI_TAG = Regex("(?i)<li[^>]*>")
    private val HTML_TAG = Regex("<[^>]+>")
    private val HSPACE = Regex("[ \\t\\u00A0]+")
    private val SPACED_NEWLINE = Regex(" *\\n *")
    private val MULTI_NEWLINE = Regex("\\n{3,}")
    private val DECIMAL_ENTITY = Regex("&#(\\d+);")
    private val HEX_ENTITY = Regex("&#[xX]([0-9a-fA-F]+);")

    private val client = BoxHttp.withTimeouts(connectMs = 12_000, readMs = 25_000)

    private const val MAX_CONTENT_CHARS = 60_000
    private const val MAX_HTML_CHARS = 120_000

    sealed interface FetchResult {
        data class Success(val feed: ParsedRssFeed) : FetchResult
        data object NotModified : FetchResult
        data class Error(val message: String) : FetchResult
    }

    /** RSSHub 公共镜像：plink.anyfeeder.com 已长期返回旧缓存，刷新时并行请求可用镜像。 */
    private val RSSHUB_MIRRORS = listOf(
        "https://rsshub.rssforever.com",
        "https://hub.slarker.me",
        "https://rsshub.ktachibana.party",
        "https://rss.injahow.cn",
    )

    /** 喷嚏网自己提供了 RSS，比已下线的 RSSHub 路由更可靠。 */
    private const val DAPENTI_DIRECT_FEED = "https://www.dapenti.com/blog/rss2.asp?name=xilei"

    /**
     * 可并行尝试的回退地址（不包含原地址，避免旧缓存抢先返回）。
     * 订阅 id 仍保持原地址，已读 / 收藏不受影响。
     */
    private fun fallbackFeedUrls(origin: String): List<String> {
        val uri = runCatching { java.net.URI(origin) }.getOrNull() ?: return emptyList()
        if (uri.host.orEmpty().lowercase() != "plink.anyfeeder.com") return emptyList()
        val path = uri.rawPath.orEmpty().trimStart('/')
        if (path == "dapenti/xilei") return listOf(DAPENTI_DIRECT_FEED)
        if (path.isEmpty()) return emptyList()
        val query = uri.rawQuery?.takeIf { it.isNotBlank() }?.let { "?$it" }.orEmpty()
        return RSSHUB_MIRRORS.map { base -> "$base/$path$query" }
    }

    /**
     * 拉取并解析 feed。新增订阅传空 eTag/lastModified 走全量；
     * 刷新时带上上次的校验头，服务端 304 返回 [FetchResult.NotModified]。
     * 对已失效的 RSSHub 代理域名会并行请求可用镜像，取最先返回的有效源，
     * 避免逐个等待超时导致刷新很慢。
     */
    suspend fun fetch(origin: String, eTag: String = "", lastModified: String = ""): FetchResult {
        val preferred = fallbackFeedUrls(origin)
        if (preferred.isEmpty()) return fetchOnce(origin, eTag, lastModified)
        val raced = raceOnce(preferred, eTag, lastModified)
        if (raced != null) return raced
        // 所有镜像都不可用时，最后再试原地址，至少保留原有缓存内容。
        return fetchOnce(origin, eTag, lastModified)
    }

    private fun buildRequest(url: String, eTag: String, lastModified: String): Request {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", BoxAgents.CHROME_DESKTOP)
            .header(
                "Accept",
                "application/rss+xml, application/atom+xml, application/xml, text/xml, */*",
            )
        if (eTag.isNotBlank()) builder.header("If-None-Match", eTag)
        if (lastModified.isNotBlank()) builder.header("If-Modified-Since", lastModified)
        return builder.build()
    }

    private fun parseResponse(response: Response): FetchResult {
        if (response.code == 304) return FetchResult.NotModified
        if (!response.isSuccessful) return FetchResult.Error("HTTP ${response.code}")
        val xml = response.body?.string().orEmpty()
        if (xml.isBlank()) return FetchResult.Error("订阅内容为空")

        // 源站可能返回 HTML（403 拦截页、登录页）而不是 feed，先识别出来，
        // 避免把它丢给 XmlPullParser 后抛看不懂的解析异常。
        // 去掉 UTF-8 BOM 与根节点前的空白，XML 声明必须紧贴根节点。
        val body = xml.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        val head = body.take(512).lowercase()
        if (head.startsWith("<!doctype html") || head.startsWith("<html") ||
            head.startsWith("<head") || head.contains("<title>403") ||
            head.contains("<title>404")
        ) {
            return FetchResult.Error("源站返回了网页而非订阅内容（可能被限制访问）")
        }
        if (!head.startsWith("<?xml") && !head.startsWith("<rss") &&
            !head.startsWith("<feed") && !head.startsWith("<!--") &&
            !head.startsWith("<!doctype") && !head.startsWith("<rdf")
        ) {
            return FetchResult.Error("地址返回的不是有效的 RSS / Atom 内容")
        }

        val parsed = try {
            parseFeed(body)
        } catch (_: Exception) {
            // 一些站点会在 XML 里留裸 & 或 &nbsp; 这类 HTML 实体，
            // 严格 XML 解析器会直接拒绝；失败后清洗一遍再试。
            try {
                parseFeed(sanitizeXml(body))
            } catch (_: Exception) {
                return FetchResult.Error("订阅内容格式错误，无法解析")
            }
        }
        if (parsed.articles.isEmpty() && parsed.title.isBlank()) {
            return FetchResult.Error("订阅内容为空或格式不受支持")
        }
        return FetchResult.Success(
            parsed.copy(
                eTag = response.header("ETag") ?: "",
                lastModified = response.header("Last-Modified") ?: "",
            ),
        )
    }

    private fun fetchOnce(url: String, eTag: String, lastModified: String): FetchResult {
        return try {
            client.newCall(buildRequest(url, eTag, lastModified)).execute().use(::parseResponse)
        } catch (e: Exception) {
            FetchResult.Error(e.message ?: e.javaClass.simpleName)
        }
    }

    /** 并行请求多个候选源，先拿到有效订阅或 304 就取消其余请求；全部失败返回 null。 */
    private suspend fun raceOnce(
        urls: List<String>,
        eTag: String,
        lastModified: String,
    ): FetchResult? = coroutineScope {
        val results = Channel<FetchResult>(Channel.UNLIMITED)
        val calls = urls.map { url ->
            val call = client.newCall(buildRequest(url, eTag, lastModified))
            call.timeout().timeout(10, TimeUnit.SECONDS)
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    results.trySend(FetchResult.Error(e.message ?: e.javaClass.simpleName))
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = try {
                        response.use(::parseResponse)
                    } catch (e: Exception) {
                        FetchResult.Error(e.message ?: e.javaClass.simpleName)
                    }
                    results.trySend(result)
                }
            })
            call
        }
        try {
            repeat(urls.size) {
                when (val result = results.receive()) {
                    is FetchResult.Success -> return@coroutineScope result
                    FetchResult.NotModified -> return@coroutineScope result
                    is FetchResult.Error -> Unit
                }
            }
            null
        } finally {
            calls.forEach { it.cancel() }
            results.close()
        }
    }

    /** 解析 RSS 2.0 / Atom。字段不同，但都用同一条状态机收文本。 */
    fun parseFeed(xml: String): ParsedRssFeed {
        val parser = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }.newPullParser()
        parser.setInput(StringReader(xml))

        var inItem = false
        var feedTitle = ""
        var feedLink = ""
        var feedDesc = ""
        var depth = 0

        var itemTitle = ""
        var itemLink = ""
        var itemGuid = ""
        var itemAuthor = ""
        var itemDate = ""
        var itemContent = ""
        var itemSummary = ""
        var itemImage = ""

        val articles = mutableListOf<RssArticle>()

        // 文本捕获栈：栈顶正在收集某个标签内的全部文本（含嵌套标签的文本）。
        // Atom 的 <content type="xhtml"> 里会再套一层 <div>，只把文字接在同一个
        // 捕获帧上，不被内层标签打断。
        class Capture(val tag: String, val depth: Int, val field: String, val sb: StringBuilder)

        val captures = ArrayDeque<Capture>()

        fun resetItem() {
            itemTitle = ""; itemLink = ""; itemGuid = ""; itemAuthor = ""
            itemDate = ""; itemContent = ""; itemSummary = ""; itemImage = ""
        }

        fun finalizeCapture(c: Capture) {
            val text = c.sb.toString().trim()
            if (text.isEmpty()) return
            when (c.field) {
                "feedTitle" -> if (feedTitle.isBlank()) feedTitle = text
                "feedDesc" -> if (text.length > feedDesc.length) feedDesc = text
                "link" -> {
                    if (text.startsWith("http")) {
                        if (inItem) {
                            if (itemLink.isBlank()) itemLink = text
                        } else if (feedLink.isBlank()) {
                            feedLink = text
                        }
                    }
                }
                "itemTitle" -> if (itemTitle.isBlank()) itemTitle = text
                "itemGuid" -> if (itemGuid.isBlank()) itemGuid = text
                "itemDate" -> if (itemDate.isBlank()) itemDate = text
                "itemAuthor" -> if (itemAuthor.isBlank()) itemAuthor = text
                "itemSummary" -> if (text.length > itemSummary.length) itemSummary = text
                "itemContent" -> if (text.length > itemContent.length) itemContent = text
            }
        }

        fun finishItem() {
            if (itemTitle.isBlank() && itemLink.isBlank()) {
                resetItem()
                return
            }
            val rawContent = itemContent.ifBlank { itemSummary }
            val plainContent = htmlToText(rawContent).take(MAX_CONTENT_CHARS)
            val plainSummary = htmlToText(itemSummary.ifBlank { itemContent }).take(300)
            val uid = itemGuid.ifBlank {
                itemLink.ifBlank { (itemTitle + "|" + itemDate).hashCode().toUInt().toString(16) }
            }
            articles += RssArticle(
                uid = uid,
                title = itemTitle.ifBlank { "（无标题）" },
                link = itemLink,
                author = itemAuthor,
                pubDate = itemDate,
                timestamp = parseDate(itemDate),
                summary = plainSummary,
                content = plainContent,
                contentHtml = rawContent.take(MAX_HTML_CHARS),
                imageUrl = itemImage,
            )
            resetItem()
        }

        fun isRichField(field: String) =
            field == "itemContent" || field == "itemSummary" || field == "feedDesc"

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    depth++
                    val name = parser.name.lowercase()
                    val richActive = captures.any { isRichField(it.field) }
                    when (name) {
                        "item", "entry" -> { inItem = true; resetItem() }
                        "enclosure" -> {
                            if (inItem) {
                                val url = parser.getAttributeValue(null, "url").orEmpty()
                                if (url.isNotBlank() && itemImage.isBlank()) itemImage = url
                            }
                        }
                        "media:thumbnail", "media:content", "itunes:image" -> {
                            if (inItem) {
                                val url = parser.getAttributeValue(null, "url")
                                    ?: parser.getAttributeValue(null, "href").orEmpty()
                                if (!url.isNullOrBlank() && itemImage.isBlank()) itemImage = url
                            }
                        }
                        "link" -> {
                            val href = parser.getAttributeValue(null, "href")
                            val rel = (parser.getAttributeValue(null, "rel") ?: "").lowercase()
                            if (!href.isNullOrBlank()) {
                                if (inItem) {
                                    if (itemLink.isBlank() && (rel.isEmpty() || rel == "alternate")) {
                                        itemLink = href
                                    }
                                } else if (feedLink.isBlank() && (rel.isEmpty() || rel == "alternate")) {
                                    feedLink = href
                                }
                            } else if (!richActive) {
                                // RSS 的 <link>https://..</link>
                                captures.addLast(Capture("link", depth, "link", StringBuilder()))
                            }
                        }
                        else -> {
                            if (!richActive) {
                                val field = when (name) {
                                    "title" -> if (inItem) "itemTitle" else "feedTitle"
                                    "description", "summary", "subtitle" ->
                                        if (inItem) "itemSummary" else "feedDesc"
                                    "content", "content:encoded" -> if (inItem) "itemContent" else ""
                                    "guid", "id" -> if (inItem) "itemGuid" else ""
                                    "pubdate", "published", "updated", "dc:date" ->
                                        if (inItem) "itemDate" else ""
                                    "author", "dc:creator", "creator", "name" ->
                                        if (inItem) "itemAuthor" else ""
                                    else -> ""
                                }
                                if (field.isNotEmpty()) {
                                    captures.addLast(Capture(name, depth, field, StringBuilder()))
                                }
                            }
                        }
                    }
                }
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> {
                    captures.lastOrNull()?.sb?.append(parser.text.orEmpty())
                }
                XmlPullParser.END_TAG -> {
                    val name = parser.name.lowercase()
                    if (name == "item" || name == "entry") {
                        while (captures.isNotEmpty()) finalizeCapture(captures.removeLast())
                        finishItem()
                        inItem = false
                    } else {
                        val top = captures.lastOrNull()
                        if (top != null && top.tag == name && top.depth == depth) {
                            finalizeCapture(captures.removeLast())
                        }
                    }
                    depth--
                }
            }
            event = parser.next()
        }
        finishItem()

        return ParsedRssFeed(
            title = feedTitle,
            siteLink = feedLink,
            description = htmlToText(feedDesc).take(1000),
            articles = articles,
        )
    }

    // --------------------------------------------------------------- 日期 / 纯文本

    private val DATE_PATTERNS = listOf(
        "EEE, dd MMM yyyy HH:mm:ss Z",
        "EEE, dd MMM yyyy HH:mm:ss z",
        "EEE, dd MMM yyyy HH:mm Z",
        "dd MMM yyyy HH:mm:ss Z",
        "yyyy-MM-dd HH:mm:ss",
        "yyyy/MM/dd HH:mm:ss",
    )

    /** RFC 822 / ISO 8601 / 常见日期串 → epoch 毫秒；认不出返回 0。 */
    fun parseDate(raw: String): Long {
        val s = raw.trim()
        if (s.isEmpty()) return 0L
        runCatching { return OffsetDateTime.parse(s).toInstant().toEpochMilli() }
        runCatching { return ZonedDateTime.parse(s).toInstant().toEpochMilli() }
        runCatching { return Instant.parse(s).toEpochMilli() }
        runCatching {
            return LocalDateTime.parse(s).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }
        for (pattern in DATE_PATTERNS) {
            runCatching {
                val fmt = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("GMT")
                }
                val d = fmt.parse(s)
                if (d != null) return d.time
            }
        }
        return 0L
    }

    private val XML_ENTITY_OK = setOf("amp", "lt", "gt", "quot", "apos")
    private val HTML_ENTITY_CODES = mapOf(
        "nbsp" to 160, "ensp" to 8194, "emsp" to 8195, "thinsp" to 8201,
        "ndash" to 8211, "mdash" to 8212, "hellip" to 8230,
        "lsquo" to 8216, "rsquo" to 8217, "ldquo" to 8220, "rdquo" to 8221,
        "middot" to 183, "bull" to 8226, "copy" to 169, "reg" to 174, "trade" to 8482,
        "times" to 215, "divide" to 247, "deg" to 176, "plusmn" to 177,
        "laquo" to 171, "raquo" to 187, "euro" to 8364, "pound" to 163, "yen" to 165,
        "sect" to 167, "para" to 182, "frac12" to 189, "frac14" to 188, "frac34" to 190,
    )

    /** 宽松修复常见不合规 XML：裸 &、HTML 命名实体与非法控制字符，CDATA 原样保留。 */
    private fun sanitizeXml(xml: String): String {
        val sb = StringBuilder(xml.length + 64)
        var i = 0
        val n = xml.length
        while (i < n) {
            if (xml.startsWith("<![CDATA[", i)) {
                val end = xml.indexOf("]]>", i + 9)
                if (end < 0) {
                    sb.append(xml, i, n)
                    break
                }
                sb.append(xml, i, end + 3)
                i = end + 3
                continue
            }
            val c = xml[i]
            if (c == '&') {
                val semi = xml.indexOf(';', i + 1)
                if (semi in (i + 2) until minOf(n, i + 40)) {
                    val token = xml.substring(i + 1, semi)
                    val valid = when {
                        token.startsWith("#x") || token.startsWith("#X") ->
                            token.length > 2 && token.substring(2).all {
                                it.isDigit() || it.lowercaseChar() in 'a'..'f'
                            }
                        token.startsWith("#") ->
                            token.length > 1 && token.substring(1).all { it.isDigit() }
                        else -> token in XML_ENTITY_OK
                    }
                    if (valid) {
                        sb.append(xml, i, semi + 1)
                        i = semi + 1
                        continue
                    }
                    val named = token.lowercase()
                    if (!token.startsWith("#") && named in HTML_ENTITY_CODES) {
                        sb.append("&#").append(HTML_ENTITY_CODES.getValue(named)).append(';')
                        i = semi + 1
                        continue
                    }
                }
                sb.append("&amp;")
                i += 1
                continue
            }
            val code = c.code
            if (code < 0x20 && c != '\t' && c != '\n' && c != '\r') {
                i += 1
                continue
            }
            sb.append(c)
            i += 1
        }
        return sb.toString()
    }

    /** 把 feed 里的 HTML / CDATA 正文转成可读纯文本，保留段落换行。 */
    fun htmlToText(html: String): String {
        if (html.isBlank()) return ""
        if (!html.contains('<') && !html.contains('&')) return html.trim()
        var s = html
        s = s.replace(SCRIPT_STYLE, " ")
        s = s.replace(BR_TAG, "\n")
        s = s.replace(BLOCK_END, "\n\n")
        s = s.replace(LI_TAG, "• ")
        s = s.replace(HTML_TAG, "")
        s = decodeEntities(s)
        s = s.replace(HSPACE, " ")
        s = s.replace(SPACED_NEWLINE, "\n")
        s = s.replace(MULTI_NEWLINE, "\n\n")
        return s.trim()
    }

    private fun decodeEntities(input: String): String {
        var s = input
            .replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&apos;", "'")
            .replace("&nbsp;", " ")
        s = DECIMAL_ENTITY.replace(s) { m ->
            m.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value
        }
        s = HEX_ENTITY.replace(s) { m ->
            m.groupValues[1].toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: m.value
        }
        s = s.replace("&amp;", "&")
        return s
    }
}
