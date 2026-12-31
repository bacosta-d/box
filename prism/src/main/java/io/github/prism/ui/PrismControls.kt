package io.github.prism.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonColors
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.icons.MochiLucide
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.theme.LocalContentColor as MochiLocalContentColor
import ui.feice.mochi.theme.ProvideMochiIcons
import ui.feice.mochi.basic.MochiCheckbox
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSegmentedDefaults
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.LocalContentColor

/**
 * The one action a screen is for: mochi's filled pill button — 48 dp tall, 17/22 medium,
 * 24 dp side padding (16/24 with an icon), 18 dp leading glyph 8 off the text. Pressed it
 * grows to 1.08 and follows the finger like mochi's buttons; disabled takes `onSurface`
 * at 12% fill and 38% ink.
 */
@Composable
fun PrismButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
) {
    val colors = LocalPrismColors.current
    val buttonColors = MochiButtonDefaults.colors(MochiButtonStyle.Filled).copy(
        content = colors.onPrimary,
        disabledContent = colors.onSurface.copy(alpha = 0.38f),
    )
    MochiButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        style = MochiButtonStyle.Filled,
        colors = buttonColors,
        cornerRadius = null,
        contentPadding = PaddingValues(
            start = if (leading == null) 24.dp else 16.dp,
            end = 24.dp,
            top = 12.dp,
            bottom = 12.dp,
        ),
        minHeight = PrismMetrics.button,
        behavior = MochiButtonDefaults.behavior(pressScale = 1.08f),
    ) {
        PrismButtonContent(
            text = text,
            leading = leading,
            color = if (enabled) colors.onPrimary else colors.onSurface.copy(alpha = 0.38f),
        )
    }
}

/**
 * A secondary action: the same 48 dp pill as [PrismButton], tinted with
 * `secondaryContainer` and no accent (mochi 的 Tonal：secondaryContainer / onSurface ink).
 */
@Composable
fun PrismTonalButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    /** 色调；默认 secondaryContainer，破坏性动作可传 error。 */
    tint: Color? = null,
    contentColor: Color? = null,
    /** 紧凑高度（34dp，与 PrismChip 同高），用于分组标题、列表行内的动作。 */
    compact: Boolean = false,
) {
    val colors = LocalPrismColors.current
    val glassTint = tint ?: colors.secondaryContainer
    val buttonColors = MochiButtonDefaults.colors(MochiButtonStyle.Tonal).copy(
        container = glassTint,
        content = contentColor ?: colors.onSurface,
        disabledContainer = colors.onSurface.copy(alpha = 0.12f),
        disabledContent = colors.onSurface.copy(alpha = 0.38f),
    )
    MochiButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        style = MochiButtonStyle.Tonal,
        colors = buttonColors,
        cornerRadius = null,
        contentPadding = if (compact) {
            PaddingValues(
                start = if (leading == null) 14.dp else 10.dp,
                end = 14.dp,
                top = 7.dp,
                bottom = 7.dp,
            )
        } else {
            PaddingValues(
                start = if (leading == null) 24.dp else 16.dp,
                end = 24.dp,
                top = 12.dp,
                bottom = 12.dp,
            )
        },
        minHeight = if (compact) PrismMetrics.buttonCompact else PrismMetrics.button,
        behavior = MochiButtonDefaults.behavior(pressScale = 1.08f),
    ) {
        PrismButtonContent(
            text = text,
            leading = leading,
            color = if (enabled) contentColor ?: colors.onSurface else colors.onSurface.copy(alpha = 0.38f),
            compact = compact,
        )
    }
}

@Composable
private fun RowScope.PrismButtonContent(
    text: String,
    leading: (@Composable () -> Unit)?,
    color: Color,
    compact: Boolean = false,
) {
    if (leading != null) {
        val glyph = if (compact) PrismMetrics.buttonGlyphCompact else PrismMetrics.buttonGlyph
        Box(Modifier.size(glyph), contentAlignment = Alignment.Center) {
            leading()
        }
        Spacer(Modifier.width(if (compact) 6.dp else 8.dp))
    }
    Text(
        text = text,
        style = if (compact) PrismType.SubheadlineEmphasized else PrismType.BodyEmphasized,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        softWrap = false,
    )
}

/**
 * A chip: mochi's selection capsule — 34 dp tall, 14 dp side padding, primary fill when
 * selected and the iOS tertiary fill when not. Pressed it grows and follows the finger
 * like mochi's chips.
 */
