package com.bacosta.d.box.wall

import android.content.Context
import android.graphics.Bitmap
import com.bacosta.d.box.R
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect

/**
 * 状态栏阴影与卡片投影的贴图库（对齐原版氢气）。
 *
 * 贴图来自原版资源（已获作者授权复制）：
 * - 状态栏阴影：wall_shade_status_1..11（720×200），`picStatShadeStyle` 1–11
 * - 卡片投影：wall_shade_main_1..11（672×480），`picShadeStyle` 1–11
 *
 * 原版画法（MainActivity.I()）：
 * - 投影贴图按 (主图宽, 主图高 × 48/42) 拉伸、整体乘 shadeMainAlpha 后，
 *   与主图同一起点 (d7, d3) 叠加——本体被主图盖住，四周露出柔影；
 * - 状态栏贴图按 (画布宽, 画布宽 × 5/18) 拉伸、乘 shadeStatAlpha 后，
 *   画在 (0, 标题栏高度)——横带与主图同一起点，顶缘伸进卡片上方。
 *
 * 贴图按样式 id 与目标尺寸缓存；alpha 相乘在输出复制时完成，
 * 缓存位图始终保持原样。
 */
object ShadeTextures {

    const val STYLE_COUNT = 11

    private val cache = HashMap<Long, Bitmap>()

    /** 状态栏阴影高度：贴图等比，= 画布宽 × 200/720（对齐原版 5/18）。 */
    fun statusHeightFor(width: Int): Int = statusHeightRounded(width)

    /**
     * 状态栏阴影贴图：缩放到 [width] × [height] 并整体乘 [alphaPercent]（0–100）。
     *
     * @param style 1–11；0 返回 null（关闭）。
     */
    fun status(context: Context, style: Int, width: Int, height: Int, alphaPercent: Int): Bitmap? =
        scaled(context, statusResId(style), width, height, alphaPercent)

    /**
     * 卡片投影贴图：缩放到 [width] × [height] 并整体乘 [alphaPercent]（0–100）。
     *
     * @param style 1–11；0 返回 null（关闭，调用方回落到程序化投影）。
     */
    fun main(context: Context, style: Int, width: Int, height: Int, alphaPercent: Int): Bitmap? =
        scaled(context, mainResId(style), width, height, alphaPercent)

    private fun scaled(
        context: Context,
        resId: Int,
        width: Int,
        height: Int,
        alphaPercent: Int,
    ): Bitmap? {
        if (width <= 0 || height <= 0) return null
        val alpha = alphaPercent.coerceIn(0, 100)
        if (alpha == 0) return null
        val src = source(context, resId)
        // 缩放方式对齐原版 `m02.b()`：Bitmap.createBitmap(src,0,0,w,h,matrix,true)，
        // 而不是 Canvas.drawBitmap 缩放——两者对 1px 硬边的处理完全不同
        // （贴图里的投影是一条细黑线，drawBitmap 会把它双线性糊成一片，
        //  createBitmap 则保持硬边的锐利）。
        val matrix = android.graphics.Matrix()
        matrix.postScale(width.toFloat() / src.width, height.toFloat() / src.height)
        val scaled = Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
        if (alpha >= 100) return scaled
        // alpha 相乘：原版 l4.u() 的做法
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        paint.alpha = alpha * 255 / 100
        canvas.drawBitmap(scaled, 0f, 0f, paint)
        scaled.recycle()
        return out
    }

    private fun source(context: Context, resId: Int): Bitmap = synchronized(cache) {
        val key = resId.toLong() shl 32
        cache[key]?.takeIf { !it.isRecycled } ?: BitmapFactory.decodeResource(
            context.resources,
            resId,
        ).also { cache[key] = it }
    }

    /** 清掉全部缓存（内存紧张时调用）。 */
    fun clearCache() {
        synchronized(cache) {
            cache.values.forEach { runCatching { it.recycle() } }
            cache.clear()
        }
    }

    private fun statusResId(style: Int): Int = when (style.coerceIn(1, STYLE_COUNT)) {
        1 -> R.drawable.wall_shade_status_1
        2 -> R.drawable.wall_shade_status_2
        3 -> R.drawable.wall_shade_status_3
        4 -> R.drawable.wall_shade_status_4
        5 -> R.drawable.wall_shade_status_5
        6 -> R.drawable.wall_shade_status_6
        7 -> R.drawable.wall_shade_status_7
        8 -> R.drawable.wall_shade_status_8
        9 -> R.drawable.wall_shade_status_9
        10 -> R.drawable.wall_shade_status_10
        else -> R.drawable.wall_shade_status_11
    }

    private fun mainResId(style: Int): Int = when (style.coerceIn(1, STYLE_COUNT)) {
        1 -> R.drawable.wall_shade_main_1
        2 -> R.drawable.wall_shade_main_2
        3 -> R.drawable.wall_shade_main_3
        4 -> R.drawable.wall_shade_main_4
        5 -> R.drawable.wall_shade_main_5
        6 -> R.drawable.wall_shade_main_6
        7 -> R.drawable.wall_shade_main_7
        8 -> R.drawable.wall_shade_main_8
        9 -> R.drawable.wall_shade_main_9
        10 -> R.drawable.wall_shade_main_10
        else -> R.drawable.wall_shade_main_11
    }
}

/** 状态栏阴影高度取整的本地工具（避免扩展函数与成员混淆）。 */
private fun statusHeightRounded(width: Int): Int =
    kotlin.math.round(width * 200f / 720f).toInt()
