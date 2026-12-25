package com.bacosta.d.box

import com.jayway.jsonpath.JsonPath
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * 用户自行添加的漫画网络源。
 *
 * 不内置任何站点地址或解析实现；所有请求地址与提取规则都来自用户导入的 JSON。
 * 支持 html（CSS 选择器）、json（org.json + JSONPath）与 nuxt（页面 window.__NUXT__ 数据）。
 */
internal data class MangaListRule(
    val url: String,
    val format: String = "html",
    val list: String,
    val id: String,
    val title: String,
    val cover: String = "",
    val author: String = "",
    val subtitle: String = "",
    val hasMore: String? = null,
    val headers: Map<String, String> = emptyMap(),
)

internal data class MangaChapterListRule(
    val list: String,
    val id: String,
    val title: String,
    val locked: String = "",
)

internal data class MangaDetailRule(
    val url: String,
    val format: String = "html",
    val title: String = "",
    val author: String = "",
    val cover: String = "",
    val description: String = "",
    val chapters: MangaChapterListRule,
    val headers: Map<String, String> = emptyMap(),
)

internal data class MangaChapterRule(
    val url: String,
    val format: String = "html",
    val images: String,
    val imageReferer: String = "",
    val headers: Map<String, String> = emptyMap(),
    val imageHeaders: Map<String, String> = emptyMap(),
)

internal data class MangaSource(
    val id: String,
    val name: String,
    val baseUrl: String = "",
    val headers: Map<String, String> = emptyMap(),
    val browse: MangaListRule? = null,
    val search: MangaListRule? = null,
    val detail: MangaDetailRule,
    val chapter: MangaChapterRule,
)

internal data class RemoteComic(
    val source: MangaSource,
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
    val source: MangaSource,
    val comic: RemoteComic,
    val title: String,
    val cover: String,
    val author: String,
    val description: String,
    val chapters: List<RemoteChapter>,
)

internal object MangaHttp {
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    data class Response(val body: String, val url: String)

    fun get(url: String, headers: Map<String, String> = emptyMap()): Response {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.5")
        headers.forEach { (k, v) -> if (k.isNotBlank() && v.isNotBlank()) builder.header(k, v) }
        client.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            val body = resp.body?.string() ?: error("响应为空")
            return Response(body, resp.request.url.toString())
        }
    }

    fun bytes(
        url: String,
        referer: String = "",
        headers: Map<String, String> = emptyMap(),
    ): ByteArray {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
        headers.forEach { (k, v) -> if (k.isNotBlank() && v.isNotBlank()) builder.header(k, v) }
        if (referer.isNotBlank()) builder.header("Referer", referer)
        client.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            return resp.body?.bytes() ?: error("空图片")
        }
    }
}

internal object MangaSourceCodec {
    val sampleJson: String = """
{
  "name": "示例漫画源",
  "baseUrl": "https://example.com",
  "headers": { "Referer": "https://example.com/" },
  "search": {
    "url": "https://example.com/search?q={keyword}&page={page}",
    "format": "html",
    "list": "li.comic",
    "id": "a@abs:href",
    "title": ".title@text",
    "cover": "img@src",
    "author": ".author@text"
  },
  "browse": {
    "url": "https://example.com/list?page={page}",
    "format": "html",
    "list": "li.comic",
    "id": "a@abs:href",
    "title": ".title@text",
    "cover": "img@src",
    "hasMore": "a.next"
  },
  "detail": {
    "url": "{id}",
    "format": "html",
    "title": "h1@text",
    "author": ".author@text",
    "cover": "img.cover@src",
    "description": ".desc@text",
    "chapters": {
      "list": ".chapters a",
      "id": "@abs:href",
      "title": "@text"
    }
  },
  "chapter": {
    "url": "{chapterId}",
    "format": "html",
    "images": "img.page@data-src"
  }
}
""".trim()

