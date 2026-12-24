package io.github.prism.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The hairline that separates what sits on one surface: one device pixel, iOS 的 separator. */
@Composable
fun PrismHairline(modifier: Modifier = Modifier) {
    val colors = LocalPrismColors.current
    Box(
        modifier
            .fillMaxWidth()
            .height(hairline())
            .background(colors.onSurface.copy(alpha = if (colors.dark) 0.13f else 0.12f)),
    )
}

/** A section's title, 28 above its rows and 10 under, 17/22 SemiBold 次要色（mochi 的分组小标题）. */
@Composable
fun PrismSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    caption: String? = null,
    /** True for the first section on a page: no 35 dp group gap above it. */
    first: Boolean = false,
    /** 覆盖分组标题字阶；null 表示沿用 prism 默认的 Headline。 */
    titleStyle: TextStyle? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    val colors = LocalPrismColors.current
    Row(
        modifier
            .fillMaxWidth()
            .padding(
                start = ListInset.leading(),
                end = ListInset.trailing(),
                top = if (first) 0.dp else PrismMetrics.listSectionGap,
                bottom = PrismMetrics.listHeaderGap,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            // 分组标题：17/22 SemiBold 次要色（mochi 的 MochiListSectionHeader 用 navTitle）。
            // 行标题是 body 17/22 常规，靠字重与颜色区分层级。
            Text(
                text = title,
                style = titleStyle ?: PrismType.SectionTitle,
                color = colors.onSurfaceVariant,
            )
            if (caption != null) {
                Text(text = caption, style = PrismType.Footnote, color = colors.onSurfaceVariant)
            }
        }
        trailing?.invoke()
    }
}

/**
 * A grouped section: rows stacked in one surface of the next level up, with only the
 * group's ends rounded — which is what makes the stack read as one card. Sections are
 * spaced by `listSectionGap`, which [PrismSectionHeader] already carries on its top.
 */
@Composable
fun PrismListGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalPrismColors.current
    val level = LocalPrismSurface.current
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = ListInset.margin())
            .clip(squircle(PrismCorners.listGroup))
            .background(level.next.colorOf(colors)),
    ) {
        CompositionLocalProvider(LocalPrismSurface provides level.next) { content() }
    }
}

/**
 * A row: 52 dp at the least — a 28 dp leading slot, the title 15 past it, and the
 * separator drawn from where the title starts to the row's trailing inset. The title is
 * body 17/22 and the subtitle subhead 15/20, mochi 的行字阶.
 *
 * A disabled row dims its trailing mark, not its text (that is the design's rule; the
 * text stays readable for the reader who is looking at why it is off).
 */
@Composable
fun PrismListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    showDivider: Boolean = false,
    dividerStart: Dp? = null,
    dividerEnd: Dp? = null,
    /** 覆盖标题/副标题字阶；null 表示沿用 prism 默认（body 17 常规 / subhead 15 常规）。 */
    titleStyle: TextStyle? = null,
    subtitleStyle: TextStyle? = null,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val colors = LocalPrismColors.current
    val leadingInset = ListInset.leading()
    val start = dividerStart
        ?: if (leading == null) leadingInset else leadingInset + PrismMetrics.listLeadingSlot + PrismMetrics.listTitleGap
    val body: @Composable ColumnScope.() -> Unit = {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = PrismMetrics.listRowMinHeight)
                .padding(
                    start = leadingInset,
                    end = ListInset.trailing(),
                    top = if (subtitle == null) PrismMetrics.listRowPadding else PrismMetrics.listTwoLinePadding,
                    bottom = if (subtitle == null) PrismMetrics.listRowPadding else PrismMetrics.listTwoLinePadding,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                Box(Modifier.width(PrismMetrics.listLeadingSlot), contentAlignment = Alignment.CenterStart) {
                    leading()
                }
                Spacer(Modifier.width(PrismMetrics.listTitleGap))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = titleStyle ?: PrismType.Body,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
                    Spacer(Modifier.height(PrismMetrics.listSupportingTextGap))
                    Text(
                        text = subtitle,
                        style = subtitleStyle ?: PrismType.Subheadline,
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(8.dp))
                trailing()
            }
        }
        if (showDivider) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(start = start, end = dividerEnd ?: ListInset.trailing()),
            ) {
                PrismHairline()
            }
        }
    }
    if (onClick == null) {
        Column(modifier.fillMaxWidth(), content = body)
    } else {
        PrismPressSurface(
            shape = androidx.compose.ui.graphics.RectangleShape,
            modifier = modifier.fillMaxWidth(),
            enabled = enabled,
            onClick = onClick,
            onLongClick = onLongClick,
        ) {
            Column(Modifier.fillMaxWidth(), content = body)
        }
    }
}

/** A row that opens something: its value on the trailing edge, then a chevron 6 in. */
@Composable
fun PrismValueRow(
    title: String,
    value: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    showDivider: Boolean = false,
    titleStyle: TextStyle? = null,
    subtitleStyle: TextStyle? = null,
    onClick: (() -> Unit)? = null,
) {
    val colors = LocalPrismColors.current
    PrismListRow(
        title = title,
        modifier = modifier,
        subtitle = subtitle,
        titleStyle = titleStyle,
        subtitleStyle = subtitleStyle,
        leading = leading,
        enabled = enabled,
        showDivider = showDivider,
        onClick = onClick,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = value,
                    style = PrismType.Subheadline,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    softWrap = false,
                    textAlign = TextAlign.End,
                    modifier = Modifier.widthIn(max = 160.dp),
                )
                Spacer(Modifier.width(PrismMetrics.chevronInset))
                PrismGlyphs.Chevron(
                    // mochi 的 chevron：次要色再淡一档（secondary 70%）。
                    color = colors.onSurfaceVariant.copy(alpha = if (enabled) 0.7f else 0.38f),
                    size = 16.dp,
                )
            }
        },
    )
}

/** A row that switches something: the switch is the row's trailing control. */
@Composable
fun PrismToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    showDivider: Boolean = false,
    titleStyle: TextStyle? = null,
    subtitleStyle: TextStyle? = null,
) {
    PrismListRow(
        title = title,
        modifier = modifier,
        subtitle = subtitle,
        titleStyle = titleStyle,
        subtitleStyle = subtitleStyle,
        leading = leading,
        enabled = enabled,
        showDivider = showDivider,
        onClick = { onCheckedChange(!checked) },
        trailing = {
            PrismSwitch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
            )
        },
    )
}

/** A section's footnote: 13/18 `onSurfaceVariant`, 8 under its group (mochi 的 FooterGap). */
@Composable
fun PrismListFooter(text: String, modifier: Modifier = Modifier) {
    val colors = LocalPrismColors.current
    Text(
        text = text,
        style = PrismType.Footnote,
        color = colors.onSurfaceVariant,
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = ListInset.leading(),
                end = ListInset.trailing(),
                top = 8.dp,
            ),
    )
}
