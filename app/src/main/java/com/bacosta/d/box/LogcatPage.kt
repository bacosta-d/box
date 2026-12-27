package com.bacosta.d.box

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxShell
import io.github.prism.ui.LocalPrismColors
import com.bacosta.d.box.core.BoxFormat
import com.bacosta.d.box.core.BoxPaths
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.basic.Text
import io.github.prism.ui.PrismBarButton
import androidx.compose.foundation.layout.size
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Logcat 实时查看：按级别 / 关键字过滤，支持暂停、清空、导出。
 *
 * 与「系统异常日志」互补：那边是 dropbox / tombstone 的历史崩溃记录，
 * 这里是正在发生的 logcat 流。读取走 `logcat -v threadtime`，
 * 没 root 时退回本应用自己的进程（Android 11+ 普通应用只能读自己的日志）。
 */
@Composable
fun LogcatPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    val lines = remember { mutableStateListOf<String>() }
    var keyword by remember { mutableStateOf("") }
    var minLevel by remember { mutableStateOf("I") }
    var running by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var process by remember { mutableStateOf<Process?>(null) }
    var gen by remember { mutableStateOf(0) }

    val levels = listOf("V", "D", "I", "W", "E")

    fun matches(line: String): Boolean {
        val level = lineLevel(line)
        if (levels.indexOf(level) < levels.indexOf(minLevel)) return false
        val q = keyword.trim()
        if (q.isEmpty()) return true
        return line.contains(q, ignoreCase = true)
    }

    fun start() {
        gen++
        running = true
        error = null
        note = "连接 logcat…"
    }

    fun stop() {
        running = false
        runCatching { process?.destroy() }
        process = null
        note = "已暂停"
    }

    // 每次开始 / 重启都新开一个 logcat 进程，读线程按行追加到列表。
    LaunchedEffect(gen) {
        if (!running) return@LaunchedEffect
        val proc = withContext(Dispatchers.IO) {
            val root = BoxShell.exec("id -u", 5_000).output.trim() == "0"
            val cmd = if (root) {
                "logcat -v threadtime -T 300"
            } else {
                "logcat -v threadtime --pid=${android.os.Process.myPid()} -T 300"
            }
            // 有 root 用 root 起（可读全部应用）；没有 root 直接起普通 logcat，避免卡在 su 授权弹窗。
            if (root) BoxShell.start(cmd) else BoxShell.startDirect("sh", "-c", cmd)
        }
        if (proc == null) {
            error = "无法启动 logcat（root 未授权或系统没有 logcat 命令）"
            running = false
            return@LaunchedEffect
        }
        process = proc
        note = "实时读取中…"
        val reader = Thread {
            runCatching {
                proc.inputStream.bufferedReader().useLines { seq ->
                    seq.forEach { line ->
                        if (lines.size > 3000) lines.removeRange(0, 500)
                        lines.add(line)
                    }
                }
            }
        }.apply { isDaemon = true; name = "box-logcat-reader"; start() }
        // 页面离开时进程会被 stop / DisposableEffect 收尾
        try {
            while (isActive && running) {
                delay(200)
                if (!proc.isAlive) break
            }
        } finally {
            runCatching { proc.destroy() }
        }
    }

    DisposableEffect(Unit) {
        onDispose { runCatching { process?.destroy() } }
    }

    val shown = remember(lines.size, keyword, minLevel) {
        lines.toList().filter { matches(it) }.takeLast(1500)
    }

    fun export() {
        val text = shown.joinToString("\n")
        if (text.isBlank()) {
            note = "当前没有可导出的日志"
            return
        }
        scope.launch {
            val msg = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = BoxPaths.sub(context, "logcat")
                    val name = "logcat_${BoxFormat.timestamp()}.txt"
                    val tmp = File(context.cacheDir, name)
                    tmp.writeText(text)
                    val out = Root.exec(
                        "mkdir -p ${BoxShell.quote(dir)} && cp -f ${BoxShell.quote(tmp.absolutePath)} " +
                            "${BoxShell.quote("$dir/$name")} && chown 1023:1023 ${BoxShell.quote("$dir/$name")} " +
                            "&& echo OK",
                        20_000,
                    )
                    tmp.delete()
                    if (out.contains("OK")) "${BoxPaths.displayPath(dir)}/$name" else null
                }.getOrNull()
            }
            note = msg?.let { "已导出 $it" } ?: "导出失败（需要 root 写输出目录）"
        }
    }

    PrismScaffold(
        title = "Logcat 实时日志",
        subtitle = "${shown.size} 行 · ${if (running) "运行中" else "已暂停"}",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            PrismBarButton(onClick = { if (running) stop() else start() }) {
                MochiLucideIcon(
                    name = if (running) "pause" else "play",
                    contentDescription = if (running) "暂停" else "继续",
                    tint = colors.onSurface,
                    size = 22.dp,
                    modifier = Modifier.size(22.dp),
                )
            }
            PrismBarButton(onClick = { export() }) {
                MochiLucideIcon(
                    name = "download",
                    contentDescription = "导出日志",
                    tint = colors.onSurface,
                    size = 22.dp,
                    modifier = Modifier.size(22.dp),
                )
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
                .padding(horizontal = 16.dp),
        ) {
            PrismSearchField(
                value = keyword,
                onValueChange = { keyword = it },
                placeholder = "按包名 / TAG / 关键字过滤",
                modifier = Modifier.padding(vertical = 6.dp),
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                levels.forEach { level ->
                    PrismChip(
                        text = level,
                        selected = minLevel == level,
                        onClick = { minLevel = level },
                    )
                }
                PrismChip(text = "清空", selected = false, onClick = { lines.clear() })
            }
            val err = error
            if (err != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = err,
                    style = PrismType.Footnote,
                    color = colors.error,
                )
            }
            if (note.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(text = note, style = PrismType.Caption2, color = colors.onSurfaceVariant)
            }
            Spacer(Modifier.height(8.dp))
            if (shown.isEmpty()) {
                BoxEmptyState(
                    title = "还没有日志",
                    message = if (running) "等待 logcat 输出，或调整过滤条件" else "点右上角播放按钮继续",
                )
            } else {
                LazyColumn(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.onSurface.copy(alpha = 0.04f)),
                    contentPadding = PaddingValues(10.dp),
                ) {
                    items(shown) { line ->
                        Text(
                            text = line,
                            style = PrismType.Caption2.copy(fontFamily = FontFamily.Monospace),
                            color = levelColor(lineLevel(line), colors),
                            modifier = Modifier.padding(vertical = 1.dp),
                        )
                    }
                }
            }
        }
    }
}

/** threadtime 格式：`MM-DD HH:MM:SS.mmm PID TID L TAG: msg`，第 5 段是级别。 */
private fun lineLevel(line: String): String {
    val parts = line.trim().split(' ')
    return parts.getOrNull(4)?.takeIf { it.length == 1 && it[0] in "VDIWEFA" } ?: "I"
}

private fun levelColor(level: String, colors: io.github.prism.ui.PrismColors) = when (level) {
    "E", "F" -> colors.error
    "W" -> colors.warning
    "D", "V" -> colors.onSurfaceVariant
    else -> colors.onSurface
}