    fun parseInput(text: String): List<MangaSource> {
        val trimmed = text.trim().removePrefix("\uFEFF")
        if (trimmed.isBlank()) error("内容为空")
        val root = runCatching { JSONTokener(trimmed).nextValue() }
            .getOrElse { error("不是有效的 JSON：${it.message ?: "解析失败"}") }
        val objects = when (root) {
            is JSONObject -> {
                val arr = root.optJSONArray("sources")
                if (arr != null && !root.has("name") && !root.has("detail")) {
                    (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                } else {
                    listOf(root)
                }
            }
            is JSONArray -> (0 until root.length()).mapNotNull { root.optJSONObject(it) }
            else -> error("JSON 顶层必须是对象或数组")
        }
        if (objects.isEmpty()) error("没有找到网络源配置")
        return objects.mapIndexed { index, obj ->
            runCatching { parseSource(obj) }.getOrElse { e ->
                error("第 ${index + 1} 个源无效：${e.message ?: "格式错误"}")
            }
        }
    }

    fun fetchAndParse(url: String): List<MangaSource> {
        val target = url.trim()
        if (!target.startsWith("http://", true) && !target.startsWith("https://", true)) {
            error("网络地址必须以 http:// 或 https:// 开头")
        }
        return parseInput(MangaHttp.get(target).body)
    }

    fun parseStored(raw: String?): List<MangaSource> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { parseInput(raw) }.getOrDefault(emptyList())
    }

    fun encode(sources: List<MangaSource>): String {
        val arr = JSONArray()
        sources.forEach { arr.put(it.toJson()) }
        return arr.toString()
    }

    private fun parseSource(obj: JSONObject): MangaSource {
        val name = obj.optString("name").trim()
        if (name.isBlank()) error("缺少 name")
        val baseUrl = obj.optString("baseUrl").trim().trimEnd('/')
        val headers = parseHeaders(obj.optJSONObject("headers"))
        val browse = obj.optJSONObject("browse")?.let { parseListRule(it, "browse") }
        val search = obj.optJSONObject("search")?.let { parseListRule(it, "search") }
        if (browse == null && search == null) error("[$name] 至少需要配置 search 或 browse")
        val detailObj = obj.optJSONObject("detail") ?: error("[$name] 缺少 detail")
        val detail = parseDetailRule(detailObj, name)
        val chapterObj = obj.optJSONObject("chapter") ?: error("[$name] 缺少 chapter")
        val chapter = parseChapterRule(chapterObj, name)
        val id = obj.optString("id").trim().ifBlank {
            (baseUrl.ifBlank { name }) + "|" + name
        }
        return MangaSource(
            id = id,
            name = name,
            baseUrl = baseUrl,
            headers = headers,
            browse = browse,
            search = search,
            detail = detail,
            chapter = chapter,
        )
    }

    private fun parseListRule(obj: JSONObject, path: String): MangaListRule {
        val url = required(obj, "url", path)
        val list = required(obj, "list", path)
        val id = required(obj, "id", path)
        val title = required(obj, "title", path)
        return MangaListRule(
            url = url,
            format = parseFormat(obj),
            list = list,
            id = id,
            title = title,
            cover = obj.optString("cover").trim(),
            author = obj.optString("author").trim(),
            subtitle = obj.optString("subtitle").trim(),
            hasMore = when (val v = obj.opt("hasMore")) {
                is Boolean -> v.toString()
                is String -> v.trim().ifBlank { null }
                null -> null
                else -> v.toString().trim().ifBlank { null }
            },
            headers = parseHeaders(obj.optJSONObject("headers")),
        )
    }

    private fun parseDetailRule(obj: JSONObject, name: String): MangaDetailRule {
        val path = "detail"
        val url = required(obj, "url", "$name.$path")
        val chaptersObj = obj.optJSONObject("chapters") ?: error("[$name] 缺少 detail.chapters")
        val list = required(chaptersObj, "list", "$path.chapters")
        val id = required(chaptersObj, "id", "$path.chapters")
        val title = required(chaptersObj, "title", "$path.chapters")
        return MangaDetailRule(
            url = url,
            format = parseFormat(obj),
            title = obj.optString("title").trim(),
            author = obj.optString("author").trim(),
            cover = obj.optString("cover").trim(),
            description = obj.optString("description").trim(),
            chapters = MangaChapterListRule(
                list = list,
                id = id,
                title = title,
                locked = chaptersObj.optString("locked").trim(),
            ),
            headers = parseHeaders(obj.optJSONObject("headers")),
        )
    }

