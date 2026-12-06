package io.github.prism.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * 底部 sheet 的头部：标题 [PrismType.PageTitle]、可选副标题与右侧动作。
 *
 * 以前每个 sheet 自己摆一行 `Text(title, PageTitle)`，内边距在 12 处各不相同
 * （`start 20/22`、`bottom 10/12/14`，还有一处用了 Title3）。统一成这一处后，
 * 标题永远是 24/30 w600、左右 22、上下 4/10；需要说明的加 [subtitle]，
 * 需要动作的传 [trailing]。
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
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = 22.dp, end = 22.dp, top = 4.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (leading != null) {
            PrismBarButton(onClick = { onLeadingClick?.invoke() }) { leading() }
        }
        if (leadingSlot != null) {
            leadingSlot()
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = PrismType.PageTitle,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = trailing,
            )
        }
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
