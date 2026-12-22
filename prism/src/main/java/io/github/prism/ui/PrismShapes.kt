package io.github.prism.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * prism's corner scale, aligned with mochi-compose's `MochiShapes` (a G2 continuous
 * scale: 4 / 8 / 12 / 16 / 20 / 28 / 32 / 48 + capsule, cards and grouped lists at 26,
 * carousel pages at 28).
 *
 * Every corner in the design is a *continuous* corner (a rounded superellipse), not a
 * circular arc. Compose has no superellipse border, so [squircle] scales a circular
 * radius the way the eye reads a continuous corner of the same nominal radius; keep
 * the numbers below as the source of truth and treat the shape helper as the adapter.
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

/**
 * A continuous corner of [radius]. Compose draws circular corners, which read tighter at
 * the same radius; 1.15× is the closest a `RoundedCornerShape` gets to the superellipse
 * the Flutter side draws with `RoundedSuperellipseBorder`.
 */
fun squircle(radius: Dp) = RoundedCornerShape(radius * 1.15f)

/** The scale for Material's slots, so stock components sit in prism's corners. */
object PrismShapes {
    fun shapes(): Shapes = Shapes(
        extraSmall = squircle(PrismCorners.xs),
        small = squircle(PrismCorners.sm),
        medium = squircle(PrismCorners.md),
        large = squircle(PrismCorners.lg),
        extraLarge = squircle(PrismCorners.card),
    )
}

/**
 * The corner a grouped row takes at its position: only the group's first and last rows
 * round outward, which is what makes a stack of rows read as one card.
 */
fun listRowShape(first: Boolean, last: Boolean, radius: Dp = PrismCorners.listGroup) =
    RoundedCornerShape(
        topStart = if (first) radius * 1.15f else 0.dp,
        topEnd = if (first) radius * 1.15f else 0.dp,
        bottomStart = if (last) radius * 1.15f else 0.dp,
        bottomEnd = if (last) radius * 1.15f else 0.dp,
    )
