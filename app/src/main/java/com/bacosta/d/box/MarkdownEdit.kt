package com.bacosta.d.box

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/** 编辑工具栏能做的所有 markdown 操作。 */
enum class MarkdownAction {
    BOLD, ITALIC, INLINE_CODE, H1, H2, H3, LINK,
    BULLET, ORDERED, TASK, QUOTE, TABLE, CODE_BLOCK, DIVIDER,
    INLINE_MATH, BLOCK_MATH,
}

/**
 * 把编辑工具栏的一个动作作用到 [TextFieldValue] 上，返回新的文本与选区。
 *
 * 纯函数、不依赖 Compose 状态，方便在编辑器外复用与测试。
 * 行级操作（标题 / 列表 / 引用）按当前选区覆盖的整行处理；插入块会自动补换行，
 * 避免把代码块、表格粘到上一行末尾。
 */
object MarkdownEdit {

    fun apply(value: TextFieldValue, action: MarkdownAction): TextFieldValue = when (action) {
        MarkdownAction.BOLD -> wrap(value, "**", "**", "粗体文字")
        MarkdownAction.ITALIC -> wrap(value, "*", "*", "斜体文字")
        MarkdownAction.INLINE_CODE -> wrap(value, "`", "`", "code")
        MarkdownAction.LINK -> link(value)
        MarkdownAction.H1 -> heading(value, 1)
        MarkdownAction.H2 -> heading(value, 2)
        MarkdownAction.H3 -> heading(value, 3)
        MarkdownAction.BULLET -> togglePrefix(value, "- ")
        MarkdownAction.ORDERED -> numbered(value)
        MarkdownAction.TASK -> togglePrefix(value, "- [ ] ")
        MarkdownAction.QUOTE -> togglePrefix(value, "> ")
        MarkdownAction.TABLE -> insertBlock(value, "| 列 1 | 列 2 |\n| --- | --- |\n| 内容 | 内容 |")
        MarkdownAction.CODE_BLOCK -> insertBlock(value, "```\n代码\n```")
        MarkdownAction.DIVIDER -> insertBlock(value, "---")
        MarkdownAction.INLINE_MATH -> wrap(value, "$", "$", "公式")
        MarkdownAction.BLOCK_MATH -> insertBlock(value, "$$\n公式\n$$")
    }

    /** 在光标/选区处直接插入一段文本（替换选中的内容），游标停在插入内容之后。 */
    fun replaceSelection(v: TextFieldValue, insertion: String): TextFieldValue {
        val start = minOf(v.selection.start, v.selection.end)
        val end = maxOf(v.selection.start, v.selection.end)
        val newText = v.text.substring(0, start) + insertion + v.text.substring(end)
        return TextFieldValue(newText, TextRange(start + insertion.length))
    }

    /** 用前后缀包裹选区；空选区插入占位文本并选中它，方便直接输入替换。 */
    private fun wrap(v: TextFieldValue, prefix: String, suffix: String, placeholder: String): TextFieldValue {
        val start = minOf(v.selection.start, v.selection.end)
        val end = maxOf(v.selection.start, v.selection.end)
        val selected = v.text.substring(start, end)
        val inner = selected.ifEmpty { placeholder }
        val newText = v.text.substring(0, start) + prefix + inner + suffix + v.text.substring(end)
        val newStart = start + prefix.length
        val newEnd = newStart + inner.length
        return TextFieldValue(newText, TextRange(newStart, newEnd))
    }

    private fun link(v: TextFieldValue): TextFieldValue {
        val start = minOf(v.selection.start, v.selection.end)
        val end = maxOf(v.selection.start, v.selection.end)
        val selected = v.text.substring(start, end)
        val label = selected.ifEmpty { "链接文字" }
        val insertion = "[$label](https://)"
        val newText = v.text.substring(0, start) + insertion + v.text.substring(end)
        val urlStart = start + label.length + 3 // "[label](" 之后
        // 选中 url 占位（https://），方便直接粘贴替换
        return TextFieldValue(newText, TextRange(urlStart, urlStart + "https://".length))
    }

