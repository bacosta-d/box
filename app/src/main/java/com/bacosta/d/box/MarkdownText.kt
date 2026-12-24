package com.bacosta.d.box

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import ui.feice.mochi.basic.Text
import io.github.prism.ui.PrismAnnotatedText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.notes.NoteImages
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismType
import io.github.prism.ui.squircle

/**
 * 共用的轻量 markdown 渲染（不引第三方依赖，离线可编译）。
 *
 * 更新弹窗的 GitHub Release body 和笔记工具正文都走这一份，不再各写一套。
 * 支持：# / ## / ### 标题、无序/有序列表、引用、代码块与行内代码、
 * 粗体 `**x**`、斜体 `*x*`、链接 `[text](url)`、分隔线、空行分段。
 *
 * 行内富样式按标记切段，段内没有标记就整段 plain append——保证「没有标记的
 * 文字原样输出」，不重蹈早期版本把无标记行渲染成空串的覆辙。
 */
@Composable
fun MarkdownText(markdown: String, modifier: Modifier = Modifier) {
    val colors = LocalPrismColors.current
    val lines = markdown.lineSequence().map { it.trimEnd() }.toList()
    var i = 0
    var inCode = false
    val codeSb = StringBuilder()

    Column(modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        while (i < lines.size) {
            val line = lines[i]

            // 代码块：``` 之间原样等宽输出
            if (line.trim().startsWith("```")) {
                if (!inCode) {
                    inCode = true
                    codeSb.setLength(0)
                } else {
                    inCode = false
                    Text(
                        text = codeSb.toString().trimEnd(),
                        style = PrismType.Footnote.copy(fontFamily = FontFamily.Monospace),
                        color = colors.onSurface,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    )
                }
                i++
                continue
            }
            if (inCode) {
                codeSb.append(line).append('\n')
                i++
                continue
            }

            val trimmed = line.trim()
            when {
                trimmed.isEmpty() -> {
                    i++ // 空行分段：靠下面的 Text 间距体现，跳过
                }

                trimmed == "---" || trimmed == "***" -> {
                    Text(
                        text = "──────────",
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    )
                    i++
                }

                IMAGE_LINE.matches(trimmed) -> {
                    val match = IMAGE_LINE.matchEntire(trimmed)!!
                    val alt = match.groupValues[1]
                    val src = match.groupValues[2]
                    MarkdownImage(src = src, alt = alt)
                    i++
                }

                trimmed.startsWith("# ") || trimmed.startsWith("## ") || trimmed.startsWith("### ") -> {
                    val level = trimmed.takeWhile { it == '#' }.length
                    val text = trimmed.removePrefix("#".repeat(level)).trim()
                    // 标题走语义字阶，保留各自行高，避免只改字号把 22sp 标题压进 22sp 行高。
                    val headingStyle = when (level) {
                        1 -> PrismType.Title2
                        2 -> PrismType.Title3
                        else -> PrismType.Headline
                    }
                    PrismAnnotatedText(
                        text = annotateInline(text, colors.primary),
                        style = headingStyle,
                        color = colors.onSurface,
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp),
                    )
                    i++
                }

                trimmed == "$$" && !inCode -> {
                    // 块级公式：$$ ... $$ 之间按等宽 + 主色居中展示
                    val end = (i + 1 until lines.size).firstOrNull { lines[it].trim() == "$$" } ?: lines.size
                    val expr = lines.subList(i + 1, end).joinToString("\n").trim()
                    if (expr.isNotEmpty()) {
                        Text(
                            text = expr,
                            style = PrismType.Body.copy(fontFamily = FontFamily.Monospace),
                            color = colors.primary,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        )
                    }
                    i = if (end < lines.size) end + 1 else lines.size
                }

                TASK_LINE.matchEntire(trimmed) != null -> {
                    val match = TASK_LINE.matchEntire(trimmed)!!
                    val checked = match.groupValues[1].equals("x", ignoreCase = true)
                    val body = match.groupValues[2]
                    PrismAnnotatedText(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = colors.primary)) {
                                append(if (checked) "☑ " else "☐ ")
                            }
                            append(annotateInline(body, colors.primary))
                        },
                        style = PrismType.Subheadline,
                        color = if (checked) colors.onSurfaceVariant else colors.onSurface,
                        modifier = Modifier.fillMaxWidth().padding(start = 8.dp, top = 2.dp, bottom = 2.dp),
                    )
                    i++
                }

                TABLE_ROW.matches(trimmed) -> {
                    // 收集连续的表格行（含分隔行 | --- |），渲染成多行对齐文本
                    val rows = mutableListOf<String>()
                    var j = i
                    while (j < lines.size && TABLE_ROW.matches(lines[j].trim())) {
                        rows += lines[j].trim()
                        j++
                    }
                    val cells = rows
                        .filterNot { TABLE_SEP.matches(it) }
                        .map { row ->
                            row.removePrefix("|").removeSuffix("|")
                                .split("|").map { it.trim() }
                        }
                    if (cells.isNotEmpty()) {
                        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                            cells.forEachIndexed { r, cols ->
                                val line = cols.joinToString("  |  ")
                                PrismAnnotatedText(
                                    text = annotateInline(line, colors.primary),
                                    style = if (r == 0) PrismType.FootnoteEmphasized
                                    else PrismType.Footnote,
                                    color = colors.onSurface,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(colors.onSurface.copy(alpha = if (r == 0) 0.06f else 0.02f))
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                    i = j
                }

                trimmed == "-" || trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                    val body = trimmed.removePrefix("- ").removePrefix("* ").removePrefix("-")
                    PrismAnnotatedText(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = colors.primary)) { append("• ") }
                            append(annotateInline(body, colors.primary))
                        },
                        style = PrismType.Subheadline,
                        color = colors.onSurface,
                        modifier = Modifier.fillMaxWidth().padding(start = 8.dp, top = 2.dp, bottom = 2.dp),
                    )
                    i++
                }

                ORDERED.matchEntire(trimmed) != null -> {
                    val body = trimmed.substringAfter(". ")
                    PrismAnnotatedText(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = colors.primary)) { append(trimmed.substringBefore(". ") + ". ") }
                            append(annotateInline(body, colors.primary))
                        },
                        style = PrismType.Subheadline,
                        color = colors.onSurface,
                        modifier = Modifier.fillMaxWidth().padding(start = 8.dp, top = 2.dp, bottom = 2.dp),
                    )
                    i++
                }

                trimmed.startsWith("> ") || trimmed == ">" -> {
                    val body = trimmed.removePrefix("> ").removePrefix(">")
                    PrismAnnotatedText(
                        text = annotateInline(body, colors.primary),
                        style = PrismType.Subheadline.copy(fontStyle = FontStyle.Italic),
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = 2.dp, bottom = 2.dp),
                    )
                    i++
                }

                else -> {
                    // 连续普通行合并成一段，遇空行或结构行停止
                    val sb = StringBuilder(line.trim())
                    var j = i + 1
                    while (j < lines.size) {
                        val next = lines[j].trim()
                        if (next.isEmpty() || next.startsWith("#") || next.startsWith("```") ||
                            IMAGE_LINE.matches(next) || next == "$$" ||
                            TASK_LINE.matchEntire(next) != null || TABLE_ROW.matches(next) ||
                            next == "-" || next.startsWith("- ") || next.startsWith("* ") ||
                            next.startsWith("> ") || next == ">" || next == "---" ||
                            ORDERED.matchEntire(next) != null
                        ) break
                        sb.append(' ').append(next)
                        j++
                    }
                    PrismAnnotatedText(
                        text = annotateInline(sb.toString(), colors.primary),
                        style = PrismType.Subheadline,
                        color = colors.onSurface,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    )
                    i = j
                }
            }
        }
        // 代码块没闭合时也把已收集的内容显示出来
        if (inCode && codeSb.isNotEmpty()) {
            Text(
                text = codeSb.toString().trimEnd(),
                style = PrismType.Footnote.copy(fontFamily = FontFamily.Monospace),
                color = colors.onSurface,
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            )
        }
    }
}

