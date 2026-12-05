package com.bacosta.d.box.wall

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * 状态栏阴影贴图的程序化生成。
 *
 * 原版用 11 张 720×200 的云状渐变贴图（shade_status_1..11.png），
 * 画在画布顶部让状态栏文字可读。这里不复制贴图，用「多个椭圆径向渐变
 * 叠加」生成等效的有机云状阴影：顶部深、向下不规则晕开，每次随机
 * 组合形状（对齐原版「挑样式」的玩法），同样的种子可复现。
 *
 * 生成一次按样式 id 缓存，避免每次合成都重算。
 */
object StatusShadeTexture {

    /** 样式数：0 = 关闭，1–11 各一种云状。 */
    const val STYLE_COUNT = 11

    /** 贴图逻辑宽高（720×200，与原版一致；绘制时等比缩放到画布宽）。 */
    private const val TEX_WIDTH = 720
    private const val TEX_HEIGHT = 200

    // 每个样式的形状参数（椭圆中心的横向分布 + 纵深），手工调过的固定种子
    private val seeds = (1..STYLE_COUNT).map { it * 7919L }

    private val cache = HashMap<Int, Bitmap>()

    /**
     * 取某样式的阴影贴图（ARGB，顶部深色、底部透明）。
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

        // 基底：整幅的柔和向下渐变（顶端 ~55% 黑）
        val base = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.LinearGradient(
                0f, 0f, 0f, TEX_HEIGHT.toFloat(),
                intArrayOf(
                    Color.argb(140, 0, 0, 0),
                    Color.argb(48, 0, 0, 0),
                    Color.argb(0, 0, 0, 0),
                ),
                floatArrayOf(0f, 0.55f, 1f),
                android.graphics.Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, TEX_WIDTH.toFloat(), TEX_HEIGHT.toFloat(), base)

        // 云团：3–5 个椭圆径向渐变，集中在顶部 2/3，中心偏上最深
        val blobs = 3 + style % 3
        repeat(blobs) { index ->
            val cx = TEX_WIDTH * ((index + 0.5f + random.nextFloat() * 0.6f) / blobs)
            val cy = TEX_HEIGHT * (0.10f + random.nextFloat() * 0.28f)
            val rx = TEX_WIDTH * (0.22f + random.nextFloat() * 0.22f)
            val ry = TEX_HEIGHT * (0.55f + random.nextFloat() * 0.45f)
            val depth = (90 + random.nextInt(60)) // 团块中心 alpha
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    cx, cy, maxOf(rx, ry),
                    intArrayOf(
                        Color.argb(depth, 0, 0, 0),
                        Color.argb(depth / 2, 0, 0, 0),
                        Color.argb(0, 0, 0, 0),
                    ),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.save()
            // 椭圆：横向压扁到 rx、纵向到 ry
            canvas.translate(cx, cy)
            canvas.scale(rx / maxOf(rx, ry), ry / maxOf(rx, ry))
            canvas.translate(-cx, -cy)
            canvas.drawCircle(cx, cy, maxOf(rx, ry), paint)
            canvas.restore()
        }

        // 顶部一条窄实边：贴着屏幕最顶端最暗（状态栏文字区）
        val cap = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.LinearGradient(
                0f, 0f, 0f, (TEX_HEIGHT * 0.22f),
                intArrayOf(
                    Color.argb(150, 0, 0, 0),
                    Color.argb(0, 0, 0, 0),
                ),
                floatArrayOf(0f, 1f),
                android.graphics.Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, TEX_WIDTH.toFloat(), TEX_HEIGHT * 0.22f, cap)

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
