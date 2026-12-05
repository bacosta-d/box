package com.bacosta.d.box.wall

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 壁纸合成引擎。
 *
 * 视觉对齐「氢气」的成品：模糊底图铺满整屏，主图是一张带投影的圆角卡片
 * 浮在上面，投影从卡片下边缘露出来（纸片贴墙的效果）。
 *
 * 合成顺序：
 * 1. 纯色底 / 模糊底图铺满；
 * 2. 卡片投影：黑色圆角矩形 + shadowLayer，向下偏移，本体随后被主图盖住，
 *    只有下边缘的模糊阴影露出来；
 * 3. 主图：按焦点裁切填满卡片框，再套圆角蒙版画上去；
 * 4. 状态栏压暗：屏幕顶部的渐变条。
 */
object WallpaperRender {

    /** 合成选项（与几何无关的可调项）。 */
    data class Options(
        val baseColor: Int = 0xFF101014.toInt(),
        /** 没有独立底图时，把主图降采样铺满当底图。 */
        val mainAsBase: Boolean = true,
        /** 底图模糊半径（全尺寸像素）。 */
        val blurRadius: Int = 24,
        /** 主图阴影不透明度 0–100。 */
        val shadowAlphaPercent: Int = 100,
        /** 状态栏阴影不透明度 0–100。 */
        val statusShadeAlphaPercent: Int = 100,
        /** 主图不透明度 0–255。 */
        val mainAlpha: Int = 255,
        /** 状态栏阴影样式 0–11（0 = 关闭，1–11 各一种云状）。 */
        val statusShadeStyle: Int = 1,
    ) {
        companion object {
            /** 状态栏阴影高度：贴图等比（宽 × 200/720，对齐原版 5/18）。 */
            fun statusShadeHeight(canvasWidth: Int): Int =
                StatusShadeTexture.heightFor(canvasWidth)
        }
    }

    /** 合成结果。 */
    data class Result(
        val bitmap: Bitmap,
        /** 主图卡片在成品中的落点。 */
        val mainRect: RectF?,
    )

    /**
     * 生成底图层：优先独立底图裁切铺满；否则主图降采样铺满（可模糊）。
     */
    fun buildBase(
        main: Bitmap?,
        base: Bitmap?,
        canvasWidth: Int,
        canvasHeight: Int,
        blurRadius: Int,
        mainAsBase: Boolean,
    ): Bitmap? = when {
        base != null -> cropTo(base, canvasWidth, canvasHeight)
        mainAsBase && main != null -> {
            val scaled = cropTo(main, canvasWidth, canvasHeight)
            if (scaled != null && blurRadius > 0) {
                val blurred = blurBitmap(scaled, blurRadius)
                if (blurred !== scaled) scaled.recycle()
                blurred
            } else {
                scaled
            }
        }
        else -> null
    }

