package com.bacosta.d.box

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.Base64
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import ui.feice.mochi.basic.Text
import com.bacosta.d.box.clip.ClipWatchService
import kotlinx.coroutines.delay
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.repeatOnLifecycle
import com.bacosta.d.box.core.BoxFormat
import com.bacosta.d.box.core.BoxPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.withContext
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 剪贴板与文本工具：读当前剪贴板、保留最近 20 条历史，
 * 再对文本做 JSON / Base64 / URL 这些日常处理。
 *
 * 剪贴板只在页面处于前台时读取（Android 10+ 的限制），不会在后台偷偷抓。
 */
@Composable
fun ClipTextPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val prefs = remember { BoxPrefs(context) }
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var output by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }
    var history by remember { mutableStateOf(prefs.clipHistory) }
    var watching by remember { mutableStateOf(prefs.clipWatch || ClipWatchService.running) }
    var watchNote by remember { mutableStateOf<String?>(null) }
    var qrBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var qrNote by remember { mutableStateOf<String?>(null) }
    // 从相册选一张二维码图片识别内容（zxing MultiFormatReader）
    val scanPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val decoded = withContext(Dispatchers.IO) {
                QrCode.decode(context, uri)
            }
            if (decoded == null) {
                qrNote = "没有识别到二维码 / 条形码"
            } else {
                input = decoded
                output = ""
                note = "已从图片识别出 ${decoded.length} 个字符"
            }
        }
    }


    // 服务在后台写历史，页面定时同步一次，复制完立刻能看到。
    // 只在页面可见时轮询：退到后台后不再每 1.5 秒唤醒主线程。
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            while (true) {
                delay(1500)
                val latest = prefs.clipHistory
                if (latest != history) history = latest
                val running = ClipWatchService.running
                if (running != watching) watching = running
            }
        }
    }

    fun clipboard(): ClipboardManager? =
        context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager

    fun readClipboard() {
        val text = runCatching {
            clipboard()?.primaryClip?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)?.coerceToText(context)?.toString()
        }.getOrNull()
        if (text.isNullOrBlank()) {
            note = "剪贴板是空的，或系统不允许读取"
            return
        }
        input = text
        output = ""
        history = (listOf(text) + history.filter { it != text }).take(20)
        prefs.clipHistory = history
        note = "已读取 ${text.length} 个字符"
    }

    fun writeClipboard(text: String) {
        if (text.isEmpty()) return
        runCatching {
            clipboard()?.setPrimaryClip(ClipData.newPlainText("box", text))
        }
        note = "已复制 ${text.length} 个字符"
    }

    fun applyTransform(transform: (String) -> String) {
        if (input.isEmpty()) {
            note = "先输入或粘贴一段文本"
            return
        }
        runCatching { transform(input) }
            .onSuccess {
                output = it
                note = null
            }
            .onFailure { note = "处理失败：${it.message ?: it}" }
    }

    PrismScaffold(
        title = "剪贴板与文本",
        subtitle = "历史 ${history.size} 条",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxHelpButton(
                ToolHelp(
                    title = "剪贴板与文本",
                    sections = listOf(
                        helpText(
                            "历史只存在本机，最多 50 条。Android 10+ 默认只允许前台读剪贴板，" +
                                "开启「后台采集」后别的应用复制的文字也会记下来，关闭时复位。",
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
            item { PrismSectionHeader("采集", first = true) }
            item {
                PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = if (watching) "后台采集已开启" else "后台采集未开启",
                                style = PrismType.Headline,
                                color = colors.onSurface,
                            )
                            Text(
                                text = if (watching) {
                                    "别的应用复制的文字也会记下来，只存本机"
                                } else {
                                    "只在前台读剪贴板；开启后跨应用记录"
                                },
                                style = PrismType.Caption2,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        PrismTonalButton(
                            text = if (watching) "关闭" else "开启",
                            onClick = {
                                if (watching) {
                                    ClipWatchService.stop(context)
                                    Root.exec(
                                        "appops set ${context.packageName} READ_CLIPBOARD default",
                                        8_000,
                                    )
                                    prefs.clipWatch = false
                                    watching = false
                                    watchNote = "已关闭后台采集，权限已复位"
                                } else {
                                    Root.exec(
                                        "appops set ${context.packageName} READ_CLIPBOARD allow",
                                        8_000,
                                    )
                                    val check = Root.exec(
                                        "appops get ${context.packageName} READ_CLIPBOARD",
                                        8_000,
                                    )
                                    ClipWatchService.start(context)
                                    prefs.clipWatch = true
                                    watching = true
                                    watchNote = if (check.contains("allow")) {
                                        "已开启，后台可读取剪贴板"
                                    } else {
                                        "服务已启动，但 appops 没生效（可能没 root），只在页面里采集"
                                    }
                                }
                            },
                        )
                    }
                    val hint = watchNote
                    if (hint != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(text = hint, style = PrismType.Caption2, color = colors.onSurfaceVariant)
                    }
                }
            }

            item { PrismSectionHeader("文本") }
            item {
                PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    TextArea(
                        value = input,
                        onValueChange = { input = it },
                        placeholder = "粘贴或输入文本…",
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PrismChip("粘贴", false, onClick = { readClipboard() })
                        PrismChip("清空", false, onClick = {
                            input = ""
                            output = ""
                            note = null
                        })
                        PrismChip("复制输入", false, onClick = { writeClipboard(input) })
                        PrismChip("复制结果", false, onClick = { writeClipboard(output) })
                    }
                }
            }

            item {
                PrismSectionHeader("处理", caption = "结果写到下方")
            }
            item {
                PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PrismChip("JSON 美化", false, onClick = { applyTransform(::prettyJson) })
                        PrismChip("JSON 压缩", false, onClick = { applyTransform(::minifyJson) })
                        PrismChip("Base64 编码", false, onClick = {
                            applyTransform {
                                Base64.encodeToString(it.toByteArray(), Base64.NO_WRAP)
                            }
                        })
                        PrismChip("Base64 解码", false, onClick = {
                            applyTransform {
                                String(Base64.decode(it.trim(), Base64.DEFAULT))
                            }
                        })
                        PrismChip("URL 编码", false, onClick = {
                            applyTransform { URLEncoder.encode(it, "UTF-8") }
                        })
                        PrismChip("URL 解码", false, onClick = {
                            applyTransform { URLDecoder.decode(it, "UTF-8") }
                        })
                        PrismChip("去空白", false, onClick = {
                            applyTransform { text -> text.lines().joinToString("\n") { it.trim() }.trim() }
                        })
                        PrismChip("去空行", false, onClick = {
                            applyTransform { text -> text.lines().filter { it.isNotBlank() }.joinToString("\n") }
                        })
                        PrismChip("转大小写", false, onClick = {
                            applyTransform { text ->
                                if (text.any { it.isUpperCase() }) text.lowercase() else text.uppercase()
                            }
                        })
                        PrismChip("行首加序号", false, onClick = {
                            applyTransform { text ->
                                text.lines().mapIndexedNotNull { index, line ->
                                    if (line.isBlank()) null else "${index + 1}. $line"
                                }.joinToString("\n")
                            }
                        })
                        PrismChip("提取链接", false, onClick = {
                            applyTransform { text ->
                                Regex("""https?://[^\s"'<>]+""").findAll(text)
                                    .joinToString("\n") { it.value }
                            }
                        })
                        PrismChip("MD5", false, onClick = {
                            applyTransform { text -> digest(text, "MD5") }
                        })
                        PrismChip("SHA-1", false, onClick = {
                            applyTransform { text -> digest(text, "SHA-1") }
                        })
                        PrismChip("SHA-256", false, onClick = {
                            applyTransform { text -> digest(text, "SHA-256") }
                        })
                        PrismChip("时间戳", false, onClick = {
                            val now = Date()
                            output = "秒：${now.time / 1000}\n毫秒：${now.time}\n" +
                                "时间：${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(now)}"
                            note = "已生成当前时间戳"
                        })
                    }
                    Spacer(Modifier.height(10.dp))
                    if (output.isEmpty()) {
                        Text(
                            text = "结果会出现在这里",
                            style = PrismType.Caption2,
                            color = colors.onSurfaceVariant,
                        )
                    } else {
                        TextArea(value = output, onValueChange = {}, readOnly = true, placeholder = "")
                    }
                }
            }

            val hint = note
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
                PrismSectionHeader("二维码", caption = "把输入文本生成二维码，保存到输出目录")
            }
            item {
                PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "文本 / 链接二维码",
                                style = PrismType.Headline,
                                color = colors.onSurface,
                            )
                            Text(
                                text = "点下面按钮用当前输入生成，保存到 ${BoxPaths.displayPath(BoxPaths.sub(context, "qrcode"))}",
                                style = PrismType.Caption2,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrismChip("生成二维码", false, onClick = {
                            if (input.isBlank()) {
                                qrNote = "先在文本里输入或粘贴内容"
                                qrBitmap = null
                            } else {
                                val bmp = runCatching { QrCode.encode(input, 720) }.getOrNull()
                                qrBitmap = bmp
                                qrNote = if (bmp == null) "生成失败（内容过长或编码异常）" else "已生成，可保存到输出目录"
                            }
                        })
                        if (qrBitmap != null) {
                            PrismChip("保存图片", false, onClick = {
                                scope.launch {
                                    val noteText = runCatching {
                                        withContext(Dispatchers.IO) {
                                            QrCode.savePng(context, qrBitmap!!, BoxPaths.sub(context, "qrcode"))
                                        }
                                    }.getOrNull()
                                    qrNote = noteText?.let { "已保存到 $it" } ?: "保存失败（无 root 或存储权限）"
                                }
                            })
                        }
                        PrismChip("从相册识别", false, onClick = {
                            runCatching { scanPicker.launch("image/*") }
                                .onFailure { qrNote = "没有可用的图片选择器" }
                        })
                    }
                    if (qrBitmap != null) {
                        Spacer(Modifier.height(10.dp))
                        Image(
                            bitmap = qrBitmap!!.asImageBitmap(),
                            contentDescription = "二维码",
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 240.dp)
                                .clip(RoundedCornerShape(12.dp)),
                        )
                    }
                    val qn = qrNote
                    if (qn != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(text = qn, style = PrismType.Caption2, color = colors.onSurfaceVariant)
                    }
                }
            }

            item {
                PrismSectionHeader(
                    "剪贴板历史",
                    caption = "最近 ${history.size} 条，点一下载入",
                    trailing = {
                        if (history.isNotEmpty()) {
                            PrismTonalButton(
                                text = "清空",
                                onClick = {
                                    history = emptyList()
                                    prefs.clipHistory = emptyList()
                                },
                            )
                        }
                    },
                )
            }
            if (history.isEmpty()) {
                item {
                    BoxEmptyState(
                        title = "还没有历史",
                        message = "点上面的「粘贴」读取一次剪贴板就会记下来",
                    )
                }
            } else {
                item {
                    PrismListGroup {
                        history.forEachIndexed { index, text ->
                            PrismListRow(
                                title = text.lineSequence().first().take(60),
                                subtitle = "${text.length} 个字符",
                                showDivider = index != history.lastIndex,
                                onClick = {
                                    input = text
                                    output = ""
                                    note = null
                                },
                                trailing = {
                                    PrismTonalButton(
                                        text = "复制",
                                        onClick = { writeClipboard(text) },
                                    )
                                },
                            )
                        }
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
private fun TextArea(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    readOnly: Boolean = false,
) {
    val colors = LocalPrismColors.current
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 132.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.onSurface.copy(alpha = 0.04f))
            .padding(12.dp),
    ) {
        if (value.isEmpty() && !readOnly) {
            Text(
                text = placeholder,
                style = PrismType.Footnote,
                color = colors.onSurfaceVariant,
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            readOnly = readOnly,
            textStyle = PrismType.Footnote.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun prettyJson(text: String): String {
    val trimmed = text.trim()
    return if (trimmed.startsWith("[")) {
        JSONArray(trimmed).toString(2)
    } else {
        JSONObject(trimmed).toString(2)
    }
}

private fun minifyJson(text: String): String {
    val trimmed = text.trim()
    return if (trimmed.startsWith("[")) {
        JSONArray(trimmed).toString()
    } else {
        JSONObject(trimmed).toString()
    }
}

private fun digest(text: String, algorithm: String): String {
    val bytes = MessageDigest.getInstance(algorithm).digest(text.toByteArray(Charsets.UTF_8))
    return bytes.joinToString("") { "%02x".format(it) }
}
