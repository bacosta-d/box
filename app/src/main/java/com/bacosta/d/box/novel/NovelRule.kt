package com.bacosta.d.box.novel

import com.jayway.jsonpath.JsonPath
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.select.Elements
import org.seimicrawler.xpath.JXDocument
import org.seimicrawler.xpath.JXNode
import java.util.Locale

/**
 * 阅读（Legado）书源规则解析器的小型移植。
 *
 * 支持：Jsoup 风格 `@` 链（tag./class./.-1）、`@CSS:`、原生 CSS、`@XPath:` / `//`、
 * `@Json:` / `$.`、`||` 回退、`%%` 拼接、`&&` 合并、`##正则##替换`、
 * `{{变量|JSONPath|四则运算}}`、`@put:` / `@get:` 变量和少量 `@js:` 变换。
 * 不支持整段脚本书源、WebJS、登录与图片解密。
 */
class NovelRule(
    private val content: String = "",
    private val baseUrl: String = "",
    private val variables: MutableMap<String, String> = mutableMapOf(),
    private val node: Any? = null,
) {

    private val isJson by lazy {
        val head = content.trimStart().take(1)
        node is Map<*, *> || node is Iterable<*> || head == "{" || head == "["
    }

    private val jsonRoot: Any? by lazy {
        when {
            node is Map<*, *> || node is Iterable<*> -> node
            isJson -> runCatching<Any> { JsonPath.parse(content).json() }.getOrNull()
            else -> null
        }
    }

    private val htmlRoot: Element by lazy {
        node as? Element ?: Jsoup.parse(content.ifBlank { "<html></html>" })
    }

    /** 换一个规则节点（例如搜索结果里的一本书）继续解析，共享变量表。 */
    fun child(item: Any?): NovelRule = NovelRule(content, baseUrl, variables, item)

    fun getString(rule: String): String = getStringList(rule).joinToString("\n")

    fun getStringList(rule: String): List<String> {
        if (rule.isBlank()) return emptyList()
        val prepared = prepare(rule)
        val (parts, operator) = splitCombined(prepared)
        val results = mutableListOf<List<String>>()
        for (part in parts) {
            val values = evalSingle(part)
            if (values.isNotEmpty()) {
                results += values
                if (operator == "||") break
            }
        }
        if (results.isEmpty()) return emptyList()
        if (operator == "%%") {
            val first = results.first()
            return first.indices.flatMap { i -> results.mapNotNull { it.getOrNull(i) } }
        }
        return results.flatten()
    }

    /** 取列表节点，供搜索结果 / 目录使用。 */
    fun getElements(rule: String): List<Any> {
        if (rule.isBlank()) return emptyList()
        val prepared = prepare(rule)
        val (parts, operator) = splitCombined(prepared)
        val result = mutableListOf<Any>()
        for (part in parts) {
            val values = evalElements(part)
            if (values.isNotEmpty()) {
                result.addAll(values)
                if (operator == "||") break
            }
        }
        return result
    }

    /** 规则里出现 @put:{k:v} 时把 v（也是一条规则）的结果存进变量表。 */
    private fun prepare(rule: String): String {
        var text = rule.trim()
        val puts = Regex("""@put:\{([^}]*)\}""", RegexOption.DOT_MATCHES_ALL).findAll(text).toList()
        for (m in puts) {
            val body = m.groupValues[1].trim()
            val colon = body.indexOf(':')
            if (colon > 0) {
                val key = body.substring(0, colon).trim().trim('"', '\'')
                val valueRule = body.substring(colon + 1).trim().trim('"', '\'')
                val value = if (valueRule.isBlank()) "" else getString(valueRule).lineSequence().firstOrNull().orEmpty()
                variables[key] = value
            }
            text = text.replace(m.value, "")
        }
        text = Regex("""@get:\{([^}]+)\}""").replace(text) { m -> variables[m.groupValues[1].trim()].orEmpty() }
        text = Regex("""\{\{([\s\S]+?)\}\}""").replace(text) { m ->
            NovelExpr.eval(m.groupValues[1], variables, jsonRoot)
        }
        return text
    }

    /** 按顶层 && / || / %% 切分，忽略括号与引号里的分隔符。 */
    private fun splitCombined(rule: String): Pair<List<String>, String> {
        val marks = mutableListOf<Int>()
        val ops = mutableListOf<String>()
        var depth = 0
        var quote = '\u0000'
        var i = 0
        while (i < rule.length) {
            val c = rule[i]
            if (quote != '\u0000') {
                if (c == quote && (i == 0 || rule[i - 1] != '\\')) quote = '\u0000'
                i++
                continue
            }
            when (c) {
                '\'', '"', '`' -> quote = c
                '(', '[', '{' -> depth++
                ')', ']', '}' -> depth--
                '&', '|', '%' -> {
                    val op = rule.substring(i, i + 2)
                    if (depth == 0 && (op == "&&" || op == "||" || op == "%%")) {
                        marks += i
                        ops += op
                        i += 2
                        continue
                    }
                }
            }
            i++
        }
        if (marks.isEmpty()) return listOf(rule) to ""
        val parts = mutableListOf<String>()
        var start = 0
        marks.forEach { end ->
            parts += rule.substring(start, end)
            start = end + 2
        }
        parts += rule.substring(start)
        return parts to ops.firstOrNull().orEmpty()
    }

    private fun evalSingle(rule: String): List<String> {
        if (rule.isBlank()) return emptyList()
        val jsMarker = rule.indexOf("@js:", ignoreCase = true)
        val scriptJs = if (rule.trimStart().startsWith("<js>", ignoreCase = true)) rule else ""
        val mainRule = when {
            jsMarker >= 0 -> rule.substring(0, jsMarker)
            scriptJs.isNotBlank() -> ""
            else -> rule
        }
        val jsCode = when {
            jsMarker >= 0 -> rule.substring(jsMarker)
            scriptJs.isNotBlank() -> scriptJs
            else -> ""
        }
        val values = evalRule(mainRule)
        if (jsCode.isBlank()) return values
        return values.map { NovelExpr.applyJs(jsCode, it, jsonRoot) }
    }

    private fun evalElements(rule: String): List<Any> {
        if (rule.isBlank()) return emptyList()
        val chunks = rule.split("##")
        val base = chunks.first().trim()
        if (base.isEmpty()) return emptyList()
        // {{...}} 展开出来的是字面量（数字、变量值），不再当选择器处理
        if (base.matches(Regex("-?\\d+(\\.\\d+)?"))) return listOf(base)
        val mode = modeOf(base)
        var selector = when {
            mode == "css" && base.startsWith("@CSS:", true) -> base.substring(5)
            mode == "css" && base.startsWith("@@") -> base.substring(2)
            mode == "xpath" && base.startsWith("@XPath:", true) -> base.substring(7)
            mode == "json" && base.startsWith("@Json:", true) -> base.substring(6)
            else -> base
        }
        return when (mode) {
            "json" -> jsonNodes(selector)
            "xpath" -> xpathNodes(selector)
            else -> htmlElements(selector).map { it }
        }
    }

    private fun evalRule(rule: String): List<String> {
        if (rule.isBlank()) return emptyList()
        val chunks = rule.split("##")
        val base = chunks.first().trim()
        if (base.isEmpty()) return emptyList()
        // {{...}} 展开出来的是字面量（数字、变量值），不再当选择器处理
        if (base.matches(Regex("-?\\d+(\\.\\d+)?"))) return listOf(base)
        val regex = chunks.getOrNull(1).orEmpty()
        val replacement = chunks.getOrNull(2).orEmpty()
        val firstOnly = chunks.size > 3
        val mode = modeOf(base)
        var selector = when {
            mode == "css" && base.startsWith("@CSS:", true) -> base.substring(5)
            mode == "css" && base.startsWith("@@") -> base.substring(2)
            mode == "xpath" && base.startsWith("@XPath:", true) -> base.substring(7)
            mode == "json" && base.startsWith("@Json:", true) -> base.substring(6)
            else -> base
        }

        var values: List<String> = when (mode) {
            "json" -> jsonNodes(selector).map { stringify(it) }
            "xpath" -> xpathValues(selector)
            "css" -> nativeCssValues(selector)
            else -> defaultValues(selector)
        }
        if (regex.isNotBlank()) {
            values = values.map { source ->
                runCatching {
                    val re = Regex(regex)
                    val repl = replacement.replace("\\$", "$")
                    if (firstOnly) re.replaceFirst(source, repl) else re.replace(source, repl)
                }.getOrDefault(source)
            }
        }
        return values.filter { it.isNotBlank() }
    }

    private fun modeOf(rule: String): String = when {
        rule.startsWith("@CSS:", true) -> "css"
        rule.startsWith("@@") -> "css"
        rule.startsWith("@XPath:", true) -> "xpath"
        rule.startsWith("@Json:", true) -> "json"
        rule.startsWith("$.") || rule.startsWith("$[") || isJson -> "json"
        rule.startsWith("/") -> "xpath"
        else -> "html"
    }

    // ---------------------------------------------------------------- HTML

    private fun htmlElements(selector: String): List<Element> {
        if (selector.isBlank()) return listOf(htmlRoot)
        val parts = splitAtTop(selector, '@')
        var current = listOf(htmlRoot)
        parts.forEachIndexed { index, part ->
            val isLast = index == parts.lastIndex
            if (isLast && part in setOf("text", "textNodes", "ownText", "html", "all")) return current
            current = current.flatMap { selectStep(it, part) }
        }
        return current
    }

    private fun defaultValues(selector: String): List<String> {
        val parts = splitAtTop(selector, '@')
        if (parts.isEmpty()) return emptyList()
        val leaves = if (parts.size == 1) listOf(htmlRoot) else {
            var current = listOf(htmlRoot)
            parts.dropLast(1).forEach { current = current.flatMap { el -> selectStep(el, it) } }
            current
        }
        return extract(leaves, parts.last())
    }

    private fun nativeCssValues(selector: String): List<String> {
        val at = selector.lastIndexOf('@')
        if (at < 0) return extract(htmlRoot.select(selector), "text")
        val css = selector.substring(0, at).trim()
        val attr = selector.substring(at + 1).trim()
        return extract(htmlRoot.select(css), attr)
    }

    /** 把 Legado 的 tag./class./id. 与 .n 索引翻译成 Jsoup 查询。 */
    private fun selectStep(parent: Element, raw: String): List<Element> {
        var step = raw.trim().trimStart('@').trim()
        if (step.isBlank()) return listOf(parent)
        if (step.startsWith("@CSS:", true)) step = step.substring(5).trim()
        var index: Int? = null
        val lastDot = step.lastIndexOf('.')
        if (lastDot > 0 && step.substring(lastDot + 1).matches(Regex("-?\\d+"))) {
            index = step.substring(lastDot + 1).toIntOrNull()
            step = step.substring(0, lastDot)
        }
        val css = when {
            step.startsWith("tag.", true) -> step.substring(4)
            step.startsWith("class.", true) -> ".${step.substring(6).replace(' ', '.')}"
            step.startsWith("id.", true) -> "#${step.substring(3)}"
            else -> step
        }
        val found = if (css.isBlank() || css == "*") parent.allElements.filter { it != parent } else parent.select(css)
        if (index == null) return found
        val i = if (index < 0) found.size + index else index
        return listOfNotNull(found.getOrNull(i))
    }

    private fun extract(elements: List<Element>, attr: String): List<String> {
        when (attr) {
            "text" -> return elements.map { it.text() }.filter { it.isNotBlank() }
            "ownText" -> return elements.map { it.ownText() }.filter { it.isNotBlank() }
            "textNodes" -> return elements.mapNotNull { el ->
                el.textNodes().map { it.text().trim() }.filter { it.isNotBlank() }.joinToString("\n").ifBlank { null }
            }
            "html", "all" -> return elements.mapNotNull { el ->
                val clone = el.clone()
                clone.select("script,style").remove()
                if (attr == "all") clone.outerHtml() else clone.html()
            }.filter { it.isNotBlank() }
        }
        return elements.map { it.attr(attr) }.filter { it.isNotBlank() }.distinct()
    }

    // ---------------------------------------------------------------- JSON

    private fun jsonNodes(path: String): List<Any> {
        val root = jsonRoot ?: return emptyList()
        return runCatching<List<Any>> {
            when (val v = JsonPath.read<Any?>(root, path)) {
                null -> emptyList()
                is Iterable<*> -> v.filterNotNull().map { it as Any }
                else -> listOf(v)
            }
        }.getOrDefault(emptyList())
    }

    private fun stringify(value: Any): String = when (value) {
        is Map<*, *> -> value.values.joinToString("\n") { stringify(it ?: "") }
        is Iterable<*> -> value.joinToString("\n") { stringify(it ?: "") }
        else -> value.toString()
    }

    // ---------------------------------------------------------------- XPath

    private fun xpathNodes(raw: String): List<Any> {
        val attr = Regex("""/@([\w:-]+)$""").find(raw)?.groupValues?.get(1)
        val path = if (attr != null) raw.removeSuffix("/@$attr") else raw
        val doc = runCatching { JXDocument.create(content) }.getOrNull() ?: return emptyList()
        val nodes = runCatching { doc.sel(path) }.getOrNull().orEmpty().mapNotNull { it as? JXNode }
        return nodes.map { node: JXNode ->
            if (attr != null) node.asElement()?.attr(attr).orEmpty() else node.toString()
        }.filter { it.isNotBlank() }
    }

    private fun xpathValues(raw: String): List<String> = xpathNodes(raw).map { stringify(it) }

    // ---------------------------------------------------------------- utils

    private fun splitAtTop(text: String, delimiter: Char): List<String> {
        val out = mutableListOf<String>()
        var start = 0
        var depth = 0
        var quote = '\u0000'
        for (i in text.indices) {
            val c = text[i]
            if (quote != '\u0000') {
                if (c == quote && (i == 0 || text[i - 1] != '\\')) quote = '\u0000'
                continue
            }
            when (c) {
                '\'', '"', '`' -> quote = c
                '(', '[', '{' -> depth++
                ')', ']', '}' -> depth--
                delimiter -> if (depth == 0) {
                    out += text.substring(start, i)
                    start = i + 1
                }
            }
        }
        out += text.substring(start)
        return out.map { it.trim() }.filter { it.isNotBlank() }
    }

    companion object {
        /** 规则可能返回绝对 / 相对 URL，统一按来源页补全。 */
        fun absolute(url: String, base: String): String {
            val u = url.trim()
            if (u.isBlank()) return ""
            if (u.startsWith("http://", true) || u.startsWith("https://", true)) return u
            return runCatching {
                java.net.URL(base).let { b ->
                    val resolved = java.net.URL(b, u).toExternalForm()
                    if (u.contains("#") && !resolved.contains("#")) resolved + u.substring(u.indexOf('#')) else resolved
                }
            }.getOrDefault(u)
        }

        /** 规则里的 HTML（正文常见）转纯文本并保留段落。 */
        fun htmlToText(html: String): String {
            if (html.isBlank()) return ""
            if (!html.contains('<')) return html.trim()
            val doc = Jsoup.parse(html)
            doc.select("script,style").remove()
            return doc.select("p,br,div,li,h1,h2,h3").mapNotNull { el ->
                when (el.tagName().lowercase(Locale.ROOT)) {
                    "br" -> ""
                    else -> el.text().trim().ifBlank { null }
                }
            }.joinToString("\n").ifBlank { doc.text().trim() }
        }
    }
}
