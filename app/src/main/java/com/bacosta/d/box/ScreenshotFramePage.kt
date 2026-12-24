package com.bacosta.d.box

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import io.github.prism.ui.PrismListFooter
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

/** 内置默认壳（assets/screenshot_shell.png）的透明窗口区域，按 1701×2892 原图量出。 */
private const val SHELL_INNER_LEFT = 290
private const val SHELL_INNER_TOP = 323
private const val SHELL_INNER_RIGHT = 1402
private const val SHELL_INNER_BOTTOM = 2666
private const val SHELL_INNER_RADIUS = 76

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

    val defaultWatermark = remember {
        val model = listOf(Build.MANUFACTURER, Build.MODEL)
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .joinToString(" ")
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
        val time = SimpleDateFormat("yyyy.MM.dd HH:mm", Locale.getDefault()).format(Date())
        listOf(model, time).filter { it.isNotBlank() }.joinToString(" · ")
    }

    var image by remember { mutableStateOf<Bitmap?>(null) }
    var previewSource by remember { mutableStateOf<Bitmap?>(null) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var params by remember { mutableStateOf(FrameParams()) }
    var watermarkText by remember { mutableStateOf(defaultWatermark) }
    var exporting by remember { mutableStateOf(false) }
    var shellBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var shellLoaded by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        shellBitmap = withContext(Dispatchers.IO) { loadShellBitmap(context) }
        shellLoaded = true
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

    LaunchedEffect(previewSource, params, watermarkText, shellBitmap) {
        val src = previewSource
        if (src == null) {
            preview = null
            return@LaunchedEffect
        }
        delay(40)
        preview = withContext(Dispatchers.Default) {
            val shell = if (params.useShell) shellBitmap else null
            runCatching { renderFrame(src, params, watermarkText, shell) }.getOrNull()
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
                val shell = if (params.useShell) shellBitmap else null
                val out = withContext(Dispatchers.Default) { renderFrame(src, params, watermarkText, shell) }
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
        subtitle = "背景、相框、圆角阴影与水印",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            PrismBarButton(onClick = { export() }) {
                Icon(
                    Icons.Rounded.Download,
                    contentDescription = "导出 PNG",
                    tint = colors.onSurface,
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
                        Modifier.fillMaxWidth().height(380.dp),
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
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    Icons.Rounded.AddPhotoAlternate,
                                    contentDescription = null,
                                    tint = colors.onSurfaceVariant,
                                    modifier = Modifier.size(46.dp),
                                )
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    "选一张截图，马上出美化预览",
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
                PrismSectionHeader("背景")
                PrismCard(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    padding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                ) {
                    PrismSegmentedControl(
                        options = FrameBg.entries.map { it.label },
                        selected = params.bg.ordinal,
                        onSelect = { idx ->
                            params = params.copy(bg = FrameBg.entries[idx])
                        },
                    )
                    Spacer(Modifier.height(8.dp))
                    when (params.bg) {
                        FrameBg.Blur -> ParamRow(
                            label = "背景模糊",
                            value = params.blur.toFloat(),
                            min = 8f,
                            max = 90f,
                            step = 4f,
                            suffix = "",
                        ) { params = params.copy(blur = it.roundToInt()) }

                        FrameBg.Solid -> {
                            Text(
                                text = "底色 · ${FRAME_SOLIDS.firstOrNull { it.second == params.solidColor }?.first ?: "自定义"}",
                                style = PrismType.Footnote,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
                            )
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FRAME_SOLIDS.forEach { (_, argb) ->
                                    val selected = params.solidColor == argb
                                    io.github.prism.ui.PrismPressSurface(
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(38.dp)
                                            .clip(RoundedCornerShape(10.dp)),
                                        fill = androidx.compose.ui.graphics.Color(argb),
                                        delay = false,
                                        onClick = { params = params.copy(solidColor = argb) },
                                    ) {
                                        androidx.compose.foundation.layout.Box(
                                            Modifier.fillMaxSize(),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (selected) {
                                                androidx.compose.foundation.layout.Box(
                                                    Modifier
                                                        .size(12.dp)
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .background(colors.primary),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        FrameBg.Gradient -> Text(
                            text = "从图片里提取主色，生成双色渐变背景。",
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }

            item {
                PrismSectionHeader("外壳与水印")
                PrismCard(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    padding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                ) {
                    val shell = shellBitmap
                    if (shellLoaded && shell == null) {
                        Text(
                            text = "内置壳图读取失败，以下使用手工边框。",
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                    }
                    ToggleLine(
                        title = "使用内置壳图",
                        subtitle = if (shell != null) "截图嵌进壳图透明窗口，外圈保留外壳" else "未找到内置壳图",
                        checked = params.useShell && shell != null,
                        onCheckedChange = { params = params.copy(useShell = it) },
                    )
                    if (!params.useShell || shell == null) {
                        ParamRow(
                            label = "留白",
                            value = params.paddingPct.toFloat(),
                            min = 0f,
                            max = 20f,
                            step = 1f,
                            suffix = "%",
                        ) { params = params.copy(paddingPct = it.roundToInt()) }
                        ParamRow(
                            label = "圆角",
                            value = params.radius.toFloat(),
                            min = 0f,
                            max = 80f,
                            step = 2f,
                            suffix = "",
                        ) { params = params.copy(radius = it.roundToInt()) }
                        ParamRow(
                            label = "阴影",
                            value = params.shadowPct.toFloat(),
                            min = 0f,
                            max = 100f,
                            step = 5f,
                            suffix = "%",
                        ) { params = params.copy(shadowPct = it.roundToInt()) }
                        ToggleLine(
                            title = "手机边框",
                            subtitle = "在截图外圈加一层深色边框",
                            checked = params.showFrame,
                            onCheckedChange = { params = params.copy(showFrame = it) },
                        )
                    }
                    ToggleLine(
                        title = "水印",
                        subtitle = "右下角机型与时间胶囊",
                        checked = params.watermark,
                        onCheckedChange = { params = params.copy(watermark = it) },
                    )
                    if (params.watermark) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "水印文字",
                            style = PrismType.Caption1,
                            color = colors.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.onSurface.copy(alpha = 0.05f))
                                .padding(horizontal = 12.dp, vertical = 11.dp),
                        ) {
                            if (watermarkText.isEmpty()) {
                                Text(
                                    text = "输入水印文字（留空则不显示）",
                                    style = PrismType.Body,
                                    color = colors.onSurfaceVariant.copy(alpha = 0.55f),
                                )
                            }
                            BasicTextField(
                                value = watermarkText,
                                onValueChange = { watermarkText = it.take(48) },
                                singleLine = true,
                                textStyle = PrismType.Body.copy(color = colors.onSurface),
                                cursorBrush = SolidColor(colors.primary),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                }
            }

            item {
                PrismListFooter(
                    "按原图分辨率导出 PNG，存到统一输出路径的 screenshot 目录并通知相册。" +
                        "图片只在本地处理，不上传。",
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun ParamRow(
    label: String,
    value: Float,
    min: Float,
    max: Float,
    step: Float,
    suffix: String,
    onChange: (Float) -> Unit,
) {
    val colors = LocalPrismColors.current
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = PrismType.Body,
            color = colors.onSurface,
            modifier = Modifier.weight(1f),
        )
        NumberStepperFloat(
            value = value,
            onChange = { onChange(it.coerceIn(min, max)) },
            step = step,
            minValue = min,
            maxValue = max,
            decimals = 0,
            suffix = suffix,
        )
    }
}

@Composable
private fun ToggleLine(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = LocalPrismColors.current
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = PrismType.Body, color = colors.onSurface)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = PrismType.Caption1, color = colors.onSurfaceVariant)
        }
        PrismSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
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

/** 用内置壳图（带透明手机窗口的 PNG）：截图按 cover 填进壳的窗口，外壳保持原样。 */
private fun renderWithShell(
    source: Bitmap,
    params: FrameParams,
    watermarkText: String,
    shell: Bitmap,
): Bitmap {
    val k = (min(shell.width, shell.height) / 1080f).coerceAtLeast(0.3f)
    val margin = (min(shell.width, shell.height) * params.paddingPct / 100f).roundToInt()
    val outW = shell.width + margin * 2
    val outH = shell.height + margin * 2
    val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)

    // 背景（和手工边框同一套：模糊 / 纯色 / 渐变）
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
            canvas.drawColor(android.graphics.Color.argb(26, 0, 0, 0))
        }
        FrameBg.Solid -> canvas.drawColor(params.solidColor)
        FrameBg.Gradient -> {
            val (c1, c2) = accentPair(source)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, outW.toFloat(), outH.toFloat(), c1, c2, Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(0f, 0f, outW.toFloat(), outH.toFloat(), paint)
        }
    }

    val offsetX = margin.toFloat()
    val offsetY = margin.toFloat()

    // 壳图投影
    if (params.shadowPct > 0) {
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(
                (params.shadowPct / 100f * 255f).roundToInt().coerceIn(0, 255), 0, 0, 0,
            )
            maskFilter = android.graphics.BlurMaskFilter(
                (26f * k).coerceIn(1f, 80f),
                android.graphics.BlurMaskFilter.Blur.NORMAL,
            )
        }
        val lift = 12f * k
        val spread = 4f * k
        canvas.drawRoundRect(
            RectF(
                offsetX - spread,
                offsetY - spread + lift,
                offsetX + shell.width + spread,
                offsetY + shell.height + spread + lift,
            ),
            36f * k,
            36f * k,
            shadowPaint,
        )
    }

    // 先画壳图（透明窗口处会露出背景）
    canvas.drawBitmap(shell, offsetX, offsetY, Paint(Paint.FILTER_BITMAP_FLAG))

    // 再把截图按 cover 画进窗口，裁圆角
    val innerRect = RectF(
        offsetX + SHELL_INNER_LEFT * shell.width / 1701f,
        offsetY + SHELL_INNER_TOP * shell.height / 2892f,
        offsetX + SHELL_INNER_RIGHT * shell.width / 1701f,
        offsetY + SHELL_INNER_BOTTOM * shell.height / 2892f,
    )
    val innerRadius = (SHELL_INNER_RADIUS * shell.width / 1701f) * (params.radius / 28f)
    val innerPath = android.graphics.Path().apply {
        addRoundRect(innerRect, innerRadius, innerRadius, android.graphics.Path.Direction.CW)
    }
    canvas.save()
    canvas.clipPath(innerPath)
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
    canvas.restore()

    // 水印（右下角）
    if (params.watermark && watermarkText.isNotBlank()) {
        val textSize = 24f * k
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.textSize = textSize
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            color = android.graphics.Color.WHITE
        }
        val text = watermarkText.trim()
        val textWidth = min(textPaint.measureText(text), innerRect.width() - 24f * k)
        val pillH = textSize * 1.8f
        val padH = 12f * k
        val pillW = textWidth + padH * 2
        val right = innerRect.right - 16f * k
        val bottom = innerRect.bottom - 16f * k
        val pill = RectF(right - pillW, bottom - pillH, right, bottom)
        if (pill.left >= innerRect.left && pill.top >= innerRect.top) {
            val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.argb(118, 0, 0, 0)
            }
            canvas.drawRoundRect(pill, pillH / 2f, pillH / 2f, pillPaint)
            val fm = textPaint.fontMetrics
            val baseline = pill.centerY() - (fm.ascent + fm.descent) / 2f
            canvas.save()
            canvas.clipRect(pill.left + padH, pill.top, pill.right - padH, pill.bottom)
            canvas.drawText(text, pill.left + padH, baseline, textPaint)
            canvas.restore()
        }
    }
    return out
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
