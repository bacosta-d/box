package com.bacosta.d.box

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix as ComposeColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismButton
import com.bacosta.d.box.ui.NumberStepperFloat
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismGlyphs
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 玻璃 Dock 工具：渲染参数移植自 bjbjshao/RedmiK80Ultra-wallpaper-dock
 * （模糊 + 饱和度/亮度 + 竖直白色蒙版 + 内描边 + 顶部高光 + 投影）。
 *
 * 预览按壁纸原比例缩小；导出按壁纸原始分辨率离屏重绘，不截取预览。
 */
private data class DockParams(
    val blur: Float = 10f,
    val veilTop: Float = 0.035f,
    val veilBot: Float = 0.020f,
    val darken: Float = 0.98f,
    val sat: Float = 1.24f,
    val rim: Float = 0.18f,
    val spec: Float = 0.30f,
    val radius: Float = 104f,
    val height: Float = 274f,
    val margin: Float = 44f,
    val bottom: Float = 118f,
    val shadow: Float = 0.45f,
)

@Composable
fun GlassDockPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var params by remember { mutableStateOf(DockParams()) }
    var wallpaper by remember { mutableStateOf<Bitmap?>(null) }
    var exporting by remember { mutableStateOf(false) }

    val previewBitmap = remember(wallpaper) { wallpaper?.asImageBitmap() }
    val ratio = remember(wallpaper) {
        wallpaper?.let { it.width.toFloat() / it.height.toFloat() } ?: (1280f / 2772f)
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) { decodeWallpaper(context, uri) }
                if (bmp != null) wallpaper = bmp else toast(context, "读取壁纸失败")
            }
        }
    }

    fun export() {
        val source = wallpaper
        if (source == null) {
            toast(context, "先选一张壁纸")
            return
        }
        if (exporting) return
        exporting = true
        scope.launch {
            val result = runCatching {
                val out = withContext(Dispatchers.Default) { renderGlassDock(source, params) }
                withContext(Dispatchers.IO) {
                    savePng(context, out, BoxPrefs(context).outputSub("glassdock"))
                }
            }
            exporting = false
            val name = result.getOrNull()
            if (name != null) {
                toast(context, "已保存：$name")
            } else {
                toast(context, "导出失败：" + (result.exceptionOrNull()?.message ?: "未知错误"))
            }
        }
    }

    PrismScaffold(
        title = "玻璃 Dock",
        subtitle = "原尺寸导出 · 实时预览",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            PrismBarButton(onClick = { export() }) {
                Icon(
                    Icons.Rounded.Download,
                    contentDescription = "导出",
                    tint = colors.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = padding.calculateTopPadding(), bottom = 48.dp),
        ) {
            PrismCard(
                modifier = Modifier.padding(horizontal = WallpaperPreview.horizontalInset),
                padding = PaddingValues(vertical = 12.dp),
                radius = PrismCorners.md,
            ) {
                Box(
                    Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    DockPreview(
                        params = params,
                        wallpaper = previewBitmap,
                        modifier = Modifier.previewShape(
                            ratio = ratio,
                            availableWidth = with(LocalDensity.current) {
                                LocalWindowInfo.current.containerSize.width.toDp()
                            } - WallpaperPreview.horizontalInset * 4,
                        ),
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PrismButton(
                    text = if (wallpaper == null) "选择壁纸" else "换张壁纸",
                    onClick = { pick.launch("image/*") },
                    modifier = Modifier.weight(1f),
                    leading = {
                        Icon(
                            Icons.Rounded.Wallpaper,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                )
                PrismTonalButton(
                    text = "恢复默认",
                    onClick = { params = DockParams() },
                    modifier = Modifier.weight(1f),
                )
            }

            PrismSectionHeader("玻璃")
            PrismCard(
                modifier = Modifier.padding(horizontal = 16.dp),
                padding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
            ) {
                ParamSlider(
                    label = "模糊",
                    value = params.blur,
                    range = 0f..60f,
                    valueText = "${params.blur.roundToInt()}",
                    step = 1f,
                ) { params = params.copy(blur = it) }
                ParamSlider(
                    label = "白色浓度（上）",
                    value = params.veilTop,
                    range = 0f..0.4f,
                    valueText = "${(params.veilTop * 100).toInt()}%",
                    step = 0.01f,
                    percent = true,
                ) { params = params.copy(veilTop = it) }
                ParamSlider(
                    label = "白色浓度（下）",
                    value = params.veilBot,
                    range = 0f..0.4f,
                    valueText = "${(params.veilBot * 100).toInt()}%",
                    step = 0.01f,
                    percent = true,
                ) { params = params.copy(veilBot = it) }
                ParamSlider(
                    label = "明暗",
                    value = params.darken,
                    range = 0.4f..1.3f,
                    valueText = String.format(java.util.Locale.US, "%.2f", params.darken),
                    step = 0.05f,
                    decimals = 2,
                ) { params = params.copy(darken = it) }
                ParamSlider(
                    label = "色彩饱和",
                    value = params.sat,
                    range = 0.5f..2f,
                    valueText = String.format(java.util.Locale.US, "%.2f", params.sat),
                    step = 0.05f,
                    decimals = 2,
                ) { params = params.copy(sat = it) }
                ParamSlider(
                    label = "内描边",
                    value = params.rim,
                    range = 0f..1f,
                    valueText = "${(params.rim * 100).roundToInt()}%",
                    step = 0.01f,
                    percent = true,
                ) { params = params.copy(rim = it) }
                ParamSlider(
                    label = "顶部高光",
                    value = params.spec,
                    range = 0f..1f,
                    valueText = "${(params.spec * 100).roundToInt()}%",
                    step = 0.01f,
                    percent = true,
                ) { params = params.copy(spec = it) }
            }

            PrismSectionHeader("形状")
            PrismCard(
                modifier = Modifier.padding(horizontal = 16.dp),
                padding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
            ) {
                ParamSlider(
                    label = "圆角",
                    value = params.radius,
                    range = 0f..200f,
                    valueText = "${params.radius.roundToInt()}",
                    step = 1f,
                ) { params = params.copy(radius = it) }
                ParamSlider(
                    label = "高度",
                    value = params.height,
                    range = 120f..500f,
                    valueText = "${params.height.roundToInt()}",
                    step = 1f,
                ) { params = params.copy(height = it) }
                ParamSlider(
                    label = "左右边距",
                    value = params.margin,
                    range = 0f..200f,
                    valueText = "${params.margin.roundToInt()}",
                    step = 1f,
                ) { params = params.copy(margin = it) }
                ParamSlider(
                    label = "离底边",
                    value = params.bottom,
                    range = 0f..300f,
                    valueText = "${params.bottom.roundToInt()}",
                    step = 1f,
                ) { params = params.copy(bottom = it) }
                ParamSlider(
                    label = "投影强度",
                    value = params.shadow,
                    range = 0f..1f,
                    valueText = "${(params.shadow * 100).roundToInt()}%",
                    step = 0.01f,
                    percent = true,
                ) { params = params.copy(shadow = it) }
            }

            PrismListFooter(
                "参数来自 bjbjshao/RedmiK80Ultra-wallpaper-dock（1280×2772 基准），按壁纸宽度等比换算。" +
                    "导出时用壁纸原始分辨率重绘，存进相册「自用工具箱」目录。",
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun DockPreview(
    params: DockParams,
    wallpaper: ImageBitmap?,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier) {
        val fullW = maxWidth
        val fullH = maxHeight
        val k = fullW.value / 1280f
        val dockHeight = (params.height * k).dp
        val sideMargin = (params.margin * k).dp
        val bottomGap = (params.bottom * k).dp
        val corner = (params.radius * k).dp
        val blurRadius = (params.blur * k).dp
        val dockWidth = fullW - sideMargin * 2
        val dockTop = fullH - bottomGap - dockHeight
        val shape = RoundedCornerShape(corner)

        if (wallpaper != null) {
            Image(
                bitmap = wallpaper,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF1E2A4A), Color(0xFF6B4A8A), Color(0xFFE8A87C)),
                        ),
                    ),
            )
        }

        Box(
            Modifier
                .offset(x = sideMargin, y = dockTop)
                .width(dockWidth)
                .height(dockHeight)
                .shadow(
                    elevation = 18.dp,
                    shape = shape,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = params.shadow * 0.5f),
                    spotColor = Color.Black.copy(alpha = params.shadow * 0.7f),
                )
                .clip(shape),
        ) {
            if (wallpaper != null) {
                Image(
                    bitmap = wallpaper,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    colorFilter = ColorFilter.colorMatrix(glassMatrixCompose(params.sat, params.darken)),
                    modifier = Modifier
                        .size(fullW, fullH)
                        .offset(x = -sideMargin, y = -dockTop)
                        .blur(blurRadius, BlurredEdgeTreatment.Unbounded),
                )
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xCC2A2A33), Color(0xCC14141A)),
                            ),
                        ),
                )
            }

            ComposeCanvas(Modifier.fillMaxSize()) {
                drawRect(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = params.veilTop),
                            Color.White.copy(alpha = params.veilBot),
                        ),
                    ),
                )
                val stroke = 1.5.dp.toPx()
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = params.rim),
                            Color.White.copy(alpha = params.rim * 0.22f),
                        ),
                    ),
                    topLeft = Offset(stroke / 2f, stroke / 2f),
                    size = Size(size.width - stroke, size.height - stroke),
                    cornerRadius = CornerRadius(corner.toPx().coerceAtLeast(0f)),
                    style = Stroke(width = stroke),
                )
                val specHeight = (params.height * 0.026f * k).dp.toPx().coerceAtLeast(1.5f)
                drawRect(
                    brush = Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = params.spec), Color.Transparent),
                    ),
                    size = Size(size.width, specHeight.coerceAtMost(size.height)),
                )
            }
        }
    }
}

