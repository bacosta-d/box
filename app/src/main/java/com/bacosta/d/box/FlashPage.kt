package com.bacosta.d.box

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismGlyphs
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSurface
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismToggleRow
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.bacosta.d.box.core.BoxPaths
import java.security.MessageDigest

private data class Partition(val name: String, val size: Long)

private data class PickedImage(val uri: Uri, val name: String, val size: Long)

@Composable
fun FlashPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var partitions by remember { mutableStateOf<List<Partition>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var version by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<Partition?>(null) }
    var image by remember { mutableStateOf<PickedImage?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var flashing by remember { mutableStateOf(false) }
    var log by remember { mutableStateOf("") }
    var mode by remember { mutableIntStateOf(0) }
    val prefs = remember { BoxPrefs(context) }
    var destDir by remember { mutableStateOf(prefs.flashDestDir) }
    var showDest by remember { mutableStateOf(false) }
    var verify by remember { mutableStateOf(true) }
    var extracting by remember { mutableStateOf(false) }
    var extractConfirm by remember { mutableStateOf(false) }
    val busy = flashing || extracting

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val picked = readPickedImage(context, uri)
            if (picked != null) {
                image = picked
                log = ""
            } else {
                toast(context, "读取镜像失败")
            }
        }
    }

    LaunchedEffect(version) {
        loading = true
        partitions = withContext(Dispatchers.IO) { loadPartitions() }
        loading = false
    }

    fun flash() {
        val img = image ?: return
        val part = selected ?: return
        if (flashing) return
        flashing = true
        log = "开始写入 ${part.name}…"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runFlash(context, img, part) { line -> log = line }
            }
            flashing = false
            log = result
            toast(context, if (result.startsWith("完成")) "刷写完成" else "刷写失败")
        }
    }

    fun extract() {
        val part = selected ?: return
        if (extracting) return
        extracting = true
        log = "开始提取 ${part.name}…"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runExtract(part, destDir, verify) { line -> log = line }
            }
            extracting = false
            log = result
            toast(context, if (result.startsWith("完成")) "提取完成" else "提取失败")
        }
    }

    PrismScaffold(
        title = "分区刷写",
        subtitle = "把镜像写入块设备",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxRefreshButton { version++ }
        },
    ) { padding ->
        val pageColor = PrismSurface.Page.colorOf(colors)
        Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = 132.dp,
            ),
        ) {
            item {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    PrismSegmentedControl(
                        options = listOf("刷写", "提取"),
                        selected = mode,
                        onSelect = { if (!busy) mode = it },
                        height = 38.dp,
                    )
                }
            }

            if (mode == 0) {
                item {
                    PrismCard(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        padding = PaddingValues(18.dp),
                        radius = PrismCorners.lg,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = image?.name ?: "未选择镜像",
                                    style = PrismType.Headline,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = image?.let { if (it.size > 0) it.size.formatBytes() else "大小未知" }
                                        ?: "选择一个 .img 文件",
                                    style = PrismType.Footnote,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            PrismButton(
                                text = "选择镜像",
                                onClick = { pick.launch(arrayOf("*/*")) },
                                leading = {
                                    Icon(
                                        Icons.Rounded.FolderOpen,
                                        contentDescription = null,
                                        tint = colors.onPrimary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                            )
                        }
                    }
                }
            } else {
                item {
                    PrismCard(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        padding = PaddingValues(18.dp),
                        radius = PrismCorners.lg,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = destDir,
                                    style = PrismType.Headline,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = selected?.let { it.name + " · " + if (it.size > 0) it.size.formatBytes() else "大小未知" }
                                        ?: "先选分区；文件按 <分区>-<时间>.img 写到上面的目录",
                                    style = PrismType.Footnote,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            PrismButton(
                                text = "更改目录",
                                onClick = { showDest = true },
                                leading = {
                                    Icon(
                                        Icons.Rounded.FolderOpen,
                                        contentDescription = null,
                                        tint = colors.onPrimary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                            )
                        }
                    }
                }
                item {
                    Spacer(Modifier.height(6.dp))
                    PrismListGroup {
                        PrismToggleRow(
                            title = "写完回读校验",
                            subtitle = "把文件再读一遍核对 MD5；大分区会多花一倍时间",
                            checked = verify,
                            onCheckedChange = { verify = it },
                            enabled = !busy,
                        )
                    }
                }
            }

            item {
                PrismSectionHeader(
                    "分区",
                    caption = when {
                        loading -> "读取 /dev/block/by-name…"
                        mode == 1 -> "${partitions.size} 个 · 点一行选中要提取的分区"
                        else -> "${partitions.size} 个分区"
                    },
                    first = true,
                )
            }
            if (!loading && partitions.isEmpty()) {
                item {
                    BoxEmptyState(
                        title = "读不到分区表",
                        message = "确认 root 已授权",
                    )
                }
            }
            // 分区列表放在一张分组卡里，行与行之间用发丝线。
            item {
                PrismListGroup {
                    partitions.forEachIndexed { index, part ->
                        PrismListRow(
                            title = part.name,
                            subtitle = if (part.size > 0) part.size.formatBytes() else "大小未知",
                            showDivider = index != partitions.lastIndex,
                            onClick = { if (!busy) selected = part },
                            trailing = if (selected?.name == part.name) {
                                {
                                    Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = "已选中",
                                        tint = colors.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            } else {
                                null
                            },
                        )
                    }
                }
            }

            item {
                Spacer(Modifier.height(8.dp))
                PrismListFooter(
                    if (mode == 0) {
                        "写入前会二次确认；默认刷完回读校验（MD5）。写错分区可能导致无法开机。"
                    } else {
                        "提取只读分区，不会改动设备；文件直接写到上面的目录，大分区注意剩余空间。"
                    },
                )
                Spacer(Modifier.height(12.dp))
            }
        }

            // 开始刷写／提取固定在底部，不用翻完 100 多个分区再回来找按钮。
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(),
            ) {
                // 24 dp 的渐隐条，下面才是实心背景，滚动内容不会糊在按钮上。
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(24.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(pageColor.copy(alpha = 0f), pageColor),
                            ),
                        ),
                )
            }
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(pageColor)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 14.dp),
            ) {
                if (log.isNotBlank()) {
                    Text(
                        text = log,
                        style = PrismType.Caption1.copy(fontFamily = FontFamily.Monospace),
                        color = colors.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                }
                PrismButton(
                    text = when {
                        flashing -> "写入中…"
                        extracting -> "提取中…"
                        mode == 0 -> "开始刷写"
                        else -> "开始提取"
                    },
                    onClick = {
                        if (busy) return@PrismButton
                        if (mode == 0) confirm = true else extractConfirm = true
                    },
                    enabled = !busy && selected != null && (mode == 1 || image != null),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    if (confirm) {
        val img = image
        val part = selected
        if (img != null && part != null) {
            PrismAlert(
                title = "刷写到 ${part.name}？",
                message = "镜像：${img.name}\n大小：${if (img.size > 0) img.size.formatBytes() else "未知"}\n" +
                    "目标：/dev/block/by-name/${part.name}\n\n" +
                    "写入错误的分区可能导致无法开机或丢失数据。",
                confirmText = "确认刷写",
                destructive = true,
                onConfirm = {
                    confirm = false
                    flash()
                },
                onDismiss = { confirm = false },
            )
        }
    }

    if (extractConfirm) {
        val part = selected
        if (part != null) {
            PrismAlert(
                title = "提取 ${part.name}？",
                message = "来源：/dev/block/by-name/${part.name}\n" +
                    "大小：${if (part.size > 0) part.size.formatBytes() else "未知"}\n" +
                    "保存到：$destDir/${part.name}-<时间>.img\n\n" +
                    "只读取分区，不会改动设备；提取过程中不要拔线或断电。",
                confirmText = "开始提取",
                onConfirm = {
                    extractConfirm = false
                    extract()
                },
                onDismiss = { extractConfirm = false },
            )
        }
    }

    if (showDest) {
        var input by remember { mutableStateOf(destDir) }
        PrismModalSheet(
            onDismissRequest = { showDest = false },
            skipPartiallyExpanded = true,
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp)) {
                Text("保存目录", style = PrismType.PageTitle, color = colors.onSurface)
                Spacer(Modifier.height(2.dp))
                Text(
                    "提取的分区直接写到这个目录，文件名 <分区>-<时间>.img",
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                PrismSearchField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = prefs.outputSub("images"),
                    height = 44.dp,
                )
                Spacer(Modifier.height(10.dp))
                PrismListGroup {
                    PrismListRow(
                        title = "下载目录（默认）",
                        subtitle = prefs.outputSub("images"),
                        showDivider = true,
                        onClick = { input = prefs.outputSub("images") },
                    )
                    PrismListRow(
                        title = "存储根目录",
                        subtitle = "/sdcard",
                        onClick = { input = "/sdcard" },
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PrismButton(
                        text = "取消",
                        onClick = { showDest = false },
                        modifier = Modifier.weight(1f),
                    )
                    PrismButton(
                        text = "保存",
                        onClick = {
                            val dir = input.trim().trimEnd('/')
                                .ifBlank { prefs.outputSub("images") }
                            if (dir.startsWith("/")) {
                                destDir = dir
                                prefs.flashDestDir = dir
                                showDest = false
                            } else {
                                toast(context, "路径要以 / 开头")
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

private fun timestamp(): String =
    java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())

/**
 * 直接以 root 把分区 dd 到文件系统里的目标文件。不走系统文件选择器：
 * 本机 DocumentsUI 保存 .img 时「保存」按钮是禁用的，而且大分区经过 SAF
 * 还会多一次进程内拷贝。进度靠轮询文件大小，dd 的统计信息落临时文件，
 * 回读校验是再读一遍分区比对 MD5。
 */
private fun runExtract(
    part: Partition,
    rawDir: String,
    verify: Boolean,
    onLog: (String) -> Unit = {},
): String {
    // 兜底目录跟随统一输出路径（设置里可改），不要写死 /sdcard
    val dir = rawDir.trim().trimEnd('/').ifBlank { BoxPaths.DEFAULT_OUTPUT_DIR + "/images" }
    if (!dir.startsWith("/")) return "保存目录要以 / 开头"
    if (dir.contains('\'') || dir.contains('\n')) return "保存目录不能包含单引号或换行"
    val path = "$dir/${part.name}-${timestamp()}.img"
    onLog("准备写入 $path")

    val mk = Root.exec("mkdir -p '$dir' && echo BOX_OK", timeoutMs = 15000)
    if (!mk.contains("BOX_OK")) return "无法创建目录 $dir\n${mk.trim()}"

    val avail = Root.exec("df -k '$dir' 2>/dev/null | tail -1", timeoutMs = 10000)
        .trim().split(Regex("\\s+")).getOrNull(3)?.toLongOrNull()?.times(1024L)
    if (avail != null && part.size > 0 && part.size > avail) {
        return "空间不足：分区 ${part.size.formatBytes()}，目录只剩 ${avail.formatBytes()}"
    }

    val errPath = "/data/local/tmp/box_extract_${System.currentTimeMillis()}.err"
    val cmd = "rm -f '$errPath'; dd if=/dev/block/by-name/${part.name} of='$path' bs=1M 2>'$errPath'; echo EXIT=$?"
    val process = runCatching {
        ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
    }.getOrNull() ?: return "无法启动 su"

    var last = -1L
    while (true) {
        val size = fileSize(path)
        if (size != last) {
            last = size
            if (size >= 0) onLog(progressLine(size, part.size))
        }
        if (!process.isAlive) break
        Thread.sleep(1200)
    }
    val out = runCatching {
        process.inputStream.bufferedReader().use { it.readText() }.trim()
    }.getOrDefault("")
    val ddOutput = runCatching {
        Root.exec("cat '$errPath'; rm -f '$errPath'", timeoutMs = 15000).trim()
    }.getOrDefault("")

    val written = fileSize(path)
    if (written < 0) return "没有生成文件 $path\n$out\n$ddOutput"
    if (part.size > 0 && written != part.size) {
        return "大小不符：分区 ${part.size.formatBytes()}，文件 ${written.formatBytes()}\n$out\n$ddOutput"
    }

    onLog("计算 MD5…")
    val md5 = lastField(Root.exec("md5sum '$path'", timeoutMs = 30 * 60_000L))
    val head = "完成：提取 ${written.formatBytes()} → $path"
    if (!verify) {
        return "$head\nMD5 ${md5.ifBlank { "未知" }}（未与分区比对）\n$ddOutput"
    }

    onLog("再读一遍分区比对 MD5…")
    val src = lastField(
        Root.exec(
            "head -c $written /dev/block/by-name/${part.name} | md5sum",
            timeoutMs = 30 * 60_000L,
        ),
    )
    return if (src.isNotEmpty() && src == md5) {
        "$head\n校验通过（MD5 $md5）\n$ddOutput"
    } else {
        "校验失败：文件 $md5，分区 $src\n$ddOutput"
    }
}

private fun fileSize(path: String): Long =
    Root.exec("stat -c %s '$path' 2>/dev/null", timeoutMs = 10000)
        .trim().toLongOrNull() ?: -1L

private fun lastField(output: String): String =
    output.trim().lineSequence().lastOrNull { it.isNotBlank() }
        ?.trim()?.substringBefore(' ')?.lowercase() ?: ""

private fun progressLine(written: Long, total: Long): String =
    if (total > 0) {
        "已提取 ${written.formatBytes()} / ${total.formatBytes()}（${written * 100 / total}%）"
    } else {
        "已提取 ${written.formatBytes()}"
    }

private fun loadPartitions(): List<Partition> {
    val out = Root.exec(
        "for f in /dev/block/by-name/*; do printf '%s|%s\\n' \"\${f##*/}\" " +
            "\"\$(blockdev --getsize64 \"\$f\" 2>/dev/null || echo 0)\"; done",
        timeoutMs = 20000,
    )
    return out.lineSequence().mapNotNull { line ->
        val parts = line.trim().split('|')
        if (parts.size != 2) return@mapNotNull null
        Partition(parts[0], parts[1].toLongOrNull() ?: 0L)
    }.sortedBy { it.name }.toList()
}

private fun readPickedImage(context: Context, uri: Uri): PickedImage? {
    var name = "image.img"
    var size = 0L
    runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIndex >= 0) name = cursor.getString(nameIndex) ?: name
                if (sizeIndex >= 0) size = cursor.getLong(sizeIndex)
            }
        }
    }
    val readable = runCatching {
        context.contentResolver.openInputStream(uri)?.use { true } ?: false
    }.getOrDefault(false)
    return if (readable) PickedImage(uri, name, size) else null
}

private fun runFlash(
    context: Context,
    image: PickedImage,
    part: Partition,
    onLog: (String) -> Unit = {},
): String {
    onLog("dd → /dev/block/by-name/${part.name}")
    val process = runCatching {
        ProcessBuilder(
            "su",
            "-c",
            "dd of=/dev/block/by-name/${part.name} bs=1M 2>&1",
        ).redirectErrorStream(true).start()
    }.getOrNull() ?: return "无法启动 su"

    val digest = MessageDigest.getInstance("MD5")
    var written = 0L
    val copyError = runCatching {
        val input = context.contentResolver.openInputStream(image.uri)
            ?: return "无法打开镜像"
        input.use { stream ->
            process.outputStream.use { out ->
                val buffer = ByteArray(1 shl 20)
                while (true) {
                    val read = stream.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    digest.update(buffer, 0, read)
                    written += read
                }
            }
        }
    }.exceptionOrNull()

    val ddOutput = runCatching {
        process.inputStream.bufferedReader().use { it.readText() }.trim()
    }.getOrDefault("")
    val exit = runCatching { process.waitFor() }.getOrDefault(-1)
    if (copyError != null) {
        runCatching { process.destroy() }
        return "读取镜像中断：${copyError.message}"
    }
    if (exit != 0) {
        return "dd 退出码 $exit\n$ddOutput"
    }

    val md5 = digest.digest().joinToString("") { "%02x".format(it) }
    val verify = if (image.size > 0) {
        val back = Root.exec(
            "sync; head -c ${image.size} /dev/block/by-name/${part.name} | md5sum",
            timeoutMs = 180000,
        ).trim().substringBefore(' ').lowercase()
        if (back == md5) {
            "校验通过（MD5 $md5）"
        } else {
            return "校验失败：写入 $md5，回读 $back\n$ddOutput"
        }
    } else {
        "镜像大小未知，跳过校验（MD5 $md5）"
    }
    return "完成：写入 ${written.formatBytes()} → ${part.name}\n$verify\n$ddOutput"
}
