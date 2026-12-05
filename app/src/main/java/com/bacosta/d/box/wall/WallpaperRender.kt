package com.bacosta.d.box.wall

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 壁纸合成引擎：主图 + 底图 → 最终壁纸位图。
 *
 * 设计参考「氢气」(com.forhklx.hydrogen) 的渲染管线，但按 box 的约定重写：
 * 画布尺寸、留白、阴影强度都由用户直接控制，不做像素级照搬。
 *
 * 合成模型：
 * - **底图（blur）**：铺满整屏的背景，通常由主图降采样后模糊而来；
 * - **主图（main）**：浮在底图上方的卡片，按「主图显示宽高 + 垂直位置」摆放；
 * - **状态栏阴影**：顶部一条渐变压暗条，让状态栏文字可读；
 * - **标题栏阴影**：主图上方的一条压暗条，模拟原 app 的标题区。
 */
object WallpaperRender {

    /** 合成结果。 */
    data class Result(
        val bitmap: Bitmap,
        /** 主图在成品中的落点，供预览层对齐。 */
        val mainRect: RectF?,
    )

    /**
     * 等比缩放到能塞进 [maxW] × [maxH]，返回缩放后的位图。
     *
     * 保持原比例，不拉伸——box 没有裁剪步骤，拉伸会让图变形。
     */
    fun scaleToFit(bitmap: Bitmap, maxW: Int, maxH: Int): Bitmap {
        if (maxW <= 0 || maxH <= 0) return bitmap
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return bitmap
        // 只放大不缩小：小于目标时保持原尺寸，避免糊
        val factor = min(1f, min(maxW.toFloat() / w, maxH.toFloat() / h))
        if (factor >= 1f) return bitmap
        val matrix = Matrix()
        matrix.postScale(factor, factor)
        return Bitmap.createBitmap(bitmap, 0, 0, w, h, matrix, true)
    }

    /**
     * 等比缩放到指定尺寸（不裁切、不留黑边）。
     *
     * 与氢气的 `m02.b` 同思路：直接用 Matrix 缩放，比例失真由调用方保证。
     */
    fun scaleTo(bitmap: Bitmap, width: Int, height: Int): Bitmap {
        if (width <= 0 || height <= 0) return bitmap
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return bitmap
        val matrix = Matrix()
        matrix.postScale(width.toFloat() / w, height.toFloat() / h)
        return Bitmap.createBitmap(bitmap, 0, 0, w, h, matrix, true)
    }

    /**
     * 居中裁切并缩放到目标尺寸：铺满目标框，保持比例，超出部分裁掉。
     *
     * @param scaleX 源图在目标框内的横向比例（1 = 铺满，<1 = 留白）。
     * @param scaleY 纵向比例。
     * @param focusX 焦点横坐标（0 = 靠左，0.5 = 居中，1 = 靠右）。
     * @param focusY 焦点纵坐标。
     */
    fun cropTo(
        bitmap: Bitmap,
        width: Int,
        height: Int,
        scaleX: Float = 1f,
        scaleY: Float = 1f,
        focusX: Float = 0.5f,
        focusY: Float = 0.5f,
    ): Bitmap? {
        if (bitmap.width <= 0 || bitmap.height <= 0) return null
        if (width <= 0 || height <= 0) return null
        return try {
            val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val srcW = bitmap.width.toFloat()
            val srcH = bitmap.height.toFloat()
            // 源图在目标框里占多大
            val drawW = max(1, (min(1f, scaleX) * srcW).roundToInt())
            val drawH = max(1, (min(1f, scaleY) * srcH).roundToInt())
            // 缩放比：取宽高两者的较大值，保证「铺满」
            val factor = max(width.toFloat() / drawW, height.toFloat() / drawH)
            val scaledW = ceil(srcW * factor).toInt()
            val scaledH = ceil(srcH * factor).toInt()
            // 焦点偏移
            val offsetX = ((focusX - 0.5f) * srcW).roundToInt()
            val offsetY = ((focusY - 0.5f) * srcH).roundToInt()
            val dstLeft = (width / 2f - (srcW / 2f + offsetX) * factor).roundToInt()
            val dstTop = (height / 2f - (srcH / 2f + offsetY) * factor).roundToInt()
            canvas.drawBitmap(
                bitmap,
                Rect(0, 0, bitmap.width, bitmap.height),
                Rect(dstLeft, dstTop, dstLeft + scaledW, dstTop + scaledH),
                paint,
            )
            out
        } catch (e: Throwable) {
            e.printStackTrace()
            null
        }
    }

