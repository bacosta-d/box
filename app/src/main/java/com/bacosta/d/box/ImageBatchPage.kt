package com.bacosta.d.box

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxPaths
import io.github.prism.ui.LocalPrismColors
import ui.feice.mochi.basic.Text
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 图片批量处理：一次选多张图，统一压缩 / 改尺寸 / 转格式，输出到设置里的图片目录。
 *
 * 全部在本地完成（BitmapFactory + Bitmap.compress），不联网、不依赖第三方库。
 */
@Composable
fun ImageBatchPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var uris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var format by remember { mutableStateOf(0) } // 0 保持 / 1 JPEG / 2 PNG / 3 WebP
    var quality by remember { mutableStateOf(85) }
    var maxSide by remember { mutableStateOf(0) } // 0 不缩放
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("先选择图片，再选择处理参数") }
    var done by remember { mutableStateOf(0) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { list ->
        if (list.isNotEmpty()) {
            uris = list
            done = 0
            note = "已选择 ${list.size} 张图片"
        }
    }

    fun process() {
        if (uris.isEmpty() || busy) return
        busy = true
        note = "处理中…"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                var ok = 0
                var failed = 0
                val dir = BoxPaths.sub(context, "imagebatch").also { File(it).mkdirs() }
                uris.forEach { uri ->
                    val written = runCatching {
                        processOne(context, uri, format, quality, maxSide, dir)
                    }.getOrNull()
                    if (written != null) ok++ else failed++
                }
                ok to failed
            }
            busy = false
            done = result.first
            note = if (result.second == 0) "完成：已输出 ${result.first} 张到 ${BoxPaths.displayPath(BoxPaths.sub(context, "imagebatch"))}"
            else "完成：成功 ${result.first} 张，失败 ${result.second} 张"
        }
    }

    PrismScaffold(
        title = "图片批量处理",
        subtitle = if (busy) "处理中…" else "已选 ${uris.size} 张",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxHelpButton(
                ToolHelp(
                    title = "图片批量处理",
                    sections = listOf(
                        helpText(
                            "所有处理都在本机完成，不联网。JPEG 不支持透明通道，透明区域会变黑；" +
                                "WebP 压缩率高但部分旧图库不识别。",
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
                bottom = 40.dp,
            ),
        ) {
            item { PrismSectionHeader("选择图片", first = true) }
            item {
                PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrismChip("选择图片", false, onClick = {
                            runCatching { picker.launch(arrayOf("image/*")) }
                                .onFailure { note = "没有可用的图片选择器" }
                        })
                        if (uris.isNotEmpty()) {
                            PrismChip("清空", false, onClick = { uris = emptyList(); note = "已清空选择" })
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = if (uris.isEmpty()) "还没有选择图片" else uris.joinToString("\n") {
                            runCatching { it.lastPathSegment }.getOrNull() ?: it.toString()
                        },
                        style = PrismType.Caption2,
                        color = colors.onSurfaceVariant,
                        maxLines = 6,
                    )
                }
            }

            item { PrismSectionHeader("输出格式") }
            item {
                PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    PrismSegmentedControl(
                        options = listOf("保持", "JPEG", "PNG", "WebP"),
                        selected = format,
                        onSelect = { format = it },
                    )
                }
            }

            item { PrismSectionHeader("质量", caption = "$quality%") }
            item {
                PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(95, 85, 70, 50).forEach { q ->
                            PrismChip("$q%", quality == q, onClick = { quality = q })
                        }
                    }
                }
            }

            item { PrismSectionHeader("最大边长", caption = if (maxSide == 0) "不缩放" else "${maxSide}px") }
            item {
                PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0, 1080, 1920, 2560).forEach { side ->
                            PrismChip(if (side == 0) "原尺寸" else "$side", maxSide == side, onClick = { maxSide = side })
                        }
                    }
                }
            }

            item {
                PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    PrismButton(
                        text = if (busy) "处理中…" else "开始处理",
                        enabled = !busy && uris.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { process() },
                    )
                }
            }
            if (note.isNotBlank()) {
                item {
                    Text(
                        text = note,
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            if (done > 0) {
                item {
                    Text(
                        text = "已处理 $done 张，输出目录：${BoxPaths.displayPath(BoxPaths.sub(context, "imagebatch"))}",
                        style = PrismType.Caption2,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
            item {
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

private fun processOne(
    context: Context,
    uri: Uri,
    format: Int,
    quality: Int,
    maxSide: Int,
    dir: String,
): String? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    if (maxSide > 0) {
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        while (longest / sample > maxSide * 2) sample *= 2
    }
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    val decoded = context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, opts)
    } ?: return null
    val scaled = if (maxSide > 0) {
        val longest = maxOf(decoded.width, decoded.height)
        if (longest > maxSide) {
            val ratio = maxSide.toFloat() / longest
            val w = (decoded.width * ratio).toInt().coerceAtLeast(1)
            val h = (decoded.height * ratio).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(decoded, w, h, true).also { if (it !== decoded) decoded.recycle() }
        } else decoded
    } else decoded
    val (ext, compressFormat) = when (format) {
        1 -> "jpg" to Bitmap.CompressFormat.JPEG
        2 -> "png" to Bitmap.CompressFormat.PNG
        3 -> "webp" to Bitmap.CompressFormat.WEBP
        else -> {
            val orig = context.contentResolver.getType(uri)?.substringAfter('/')?.lowercase()
            val fmt = when (orig) {
                "png" -> Bitmap.CompressFormat.PNG
                "webp" -> Bitmap.CompressFormat.WEBP
                else -> Bitmap.CompressFormat.JPEG
            }
            (if (orig in setOf("png", "webp", "jpg", "jpeg")) orig!! else "jpg") to fmt
        }
    }
    val name = "img_${System.currentTimeMillis()}_${(0..999).random()}.$ext"
    val out = File(dir, name)
    val ok = runCatching {
        out.outputStream().use { scaled.compress(compressFormat, quality.coerceIn(1, 100), it) }
    }.getOrDefault(false)
    scaled.recycle()
    return if (ok) out.absolutePath else null
}