    private fun parseChapterRule(obj: JSONObject, name: String): MangaChapterRule {
        val path = "chapter"
        return MangaChapterRule(
            url = required(obj, "url", "$name.$path"),
            format = parseFormat(obj),
            images = required(obj, "images", "$name.$path"),
            imageReferer = obj.optString("imageReferer").trim(),
            headers = parseHeaders(obj.optJSONObject("headers")),
            imageHeaders = parseHeaders(obj.optJSONObject("imageHeaders")),
        )
    }

    private fun required(obj: JSONObject, key: String, path: String): String {
        val value = obj.optString(key).trim()
        if (value.isBlank()) error("缺少 $path.$key")
        return value
    }

    private fun parseFormat(obj: JSONObject): String {
        val raw = obj.optString("format").trim().ifBlank { obj.optString("type").trim() }.ifBlank { "html" }
        return when (raw.lowercase()) {
            "html" -> "html"
            "json" -> "json"
            "nuxt" -> "nuxt"
            else -> error("不支持的 format：$raw（可用 html / json / nuxt）")
        }
    }

    private fun parseHeaders(obj: JSONObject?): Map<String, String> {
        if (obj == null) return emptyMap()
        val out = LinkedHashMap<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = obj.optString(key).trim()
            if (key.isNotBlank() && value.isNotBlank()) out[key] = value
        }
        return out
    }

    private fun MangaSource.toJson(): JSONObject {
        val obj = JSONObject()
            .put("id", id)
            .put("name", name)
        if (baseUrl.isNotBlank()) obj.put("baseUrl", baseUrl)
        if (headers.isNotEmpty()) obj.put("headers", headersJson(headers))
        browse?.let { obj.put("browse", it.toJson()) }
        search?.let { obj.put("search", it.toJson()) }
        obj.put("detail", detail.toJson())
        obj.put("chapter", chapter.toJson())
        return obj
    }

    private fun MangaListRule.toJson(): JSONObject {
        val obj = JSONObject()
            .put("url", url)
            .put("format", format)
            .put("list", list)
            .put("id", id)
            .put("title", title)
        if (cover.isNotBlank()) obj.put("cover", cover)
        if (author.isNotBlank()) obj.put("author", author)
        if (subtitle.isNotBlank()) obj.put("subtitle", subtitle)
        hasMore?.let { obj.put("hasMore", it) }
        if (headers.isNotEmpty()) obj.put("headers", headersJson(headers))
        return obj
    }

    private fun MangaDetailRule.toJson(): JSONObject {
        val obj = JSONObject()
            .put("url", url)
            .put("format", format)
        if (title.isNotBlank()) obj.put("title", title)
        if (author.isNotBlank()) obj.put("author", author)
        if (cover.isNotBlank()) obj.put("cover", cover)
        if (description.isNotBlank()) obj.put("description", description)
        if (headers.isNotEmpty()) obj.put("headers", headersJson(headers))
        obj.put(
            "chapters",
            JSONObject()
                .put("list", chapters.list)
                .put("id", chapters.id)
                .put("title", chapters.title)
                .also { if (chapters.locked.isNotBlank()) it.put("locked", chapters.locked) },
        )
        return obj
    }

    private fun MangaChapterRule.toJson(): JSONObject {
        val obj = JSONObject()
            .put("url", url)
            .put("format", format)
            .put("images", images)
        if (imageReferer.isNotBlank()) obj.put("imageReferer", imageReferer)
        if (headers.isNotEmpty()) obj.put("headers", headersJson(headers))
        if (imageHeaders.isNotEmpty()) obj.put("imageHeaders", headersJson(imageHeaders))
        return obj
    }

    private fun headersJson(headers: Map<String, String>): JSONObject {
        val obj = JSONObject()
        headers.forEach { (k, v) -> obj.put(k, v) }
        return obj
    }
}

internal object MangaRemote {
    private data class ParsedPage(
        val format: String,
        val finalUrl: String,
        val doc: Document? = null,
        val structured: Any? = null,
    )

    private data class HtmlField(
        val selector: String,
        val op: String,
        val pipelines: List<String>,
    )