@Composable
fun PrismChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    if (trailing == null) {
        MochiChip(
            label = text,
            selected = selected,
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
        )
        return
    }
    val colors = LocalPrismColors.current
    val buttonColors = MochiButtonDefaults.colors(
        if (selected) MochiButtonStyle.Filled else MochiButtonStyle.Tonal,
    ).copy(
        container = if (selected) colors.primary else colors.onSurfaceVariant.copy(alpha = if (colors.dark) 0.18f else 0.10f),
        content = if (selected) colors.onPrimary else colors.onSurface,
        disabledContainer = colors.onSurface.copy(alpha = 0.08f),
        disabledContent = colors.onSurface.copy(alpha = 0.38f),
    )
    MochiButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        style = if (selected) MochiButtonStyle.Filled else MochiButtonStyle.Tonal,
        colors = buttonColors,
        contentPadding = PaddingValues(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        minHeight = 34.dp,
        behavior = MochiButtonDefaults.behavior(pressScale = 1.08f),
    ) {
        Text(
            text = text,
            style = PrismType.SubheadlineEmphasized,
            color = LocalContentColor.current,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            softWrap = false,
        )
        Spacer(Modifier.width(6.dp))
        Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) { trailing() }
    }
}

/**
 * A segmented control on a fill track; only one segment can be chosen.
 *
 * 直接使用 mochi 的 MochiSegmentedControl（iOS 26）：灰色胶囊轨道里，选中项是一块抬起来的
 * 亮色胶囊，点选滑过去并带拖尾 / 果冻形变，按住可横向拖选，减弱动态效果时直接到位。
 */
@Composable
fun PrismSegmentedControl(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = PrismMetrics.segmentedHeight,
) {
    if (options.isEmpty()) return
    val colors = LocalPrismColors.current
    val segmentedColors = MochiSegmentedDefaults.colors(
        track = colors.onSurface.copy(alpha = if (colors.dark) 0.24f else 0.12f),
        thumb = if (colors.dark) colors.surfaceBright else colors.surfaceContainerLowest,
        selectedContent = colors.onSurface,
        content = colors.onSurface,
        shadow = Color.Transparent,
    )
    MochiSegmentedControl(
        selectedIndex = selected.coerceIn(0, options.lastIndex),
        onSelect = onSelect,
        items = options.toImmutableList(),
        modifier = modifier.fillMaxWidth(),
        colors = segmentedColors,
        behavior = MochiSegmentedDefaults.behavior(height = height),
    )
}

/** A switch, mochi 的 MochiSwitch：iOS 26 的系统绿轨道 + 胶囊拇指，拖选 / 点按都有果冻手感。 */
@Composable
fun PrismSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    MochiSwitch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
    )
}

/** A checkbox, mochi 的 MochiCheckbox：iOS 式圆形勾选圈，勾上时实心圆长大、对勾一笔画出。 */
@Composable
fun PrismCheckbox(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    MochiCheckbox(
        checked = checked,
        onCheckedChange = { onCheckedChange(it) },
        modifier = modifier,
        enabled = enabled,
    )
}

/** A run of chips, inset like a list. */
@Composable
fun PrismChipRow(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = ListInset.margin()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

/**
 * 以 mochi Lucide 图标名（见 `MochiLucide` 目录）作为主题的 [ui.feice.mochi.theme.MochiIconProvider]：
 * 这样 app 里继续用 `ImageVector` 传图标的地方（`Icons` 已移除）也能直接交给 [MochiLucideIcon]。
 */
@Composable
fun ProvidePrismLucideIcons(content: @Composable () -> Unit) {
    val provider = remember {
        ui.feice.mochi.theme.MochiIconProvider { key, filled ->
            val style = if (filled) ui.feice.mochi.icons.MochiIconStyle.Filled else ui.feice.mochi.icons.MochiIconStyle.Outline
            ui.feice.mochi.icons.rememberMochiLucideIcon(key, style)
        }
    }
    ProvideMochiIcons(provider, content)
}

/** mochi 的 Lucide 图标（app 替换 Material `Icon` 的统一入口）：按名字取矢量，[tint] 默认当前内容色。 */
@Composable
fun MochiIcon(
    name: String,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    tint: Color = MochiLocalContentColor.current,
    size: Dp = 22.dp,
) {
    MochiLucideIcon(
        name = name,
        modifier = modifier,
        tint = tint,
        size = size,
        contentDescription = contentDescription,
    )
}
