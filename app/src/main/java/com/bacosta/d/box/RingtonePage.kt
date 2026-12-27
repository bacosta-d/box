package com.bacosta.d.box

import ui.feice.mochi.icons.MochiLucideIcon

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import ui.feice.mochi.basic.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxFiles
import com.bacosta.d.box.ui.NumberStepper
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismButtonRow
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.ceil

@Composable
fun RingtonePage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    val prefs = remember { BoxPrefs(context) }

    var sourceFile by remember { mutableStateOf<File?>(null) }
    var sourceName by remember { mutableStateOf("") }
    var info by remember { mutableStateOf<AudioInfo?>(null) }
    var loading by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    var startSec by remember { mutableIntStateOf(0) }
    var endSec by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(false) }
    var playerReady by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var moduleInstalled by remember { mutableStateOf<Boolean?>(null) }
    var moduleReload by remember { mutableIntStateOf(0) }

    val player = remember { MediaPlayer() }
    DisposableEffect(player) {
        onDispose { runCatching { player.release() } }
    }

    LaunchedEffect(moduleReload) {
        moduleInstalled = withContext(Dispatchers.IO) {
            runCatching { SoundWorkshop.chargingModuleInstalled() }.getOrDefault(false)
        }
    }

    LaunchedEffect(sourceFile) {
        playing = false
        playerReady = false
        positionMs = 0L
        runCatching { player.reset() }
        val file = sourceFile ?: return@LaunchedEffect
        val prepared = withContext(Dispatchers.IO) {
            runCatching {
                player.setDataSource(file.absolutePath)
                player.prepare()
                true
            }.getOrDefault(false)
        }
        if (prepared) {
            playerReady = true
        } else {
            toast(context, "试听准备失败（文件可能不是可播放音频）")
        }
    }

    LaunchedEffect(playing, sourceFile) {
        if (!playing) return@LaunchedEffect
        while (playing) {
            val pos = runCatching { player.currentPosition.toLong() }.getOrDefault(0L)
            positionMs = pos
            val endMs = endSec * 1000L
            if (endMs > 0 && pos >= endMs) {
                runCatching { player.pause() }
                runCatching { player.seekTo(startSec * 1000) }
                positionMs = startSec * 1000L
                playing = false
                break
            }
            delay(50)
        }
    }

    fun pausePreview() {
        if (playing) {
            runCatching { player.pause() }
            playing = false
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            loading = true
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    pausePreview()
                    val displayName = queryDisplayName(context, uri)
                        ?: uri.lastPathSegment?.substringAfterLast('/')
                        ?: "audio"
                    val ext = extensionFor(context, uri, displayName)
                    val dir = File(context.cacheDir, "sound_work").apply { mkdirs() }
                    val dst = File(dir, "source_${System.currentTimeMillis()}.$ext")
                    val input = context.contentResolver.openInputStream(uri)
                        ?: error("读不到这个文件")
                    input.use { src -> dst.outputStream().use { out -> src.copyTo(out) } }
                    val audioInfo = SoundWorkshop.inspect(dst)
                        ?: error("无法解析音频（格式不支持？）")
                    Triple(dst, displayName, audioInfo)
                }
            }
            loading = false
            result.onSuccess { (dst, name, audioInfo) ->
                sourceFile = dst
                sourceName = name
                info = audioInfo
                startSec = 0
                val durationSec = ceil(audioInfo.durationMs / 1000.0).toInt().coerceAtLeast(1)
                endSec = durationSec
            }.onFailure {
                toast(context, "读取音频失败：${it.message ?: "未知错误"}")
            }
        }
    }

    fun withClip(label: String, after: (File, String) -> String) {
        val src = sourceFile
        if (src == null) {
            toast(context, "先选择一个音频文件")
            return
        }
        if (busy != null) return
        pausePreview()
        busy = label
        val startMs = startSec * 1000L
        val endMs = endSec * 1000L
        val baseName = sourceName.substringBeforeLast('.').ifBlank { "ringtone" }
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val clip = SoundWorkshop.prepareClip(
                        source = src,
                        baseName = baseName,
                        startMs = startMs,
                        endMs = endMs,
                        cacheDir = File(context.cacheDir, "sound_work"),
                    )
                    after(clip, clip.name)
                }.getOrElse { "处理失败：${it.message ?: "未知错误"}" }
            }
            busy = null
            toast(context, outcome.take(160))
        }
    }

    fun exportClip() {
        withClip("正在处理音频…") { clip, clipName ->
            val saved = SoundWorkshop.saveToOutput(
                context,
                clip,
                prefs.outputSub("ringtones"),
                clipName,
            )
            "已导出：${saved.displayPath}"
        }
    }

    fun setRing(kind: RingKind) {
        withClip("正在生成${kind.label}铃声…") { clip, clipName ->
            val saved = SoundWorkshop.saveToOutput(
                context,
                clip,
                prefs.outputSub("ringtones"),
                clipName,
            )
            SoundWorkshop.setAsDefault(context, saved, kind)
        }
    }

    fun installCharging() {
        withClip("正在写入充电提示音…") { clip, _ ->
            val message = SoundWorkshop.installChargingSound(clip)
            moduleReload++
            message
        }
    }

    fun removeCharging() {
        if (busy != null) return
        busy = "正在移除充电提示音…"
        scope.launch {
            val message = withContext(Dispatchers.IO) {
                runCatching { SoundWorkshop.removeChargingSound() }
                    .getOrElse { "移除失败：${it.message ?: "未知错误"}" }
            }
            busy = null
            moduleReload++
            toast(context, message.take(160))
        }
    }

    val audio = info
    val durationMs = audio?.durationMs ?: 0L
    val durationSec = ceil(durationMs / 1000.0).toInt().coerceAtLeast(1)
    val canTrim = audio != null && durationMs >= 1000L
    val startMs = startSec * 1000L
    val endMs = endSec * 1000L

    PrismScaffold(
        title = "铃声工坊",
        subtitle = busy ?: when {
            loading -> "正在读取音频…"
            sourceFile == null -> "截取音频，设为来电 / 通知 / 闹钟铃声"
            else -> "试听、截取并导出或设为系统铃声"
        },
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxHelpButton(
                ToolHelp(
                    title = "铃声工坊",
                    sections = listOf(
                        helpText(
                            "截取在本地离线转码为 AAC / M4A（整段则保留原格式）；" +
                                "设铃声通过 root 写入 Settings.System，" +
                                "无 root 且有「修改系统设置」权限时退回 RingtoneManager。" +
                                "充电提示音模块重启后生效，可随时移除还原。",
                        ),
                    ),
                ),
            )
            PrismBarButton(onClick = { exportClip() }) {
                MochiLucideIcon(
                    name = "download",
                    contentDescription = "导出音频",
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
                    padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    val file = sourceFile
                    if (file == null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            MochiLucideIcon(
                                name = "audio-lines",
                                contentDescription = null,
                                tint = colors.onSurfaceVariant,
                                size = 22.dp,
                                modifier = Modifier.size(36.dp),
                            )
                            Spacer(Modifier.size(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "还没有选择音频",
                                    style = PrismType.BodyEmphasized,
                                    color = colors.onSurface,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    "支持 MP3 / FLAC / M4A / OGG / WAV 等可解码音频",
                                    style = PrismType.Footnote,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        Text(
                            text = sourceName,
                            style = PrismType.BodyEmphasized,
                            color = colors.onSurface,
                            maxLines = 2,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (durationMs > 0) {
                                "时长 ${formatDurationMs(durationMs)} · ${audio?.sampleRate ?: 0} Hz · " +
                                    "${audio?.channels ?: 0} 声道 · ${audio?.mime?.substringAfter('/') ?: "音频"}"
                            } else {
                                "时长未知（仍可整段导出，但不能裁剪）"
                            },
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(10.dp))
                        TrimTimeline(
                            durationMs = durationMs,
                            startMs = startMs,
                            endMs = endMs,
                            positionMs = positionMs,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${formatDurationMs(positionMs)} / ${formatDurationMs(endMs)} · 已选 ${formatDurationMs(endMs - startMs)}",
                            style = PrismType.Caption1,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }

            if (loading) {
                item { BoxLoadingHint("正在读取音频文件…") }
            }

            item {
                PrismButtonRow(Modifier.padding(vertical = 6.dp)) {
                    if (sourceFile == null) {
                        PrismButton(
                            text = "选择音频",
                            onClick = { if (!loading) picker.launch("audio/*") },
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        PrismTonalButton(
                            text = "换一个",
                            onClick = { if (!loading && busy == null) picker.launch("audio/*") },
                            modifier = Modifier.weight(1f),
                        )
                        PrismButton(
                            text = if (playing) "暂停试听" else "试听选中段",
                            enabled = playerReady && endSec > startSec,
                            onClick = {
                                if (playing) {
                                    pausePreview()
                                } else if (playerReady) {
                                    val s = startSec * 1000
                                    val e = endSec * 1000
                                    runCatching {
                                        if (player.currentPosition < s || player.currentPosition >= e) {
                                            player.seekTo(s)
                                        }
                                        player.start()
                                    }.onSuccess {
                                        playing = true
                                        positionMs = player.currentPosition.toLong()
                                    }.onFailure {
                                        toast(context, "播放失败：${it.message ?: "未知错误"}")
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            if (sourceFile != null) {
                item {
                    PrismSectionHeader("截取范围")
                    PrismCard(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        padding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                    ) {
                        if (!canTrim) {
                            Text(
                                text = "读取不到音频时长，按整段处理，暂时不能裁剪。",
                                style = PrismType.Footnote,
                                color = colors.onSurfaceVariant,
                            )
                        } else {
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "开始",
                                    style = PrismType.Body,
                                    color = colors.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                NumberStepper(
                                    value = startSec,
                                    onChange = { value ->
                                        val next = value.coerceIn(0, (endSec - 1).coerceAtLeast(0))
                                        startSec = next
                                        pausePreview()
                                        runCatching { player.seekTo(next * 1000) }
                                        positionMs = next * 1000L
                                    },
                                    step = 1,
                                    minValue = 0,
                                    maxValue = (endSec - 1).coerceAtLeast(0),
                                    suffix = "s",
                                )
                            }
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "结束",
                                    style = PrismType.Body,
                                    color = colors.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                NumberStepper(
                                    value = endSec,
                                    onChange = { value ->
                                        val next = value.coerceIn(startSec + 1, durationSec)
                                        endSec = next
                                        pausePreview()
                                    },
                                    step = 1,
                                    minValue = (startSec + 1).coerceAtMost(durationSec),
                                    maxValue = durationSec,
                                    suffix = "s",
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "将导出 ${formatDurationMs(startSec * 1000L)} – ${formatDurationMs(endSec * 1000L)}" +
                                    if (startSec == 0 && endSec >= durationSec) "（整段，保留原格式）" else "（裁剪为 M4A/AAC）",
                                style = PrismType.Footnote,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                    PrismButtonRow(Modifier.padding(vertical = 6.dp)) {
                        PrismTonalButton(
                            text = "整段",
                            enabled = true,
                            onClick = {
                                startSec = 0
                                endSec = durationSec
                                pausePreview()
                                runCatching { player.seekTo(0) }
                                positionMs = 0L
                            },
                            modifier = Modifier.weight(1f),
                        )
                        PrismTonalButton(
                            text = "导出到文件",
                            enabled = busy == null,
                            onClick = { exportClip() },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                item {
                    PrismSectionHeader("设为本机铃声")
                    PrismCard(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        padding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                    ) {
                        Text(
                            text = "生成当前选段并复制到输出目录的 ringtones 文件夹，再写入系统默认铃声设置。" +
                                "通话 / 通知 / 闹钟可分别设置。",
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        RingKind.entries.forEach { kind ->
                            PrismTonalButton(
                                text = kind.label,
                                enabled = busy == null,
                                onClick = { setRing(kind) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                item {
                    PrismSectionHeader("充电提示音")
                    PrismCard(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        padding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                    ) {
                        val installed = moduleInstalled
                        Text(
                            text = when (installed) {
                                null -> "正在检测充电提示音模块…"
                                true -> "当前已安装 box_sound 模块（systemless，不写系统分区）。"
                                false -> "未安装模块。写入后会生成 /data/adb/modules/box_sound，重启生效。"
                            },
                            style = PrismType.Footnote,
                            color = if (installed == true) colors.primary else colors.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "取当前选段写入 system/media/audio/ui/ChargingStarted.ogg；源文件是 Ogg 时兼容性最好。",
                            style = PrismType.Caption1,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        PrismTonalButton(
                            text = if (moduleInstalled == true) "重新写入" else "写入模块",
                            enabled = busy == null,
                            onClick = { installCharging() },
                            modifier = Modifier.weight(1f),
                        )
                        PrismTonalButton(
                            text = "移除模块",
                            enabled = busy == null && moduleInstalled == true,
                            onClick = { removeCharging() },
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

@Composable
private fun TrimTimeline(
    durationMs: Long,
    startMs: Long,
    endMs: Long,
    positionMs: Long,
) {
    val colors = LocalPrismColors.current
    Canvas(Modifier.fillMaxWidth().height(22.dp)) {
        val barH = 8.dp.toPx()
        val top = (size.height - barH) / 2f
        drawRoundRect(
            color = colors.onSurface.copy(alpha = 0.10f),
            topLeft = Offset(0f, top),
            size = Size(size.width, barH),
            cornerRadius = CornerRadius(barH / 2f, barH / 2f),
        )
        if (durationMs > 0L) {
            val sx = (startMs.toFloat() / durationMs * size.width).coerceIn(0f, size.width)
            val ex = (endMs.toFloat() / durationMs * size.width).coerceIn(sx, size.width)
            drawRoundRect(
                color = colors.primary,
                topLeft = Offset(sx, top),
                size = Size((ex - sx).coerceAtLeast(2f), barH),
                cornerRadius = CornerRadius(barH / 2f, barH / 2f),
            )
            val px = (positionMs.toFloat() / durationMs * size.width).coerceIn(0f, size.width)
            drawCircle(
                color = colors.onSurface,
                radius = 5.dp.toPx(),
                center = Offset(px, size.height / 2f),
            )
        }
    }
}

private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
}.getOrNull()

private fun extensionFor(context: Context, uri: Uri, displayName: String): String {
    BoxFiles.extensionOf(displayName).takeIf { it.isNotEmpty() }?.let { return it }
    val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty()
    val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
    if (!ext.isNullOrBlank()) return ext
    return when {
        mime.startsWith("audio/mpeg") -> "mp3"
        mime.startsWith("audio/mp4") || mime.contains("m4a") -> "m4a"
        mime.startsWith("audio/ogg") -> "ogg"
        mime.startsWith("audio/flac") -> "flac"
        mime.startsWith("audio/wav") || mime.startsWith("audio/x-wav") -> "wav"
        else -> "m4a"
    }
}

private fun formatDurationMs(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%d:%02d", m, s)
}
