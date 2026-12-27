package com.bacosta.d.box

import androidx.compose.foundation.Canvas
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismType
import io.github.prism.ui.squircle

/** 新增面板卡片的主题色：与原有音乐卡的莫奈渐变保持同一套质感，但每张卡有自己的色相。 */
internal object RichCardSeeds {
    val Rss = Color(0xFFE86A2C)
    val Notes = Color(0xFF2C9C74)
    val Clip = Color(0xFF3578E5)
    val Privacy = Color(0xFF6857D9)
    val Automation = Color(0xFF8A55D6)
    val GitHub = Color(0xFF8957E5)
    val Toggles = Color(0xFF1F8A8C)
}

/**
 * 新卡片统一外壳：莫奈渐变底 + 玻璃图标 + 半透明内容块。
 * 标题栏不再放「打开 / 查看」按钮，整张卡片点击即可进入工具页。
 * 不传 [title] 时不渲染标题栏，只保留渐变外壳和内容（如纯图标网格的快捷开关卡）。
 */
@Composable
internal fun RichDashboardCard(
    seed: Color,
    icon: String? = null,
    title: String? = null,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val base = LocalPrismColors.current
    val scheme = remember(seed, base.dark) { CoverMonet.whiteInkScheme(seed, base.dark) }
    val brush = remember(seed, base.dark) {
        CoverMonet.gradient(seed, base.dark) ?: Brush.linearGradient(
            listOf(Color(0xFF18171D), seed.copy(alpha = 0.92f), seed),
        )
    }
    CompositionLocalProvider(LocalPrismColors provides scheme) {
        PrismCard(
            modifier = modifier.padding(horizontal = 16.dp),
            padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            radius = PrismCorners.card,
            brush = brush,
            onClick = onClick,
        ) {
            Box(Modifier.fillMaxWidth()) {
                RichCardBackdrop(Modifier.matchParentSize())
                Column(Modifier.fillMaxWidth()) {
                    if (title != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (icon != null) RichIconTile(icon = icon)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = title,
                                    style = PrismType.Headline,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (subtitle != null) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = subtitle,
                                        // 卡片副标题：footnote 13/18，和面板其它卡片副标题统一。
                                        style = PrismType.Footnote,
                                        color = Color.White.copy(alpha = 0.78f),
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
    }
}

/** 渐变卡片上的装饰图形：右上大圆环、左下柔光与零星小圆点。 */
@Composable
private fun RichCardBackdrop(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawCircle(
            color = Color.White.copy(alpha = 0.08f),
            radius = 86.dp.toPx(),
            center = Offset(w * 0.94f, h * 0.10f),
            style = Stroke(width = 16.dp.toPx()),
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.055f),
            radius = 64.dp.toPx(),
            center = Offset(w * 0.04f, h * 1.04f),
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.10f),
            radius = 7.dp.toPx(),
            center = Offset(w * 0.73f, h * 0.18f),
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.075f),
            radius = 4.dp.toPx(),
            center = Offset(w * 0.82f, h * 0.30f),
        )
    }
}

/** 卡片头部的玻璃图标块。 */
@Composable
internal fun RichIconTile(
    icon: String,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
) {
    Box(
        modifier
            .size(size)
            // 44dp 图标块：mochi 内层 12dp 连续圆角。
            .clip(squircle(PrismCorners.md))
            .background(
                Brush.linearGradient(
                    listOf(Color.White.copy(alpha = 0.32f), Color.White.copy(alpha = 0.10f)),
                    start = Offset.Zero,
                    end = Offset.Infinite,
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        MochiLucideIcon(
            name = icon,
            contentDescription = null,
            tint = Color.White,
            size = size * 0.50f,
            modifier = Modifier.size(size * 0.50f),
        )
    }
}

/** 卡片内容里的半透明条目块：mochi 的内层 12dp 连续圆角。 */
@Composable
internal fun RichRow(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val shape = squircle(PrismCorners.md)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color.White.copy(alpha = 0.12f))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** 卡片内容里的半透明统计格。 */
@Composable
internal fun RichStat(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    centered: Boolean = true,
) {
    Column(
        modifier
            .clip(squircle(PrismCorners.md))
            .background(Color.White.copy(alpha = 0.10f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Text(
            text = label,
            style = PrismType.Caption1,
            color = Color.White.copy(alpha = 0.68f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = value,
            // 统计值：subhead 15/20 Medium，和状态卡数值同级。
            style = PrismType.SubheadlineEmphasized,
            color = Color.White,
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
    tint: Color = Color.White,
) {
    Row(
        modifier
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.18f))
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

/** 卡片空态 / 加载 / 引导文字的统一半透明块。 */
@Composable
internal fun RichHint(
    text: String,
    modifier: Modifier = Modifier,
    icon: String? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .clip(squircle(PrismCorners.md))
            .background(Color.White.copy(alpha = 0.09f))
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            MochiLucideIcon(
                name = icon,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.82f),
                size = 19.dp,
                modifier = Modifier.size(19.dp),
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = PrismType.Footnote,
            color = Color.White.copy(alpha = 0.80f),
        )
    }
}
