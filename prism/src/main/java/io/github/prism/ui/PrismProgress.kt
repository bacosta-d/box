package io.github.prism.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * 一条 6 dp 的胶囊进度条：`onSurface` 10% 底 + `primary` 填充。
 *
 * 之前 `Widgets.Meter`（仪表盘 / 开机动画）和 `SegmentedProgress`（下载分段）
 * 各自画一遍，底色一份 10% 一份 18%。单值进度统一走这里；分段进度条仍由
 * 下载器自己画（它的槽位语义不一样）。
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
    // 进度值走页面弹簧一档（mochi Page：420ms 临界阻尼）；animate=false 直接到位。
    val value by animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = if (animate) PrismMotionTokens.Page else snap<Float>(),
        label = "prismMeter",
    )
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(colors.onSurface.copy(alpha = 0.10f)),
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                // 进度值在 layout 阶段读：每一帧只重排填充宽度，不重组子树。
                // 放在组合阶段读 value 会让动画期间每帧都重跑一次组合。
                .layout { measurable, constraints ->
                    val w = (constraints.maxWidth * value).roundToInt().coerceAtLeast(0)
                    val placeable = measurable.measure(
                        constraints.copy(minWidth = w, maxWidth = w),
                    )
                    layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
                }
                .clip(CircleShape)
                .background(colour ?: colors.primary),
        )
    }
}

/**
 * 行内加载指示：`primary` 的 270° 圆弧，650 ms 一圈（快一点的转圈让加载主观上更快）。
 *
 * Material 的 `CircularProgressIndicator` 带自己的主色与节奏，和 prism 的页面
 * 摆在一起会跳色；这个版本只取主题的 `primary`。
 */
@Composable
fun PrismSpinner(
    modifier: Modifier = Modifier,
    diameter: Dp = 22.dp,
    stroke: Dp = 2.dp,
) {
    val colors = LocalPrismColors.current
    val transition = rememberInfiniteTransition(label = "prismSpinner")
    val turns by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 650, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "prismSpinnerTurns",
    )
    Canvas(modifier.size(diameter)) {
        val width = stroke.toPx()
        drawArc(
            color = colors.primary,
            startAngle = turns * 360f - 90f,
            sweepAngle = 270f,
            useCenter = false,
            topLeft = Offset(width / 2f, width / 2f),
            size = Size(size.width - width, size.height - width),
            style = Stroke(width = width, cap = StrokeCap.Round),
        )
    }
}