    private fun enc(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    fun browse(source: MangaSource, page: Int): RemoteSearchPage {
        val rule = source.browse ?: error("该网络源没有配置推荐浏览")
        return loadList(source, rule, mapOf("page" to page.toString()))
    }

    fun search(source: MangaSource, keyword: String, page: Int): RemoteSearchPage {
        val rule = source.search ?: error("该网络源没有配置搜索规则")
        return loadList(source, rule, mapOf("keyword" to keyword, "page" to page.toString()))
    }

    fun detail(comic: RemoteComic): RemoteComicDetail {
        val source = comic.source
        val rule = source.detail
        val url = fillTemplate(rule.url, mapOf("id" to comic.id), source)
        val resp = MangaHttp.get(url, source.headers + rule.headers)
        val page = parsePage(rule.format, resp.body, resp.url)

        val title = extractField(page, null, rule.title, false).ifBlank { comic.title }
        val author = extractField(page, null, rule.author, false).ifBlank { comic.author }
        val cover = extractField(page, null, rule.cover, true).ifBlank { comic.cover }
        val description = extractField(page, null, rule.description, false)

        val items = extractItems(page, rule.chapters.list)
        val chapters = items.mapNotNull { item ->
            val idRaw = extractField(page, item, rule.chapters.id, false)
            val id = maybeResolveLink(idRaw, page.finalUrl)
            val name = extractField(page, item, rule.chapters.title, false)
            if (id.isBlank() || name.isBlank()) return@mapNotNull null
            val locked = if (rule.chapters.locked.isBlank()) false else {
                isLocked(page, item, rule.chapters.locked)
            }
            RemoteChapter(id = id, title = name, locked = locked)
        }.distinctBy { it.id }
        if (chapters.isEmpty()) error("没有解析到章节，请检查 detail.chapters 规则")

        return RemoteComicDetail(
            source = source,
            comic = comic.copy(title = title, author = author, cover = cover),
            title = title,
            cover = cover,
            author = author,
            description = description,
            chapters = chapters,
        )
    }

    fun chapterPages(
        detail: RemoteComicDetail,
        chapter: RemoteChapter,
    ): List<MangaPageRef.RemotePage> {
        val source = detail.source
        val rule = source.chapter
        val values = mapOf(
            "id" to detail.comic.id,
            "comicId" to detail.comic.id,
            "chapterId" to chapter.id,
        )
        val url = fillTemplate(rule.url, values, source)
        val resp = MangaHttp.get(url, source.headers + rule.headers)
        val page = parsePage(rule.format, resp.body, resp.url)
        val images = extractListValues(page, rule.images, resp.url, true)
        if (images.isEmpty()) error("没有解析到章节图片，请检查 chapter.images 规则")
        val referer = if (rule.imageReferer.isNotBlank()) {
            fillTemplate(rule.imageReferer, values, source)
        } else {
            resp.url
        }
        val headers = source.headers + rule.imageHeaders
        return images.map { MangaPageRef.RemotePage(it, referer, headers) }
    }

    private fun loadList(
        source: MangaSource,
        rule: MangaListRule,
        values: Map<String, String>,
    ): RemoteSearchPage {
        val url = fillTemplate(rule.url, values, source)
        val resp = MangaHttp.get(url, source.headers + rule.headers)
        val page = parsePage(rule.format, resp.body, resp.url)
        val items = extractItems(page, rule.list)
        val comics = items.mapNotNull { item ->
            val id = maybeResolveLink(extractField(page, item, rule.id, false), page.finalUrl)
            val title = extractField(page, item, rule.title, false)
            if (id.isBlank() || title.isBlank()) return@mapNotNull null
            val cover = if (rule.cover.isBlank()) "" else extractField(page, item, rule.cover, true)
            val author = if (rule.author.isBlank()) "" else extractField(page, item, rule.author, false)
            val subtitle = if (rule.subtitle.isBlank()) "" else extractField(page, item, rule.subtitle, false)
            RemoteComic(
                source = source,
                id = id,
                title = title,
                author = author,
                cover = cover,
                subtitle = subtitle,
            )
        }
        val hasMore = evalHasMore(page, rule.hasMore, comics.isNotEmpty())
        return RemoteSearchPage(comics, hasMore)
    }

    private fun fillTemplate(template: String, values: Map<String, String>, source: MangaSource): String {
        var out = template
            .replace("{baseUrl}", source.baseUrl)
            .replace("{base}", source.baseUrl)
        values.forEach { (key, value) ->
            val token = "{$key}"
            if (out.contains(token)) {
                val replacement = when (key) {
                    "keyword" -> enc(value)
                    "page" -> value
                    else -> {
                        val v = value.trim()
                        when {
                            v.startsWith("http://", true) || v.startsWith("https://", true) -> v
                            v.startsWith("/") && source.baseUrl.isNotBlank() ->
                                source.baseUrl.trimEnd('/') + v
                            else -> enc(v)
                        }
                    }
                }
                out = out.replace(token, replacement)
            }
        }
        return out
    }

    private fun parsePage(format: String, body: String, finalUrl: String): ParsedPage = when (format) {
        "html" -> ParsedPage(format, finalUrl, doc = Jsoup.parse(body, finalUrl))
        "json" -> ParsedPage(format, finalUrl, structured = toPlain(JSONTokener(body).nextValue()))
        "nuxt" -> {
            val data = nuxtData0(body) ?: error("未找到 window.__NUXT__ 数据")
            ParsedPage(format, finalUrl, structured = data)
        }
        else -> error("不支持的 format：$format")
    }

    private fun toPlain(value: Any?): Any? = when (value) {
        null, JSONObject.NULL -> null
        is JSONObject -> {
            val map = LinkedHashMap<String, Any?>()
            val keys = value.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                map[key] = toPlain(value.opt(key))
            }
            map
        }
        is JSONArray -> (0 until value.length()).map { toPlain(value.opt(it)) }
        else -> value
    }

