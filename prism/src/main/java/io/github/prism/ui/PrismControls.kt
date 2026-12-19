package io.github.prism.ui

import androidx.compose.animation.animateColor
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The one action a screen is for: a pill 40 dp tall, 15/20 semibold, 24 dp of side
 * padding (16/24 with an icon), the icon 18 and 8 off the text. Disabled takes
 * `onSurface` at 12% fill and 38% ink.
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
    PrismPressSurface(
        shape = CircleShape,
        modifier = modifier.height(PrismMetrics.button),
        fill = if (enabled) colors.primary else colors.onSurface.copy(alpha = 0.12f),
        enabled = enabled,
        delay = false,
        pressScale = 0.972f,
        onClick = onClick,
    ) {
        Row(
            Modifier
                .fillMaxHeight()
                .padding(start = if (leading == null) 24.dp else 16.dp, end = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                Box(Modifier.size(PrismMetrics.buttonGlyph), contentAlignment = Alignment.Center) {
                    leading()
                }
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = PrismType.SubheadlineEmphasized,
                color = if (enabled) colors.onPrimary else colors.onSurface.copy(alpha = 0.38f),
                maxLines = 1,
            )
        }
    }
}

/**
 * A secondary action: the same pill, filled with `onSurface` at 8% and no accent — a
 * filled button is the screen's one action, so the rest stay quiet.
 */
@Composable
fun PrismTonalButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
) {
    val colors = LocalPrismColors.current
    PrismPressSurface(
        shape = CircleShape,
        modifier = modifier.height(PrismMetrics.buttonSection),
        fill = colors.onSurface.copy(alpha = if (enabled) 0.08f else 0.06f),
        enabled = enabled,
        delay = false,
        pressScale = 0.972f,
        onClick = onClick,
    ) {
        Row(
            Modifier
                .fillMaxHeight()
                .padding(start = if (leading == null) 16.dp else 12.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) { leading() }
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = text,
                style = PrismType.SubheadlineEmphasized,
                color = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.38f),
                maxLines = 1,
            )
        }
    }
}

/**
 * A chip: 36 dp pill, 15/20 semibold, a 16 dp trailing glyph 6 from the text. A chosen
 * chip fills `primary` — one of the few places colour fills a whole control.
 */
@Composable
fun PrismChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = LocalPrismColors.current
    val fill = if (selected) colors.primary else LocalPrismSurface.current.next.colorOf(colors)
    val ink = if (selected) colors.onPrimary else colors.onSurface
    PrismPressSurface(
        shape = CircleShape,
        modifier = modifier.height(PrismMetrics.buttonSection),
        fill = fill,
        delay = false,
        pressScale = 0.972f,
        onClick = onClick,
    ) {
        Row(
            Modifier
                .fillMaxHeight()
                .padding(start = 16.dp, end = if (trailing == null) 16.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = text, style = PrismType.SubheadlineEmphasized, color = ink, maxLines = 1)
            if (trailing != null) {
                Spacer(Modifier.width(6.dp))
                Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) { trailing() }
            }
        }
    }
}

/**
 * A segmented control on a `block` track; only one segment can be chosen.
 *
 * The chosen segment is marked by a lens that **slides** between segments on a
 * spring, the same way the dock's lens does — not by each segment fading its own
 * background in place. The text colour switches directly with the selection
 * (the lens carries the emphasis, the ink only needs to follow).
 */
