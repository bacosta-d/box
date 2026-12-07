package com.bacosta.d.box

import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.squircle

/**
 * 壁纸类预览图的统一规格。
 *
 * 玻璃 Dock、氢壁纸、壁纸图库三处都显示「一整幅壁纸的缩略」，此前各自写死：
 * Dock 用 `fillMaxHeight + aspectRatio + PrismCorners.sm(8dp)`（竖图只有约 194dp 宽），
 * 氢壁纸用固定 `boxH` 且完全不裁角，图库用 `aspectRatio + squircle(md)`。
 * 现在统一成一套：宽度占满栏宽（两侧各留 16dp），高度按壁纸比例算，
 * 超过 [maxHeight] 时以高度为准缩宽，圆角统一为 squircle([corner])。
 */
object WallpaperPreview {

    /** 预览圆角基准值；squircle 会再乘 1.15，视觉半径约 18.4dp。 */
    val corner: Dp = PrismCorners.md

    /** 预览形状：统一用 prism 的 squircle，与卡片、列表一致。 */
    val shape: Shape get() = squircle(corner)

    /** 预览最大高度，横图或超长竖图靠它兜底，保证一屏能看到。 */
    val maxHeight: Dp = 460.dp

    /** 预览左右留白，与页面其它卡片的 16dp 对齐。 */
    val horizontalInset: Dp = 16.dp

    /** 规整比例：非有限值或非法值回落到竖屏壁纸的 9:16。 */
    fun ratio(value: Float): Float =
        if (value.isFinite() && value > 0f) value else 9f / 16f

    /**
     * 统一的预览宽度：先按可用宽度铺满，再受 [maxHeight] 反算限制。
     *
     * @param ratio 壁纸宽高比（宽 / 高）
     * @param availableWidth 容器可用宽度（已扣掉两侧留白）
     */
    fun widthFor(ratio: Float, availableWidth: Dp): Dp {
        val r = ratio(ratio)
        return availableWidth.coerceAtMost(maxHeight * r)
    }
}

/**
 * 统一的预览修饰符：按壁纸比例定尺寸，并裁成 [WallpaperPreview.shape]。
 *
 * @param ratio 壁纸宽高比（宽 / 高）
 * @param availableWidth 容器可用宽度（已扣掉两侧留白）
 */
fun Modifier.previewShape(
    ratio: Float,
    availableWidth: Dp,
): Modifier {
    val r = WallpaperPreview.ratio(ratio)
    val w = WallpaperPreview.widthFor(r, availableWidth)
    return this
        .height(w / r)
        .clip(WallpaperPreview.shape)
}