    /**
     * 把一张图贴到画布上（带可选圆角与裁剪）。
     */
    fun drawOn(
        canvas: Canvas,
        base: Bitmap,
        overlay: Bitmap?,
        left: Int,
        top: Int,
        cornerRadius: Float = 0f,
        alpha: Int = 255,
    ) {
        if (overlay == null) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (alpha < 255) paint.alpha = alpha
        val save = canvas.save()
        if (cornerRadius > 0f) {
            val clip = PathHolder.path(cornerRadius, RectF(left.toFloat(), top.toFloat(),
                (left + overlay.width).toFloat(), (top + overlay.height).toFloat()))
            canvas.clipPath(clip)
        }
        canvas.drawBitmap(overlay, left.toFloat(), top.toFloat(), paint)
        canvas.restoreToCount(save)
    }

    /**
     * 底部压暗条：画在主图底部边缘向上渐隐（下端最暗），宽度同主图，
     * 让主图下边缘的过渡柔和、文字可读。
     *
     * 主图可空（纯底图模式）时退回画在整幅底部。
     */
    fun drawBottomShade(
        canvas: Canvas,
        canvasWidth: Int,
        canvasHeight: Int,
        mainRect: RectF?,
        shadeHeight: Int,
        alpha: Int,
    ) {
        if (shadeHeight <= 0 || alpha <= 0) return
        val left: Float
        val right: Float
        val bottom: Float
        if (mainRect != null) {
            left = mainRect.left
            right = mainRect.right
            bottom = mainRect.bottom
        } else {
            left = 0f
            right = canvasWidth.toFloat()
            bottom = canvasHeight.toFloat()
        }
        val top = (bottom - shadeHeight).coerceAtLeast(0f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val colors = intArrayOf(
            Color.argb(0, 0, 0, 0),
            Color.argb(alpha / 2, 0, 0, 0),
            Color.argb(alpha, 0, 0, 0),
        )
        paint.shader = android.graphics.LinearGradient(
            0f, top, 0f, bottom,
            colors, floatArrayOf(0f, 0.55f, 1f),
            android.graphics.Shader.TileMode.CLAMP,
        )
        canvas.drawRect(left, top, right, bottom, paint)
    }

    /**
     * 合成最终壁纸。
     *
     * @param canvasWidth 成品宽（通常等于屏幕宽）。
     * @param canvasHeight 成品高（通常等于屏幕高）。
     * @param base 底图，可空（空则用纯色底）。
     * @param main 主图，可空。
     * @param baseColor 底图为空时的纯色底。
     * @param mainWidth 主图显示宽。
     * @param mainHeight 主图显示高。
     * @param mainTop 主图顶边到成品顶边的距离。
     * @param cornerRadius 主图圆角（像素）。
     * @param topShadeHeight 状态栏压暗条高度。
     * @param topShadeAlpha 压暗条不透明度（0–255）。
     * @param mainAlpha 主图不透明度（0–255）。
     */
    fun compose(
        canvasWidth: Int,
        canvasHeight: Int,
        base: Bitmap?,
        main: Bitmap?,
        baseColor: Int,
        geometry: WallpaperGeometry,
        topShadeHeight: Int,
        topShadeAlpha: Int,
        mainAlpha: Int = 255,
    ): Result {
        val out = Bitmap.createBitmap(canvasWidth, canvasHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(baseColor)
        if (base != null) {
            canvas.drawBitmap(base, 0f, 0f, null)
        }
        var mainRect: RectF? = null
        if (main != null) {
            val rect = geometry.mainRect(canvasWidth, canvasHeight)
            val drawW = rect.width().roundToInt().coerceAtLeast(1)
            val drawH = rect.height().roundToInt().coerceAtLeast(1)
            // 等比缩放塞进主图框，别把图拉变形
            val scaled = scaleToFit(main, drawW, drawH)
            val left = rect.left.roundToInt() + (drawW - scaled.width) / 2
            val top = rect.top.roundToInt() + (drawH - scaled.height) / 2
            drawOn(canvas, out, scaled, left, top, geometry.cornerRadius.toFloat(), mainAlpha)
            mainRect = RectF(
                left.toFloat(),
                top.toFloat(),
                (left + scaled.width).toFloat(),
                (top + scaled.height).toFloat(),
            )
            if (scaled !== main) scaled.recycle()
        }
        drawBottomShade(canvas, canvasWidth, canvasHeight, mainRect, topShadeHeight, topShadeAlpha)
        return Result(out, mainRect)
    }

    /** 圆角矩形路径，避免每次 new。 */
    private object PathHolder {
        private val path = android.graphics.Path()
        fun path(radius: Float, rect: RectF): android.graphics.Path {
            path.reset()
            path.addRoundRect(rect, radius, radius, android.graphics.Path.Direction.CW)
            return path
        }
    }
}
