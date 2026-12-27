package com.bacosta.d.box

import ui.feice.mochi.icons.MochiLucideIcon

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import ui.feice.mochi.basic.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.ui.NumberStepperFloat
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismButtonRow
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismSwitch
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class FrameBg(val label: String) {
    Blur("模糊"),
    Solid("纯色"),
    Gradient("渐变"),
}

private data class FrameParams(
    val bg: FrameBg = FrameBg.Blur,
    val paddingPct: Int = 6,
    val radius: Int = 28,
    val shadowPct: Int = 45,
    val blur: Int = 36,
    val useShell: Boolean = true,
    val showFrame: Boolean = true,
    val watermark: Boolean = true,
    val solidColor: Int = 0xFFF2F2F7.toInt(),
)

/** 内置默认壳（assets/screenshot_shell.png）的透明屏幕窗口，按 1701×2892 原图量出。
 *  截图铺满整个窗口（含挖孔后面），再由壳图 alpha 自动裁切边框/圆角/挖孔。 */
private const val SHELL_INNER_LEFT = 288
private const val SHELL_INNER_TOP = 217
private const val SHELL_INNER_RIGHT = 1403
private const val SHELL_INNER_BOTTOM = 2667

private fun loadShellBitmap(context: Context): Bitmap? =
    runCatching {
        context.assets.open("screenshot_shell.png").use { BitmapFactory.decodeStream(it) }
    }.getOrNull()

private val FRAME_SOLIDS = listOf(
    "雾白" to 0xFFF2F2F7.toInt(),
    "纯黑" to 0xFF111114.toInt(),
    "暖灰" to 0xFFEDE7DD.toInt(),
    "雾蓝" to 0xFFDCE8FF.toInt(),
    "薄荷" to 0xFFE1F4E8.toInt(),
    "樱粉" to 0xFFFCE4EC.toInt(),
)

