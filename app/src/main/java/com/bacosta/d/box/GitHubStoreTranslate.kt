package com.bacosta.d.box

import com.bacosta.d.box.core.BoxHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers as CoroutineDispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * GitHub 商店的自动翻译：简介与 README 自动翻成简体中文，无需密钥。
 *
 * 走 yujn 的免费翻译接口（有道翻译，返回纯文本「翻译前 / 翻译后」三段）。
 * 该接口只适合单行短句，会截断长文本，所以这里把长句按标点切短再逐段翻；
 * README 跳过代码块、URL 与已是中文的行，逐行翻译，结果按文本缓存。
 */
object GitHubStoreTranslate {

    private const val API = "https://api.yujn.cn/api/fanyi.php?msg="
    private const val MAX_CHUNK = 90
    private const val MAX_README_LINES = 160
    private const val MAX_README_CHARS = 12_000

    private val client = BoxHttp.withTimeouts(connectMs = 15_000, readMs = 25_000, writeMs = 15_000)
    private val cache = ConcurrentHashMap<String, String>()

    private val HTML_BR = Regex("(?i)<br\\s*/?>")
    private val HTML_COMMENT = Regex("(?s)<!--.*?-->")
    private val HTML_TAG = Regex("<[^>]*>")
    private val MD_LINK = Regex("\\[([^]]*)]\\([^)]*\\)")
    private val ORDERED_PREFIX = Regex("^\\d+\\.\\s")
    private val INLINE_CODE = Regex("`[^`]+`")
    private val LINK_TARGET = Regex("(!?\\[[^]]*])\\(([^)]*)\\)")
    private val BARE_URL = Regex("https?://[^\\s)）]+")
    private val PLACEHOLDER = Regex("__\\s*P(\\d+)\\s*__")
    private val SENTENCE_BREAK = Regex("(?<=[.!?。！？])\\s+")

    /** 一段文本是否已经主要是中文：是就不翻，避免中文被翻成英文。 */
    fun isMostlyChinese(text: String): Boolean {
        val letters = text.count { it.isLetter() }
        if (letters == 0) return false
        val cjk = text.count { isCjk(it.code) }
        return cjk > 0 && cjk * 10 >= letters * 3
    }

    private fun isCjk(code: Int): Boolean =
        code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF || code in 0xF900..0xFAFF

    /**
     * 把 README 的 HTML / Markdown 标记清成纯文本，供显示与翻译共用。
     * 图片行由界面单独提取渲染，这里只处理文字，避免 `<b>`、`&lt;` 被当成正文。
     */
    fun plainText(raw: String): String {
        var text = raw
        text = HTML_BR.replace(text, "\n")
        text = HTML_COMMENT.replace(text, "")
        text = HTML_TAG.replace(text, "")
        // README 里常有 &amp;lt; 这种双重转义，解两遍
        repeat(2) {
            text = text
                .replace("&nbsp;", " ")
                .replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'")
                .replace("&amp;", "&")
        }
        text = MD_LINK.replace(text, "$1")
        return text.replace("**", "").replace("`", "").trim()
    }

    /** 简介：整段翻译，长句按标点切短。 */
    suspend fun translateText(text: String): String = withContext(Dispatchers.IO) {
        if (text.isBlank() || isMostlyChinese(text)) return@withContext text
        val out = StringBuilder()
        for (chunk in splitChunks(text.trim())) {
            val part = translateChunk(chunk)
            if (out.isNotEmpty() && !isCjk(out.last().code) && out.last() !in "。！？；：，,.!?;:") {
                out.append(' ')
            }
            out.append(part)
        }
        out.toString().trim().ifBlank { text }
    }

