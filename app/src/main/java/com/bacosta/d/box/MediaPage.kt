package com.bacosta.d.box

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxFormat
import com.bacosta.d.box.core.BoxPaths
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private data class MediaOutput(val name: String, val path: String, val bytes: Long)

/** 图片最大边，超过才缩放；缩完仍按原比例。 */
private const val IMAGE_MAX_EDGE = 2048
private const val JPEG_QUALITY = 85

/**
 * 媒体处理：图片压缩、视频截帧、提取音频。
 *
 * 全部走系统解码（BitmapFactory / MediaMetadataRetriever / MediaExtractor），
 * 不打包 ffmpeg，代价是只支持系统能解的格式；产物统一落在设置的输出目录下 media/。
 */
@Composable
fun MediaPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var busy by remember { mutableStateOf("") }
    var outputs by remember { mutableStateOf<List<MediaOutput>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }

    fun outDir(): File = File(BoxPaths.outputRoot(context), "media").apply { mkdirs() }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = "压缩图片…"
            val result = withContext(Dispatchers.IO) { compressImage(context, uri, outDir()) }
            busy = ""
            message = result.message
            result.output?.let { outputs = listOf(it) + outputs }
        }
    }

    val pickVideoFrame = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = "截取首帧…"
            val result = withContext(Dispatchers.IO) { captureFrame(context, uri, outDir()) }
            busy = ""
            message = result.message
            result.output?.let { outputs = listOf(it) + outputs }
        }
    }

    val pickVideoAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = "提取音频…"
            val result = withContext(Dispatchers.IO) { extractAudio(context, uri, outDir()) }
            busy = ""
            message = result.message
            result.output?.let { outputs = listOf(it) + outputs }
        }
    }

    PrismScaffold(
        title = "媒体处理",
        subtitle = when {
            busy.isNotEmpty() -> busy
            else -> "输出到 ${displayOutputDir(context)}"
        },
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = 40.dp,
            ),
        ) {
            item { PrismSectionHeader("工具", first = true) }
            item {
                PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    ToolRow(
                        title = "图片压缩",
                        subtitle = "长边超过 $IMAGE_MAX_EDGE px 等比缩小，JPEG 质量 $JPEG_QUALITY",
                        action = "选择图片",
                        enabled = busy.isEmpty(),
                        onClick = { pickImage.launch(arrayOf("image/*")) },
                    )
                    Spacer(Modifier.height(10.dp))
                    ToolRow(
                        title = "视频截帧",
                        subtitle = "取第一秒的画面存成 JPEG，可当封面",
                        action = "选择视频",
                        enabled = busy.isEmpty(),
                        onClick = { pickVideoFrame.launch(arrayOf("video/*")) },
                    )
                    Spacer(Modifier.height(10.dp))
                    ToolRow(
                        title = "提取音频",
                        subtitle = "把视频里的音轨单独存成 .m4a（系统直接转封装）",
                        action = "选择视频",
                        enabled = busy.isEmpty(),
                        onClick = { pickVideoAudio.launch(arrayOf("video/*")) },
                    )
                }
            }

            val hint = message
            if (hint != null) {
                item {
                    Text(
                        text = hint,
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }

            item {
                PrismSectionHeader("本次产物", caption = "${outputs.size} 个")
            }
            if (outputs.isEmpty()) {
                item {
                    BoxEmptyState(
                        title = "还没有产物",
                        message = "选一个文件处理后，结果会出现在这里",
                    )
                }
            } else {
                item {
                    PrismListGroup {
                        outputs.forEachIndexed { index, output ->
                            PrismListRow(
                                title = output.name,
                                subtitle = output.path,
                                showDivider = index != outputs.lastIndex,
                                onClick = { copyText(context, output.path, "路径") },
                                trailing = {
                                    Text(
                                        text = BoxFormat.bytes(output.bytes),
                                        style = PrismType.FootnoteEmphasized,
                                        color = colors.onSurface,
                                    )
                                },
                            )
                        }
                    }
                }
            }

            item {
                PrismListFooter(
                    "不做转码级别的高压缩：图片是重新编码，视频只截帧或转封装音频，" +
                        "画质不受损。产物在 ${displayOutputDir(context)}。",
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun ToolRow(
    title: String,
    subtitle: String,
    action: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalPrismColors.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(text = title, style = PrismType.Headline, color = colors.onSurface)
            Text(text = subtitle, style = PrismType.Caption2, color = colors.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        PrismTonalButton(text = action, enabled = enabled, onClick = onClick)
    }
}

private fun displayOutputDir(context: Context): String =
    File(BoxPaths.outputRoot(context), "media").absolutePath.replaceFirst("/storage/emulated/0", "/sdcard")

private data class MediaResult(val output: MediaOutput?, val message: String)

private fun compressImage(context: Context, uri: Uri, dir: File): MediaResult = runCatching {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0) return@runCatching MediaResult(null, "这个图片解不开")

    val options = BitmapFactory.Options().apply {
        inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, IMAGE_MAX_EDGE)
    }
    val bitmap = resolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, options)
    } ?: return@runCatching MediaResult(null, "读取图片失败")

    val scaled = scaleTo(bitmap, IMAGE_MAX_EDGE)
    val file = File(dir, "img-${System.currentTimeMillis()}.jpg")
    FileOutputStream(file).use { scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
    if (scaled !== bitmap) scaled.recycle()
    bitmap.recycle()
    MediaResult(
        MediaOutput(file.name, file.absolutePath, file.length()),
        "压缩完成：${file.name}（${BoxFormat.bytes(file.length())}）",
    )
}.getOrElse { MediaResult(null, "压缩失败：${it.message ?: it}") }

private fun captureFrame(context: Context, uri: Uri, dir: File): MediaResult = runCatching {
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(context, uri)
        val frame = retriever.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            ?: return@runCatching MediaResult(null, "取不到画面，换一个视频试试")
        val file = File(dir, "frame-${System.currentTimeMillis()}.jpg")
        FileOutputStream(file).use { frame.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        frame.recycle()
        MediaResult(
            MediaOutput(file.name, file.absolutePath, file.length()),
            "截帧完成：${file.name}",
        )
    } finally {
        runCatching { retriever.release() }
    }
}.getOrElse { MediaResult(null, "截帧失败：${it.message ?: it}") }

private fun extractAudio(context: Context, uri: Uri, dir: File): MediaResult = runCatching {
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(context, uri, null)
        val trackIndex = (0 until extractor.trackCount).firstOrNull { index ->
            extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)
                ?.startsWith("audio/") == true
        } ?: return@runCatching MediaResult(null, "这个文件里没有音轨")

        val format = extractor.getTrackFormat(trackIndex)
        val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
        extractor.selectTrack(trackIndex)

        val file = File(dir, "audio-${System.currentTimeMillis()}.m4a")
        val muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val outTrack = muxer.addTrack(format)
        muxer.start()

        val maxSize = runCatching { format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) }
            .getOrDefault(256 * 1024)
        val buffer = java.nio.ByteBuffer.allocate(maxSize.coerceAtLeast(64 * 1024))
        val info = MediaCodec.BufferInfo()
        while (true) {
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) break
            info.offset = 0
            info.size = size
            info.presentationTimeUs = extractor.sampleTime
            info.flags = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
                MediaCodec.BUFFER_FLAG_KEY_FRAME
            } else {
                0
            }
            muxer.writeSampleData(outTrack, buffer, info)
            extractor.advance()
        }
        muxer.stop()
        muxer.release()
        MediaResult(
            MediaOutput(file.name, file.absolutePath, file.length()),
            "音频已提取：${file.name}（${mime.substringAfter('/')} 轨道）",
        )
    } finally {
        runCatching { extractor.release() }
    }
}.getOrElse { MediaResult(null, "提取失败：${it.message ?: it}") }

private fun sampleSize(width: Int, height: Int, maxEdge: Int): Int {
    var sample = 1
    while (width / sample > maxEdge || height / sample > maxEdge) sample *= 2
    return sample
}

private fun scaleTo(bitmap: Bitmap, maxEdge: Int): Bitmap {
    val longest = maxOf(bitmap.width, bitmap.height)
    if (longest <= maxEdge) return bitmap
    val ratio = maxEdge.toFloat() / longest
    return Bitmap.createScaledBitmap(
        bitmap,
        (bitmap.width * ratio).toInt().coerceAtLeast(1),
        (bitmap.height * ratio).toInt().coerceAtLeast(1),
        true,
    )
}
