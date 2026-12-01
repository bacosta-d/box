package com.bacosta.d.box

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismToggleRow
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest

private data class Partition(val name: String, val size: Long)

private data class PickedImage(val uri: Uri, val name: String, val size: Long)

private data class TargetFile(val uri: Uri, val name: String)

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
    var target by remember { mutableStateOf<TargetFile?>(null) }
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

    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) {
            target = readTargetFile(context, uri)
            if (target == null) toast(context, "无法写入这个位置")
            log = ""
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
        val file = target ?: return
        if (extracting) return
        extracting = true
        log = "开始提取 ${part.name}…"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runExtract(context, file, part, verify) { line -> log = line }
            }
            extracting = false
            log = result
            toast(context, if (result.startsWith("完成")) "提取完成" else "提取失败")
        }
    }

    PrismScaffold(
        title = "分区刷写",
        subtitle = "把镜像写入块设备",
        leading = { PrismGlyphs.Chevron(color = colors.onSurface, pointingRight = false) },
        leadingOnClick = onBack,
        actions = {
            PrismBarButton(onClick = { version++ }) {
                Icon(
                    Icons.Rounded.Refresh,
                    contentDescription = "刷新分区",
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
                bottom = 40.dp,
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
                                    text = target?.name ?: "未选择保存位置",
                                    style = PrismType.Headline,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = selected?.let { it.name + " · " + if (it.size > 0) it.size.formatBytes() else "大小未知" }
                                        ?: "先选分区，再选一个 .img 保存位置",
                                    style = PrismType.Footnote,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            PrismButton(
                                text = "选择位置",
                                onClick = {
                                    val base = selected?.name ?: "partition"
                                    create.launch("$base-${timestamp()}.img")
                                },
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
                if (!loading && partitions.isEmpty()) {
                    PrismListGroup {
                        PrismListRow(title = "读不到分区表", subtitle = "确认 root 已授权")
                    }
                }
            }
            items(partitions, key = { it.name }) { part ->
                PrismListRow(
                    title = part.name,
                    subtitle = if (part.size > 0) part.size.formatBytes() else "大小未知",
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

            item {
                Spacer(Modifier.height(18.dp))
                Box(Modifier.padding(horizontal = 16.dp)) {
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
                        enabled = !busy && selected != null &&
                            (if (mode == 0) image != null else target != null),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (log.isNotBlank()) {
                    Text(
                        text = log,
                        style = PrismType.Caption1.copy(fontFamily = FontFamily.Monospace),
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    )
                }
                PrismListFooter(
                    if (mode == 0) {
                        "写入前会二次确认；默认刷完回读校验（MD5）。写错分区可能导致无法开机。"
                    } else {
                        "提取只读分区，不会改动设备；保存位置走系统文件选择器，大分区注意目标剩余空间。"
                    },
                )
                Spacer(Modifier.height(24.dp))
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
        val file = target
        if (part != null && file != null) {
            PrismAlert(
                title = "提取 ${part.name}？",
                message = "来源：/dev/block/by-name/${part.name}\n" +
                    "大小：${if (part.size > 0) part.size.formatBytes() else "未知"}\n" +
                    "保存为：${file.name}\n\n" +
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
}

private fun timestamp(): String =
    java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())

/** 用户通过系统文件选择器给的目标文件；只取显示名，写不写得进等真正写的时候再说。 */
private fun readTargetFile(context: Context, uri: Uri): TargetFile? {
    var name = uri.lastPathSegment?.substringAfterLast('/') ?: "partition.img"
    runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0) cursor.getString(nameIndex)?.let { name = it }
            }
        }
    }
    return TargetFile(uri, name)
}

/**
 * 把分区按 1 MiB 块读出并写到用户选定的文件，边写边算 MD5。
 * dd 的 stderr 落到临时文件，避免和正常数据混在 stdout 里。
 */
private fun runExtract(
    context: Context,
    file: TargetFile,
    part: Partition,
    verify: Boolean,
    onLog: (String) -> Unit = {},
): String {
    onLog("读取 /dev/block/by-name/${part.name} → ${file.name}")
    val errPath = "/data/local/tmp/box_extract_${System.currentTimeMillis()}.err"
    val process = runCatching {
        ProcessBuilder(
            "su",
            "-c",
            "rm -f $errPath; dd if=/dev/block/by-name/${part.name} bs=1M 2>$errPath",
        ).redirectErrorStream(false).start()
    }.getOrNull() ?: return "无法启动 su"

    val digest = MessageDigest.getInstance("MD5")
    var written = 0L
    var lastTick = 0L

    val copyError = runCatching {
        val sink = context.contentResolver.openOutputStream(file.uri, "wt")
            ?: error("无法打开目标文件")
        sink.use { out ->
            process.inputStream.use { stream ->
                val buffer = ByteArray(1 shl 20)
                while (true) {
                    val read = stream.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    digest.update(buffer, 0, read)
                    written += read
                    if (written - lastTick >= (64L shl 20)) {
                        lastTick = written
                        onLog(progressLine(written, part.size))
                    }
                }
            }
        }
    }.exceptionOrNull()

    val ddOutput = runCatching {
        Root.exec("cat $errPath; rm -f $errPath", timeoutMs = 10000).trim()
    }.getOrDefault("")
    val exit = runCatching { process.waitFor() }.getOrDefault(-1)

    if (copyError != null) {
        runCatching { process.destroy() }
        return "写文件中断：${copyError.message}\n已写出 ${written.formatBytes()}"
    }
    if (exit != 0) {
        return "dd 退出码 $exit\n$ddOutput"
    }
    if (part.size > 0 && written != part.size) {
        return "大小不符：分区 ${part.size.formatBytes()}，实际读到 ${written.formatBytes()}\n$ddOutput"
    }

    val md5 = digest.digest().joinToString("") { "%02x".format(it) }
    if (!verify) {
        return "完成：提取 ${written.formatBytes()} → ${file.name}\nMD5 $md5（未回读校验）\n$ddOutput"
    }

    onLog("回读校验 ${file.name}…")
    val back = runCatching {
        val digest2 = MessageDigest.getInstance("MD5")
        context.contentResolver.openInputStream(file.uri)?.use { stream ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                digest2.update(buffer, 0, read)
            }
        }
        digest2.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull() ?: return "完成：提取 ${written.formatBytes()} → ${file.name}\nMD5 $md5（回读失败，未校验）\n$ddOutput"

    return if (back == md5) {
        "完成：提取 ${written.formatBytes()} → ${file.name}\n校验通过（MD5 $md5）\n$ddOutput"
    } else {
        "校验失败：写入 $md5，回读 $back\n$ddOutput"
    }
}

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