@Composable
fun PrismSegmentedControl(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = PrismMetrics.buttonBar,
) {
    val colors = LocalPrismColors.current
    val track = LocalPrismSurface.current.next.colorOf(colors)
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(track)
            .padding(3.dp),
    ) {
        val itemWidth: Dp = if (options.isEmpty()) {
            maxWidth
        } else {
            maxWidth / options.size
        }
        // 透镜位移：与 Dock 落点同档的果冻弹簧（420ms / 0.72），到位带一点过冲。
        val lensOffset by animateDpAsState(
            targetValue = itemWidth * selected,
            animationSpec = prismSpring<Dp>(420, 0.28),
            label = "segmentLensOffset",
        )
        // 透镜块：画在文字层下面，跟随位移滑动。
        Box(
            Modifier
                .offset(x = lensOffset)
                .width(itemWidth)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(colors.primary),
        )
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            options.forEachIndexed { index, option ->
                val on = index == selected
                PrismPressSurface(
                    shape = CircleShape,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    delay = false,
                    onClick = { onSelect(index) },
                ) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(
                            text = option,
                            style = PrismType.SubheadlineEmphasized,
                            // 文字色直接跟着选中态切，不做动画：
                            // 强调由滑动的透镜承载，墨色只需要跟上。
                            color = if (on) colors.onPrimary else colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/**
 * A switch the way iOS 27 draws one: a 51 × 31 capsule and a 27 dp knob that slides,
 * not Material's 52 × 32 with a ring. Off is `onSurface` at 12%, on is `primary`.
 */
@Composable
fun PrismSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = LocalPrismColors.current
    // 轨道色与滑块位移来自同一个 checked 状态：用 updateTransition 协调，
    // 保证两者同步推进（分开写两条 animateXxxAsState 时两条动画各自计时，
    // 颜色可能已经变完而滑块还在路上）。
    val transition = updateTransition(targetState = checked, label = "switch")
    val track by transition.animateColor(
        // 轨道色是透明度类变化：150ms 淡入淡出，不跟弹簧（mochi Fade）。
        transitionSpec = { tween(durationMillis = 150, easing = FastOutSlowInEasing) },
        label = "switchTrack",
    ) { checked ->
        if (checked) colors.primary else colors.onSurface.copy(alpha = 0.16f)
    }
    val offset by transition.animateDp(
        // 滑块是位移：Control 档弹簧（340ms / 0.86）。
        { prismSpring<Dp>(durationMillis = 340, bounce = 0.14) },
        label = "switchKnob",
    ) { checked ->
        if (checked) 20.dp else 0.dp
    }
    PrismPressSurface(
        shape = CircleShape,
        modifier = modifier.width(51.dp).height(31.dp),
        fill = if (enabled) track else track.copy(alpha = 0.5f),
        enabled = enabled,
        delay = false,
        onClick = { onCheckedChange(!checked) },
    ) {
        Box(Modifier.fillMaxSize().padding(2.dp)) {
            Box(
                Modifier
                    .offset(x = offset)
                    .size(27.dp)
                    .clip(CircleShape)
                    .background(if (enabled) Color.White else Color.White.copy(alpha = 0.7f)),
            )
        }
    }
}

/** A checkbox the way the design draws a mark: a ring that fills `primary` and takes a check. */
@Composable
fun PrismCheckbox(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = LocalPrismColors.current
    // 填充色与对勾扫掠同源（checked），用 updateTransition 一起推进。
    val transition = updateTransition(targetState = checked, label = "checkbox")
    val fill by transition.animateColor(label = "checkFill") { checked ->
        if (checked) colors.primary else Color.Transparent
    }
    val sweep by transition.animateFloat(
        // 对勾扫掠是落定类变化：Settle 档（280ms 临界阻尼），与填充色同源同步。
        transitionSpec = { PrismMotionTokens.Settle },
        label = "checkSweep",
    ) { checked ->
        if (checked) 1f else 0f
    }
    PrismPressSurface(
        shape = CircleShape,
        modifier = modifier
            .size(24.dp)
            .then(
                if (checked) {
                    Modifier
                } else {
                    Modifier.border(
                        width = 1.5.dp,
                        color = colors.outline.copy(alpha = if (enabled) 1f else 0.38f),
                        shape = CircleShape,
                    )
                },
            ),
        fill = fill,
        enabled = enabled,
        delay = false,
        onClick = { onCheckedChange(!checked) },
    ) {
        if (sweep > 0.1f) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                PrismGlyphs.Check(color = colors.onPrimary.copy(alpha = sweep), size = 16.dp)
            }
        }
    }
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
