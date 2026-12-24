package io.github.prism.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import ui.feice.mochi.effect.elastic.MochiPressDefaults
import ui.feice.mochi.effect.elastic.mochiPressDeform
import ui.feice.mochi.effect.glow.mochiPressIndication

/**
 * `prism_ui/lib/press_surface.dart`: a press is a state layer, not a ripple.
 *
 * 按压反馈委托 mochi-compose：
 * - 状态层由 [mochiPressIndication] 提供（按下 / 焦点 / 悬停的 overlay 与指尖柔光，快速轻点补显示）；
 * - 收缩 / 跟手形变由 [mochiPressDeform] 提供（按下缩到 [MochiPressDefaults.Scale]、朝手指轻微偏移拉长，
 *   滚动容器里延迟按下、滚动接手即收回；减弱动态效果时直接到位）；
 * - prism 的 [pressScale] < 1 映射为 mochi 的按下缩放值；`pressScale >= 1` 保持不动（mochi 没有放大按压）。
 */
const val hoverAlpha = 0.04f

/** How strong a press sits: 10% of `onSurface`. */
const val inkAlpha = 0.1f

/**
 * Makes [content] answer a tap with mochi's press feedback, clipped to [shape].
 * Use it for anything that presses: rows, cards, chips, bar buttons, dock items.
 *
 * Pass [delay] = false outside a scrolling container; mochi 自己按是否在滚动容器里决定延迟按下。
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
    val reduceMotion = prismReduceMotion()
    // 兼容旧的 pressScale：< 1 用 mochi 的按下缩放；= 1 保持不缩（行列表保持铺满，避免滑动时整列在抖）；
    // > 1 的放大按压走下面这层，mochi 的形变只有缩。
    val deformScale = if (pressScale < 1f) pressScale else 1f
    var pressed by remember { mutableStateOf(false) }
    val grow by animateFloatAsState(
        targetValue = if (pressed && pressScale > 1f && !reduceMotion) pressScale else 1f,
        animationSpec = when {
            reduceMotion -> snap()
            pressed -> PrismMotionTokens.PressDown
            else -> PrismMotionTokens.PressRelease
        },
        label = "pressGrow",
    )
    val indication = mochiPressIndication(
        shape = shape,
        overlay = colors.onSurface.copy(alpha = inkAlpha),
    )
    LaunchedEffect(interaction) {
        interaction.interactions.collect { event ->
            when (event) {
                is androidx.compose.foundation.interaction.PressInteraction.Press -> pressed = true
                is androidx.compose.foundation.interaction.PressInteraction.Release,
                is androidx.compose.foundation.interaction.PressInteraction.Cancel -> pressed = false
            }
        }
    }
    Box(
        modifier
            .graphicsLayer {
                if (pressScale > 1f) {
                    scaleX = grow
                    scaleY = grow
                }
            }
            .mochiPressDeform(scale = deformScale, follow = MochiPressDefaults.Follow)
            .clip(shape)
            .combinedClickable(
                interactionSource = interaction,
                indication = indication,
                enabled = enabled,
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        content()
    }
}

/**
 * A surface that answers a tap: clip to [shape], fill [fill], then press with mochi's
 * press feedback. Cards, chips, buttons, dock items and rows are all this one shape of thing.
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
