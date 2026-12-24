package com.bacosta.d.box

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import io.github.prism.ui.PrismListFooter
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
    val stops = gradientStops(palette)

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
                val out = withContext(Dispatchers.Default) { renderGradient(w, h, stops, style) }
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
                                Icon(
                                    Icons.Rounded.AddPhotoAlternate,
                                    contentDescription = null,
                                    tint = colors.onSurfaceVariant,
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
                            .background(gradientBrush(stops, style))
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
                PrismListFooter(
                    "图片取色的色卡由 AndroidX Palette 在本地提取，取色直接读像素；颜色选择器移植自 mochi-compose 的 iOS 颜色选择面板。" +
                        "全部在本地处理，不上传图片。渐变壁纸存到统一输出路径的 palette 目录并通知相册。",
                )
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

/** 颜色选择模式下由当前颜色生成一组深浅色卡：同色相近邻 + 灰度递进，供主色卡与渐变壁纸使用。 */
private fun colorModePalette(argb: Int): List<Int> {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV((argb and 0xFFFFFF) or 0xFF000000.toInt(), hsv)
    val h = hsv[0]
    val s = hsv[1]
    val v = hsv[2]
    val shifts = listOf(
        floatArrayOf(h, s, (v * 0.55f).coerceAtLeast(0.08f)),
        floatArrayOf((h + 18f) % 360f, (s * 0.92f).coerceAtLeast(0.10f), (v * 1.0f + 0.12f).coerceAtMost(0.96f)),
        floatArrayOf((h + 340f) % 360f, (s * 0.85f).coerceAtLeast(0.08f), (v * 0.85f).coerceAtLeast(0.12f)),
        floatArrayOf((h + 200f) % 360f, (s * 0.55f).coerceAtLeast(0.06f), (v * 0.70f + 0.10f).coerceAtMost(0.95f)),
        floatArrayOf(h, (s * 0.30f).coerceAtLeast(0.04f), (v * 0.35f).coerceAtLeast(0.10f)),
    )
    val out = ArrayList<Int>(6)
    out += argb
    for (shift in shifts) {
        val color = android.graphics.Color.HSVToColor(
            floatArrayOf(shift[0], shift[1].coerceIn(0f, 1f), shift[2].coerceIn(0f, 1f)),
        ) or (0xFF000000.toInt())
        if (out.none { it == color }) out += color
    }
    return out.take(6)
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

private fun gradientBrush(stops: List<Int>, style: GradientStyle): Brush {
    if (stops.isEmpty()) {
        return Brush.verticalGradient(listOf(Color(0xFF4A6CFF), Color(0xFF9B5CFF)))
    }
    val colors = stops.map { Color(it) }
    return when (style) {
        GradientStyle.Vertical -> Brush.verticalGradient(colors)
        GradientStyle.Diagonal -> Brush.linearGradient(colors)
        GradientStyle.Radial -> Brush.radialGradient(colors)
    }
}

private fun renderGradient(width: Int, height: Int, stops: List<Int>, style: GradientStyle): Bitmap {
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.shader = when (style) {
        GradientStyle.Vertical -> LinearGradient(
            0f, 0f, 0f, height.toFloat(), stops.toIntArray(), null, Shader.TileMode.CLAMP,
        )
        GradientStyle.Diagonal -> LinearGradient(
            0f, 0f, width.toFloat(), height.toFloat(), stops.toIntArray(), null, Shader.TileMode.CLAMP,
        )
        GradientStyle.Radial -> RadialGradient(
            width / 2f, height / 2f, max(width, height) * 0.62f, stops.toIntArray(), null,
            Shader.TileMode.CLAMP,
        )
    }
    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    return out
}