@Composable
fun ScreenshotFramePage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    val prefs = remember { BoxPrefs(context) }

    var image by remember { mutableStateOf<Bitmap?>(null) }
    var previewSource by remember { mutableStateOf<Bitmap?>(null) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var exporting by remember { mutableStateOf(false) }
    var shellBitmap by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(Unit) {
        shellBitmap = withContext(Dispatchers.IO) { loadShellBitmap(context) }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val bmp = withContext(Dispatchers.IO) { decodeOrientedBitmap(context, uri, maxDim = 3200) }
            if (bmp == null) {
                toast(context, "读取图片失败")
            } else {
                image = bmp
                previewSource = withContext(Dispatchers.Default) {
                    val maxSide = max(bmp.width, bmp.height)
                    if (maxSide <= 720) bmp
                    else {
                        val s = 720f / maxSide
                        Bitmap.createScaledBitmap(
                            bmp,
                            (bmp.width * s).roundToInt().coerceAtLeast(1),
                            (bmp.height * s).roundToInt().coerceAtLeast(1),
                            true,
                        )
                    }
                }
            }
        }
    }

    LaunchedEffect(previewSource, shellBitmap) {
        val src = previewSource
        if (src == null) {
            preview = null
            return@LaunchedEffect
        }
        delay(40)
        preview = withContext(Dispatchers.Default) {
            runCatching { renderFrame(src, FrameParams(), "", shellBitmap) }.getOrNull()
        }
    }

    fun export() {
        val src = image
        if (src == null) {
            toast(context, "先选一张截图")
            return
        }
        if (exporting) return
        exporting = true
        scope.launch {
            val result = runCatching {
                val out = withContext(Dispatchers.Default) {
                    renderFrame(src, FrameParams(), "", shellBitmap)
                }
                withContext(Dispatchers.IO) {
                    saveBitmapImage(context, out, prefs.outputSub("screenshot"), "screenshot")
                }
            }
            exporting = false
            val path = result.getOrNull()
            if (path != null) toast(context, "已保存：$path")
            else toast(context, "导出失败：${result.exceptionOrNull()?.message ?: "未知错误"}")
        }
    }

    PrismScaffold(
        title = "截图套壳",
        subtitle = "选择截图，自动套进手机壳",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxHelpButton(
                ToolHelp(
                    title = "截图套壳",
                    sections = listOf(
                        helpText(
                            "按原图分辨率导出 PNG，存到统一输出路径的 screenshot 目录并通知相册。" +
                                "图片只在本地处理，不上传。",
                        ),
                    ),
                ),
            )
            PrismBarButton(onClick = { export() }) {
                MochiLucideIcon(
                    name = "download",
                    contentDescription = "导出 PNG",
                    tint = colors.onSurface,
                    size = 22.dp,
                    modifier = Modifier.size(22.dp),
                )
            }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = 48.dp,
            ),
        ) {
            item {
                PrismCard(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    padding = PaddingValues(12.dp),
                ) {
                    Box(
                        Modifier.fillMaxWidth().height(480.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        val shot = preview
                        if (shot != null) {
                            Image(
                                bitmap = shot.asImageBitmap(),
                                contentDescription = "预览",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            val shell = shellBitmap
                            if (shell != null) {
                                Image(
                                    bitmap = shell.asImageBitmap(),
                                    contentDescription = "手机壳预览",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    MochiLucideIcon(
                                        name = "image-plus",
                                        contentDescription = null,
                                        tint = colors.onSurfaceVariant,
                                        size = 22.dp,
                                        modifier = Modifier.size(46.dp),
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    Text(
                                        "选一张截图，自动套进手机壳",
                                        style = PrismType.Subheadline,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                PrismButtonRow(Modifier.padding(vertical = 6.dp)) {
                    if (image == null) {
                        PrismButton(
                            text = "选择截图",
                            onClick = { picker.launch("image/*") },
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        PrismTonalButton(
                            text = "换一张",
                            onClick = { picker.launch("image/*") },
                            modifier = Modifier.weight(1f),
                        )
                        PrismButton(
                            text = "导出 PNG",
                            onClick = { export() },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            item {
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

private fun renderFrame(
    source: Bitmap,
    params: FrameParams,
    watermarkText: String,
    shell: Bitmap? = null,
): Bitmap {
    if (params.useShell && shell != null) {
        return renderWithShell(source, params, watermarkText, shell)
    }
    val srcW = source.width
    val srcH = source.height
    val k = (min(srcW, srcH) / 1080f).coerceAtLeast(0.3f)
    val bezel = if (params.showFrame) (12f * k).roundToInt().coerceAtLeast(2) else 0
    val margin = (min(srcW, srcH) * params.paddingPct / 100f).roundToInt().coerceAtLeast(0)
    val totalPad = margin + bezel
    val outW = srcW + totalPad * 2
    val outH = srcH + totalPad * 2
    val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)

    // 背景
    when (params.bg) {
        FrameBg.Blur -> {
            val bw = (outW / 4).coerceIn(1, 1600)
            val bh = (outH.toFloat() * bw / outW).roundToInt().coerceIn(1, 4000)
            val small = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
            drawCover(Canvas(small), source, bw, bh)
            val radius = (params.blur * k / 4f).roundToInt().coerceAtLeast(1)
            val blurred = boxBlurBitmap(small, radius)
            canvas.drawBitmap(
                blurred,
                null,
                RectF(0f, 0f, outW.toFloat(), outH.toFloat()),
                Paint(Paint.FILTER_BITMAP_FLAG),
            )
            // 略微压一点对比，白字水印更清楚
            canvas.drawColor(android.graphics.Color.argb(26, 0, 0, 0))
        }

        FrameBg.Solid -> canvas.drawColor(params.solidColor)

        FrameBg.Gradient -> {
            val (c1, c2) = accentPair(source)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, outW.toFloat(), outH.toFloat(),
                    c1, c2, Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(0f, 0f, outW.toFloat(), outH.toFloat(), paint)
        }
    }

    val frameRect = RectF(
        totalPad.toFloat(),
        totalPad.toFloat(),
        (totalPad + srcW).toFloat(),
        (totalPad + srcH).toFloat(),
    )
    val imageRadius = params.radius * k
    val outerRadius = imageRadius + bezel

    // 投影
    if (params.shadowPct > 0) {
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(
                (params.shadowPct / 100f * 255f).roundToInt().coerceIn(0, 255), 0, 0, 0,
            )
            maskFilter = android.graphics.BlurMaskFilter(
                (24f * k).coerceIn(1f, 80f),
                android.graphics.BlurMaskFilter.Blur.NORMAL,
            )
        }
        val lift = 10f * k
        val spread = 3f * k
        canvas.drawRoundRect(
            RectF(
                frameRect.left - spread,
                frameRect.top - spread + lift,
                frameRect.right + spread,
                frameRect.bottom + spread + lift,
            ),
            outerRadius + spread,
            outerRadius + spread,
            shadowPaint,
        )
    }

    // 手机边框
    if (params.showFrame) {
        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                frameRect.left, frameRect.top, frameRect.right, frameRect.bottom,
                android.graphics.Color.rgb(58, 58, 64),
                android.graphics.Color.rgb(16, 16, 19),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(frameRect, outerRadius, outerRadius, framePaint)
        val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1f, 1.4f * k)
            color = android.graphics.Color.argb(46, 255, 255, 255)
        }
        val inset = rim.strokeWidth / 2f
        canvas.drawRoundRect(
            RectF(
                frameRect.left + inset, frameRect.top + inset,
                frameRect.right - inset, frameRect.bottom - inset,
            ),
            max(0f, outerRadius - inset),
            max(0f, outerRadius - inset),
            rim,
        )
    }

    // 截图本体
    val imageRect = RectF(
        frameRect.left + bezel,
        frameRect.top + bezel,
        frameRect.right - bezel,
        frameRect.bottom - bezel,
    )
    val imagePath = android.graphics.Path().apply {
        addRoundRect(imageRect, imageRadius, imageRadius, android.graphics.Path.Direction.CW)
    }
    canvas.save()
    canvas.clipPath(imagePath)
    canvas.drawBitmap(
        source,
        null,
        imageRect,
        Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG),
    )
    canvas.restore()

    // 水印
    if (params.watermark && watermarkText.isNotBlank()) {
        val textSize = 27f * k
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.textSize = textSize
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            color = android.graphics.Color.WHITE
        }
        val text = watermarkText.trim()
        val textWidth = textPaint.measureText(text)
        val pillH = textSize * 1.85f
        val padH = 13f * k
        val pillW = textWidth + padH * 2
        val right = imageRect.right - 20f * k
        val bottom = imageRect.bottom - 20f * k
        val pill = RectF(right - pillW, bottom - pillH, right, bottom)
        if (pill.left >= imageRect.left && pill.top >= imageRect.top) {
            val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.argb(118, 0, 0, 0)
            }
            canvas.drawRoundRect(pill, pillH / 2f, pillH / 2f, pillPaint)
            val fm = textPaint.fontMetrics
            val baseline = pill.centerY() - (fm.ascent + fm.descent) / 2f
            canvas.drawText(text, pill.left + padH, baseline, textPaint)
        }
    }
    return out
}

/** 内置壳图（透明手机窗口的 PNG）：截图铺满屏幕窗口，用壳的屏幕遮罩裁切，再盖壳。 */
private fun renderWithShell(
    source: Bitmap,
    params: FrameParams,
    watermarkText: String,
    shell: Bitmap,
): Bitmap {
    val w = shell.width
    val h = shell.height
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)

    val innerRect = RectF(
        SHELL_INNER_LEFT * w / 1701f,
        SHELL_INNER_TOP * h / 2892f,
        SHELL_INNER_RIGHT * w / 1701f,
        SHELL_INNER_BOTTOM * h / 2892f,
    )

    // 截图按 cover 铺满屏幕窗口矩形（含挖孔后面）
    val scale = max(innerRect.width() / source.width, innerRect.height() / source.height)
    val dw = source.width * scale
    val dh = source.height * scale
    val dx = innerRect.centerX() - dw / 2f
    val dy = innerRect.centerY() - dh / 2f
    canvas.drawBitmap(
        source,
        null,
        RectF(dx, dy, dx + dw, dy + dh),
        Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG),
    )

    // 用壳的屏幕遮罩把截图控制在壳范围内：圆角外、边框、挖孔、壳外背景处的截图全部清除
    val mask = buildScreenMask(shell)
    val outPixels = IntArray(w * h)
    out.getPixels(outPixels, 0, w, 0, 0, w, h)
    val maskPixels = IntArray(w * h)
    mask.getPixels(maskPixels, 0, w, 0, 0, w, h)
    for (i in outPixels.indices) {
        val ma = Color.alpha(maskPixels[i])
        if (ma < 255) {
            outPixels[i] = (outPixels[i] and 0x00FFFFFF) or (ma shl 24)
        }
    }
    out.setPixels(outPixels, 0, w, 0, 0, w, h)

    // 壳图盖在最上层：边框、挖孔、圆角由壳自身像素决定
    canvas.drawBitmap(shell, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
    return out
}

/**
 * 从壳图生成屏幕遮罩（黑白蒙版）：
 * 白色 = 屏幕区域（保留截图），黑色 = 边框、挖孔、壳外背景（清除截图）。
 * 屏幕区域是被不透明边框包围的透明区域，与外部背景不连通；
 * 从图片四边做洪水填充，标记所有与外部连通的透明像素，
 * 其余像素（被边框围住的透明区域）即为屏幕区域。不依赖任何手工测量。
 */
private fun buildScreenMask(shell: Bitmap): Bitmap {
    val w = shell.width
    val h = shell.height
    val n = w * h
    val pixels = IntArray(n)
    shell.getPixels(pixels, 0, w, 0, 0, w, h)
    val visited = BooleanArray(n)
    val queue = ArrayDeque<Int>()

    // 四边种子：所有边缘透明像素都是外部背景
    for (x in 0 until w) {
        if (Color.alpha(pixels[x]) < 128 && !visited[x]) { visited[x] = true; queue.addLast(x) }
        val ri = (h - 1) * w + x
        if (Color.alpha(pixels[ri]) < 128 && !visited[ri]) { visited[ri] = true; queue.addLast(ri) }
    }
    for (y in 0 until h) {
        val li = y * w
        if (Color.alpha(pixels[li]) < 128 && !visited[li]) { visited[li] = true; queue.addLast(li) }
        val ri = y * w + (w - 1)
        if (Color.alpha(pixels[ri]) < 128 && !visited[ri]) { visited[ri] = true; queue.addLast(ri) }
    }

    // 洪水填充：沿透明像素扩散，标记所有与外部连通的透明像素
    while (queue.isNotEmpty()) {
        val idx = queue.removeLast()
        val x = idx % w
        val y = idx / w
        if (x > 0) {
            val ni = idx - 1
            if (!visited[ni] && Color.alpha(pixels[ni]) < 128) { visited[ni] = true; queue.addLast(ni) }
        }
        if (x < w - 1) {
            val ni = idx + 1
            if (!visited[ni] && Color.alpha(pixels[ni]) < 128) { visited[ni] = true; queue.addLast(ni) }
        }
        if (y > 0) {
            val ni = idx - w
            if (!visited[ni] && Color.alpha(pixels[ni]) < 128) { visited[ni] = true; queue.addLast(ni) }
        }
        if (y < h - 1) {
            val ni = idx + w
            if (!visited[ni] && Color.alpha(pixels[ni]) < 128) { visited[ni] = true; queue.addLast(ni) }
        }
    }

    // 生成遮罩：外部连通透明区域、以及不透明像素（边框/挖孔）为黑色；其余为白色
    val maskPixels = IntArray(n)
    for (i in 0 until n) {
        maskPixels[i] = if (visited[i] || Color.alpha(pixels[i]) >= 128) 0 else -1
    }
    val mask = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    mask.setPixels(maskPixels, 0, w, 0, 0, w, h)
    return mask
}

private fun drawCover(canvas: Canvas, source: Bitmap, dstW: Int, dstH: Int) {
    val scale = max(dstW / source.width.toFloat(), dstH / source.height.toFloat())
    val dw = source.width * scale
    val dh = source.height * scale
    val dx = (dstW - dw) / 2f
    val dy = (dstH - dh) / 2f
    canvas.drawBitmap(
        source,
        null,
        RectF(dx, dy, dx + dw, dy + dh),
        Paint(Paint.FILTER_BITMAP_FLAG),
    )
}

/** 从图片平均色推出两个低饱和背景色，给渐变背景用。 */
private fun accentPair(source: Bitmap): Pair<Int, Int> {
    val small = Bitmap.createScaledBitmap(source, 16, 16, true)
    val pixels = IntArray(16 * 16)
    small.getPixels(pixels, 0, 16, 0, 0, 16, 16)
    var r = 0f
    var g = 0f
    var b = 0f
    for (px in pixels) {
        r += (px shr 16) and 0xFF
        g += (px shr 8) and 0xFF
        b += px and 0xFF
    }
    val n = pixels.size.toFloat()
    val hsv = FloatArray(3)
    android.graphics.Color.RGBToHSV(
        (r / n).roundToInt().coerceIn(0, 255),
        (g / n).roundToInt().coerceIn(0, 255),
        (b / n).roundToInt().coerceIn(0, 255),
        hsv,
    )
    val hue = hsv[0]
    val sat = max(hsv[1], 0.32f)
    val value = hsv[2].coerceIn(0.42f, 0.72f)
    val c1 = android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value))
    val c2 = android.graphics.Color.HSVToColor(floatArrayOf((hue + 42f) % 360f, sat * 0.9f, (value - 0.18f).coerceAtLeast(0.22f)))
    return c1 to c2
}
