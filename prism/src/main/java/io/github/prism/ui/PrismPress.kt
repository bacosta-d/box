package io.github.prism.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/**
 * `prism_ui/lib/press_surface.dart`: a press is a state layer, not a ripple.
 *
 * - ink at 10% of `onSurface` over whatever the surface is;
 * - it waits 60 ms before showing, so a scroll never flashes 10% over every row it
 *   starts on;
 * - release fades over 120 ms (mochi FadeOut), with no bounce.
 *
 * Desktop hover is a faint 4% ([hoverAlpha]), not wired here.
 */
// 行内按压要跟手：延迟压到 60ms、淡入 150ms，松手 120ms 收回。
private const val pressRevealDelayMs = 60L

/** How faint a hover sits: 4% of `onSurface`. */
const val hoverAlpha = 0.04f

/** How strong a press sits: 10% of `onSurface`. */
const val inkAlpha = 0.1f

/**
 * Makes [content] answer a tap with prism's ink instead of Material's ripple, clipped to
 * [shape]. Use it for anything that presses: rows, cards, chips, bar buttons, dock items.
 *
 * Pass [delay] = false outside a scrolling container, where nothing can flash.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PrismPressable(
    shape: Shape,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    delay: Boolean = true,
    pressScale: Float = 1f,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = LocalPrismColors.current
    val interaction = remember { MutableInteractionSource() }
    var shown by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf(false) }
    LaunchedEffect(interaction) {
        interaction.interactions.collectLatest { incoming ->
            when (incoming) {
                is PressInteraction.Press -> {
                    pressed = true
                    if (delay) delay(pressRevealDelayMs)
                    shown = true
                }
                is PressInteraction.Release, is PressInteraction.Cancel -> {
                    pressed = false
                    shown = false
                }
            }
        }
    }
    // 墨层不跟弹簧：淡入 150ms / 淡出 120ms（mochi 的 Fade / FadeOut），旧内容先让开。
    val alpha by animateFloatAsState(
        targetValue = if (shown) inkAlpha else 0f,
        animationSpec = if (shown) PrismMotionTokens.Fade else PrismMotionTokens.FadeOut,
        label = "pressInk",
    )
    // 按下的轻微收缩：只给离散的按钮 / 卡片用，行列表保持铺满（否则滑动时整列在抖）。
    // 按下用 PressDown（220ms / 0.62，稳稳压下去），松手用 PressRelease（380ms / 0.62，
    // 带一点回弹回到原样）；减弱动态效果时直接到位。
    val reduceMotion = prismReduceMotion()
    val scale by animateFloatAsState(
        targetValue = if (pressed && pressScale != 1f) pressScale else 1f,
        animationSpec = when {
            reduceMotion -> snap<Float>()
            pressed -> PrismMotionTokens.PressDown
            else -> PrismMotionTokens.PressRelease
        },
        label = "pressScale",
    )
    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        content()
        // 墨层：alpha 在绘制阶段读，不在组合阶段读。
        // 组合阶段读会把按下过程变成逐帧重组（每次按压都重跑一遍 pressable 的组合），
        // 而这里本来只需要重绘一层矩形。
        Box(
            Modifier
                .matchParentSize()
                .drawBehind {
                    val a = alpha
                    if (a > 0.01f) drawRect(colors.onSurface, alpha = a)
                },
        )
    }
}

/**
 * A surface that answers a tap: clip to [shape], fill [fill], then press with prism's
 * ink. Cards, chips, buttons, dock items and rows are all this one shape of thing.
 *
 * [pressScale] < 1 时按下还会轻微收缩（FlClash 的按钮 / Dock 就是这种手感）；
 * 列表行保持默认 1，不动。
 */
@Composable
fun PrismPressSurface(
    shape: Shape,
    modifier: Modifier = Modifier,
    fill: Color? = null,
    /** 渐变底色；设置后优先于 [fill]。 */
    brush: Brush? = null,
    enabled: Boolean = true,
    delay: Boolean = true,
    pressScale: Float = 1f,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val base = modifier
        .clip(shape)
        .then(
            when {
                brush != null -> Modifier.background(brush)
                fill != null -> Modifier.background(fill)
                else -> Modifier
            },
        )
    if (onClick == null || !enabled) {
        Box(base) { content() }
    } else {
        PrismPressable(
            shape = shape,
            modifier = base,
            enabled = enabled,
            delay = delay,
            pressScale = pressScale,
            onClick = onClick,
            onLongClick = onLongClick,
            content = content,
        )
    }
}