    private fun extractItems(page: ParsedPage, selector: String): List<Any?> {
        if (selector.isBlank()) return emptyList()
        return when (page.format) {
            "html" -> page.doc!!.select(selector).map { it }
            else -> {
                val value = readPath(page.structured, selector)
                when (value) {
                    is List<*> -> value
                    is Array<*> -> value.toList()
                    null -> emptyList()
                    else -> listOf(value)
                }
            }
        }
    }

    private fun extractField(page: ParsedPage, item: Any?, expr: String, asUrl: Boolean): String {
        if (expr.isBlank()) return ""
        return if (page.format == "html") {
            extractHtml(page.doc!!, item as? Element, expr, page.finalUrl, asUrl)
        } else {
            extractStructured(item ?: page.structured, expr, page.finalUrl, asUrl)
        }
    }

    private fun extractHtml(
        doc: Document,
        item: Element?,
        expr: String,
        baseUrl: String,
        asUrl: Boolean,
    ): String {
        val parts = splitPipelines(expr)
        val field = parseHtmlField(parts[0])
        val node = when {
            field.selector.isBlank() -> item ?: doc
            item != null -> item.selectFirst(field.selector)
            else -> doc.selectFirst(field.selector)
        } ?: return ""
        var value = htmlNodeValue(node, field.op)
        value = applyPipelines(value, parts.drop(1), baseUrl)
        if (asUrl && value.isNotBlank()) value = resolveUrl(value, baseUrl)
        return value.trim()
    }

    private fun parseHtmlField(core: String): HtmlField {
        val at = core.lastIndexOf('@')
        val selector = if (at >= 0) core.substring(0, at).trim() else core.trim()
        val op = if (at >= 0) core.substring(at + 1).trim().ifBlank { "text" } else "text"
        return HtmlField(selector, op, emptyList())
    }

    private fun htmlNodeValue(node: Element, op: String): String = when (op) {
        "text" -> node.text()
        "ownText" -> node.ownText()
        "html" -> node.html()
        "outerHtml" -> node.outerHtml()
        else -> {
            if (op.startsWith("abs:")) node.absUrl(op.removePrefix("abs:"))
            else node.attr(op)
        }
    }

    private fun extractStructured(root: Any?, expr: String, baseUrl: String, asUrl: Boolean): String {
        val parts = splitPipelines(expr)
        val raw = readPath(root, parts[0])
        var value = stringify(raw)
        value = applyPipelines(value, parts.drop(1), baseUrl)
        if (asUrl && value.isNotBlank()) value = resolveUrl(value, baseUrl)
        return value.trim()
    }