    private fun heading(v: TextFieldValue, level: Int): TextFieldValue {
        val marker = "#".repeat(level) + " "
        return transformLines(v) { line, _ ->
            val trimmed = line.trimStart()
            val existing = HEADING_PREFIX.find(trimmed)
            val body = if (existing != null) trimmed.removeRange(existing.range) else trimmed
            if (existing?.value == marker) body else marker + body
        }
    }

    private fun numbered(v: TextFieldValue): TextFieldValue =
        transformLines(v) { line, index ->
            val trimmed = line.trimStart()
            val existing = ORDERED_PREFIX.find(trimmed)
            val body = if (existing != null) trimmed.removeRange(existing.range) else trimmed
            "${index + 1}. $body"
        }

    /** 行级前缀开关：所有选中行都有此前缀则去掉，否则统一加上。 */
    private fun togglePrefix(v: TextFieldValue, prefix: String): TextFieldValue {
        val selStart = minOf(v.selection.start, v.selection.end)
        val selEnd = maxOf(v.selection.start, v.selection.end)
        val lines = selectedLines(v.text, selStart, selEnd).map { it.trimStart() }
        val allHave = lines.all { it.startsWith(prefix) }
        return transformLines(v) { line, _ ->
            val trimmed = line.trimStart()
            if (allHave) {
                trimmed.removePrefix(prefix)
            } else {
                // 任务列表先去掉已有的无序列表前缀，避免叠成「- [ ] - 文本」
                val body = if (prefix.startsWith("- [")) {
                    trimmed.removePrefix("- [ ] ").removePrefix("- [x] ")
                        .removePrefix("- [X] ").removePrefix("- ").removePrefix("* ")
                } else {
                    trimmed.removePrefix(prefix)
                }
                prefix + body
            }
        }
    }

    private fun selectedLines(text: String, selStart: Int, selEnd: Int): List<String> {
        val lineStart = if (selStart == 0) 0 else text.lastIndexOf('\n', selStart - 1) + 1
        val lineEnd = text.indexOf('\n', selEnd).let { if (it < 0) text.length else it }
        return text.substring(lineStart, lineEnd).split('\n')
    }

    /**
     * 对选区覆盖的每一行做变换。变换后选区收缩到变换后文本的末尾游标，
     * 避免行长度变化导致旧选区越界。
     */
    private fun transformLines(
        v: TextFieldValue,
        transform: (line: String, index: Int) -> String,
    ): TextFieldValue {
        val text = v.text
        val selStart = minOf(v.selection.start, v.selection.end)
        val selEnd = maxOf(v.selection.start, v.selection.end)
        val lineStart = if (selStart == 0) 0 else text.lastIndexOf('\n', selStart - 1) + 1
        val lineEnd = text.indexOf('\n', selEnd).let { if (it < 0) text.length else it }
        val block = text.substring(lineStart, lineEnd)
        val lines = block.split('\n')
        val newBlock = lines.mapIndexed { idx, line -> transform(line, idx) }.joinToString("\n")
        val newText = text.substring(0, lineStart) + newBlock + text.substring(lineEnd)
        return TextFieldValue(newText, TextRange(lineStart + newBlock.length))
    }

    /** 在当前光标处插入一个独立块，前后没有换行时补齐换行。 */
    private fun insertBlock(v: TextFieldValue, block: String): TextFieldValue {
        val start = minOf(v.selection.start, v.selection.end)
        val end = maxOf(v.selection.start, v.selection.end)
        val text = v.text
        val before = if (start == 0 || text[start - 1] == '\n') "" else "\n"
        val after = if (end == text.length || text[end] == '\n') "" else "\n"
        val insertion = before + block + after
        val newText = text.substring(0, start) + insertion + text.substring(end)
        // 新块后面放游标；若在末尾则停在块尾
        val cursor = start + insertion.length
        return TextFieldValue(newText, TextRange(cursor))
    }

    private val HEADING_PREFIX = Regex("""^#{1,6}\s+""")
    private val ORDERED_PREFIX = Regex("""^\d+\.\s+""")
}
