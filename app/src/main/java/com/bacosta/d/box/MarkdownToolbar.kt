package com.bacosta.d.box

import ui.feice.mochi.icons.MochiLucideIcon

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import ui.feice.mochi.basic.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismDropdownList
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismType

/**
 * 笔记编辑器的 markdown 格式工具栏（对齐常见在线 markdown 编辑器的工具栏），
 * 上面一排是常用行内格式，末尾「更多」展开块级元素：列表 / 任务 / 引用 / 表格 /
 * 代码块 / 分割线 / 公式。
 *
 * 只负责发出 [MarkdownAction]，真正改写文本与选区由 [MarkdownEdit] 完成。
 */
@Composable
fun MarkdownToolbar(
    onAction: (MarkdownAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPrismColors.current
    var moreOpen by remember { mutableStateOf(false) }

    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ToolButton(label = "B", contentDescription = "粗体", icon = {
            MochiLucideIcon(
                name = "letter-b",
                contentDescription = null,
                tint = colors.onSurface,
                size = 22.dp,
                modifier = Modifier.size(18.dp),
            )
        }) { onAction(MarkdownAction.BOLD) }
        ToolButton(label = "I", contentDescription = "斜体", icon = {
            MochiLucideIcon(
                name = "italic",
                contentDescription = null,
                tint = colors.onSurface,
                size = 22.dp,
                modifier = Modifier.size(18.dp),
            )
        }) { onAction(MarkdownAction.ITALIC) }
        Divider()
        ToolButton(label = "H1", contentDescription = "一级标题", text = "H1") { onAction(MarkdownAction.H1) }
        ToolButton(label = "H2", contentDescription = "二级标题", text = "H2") { onAction(MarkdownAction.H2) }
        ToolButton(label = "H3", contentDescription = "三级标题", text = "H3") { onAction(MarkdownAction.H3) }
        Divider()
        ToolButton(label = "链接", contentDescription = "链接", icon = {
            MochiLucideIcon(
                name = "link",
                contentDescription = null,
                tint = colors.onSurface,
                size = 22.dp,
                modifier = Modifier.size(18.dp),
            )
        }) { onAction(MarkdownAction.LINK) }
        ToolButton(label = "行内代码", contentDescription = "行内代码", icon = {
            MochiLucideIcon(
                name = "code",
                contentDescription = null,
                tint = colors.onSurface,
                size = 22.dp,
                modifier = Modifier.size(18.dp),
            )
        }) { onAction(MarkdownAction.INLINE_CODE) }
        Divider()
        Box {
            ToolButton(label = "更多", contentDescription = "更多格式", icon = {
                MochiLucideIcon(
                    name = "ellipsis",
                    contentDescription = null,
                    tint = colors.onSurface,
                    size = 22.dp,
                    modifier = Modifier.size(18.dp),
                )
            }) { moreOpen = true }
            PrismDropdownList(
                expanded = moreOpen,
                onDismissRequest = { moreOpen = false },
                options = MORE_OPTIONS,
                selected = "",
                onSelect = { value ->
                    MORE_ACTIONS[value]?.let(onAction)
                    moreOpen = false
                },
                yOffset = 40.dp,
                width = 190.dp,
            )
        }
    }
}

@Composable
private fun ToolButton(
    label: String,
    contentDescription: String,
    icon: (@Composable () -> Unit)? = null,
    text: String? = null,
    onClick: () -> Unit,
) {
    val colors = LocalPrismColors.current
    PrismBarButton(onClick = onClick) {
        when {
            icon != null -> icon()
            text != null -> Text(
                text = text,
                style = PrismType.Caption1Emphasized,
                color = colors.onSurface,
            )
            else -> Text(label, style = PrismType.Caption1, color = colors.onSurface)
        }
    }
}

@Composable
private fun Divider() {
    val colors = LocalPrismColors.current
    Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(18.dp).background(colors.onSurface.copy(alpha = 0.12f)))
}

private val MORE_OPTIONS = listOf(
    "bullet" to "无序列表",
    "ordered" to "有序列表",
    "task" to "任务列表",
    "quote" to "引用",
    "table" to "表格",
    "code" to "代码块",
    "divider" to "分割线",
    "inline_math" to "行内公式",
    "block_math" to "块级公式",
)

private val MORE_ACTIONS = mapOf(
    "bullet" to MarkdownAction.BULLET,
    "ordered" to MarkdownAction.ORDERED,
    "task" to MarkdownAction.TASK,
    "quote" to MarkdownAction.QUOTE,
    "table" to MarkdownAction.TABLE,
    "code" to MarkdownAction.CODE_BLOCK,
    "divider" to MarkdownAction.DIVIDER,
    "inline_math" to MarkdownAction.INLINE_MATH,
    "block_math" to MarkdownAction.BLOCK_MATH,
)
