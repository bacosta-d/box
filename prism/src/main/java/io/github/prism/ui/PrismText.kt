package io.github.prism.ui

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import ui.feice.mochi.theme.LocalContentColor
import ui.feice.mochi.theme.LocalTextStyle

/**
 * 支持 [AnnotatedString] 的文本：mochi 的 Text 只收 String，Markdown / 歌曲行需要
 * 段内混排样式与颜色，这里沿用 mochi 的 LocalTextStyle / LocalContentColor 默认值，
 * 用 foundation 的 BasicText 渲染。
 */
@Composable
fun PrismAnnotatedText(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
) {
    val resolved = if (color != Color.Unspecified) color else LocalContentColor.current
    BasicText(
        text = text,
        modifier = modifier,
        style = style,
        overflow = overflow,
        maxLines = maxLines,
        color = { resolved },
    )
}
