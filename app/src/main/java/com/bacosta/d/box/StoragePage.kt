package com.bacosta.d.box

import android.os.StatFs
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxFormat
import com.bacosta.d.box.core.BoxShell
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 首屏默认看公共存储，根目录能从快捷入口跳过去。 */
private const val STORAGE_START = "/sdcard"

/** 大文件的门槛：低于这个数在手机上没意义。 */
private const val BIG_FILE_BYTES = 20L * 1024 * 1024

private data class StorageNode(
    val path: String,
    val name: String,
    val bytes: Long,
    val dir: Boolean,
)

private data class StorageUsage(val total: Long, val available: Long)

private data class StorageScan(
    val root: String,
    val usage: StorageUsage,
    val children: List<StorageNode>,
    val bigFiles: List<StorageNode>,
    val error: String? = null,
)

/**
 * 存储分析：按目录看占用，再列一遍 20 MB 以上的大文件。
 *
 * 大小统一走 root 的 `du -x`：普通应用既读不到 `/data` 下各 App 目录，
 * 也数不清别的应用写进去的缓存；`-x` 保证不跨分区重复计算。
 * 这一版只读，删除留给后续。
 */
@Composable
fun StoragePage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current

    var path by remember { mutableStateOf(STORAGE_START) }
    var scan by remember { mutableStateOf<StorageScan?>(null) }
    var loading by remember { mutableStateOf(true) }
    var reload by remember { mutableIntStateOf(0) }
    var showBig by remember { mutableStateOf(true) }

    LaunchedEffect(path, reload) {
        loading = true
        scan = withContext(Dispatchers.IO) { scanStorage(path) }
        loading = false
    }

    val current = scan
    val parent = current?.root?.let { root ->
        // /sdcard 是指向 /storage/emulated/0 的软链接，上一级没有意义
        if (root == "/" || root == "/sdcard") null
        else root.substringBeforeLast('/', "").ifEmpty { "/" }
    }

    PrismScaffold(
        title = "存储分析",
        subtitle = when {
            loading -> "扫描中…"
            current?.error != null -> "读取失败"
            else -> current?.root?.let { displayPath(it) } ?: path
        },
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = { BoxRefreshButton { reload++ } },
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
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PrismChip(
                        text = "内部存储",
                        selected = path == "/sdcard",
                        onClick = { path = "/sdcard" },
                    )
                    PrismChip(
                        text = "/data",
                        selected = path == "/data",
                        onClick = { path = "/data" },
                    )
                    PrismChip(
                        text = "/system",
                        selected = path == "/system",
                        onClick = { path = "/system" },
                    )
                    if (parent != null) {
                        PrismChip(
                            text = "上一级",
                            selected = false,
                            onClick = { path = parent },
                        )
                    }
                }
            }

            if (loading) {
                item { BoxLoadingHint("正在统计目录大小…") }
            } else if (current?.error != null) {
                item {
                    BoxEmptyState(
                        title = "读不到这个目录",
                        message = current.error,
                    )
                }
            } else if (current != null) {
                item { UsageCard(usage = current.usage, path = current.root) }

                item {
                    PrismSectionHeader(
                        "目录占用",
                        caption = "共 ${current.children.size} 项 · 按大小排序",
                    )
                }
                if (current.children.isEmpty()) {
                    item {
                        BoxEmptyState(
                            title = "这个目录是空的",
                            message = "换一个位置再看看",
                        )
                    }
                } else {
                    item {
                        PrismListGroup {
                            val shown = current.children.take(60)
                            val max = shown.maxOfOrNull { it.bytes }?.coerceAtLeast(1L) ?: 1L
                            shown.forEachIndexed { index, node ->
                                StorageRow(
                                    node = node,
                                    fraction = (node.bytes.toDouble() / max.toDouble()).toFloat(),
                                    showDivider = index != shown.lastIndex,
                                    onClick = {
                                        if (node.dir) path = node.path
                                        else copyText(context, node.path, "路径")
                                    },
                                )
                            }
                        }
                    }
                    if (current.children.size > 60) {
                        item {
                            PrismListFooter("只列出最大的 60 项，进目录可以继续往下看。")
                        }
                    }
                }

                item {
                    PrismSectionHeader(
                        "20 MB 以上的文件",
                        caption = "共 ${current.bigFiles.size} 个",
                        trailing = {
                            PrismChip(
                                text = if (showBig) "收起" else "展开",
                                selected = showBig,
                                onClick = { showBig = !showBig },
                            )
                        },
                    )
                }
                if (current.bigFiles.isEmpty()) {
                    item {
                        BoxEmptyState(
                            title = "没有大文件",
                            message = "这个目录下没有超过 20 MB 的文件",
                        )
                    }
                } else if (showBig) {
                    item {
                        PrismListGroup {
                            val shown = current.bigFiles.take(40)
                            shown.forEachIndexed { index, node ->
                                FileRow(
                                    node = node,
                                    showDivider = index != shown.lastIndex,
                                    onClick = { copyText(context, node.path, "路径") },
                                )
                            }
                        }
                    }
                }
            }

            item {
                PrismListFooter(
                    "大小用 du -x 统计，不跨分区重复计算；读取 /data 需要 root。" +
                        "点目录进入，点文件复制路径。",
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun UsageCard(usage: StorageUsage, path: String) {
    val colors = LocalPrismColors.current
    val used = (usage.total - usage.available).coerceAtLeast(0L)
    val fraction = if (usage.total > 0) (used.toDouble() / usage.total.toDouble()).toFloat() else 0f

    PrismCard(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KeyValue("已用", BoxFormat.bytes(used))
            KeyValue("可用", BoxFormat.bytes(usage.available))
            KeyValue("总计", BoxFormat.bytes(usage.total))
        }
        Spacer(Modifier.height(10.dp))
        Meter(fraction)
        Spacer(Modifier.height(8.dp))
        Text(
            text = displayPath(path),
            style = PrismType.Caption2,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun StorageRow(
    node: StorageNode,
    fraction: Float,
    showDivider: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalPrismColors.current
    PrismListRow(
        title = node.name,
        subtitle = BoxFormat.bytes(node.bytes),
        showDivider = showDivider,
        onClick = onClick,
        leading = {
            Icon(
                imageVector = if (node.dir) Icons.Rounded.Folder else Icons.AutoMirrored.Rounded.InsertDriveFile,
                contentDescription = null,
                tint = if (node.dir) colors.primary else colors.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        },
        trailing = {
            Box(Modifier.width(56.dp)) {
                Meter(fraction, height = 4)
            }
        },
    )
}

@Composable
private fun FileRow(node: StorageNode, showDivider: Boolean, onClick: () -> Unit) {
    val colors = LocalPrismColors.current
    PrismListRow(
        title = node.name,
        subtitle = node.path,
        showDivider = showDivider,
        onClick = onClick,
        leading = {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.InsertDriveFile,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        },
        trailing = {
            Text(
                text = BoxFormat.bytes(node.bytes),
                style = PrismType.FootnoteEmphasized,
                color = colors.onSurface,
            )
        },
    )
}

private fun scanStorage(input: String): StorageScan {
    val root = resolveRoot(input)
    val usage = runCatching {
        val stat = StatFs(root)
        StorageUsage(stat.totalBytes, stat.availableBytes)
    }.getOrElse { StorageUsage(0L, 0L) }

    val quoted = BoxShell.quote(root)
    // du -d 1 会把文件也算进来，用 ls -p 的尾斜杠标出哪些真是目录。
    val entries = Root.exec("ls -1pA $quoted 2>/dev/null", 15_000)
        .lineSequence()
        .map { it.trimEnd('\r') }
        .filter { it.isNotEmpty() }
        .toList()
    val dirNames = entries.filter { it.endsWith("/") }.map { it.dropLast(1) }.toSet()
    val children = run {
        val direct = parseDu(Root.exec("du -kx -d 1 $quoted 2>/dev/null", 90_000))
            .filter { it.second.trimEnd('/') != root }
            .map { (bytes, childPath) ->
                val name = childPath.trimEnd('/').substringAfterLast('/').ifEmpty { childPath }
                StorageNode(
                    path = childPath,
                    name = name,
                    bytes = bytes,
                    // ls 没输出（SELinux 之类）时保持旧行为，当作目录
                    dir = dirNames.isEmpty() || name in dirNames,
                )
            }
        // 部分旧 toybox 的 du 没有 -d：退化成逐个 du -s，顺带用 -d 判断是目录还是文件。
        if (direct.isNotEmpty()) {
            direct
        } else {
            val script = "for p in $quoted/* $quoted/.[!.]*; do [ -e \"\$p\" ] || continue; " +
                "s=\$(du -kx -s \"\$p\" 2>/dev/null | cut -f1); " +
                "[ -n \"\$s\" ] || continue; " +
                "t=\$([ -d \"\$p\" ] && echo d || echo f); echo \"\$s \$t \$p\"; done"
            Root.exec(script, 120_000).lineSequence().mapNotNull { line ->
                val match = Regex("^(\\d+)\\s+([df])\\s+(.+)$").find(line.trim())
                    ?: return@mapNotNull null
                val bytes = match.groupValues[1].toLongOrNull()?.times(1024) ?: return@mapNotNull null
                val path = match.groupValues[3]
                StorageNode(
                    path = path,
                    name = path.trimEnd('/').substringAfterLast('/').ifEmpty { path },
                    bytes = bytes,
                    dir = match.groupValues[2] == "d",
                )
            }.toList()
        }
    }.sortedByDescending { it.bytes }

    if (children.isEmpty()) {
        return StorageScan(
            root = root,
            usage = usage,
            children = emptyList(),
            bigFiles = emptyList(),
            error = "du 没有输出。root 未授权、目录不存在或被 SELinux 拦住了。",
        )
    }

    return StorageScan(root, usage, children, findBigFiles(root))
}

/**
 * 找 20 MB 以上的文件。
 *
 * 各版本 toybox 的 `find -exec … +`、`stat -c`、`awk` 支持程度不一样，
 * 这里按「命令越简单越可靠」排三条路，前一条没输出就换下一条：
 * 1. find + 一次 stat 收全部尺寸；
 * 2. find 出路径后交给 xargs 再来一次 stat；
 * 3. 完全不依赖 find，用 du -a 列出所有文件按 KB 过滤。
 */
private fun findBigFiles(root: String): List<StorageNode> {
    val quoted = BoxShell.quote(root)
    val attempts = listOf(
        "find $quoted -xdev -type f -size +20M -exec stat -c '%s\\t%n' {} + 2>/dev/null" to false,
        "find $quoted -xdev -type f -size +20M 2>/dev/null | xargs -r stat -c '%s\\t%n' 2>/dev/null" to false,
        "find $quoted -xdev -type f -size +20M 2>/dev/null | while IFS= read -r f; " +
            "do s=\$(stat -c '%s' \"\$f\" 2>/dev/null) || continue; echo \"\$s \$f\"; done" to false,
        "du -kx -a $quoted 2>/dev/null | awk '\\$1 > 20480 { print \\$1 \" \" \\$2 }'" to true,
    )
    for ((cmd, kilobytes) in attempts) {
        val nodes = parseBigFiles(Root.exec(cmd, 120_000), kilobytes)
        if (nodes.isNotEmpty()) return nodes
    }
    return emptyList()
}

private fun parseBigFiles(out: String, kilobytes: Boolean): List<StorageNode> = out.lineSequence()
    .mapNotNull { line ->
        val match = Regex("^(\\d+)\\s+(.+)$").find(line.trim()) ?: return@mapNotNull null
        val raw = match.groupValues[1].toLongOrNull() ?: return@mapNotNull null
        val bytes = if (kilobytes) raw * 1024 else raw
        if (bytes < BIG_FILE_BYTES) return@mapNotNull null
        val path = match.groupValues[2].trim()
        StorageNode(path, path.substringAfterLast('/'), bytes, dir = false)
    }
    .distinctBy { it.path }
    .sortedByDescending { it.bytes }
    .take(200)
    .toList()

/** 展示口径：把规范路径换回手机上更好认的 /sdcard。 */
private fun displayPath(path: String): String =
    path.replaceFirst("/storage/emulated/0", "/sdcard")

/** `/sdcard` 是软链接，`find` 默认不跟随：先换成真实路径再扫。 */
private fun resolveRoot(input: String): String {
    val trimmed = input.trimEnd('/').ifEmpty { "/" }
    if (trimmed == "/sdcard") return "/storage/emulated/0"
    if (!trimmed.startsWith("/storage/self/")) return trimmed
    val out = Root.exec("readlink -f ${BoxShell.quote(trimmed)}", 5_000).trim()
    return out.ifEmpty { trimmed }
}

private fun parseDu(out: String): List<Pair<Long, String>> = out.lineSequence().mapNotNull { line ->
    val match = Regex("^(\\d+)\\s+(.+)$").find(line.trim()) ?: return@mapNotNull null
    val bytes = match.groupValues[1].toLongOrNull()?.times(1024) ?: return@mapNotNull null
    bytes to match.groupValues[2]
}.toList()