/** 解码缓存：同一张本地图片在预览里反复出现时不重复读盘解码。 */
private val imageCache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int = maxOf(1, value.byteCount)
}

/** markdown 图片块 `![alt](路径)`：本地图片（绝对路径或 notes 目录下的相对路径）直接渲染。 */
@Composable
private fun MarkdownImage(src: String, alt: String) {
    val colors = LocalPrismColors.current
    val path = src.trim()
    val local = !path.startsWith("http://", true) && !path.startsWith("https://", true)
    val context = androidx.compose.ui.platform.LocalContext.current
    val resolvedKey = remember(path, context) {
        runCatching { NoteImages.resolve(context, path)?.absolutePath }.getOrNull() ?: path
    }
    var bitmap by remember(path, resolvedKey) { mutableStateOf<Bitmap?>(imageCache.get(resolvedKey)) }
    LaunchedEffect(path, resolvedKey) {
        if (bitmap == null && local) {
            val decoded = NoteImages.decode(context, path)
            if (decoded != null) imageCache.put(resolvedKey, decoded)
            bitmap = decoded
        }
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap!!.asImageBitmap(),
            contentDescription = alt.ifBlank { null },
            contentScale = ContentScale.FillWidth,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp)
                .clip(squircle(10.dp)),
        )
    } else {
        Text(
            text = if (local) "图片加载失败：${alt.ifBlank { path }}" else "图片：${alt.ifBlank { path }}",
            style = PrismType.Footnote,
            color = colors.onSurfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp)
                .background(colors.onSurface.copy(alpha = 0.05f))
                .padding(10.dp),
        )
    }
}

