package com.bacosta.d.box

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxFormat
import com.bacosta.d.box.core.BoxShell
import io.github.prism.ui.LocalPrismColors
import ui.feice.mochi.basic.Text
import io.github.prism.ui.PrismBarButton
import ui.feice.mochi.icons.MochiLucideIcon
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSheetHeader
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 文件管理器：root 视角浏览文件系统，支持进入目录、打开文本、重命名、删除与新建文件夹。
 *
 * 列表走 `ls -la` 的 root shell，不依赖普通应用的外部存储权限，
 * 所以 `/data`、`/system` 也能看；打开文本文件复用笔记的纯文本读取（限制 2 MiB）。
 */
private data class FileEntry(
    val name: String,
    val path: String,
    val isDir: Boolean,
    val size: Long,
    val mtimeSec: Long,
)

@Composable
fun FileManagerPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var path by remember { mutableStateOf("/sdcard/Download") }
    var entries by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<FileEntry?>(null) }
    var pendingDelete by remember { mutableStateOf<FileEntry?>(null) }
    var viewing by remember { mutableStateOf<Pair<String, String>?>(null) }
    var note by remember { mutableStateOf("") }
    var newFolder by remember { mutableStateOf(false) }
    var folderName by remember { mutableStateOf("") }
    var createFile by remember { mutableStateOf(false) }
    var fileName by remember { mutableStateOf("") }

    fun load(target: String = path) {
        scope.launch {
            loading = true
            error = null
            val result = withContext(Dispatchers.IO) { listDir(target) }
            loading = false
            result.onSuccess {
                entries = it
                path = target
            }.onFailure {
                error = it.message ?: it.toString()
            }
        }
    }

    LaunchedEffect(Unit) { load() }

    fun goUp() {
        val parent = path.trimEnd('/').substringBeforeLast('/', "").ifEmpty { "/" }
        if (parent != path) load(parent)
    }

    fun deleteEntry(entry: FileEntry) {
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                val cmd = if (entry.isDir) "rm -rf ${BoxShell.quote(entry.path)}"
                else "rm -f ${BoxShell.quote(entry.path)}"
                BoxShell.exec(cmd, 15_000).ok
            }
            toast(context, if (ok) "已删除 ${entry.name}" else "删除失败")
            load()
        }
    }

    fun renameEntry(entry: FileEntry, nextName: String) {
        val clean = nextName.trim()
        if (clean.isEmpty() || clean.contains('/')) {
            toast(context, "名称不合法")
            return
        }
        val target = entry.path.trimEnd('/').substringBeforeLast('/') + "/" + clean
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                BoxShell.exec("mv ${BoxShell.quote(entry.path)} ${BoxShell.quote(target)}", 15_000).ok
            }
            toast(context, if (ok) "已重命名为 $clean" else "重命名失败")
            load()
        }
    }

    fun openEntry(entry: FileEntry) {
        if (entry.isDir) {
            load(entry.path)
            return
        }
        scope.launch {
            val textResult = withContext(Dispatchers.IO) {
                runCatching {
                    val out = BoxShell.exec("head -c ${2 * 1024 * 1024 + 1} ${BoxShell.quote(entry.path)} 2>/dev/null", 10_000).output
                    if (out.toByteArray().size > 2 * 1024 * 1024) {
                        throw IllegalStateException("文件超过 2 MiB，不适合当文本打开")
                    }
                    out
                }
            }
            textResult.onSuccess { viewing = entry.name to it }
                .onFailure { toast(context, "打开失败：${it.message ?: it}") }
        }
    }

    PrismScaffold(
        title = "文件管理",
        subtitle = path,
        leading = { BoxBackGlyph() },
        leadingOnClick = { if (path == "/") onBack() else goUp() },
        actions = {
            BoxRefreshButton { load() }
            PrismBarButton(onClick = { newFolder = true; folderName = "" }) {
                MochiLucideIcon(
                    name = "folder-plus",
                    contentDescription = "新建文件夹",
                    tint = colors.onSurface,
                    size = 22.dp,
                    modifier = Modifier.size(22.dp),
                )
            }
            PrismBarButton(onClick = { createFile = true; fileName = "" }) {
                MochiLucideIcon(
                    name = "file-plus",
                    contentDescription = "新建文件",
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
                bottom = 40.dp,
            ),
        ) {
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PrismChip("上级目录", false, onClick = { goUp() })
                    PrismChip("/sdcard", false, onClick = { load("/sdcard") })
                    PrismChip("/data", false, onClick = { load("/data") })
                    PrismChip("/system", false, onClick = { load("/system") })
                }
            }
            if (note.isNotBlank()) {
                item {
                    Text(
                        text = note,
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
            }
            val err = error
            if (err != null) {
                item {
                    BoxEmptyState(title = "读取失败", message = "$err\n\n确认 root 已授权后点右上角刷新。")
                }
            }
            if (loading) {
                item { BoxLoadingHint("正在读取 $path…") }
            } else if (entries.isEmpty() && err == null) {
                item { BoxEmptyState(title = "空目录", message = "这个目录里没有文件") }
            }
            if (!loading && entries.isNotEmpty()) {
                item {
                    PrismSectionHeader("目录内容", caption = "${entries.size} 项")
                }
                item {
                    PrismListGroup {
                        entries.forEachIndexed { index, entry ->
                            PrismListRow(
                                title = entry.name,
                                subtitle = if (entry.isDir) "目录" else BoxFormat.bytes(entry.size),
                                showDivider = index != entries.lastIndex,
                                onClick = { openEntry(entry) },
                                onLongClick = { selected = entry },
                                trailing = {
                                    MochiLucideIcon(
                                        name = if (entry.isDir) "folder" else "file-text",
                                        contentDescription = null,
                                        tint = colors.onSurfaceVariant,
                                        size = 18.dp,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                            )
                        }
                    }
                }
            }
            item {
                PrismListFooter(
                    "以 root 身份浏览，删除 / 重命名不可撤销；打开文件只读前 2 MiB 并当作文本显示。" +
                        "点条目打开目录或查看文本，长按可重命名 / 删除。",
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    val sel = selected
    if (sel != null) {
        var renameText by remember(sel.path) { mutableStateOf(sel.name) }
        PrismModalSheet(onDismissRequest = { selected = null }) {
            PrismSheetHeader(title = sel.name, subtitle = sel.path)
            PrismCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                androidx.compose.foundation.text.BasicTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    textStyle = PrismType.Body.copy(color = colors.onSurface),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(colors.primary),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(10.dp))
            PrismListGroup {
                PrismListRow(
                    title = "重命名",
                    subtitle = "按上面输入的新名称改名",
                    onClick = {
                        selected = null
                        renameEntry(sel, renameText)
                    },
                )
                PrismListRow(
                    title = "删除",
                    subtitle = if (sel.isDir) "rm -rf 整个目录" else "rm -f 这个文件",
                    onClick = {
                        selected = null
                        pendingDelete = sel
                    },
                )
            }
            Spacer(Modifier.height(12.dp))
        }
    }

    val del = pendingDelete
    if (del != null) {
        PrismAlert(
            title = "删除 ${del.name}？",
            message = if (del.isDir) "会递归删除整个目录，不可恢复。" else "会删除这个文件，不可恢复。",
            confirmText = "删除",
            destructive = true,
            onConfirm = {
                pendingDelete = null
                deleteEntry(del)
            },
            onDismiss = { pendingDelete = null },
        )
    }

    val view = viewing
    if (view != null) {
        val (name, text) = view
        PrismModalSheet(onDismissRequest = { viewing = null }) {
            PrismSheetHeader(title = name, subtitle = "只读预览（前 2 MiB）")
            PrismCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                Text(
                    text = text,
                    style = PrismType.Caption2,
                    color = colors.onSurface,
                    maxLines = 200,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(12.dp))
        }
    }

    if (newFolder) {
        PrismModalSheet(onDismissRequest = { newFolder = false }) {
            PrismSheetHeader(title = "新建文件夹", subtitle = "位置：$path")
            PrismCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                androidx.compose.foundation.text.BasicTextField(
                    value = folderName,
                    onValueChange = { folderName = it },
                    textStyle = PrismType.Body.copy(color = colors.onSurface),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(colors.primary),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PrismTonalButton(
                    text = "取消",
                    modifier = Modifier.weight(1f),
                    onClick = { newFolder = false },
                )
                PrismTonalButton(
                    text = "创建",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val clean = folderName.trim()
                        if (clean.isEmpty() || clean.contains('/')) {
                            toast(context, "名称不合法")
                        } else {
                            val target = path.trimEnd('/') + "/" + clean
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    BoxShell.exec("mkdir -p ${BoxShell.quote(target)}", 10_000).ok
                                }
                                toast(context, if (ok) "已创建 $clean" else "创建失败")
                                newFolder = false
                                load()
                            }
                        }
                    },
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (createFile) {
        PrismModalSheet(onDismissRequest = { createFile = false }) {
            PrismSheetHeader(title = "新建文件", subtitle = "位置：$path")
            PrismCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                androidx.compose.foundation.text.BasicTextField(
                    value = fileName,
                    onValueChange = { fileName = it },
                    textStyle = PrismType.Body.copy(color = colors.onSurface),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(colors.primary),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PrismTonalButton(
                    text = "取消",
                    modifier = Modifier.weight(1f),
                    onClick = { createFile = false },
                )
                PrismTonalButton(
                    text = "创建",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val clean = fileName.trim()
                        if (clean.isEmpty() || clean.contains('/')) {
                            toast(context, "名称不合法")
                        } else {
                            val target = path.trimEnd('/') + "/" + clean
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    BoxShell.exec("touch ${BoxShell.quote(target)}", 10_000).ok
                                }
                                toast(context, if (ok) "已创建 $clean" else "创建失败")
                                createFile = false
                                load()
                            }
                        }
                    },
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

private fun listDir(path: String): Result<List<FileEntry>> = runCatching {
    val cmd = "ls -lan ${BoxShell.quote(path)} 2>/dev/null"
    val out = BoxShell.exec(cmd, 15_000)
    if (out.error != null) throw IllegalStateException(out.error)
    if (out.output.isBlank()) {
        throw IllegalStateException("目录不存在，或 root 未授权（$path）")
    }
    val list = out.output.lineSequence().mapNotNull { line ->
        val parts = line.trim().split(Regex("\\s+"), limit = 9)
        if (parts.size < 9) return@mapNotNull null
        val name = parts[8]
        if (name == "." || name == "..") return@mapNotNull null
        val isDir = parts[0].startsWith("d")
        val size = parts[4].toLongOrNull() ?: 0L
        FileEntry(
            name = name,
            path = path.trimEnd('/') + "/" + name,
            isDir = isDir,
            size = size,
            mtimeSec = parts[5].toLongOrNull() ?: 0L,
        )
    }.sortedWith(compareByDescending<FileEntry> { it.isDir }.thenBy { it.name.lowercase() }).toList()
    list
}