    private fun extractListValues(
        page: ParsedPage,
        expr: String,
        baseUrl: String,
        asUrl: Boolean,
    ): List<String> {
        if (expr.isBlank()) return emptyList()
        val parts = splitPipelines(expr)
        val core = parts[0]
        val pipes = parts.drop(1)
        if (page.format == "html") {
            val field = parseHtmlField(core)
            if (field.selector.isBlank()) return emptyList()
            return page.doc!!.select(field.selector).mapNotNull { node ->
                var value = htmlNodeValue(node, field.op)
                value = applyPipelines(value, pipes, baseUrl)
                if (asUrl && value.isNotBlank()) value = resolveUrl(value, baseUrl)
                value.trim().takeIf { it.isNotBlank() }
            }
        }
        val raw = readPath(page.structured, core)
        val items: List<Any?> = when (raw) {
            is List<*> -> raw
            is Array<*> -> raw.toList()
            null -> emptyList()
            else -> listOf(raw)
        }
        val mapPipe = pipes.firstOrNull { it.startsWith("map:") }
        val restPipes = pipes.filterNot { it == mapPipe }
        return items.mapNotNull { item ->
            var value = if (mapPipe != null) {
                val path = mapPipe.removePrefix("map:")
                stringify(readPath(item, path))
            } else {
                stringify(item)
            }
            value = applyPipelines(value, restPipes, baseUrl)
            if (asUrl && value.isNotBlank()) value = resolveUrl(value, baseUrl)
            value.trim().takeIf { it.isNotBlank() }
        }
    }

    private fun evalHasMore(page: ParsedPage, expr: String?, listNonEmpty: Boolean): Boolean {
        if (expr == null) return listNonEmpty
        if (expr.equals("true", true)) return true
        if (expr.equals("false", true)) return false
        if (page.format == "html") {
            val parts = splitPipelines(expr)
            val field = parseHtmlField(parts[0])
            val node = if (field.selector.isBlank()) page.doc else page.doc!!.selectFirst(field.selector)
            if (node == null) return false
            if (parts.size > 1) return extractHtml(page.doc!!, null, expr, page.finalUrl, false).isNotBlank()
            return true
        }
        return truthy(readPath(page.structured, expr))
    }

    private fun isLocked(page: ParsedPage, item: Any?, expr: String): Boolean {
        if (expr.equals("true", true)) return true
        if (expr.equals("false", true)) return false
        if (page.format == "html") {
            val parts = splitPipelines(expr)
            val field = parseHtmlField(parts[0])
            val element = item as? Element
            if (parts.size == 1 && field.op == "text") {
                val node = when {
                    field.selector.isBlank() -> element
                    else -> element?.selectFirst(field.selector)
                }
                if (node != null) return true
            }
        }
        val value = extractField(page, item, expr, false)
        return value.isNotBlank() && value.trim().lowercase() !in setOf("false", "0", "null", "undefined")
    }

    private fun readPath(root: Any?, expr: String): Any? {
        if (root == null) return null
        val raw = expr.trim()
        if (raw.isBlank() || raw == "@" || raw == "$") return root
        val path = if (raw.startsWith("$")) raw else "$.$raw"
        return runCatching { JsonPath.parse(root).read<Any?>(path) }.getOrNull()
    }

    private fun stringify(value: Any?): String = when (value) {
        null -> ""
        is String -> value
        is Number -> {
            val d = value.toDouble()
            if (d.isFinite() && d == d.toLong().toDouble()) d.toLong().toString() else value.toString()
        }
        is Boolean -> value.toString()
        else -> value.toString()
    }

    private fun truthy(value: Any?): Boolean = when (value) {
        null -> false
        is Boolean -> value
        is Number -> value.toDouble() != 0.0
        is String -> value.isNotBlank() && !value.equals("false", true)
        is Collection<*> -> value.isNotEmpty()
        is Map<*, *> -> value.isNotEmpty()
        is Array<*> -> value.isNotEmpty()
        else -> true
    }

    private fun splitPipelines(expr: String): List<String> {
        val ops = listOf("regex:", "replace:", "trim", "url", "map:")
        val out = ArrayList<String>()
        var start = 0
        var i = 0
        while (i < expr.length) {
            if (expr[i] == '|') {
                val rest = expr.substring(i + 1)
                val matched = ops.any { op ->
                    rest.startsWith(op) && when (op) {
                        "trim", "url" -> rest.length == op.length || rest[op.length] == '|'
                        else -> true
                    }
                }
                if (matched) {
                    out.add(expr.substring(start, i))
                    start = i + 1
                }
            }
            i++
        }
        out.add(expr.substring(start))
        return out
    }