    /**
     * README：逐行翻译，跳过代码块 / 空行 / 表格 / 纯符号行 / 已是中文的行；
     * 标题、列表、引用的前缀保留，行内代码与链接地址用占位符保护。
     * [onLine] 每译好一行回调一次（原文行号 -> 译文），方便界面增量替换。
     */
    suspend fun translateReadme(
        readme: String,
        onLine: (Int, String) -> Unit = { _, _ -> },
    ): List<String> = withContext(Dispatchers.IO) {
        val lines = readme.lines()
        val out = lines.toMutableList()
        val semaphore = Semaphore(4)
        val jobs = mutableListOf<Pair<Int, String>>()
        var code = false
        var chars = 0
        var count = 0
        for ((index, raw) in lines.withIndex()) {
            val trimmed = raw.trim()
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                code = !code
                continue
            }
            if (code || trimmed.isEmpty()) continue
            // 图片行原样保留，交给界面渲染；表格、注释也不翻
            if (trimmed.contains("![") ||
                trimmed.contains("<img", ignoreCase = true) ||
                trimmed.contains("<picture", ignoreCase = true)
            ) continue
            if (trimmed.startsWith("|") || trimmed.startsWith("<!--")) continue
            // HTML 行先清成纯文本再翻，避免标签和实体被翻成乱码
            val source = if (trimmed.contains("<")) plainText(trimmed) else trimmed
            if (source.isBlank() || source.none { it.isLetter() }) continue
            if (trimmed.length > MAX_README_CHARS) continue
            if (isMostlyChinese(trimmed)) continue
            if (trimmed.none { it.isLetter() }) continue
            if (count >= MAX_README_LINES || chars >= MAX_README_CHARS) break
            chars += trimmed.length
            count += 1
            jobs += index to source
        }
        coroutineScope {
            jobs.map { (index, line) ->
                async {
                    val translated = semaphore.withPermit {
                        runCatching { translateLine(line) }.getOrNull()
                    }
                    if (!translated.isNullOrBlank()) {
                        out[index] = translated
                        withContext(CoroutineDispatchers.Main) { onLine(index, translated) }
                    }
                }
            }.awaitAll()
        }
        out
    }

    /** 单行翻译：保留标题 / 列表 / 引用前缀，保护行内代码与链接地址。 */
    suspend fun translateLine(line: String): String {
        val raw = line.trim()
        if (raw.isEmpty() || raw.contains("![") || isMostlyChinese(raw)) return line
        // 前缀：标题、列表、引用、有序列表
        val prefix = when {
            raw.startsWith("#") -> raw.takeWhile { it == '#' } + " "
            raw.startsWith("- ") || raw.startsWith("* ") || raw.startsWith("+ ") -> raw.take(2)
            raw.startsWith("> ") -> "> "
            ORDERED_PREFIX.containsMatchIn(raw) -> raw.substringBefore(' ') + " "
            else -> ""
        }
        val body = raw.removePrefix(prefix)
        // 保护行内代码与 URL；链接保留 label 可翻，只把地址换成占位符
        val protected = mutableListOf<String>()
        var text = body
        text = INLINE_CODE.replace(text) { m ->
            protected += m.value
            "__P${protected.size - 1}__"
        }
        text = LINK_TARGET.replace(text) { m ->
            protected += m.groupValues[2]
            "${m.groupValues[1]}(__P${protected.size - 1}__)"
        }
        text = BARE_URL.replace(text) { m ->
            protected += m.value
            "__P${protected.size - 1}__"
        }
        if (text.isBlank() || text.none { it.isLetter() }) return line
        val translated = translateText(text)
        var restored = translated
        for ((i, value) in protected.withIndex()) {
            restored = restored
                .replace("__P${i}__", value)
                .replace("__P${i}__", value)
        }
        // 接口偶尔把占位符翻坏（如加空格），兜底清理
        restored = PLACEHOLDER.replace(restored) { m ->
            protected.getOrNull(m.groupValues[1].toIntOrNull() ?: -1) ?: m.value
        }
        return prefix + restored.trim().ifBlank { body }
    }

    /** 按句号 / 问号 / 感叹号 / 换行切短，拼到不超过 [MAX_CHUNK] 字符。 */
    private fun splitChunks(text: String): List<String> {
        if (text.length <= MAX_CHUNK) return listOf(text)
        val sentences = SENTENCE_BREAK.split(text).filter { it.isNotBlank() }
        val out = mutableListOf<String>()
        val current = StringBuilder()
        for (s in sentences) {
            if (s.length > MAX_CHUNK) {
                if (current.isNotEmpty()) {
                    out += current.toString()
                    current.setLength(0)
                }
                // 超长句子按逗号 / 空格硬切
                var rest = s
                while (rest.length > MAX_CHUNK) {
                    val cut = rest.lastIndexOfAny(charArrayOf(',', '，', ';', '；', ' '), MAX_CHUNK)
                        .takeIf { it > 20 } ?: MAX_CHUNK
                    out += rest.substring(0, cut + 1).trim()
                    rest = rest.substring(cut + 1).trim()
                }
                if (rest.isNotEmpty()) current.append(rest)
            } else if (current.length + s.length + 1 > MAX_CHUNK) {
                out += current.toString()
                current.setLength(0)
                current.append(s)
            } else {
                if (current.isNotEmpty()) current.append(' ')
                current.append(s)
            }
        }
        if (current.isNotEmpty()) out += current.toString()
        return out.filter { it.isNotBlank() }
    }

    private fun translateChunk(chunk: String): String {
        if (chunk.isBlank()) return ""
        cache[chunk]?.let { return it }
        val url = API + URLEncoder.encode(chunk, "UTF-8")
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36")
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}")
                val result = body
                    .substringAfterLast("翻译后：")
                    .trim()
                    .ifBlank { chunk }
                cache[chunk] = result
                result
            }
        } catch (_: Exception) {
            chunk
        }
    }
}
