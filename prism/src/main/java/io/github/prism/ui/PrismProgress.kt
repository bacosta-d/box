package io.github.prism.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiProgressBar

/**
 * 一条 6 dp 的胶囊进度条：委托 mochi-compose 的 [MochiProgressBar]（`primary` 填充、`onSurface` 10% 底）。
 * 进度值走 mochi 页面弹簧一档（`MochiMotionTokens.Page`）；`animate = false` 时保留直接到位的静态实现。
 */
@Composable
fun PrismMeter(
    fraction: Float,
    modifier: Modifier = Modifier,
    height: Dp = 6.dp,
    animate: Boolean = true,
    colour: Color? = null,
) {
    val colors = LocalPrismColors.current
    val color = colour ?: colors.primary
    val track = colors.onSurface.copy(alpha = 0.10f)
    if (animate) {
        MochiProgressBar(
            progress = fraction.coerceIn(0f, 1f),
            modifier = modifier.fillMaxWidth(),
            color = color,
            trackColor = track,
            height = height,
        )
        return
    }
    val value = fraction.coerceIn(0f, 1f)
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(track),
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .layout { measurable, constraints ->
                    val w = (constraints.maxWidth * value).roundToInt().coerceAtLeast(0)
                    val placeable = measurable.measure(
                        constraints.copy(minWidth = w, maxWidth = w),
                    )
                    layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
                }
                .clip(CircleShape)
                .background(color),
        )
    }
}

/**
 * 行内加载指示：委托 mochi-compose 的 [MochiActivityIndicator]（8 辐条 G2 旋转，主题 `primary`，
 * 减弱动态效果时停相位）。[stroke] 保留参数兼容（mochi 指示器没有线宽参数）。
 */
@Composable
fun PrismSpinner(
    modifier: Modifier = Modifier,
    diameter: Dp = 22.dp,
    stroke: Dp = 2.dp,
) {
    val colors = LocalPrismColors.current
    MochiActivityIndicator(
        modifier = modifier.size(diameter),
        size = diameter,
        color = colors.primary,
    )
}
