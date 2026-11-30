package io.github.prism.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * The empty-state illustration: a rounded shape at 72% of the box in `primary` at 15%,
 * a ring, and a handful of dots laid out by [seed] — so two empty screens do not look
 * stamped from the same die. The Flutter side draws the same idea with more shapes and
 * an entrance animation; this keeps the look without the choreography.
 */
@Composable
fun PrismIllustration(
    modifier: Modifier = Modifier,
    size: Dp = PrismMetrics.emptyIllustration,
    seed: Int = 0,
) {
    val colors = LocalPrismColors.current
    val accent = colors.primary
    Canvas(modifier.size(size)) {
        val side = this.size.minDimension
        val shape = side * 0.72f
        val origin = Offset((side - shape) / 2f, (side - shape) / 2f)
        val path = Path().apply {
            addRoundRect(
                RoundRect(
                    rect = androidx.compose.ui.geometry.Rect(origin, Size(shape, shape)),
                    cornerRadius = CornerRadius(shape * 0.28f, shape * 0.28f),
                ),
            )
        }
        drawPath(path, accent.copy(alpha = 0.15f))
        drawCircle(
            color = accent.copy(alpha = 0.55f),
            radius = shape * 0.17f,
            center = Offset(side / 2f, side / 2f),
            style = Stroke(width = 2.dp.toPx()),
        )
        val random = Random(seed)
        val dots = 5 + random.nextInt(3)
        repeat(dots) { i ->
            val angle = (i.toFloat() / dots) * 6.2832f + random.nextFloat() * 0.5f
            val radius = side * (0.30f + random.nextFloat() * 0.16f)
            val dot = side * (0.012f + random.nextFloat() * 0.02f)
            drawCircle(
                color = accent.copy(alpha = 0.25f + random.nextFloat() * 0.35f),
                radius = dot,
                center = Offset(
                    side / 2f + cos(angle) * radius,
                    side / 2f + sin(angle) * radius,
                ),
            )
        }
    }
}

/**
 * An empty screen: the illustration, a headline 12 under it, a subheadline 8 under that,
 * and the one action 24 further down. The whole block sits a little above centre.
 */
@Composable
fun PrismEmptyState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    seed: Int = 0,
    action: @Composable (() -> Unit)? = null,
) {
    val colors = LocalPrismColors.current
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 320.dp).padding(horizontal = 32.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PrismIllustration(size = PrismMetrics.emptyIllustration, seed = seed)
            Spacer(Modifier.height(12.dp))
            Text(
                text = title,
                style = PrismType.Headline,
                color = colors.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = message,
                style = PrismType.Subheadline,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (action != null) {
                Spacer(Modifier.height(24.dp))
                action()
            }
        }
    }
}