    /**
     * 合成最终壁纸。
     *
     * @param geometry 主图几何（顶部间距 / 卡片宽高 / 圆角 / 焦点）。
     * @param options 其余可调项。
     * @param blurScale 模糊半径的缩放（缩略图预览时传 thumbW/canvasW）。
     */
    fun compose(
        canvasWidth: Int,
        canvasHeight: Int,
        main: Bitmap?,
        base: Bitmap?,
        geometry: WallpaperGeometry,
        options: Options,
        blurScale: Float = 1f,
    ): Result {
        val out = Bitmap.createBitmap(canvasWidth, canvasHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(options.baseColor)
        val baseLayer = buildBase(
            main, base, canvasWidth, canvasHeight,
            (options.blurRadius * blurScale).roundToInt().coerceAtLeast(0),
            options.mainAsBase,
        )
        if (baseLayer != null) {
            canvas.drawBitmap(baseLayer, 0f, 0f, null)
            if (baseLayer !== base && baseLayer !== main) baseLayer.recycle()
        }

        val rect = geometry.mainRect(canvasWidth, canvasHeight)
        val radius = geometry.cornerRadius.coerceAtLeast(0).toFloat()
        var mainRect: RectF? = null

        if (main != null) {
            // 1) 卡片投影：对齐原版贴图的摆法——阴影矩形与卡片同宽同顶，
            //    向下多出卡高的 6/42（≈14%），高斯模糊后只在下边缘与
            //    侧边露出柔影（纸片贴墙、光从上往下照的落影）。
            //    顶边收进卡片内一个模糊半径，避免暗晕溢到卡片上方。
            //    100% 对应 alpha ≈ 63%，避免黑成一坨。
            val shadowAlpha = options.shadowAlphaPercent.coerceIn(0, 100) * 160 / 100
            if (shadowAlpha > 0) {
                val blur = rect.height() * 0.05f
                if (blur >= 1f) {
                    val extra = rect.height() * 6f / 42f
                    val shadowRect = RectF(
                        rect.left,
                        rect.top + blur,
                        rect.right,
                        rect.bottom + extra,
                    )
                    val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.argb(shadowAlpha, 0, 0, 0)
                        setMaskFilter(
                            android.graphics.BlurMaskFilter(
                                blur,
                                android.graphics.BlurMaskFilter.Blur.NORMAL,
                            ),
                        )
                    }
                    canvas.drawRoundRect(shadowRect, radius, radius, shadowPaint)
                }
            }

            // 2) 主图：按焦点裁切填满卡片框（不拉伸变形），套圆角后画上。
            val filled = cropTo(
                main,
                rect.width().roundToInt().coerceAtLeast(1),
                rect.height().roundToInt().coerceAtLeast(1),
                geometry.focusX,
                geometry.focusY,
            )
            if (filled != null) {
                val rounded = roundCorners(filled, radius)
                val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
                    alpha = options.mainAlpha.coerceIn(0, 255)
                }
                canvas.drawBitmap(rounded, rect.left, rect.top, paint)
                if (rounded !== filled) rounded.recycle()
                if (filled !== main) filled.recycle()
                mainRect = rect
            }
        }