/**
 * 参数行：标题 + 加减控件（与氢壁纸同一个控件）。
 *
 * 原来用的是自绘滑动条，改成步进器后与氢壁纸一致：
 * 减号 / 可键入的数值 / 加号。
 */
@Composable
private fun ParamSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    step: Float = 1f,
    decimals: Int = 0,
    /** true 时数值按百分比显示（0.04 → 4 %），步长同步换算。 */
    percent: Boolean = false,
    onChange: (Float) -> Unit,
) {
    val colors = LocalPrismColors.current
    val display = if (percent) value * 100f else value
    val displayStep = if (percent) step * 100f else step
    val displayMin = if (percent) range.start * 100f else range.start
    val displayMax = if (percent) range.endInclusive * 100f else range.endInclusive
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = PrismType.Body,
            color = colors.onSurface,
            modifier = Modifier.weight(1f),
        )
        NumberStepperFloat(
            value = display,
            // 百分比参数显示的是 ×100 的值，回写时要除回去；其余参数原样传
            onChange = {
                val real = if (percent) it / 100f else it
                onChange(real.coerceIn(range.start, range.endInclusive))
            },
            step = displayStep,
            minValue = displayMin,
            maxValue = displayMax,
            decimals = if (percent) 0 else decimals,
            suffix = if (percent) "%" else "",
            width = if (decimals > 0 && !percent) 88.dp else 72.dp,
        )
    }
}

