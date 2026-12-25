package com.bacosta.d.box

import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

private data class MemeColor(val label: String, val argb: Int)

private val memeColors = listOf(
    MemeColor("白", Color.WHITE),
    MemeColor("黄", 0xFFFFD84A.toInt()),
    MemeColor("红", 0xFFFF4D4F.toInt()),
    MemeColor("黑", 0xFF111111.toInt()),
)

private fun renderMeme(
    base: Bitmap,
    top: String,
    bottom: String,
    textColor: Int,
    sizePercent: Int,
): Bitmap {
    val out = base.copy(Bitmap.Config.ARGB_8888, true)
    val canvas = Canvas(out)
    val fontSize = min(out.width, out.height) * sizePercent / 100f
    if (fontSize < 8f) return out
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textColor
        textSize = fontSize
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setShadowLayer(fontSize * 0.05f, 0f, fontSize * 0.03f, 0x88000000.toInt())
    }
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (textColor == Color.BLACK) Color.WHITE else Color.BLACK
        textSize = fontSize
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        style = Paint.Style.STROKE
        strokeWidth = fontSize * 0.13f
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    val maxWidth = out.width * 0.92f
    fun wrap(text: String): List<String> {
        val lines = ArrayList<String>()
        for (para in text.replace("\r", "").split('\n')) {
            if (para.isEmpty()) {
                lines.add("")
                continue
            }
            val sb = StringBuilder()
            for (ch in para) {
                val candidate = sb.toString() + ch
                if (sb.isNotEmpty() && fill.measureText(candidate) > maxWidth) {
                    lines.add(sb.toString())
                    sb.clear()
                    sb.append(ch)
                } else {
                    sb.append(ch)
                }
            }
            if (sb.isNotEmpty()) lines.add(sb.toString())
        }
        return lines
    }

    fun drawBlock(text: String, atTop: Boolean) {
        if (text.isBlank()) return
        val lines = wrap(text.trim())
        if (lines.isEmpty()) return
        val lineH = fontSize * 1.12f
        val blockH = lineH * lines.size
        val margin = out.height * 0.03f
        val firstBaseline = if (atTop) margin + fontSize else out.height - margin - blockH + fontSize
        lines.forEachIndexed { index, line ->
            val y = firstBaseline + index * lineH
            val x = out.width / 2f
            canvas.drawText(line, x, y, stroke)
            canvas.drawText(line, x, y, fill)
        }
    }

    drawBlock(top, true)
    drawBlock(bottom, false)
    return out
}

@Composable
fun MemePage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    val prefs = remember { BoxPrefs(context) }

    var image by remember { mutableStateOf<Bitmap?>(null) }
    var previewBase by remember { mutableStateOf<Bitmap?>(null) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var topText by remember { mutableStateOf("") }
    var bottomText by remember { mutableStateOf("") }
    var colorIndex by remember { mutableIntStateOf(0) }
    var sizePercent by remember { mutableIntStateOf(11) }
    var exporting by remember { mutableStateOf(false) }
    var loadingImage by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            loadingImage = true
            val decoded = withContext(Dispatchers.IO) {
                decodeOrientedBitmap(context, uri, maxDim = 2048)
            }
            loadingImage = false
            if (decoded == null) {
                toast(context, "读取图片失败")
            } else {
                image = decoded
                previewBase = withContext(Dispatchers.Default) {
                    val maxDim = 720
                    val scale = maxDim.toFloat() / max(decoded.width, decoded.height)
                    if (scale < 1f) {
                        Bitmap.createScaledBitmap(
                            decoded,
                            (decoded.width * scale).toInt().coerceAtLeast(1),
                            (decoded.height * scale).toInt().coerceAtLeast(1),
                            true,
                        )
                    } else decoded
                }
            }
        }
    }

    LaunchedEffect(previewBase, topText, bottomText, colorIndex, sizePercent) {
        val base = previewBase ?: run {
            preview = null
            return@LaunchedEffect
        }
        delay(120)
        preview = withContext(Dispatchers.Default) {
            runCatching {
                renderMeme(base, topText, bottomText, memeColors[colorIndex].argb, sizePercent)
            }.getOrNull()
        }
    }

    fun export() {
        val src = image
        if (src == null) {
            toast(context, "先选一张图片")
            return
        }
        if (exporting) return
        exporting = true
        scope.launch {
            val result = runCatching {
                val out = withContext(Dispatchers.Default) {
                    renderMeme(src, topText, bottomText, memeColors[colorIndex].argb, sizePercent)
                }
                withContext(Dispatchers.IO) {
                    saveBitmapImage(context, out, prefs.outputSub("meme"), "meme")
                }
            }
            exporting = false
            result.onSuccess { toast(context, "已保存：$it") }
                .onFailure { toast(context, "导出失败：${it.message ?: "未知错误"}") }
        }
    }

    PrismScaffold(
        title = "表情包工坊",
        subtitle = "图片加字，经典描边梗图",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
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
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 6.dp,
                bottom = 40.dp,
            ),
        ) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .height(360.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(colors.onSurface.copy(alpha = 0.06f)),
                    contentAlignment = Alignment.Center,
                ) {
                    val bmp = preview
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "预览",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp)),
                        )
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = if (loadingImage) "读取中…" else "选一张图片做表情包",
                                style = PrismType.Subheadline,
                                color = colors.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(12.dp))
                            PrismTonalButton(
                                text = if (image == null) "选择图片" else "换一张",
                                onClick = { picker.launch("image/*") },
                            )
                        }
                    }
                }
            }
            if (image != null) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        PrismTonalButton(
                            text = "换一张图片",
                            onClick = { picker.launch("image/*") },
                            modifier = Modifier.weight(1f),
                        )
                        PrismTonalButton(
                            text = "清空文字",
                            onClick = {
                                topText = ""
                                bottomText = ""
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                item {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        MochiTextField(
                            value = topText,
                            onValueChange = { topText = it },
                            placeholder = "顶部文字，例如：当我打开工具箱",
                            singleLine = false,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(10.dp))
                        MochiTextField(
                            value = bottomText,
                            onValueChange = { bottomText = it },
                            placeholder = "底部文字，例如：发现多了七个工具",
                            singleLine = false,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                item {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text(
                            text = "文字颜色",
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            memeColors.forEachIndexed { index, c ->
                                PrismChip(
                                    text = c.label,
                                    selected = colorIndex == index,
                                    onClick = { colorIndex = index },
                                )
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "字号 $sizePercent%",
                                style = PrismType.Footnote,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            PrismChip(
                                text = "小",
                                selected = false,
                                onClick = { sizePercent = (sizePercent - 1).coerceAtLeast(5) },
                            )
                            Spacer(Modifier.width(8.dp))
                            PrismChip(
                                text = "大",
                                selected = false,
                                onClick = { sizePercent = (sizePercent + 1).coerceAtMost(22) },
                            )
                        }
                    }
                }
                item {
                    PrismTonalButton(
                        text = if (exporting) "正在导出…" else "导出 PNG 表情包",
                        onClick = { export() },
                        enabled = !exporting,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            item {
                Text(
                    text = "导出会保存到统一输出路径的 meme 子目录（默认 /sdcard/Download/box/meme），同时写入相册索引。",
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                )
            }
        }
    }
}
