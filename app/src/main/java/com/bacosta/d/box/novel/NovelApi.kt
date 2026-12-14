package com.bacosta.d.box.novel

import com.bacosta.d.box.core.BoxAgents
import com.bacosta.d.box.core.BoxHttp
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.Charset

/**
 * 小说阅读器的网络层：按书源规则搜索、取详情 / 目录 / 正文。
 *
 * 书源字段与规则语法都对齐阅读（Legado）：searchUrl 里的 {{key}} / {{page}}，
 * ruleSearch.bookList 取结果节点，ruleToc.chapterList 取目录，ruleContent.content 取正文。
 */
object NovelApi {

    private val client = BoxHttp.withTimeouts(connectMs = 12_000, readMs = 25_000)

    /** 解析书源文本：JSON 数组 / 单对象 / {"sourceUrls":[…]} 订阅入口。 */
    fun parseSources(text: String): NovelImportResult {
        val trimmed = text.trimStart('\uFEFF').trim()
        if (trimmed.isBlank()) return NovelImportResult(invalid = 1, message = "内容为空")
        val parsed = runCatching { JSONObject(trimmed) }.getOrNull()
        if (parsed != null && parsed.has("sourceUrls")) {
            val urls = parsed.optJSONArray("sourceUrls")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optString(it, "").ifBlank { null } }
            }.orEmpty()
            return NovelImportResult(
                message = if (urls.isEmpty()) "订阅里没有书源地址" else "SUBSCRIBE:${urls.joinToString("\n")}",
            )
        }
        val sources = mutableListOf<NovelSource>()
        var invalid = 0
        fun collect(value: Any?) {
            when (value) {
                is JSONObject -> NovelSource.parse(value)?.let { sources += it } ?: invalid++
                is JSONArray -> (0 until value.length()).forEach { collect(value.opt(it)) }
                is String -> runCatching { JSONObject(value) }.getOrNull()?.let { collect(it) } ?: invalid++
                else -> invalid++
            }
        }
        runCatching { JSONArray(trimmed) }.getOrNull()?.let { collect(it) } ?: collect(trimmed)
        return NovelImportResult(
            sources = sources,
            invalid = invalid,
            message = if (sources.isEmpty()) "没有找到有效书源" else "解析到 ${sources.size} 个书源",
        )
    }

    /** 拉取订阅地址指向的书源 JSON。 */
    fun fetchSourceSubscription(url: String): NovelImportResult {
        val (body, _) = fetch(url, null)
        val head = body.trimStart('\uFEFF').trimStart().take(1)
        if (head != "{" && head != "[") {
            return NovelImportResult(
                invalid = 1,
                message = "订阅地址没有返回书源 JSON，检查链接是否正确（也可能需要登录）",
            )
        }
        return parseSources(body)
    }

    // ---------------------------------------------------------------- 网络

    /**
     * 取网页文本。书源的 header 是 JSON 对象字符串；searchUrl 后面可跟
     * `,{"method":"POST","body":"…","headers":{…}}` 指定请求参数。
     */
    fun fetch(rawUrl: String, source: NovelSource?, extraHeaders: Map<String, String> = emptyMap()): Pair<String, String> {
        val (url, options) = splitOptions(rawUrl)
        val builder = Request.Builder().url(url)
        builder.header("User-Agent", source?.headerValue("User-Agent") ?: BoxAgents.CHROME_MOBILE)
        source?.headerValue("Referer")?.let { if (it.isNotBlank()) builder.header("Referer", it) }
        source?.headerValue("Cookie")?.let { if (it.isNotBlank()) builder.header("Cookie", it) }
        source?.headerValue("Accept")?.let { if (it.isNotBlank()) builder.header("Accept", it) }
        extraHeaders.forEach { (k, v) -> builder.header(k, v) }
        options?.optJSONObject("headers")?.let { headers ->
            headers.keys().forEach { key -> builder.header(key, headers.optString(key)) }
        }
        val method = options?.optString("method", "GET").orEmpty().uppercase()
        val bodyTemplate = options?.optString("body", "").orEmpty()
        val requestBody: RequestBody? = when {
            method == "POST" && bodyTemplate.startsWith("{") -> {
                RequestBody.create(
                    "application/json; charset=utf-8".toMediaType(),
                    fill(bodyTemplate, mapOf()),
                )
            }
            method == "POST" && bodyTemplate.contains("=") -> {
                val form = FormBody.Builder()
                bodyTemplate.split("&").forEach { pair ->
                    val i = pair.indexOf('=')
                    if (i > 0) form.add(pair.substring(0, i), fill(pair.substring(i + 1), mapOf()))
                }
                form.build()
            }
            else -> null
        }
        if (requestBody != null) builder.post(requestBody)
        client.newCall(builder.build()).execute().use { response ->
            val bytes = response.body?.bytes() ?: ByteArray(0)
            val charsetHeader = response.header("Content-Type").orEmpty() +
                (options?.optString("charset", "").orEmpty())
            val charset = Regex("charset\\s*=\\s*([\\w-]+)", RegexOption.IGNORE_CASE)
                .find(charsetHeader)?.groupValues?.get(1)
                ?.let { runCatching { Charset.forName(it) }.getOrNull() } ?: Charsets.UTF_8
            val finalUrl = response.request.url.toString()
            return String(bytes, charset) to finalUrl
        }
    }

    private fun splitOptions(raw: String): Pair<String, JSONObject?> {
        val marker = raw.indexOf(",{")
        if (marker <= 0) return raw.trim() to null
        val url = raw.substring(0, marker).trim()
        val json = runCatching { JSONObject(raw.substring(marker + 1)) }.getOrNull()
        return url to json
    }

    /** 支持 {{key}} / {{page}} / {{bookUrl}} / {{chapterUrl}} 与 <a,b,c> 页码列表。 */
    fun fill(template: String, vars: Map<String, String>): String {
        var text = template.trim()
        val pageList = Regex("<([^<>]+)>").find(text)
        if (pageList != null) {
            val items = pageList.groupValues[1].split(',')
            val page = vars["page"]?.toIntOrNull()?.coerceIn(1, items.size) ?: 1
            text = text.replaceRange(pageList.range, items[page - 1].trim())
        }
        return Regex("""\{\{([\s\S]+?)\}\}""").replace(text) { m ->
            NovelExpr.eval(m.groupValues[1], vars)
        }
    }

    // ---------------------------------------------------------------- 业务

    fun search(source: NovelSource, key: String, page: Int = 1): List<NovelBook> {
        if (source.searchUrl.isBlank()) return emptyList()
        val url = fill(source.searchUrl, mapOf("key" to key, "searchKey" to key, "page" to page.toString(), "baseUrl" to source.url))
        val (body, finalUrl) = fetch(url, source)
        val engine = NovelRule(body, finalUrl, mutableMapOf("key" to key, "page" to page.toString()))
        val listRule = source.rule("ruleSearch", "bookList")
        val items = engine.getElements(listRule)
        if (items.isEmpty()) return emptyList()
        return items.mapNotNull { item ->
            val child = engine.child(item)
            val name = child.getString(source.rule("ruleSearch", "name")).lineSequence().firstOrNull().orEmpty()
            if (name.isBlank()) return@mapNotNull null
            var bookUrl = child.getString(source.rule("ruleSearch", "bookUrl")).lineSequence().firstOrNull().orEmpty()
            if (bookUrl.isBlank() && item is org.jsoup.nodes.Element) {
                bookUrl = item.attr("href")
            }
            bookUrl = NovelRule.absolute(bookUrl, finalUrl)
            if (bookUrl.isBlank()) return@mapNotNull null
            NovelBook(
                sourceUrl = source.url,
                sourceName = source.name,
                bookUrl = bookUrl,
                name = name,
                author = child.getString(source.rule("ruleSearch", "author")).lineSequence().firstOrNull().orEmpty(),
                coverUrl = NovelRule.absolute(
                    child.getString(source.rule("ruleSearch", "coverUrl")).lineSequence().firstOrNull().orEmpty(),
                    finalUrl,
                ),
                intro = child.getString(source.rule("ruleSearch", "intro")),
                kind = child.getString(source.rule("ruleSearch", "kind")).lineSequence().firstOrNull().orEmpty(),
                lastChapter = child.getString(source.rule("ruleSearch", "lastChapter")).lineSequence().firstOrNull().orEmpty(),
            )
        }.filter { book ->
            // 有些书源的 searchUrl 根本不带关键词，点搜索其实返回整站推荐列表。
            // 按书名 / 作者 / 分类再筛一次，避免搜「祖国在上」出来一堆无关小说。
            if (key.isBlank()) true else listOf(book.name, book.author, book.kind, book.lastChapter, book.intro)
                .any { it.contains(key, ignoreCase = true) }
        }.distinctBy { it.bookUrl }
    }

    fun bookInfo(source: NovelSource, seed: NovelBook): NovelBook {
        val (body, finalUrl) = fetch(seed.bookUrl, source)
        val engine = NovelRule(body, finalUrl, mutableMapOf("bookUrl" to seed.bookUrl))
        val toc = NovelRule.absolute(
            engine.getString(source.rule("ruleBookInfo", "tocUrl")).lineSequence().firstOrNull().orEmpty(),
            finalUrl,
        )
        return seed.copy(
            name = engine.getString(source.rule("ruleBookInfo", "name")).lineSequence().firstOrNull().orEmpty()
                .ifBlank { seed.name },
            author = engine.getString(source.rule("ruleBookInfo", "author")).lineSequence().firstOrNull().orEmpty()
                .ifBlank { seed.author },
            coverUrl = NovelRule.absolute(
                engine.getString(source.rule("ruleBookInfo", "coverUrl")).lineSequence().firstOrNull().orEmpty(),
                finalUrl,
            ).ifBlank { seed.coverUrl },
            intro = engine.getString(source.rule("ruleBookInfo", "intro")).ifBlank { seed.intro },
            kind = engine.getString(source.rule("ruleBookInfo", "kind")).lineSequence().firstOrNull().orEmpty()
                .ifBlank { seed.kind },
            lastChapter = engine.getString(source.rule("ruleBookInfo", "lastChapter")).lineSequence().firstOrNull().orEmpty()
                .ifBlank { seed.lastChapter },
            tocUrl = toc.ifBlank { seed.bookUrl },
        )
    }

    fun toc(source: NovelSource, book: NovelBook, maxPages: Int = 3): List<NovelChapter> {
        val listRule = source.rule("ruleToc", "chapterList")
        if (listRule.isBlank()) return emptyList()
        val nameRule = source.rule("ruleToc", "chapterName")
        val urlRule = source.rule("ruleToc", "chapterUrl")
        val nextRule = source.rule("ruleToc", "nextTocUrl")
        val chapters = mutableListOf<NovelChapter>()
        val seen = HashSet<String>()
        var pageUrl = book.tocUrl.ifBlank { book.bookUrl }
        repeat(maxPages) {
            if (pageUrl.isBlank()) return@repeat
            val (body, finalUrl) = fetch(pageUrl, source)
            val engine = NovelRule(body, finalUrl, mutableMapOf("bookUrl" to book.bookUrl))
            val items = engine.getElements(listRule)
            items.forEach { item ->
                val child = engine.child(item)
                val title = child.getString(nameRule).lineSequence().firstOrNull().orEmpty().ifBlank {
                    if (item is org.jsoup.nodes.Element) item.text().lineSequence().firstOrNull().orEmpty() else ""
                }
                var url = child.getString(urlRule).lineSequence().firstOrNull().orEmpty()
                if (url.isBlank() && item is org.jsoup.nodes.Element) url = item.attr("href")
                url = NovelRule.absolute(url, finalUrl)
                if (url.isNotBlank() && seen.add(url)) chapters += NovelChapter(url, title.ifBlank { "第 ${chapters.size + 1} 章" })
            }
            if (nextRule.isBlank()) return@repeat
            val next = engine.getString(nextRule).lineSequence().firstOrNull().orEmpty()
            val absolute = NovelRule.absolute(next, finalUrl)
            if (absolute.isBlank() || absolute == pageUrl) return@repeat
            pageUrl = absolute
        }
        return chapters
    }

    fun content(source: NovelSource, chapter: NovelChapter, baseUrl: String): String {
        val (body, finalUrl) = fetch(chapter.url, source, mapOf("Referer" to baseUrl))
        val engine = NovelRule(body, finalUrl, mutableMapOf("bookUrl" to baseUrl))
        val rule = source.rule("ruleContent", "content")
        if (rule.isBlank()) return "这个书源没有配置正文规则"
        val replace = source.rule("ruleContent", "replaceRegex")
        val raw = engine.getString(if (replace.isBlank()) rule else "$rule##$replace")
        val text = if (raw.contains('<') && raw.contains('>')) NovelRule.htmlToText(raw) else raw.trim()
        return text.ifBlank { "正文解析失败，可能是书源规则不兼容或章节需要登录" }
    }
}

private fun NovelSource.headerValue(key: String): String? {
    if (header.isBlank()) return null
    return runCatching {
        val obj = JSONObject(header)
        obj.keys().asSequence().firstOrNull { it.equals(key, true) }?.let { obj.optString(it) }
    }.getOrNull()
}
