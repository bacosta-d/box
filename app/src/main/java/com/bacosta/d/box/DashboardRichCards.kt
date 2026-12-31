package com.bacosta.d.box

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.LocalPrismSurface
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismType
import io.github.prism.ui.squircle

/** 新增面板卡片的强调色：只给图标块上色，卡片本身用统一的系统卡片底色。 */
internal object RichCardAccents {
    val Rss = Color(0xFFE86A2C)
    val Notes = Color(0xFF2C9C74)
    val Clip = Color(0xFF3578E5)
    val Privacy = Color(0xFF6857D9)
    val Automation = Color(0xFF8A55D6)
}

/**
 * 新卡片统一外壳：与面板其它卡片同底色，不铺彩色渐变；只有图标块带一点强调色。
 * 不传 [title] 时不渲染标题栏，只保留外壳和内容（如整卡一行开关的快捷开关卡）。
 *
 * [horizontalPadding] 传 0.dp 时内容区满宽：横向滚动的行可以直接贴住卡片圆角，
 * 首尾内边距由行自己的 contentPadding 补。
 */
@Composable
internal fun RichDashboardCard(
    accent: Color? = null,
    icon: String? = null,
    title: String? = null,
    subtitle: String? = null,
    horizontalPadding: Dp = 16.dp,
    verticalPadding: Dp = 14.dp,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val colors = LocalPrismColors.current
    PrismCard(
        modifier = modifier.padding(horizontal = 16.dp),
        padding = PaddingValues(horizontal = horizontalPadding, vertical = verticalPadding),
        radius = PrismCorners.card,
        onClick = onClick,
    ) {
        Column(Modifier.fillMaxWidth()) {
            if (title != null) {
                Row(
                    // 内容满宽时标题自己补回左右内边距。
                    modifier = Modifier.padding(horizontal = if (horizontalPadding == 0.dp) 16.dp else 0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (icon != null) RichIconTile(icon = icon, accent = accent ?: colors.primary)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = PrismType.Headline,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (subtitle != null) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = subtitle,
                                // 卡片副标题：footnote 13/18，和面板其它卡片副标题统一。
                                style = PrismType.Footnote,
                                color = colors.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            content()
        }
    }
}

/** 卡片头部的图标块：浅色强调底 + 强调色图标。 */
@Composable
internal fun RichIconTile(
    icon: String,
    accent: Color,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
) {
    Box(
        modifier
            .size(size)
            // 44dp 图标块：mochi 内层 12dp 连续圆角。
            .clip(squircle(PrismCorners.md))
            .background(accent.copy(alpha = if (LocalPrismColors.current.dark) 0.22f else 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        MochiLucideIcon(
            name = icon,
            contentDescription = null,
            tint = accent,
            size = size * 0.50f,
            modifier = Modifier.size(size * 0.50f),
        )
    }
}

/** 卡片内容里的条目块：卡片下一层填充，mochi 的内层 12dp 连续圆角。 */
@Composable
internal fun RichRow(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = LocalPrismColors.current
    val shape = squircle(PrismCorners.md)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(LocalPrismSurface.current.next.colorOf(colors))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** 卡片内容里的统计格。 */
@Composable
internal fun RichStat(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    centered: Boolean = true,
) {
    val colors = LocalPrismColors.current
    Column(
        modifier
            .clip(squircle(PrismCorners.md))
            .background(LocalPrismSurface.current.next.colorOf(colors))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Text(
            text = label,
            style = PrismType.Caption1,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = value,
            // 统计值：subhead 15/20 Medium，和状态卡数值同级。
            style = PrismType.SubheadlineEmphasized,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 卡片上的小胶囊标签（如「3 项」「成功」）。 */
@Composable
internal fun RichPill(
    text: String,
    modifier: Modifier = Modifier,
    tint: Color = LocalPrismColors.current.primary,
) {
    Row(
        modifier
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.14f))
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = PrismType.Caption2,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            softWrap = false,
        )
    }
}

/** 卡片空态 / 加载 / 引导文字的统一条目块。 */
@Composable
internal fun RichHint(
    text: String,
    modifier: Modifier = Modifier,
    icon: String? = null,
) {
    val colors = LocalPrismColors.current
    Row(
        modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .clip(squircle(PrismCorners.md))
            .background(LocalPrismSurface.current.next.colorOf(colors))
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            MochiLucideIcon(
                name = icon,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                size = 19.dp,
                modifier = Modifier.size(19.dp),
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = PrismType.Footnote,
            color = colors.onSurfaceVariant,
        )
    }
}
