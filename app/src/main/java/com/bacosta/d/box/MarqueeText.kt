package com.bacosta.d.box

import androidx.compose.foundation.basicMarquee
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow

/**
 * 名称过长时自动左右滚动的一行文本。
 *
 * 用 Compose Foundation 的 [basicMarquee]：内容没超出宽度时静止、不裁切，
 * 超出才循环滚动，离开界面自动停。用于发现页卡片与壁纸图库的标题。
 */
@Composable
fun MarqueeText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current,
    maxLines: Int = 1,
) {
    Text(
        text = text,
        modifier = modifier.basicMarquee(),
        color = color,
        style = style,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}
