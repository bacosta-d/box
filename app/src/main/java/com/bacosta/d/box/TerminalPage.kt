package com.bacosta.d.box

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.LocalPrismSurface
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismType
import io.github.prism.ui.PrismSheetHeader
import java.io.BufferedWriter
import java.io.OutputStreamWriter

@Composable
fun TerminalPage(onBack: () -> Unit) {
    val colors = LocalPrismColors.current
    val surfaceFill = LocalPrismSurface.current.next.colorOf(colors)
    val context = LocalContext.current
    val prefs = remember { BoxPrefs(context) }

    val lines = remember { mutableStateListOf<String>() }
    val history = remember {
        mutableStateListOf<String>().apply { addAll(prefs.terminalHistory) }
    }
    var input by remember { mutableStateOf("") }
    var ready by remember { mutableStateOf(false) }
    var histOffset by remember { mutableIntStateOf(0) }
    var showHistory by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val main = remember { Handler(Looper.getMainLooper()) }
    val session = remember {
        ShellSession(
            onLine = { line -> main.post { lines.add(line) } },
            onExit = {
                main.post {
                    ready = false
                    lines.add("[shell 已退出]")
                }
            },
        )
    }

    DisposableEffect(Unit) {
        val ok = session.start()
        ready = ok
        if (ok) {
            lines.add("# root shell 已连接（uid 0）。cd 等状态会保留，清屏不会退出 shell。")
            lines.add("# 支持 adb 写法：adb shell pm list packages 会自动去掉前缀执行。")
        } else {
            lines.add("# 无法启动 su：请确认 KernelSU / Magisk 已授权「自用工具箱」。")
        }
        onDispose { session.close() }
    }

    LaunchedEffect(lines.size) {
        if (lines.isNotEmpty()) {
            listState.animateScrollToItem(lines.size - 1)
        }
    }

    fun pushHistory(cmd: String) {
        if (history.lastOrNull() != cmd) {
            history.add(cmd)
            if (history.size > 50) history.removeAt(0)
            prefs.terminalHistory = history.toList()
        }
    }

    fun submit() {
        val raw = input.trim()
        if (raw.isEmpty()) return
        input = ""
        histOffset = 0
        lines.add("❯ $raw")
        pushHistory(raw)
        if (!ready) {
            lines.add("shell 未连接，无法执行。")
            return
        }
        val normalized = AdbCompat.normalize(raw)
        if (normalized.command == null) {
            normalized.note?.let { lines.add("# $it") }
            return
        }
        if (normalized.note != null) lines.add("# ${normalized.note}")
        if (normalized.command != raw) lines.add("→ ${normalized.command}")
        session.run(normalized.command)
    }

    fun historyPrev() {
        if (history.isEmpty()) return
        histOffset = (histOffset + 1).coerceAtMost(history.size)
        input = history[history.size - histOffset]
    }

    fun historyNext() {
        if (histOffset <= 0) return
        histOffset--
        input = if (histOffset == 0) "" else history[history.size - histOffset]
    }

    PrismScaffold(
        title = "终端",
        subtitle = if (ready) "uid 0 · 直连 su" else "su 未连接",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            PrismBarButton(onClick = {
                lines.clear()
                lines.add("# 已清屏")
            }) {
                Icon(
                    Icons.Rounded.DeleteSweep,
                    contentDescription = "清屏",
                    tint = colors.onSurface,
                    modifier = Modifier.size(21.dp),
                )
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = padding.calculateTopPadding() + 4.dp,
                    bottom = 12.dp,
                ),
            ) {
                // 终端输出里同样的行会出现多次，内容不能当 key（会重复）。
                // 行号在列表尾部追加、不重排，所以用索引做 key 是安全的。
                itemsIndexed(lines, key = { index, _ -> index }) { _, line ->
                    Text(
                        text = line,
                        style = PrismType.Caption1.copy(fontFamily = FontFamily.Monospace),
                        color = when {
                            line.startsWith("❯") -> colors.primary
                            line.startsWith("→") || line.startsWith("#") -> colors.onSurfaceVariant
                            else -> colors.onSurface
                        },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    )
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PrismPressSurface(
                    shape = CircleShape,
                    modifier = Modifier.size(40.dp),
                    delay = false,
                    onClick = { showHistory = true },
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.History,
                            contentDescription = "命令历史",
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                }
                Spacer(Modifier.width(4.dp))
                Box(
                    Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(surfaceFill)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    if (input.isEmpty()) {
                        Text(
                            text = "输入命令，回车执行",
                            style = PrismType.Body.copy(fontFamily = FontFamily.Monospace),
                            color = colors.onSurfaceVariant,
                        )
                    }
                    BasicTextField(
                        value = input,
                        onValueChange = {
                            input = it
                            histOffset = 0
                        },
                        singleLine = true,
                        textStyle = PrismType.Body.copy(
                            fontFamily = FontFamily.Monospace,
                            color = colors.onSurface,
                        ),
                        cursorBrush = SolidColor(colors.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { submit() }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                when (event.key) {
                                    Key.DirectionUp -> {
                                        historyPrev()
                                        true
                                    }
                                    Key.DirectionDown -> {
                                        historyNext()
                                        true
                                    }
                                    else -> false
                                }
                            },
                    )
                }
                Spacer(Modifier.width(8.dp))
                PrismBarButton(onClick = { submit() }) {
                    Icon(
                        Icons.Rounded.Send,
                        contentDescription = "执行",
                        tint = colors.primary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }

    if (showHistory) {
        PrismModalSheet(
            onDismissRequest = { showHistory = false },
            skipPartiallyExpanded = true,
        ) {
            Column(Modifier.fillMaxWidth()) {
                PrismSheetHeader(title = "命令历史")
                if (history.isEmpty()) {
                    BoxGroupNote("还没有执行过命令。")
                } else {
                    val commands = history.reversed()
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                        item {
                            PrismListGroup {
                                commands.forEachIndexed { index, cmd ->
                                    PrismListRow(
                                        title = cmd,
                                        showDivider = index != commands.lastIndex,
                                        onClick = {
                                            input = cmd
                                            histOffset = 0
                                            showHistory = false
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.size(16.dp))
            }
        }
    }
}

/** adb 写法到本机 shell 的转换。 */
private object AdbCompat {
    data class Result(val command: String?, val note: String?)

    private val globalOption = Regex("^-([sHtP])\\s+\\S+\\s*")

    fun normalize(raw: String): Result {
        val trimmed = raw.trim()
        val isAdb = trimmed == "adb" || trimmed.startsWith("adb ")
        if (!isAdb) return Result(trimmed, null)

        var rest = trimmed.removePrefix("adb").trim()
        while (true) {
            val m = globalOption.matchAt(rest, 0) ?: break
            rest = rest.substring(m.range.last + 1).trim()
        }
        if (rest.isEmpty()) {
            return Result(null, "adb 是 PC 端客户端；这里已经是 root shell，直接输入命令即可。")
        }
        val sub = rest.substringBefore(' ').lowercase()
        val args = rest.substringAfter(' ', "").trim()
        return when (sub) {
            "shell" -> if (args.isEmpty()) {
                Result(null, "已经在这个 root shell 里，直接输入命令即可。")
            } else {
                Result(args, "已去掉 adb shell 前缀")
            }
            "install" -> if (args.isEmpty()) {
                Result(null, "用法：adb install <apk 路径>")
            } else {
                Result("pm install -r $args", "已转换为 pm install -r")
            }
            "uninstall" -> if (args.isEmpty()) {
                Result(null, "用法：adb uninstall <包名>")
            } else {
                Result("pm uninstall $args", "已转换为 pm uninstall")
            }
            "push", "pull" -> if (args.isEmpty()) {
                Result(null, "用法：adb push/pull <源> <目标>")
            } else {
                Result("cp $args", "手机和电脑都是本机，已转换为 cp")
            }
            "logcat" -> Result(if (args.isEmpty()) "logcat -d" else "logcat $args", "已去掉 adb 前缀")
            "reboot" -> Result("reboot $args".trim(), "已转换为 reboot")
            "devices" -> Result(null, "本机没有 adb 设备：adb 是 PC 端工具。")
            "root" -> Result(null, "当前已经是 uid 0，不需要 adb root。")
            "unroot" -> Result(null, "这里不支持 adb unroot。")
            "wait-for-device", "start-server", "kill-server" ->
                Result(null, "本机不需要 adb 服务端操作。")
            "forward", "reverse" ->
                Result(null, "adb forward/reverse 依赖 adb 服务端；可用 socat 或直接访问本机端口。")
            else -> Result(null, "不认识的 adb 子命令：$sub")
        }
    }
}

/**
 * 持久的 root shell：写命令后追加一个结束标记，
 * 读线程按行送回输出，遇到标记就认为本条命令结束。
 */
private class ShellSession(
    private val onLine: (String) -> Unit,
    private val onExit: () -> Unit,
) {
    private var process: Process? = null
    private var writer: BufferedWriter? = null

    @Volatile
    private var closed = false

    fun start(): Boolean = runCatching {
        val p = ProcessBuilder("su").redirectErrorStream(true).start()
        process = p
        writer = BufferedWriter(OutputStreamWriter(p.outputStream))
        Thread {
            runCatching {
                p.inputStream.bufferedReader().useLines { seq ->
                    seq.forEach { line ->
                        if (!line.startsWith(MARKER)) onLine(line)
                    }
                }
            }
            if (!closed) onExit()
        }.apply {
            isDaemon = true
            name = "box-shell-reader"
        }.start()
        true
    }.getOrDefault(false)

    fun run(cmd: String) {
        val w = writer ?: return
        runCatching {
            w.write(cmd)
            w.write("\n")
            w.write("echo $MARKER\n")
            w.flush()
        }
    }

    fun close() {
        closed = true
        runCatching {
            writer?.write("exit\n")
            writer?.flush()
        }
        runCatching { process?.destroy() }
        process = null
        writer = null
    }

    private companion object {
        const val MARKER = "__BOX_CMD_END__"
    }
}