        // 3) 状态栏阴影：程序化云状贴图（11 种样式），画在最上层。
        //    对齐原版：贴图宽 = 画布宽、高 = 5/18 宽，从状态栏实际高度
        //    开始向下铺（d = 状态栏高度），先乘不透明度再画。
        drawStatusShade(canvas, canvasWidth, canvasHeight, options)
        return Result(out, mainRect)
    }

    /**
     * 圆角蒙版：圆角矩形 + SRC_IN（移植自氢气 m02.d，比 clipPath 边缘干净）。
     */
    fun roundCorners(src: Bitmap, radius: Float): Bitmap {
        if (radius <= 0f || src.width <= 0 || src.height <= 0) return src
        return try {
            val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            val rect = RectF(0f, 0f, src.width.toFloat(), src.height.toFloat())
            canvas.drawRoundRect(rect, radius, radius, paint)
            paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            canvas.drawBitmap(src, 0f, 0f, paint)
            paint.xfermode = null
            out
        } catch (e: Throwable) {
            e.printStackTrace()
            src
        }
    }

    /**
     * 裁切填满：等比放大铺满目标框，超出部分按焦点裁掉（不变形）。
     *
     * @param focusX / focusY 焦点 0–1（0.5 = 居中），决定保留哪一部分。
     */
    fun cropTo(
        bitmap: Bitmap,
        width: Int,
        height: Int,
        focusX: Float = 0.5f,
        focusY: Float = 0.5f,
    ): Bitmap? {
        if (bitmap.width <= 0 || bitmap.height <= 0) return null
        if (width <= 0 || height <= 0) return null
        return try {
            val srcW = bitmap.width.toFloat()
            val srcH = bitmap.height.toFloat()
            val factor = max(width.toFloat() / srcW, height.toFloat() / srcH)
            val scaledW = ceil(srcW * factor).toInt()
            val scaledH = ceil(srcH * factor).toInt()
            // 焦点：图像上的显示中心
            val fx = focusX.coerceIn(0f, 1f)
            val fy = focusY.coerceIn(0f, 1f)
            val centerX = srcW / 2f + (fx - 0.5f) * (srcW - width / factor).coerceAtLeast(0f)
            val centerY = srcH / 2f + (fy - 0.5f) * (srcH - height / factor).coerceAtLeast(0f)
            val dstLeft = (width / 2f - centerX * factor).roundToInt()
            val dstTop = (height / 2f - centerY * factor).roundToInt()
            val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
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
     * 状态栏阴影：云状贴图铺在画布顶部。
     *
     * 对齐原版 `I()`：贴图缩放到画布宽 × 5/18 高，左上对齐 (0, 状态栏高度)，
     * 整体乘不透明度后叠加。样式 0 = 不画。
     */
    private fun drawStatusShade(
        canvas: Canvas,
        canvasWidth: Int,
        canvasHeight: Int,
        options: Options,
    ) {
        if (options.statusShadeStyle <= 0) return
        val height = Options.statusShadeHeight(canvasWidth)
        if (height <= 0 || height >= canvasHeight) return
        val top = statusBarHeight().coerceAtMost(canvasHeight - height)
        val bitmap = StatusShadeTexture.scaledWithAlpha(
            options.statusShadeStyle,
            canvasWidth,
            height,
            options.statusShadeAlphaPercent,
        ) ?: return
        canvas.drawBitmap(bitmap, 0f, top.toFloat(), null)
        bitmap.recycle()
    }

    /** 状态栏实际高度（资源 dimen；取不到回退 0，阴影贴到画布顶）。 */
    private fun statusBarHeight(): Int = try {
        val cls = Class.forName("com.android.internal.R\$dimen")
        val id = cls.getField("status_bar_height").get(null)?.toString()?.toInt() ?: 0
        android.content.res.Resources.getSystem().getDimensionPixelSize(id)
    } catch (e: Throwable) {
        0
    }

    /**
     * 两遍盒式滤波近似高斯模糊（RenderScript 已不可用）。
     */
    fun blurBitmap(src: Bitmap, radius: Int): Bitmap {
        if (radius <= 0) return src
        val w = src.width
        val h = src.height
        if (w <= 0 || h <= 0) return src
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        val tmp = IntArray(pixels.size)
        boxBlur(pixels, tmp, w, h, radius)
        boxBlur(tmp, pixels, w, h, radius)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    private fun boxBlur(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
        val window = radius * 2 + 1
        for (y in 0 until h) {
            val row = y * w
            var a = 0
            var r = 0
            var g = 0
            var b = 0
            for (i in -radius..radius) {
                val c = src[row + i.coerceIn(0, w - 1)]
                a += (c ushr 24) and 0xFF
                r += (c shr 16) and 0xFF
                g += (c shr 8) and 0xFF
                b += c and 0xFF
            }
            for (x in 0 until w) {
                dst[row + x] = ((a / window) shl 24) or
                    ((r / window) shl 16) or ((g / window) shl 8) or (b / window)
                val outC = src[row + (x - radius).coerceIn(0, w - 1)]
                val inC = src[row + (x + radius + 1).coerceIn(0, w - 1)]
                a += ((inC ushr 24) and 0xFF) - ((outC ushr 24) and 0xFF)
                r += ((inC shr 16) and 0xFF) - ((outC shr 16) and 0xFF)
                g += ((inC shr 8) and 0xFF) - ((outC shr 8) and 0xFF)
                b += (inC and 0xFF) - (outC and 0xFF)
            }
        }
        for (x in 0 until w) {
            var a = 0
            var r = 0
            var g = 0
            var b = 0
            for (i in -radius..radius) {
                val c = src[i.coerceIn(0, h - 1) * w + x]
                a += (c ushr 24) and 0xFF
                r += (c shr 16) and 0xFF
                g += (c shr 8) and 0xFF
                b += c and 0xFF
            }
            for (y in 0 until h) {
                dst[y * w + x] = ((a / window) shl 24) or
                    ((r / window) shl 16) or ((g / window) shl 8) or (b / window)
                val outC = src[(y - radius).coerceIn(0, h - 1) * w + x]
                val inC = src[(y + radius + 1).coerceIn(0, h - 1) * w + x]
                a += ((inC ushr 24) and 0xFF) - ((outC ushr 24) and 0xFF)
                r += ((inC shr 16) and 0xFF) - ((outC shr 16) and 0xFF)
                g += ((inC shr 8) and 0xFF) - ((outC shr 8) and 0xFF)
                b += (inC and 0xFF) - (outC and 0xFF)
            }
        }
    }
}
