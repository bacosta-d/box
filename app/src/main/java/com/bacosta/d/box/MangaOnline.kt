package com.bacosta.d.box

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

internal enum class RemoteMangaSource(val label: String) {
    KUAIKAN("快看漫画"),
    DONGMAN("咚漫"),
}

internal data class RemoteComic(
    val source: RemoteMangaSource,
    val id: String,
    val title: String,
    val author: String = "",
    val cover: String = "",
    val subtitle: String = "",
)

internal data class RemoteSearchPage(
    val comics: List<RemoteComic>,
    val hasMore: Boolean,
)

internal data class RemoteChapter(
    val id: String,
    val title: String,
    val locked: Boolean = false,
)

internal data class RemoteComicDetail(
    val source: RemoteMangaSource,
    val comic: RemoteComic,
    val title: String,
    val cover: String,
    val author: String,
    val description: String,
    val chapters: List<RemoteChapter>,
)

internal object MangaHttp {
    private const val UA =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun get(url: String, headers: Map<String, String> = emptyMap()): String {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.5")
        headers.forEach { (k, v) -> if (v.isNotBlank()) builder.header(k, v) }
        client.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            return resp.body?.string() ?: error("响应为空")
        }
    }

    fun bytes(url: String, referer: String = ""): ByteArray {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
        if (referer.isNotBlank()) builder.header("Referer", referer)
        client.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            return resp.body?.bytes() ?: error("空图片")
        }
    }
}