/** saturate(sat) brightness(darken) 合成一个颜色矩阵（预览用）。 */
private fun glassMatrixCompose(saturation: Float, brightness: Float): ComposeColorMatrix {
    val s = saturation
    val b = brightness
    val lr = 0.213f
    val lg = 0.715f
    val lb = 0.072f
    val inv = 1f - s
    return ComposeColorMatrix(
        floatArrayOf(
            (lr * inv + s) * b, lg * inv * b, lb * inv * b, 0f, 0f,
            lr * inv * b, (lg * inv + s) * b, lb * inv * b, 0f, 0f,
            lr * inv * b, lg * inv * b, (lb * inv + s) * b, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
}

/** 导出用的同一矩阵（android.graphics 版）。 */
private fun glassMatrixAndroid(saturation: Float, brightness: Float): ColorMatrix {
    val s = saturation
    val b = brightness
    val lr = 0.213f
    val lg = 0.715f
    val lb = 0.072f
    val inv = 1f - s
    return ColorMatrix(
        floatArrayOf(
            (lr * inv + s) * b, lg * inv * b, lb * inv * b, 0f, 0f,
            lr * inv * b, (lg * inv + s) * b, lb * inv * b, 0f, 0f,
            lr * inv * b, lg * inv * b, (lb * inv + s) * b, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
}

private fun white(alpha: Float): Int {
    val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt()
    return android.graphics.Color.argb(a, 255, 255, 255)
}

/** 按壁纸原始分辨率离屏重绘：背景 + 模糊玻璃 + 蒙版 + 内描边 + 高光 + 投影。 */
private fun renderGlassDock(source: Bitmap, p: DockParams): Bitmap {
    val outW = source.width
    val outH = source.height
    val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)

    // 背景 cover
    val cover = max(outW / source.width.toFloat(), outH / source.height.toFloat())
    val dw = source.width * cover
    val dh = source.height * cover
    val dx = (outW - dw) / 2f
    val dy = (outH - dh) / 2f
    canvas.drawBitmap(
        source,
        null,
        RectF(dx, dy, dx + dw, dy + dh),
        Paint(Paint.FILTER_BITMAP_FLAG),
    )

    val k = outW / 1280f
    val dockH = (p.height * k).coerceAtMost(outH.toFloat() * 0.9f)
    val margin = p.margin * k
    val dockW = (outW - margin * 2).coerceAtLeast(1f)
    val bottom = p.bottom * k
    val radius = p.radius * k
    val dockTop = outH - bottom - dockH
    val rect = RectF(margin, dockTop, margin + dockW, dockTop + dockH)

    // 模糊背景：整张缩到 1/4 再做可分离盒式模糊，保证边缘平滑
    val bw = (outW / 4).coerceIn(1, 1600)
    val bh = (outH.toFloat() * bw / outW).roundToInt().coerceIn(1, 4000)
    val small = Bitmap.createScaledBitmap(out, bw, bh, true)
    val blurRadius = (p.blur * k / 4f).roundToInt().coerceAtLeast(1)
    val blurred = if (p.blur > 0.5f) boxBlur(small, blurRadius) else small

    // 投影
    if (p.shadow > 0.01f) {
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb((p.shadow * 255).roundToInt().coerceIn(0, 255), 0, 0, 0)
            maskFilter = BlurMaskFilter((26 * k).coerceIn(1f, 90f), BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawRoundRect(
            RectF(rect.left - 3 * k, rect.top + 10 * k, rect.right + 3 * k, rect.bottom + 16 * k),
            radius + 3 * k,
            radius + 3 * k,
            shadowPaint,
        )
    }

    val path = Path().apply {
        addRoundRect(rect, radius, radius, Path.Direction.CW)
    }
    canvas.save()
    canvas.clipPath(path)

    // 玻璃里的模糊背景（映射回整图坐标）
    val glassPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(glassMatrixAndroid(p.sat, p.darken))
    }
    canvas.drawBitmap(blurred, null, RectF(0f, 0f, outW.toFloat(), outH.toFloat()), glassPaint)

    // 竖直白色蒙版
    val veil = Paint().apply {
        shader = LinearGradient(
            0f, rect.top, 0f, rect.bottom,
            white(p.veilTop), white(p.veilBot),
            Shader.TileMode.CLAMP,
        )
    }
    canvas.drawRect(rect, veil)

    // 内描边：顶部亮，底部衰减到 22%
    val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = max(1f, 2.5f * k)
        shader = LinearGradient(
            0f, rect.top, 0f, rect.bottom,
            white(p.rim), white(p.rim * 0.22f),
            Shader.TileMode.CLAMP,
        )
    }
    val inset = max(1f, 1f * k)
    canvas.drawRoundRect(
        RectF(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset),
        max(0f, radius - inset),
        max(0f, radius - inset),
        rimPaint,
    )

    // 顶部高光
    val specH = (7 * k).coerceIn(1f, dockH / 2f)
    val specPaint = Paint().apply {
        shader = LinearGradient(
            0f, rect.top, 0f, rect.top + specH,
            white(p.spec), 0,
            Shader.TileMode.CLAMP,
        )
    }
    canvas.drawRect(rect.left, rect.top, rect.right, rect.top + specH, specPaint)

    canvas.restore()
    return out
}

/** 可分离盒式模糊，跑两遍逼近高斯；只用于缩小后的背景图，开销可控。 */
private fun boxBlur(src: Bitmap, radius: Int): Bitmap {
    val w = src.width
    val h = src.height
    if (radius < 1 || w < 3 || h < 3) return src
    val r = min(radius, min(w, h) / 2).coerceAtLeast(1)
    var pixels = IntArray(w * h)
    src.getPixels(pixels, 0, w, 0, 0, w, h)
    val temp = IntArray(w * h)
    repeat(2) {
        blurPass(pixels, temp, w, h, r, true)
        blurPass(temp, pixels, w, h, r, false)
    }
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    out.setPixels(pixels, 0, w, 0, 0, w, h)
    return out
}

private fun blurPass(
    src: IntArray,
    dst: IntArray,
    w: Int,
    h: Int,
    radius: Int,
    horizontal: Boolean,
) {
    val len = if (horizontal) w else h
    val lines = if (horizontal) h else w
    val count = radius * 2 + 1
    for (line in 0 until lines) {
        var a = 0
        var r = 0
        var g = 0
        var b = 0
        for (i in -radius..radius) {
            val idx = i.coerceIn(0, len - 1)
            val px = if (horizontal) src[line * w + idx] else src[idx * w + line]
            a += (px ushr 24) and 0xFF
            r += (px shr 16) and 0xFF
            g += (px shr 8) and 0xFF
            b += px and 0xFF
        }
        for (i in 0 until len) {
            val px = ((a / count) shl 24) or ((r / count) shl 16) or ((g / count) shl 8) or (b / count)
            if (horizontal) dst[line * w + i] = px else dst[i * w + line] = px
            val outIdx = (i - radius).coerceIn(0, len - 1)
            val inIdx = (i + radius + 1).coerceIn(0, len - 1)
            val outPx = if (horizontal) src[line * w + outIdx] else src[outIdx * w + line]
            val inPx = if (horizontal) src[line * w + inIdx] else src[inIdx * w + line]
            a += ((inPx ushr 24) and 0xFF) - ((outPx ushr 24) and 0xFF)
            r += ((inPx shr 16) and 0xFF) - ((outPx shr 16) and 0xFF)
            g += ((inPx shr 8) and 0xFF) - ((outPx shr 8) and 0xFF)
            b += (inPx and 0xFF) - (outPx and 0xFF)
        }
    }
}

private fun decodeWallpaper(context: Context, uri: Uri): Bitmap? = runCatching {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    val w = bounds.outWidth.coerceAtLeast(1)
    val h = bounds.outHeight.coerceAtLeast(1)
    var sample = 1
    while (w / sample > 6000 || h / sample > 6000) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        ?: return@runCatching null

    val orientation = runCatching {
        resolver.openInputStream(uri)?.use { stream ->
            android.media.ExifInterface(stream).getAttributeInt(
                android.media.ExifInterface.TAG_ORIENTATION,
                android.media.ExifInterface.ORIENTATION_NORMAL,
            )
        }
    }.getOrNull() ?: android.media.ExifInterface.ORIENTATION_NORMAL

    when (orientation) {
        android.media.ExifInterface.ORIENTATION_ROTATE_90 -> rotate(bitmap, 90f)
        android.media.ExifInterface.ORIENTATION_ROTATE_180 -> rotate(bitmap, 180f)
        android.media.ExifInterface.ORIENTATION_ROTATE_270 -> rotate(bitmap, 270f)
        else -> bitmap
    }
}.getOrNull()

private fun rotate(src: Bitmap, degrees: Float): Bitmap {
    val matrix = Matrix().apply { postRotate(degrees) }
    return Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
}

/**
 * 先按设置里的输出路径（root 写文件系统）落盘；root 不可用时退回系统相册。
 * 返回给提示用的位置说明。
 */
private fun savePng(context: Context, bitmap: Bitmap, destDir: String): String {
    val name = "glassdock_${bitmap.width}x${bitmap.height}_${System.currentTimeMillis()}.png"
    val dir = destDir.trim().trimEnd('/').ifBlank { BoxPrefs(context).outputSub("glassdock") }
    val tmp = File(context.cacheDir, name)
    val written = runCatching {
        tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }.isSuccess
    if (written) {
        val target = "$dir/$name"
        val out = Root.exec(
            "mkdir -p '$dir' && cp -f '${tmp.absolutePath}' '$target' && " +
                "chown 1023:1023 '$target' && chmod 644 '$target' && echo OK",
            120_000,
        )
        tmp.delete()
        if (out.lineSequence().any { it.trim() == "OK" }) {
            // root 绕过了 MediaStore，扫描一下让相册立刻看到
            com.bacosta.d.box.ui.MediaIndexer.scanImage(context, target)
            return target
        }
    } else {
        tmp.delete()
    }
    if (Build.VERSION.SDK_INT >= 29) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/自用工具箱")
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("系统拒绝创建媒体条目")
        context.contentResolver.openOutputStream(uri)?.use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        } ?: error("无法写入相册")
        return name
    }
    val albumDir = File(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
        "自用工具箱",
    )
    albumDir.mkdirs()
    val file = File(albumDir, name)
    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    return file.absolutePath
}
