package com.bacosta.d.box

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismSheetHeader
import io.github.prism.ui.PrismType
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon

/**
 * 一页工具的「帮助」内容。
 *
 * 工具页只留功能名称与必要操作，解释性的文字（实现方式、限制、注意事项）
 * 全部收进这里，由标题栏的「?」按钮弹出：用户想看时再看，不看就不占版面。
 */
data class ToolHelp(
    val title: String,
    val sections: List<Section> = emptyList(),
) {
    /** 一段说明；[title] 为空时只出正文。 */
    data class Section(val title: String? = null, val text: String)
}

/**
 * 标题栏的「?」按钮：点开一个底部弹层显示 [help]。
 *
 * 所有工具页共用这一个按钮，页面上只写帮助文案本身。
 */
@Composable
fun BoxHelpButton(help: ToolHelp) {
    val colors = LocalPrismColors.current
    var show by remember { mutableStateOf(false) }
    PrismBarButton(onClick = { show = true }) {
        MochiLucideIcon(
            name = "circle-question-mark",
            contentDescription = "帮助",
            tint = colors.onSurface,
            size = 22.dp,
            modifier = Modifier.size(22.dp),
        )
    }
    if (show) {
        PrismModalSheet(onDismissRequest = { show = false }) {
            PrismSheetHeader(title = help.title)
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp),
            ) {
                help.sections.forEach { section ->
                    Spacer(Modifier.height(10.dp))
                    if (section.title != null) {
                        Text(
                            text = section.title,
                            style = PrismType.SubheadlineEmphasized,
                            color = colors.onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    Text(
                        text = section.text,
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

/** 一段只有正文的帮助小节。 */
internal fun helpText(text: String) = ToolHelp.Section(text = text)

/** 一段带小标题的帮助小节。 */
internal fun helpSection(title: String, text: String) = ToolHelp.Section(title = title, text = text)