internal object MangaRemote {
    private const val KUAIKAN_BASE = "https://www.kuaikanmanhua.com"
    private const val DONGMAN_BASE = "https://www.dongmanmanhua.cn"
    private const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    private fun enc(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    fun browse(source: RemoteMangaSource, page: Int): RemoteSearchPage = when (source) {
        RemoteMangaSource.KUAIKAN -> kuaikanBrowse(page)
        RemoteMangaSource.DONGMAN -> dongmanBrowse()
    }

    fun search(source: RemoteMangaSource, keyword: String, page: Int): RemoteSearchPage = when (source) {
        RemoteMangaSource.KUAIKAN -> kuaikanSearch(keyword, page)
        RemoteMangaSource.DONGMAN -> dongmanSearch(keyword)
    }

    fun detail(comic: RemoteComic): RemoteComicDetail = when (comic.source) {
        RemoteMangaSource.KUAIKAN -> kuaikanDetail(comic)
        RemoteMangaSource.DONGMAN -> dongmanDetail(comic)
    }

    fun chapterPages(
        detail: RemoteComicDetail,
        chapter: RemoteChapter,
    ): List<MangaPageRef.RemotePage> = when (detail.source) {
        RemoteMangaSource.KUAIKAN -> kuaikanPages(detail, chapter)
        RemoteMangaSource.DONGMAN -> dongmanPages(detail, chapter)
    }

    // ---------- 快看漫画 ----------

    private fun kuaikanSearch(keyword: String, page: Int): RemoteSearchPage {
        val offset = (page - 1).coerceAtLeast(0) * 20
        val url = "https://api.kkmh.com/v1/search/topic?q=${enc(keyword)}&since=$offset&size=20"
        val root = JSONObject(MangaHttp.get(url, mapOf("Referer" to "$KUAIKAN_BASE/")))
        if (root.optInt("code", 200) != 200) error(root.optString("message", "搜索失败"))
        val data = root.optJSONObject("data") ?: return RemoteSearchPage(emptyList(), false)
        val hit = data.optJSONArray("hit") ?: return RemoteSearchPage(emptyList(), false)
        val list = ArrayList<RemoteComic>()
        for (i in 0 until hit.length()) {
            val o = hit.optJSONObject(i) ?: continue
            val id = o.optString("id")
            val title = o.optString("title")
            if (id.isBlank() || title.isBlank()) continue
            val cover = o.optString("vertical_image_url").ifBlank { o.optString("cover_image_url") }
            val author = o.optJSONObject("user")?.optString("nickname").orEmpty()
            list.add(
                RemoteComic(
                    source = RemoteMangaSource.KUAIKAN,
                    id = id,
                    title = title,
                    author = author,
                    cover = cover,
                    subtitle = author,
                ),
            )
        }
        val total = data.optInt("total", root.optInt("total", 0))
        val hasMore = hit.length() >= 20 && (total <= 0 || page * 20 < total)
        return RemoteSearchPage(list, hasMore)
    }

    private fun kuaikanBrowse(page: Int): RemoteSearchPage {
        val url = "$KUAIKAN_BASE/tag/0?region=1&pays=0&state=0&sort=2&page=$page"
        val html = MangaHttp.get(url, mapOf("User-Agent" to DESKTOP_UA, "Referer" to "$KUAIKAN_BASE/"))
        val data = nuxtData0(html) ?: error("网页数据格式异常")
        val rows = asList(data["dataList"]) ?: emptyList<Any?>()
        val list = ArrayList<RemoteComic>()
        for (row in rows) {
            val m = asMap(row) ?: continue
            val id = asString(m["id"])
            val title = asString(m["title"])
            if (id.isBlank() || title.isBlank()) continue
            val cover = asString(m["vertical_image_url"]).ifBlank { asString(m["cover_image_url"]) }
            val author = asString(m["author_name"]).ifBlank {
                asMap(m["user"])?.let { asString(it["nickname"]) }.orEmpty()
            }
            val latest = asString(m["latest_comic_title"])
            list.add(
                RemoteComic(
                    source = RemoteMangaSource.KUAIKAN,
                    id = id,
                    title = title,
                    author = author,
                    cover = cover,
                    subtitle = if (latest.isNotBlank()) "最新：$latest" else author,
                ),
            )
        }
        return RemoteSearchPage(list, list.isNotEmpty())
    }

    private fun kuaikanDetail(comic: RemoteComic): RemoteComicDetail {
        val html = MangaHttp.get(
            "https://m.kuaikanmanhua.com/mobile/${comic.id}/list/",
            mapOf("Referer" to "$KUAIKAN_BASE/"),
        )
        val data = nuxtData0(html) ?: error("漫画详情格式异常")
        val resData = asMap(asMap(data["res"])?.get("data"))
        val topic = asMap(data["topicInfo"])
            ?: asMap(resData?.get("topic_info"))
            ?: asMap(asMap(data["topic_info"]))
            ?: error("漫画详情格式异常")
        val title = asString(topic["title"]).ifBlank { comic.title }
        val cover = asString(topic["cover_image_url"]).ifBlank {
            asString(topic["vertical_image_url"]).ifBlank { comic.cover }
        }
        val description = asString(topic["description"])
        val authorList = asList(topic["related_author"])?.mapNotNull { item ->
            asMap(item)?.let { asString(it["nickname"]) }?.takeIf { it.isNotBlank() }
        }.orEmpty()
        val author = authorList.distinct().joinToString(" / ").ifBlank {
            comic.author.ifBlank {
                (asList(topic["category"])?.mapNotNull { it as? String }.orEmpty()).joinToString(" / ")
            }
        }
        val rawChapters = asList(data["comicList"])
            ?: asList(data["comics"])
            ?: asList(topic["comics"])
            ?: asList(resData?.get("comics"))
            ?: emptyList<Any?>()
        val chapters = ArrayList<RemoteChapter>()
        for (item in rawChapters) {
            val m = asMap(item) ?: continue
            val id = asString(m["id"])
            val name = asString(m["title"])
            if (id.isBlank() || name.isBlank()) continue
            val locked = m["locked"] == true ||
                m["need_vip"] == true ||
                m["needVip"] == true ||
                m["is_pay_comic"] == true ||
                m["isPayComic"] == true ||
                m["vip_exclusive"] == true
            chapters.add(RemoteChapter(id, name, locked))
        }
        if (chapters.isEmpty()) error("该漫画暂无可读章节")
        return RemoteComicDetail(
            source = RemoteMangaSource.KUAIKAN,
            comic = comic.copy(title = title, author = author, cover = cover),
            title = title,
            cover = cover,
            author = author,
            description = description,
            chapters = chapters,
        )
    }

    private fun kuaikanPages(
        detail: RemoteComicDetail,
        chapter: RemoteChapter,
    ): List<MangaPageRef.RemotePage> {
        val url = "$KUAIKAN_BASE/webs/comic-next/${chapter.id}"
        val html = MangaHttp.get(
            url,
            mapOf("Referer" to "$KUAIKAN_BASE/web/topic/${detail.comic.id}/"),
        )
        val data = nuxtData0(html) ?: error("章节数据格式异常")
        val resData = asMap(asMap(data["res"])?.get("data"))
        val info = asMap(resData?.get("comic_info"))
            ?: asMap(resData?.get("comicInfo"))
            ?: asMap(data["comicInfo"])
            ?: error("章节数据格式异常")
        val locked = info["locked"] == true ||
            info["need_vip"] == true ||
            info["needVip"] == true ||
            info["is_pay_comic"] == true ||
            info["isPayComic"] == true
        if (locked) error("该章节需要登录或付费")
        val raw = asList(info["comic_images"]) ?: asList(info["comicImages"]) ?: emptyList<Any?>()
        val images = raw.mapNotNull { item ->
            val m = asMap(item) ?: return@mapNotNull null
            asString(m["url1280"]).ifBlank { asString(m["url"]) }.takeIf { it.isNotBlank() }
        }
        if (images.isEmpty()) error("章节没有图片")
        return images.map { MangaPageRef.RemotePage(it, url) }
    }

    // ---------- 咚漫 ----------

    private fun dongmanNormalizeUrl(raw: String): String {
        var u = raw.trim()
        if (u.startsWith("//")) u = "https:$u"
        if (u.startsWith("/")) u = "$DONGMAN_BASE$u"
        if (u.startsWith("http://") && u.contains("dongmanmanhua.cn")) u = "https" + u.substring(4)
        return u
    }

    private fun parseDongmanCards(html: String, selector: String): List<RemoteComic> {
        val doc = Jsoup.parse(html)
        val out = LinkedHashMap<String, RemoteComic>()
        val nodes = doc.select(selector)
        for (li in nodes) {
            val link = li.selectFirst("a.card_item") ?: li.selectFirst("a") ?: continue
            val id = li.attr("data-title-no").ifBlank {
                Regex("title[_-]?no=(\\d+)").find(link.attr("href"))?.groupValues?.get(1).orEmpty()
            }
            if (id.isBlank()) continue
            val title = li.selectFirst(".subj")?.text()?.trim().orEmpty().ifBlank {
                link.attr("title").trim().ifBlank {
                    li.selectFirst("img")?.attr("alt").orEmpty().trim()
                }
            }
            if (title.isBlank()) continue
            val img = li.selectFirst("img")
            val coverRaw = img?.attr("data-original").orEmpty().ifBlank {
                img?.attr("data-src").orEmpty().ifBlank { img?.attr("src").orEmpty() }
            }
            val author = li.selectFirst(".author")?.text()?.trim().orEmpty()
            out.putIfAbsent(
                id,
                RemoteComic(
                    source = RemoteMangaSource.DONGMAN,
                    id = id,
                    title = title,
                    author = author,
                    cover = dongmanNormalizeUrl(coverRaw),
                    subtitle = author,
                ),
            )
        }
        return out.values.toList()
    }

    private fun dongmanSearch(keyword: String): RemoteSearchPage {
        val html = MangaHttp.get(
            "$DONGMAN_BASE/search?keyword=${enc(keyword)}",
            mapOf("Referer" to "$DONGMAN_BASE/"),
        )
        var list = parseDongmanCards(html, ".card_wrap.search li[data-title-no]")
        if (list.isEmpty()) list = parseDongmanCards(html, "li[data-title-no]")
        return RemoteSearchPage(list, false)
    }

    private fun dongmanBrowse(): RemoteSearchPage {
        val html = MangaHttp.get("$DONGMAN_BASE/", mapOf("Referer" to "$DONGMAN_BASE/"))
        val list = parseDongmanCards(html, "li[data-title-no]")
        return RemoteSearchPage(list.take(24), false)
    }

    private fun dongmanDetail(comic: RemoteComic): RemoteComicDetail {
        val html = MangaHttp.get(
            "$DONGMAN_BASE/episodeList?titleNo=${enc(comic.id)}",
            mapOf("Referer" to "$DONGMAN_BASE/"),
        )
        val doc = Jsoup.parse(html)
        val header = doc.selectFirst(".detail_header")
        val title = header?.selectFirst("h1.subj")?.text()?.trim().orEmpty().ifBlank {
            doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim().orEmpty()
        }.ifBlank { comic.title }
        val description = doc.selectFirst("meta[name=description]")?.attr("content")?.trim().orEmpty()
        val coverRaw = doc.selectFirst("meta[property=og:image]")?.attr("content")?.trim().orEmpty()
            .ifBlank {
                header?.selectFirst(".thmb img")?.attr("src")?.trim().orEmpty()
            }
        val cover = dongmanNormalizeUrl(coverRaw).ifBlank { comic.cover }
        val authors = header?.select(".author")?.mapNotNull { el ->
            el.ownText().trim().ifBlank {
                el.text().replace("作家信息", "").trim()
            }.takeIf { it.isNotBlank() }
        }.orEmpty().distinct()
        val author = authors.joinToString(" / ").ifBlank { comic.author }
        val rawChapters = doc.select("#_listUl li[data-episode-no]").mapNotNull { li ->
            val epId = li.attr("data-episode-no").trim()
            if (epId.isBlank()) return@mapNotNull null
            val name = li.selectFirst(".subj")?.text()?.trim().orEmpty().ifBlank { "第${epId}话" }
            RemoteChapter(epId, name)
        }.distinctBy { it.id }.sortedWith(
            compareBy<RemoteChapter>({ it.id.toIntOrNull() ?: Int.MAX_VALUE }, { it.id }),
        )
        if (rawChapters.isEmpty()) error("该漫画暂无可读章节")
        return RemoteComicDetail(
            source = RemoteMangaSource.DONGMAN,
            comic = comic.copy(title = title, author = author, cover = cover),
            title = title,
            cover = cover,
            author = author,
            description = description,
            chapters = rawChapters,
        )
    }

    private fun dongmanPages(
        detail: RemoteComicDetail,
        chapter: RemoteChapter,
    ): List<MangaPageRef.RemotePage> {
        val html = MangaHttp.get(
            "$DONGMAN_BASE/viewer?titleNo=${enc(detail.comic.id)}&episodeNo=${enc(chapter.id)}",
            mapOf("Referer" to "$DONGMAN_BASE/"),
        )
        val doc = Jsoup.parse(html)
        var images = doc.select("#_imageList img._images").mapNotNull { img ->
            val raw = img.attr("data-url").ifBlank {
                img.attr("data-original").ifBlank { img.attr("src") }
            }
            dongmanNormalizeUrl(raw).takeIf { it.isNotBlank() }
        }
        if (images.isEmpty()) {
            images = doc.select("img._images").mapNotNull { img ->
                val raw = img.attr("data-url").ifBlank {
                    img.attr("data-original").ifBlank { img.attr("src") }
                }
                dongmanNormalizeUrl(raw).takeIf { it.isNotBlank() }
            }
        }
        if (images.isEmpty()) error("章节没有图片")
        return images.map { MangaPageRef.RemotePage(it, "$DONGMAN_BASE/") }
    }

    // ---------- Nuxt 页面数据解析 ----------

    private fun nuxtData0(html: String): Map<String, Any?>? {
        val raw = Regex("""<script\b[^>]*>\s*(window\.__NUXT__=[\s\S]*?)</script>""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)?.trim() ?: error("网页数据格式异常")
        val prefix = Regex("""^window\.__NUXT__=\(function\(([^)]*)\)\{""").find(raw)
            ?: error("网页数据格式异常")
        val end = raw.lastIndexOf("}(")
        if (end < prefix.value.length) error("网页数据格式异常")
        val argsPart = raw.substring(end + 2).replace(Regex("""\)\);?\s*$"""), "")
        val args = NuxtPayloadParser("[$argsPart]", mutableMapOf()).value() as? List<*>
            ?: error("网页数据参数异常")
        val names = if (prefix.groupValues[1].isNotBlank()) {
            prefix.groupValues[1].split(",").map { it.trim() }.filter { it.isNotEmpty() }
        } else {
            emptyList()
        }
        if (names.size != args.size) error("网页数据参数不匹配")
        val vars = HashMap<String, Any?>()
        names.forEachIndexed { index, name -> vars[name] = args[index] }
        val body = raw.substring(prefix.value.length, end)
        val result = NuxtPayloadParser(body, vars).readBody() as? Map<*, *>
            ?: error("网页数据内容异常")
        val data = result["data"] as? List<*> ?: return null
        return asMap(data.firstOrNull())
    }

    private fun asMap(value: Any?): Map<String, Any?>? {
        @Suppress("UNCHECKED_CAST")
        return value as? Map<String, Any?>
    }

    private fun asList(value: Any?): List<*>? = value as? List<*>

    private fun asString(value: Any?): String = when (value) {
        null -> ""
        is String -> value
        is Number -> {
            val d = value.toDouble()
            if (d.isFinite() && d == d.toLong().toDouble()) d.toLong().toString() else value.toString()
        }
        else -> value.toString()
    }

    private class NuxtPayloadParser(
        private val src: String,
        private val values: MutableMap<String, Any?>,
    ) {
        private var pos = 0
        private var next: String = scan()

        private fun scan(): String {
            while (pos < src.length && src[pos].isWhitespace()) pos++
            if (pos >= src.length) return ""
            val start = pos
            val c = src[pos]
            when {
                c == '"' -> {
                    pos++
                    while (pos < src.length) {
                        val ch = src[pos++]
                        if (ch == '\\') {
                            if (pos < src.length) pos++
                        } else if (ch == '"') {
                            break
                        }
                    }
                    return src.substring(start, pos)
                }
                c == '-' || c.isDigit() -> {
                    if (c == '-') pos++
                    while (pos < src.length && src[pos].isDigit()) pos++
                    if (pos < src.length && src[pos] == '.') {
                        pos++
                        while (pos < src.length && src[pos].isDigit()) pos++
                    }
                    if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                        pos++
                        if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                        while (pos < src.length && src[pos].isDigit()) pos++
                    }
                    return src.substring(start, pos)
                }
                c.isLetter() || c == '_' || c == '$' -> {
                    pos++
                    while (pos < src.length && (src[pos].isLetterOrDigit() || src[pos] == '_' || src[pos] == '$')) {
                        pos++
                    }
                    return src.substring(start, pos)
                }
                c in "{}[]().,;:=!" -> {
                    pos++
                    return c.toString()
                }
                else -> error("网页数据字符异常：${c.code}")
            }
        }

        private fun take(): String {
            val token = next
            next = scan()
            return token
        }

        private fun take(expected: String): String {
            val token = take()
            if (token != expected) error("网页数据格式异常（期望 $expected，实际 $token）")
            return token
        }

        private fun accept(token: String): Boolean {
            if (next != token) return false
            take()
            return true
        }

        private fun decodeString(token: String): String {
            val body = token.substring(1, token.length - 1)
            val sb = StringBuilder(body.length)
            var i = 0
            while (i < body.length) {
                val ch = body[i++]
                if (ch != '\\') {
                    sb.append(ch)
                    continue
                }
                if (i >= body.length) break
                when (val esc = body[i++]) {
                    '"' -> sb.append('"')
                    '\\' -> sb.append('\\')
                    '/' -> sb.append('/')
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000C')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'u' -> {
                        if (i + 4 <= body.length) {
                            val hex = body.substring(i, i + 4)
                            val code = hex.toIntOrNull(16)
                            if (code != null) sb.append(code.toChar()) else sb.append("\\u$hex")
                            i += 4
                        }
                    }
                    else -> sb.append(esc)
                }
            }
            return sb.toString()
        }

        fun value(depth: Int = 0): Any? {
            if (depth > 100) error("网页数据层级异常")
            val token = take()
            return when {
                token == "{" -> {
                    val map = LinkedHashMap<String, Any?>()
                    if (accept("}")) return map
                    while (true) {
                        val keyToken = take()
                        val key = if (keyToken.startsWith("\"")) decodeString(keyToken) else keyToken
                        take(":")
                        map[key] = value(depth + 1)
                        if (!accept(",")) break
                        if (next == "}") break
                    }
                    take("}")
                    map
                }
                token == "[" -> {
                    val list = ArrayList<Any?>()
                    if (accept("]")) return list
                    while (true) {
                        list.add(value(depth + 1))
                        if (!accept(",")) break
                        if (next == "]") break
                    }
                    take("]")
                    list
                }
                token.startsWith("\"") -> decodeString(token)
                token == "true" -> true
                token == "false" -> false
                token == "null" || token == "undefined" -> null
                token == "void" -> {
                    take("0")
                    null
                }
                token == "!" -> !(value(depth + 1) as? Boolean ?: false)
                token == "Array" -> {
                    take("(")
                    val size = take().toIntOrNull() ?: 0
                    take(")")
                    MutableList<Any?>(size.coerceIn(0, 10000)) { null }
                }
                token.isNotEmpty() && (token[0].isDigit() || token[0] == '-') -> {
                    if (token.any { it == '.' || it == 'e' || it == 'E' }) {
                        token.toDoubleOrNull() ?: 0.0
                    } else {
                        token.toLongOrNull() ?: token.toDoubleOrNull() ?: 0
                    }
                }
                values.containsKey(token) -> values[token]
                else -> error("网页数据未知标识：$token")
            }
        }

        fun readBody(): Any? {
            while (next.isNotEmpty() && next != "return") {
                val name = take()
                val target = values[name] ?: error("网页数据引用异常：$name")
                val isIndex = accept("[")
                val key: Any = if (isIndex) {
                    val indexToken = take()
                    take("]")
                    indexToken.toIntOrNull() ?: error("网页数据索引异常")
                } else {
                    take(".")
                    take()
                }
                take("=")
                val v = value()
                when (target) {
                    is MutableMap<*, *> -> {
                        @Suppress("UNCHECKED_CAST")
                        (target as MutableMap<String, Any?>)[key as String] = v
                    }
                    is MutableList<*> -> {
                        @Suppress("UNCHECKED_CAST")
                        (target as MutableList<Any?>)[key as Int] = v
                    }
                }
                take(";")
            }
            take("return")
            return value()
        }
    }
}
