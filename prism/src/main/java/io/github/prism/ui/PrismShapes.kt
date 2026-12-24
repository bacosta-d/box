package io.github.prism.ui

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiShapes

/**
 * prism's corner scale, aligned with mochi-compose's `MochiShapes` (a G2 continuous
 * scale: 4 / 8 / 12 / 16 / 20 / 28 / 32 / 48 + capsule, cards and grouped lists at 26,
 * carousel pages at 28).
 *
 * Every corner in the design is a *continuous* corner (a G2 rounded superellipse), not a
 * circular arc. [squircle] delegates directly to mochi's `MochiRoundedRectangle`, which
 * draws the G2 profile through Kyant0/Capsule.
 */
object PrismCorners {
    val none = 0.dp
    val xs = 4.dp
    val sm = 8.dp

    /** The default corner of a small tile. */
    val md = 12.dp
    val lg = 16.dp
    val xl = 20.dp
    val xxl = 28.dp

    /** A card's corner: mochi 的列表分组 / 卡片统一 26。 */
    val card = 26.dp

    /** An inset grouped list's section, as iOS rounds it. */
    val listGroup = 26.dp

    /** A carousel page's corner. */
    val carousel = 28.dp

    /** A UIAlertController's corner: rounder than a sheet's. */
    val alert = 34.dp

    /** A bottom sheet's top corner, before the display's own corner clamps it. */
    val sheet = 38.dp

    /** A dashboard card's corner: 34 on a phone, 32 on a desktop — off the general scale. */
    val dashboardCard = 34.dp
    val dashboardCardDesktop = 32.dp

    /** Whatever is a pill. */
    val full = 1000.dp
}

/** A continuous (G2) corner of [radius], drawn by mochi's `MochiRoundedRectangle`. */
fun squircle(radius: Dp): Shape = MochiRoundedRectangle(radius)

/** The scale for mochi's shape slots, so stock components sit in prism's corners. */
object PrismShapes {
    fun shapes(): MochiShapes = MochiShapes(
        extraSmall = squircle(PrismCorners.xs),
        small = squircle(PrismCorners.sm),
        medium = squircle(PrismCorners.md),
        large = squircle(PrismCorners.lg),
        largeIncreased = squircle(PrismCorners.xl),
        extraLarge = squircle(PrismCorners.card),
        extraLargeIncreased = squircle(PrismCorners.dashboardCardDesktop),
        extraExtraLarge = squircle(48.dp),
    )
}

/**
 * The corner a grouped row takes at its position: only the group's first and last rows
 * round outward, which is what makes a stack of rows read as one card. Uses the same
 * four-corner G2 path as mochi.
 */
fun listRowShape(first: Boolean, last: Boolean, radius: Dp = PrismCorners.listGroup): Shape =
    PrismG2DpCornerShape(
        topLeft = if (first) radius else 0.dp,
        topRight = if (first) radius else 0.dp,
        bottomRight = if (last) radius else 0.dp,
        bottomLeft = if (last) radius else 0.dp,
    )

@Immutable
private class PrismG2DpCornerShape(
    private val topLeft: Dp,
    private val topRight: Dp,
    private val bottomRight: Dp,
    private val bottomLeft: Dp,
) : Shape {
    private var cachedSize: Size = Size.Unspecified
    private var cachedDensity: Float = Float.NaN
    private var cachedOutline: Outline.Generic? = null

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        if (size.width <= 0f || size.height <= 0f) {
            return Outline.Rectangle(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height))
        }
        val d = density.density
        cachedOutline?.let { if (cachedSize == size && cachedDensity == d) return it }
        val path = Path()
        addPrismG2RoundRect(
            path = path,
            width = size.width.toDouble(),
            height = size.height.toDouble(),
            topLeft = with(density) { topLeft.toPx() }.toDouble(),
            topRight = with(density) { topRight.toPx() }.toDouble(),
            bottomRight = with(density) { bottomRight.toPx() }.toDouble(),
            bottomLeft = with(density) { bottomLeft.toPx() }.toDouble(),
        )
        val outline = Outline.Generic(path)
        cachedSize = size
        cachedDensity = d
        cachedOutline = outline
        return outline
    }

    override fun equals(other: Any?): Boolean =
        other is PrismG2DpCornerShape &&
            other.topLeft == topLeft &&
            other.topRight == topRight &&
            other.bottomRight == bottomRight &&
            other.bottomLeft == bottomLeft

    override fun hashCode(): Int {
        var h = topLeft.hashCode()
        h = h * 31 + topRight.hashCode()
        h = h * 31 + bottomRight.hashCode()
        return h * 31 + bottomLeft.hashCode()
    }
}
