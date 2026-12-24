package io.github.prism.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ui.feice.mochi.icons.MochiLucideIcon

/**
 * Glyphs, not an icon font: 委托 mochi-compose 的 Lucide 图标（[MochiLucideIcon]），
 * 描边风格、按传入尺寸缩放，颜色取调用方给的 [color]。
 */
object PrismGlyphs {

    @Composable
    fun Chevron(
        color: Color,
        modifier: Modifier = Modifier,
        size: Dp = 18.dp,
        pointingRight: Boolean = true,
    ) {
        Lucide(if (pointingRight) "chevron-right" else "chevron-left", color, modifier, size)
    }

    @Composable
    fun Search(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) {
        Lucide("search", color, modifier, size)
    }

    @Composable
    fun Plus(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) {
        Lucide("plus", color, modifier, size)
    }

    @Composable
    fun Minus(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) {
        Lucide("minus", color, modifier, size)
    }

    @Composable
    fun Check(color: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
        Lucide("check", color, modifier, size)
    }

    @Composable
    fun Close(color: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
        Lucide("x", color, modifier, size)
    }

    @Composable
    fun More(color: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
        Lucide("ellipsis", color, modifier, size)
    }

    /** A ring with a slash: the "not connected" state of a status row. */
    @Composable
    fun Globe(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) {
        Lucide("globe", color, modifier, size)
    }

    @Composable
    private fun Lucide(name: String, color: Color, modifier: Modifier, size: Dp) {
        MochiLucideIcon(name = name, modifier = modifier, tint = color, size = size)
    }
}