    private fun applyPipelines(value: String, pipelines: List<String>, baseUrl: String): String {
        var out = value
        for (segment in pipelines) {
            val seg = segment.trim()
            when {
                seg == "trim" -> out = out.trim()
                seg == "url" -> out = resolveUrl(out, baseUrl)
                seg.startsWith("regex:") -> {
                    val pattern = seg.removePrefix("regex:")
                    out = runCatching {
                        val match = Regex(pattern).find(out)
                        if (match == null) {
                            ""
                        } else {
                            val group = match.groupValues.getOrNull(1).orEmpty()
                            if (group.isNotEmpty()) group else match.value
                        }
                    }.getOrDefault("")
                }
                seg.startsWith("replace:") -> {
                    val body = seg.removePrefix("replace:")
                    val split = body.indexOf("=>")
                    if (split >= 0) out = out.replace(body.substring(0, split), body.substring(split + 2))
                }
            }
        }
        return out.trim()
    }

    private fun resolveUrl(raw: String, baseUrl: String): String {
        val value = raw.trim()
        if (value.isBlank()) return ""
        if (value.startsWith("http://", true) || value.startsWith("https://", true)) return value
        return runCatching { URI(baseUrl).resolve(value).toString() }.getOrDefault(value)
    }

    private fun maybeResolveLink(raw: String, baseUrl: String): String {
        val value = raw.trim()
        if (value.isBlank()) return ""
        if (value.startsWith("http://", true) || value.startsWith("https://", true)) return value
        return if (
            value.startsWith("//") ||
            value.startsWith("/") ||
            value.startsWith("./") ||
            value.startsWith("../") ||
            value.startsWith("?")
        ) {
            resolveUrl(value, baseUrl)
        } else {
            value
        }
    }

    // ---------- Nuxt 页面数据（window.__NUXT__） ----------

    private fun nuxtData0(html: String): Map<String, Any?>? {
        val raw = Regex("""<script\b[^>]*>\s*(window\.__NUXT__=[\s\S]*?)</script>""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)?.trim() ?: return null
        val prefix = Regex("""^window\.__NUXT__=\(function\(([^)]*)\)\{""").find(raw)
            ?: error("window.__NUXT__ 结构异常")
        val end = raw.lastIndexOf("}(")
        if (end < prefix.value.length) error("window.__NUXT__ 结构异常")
        val argsPart = raw.substring(end + 2).replace(Regex("""\)\);?\s*$"""), "")
        val args = NuxtPayloadParser("[$argsPart]", mutableMapOf()).value() as? List<*>
            ?: error("window.__NUXT__ 参数异常")
        val names = if (prefix.groupValues[1].isNotBlank()) {
            prefix.groupValues[1].split(",").map { it.trim() }.filter { it.isNotEmpty() }
        } else {
            emptyList()
        }
        if (names.size != args.size) error("window.__NUXT__ 参数不匹配")
        val vars = HashMap<String, Any?>()
        names.forEachIndexed { index, name -> vars[name] = args[index] }
        val body = raw.substring(prefix.value.length, end)
        val result = NuxtPayloadParser(body, vars).readBody() as? Map<*, *>
            ?: error("window.__NUXT__ 内容异常")
        val data = result["data"] as? List<*> ?: return null
        return asMap(data.firstOrNull())
    }

    private fun asMap(value: Any?): Map<String, Any?>? {
        @Suppress("UNCHECKED_CAST")
        return value as? Map<String, Any?>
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
                else -> error("window.__NUXT__ 字符异常：${c.code}")
            }
        }

        private fun take(): String {
            val token = next
            next = scan()
            return token
        }

        private fun take(expected: String): String {
            val token = take()
            if (token != expected) error("window.__NUXT__ 格式异常（期望 $expected，实际 $token）")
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
            if (depth > 100) error("window.__NUXT__ 层级异常")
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
                else -> error("window.__NUXT__ 未知标识：$token")
            }
        }

        fun readBody(): Any? {
            while (next.isNotEmpty() && next != "return") {
                val name = take()
                val target = values[name] ?: error("window.__NUXT__ 引用异常：$name")
                val isIndex = accept("[")
                val key: Any = if (isIndex) {
                    val indexToken = take()
                    take("]")
                    indexToken.toIntOrNull() ?: error("window.__NUXT__ 索引异常")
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
