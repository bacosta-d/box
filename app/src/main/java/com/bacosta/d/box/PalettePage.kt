package com.bacosta.d.box

import ui.feice.mochi.icons.MochiLucideIcon

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import ui.feice.mochi.basic.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.palette.graphics.Palette
import com.bacosta.d.box.ui.NumberStepperFloat
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismButtonRow
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismColorPicker
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class GradientStyle(val label: String) {
    Vertical("竖向"),
    Diagonal("斜向"),
    Radial("径向"),
}

@Composable
fun PalettePage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    val prefs = remember { BoxPrefs(context) }
    val density = LocalDensity.current

    var mode by rememberSaveable { mutableIntStateOf(0) }
    var colorArg by rememberSaveable { mutableIntStateOf(0xFF4A6CFF.toInt()) }
    var image by remember { mutableStateOf<Bitmap?>(null) }
    var imagePalette by remember { mutableStateOf<List<Int>>(emptyList()) }
    var picked by remember { mutableStateOf<Int?>(null) }
    var pickPixel by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var style by remember { mutableStateOf(GradientStyle.Vertical) }
    var exporting by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val decoded = withContext(Dispatchers.IO) { decodeOrientedBitmap(context, uri, maxDim = 1600) }
            if (decoded == null) {
                toast(context, "读取图片失败")
                return@launch
            }
            image = decoded
            picked = null
            pickPixel = null
            imagePalette = withContext(Dispatchers.Default) { extractPalette(decoded) }
        }
    }

    fun sampleAt(pos: androidx.compose.ui.geometry.Offset) {
        val bmp = image ?: return
        val viewW = boxSize.width.toFloat()
        val viewH = boxSize.height.toFloat()
        if (viewW <= 0f || viewH <= 0f) return
        val scale = min(viewW / bmp.width, viewH / bmp.height)
        val dispW = bmp.width * scale
        val dispH = bmp.height * scale
        val left = (viewW - dispW) / 2f
        val top = (viewH - dispH) / 2f
        if (pos.x < left || pos.x > left + dispW || pos.y < top || pos.y > top + dispH) return
        val px = ((pos.x - left) / dispW * bmp.width).toInt().coerceIn(0, bmp.width - 1)
        val py = ((pos.y - top) / dispH * bmp.height).toInt().coerceIn(0, bmp.height - 1)
        val pixel = bmp.getPixel(px, py)
        picked = (pixel and 0xFFFFFF) or 0xFF000000.toInt()
        pickPixel = px to py
    }

    val colorMode = mode == 1
    val palette = if (colorMode) remember(colorArg) { colorModePalette(colorArg) } else imagePalette
    val shownPicked = if (colorMode) colorArg else picked
    val stops = remember(palette) { gradientStops(palette) }
    val smoothStops = remember(stops, style) { smoothGradientStops(stops, style) }

    fun exportGradient() {
        if (stops.isEmpty()) {
            toast(context, if (colorMode) "先选择一个颜色" else "先选一张图片取色")
            return
        }
        if (exporting) return
        exporting = true
        scope.launch {
            val result = runCatching {
                val dm = context.resources.displayMetrics
                val w = 1080
                val h = (1080f * dm.heightPixels / max(1, dm.widthPixels)).roundToInt().coerceIn(1600, 3200)
                val out = withContext(Dispatchers.Default) { renderGradient(w, h, smoothGradientStops(stops, style), style) }
                withContext(Dispatchers.IO) {
                    saveBitmapImage(context, out, prefs.outputSub("palette"), "gradient")
                }
            }
            exporting = false
            val path = result.getOrNull()
            if (path != null) toast(context, "已保存：$path")
            else toast(context, "导出失败：${result.exceptionOrNull()?.message ?: "未知错误"}")
        }
    }

    PrismScaffold(
        title = "配色取色",
        subtitle = "图片取色、颜色选择、主色卡与渐变壁纸",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxHelpButton(
                ToolHelp(
                    title = "配色取色",
                    sections = listOf(
                        helpText(
                            "全部在本地处理，不上传图片。" +
                                "渐变壁纸存到统一输出路径的 palette 目录并通知相册。",
                        ),
                    ),
                ),
            )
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
                PrismSegmentedControl(
                    options = listOf("图片取色", "颜色选择"),
                    selected = if (colorMode) 1 else 0,
                    onSelect = { mode = it },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }

            if (colorMode) {
                item {
                    PrismCard(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        padding = PaddingValues(12.dp),
                    ) {
                        PrismColorPicker(
                            color = Color(colorArg),
                            onColorChange = { next ->
                                colorArg = next.toArgb()
                                picked = colorArg
                                pickPixel = null
                            },
                        )
                    }
                }

                item {
                    PrismButtonRow(Modifier.padding(vertical = 6.dp)) {
                        PrismButton(
                            text = "导出渐变壁纸",
                            onClick = { exportGradient() },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            } else {
            item {
                PrismCard(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    padding = PaddingValues(12.dp),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(340.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .onSizeChanged { boxSize = it },
                        contentAlignment = Alignment.Center,
                    ) {
                        val bmp = image
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "取色图片",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .pointerInput(bmp) {
                                        detectTapGestures { sampleAt(it) }
                                    }
                                    .pointerInput(bmp) {
                                        detectDragGestures(
                                            onDragStart = { sampleAt(it) },
                                            onDrag = { change, _ ->
                                                sampleAt(change.position)
                                                change.consume()
                                            },
                                        )
                                    },
                            )
                            val px = pickPixel
                            val color = picked
                            if (px != null && color != null) {
                                val viewW = boxSize.width.toFloat()
                                val viewH = boxSize.height.toFloat()
                                val scale = if (viewW > 0f && viewH > 0f) {
                                    min(viewW / bmp.width, viewH / bmp.height)
                                } else 0f
                                if (scale > 0f) {
                                    val dispW = bmp.width * scale
                                    val dispH = bmp.height * scale
                                    val left = (viewW - dispW) / 2f
                                    val top = (viewH - dispH) / 2f
                                    val markerX = left + (px.first + 0.5f) * scale
                                    val markerY = top + (px.second + 0.5f) * scale
                                    val halfPx = with(density) { 16.dp.toPx() }
                                    Box(
                                        Modifier
                                            .offset {
                                                IntOffset(
                                                    (markerX - halfPx).roundToInt(),
                                                    (markerY - halfPx).roundToInt(),
                                                )
                                            }
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .background(Color(color))
                                            .border(2.dp, Color.White, CircleShape)
                                            .border(1.dp, Color.Black.copy(alpha = 0.35f), CircleShape),
                                    )
                                }
                            }
                            Box(
                                Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(10.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(Color.Black.copy(alpha = 0.45f))
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            ) {
                                Text(
                                    "点击或拖动图片取色",
                                    style = PrismType.Caption1,
                                    color = Color.White,
                                )
                            }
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
                                    "选一张图片，提取主色并生成渐变",
                                    style = PrismType.Subheadline,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            item {
                PrismButtonRow(Modifier.padding(vertical = 6.dp)) {
                    if (image == null) {
                        PrismButton(
                            text = "选择图片",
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
                            text = "导出渐变壁纸",
                            onClick = { exportGradient() },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            }

            val pickedColor = shownPicked
            if (pickedColor != null) {
                item {
                    PrismCard(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(52.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(pickedColor))
                                    .border(
                                        1.dp,
                                        colors.onSurface.copy(alpha = 0.14f),
                                        RoundedCornerShape(14.dp),
                                    ),
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = hexColor(pickedColor),
                                    style = PrismType.Headline,
                                    color = colors.onSurface,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = rgbText(pickedColor) + " · " + hsvText(pickedColor),
                                    style = PrismType.Footnote,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            PrismChip(
                                text = "复制",
                                selected = false,
                                onClick = {
                                    copyText(context, hexColor(pickedColor), "色值 " + hexColor(pickedColor))
                                },
                            )
                        }
                    }
                }
            }

            item {
                PrismSectionHeader("主色卡", first = pickedColor == null)
                if (palette.isEmpty()) {
                    PrismCard(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        padding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
                    ) {
                        Text(
                            text = if (colorMode) "选择一个颜色后，这里列出由它生成的深浅色卡，点任意一行复制色值。"
                            else "选择图片后，这里按占比列出主色，点任意一行复制色值。",
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                        )
                    }
                } else {
                    PrismListGroup {
                        palette.forEachIndexed { index, argb ->
                            PrismListRow(
                                title = hexColor(argb),
                                subtitle = rgbText(argb) + " · " + hsvText(argb),
                                leading = {
                                    Box(
                                        Modifier
                                            .size(26.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color(argb))
                                            .border(
                                                1.dp,
                                                colors.onSurface.copy(alpha = 0.14f),
                                                RoundedCornerShape(8.dp),
                                            ),
                                    )
                                },
                                showDivider = index != palette.lastIndex,
                                onClick = {
                                    picked = argb
                                    pickPixel = null
                                    copyText(context, hexColor(argb), "色值 " + hexColor(argb))
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    io.github.prism.ui.PrismChipRow {
                        PrismChip(
                            text = "复制全部色值",
                            selected = false,
                            onClick = {
                                copyText(
                                    context,
                                    palette.joinToString("\n") { hexColor(it) },
                                    "全部色值",
                                )
                            },
                        )
                    }
                }
            }

            item {
                PrismSectionHeader("渐变壁纸")
                PrismCard(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(170.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .drawBehind { drawGradient(smoothStops, style) }
                            .border(
                                1.dp,
                                colors.onSurface.copy(alpha = 0.10f),
                                RoundedCornerShape(16.dp),
                            ),
                    )
                    Spacer(Modifier.height(12.dp))
                    PrismSegmentedControl(
                        options = GradientStyle.entries.map { it.label },
                        selected = style.ordinal,
                        onSelect = { idx ->
                            style = GradientStyle.entries.getOrNull(idx) ?: GradientStyle.Vertical
                        },
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = if (stops.isEmpty()) {
                            if (colorMode) "先选择一个颜色，生成渐变预览。" else "先选一张图片，提取主色后生成渐变预览。"
                        } else {
                            "取主色前 ${stops.size} 个颜色，导出 ${1080}×${(1080f * context.resources.displayMetrics.heightPixels / max(1, context.resources.displayMetrics.widthPixels)).roundToInt().coerceIn(1600, 3200)} PNG。"
                        },
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                    )
                }
            }

            item {
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

private fun hexColor(argb: Int): String {
    val alpha = (argb ushr 24) and 0xFF
    return if (alpha == 0xFF) String.format(Locale.US, "#%06X", argb and 0xFFFFFF)
    else String.format(Locale.US, "#%06X%02X", argb and 0xFFFFFF, alpha)
}

/** 颜色选择模式下由当前颜色生成一组同色系、明度递进的色卡：从亮到暗，过渡自然。 */
private fun colorModePalette(argb: Int): List<Int> {
    val opaque = (argb and 0xFFFFFF) or 0xFF000000.toInt()
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(opaque, hsv)
    val h = hsv[0]
    val s = hsv[1]
    val v = hsv[2]
    val levels = listOf(
        floatArrayOf((s * 0.72f).coerceAtLeast(0.06f), (v * 0.55f + 0.42f).coerceIn(0.30f, 0.96f)),
        floatArrayOf(s.coerceAtLeast(0.08f), v.coerceIn(0.15f, 1f)),
        floatArrayOf((s * 0.96f).coerceAtLeast(0.08f), (v * 0.80f).coerceAtLeast(0.12f)),
        floatArrayOf((s * 0.85f).coerceAtLeast(0.06f), (v * 0.58f).coerceAtLeast(0.10f)),
        floatArrayOf((s * 0.70f).coerceAtLeast(0.05f), (v * 0.38f).coerceAtLeast(0.08f)),
        floatArrayOf((s * 0.55f).coerceAtLeast(0.04f), (v * 0.22f).coerceAtLeast(0.06f)),
    )
    val out = ArrayList<Int>(6)
    for ((sat, value) in levels) {
        val color = android.graphics.Color.HSVToColor(floatArrayOf(h, sat, value)) or 0xFF000000.toInt()
        if (out.none { it == color }) out += color
    }
    return out
}

/** 平滑后渐变的色标数量；径向渐变跨度大，需要足够密的色标才不会出现同心色带。 */
private const val SMOOTH_STOP_COUNT = 129

/**
 * 让渐变过渡更平滑：按原始色标分段，在 CIE Lab 感知空间重采样成等距的密集色标。
 * Android 渐变按 RGB 线性插值，3-4 个原始色标直接过渡会发灰、出现色带，
 * 径向渐变尤其明显；重采样后每段都是感知均匀的过渡。
 *
 * 径向渐变还会把色标按 Lab 明度单调排序（方向跟随主色明暗），避免中心到边缘
 * 出现忽明忽暗的同心圆环。
 */
private fun smoothGradientStops(stops: List<Int>, style: GradientStyle): List<Int> {
    if (stops.size < 2) return stops
    val source = if (style == GradientStyle.Radial) {
        val sorted = stops.sortedBy { rgbToLab(it).first }
        val dominantLight = rgbToLab(stops[0]).first
        if (dominantLight >= 50.0) sorted.reversed() else sorted
    } else {
        stops
    }
    val labs = source.map { rgbToLab(it) }
    val n = labs.size
    // 每个通道分别做单调三次 Hermite 插值（Fritsch-Carlson）：过原始色标、一阶导数连续且不过冲，
    // 这样色标交界处不会出现径向渐变可见的同心圆环，也不会因样条过冲而泛白或发黑。
    fun channel(selector: (Triple<Double, Double, Double>) -> Double): DoubleArray {
        val y = DoubleArray(n) { selector(labs[it]) }
        val delta = DoubleArray(n - 1) { y[it + 1] - y[it] }
        val slope = DoubleArray(n)
        slope[0] = delta[0]
        slope[n - 1] = delta[n - 2]
        for (i in 1 until n - 1) {
            if (delta[i - 1] * delta[i] <= 0.0) {
                slope[i] = 0.0
            } else {
                val h0 = 1.0
                val w1 = 2.0 * h0 + 1.0
                val w2 = h0 + 2.0
                slope[i] = (w1 + w2) / (w1 / delta[i - 1] + w2 / delta[i])
            }
        }
        return slope
    }
    val slopeL = channel { it.first }
    val slopeA = channel { it.second }
    val slopeB = channel { it.third }
    val segments = n - 1
    val out = ArrayList<Int>(SMOOTH_STOP_COUNT)
    for (i in 0 until SMOOTH_STOP_COUNT) {
        val t = i / (SMOOTH_STOP_COUNT - 1f)
        val pos = t * segments
        val idx = pos.toInt().coerceAtMost(segments - 1)
        val u = (pos - idx).toDouble()
        val u2 = u * u
        val u3 = u2 * u
        val h00 = 2 * u3 - 3 * u2 + 1
        val h10 = u3 - 2 * u2 + u
        val h01 = -2 * u3 + 3 * u2
        val h11 = u3 - u2
        fun value(y0: Double, y1: Double, m0: Double, m1: Double): Double =
            h00 * y0 + h10 * m0 + h01 * y1 + h11 * m1
        val l0 = labs[idx].first
        val l1 = labs[idx + 1].first
        val a0 = labs[idx].second
        val a1 = labs[idx + 1].second
        val b0 = labs[idx].third
        val b1 = labs[idx + 1].third
        out += labToArgb(
            value(l0, l1, slopeL[idx], slopeL[idx + 1]),
            value(a0, a1, slopeA[idx], slopeA[idx + 1]),
            value(b0, b1, slopeB[idx], slopeB[idx + 1]),
        )
    }
    return out
}

private fun rgbToLab(argb: Int): Triple<Double, Double, Double> {
    fun toLinear(c: Float): Double {
        val d = c.toDouble()
        return if (d <= 0.04045) d / 12.92 else Math.pow((d + 0.055) / 1.055, 2.4)
    }
    val r = toLinear(((argb shr 16) and 0xFF) / 255f)
    val g = toLinear(((argb shr 8) and 0xFF) / 255f)
    val b = toLinear((argb and 0xFF) / 255f)
    val x = (0.4124564 * r + 0.3575761 * g + 0.1804375 * b) / 0.95047
    val y = 0.2126729 * r + 0.7151522 * g + 0.0721750 * b
    val z = (0.0193339 * r + 0.1191920 * g + 0.9503041 * b) / 1.08883
    fun f(v: Double): Double = if (v > 0.008856) Math.cbrt(v) else (7.787 * v + 16.0 / 116.0)
    val fx = f(x)
    val fy = f(y)
    val fz = f(z)
    return Triple(116.0 * fy - 16.0, 500.0 * (fx - fy), 200.0 * (fy - fz))
}

private fun labToArgb(l: Double, a: Double, b: Double): Int {
    val fy = (l + 16.0) / 116.0
    val fx = a / 500.0 + fy
    val fz = fy - b / 200.0
    fun inv(v: Double): Double = if (v * v * v > 0.008856) v * v * v else (v - 16.0 / 116.0) / 7.787
    val x = 0.95047 * inv(fx)
    val y = inv(fy)
    val z = 1.08883 * inv(fz)
    val lr = 3.2404542 * x - 1.5371385 * y - 0.4985314 * z
    val lg = -0.9692660 * x + 1.8760108 * y + 0.0415560 * z
    val lb = 0.0556434 * x - 0.2040259 * y + 1.0572252 * z
    fun toSrgb(c: Double): Int {
        val d = c.coerceIn(0.0, 1.0)
        val s = if (d <= 0.0031308) d * 12.92 else 1.055 * Math.pow(d, 1.0 / 2.4) - 0.055
        return (s.coerceIn(0.0, 1.0) * 255.0 + 0.5).toInt().coerceIn(0, 255)
    }
    return (0xFF shl 24) or (toSrgb(lr) shl 16) or (toSrgb(lg) shl 8) or toSrgb(lb)
}

private fun rgbText(argb: Int): String {
    val r = (argb shr 16) and 0xFF
    val g = (argb shr 8) and 0xFF
    val b = argb and 0xFF
    return "RGB($r, $g, $b)"
}

private fun hsvText(argb: Int): String {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV((argb and 0xFFFFFF) or 0xFF000000.toInt(), hsv)
    return String.format(
        Locale.US,
        "H%d° S%d%% V%d%%",
        hsv[0].roundToInt(),
        (hsv[1] * 100).roundToInt(),
        (hsv[2] * 100).roundToInt(),
    )
}

private fun extractPalette(bitmap: Bitmap): List<Int> {
    val result = mutableListOf<Int>()
    runCatching {
        val generated = Palette.from(bitmap).maximumColorCount(24).generate()
        generated.swatches
            .sortedByDescending { it.population }
            .forEach { swatch ->
                val argb = (swatch.rgb and 0xFFFFFF) or 0xFF000000.toInt()
                if (result.none { similarColor(it, argb) }) result += argb
            }
    }
    if (result.isEmpty()) {
        val avg = averageColor(bitmap)
        result += avg
    }
    return result.take(8)
}

private fun similarColor(a: Int, b: Int): Boolean {
    val dr = ((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)
    val dg = ((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)
    val db = (a and 0xFF) - (b and 0xFF)
    return dr * dr + dg * dg + db * db < 18 * 18
}

private fun averageColor(bitmap: Bitmap): Int {
    val small = Bitmap.createScaledBitmap(bitmap, 16, 16, true)
    val pixels = IntArray(16 * 16)
    small.getPixels(pixels, 0, 16, 0, 0, 16, 16)
    var r = 0
    var g = 0
    var b = 0
    for (px in pixels) {
        r += (px shr 16) and 0xFF
        g += (px shr 8) and 0xFF
        b += px and 0xFF
    }
    val n = pixels.size
    return (0xFF shl 24) or ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
}

/** 渐变用的颜色列表：至少 2 个，最多 4 个。 */
private fun gradientStops(palette: List<Int>): List<Int> {
    if (palette.isEmpty()) return emptyList()
    val base = palette.take(4).toMutableList()
    if (base.size == 1) {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(base[0], hsv)
        base += android.graphics.Color.HSVToColor(
            floatArrayOf((hsv[0] + 36f) % 360f, (hsv[1] * 0.9f).coerceAtLeast(0.25f), (hsv[2] - 0.22f).coerceAtLeast(0.18f)),
        )
        base += android.graphics.Color.HSVToColor(
            floatArrayOf((hsv[0] + 300f) % 360f, (hsv[1] * 0.8f).coerceAtLeast(0.20f), (hsv[2] + 0.12f).coerceAtMost(0.9f)),
        )
    }
    return base
}

/** 径向渐变半径取到最远角，边缘不会出现末端颜色被 CLAMP 截平形成的圆环。 */
private fun radialRadius(width: Float, height: Float): Float =
    kotlin.math.hypot(width / 2.0, height / 2.0).toFloat().coerceAtLeast(1f)

/** 预览与导出使用同一套渐变几何，并开启 Android 抖动，避免 8 位色深出现色带。 */
private fun DrawScope.drawGradient(stops: List<Int>, style: GradientStyle) {
    val colors = if (stops.isEmpty()) {
        listOf(Color(0xFF4A6CFF), Color(0xFF9B5CFF))
    } else {
        stops.map { Color(it) }
    }
    val stopsArray = colors.map { it.toArgb() }.toIntArray()
    val w = size.width
    val h = size.height
    val shader = when (style) {
        GradientStyle.Vertical -> LinearGradient(
            0f, 0f, 0f, h, stopsArray, null, Shader.TileMode.CLAMP,
        )
        GradientStyle.Diagonal -> LinearGradient(
            0f, 0f, w, h, stopsArray, null, Shader.TileMode.CLAMP,
        )
        GradientStyle.Radial -> RadialGradient(
            w / 2f, h / 2f, radialRadius(w, h), stopsArray, null,
            Shader.TileMode.CLAMP,
        )
    }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isDither = true
        this.shader = shader
    }
    drawIntoCanvas { canvas -> canvas.nativeCanvas.drawRect(0f, 0f, w, h, paint) }
}

private fun renderGradient(width: Int, height: Int, stops: List<Int>, style: GradientStyle): Bitmap {
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isDither = true }
    paint.shader = when (style) {
        GradientStyle.Vertical -> LinearGradient(
            0f, 0f, 0f, height.toFloat(), stops.toIntArray(), null, Shader.TileMode.CLAMP,
        )
        GradientStyle.Diagonal -> LinearGradient(
            0f, 0f, width.toFloat(), height.toFloat(), stops.toIntArray(), null, Shader.TileMode.CLAMP,
        )
        GradientStyle.Radial -> RadialGradient(
            width / 2f, height / 2f, radialRadius(width.toFloat(), height.toFloat()), stops.toIntArray(), null,
            Shader.TileMode.CLAMP,
        )
    }
    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    return out
}
