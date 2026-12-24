package io.github.prism.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * iOS sheet 头部：居中的导航标题 [PrismType.Headline]（17/22 SemiBold，mochi 的
 * `navTitle`），左右各放 44dp 栏按钮 / 静态图标，可选副标题居于标题下方。
 *
 * 与 [PrismSheetSurface] 的悬浮抓条配合：抓条只浮在 y=6dp，不占布局高度，
 * 头部按钮与 32dp 顶角同心。
 */
@Composable
fun PrismSheetHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    /** 可点的前置控件（返回箭头之类），会套 44dp 的栏按钮。 */
    leading: (@Composable () -> Unit)? = null,
    onLeadingClick: (() -> Unit)? = null,
    /** 静态前置块（应用图标、列表首图），不加按压层。 */
    leadingSlot: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val colors = LocalPrismColors.current
    val density = LocalDensity.current
    // 左右按钮宽度实际量多少，标题就两侧各让出多少，保证居中且不压住按钮。
    var leadingWidth by remember { mutableIntStateOf(0) }
    var trailingWidth by remember { mutableIntStateOf(0) }
    val sideInset = with(density) { maxOf(leadingWidth, trailingWidth).toDp() } + 8.dp
    val hasSide = leading != null || leadingSlot != null || trailing != null
    Column(modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = PrismMetrics.button)
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (leading != null || leadingSlot != null) {
                Row(
                    Modifier
                        .align(Alignment.CenterStart)
                        .onSizeChanged { leadingWidth = it.width },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (leading != null) {
                        PrismBarButton(onClick = { onLeadingClick?.invoke() }) { leading() }
                    }
                    if (leadingSlot != null) {
                        leadingSlot()
                    }
                }
            }
            Text(
                text = title,
                style = PrismType.Headline,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = if (hasSide) sideInset else 0.dp),
            )
            if (trailing != null) {
                Row(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .onSizeChanged { trailingWidth = it.width },
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    content = trailing,
                )
            }
        }
        if (subtitle != null) {
            Text(
                text = subtitle,
                style = PrismType.Footnote,
                color = colors.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp),
            )
        }
        Spacer(Modifier.height(10.dp))
    }
}

/**
 * sheet 里的说明块：`Footnote` 一行或多行，左右 22。
 * 用于「页面加载失败」这类不该占一整张卡片的位置。
 */
@Composable
fun PrismSheetNote(
    text: String,
    modifier: Modifier = Modifier,
    tint: androidx.compose.ui.graphics.Color? = null,
) {
    val colors = LocalPrismColors.current
    Box(modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 6.dp)) {
        Text(
            text = text,
            style = PrismType.Footnote,
            color = tint ?: colors.onSurfaceVariant,
        )
    }
}
