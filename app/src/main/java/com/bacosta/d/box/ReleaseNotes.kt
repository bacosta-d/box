package com.bacosta.d.box

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismType

/**
 * GitHub Release body 的轻量 markdown 渲染。
 *
 * 只处理更新说明里实际用到的结构，不引第三方依赖（离线编译）：
 *  - `# ` / `## ` / `### ` 标题
 *  - `- ` 无序列表项
 *  - 行内 `` `code` `` 与 `**bold**` 标记会被去掉（保留文字，不做富样式）
 *  - 空行分段
 *
 * 之前把 release body 原样塞进 PrismAlert 的纯文本，markdown 符号全露出来很杂乱；
 * 第一版渲染器用 AnnotatedString 做行内样式，结果无标记的行被渲染成空串、文字丢失，
 * 因此这里改成纯 String 处理，优先保证「每段文字都完整显示」。
 */
@Composable
fun ReleaseNotes(markdown: String, modifier: Modifier = Modifier) {
    val colors = LocalPrismColors.current
    Column(modifier.fillMaxWidth()) {
        val lines = markdown.lineSequence().map { it.trimEnd() }.toList()
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            when {
                line.isEmpty() -> {
                    Spacer(Modifier.height(6.dp))
                    i++
                }

                line.startsWith("### ") -> {
                    NotesTitle(line.removePrefix("### ").plain())
                    i++
                }

                line.startsWith("## ") -> {
                    NotesTitle(line.removePrefix("## ").plain())
                    i++
                }

                line.startsWith("# ") -> {
                    NotesTitle(line.removePrefix("# ").plain())
                    i++
                }

                line == "-" || line.startsWith("- ") -> {
                    val text = if (line == "-") "" else line.removePrefix("- ").plain()
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Text(
                            text = "•",
                            style = PrismType.Body,
                            color = colors.primary,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                        Text(
                            text = text,
                            style = PrismType.Subheadline,
                            color = colors.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    i++
                }

                else -> {
                    // 连续普通行合并成一段，遇空行或结构行停止
                    val sb = StringBuilder(line)
                    var j = i + 1
                    while (j < lines.size) {
                        val next = lines[j].trim()
                        if (next.isEmpty() || next.startsWith("#") || next == "-" || next.startsWith("- ")) break
                        sb.append(' ').append(next)
                        j++
                    }
                    Text(
                        text = sb.toString().plain(),
                        style = PrismType.Subheadline,
                        color = colors.onSurface,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    )
                    i = j
                }
            }
        }
    }
}

@Composable
private fun NotesTitle(text: String) {
    val colors = LocalPrismColors.current
    Text(
        text = text,
        style = PrismType.BodyEmphasized,
        color = colors.onSurface,
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp),
    )
}

/** 去掉行内 markdown 标记符号，只保留可读文字。 */
private fun String.plain(): String = this
    .replace("`", "")
    .replace("**", "")
