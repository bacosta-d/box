package com.bacosta.d.box.dl

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import kotlin.math.max
import kotlin.math.min

/**
 * 每条连接（每线程）的分段下载进度，镜像 ADM 的 `item_down` 条。
 *
 * ADM 把文件均分成若干槽——每条下载线程一个——并按该线程已完成的字节填充每个槽，
 * 运行中的下载看起来像几根同时填充的条（「分片进度」）。[slotProgress] 是每条
 * 连接 0..1 的进度；条按槽数绘制，各自填到各自的值。没有连接数据时把整体
 * [progress] 画成一根连续条。
 */
@Composable
fun SegmentedProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    slotProgress: List<Float>? = null,
    height: Dp = 5.dp,
    gap: Dp = 1.5.dp,
    trackColor: Color = LocalPrismColors.current.onSurfaceVariant.copy(alpha = 0.18f),
    doneColor: Color = LocalPrismColors.current.primary.copy(alpha = 0.55f),
    activeColor: Color = LocalPrismColors.current.primary,
    animated: Boolean = true,
) {
    val slots = slotProgress?.takeIf { it.isNotEmpty() }
    val count = max(1, slots?.size ?: 1)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height),
    ) {
        val gapPx = if (count > 1) gap.toPx() else 0f
        val slotWidth = (size.width - gapPx * (count - 1)) / count
        if (slotWidth <= 0f) return@Canvas
        val radius = CornerRadius(height.toPx() / 2f)

        fun fill(index: Int, fraction: Float, color: Color) {
            val left = index * (slotWidth + gapPx)
            drawRoundRect(
                color = trackColor,
                topLeft = Offset(left, 0f),
                size = Size(slotWidth, size.height),
                cornerRadius = radius,
            )
            val filled = (slotWidth * fraction.coerceIn(0f, 1f))
            if (filled > 0f) {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(left, 0f),
                    size = Size(min(filled, slotWidth), size.height),
                    cornerRadius = radius,
                )
            }
        }

        if (slots == null) {
            fill(0, progress, if (animated) activeColor else doneColor)
        } else {
            slots.forEachIndexed { index, value ->
                val complete = value >= 0.999f
                fill(
                    index = index,
                    fraction = value,
                    color = when {
                        complete -> doneColor
                        animated -> activeColor
                        else -> doneColor
                    },
                )
            }
        }
    }
}
