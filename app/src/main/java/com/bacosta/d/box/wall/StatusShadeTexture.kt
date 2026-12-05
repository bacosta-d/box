package com.bacosta.d.box.wall

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.Shader
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * 状态栏阴影贴图的程序化生成。
 *
 * 从原版 shade_status.png 的像素剖面反推的真实形状（720×200）：
 * - **贴顶实心横带**：底缘平直 y≈22（贴图高的 11%），带内 alpha ≈220–235
 *   基本实心；y=24 以下全透明；
 * - **顶缘破碎**：y=0–12 的 alpha 随机跳变（撕纸感），底缘才是实边；
 * - **两端淡出**：左右各 ~90px 从 alpha 46→97→158→203 渐起。
 *
 * 整张贴图缩放到 画布宽 × 5/18 高，左上对齐 (0, 状态栏高度) 叠加。
 * 每个样式固定种子（style × 7919）可复现，按样式 id 缓存。
 */
object StatusShadeTexture {

    /** 样式数：0 = 关闭，1–11 各一种。 */
    const val STYLE_COUNT = 11

    /** 贴图逻辑宽高（720×200，与原版一致；绘制时等比缩放到画布宽）。 */
    private const val TEX_WIDTH = 720
    private const val TEX_HEIGHT = 200

    /** 实心横带的下边界（贴图高的 11%，对齐原版 y=22/200）。 */
    private const val BAND_BOTTOM = TEX_HEIGHT * 22f / 200f

    private val seeds = (1..STYLE_COUNT).map { it * 7919L }

    private val cache = HashMap<Int, Bitmap>()

    /**
     * 取某样式的阴影贴图（ARGB）。
     *
     * @param style 1–11；0 返回 null（无状态栏阴影）。
     */
    fun texture(style: Int): Bitmap? {
        if (style !in 1..STYLE_COUNT) return null
        cache[style]?.let { return it }
        val bmp = draw(style)
        cache[style] = bmp
        return bmp
    }

    /** 清掉缓存（内存紧张时调用）。 */
    fun clearCache() {
        cache.values.forEach { it.recycle() }
        cache.clear()
    }

    private fun draw(style: Int): Bitmap {
        val bmp = Bitmap.createBitmap(TEX_WIDTH, TEX_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val random = Random(seeds[style - 1])

        // 1) 实心横带：贴顶矩形。原版带内 alpha ≈ 234（接近实心），
        //    顶缘从 ~200 破碎渐深，底缘平直 y≈22（贴图高的 11%）。
        canvas.drawRect(
            0f, 0f, TEX_WIDTH.toFloat(), BAND_BOTTOM,
            Paint().apply { color = Color.argb(234, 0, 0, 0) },
        )

        // 2) 破碎顶缘：随机竖向小条从 y=0 伸下来，深浅不一（撕纸感）。
        //    原版顶缘 alpha 在 20–253 间大幅跳变。
        var x = 0f
        while (x < TEX_WIDTH) {
            val w = TEX_WIDTH * (0.02f + random.nextFloat() * 0.06f)
            val h = BAND_BOTTOM * (0.3f + random.nextFloat() * 0.7f)
            val a = 20 + random.nextInt(235)
            canvas.drawRect(
                x, 0f, x + w, h,
                Paint().apply { color = Color.argb(a, 0, 0, 0) },
            )
            x += w * (0.55f + random.nextFloat() * 0.9f)
        }

        val outPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
        }

        // 3) 顶缘撕口：DST_OUT 圆抠掉几口
        repeat(2 + style % 4) {
            val cx = TEX_WIDTH * random.nextFloat()
            val r = TEX_WIDTH * (0.015f + random.nextFloat() * 0.04f)
            outPaint.shader = android.graphics.RadialGradient(
                cx, 0f, r,
                intArrayOf(
                    Color.argb(255, 0, 0, 0),
                    Color.argb(130, 0, 0, 0),
                    Color.argb(0, 0, 0, 0),
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(cx, 0f, r, outPaint)
        }

        // 4) 底缘微弧：DST_OUT 浅弧轻抠底边（一点点起伏，不是大波浪）
        repeat(1 + style % 3) {
            val cx = TEX_WIDTH * ((random.nextInt(6) + 0.5f) / 6f)
            val r = TEX_WIDTH * (0.03f + random.nextFloat() * 0.04f)
            val cy = BAND_BOTTOM + r * 0.55f
            outPaint.shader = android.graphics.RadialGradient(
                cx, cy, r,
                intArrayOf(
                    Color.argb(200, 0, 0, 0),
                    Color.argb(70, 0, 0, 0),
                    Color.argb(0, 0, 0, 0),
                ),
                floatArrayOf(0f, 0.6f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(cx, cy, r, outPaint)
        }

        // 5) 两端水平淡出：DST_IN（对齐原版 46→97→158→203 的渐起）
        val fadePaint = Paint().apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            shader = LinearGradient(
                0f, 0f, TEX_WIDTH.toFloat(), 0f,
                intArrayOf(
                    Color.argb(46, 0, 0, 0),
                    Color.argb(158, 0, 0, 0),
                    Color.argb(210, 0, 0, 0),
                    Color.argb(210, 0, 0, 0),
                    Color.argb(158, 0, 0, 0),
                    Color.argb(47, 0, 0, 0),
                ),
                floatArrayOf(0f, 0.09f, 0.2f, 0.8f, 0.91f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, TEX_WIDTH.toFloat(), TEX_HEIGHT.toFloat(), fadePaint)

        return bmp
    }

    /**
     * 把贴图缩放到 [width] × [height]，并整体乘上 [alphaPercent]（0–100）。
     * 返回新位图；缓存里的原图不动。
     */
    fun scaledWithAlpha(style: Int, width: Int, height: Int, alphaPercent: Int): Bitmap? {
        val src = texture(style) ?: return null
        val alpha = alphaPercent.coerceIn(0, 100)
        if (alpha == 0 || width <= 0 || height <= 0) return null
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            this.alpha = alpha * 255 / 100
        }
        canvas.drawBitmap(
            src,
            Rect(0, 0, src.width, src.height),
            Rect(0, 0, width, height),
            paint,
        )
        return out
    }

    /** 状态栏阴影高度：贴图等比，高度 = 宽 × 200/720（对齐原版 5/18）。 */
    fun heightFor(width: Int): Int = (width.toFloat() * TEX_HEIGHT / TEX_WIDTH).roundToInt()
}
