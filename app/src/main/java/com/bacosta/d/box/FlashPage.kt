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
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

            item {
                PrismSectionHeader(
                    "分区",
                    caption = when {
                        loading -> "读取 /dev/block/by-name…"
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
                    onClick = { if (!flashing) selected = part },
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
                            else -> "开始刷写"
                        },
                        onClick = { if (!flashing) confirm = true },
                        enabled = image != null && selected != null && !flashing,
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
                    "写入前会二次确认；默认刷完回读校验（MD5）。写错分区可能导致无法开机。",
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
