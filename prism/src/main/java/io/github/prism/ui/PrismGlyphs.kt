package io.github.prism.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Glyphs, not an icon font: the design draws its icons as outlined strokes, and only a
 * filled button fills them. Each is a 24 dp box with a 2 dp round stroke, so they can be
 * scaled by shrinking the box.
 */
object PrismGlyphs {

    @Composable
    fun Chevron(
        color: Color,
        modifier: Modifier = Modifier,
        size: Dp = 18.dp,
        pointingRight: Boolean = true,
    ) {
        Glyph(color, modifier, size) { c, w ->
            val h = if (pointingRight) 1f else -1f
            val path = Path().apply {
                moveTo(c.x - 2.6f * h, c.y - 5.2f)
                lineTo(c.x + 2.8f * h, c.y)
                lineTo(c.x - 2.6f * h, c.y + 5.2f)
            }
            drawPath(path, color, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    @Composable
    fun Search(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) {
        Glyph(color, modifier, size) { c, w ->
            val r = 5.6f
            drawCircle(color, r, Offset(c.x - 1.6f, c.y - 1.6f), style = Stroke(w))
            drawLine(
                color,
                Offset(c.x + 2.8f, c.y + 2.8f),
                Offset(c.x + 6.4f, c.y + 6.4f),
                strokeWidth = w,
                cap = StrokeCap.Round,
            )
        }
    }

    @Composable
    fun Plus(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) {
        Glyph(color, modifier, size) { c, w ->
            drawLine(color, Offset(c.x - 6f, c.y), Offset(c.x + 6f, c.y), w, StrokeCap.Round)
            drawLine(color, Offset(c.x, c.y - 6f), Offset(c.x, c.y + 6f), w, StrokeCap.Round)
        }
    }

    @Composable
    fun Minus(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) {
        Glyph(color, modifier, size) { c, w ->
            drawLine(color, Offset(c.x - 6f, c.y), Offset(c.x + 6f, c.y), w, StrokeCap.Round)
        }
    }

    @Composable
    fun Check(color: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
        Glyph(color, modifier, size) { c, w ->
            val path = Path().apply {
                moveTo(c.x - 5.4f, c.y + 0.2f)
                lineTo(c.x - 1.4f, c.y + 4.2f)
                lineTo(c.x + 5.6f, c.y - 4.4f)
            }
            drawPath(path, color, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    @Composable
    fun Close(color: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
        Glyph(color, modifier, size) { c, w ->
            drawLine(color, Offset(c.x - 5f, c.y - 5f), Offset(c.x + 5f, c.y + 5f), w, StrokeCap.Round)
            drawLine(color, Offset(c.x + 5f, c.y - 5f), Offset(c.x - 5f, c.y + 5f), w, StrokeCap.Round)
        }
    }

    @Composable
    fun More(color: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
        Glyph(color, modifier, size) { c, _ ->
            val r = 1.6f
            drawCircle(color, r, Offset(c.x - 5.6f, c.y))
            drawCircle(color, r, Offset(c.x, c.y))
            drawCircle(color, r, Offset(c.x + 5.6f, c.y))
        }
    }

    /** A ring with a slash: the "not connected" state of a status row. */
    @Composable
    fun Globe(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) {
        Glyph(color, modifier, size) { c, w ->
            val r = 6.6f
            drawCircle(color, r, c, style = Stroke(w))
            drawLine(color, Offset(c.x - r, c.y), Offset(c.x + r, c.y), w)
            drawOval(
                color,
                topLeft = Offset(c.x - r * 0.45f, c.y - r),
                size = Size(w * 0f + r * 0.9f, r * 2),
                style = Stroke(w),
            )
        }
    }

    @Composable
    private fun Glyph(
        color: Color,
        modifier: Modifier,
        size: Dp,
        draw: androidx.compose.ui.graphics.drawscope.DrawScope.(Offset, Float) -> Unit,
    ) {
        Box(modifier.size(size), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(size)) {
                // The paths are drawn in a 24 × 24 box; scale them to the requested dp so a
                // 20 dp glyph is 20 dp on a 3× screen too.
                val factor = this.size.minDimension / 24f
                scale(factor, factor, pivot = center) {
                    draw(center, 2f)
                }
            }
        }
    }
}