private val ORDERED = Regex("""^\d+\.\s+.*$""")
private val IMAGE_LINE = Regex("""^!\[([^\]]*)]\(([^)]+)\)$""")
private val TASK_LINE = Regex("""^[-*]\s+\[([ xX])]\s+(.*)$""")
private val TABLE_ROW = Regex("""^\|.*\|$""")
private val TABLE_SEP = Regex("""^\|?\s*:?-{2,}:?\s*(\|\s*:?-{2,}:?\s*)*\|?$""")

/** 行内标记：粗体 / 斜体 / 行内代码 / 链接。按出现位置切段，无标记的整段原样输出。 */
private fun annotateInline(text: String, linkColor: Color): AnnotatedString = buildAnnotatedString {
    var cursor = 0
    while (cursor < text.length) {
        val match = INLINE.find(text, cursor)
        if (match == null) {
            append(text.substring(cursor))
            break
        }
        if (match.range.first > cursor) append(text.substring(cursor, match.range.first))
        val token = match.value
        when {
            token.startsWith("`") -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) {
                append(token.removeSurrounding("`"))
            }
            token.startsWith("**") -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                append(token.removeSurrounding("**"))
            }
            token.startsWith("[") -> {
                val label = token.substringBefore("]").removePrefix("[")
                withStyle(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)) {
                    append(label)
                }
            }
            token.startsWith("$") -> withStyle(
                SpanStyle(color = linkColor, fontFamily = FontFamily.Monospace),
            ) { append(token.removeSurrounding("$")) }
            else -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                append(token.removeSurrounding("*"))
            }
        }
        cursor = match.range.last + 1
    }
}

private val INLINE = Regex("""`[^`]+`|\*\*[^*]+\*\*|\$[^$\n]+\$|\*[^*\n]+\*|\[[^\]]+\]\([^)]+\)""")
private val CODE_BLOCK = Regex("```[\\s\\S]*?```")
private val IMAGE_TAG = Regex("!\\[([^\\]]*)]\\([^)]+\\)")
private val HEADING_PREFIX = Regex("^\\s{0,3}#{1,6}\\s+", RegexOption.MULTILINE)
private val QUOTE_PREFIX = Regex("^\\s{0,3}>\\s?", RegexOption.MULTILINE)
private val TASK_PREFIX = Regex("^\\s*[-*]\\s+\\[[ xX]]\\s+", RegexOption.MULTILINE)
private val BULLET_PREFIX = Regex("^\\s*[-*]\\s+", RegexOption.MULTILINE)
private val ORDERED_PREFIX = Regex("^\\s*\\d+\\.\\s+", RegexOption.MULTILINE)
private val TABLE_SEP_LINE = Regex("^\\s*\\|?\\s*:?-{2,}:?.*$", RegexOption.MULTILINE)

/** 去掉所有行内 / 块级 markdown 标记，得到纯文字（列表卡片摘要用）。 */
fun markdownPlainText(markdown: String): String = markdown
    .replace(CODE_BLOCK, " ")
    .replace(IMAGE_TAG) { m -> m.groupValues[1].ifBlank { "图片" } }
    .replace(INLINE) { m ->
        val token = m.value
        when {
            token.startsWith("`") -> token.removeSurrounding("`")
            token.startsWith("**") -> token.removeSurrounding("**")
            token.startsWith("[") -> token.substringBefore("]").removePrefix("[")
            token.startsWith("$") -> token.removeSurrounding("$")
            else -> token.removeSurrounding("*")
        }
    }
    .replace(HEADING_PREFIX, "")
    .replace(QUOTE_PREFIX, "")
    .replace(TASK_PREFIX, "")
    .replace(BULLET_PREFIX, "")
    .replace(ORDERED_PREFIX, "")
    .replace(TABLE_SEP_LINE, "")
    .replace("|", " ")
    .replace("──────────", "")
    .replace("$$", "")
