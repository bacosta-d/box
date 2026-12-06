package com.bacosta.d.box.wall

import android.graphics.RectF
import kotlin.math.roundToInt

/**
 * 主图卡片几何。参数对齐原版氢气的「参数」页：
 * 顶部间距、主图宽、主图高、圆角（另加焦点，决定裁切保留哪一部分）。
 *
 * 全部是**成品画布上的像素值**；0 表示用默认值。
 */
data class WallpaperGeometry(
    /** 卡片顶边到画布顶部的距离。 */
    val topGap: Int,
    /** 卡片宽。 */
    val mainWidth: Int,
    /** 卡片高。 */
    val mainHeight: Int,
    /** 圆角半径。 */
    val cornerRadius: Int,
    /** 裁切焦点横坐标 0–1（0.5 = 居中）。 */
    val focusX: Float,
    /** 裁切焦点纵坐标 0–1。 */
    val focusY: Float,
) {
    /**
     * 卡片在成品里的落点。卡片水平居中。
     *
     * 值为 0 时用默认值（沿用原版氢气的默认构图）：
     * 顶部间距 = 画布高 × 5/128，宽 = 画布宽 × 67/72，高 = 画布高 / 3。
     */
    fun mainRect(canvasWidth: Int, canvasHeight: Int): RectF {
        val w = if (mainWidth > 0) mainWidth else canvasWidth * 67 / 72
        val h = if (mainHeight > 0) mainHeight else canvasHeight / 3
        // 原版 titleHight = 屏幕高 × 5/128（+1），默认 102px（1200×2608 屏）
        val top = if (topGap > 0) topGap else canvasHeight * 5 / 128 + 1
        val left = (canvasWidth - w) / 2f
        return RectF(left, top.toFloat(), (left + w).toFloat(), (top + h).toFloat())
    }

    fun reset() = DEFAULT

    companion object {
        const val DEFAULT_TOP_GAP = 0
        const val DEFAULT_MAIN_WIDTH = 0
        const val DEFAULT_MAIN_HEIGHT = 0
        const val DEFAULT_CORNER_RADIUS = 42

        val DEFAULT = WallpaperGeometry(
            topGap = DEFAULT_TOP_GAP,
            mainWidth = DEFAULT_MAIN_WIDTH,
            mainHeight = DEFAULT_MAIN_HEIGHT,
            cornerRadius = DEFAULT_CORNER_RADIUS,
            focusX = 0.5f,
            focusY = 0.5f,
        )
    }
}

/** 圆角半径换算：屏幕上量的 dp 到卡片像素（原版 roundRadiusPx 同思路）。 */
fun radiusOnCanvas(radiusDp: Int, canvasWidth: Int, screenWidth: Int): Int =
    if (screenWidth <= 0) radiusDp else (radiusDp.toFloat() * canvasWidth / screenWidth).roundToInt()
