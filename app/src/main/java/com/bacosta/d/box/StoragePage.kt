package com.bacosta.d.box

import android.content.Context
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Storage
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
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismCheckbox
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 只看内部存储：`/data` 与 `/system` 不能动，分析它们没有意义。 */
internal const val INTERNAL_ROOT = "/storage/emulated/0"

private const val BIG_FILE_BYTES = 20L * 1024 * 1024

internal data class DiskFile(val path: String, val name: String, val bytes: Long)

internal data class JunkDir(
    val path: String,
    val name: String,
    val reason: String,
    val bytes: Long,
    /** 可能含着用户内容（比如已卸载的聊天软件收到的媒体），需要用户自己确认。 */
    val risky: Boolean = false,
)

internal data class StorageUsage(val total: Long, val available: Long)

internal data class StorageScan(
    val usage: StorageUsage,
    val bigFiles: List<DiskFile>,
    val junkDirs: List<JunkDir>,
    val cacheBytes: Long,
    val cacheApps: Int,
    val error: String? = null,
)

/**
 * 存储分析：只针对内部存储，目标只有一个 —— 腾地方。
 *
 * - 大文件：20 MB 以上，勾选后批量删；
 * - 失效文件夹：已卸载应用留在 `Android/data`、`Android/obb` 的目录，
 *   以及缩略图 / 回收站 / 临时目录；
 * - 应用缓存单独一页（[AppCachePage]），这里只显示总量并给入口。
 *
 * 只读扫描走 root 的 `find` / `du`；删除前都要确认，且路径必须在内部存储之下。
 */
@Composable
fun StoragePage(onBack: () -> Unit, onOpenAppCaches: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current

    // 进页面不自动扫描：上次的结果留在进程里，用户点「开始扫描」才真正跑
    var scan by remember { mutableStateOf(StorageScanCache.last) }
    var started by remember { mutableStateOf(StorageScanCache.last != null) }
    var scanning by remember { mutableStateOf(false) }
    var request by remember { mutableIntStateOf(0) }
    var selectedFiles by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedJunk by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pending by remember { mutableStateOf<List<String>?>(null) }

    LaunchedEffect(request) {
        if (request == 0) return@LaunchedEffect
        scanning = true
        val result = withContext(Dispatchers.IO) { scanStorage(context) }
        StorageScanCache.last = result
        scan = result
        selectedFiles = emptySet()
        selectedJunk = emptySet()
        scanning = false
    }

    val current = scan
    val chosen = selectedFiles + selectedJunk
    val freed = remember(scan, chosen) {
        val files = scan?.bigFiles.orEmpty().filter { it.path in chosen }.sumOf { it.bytes }
        val junk = scan?.junkDirs.orEmpty().filter { it.path in chosen }.sumOf { it.bytes }
        files + junk
    }

    fun removeSelection() {
        val targets = chosen.toList()
        val result = deletePaths(targets)
        toast(context, result)
        request++
    }

    PrismScaffold(
        title = "存储分析",
        subtitle = when {
            scanning -> "扫描中…"
            !started -> "还没扫描"
            current?.error != null -> "读取失败"
            else -> "内部存储 · ${BoxFormat.bytes(current?.usage?.available ?: 0)} 可用"
        },
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = { if (started) BoxRefreshButton { request++ } },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = 40.dp,
            ),
        ) {
            if (!started) {
                item { StartPanel(onStart = { started = true; request++ }) }
            } else if (scanning) {
                item { ScanningPanel() }
            } else if (current?.error != null) {
                item {
                    BoxEmptyState(
                        title = "扫描失败",
                        message = current.error,
                        action = {
                            PrismButton(text = "重新扫描", onClick = { request++ })
                        },
                    )
                }
            } else if (current != null) {
                item { UsageCard(usage = current.usage) }
                item {
                    PrismCard(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        onClick = onOpenAppCaches,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "应用缓存",
                                    style = PrismType.Headline,
                                    color = colors.onSurface,
                                )
                                Text(
                                    text = "${current.cacheApps} 个应用 · ${BoxFormat.bytes(current.cacheBytes)}，" +
                                        "QQ / 微信这类只清缓存，聊天记录不碰",
                                    style = PrismType.Footnote,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = colors.onSurfaceVariant,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }

                item {
                    PrismSectionHeader(
                        "大文件",
                        caption = "${current.bigFiles.size} 个 · 20 MB 以上",
                    )
                }
                if (current.bigFiles.isEmpty()) {
                    item {
                        BoxEmptyState(
                            title = "没有大文件",
                            message = "内部存储里没有超过 20 MB 的文件",
                        )
                    }
                } else {
                    item {
                        PrismListGroup {
                            current.bigFiles.forEachIndexed { index, file ->
                                MultiSelectRow(
                                    title = file.name,
                                    subtitle = displayPath(file.path),
                                    bytes = file.bytes,
                                    checked = file.path in selectedFiles,
                                    showDivider = index != current.bigFiles.lastIndex,
                                    onToggle = {
                                        selectedFiles = selectedFiles.toggle(file.path)
                                    },
                                )
                            }
                        }
                    }
                }

                item {
                    PrismSectionHeader(
                        "失效文件夹",
                        caption = "${current.junkDirs.size} 个 · 可整体删除",
                    )
                }
                if (current.junkDirs.isEmpty()) {
                    item {
                        BoxEmptyState(
                            title = "没有可清理的目录",
                            message = "已卸载应用的残留、缩略图缓存都已经干净了",
                        )
                    }
                } else {
                    item {
                        PrismListGroup {
                            current.junkDirs.forEachIndexed { index, dir ->
                                MultiSelectRow(
                                    title = dir.name,
                                    subtitle = buildString {
                                        if (dir.risky) append("谨慎 · ")
                                        append(dir.reason)
                                        append(" · ")
                                        append(displayPath(dir.path))
                                    },
                                    bytes = dir.bytes,
                                    checked = dir.path in selectedJunk,
                                    showDivider = index != current.junkDirs.lastIndex,
                                    onToggle = {
                                        selectedJunk = selectedJunk.toggle(dir.path)
                                    },
                                )
                            }
                        }
                    }
                }

                if (chosen.isNotEmpty()) {
                    item {
                        PrismButton(
                            text = "删除选中 ${chosen.size} 项 · ${BoxFormat.bytes(freed)}",
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 9.dp),
                            onClick = { pending = chosen.toList() },
                        )
                    }
                }

                item {
                    PrismListFooter(
                        "只分析内部存储（/storage/emulated/0）。删除走 root 的 rm -rf，" +
                            "会先弹确认；应用缓存与聊天记录是两回事，缓存页只清 cache 目录。",
                    )
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }

    val targets = pending
    if (targets != null) {
        val total = remember(targets) {
            val files = scan?.bigFiles.orEmpty().filter { it.path in targets }.sumOf { it.bytes }
            val junk = scan?.junkDirs.orEmpty().filter { it.path in targets }.sumOf { it.bytes }
            files + junk
        }
        val riskyCount = scan?.junkDirs.orEmpty().count { it.path in targets && it.risky } ?: 0
        PrismAlert(
            title = "删除 ${targets.size} 项？",
            message = buildString {
                append("共 ${BoxFormat.bytes(total)}，删掉之后无法恢复。")
                if (riskyCount > 0) {
                    append("其中 $riskyCount 项在 Android/media 下，可能包含聊天软件收到的照片或视频。")
                }
            },
            confirmText = "删除",
            destructive = true,
            onConfirm = {
                pending = null
                removeSelection()
            },
            onDismiss = { pending = null },
        )
    }
}

/** 扫描结果在进程内保留：切到应用缓存页再回来不用重扫。 */
internal object StorageScanCache {
    var last: StorageScan? = null
}

@Composable
private fun StartPanel(onStart: () -> Unit) {
    val colors = LocalPrismColors.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Rounded.Storage,
            contentDescription = null,
            tint = colors.primary,
            modifier = Modifier.size(44.dp),
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = "扫描内部存储",
            style = PrismType.Title2,
            color = colors.onSurface,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "只看 /storage/emulated/0，不碰系统分区",
            style = PrismType.Footnote,
            color = colors.onSurfaceVariant,
        )
        Spacer(Modifier.height(22.dp))
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                "20 MB 以上的大文件",
                "已卸载应用的残留目录",
                "缩略图、回收站这类缓存目录",
                "各应用的缓存总量",
            ).forEach { line ->
                Text(
                    text = "·  $line",
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(26.dp))
        PrismButton(
            text = "开始扫描",
            modifier = Modifier.fillMaxWidth(),
            onClick = onStart,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = "文件多的话要十几秒，扫描期间可以退出页面",
            style = PrismType.Caption2,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun ScanningPanel() {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 60.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BoxLoadingHint("正在扫描内部存储…")
        Spacer(Modifier.height(12.dp))
        Text(
            text = "统计大文件、残留目录与缓存，文件多时需要十几秒",
            style = PrismType.Caption2,
            color = LocalPrismColors.current.onSurfaceVariant,
        )
    }
}

@Composable
private fun UsageCard(usage: StorageUsage) {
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
        Spacer(Modifier.height(6.dp))
        Text(
            text = "内部存储",
            style = PrismType.Caption2,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun MultiSelectRow(
    title: String,
    subtitle: String,
    bytes: Long,
    checked: Boolean,
    showDivider: Boolean,
    onToggle: () -> Unit,
) {
    val colors = LocalPrismColors.current
    PrismListRow(
        title = title,
        subtitle = subtitle,
        showDivider = showDivider,
        onClick = onToggle,
        leading = {
            PrismCheckbox(checked = checked, onCheckedChange = { onToggle() })
        },
        trailing = {
            Text(
                text = BoxFormat.bytes(bytes),
                style = PrismType.FootnoteEmphasized,
                color = colors.onSurface,
                maxLines = 1,
            )
        },
    )
}

private fun Set<String>.toggle(path: String): Set<String> =
    if (path in this) this - path else this + path

private fun displayPath(path: String): String =
    path.replaceFirst(INTERNAL_ROOT, "/sdcard")

private fun deletePaths(paths: List<String>): String {
    if (paths.isEmpty()) return "没有选中要删除的内容"
    val safe = paths.filter { it.startsWith("$INTERNAL_ROOT/") && !it.contains("..") }
    if (safe.isEmpty()) return "选中的路径不在内部存储里，已取消"
    val cmd = safe.joinToString("; ") { "rm -rf ${BoxShell.quote(it)}" }
    val out = Root.exec(cmd, 120_000).trim()
    return if (out.isEmpty()) "已删除 ${safe.size} 项" else "删除完成：${out.take(120)}"
}

private fun scanStorage(context: Context): StorageScan {
    val usage = runCatching {
        val stat = StatFs(INTERNAL_ROOT)
        StorageUsage(stat.totalBytes, stat.availableBytes)
    }.getOrElse { StorageUsage(0L, 0L) }

    val bigFiles = findBigFiles(INTERNAL_ROOT)
    val junkDirs = findJunkDirs(context)
    val (cacheBytes, cacheApps) = readCacheSummary()

    if (bigFiles.isEmpty() && junkDirs.isEmpty() && usage.total == 0L) {
        return StorageScan(
            usage = usage,
            bigFiles = emptyList(),
            junkDirs = emptyList(),
            cacheBytes = 0L,
            cacheApps = 0,
            error = "读不到内部存储。root 未授权，或 /storage/emulated/0 不可访问。",
        )
    }
    return StorageScan(usage, bigFiles, junkDirs, cacheBytes, cacheApps)
}

/** 20 MB 以上的文件：先 find 交给 stat 收尺寸，失败再用 xargs 走一遍。 */
private fun findBigFiles(root: String): List<DiskFile> {
    val quoted = BoxShell.quote(root)
    val attempts = listOf(
        "find $quoted -xdev -type f -size +20M -exec stat -c '%s %n' {} + 2>/dev/null",
        "find $quoted -xdev -type f -size +20M 2>/dev/null | xargs -r stat -c '%s %n' 2>/dev/null",
    )
    for (cmd in attempts) {
        val list = parseBigFiles(Root.exec(cmd, 120_000))
        if (list.isNotEmpty()) return list
    }
    return emptyList()
}

private fun parseBigFiles(out: String): List<DiskFile> = out.lineSequence()
    .mapNotNull { line ->
        val match = Regex("^(\\d+)\\s+(.+)$").find(line.trim()) ?: return@mapNotNull null
        val bytes = match.groupValues[1].toLongOrNull() ?: return@mapNotNull null
        if (bytes < BIG_FILE_BYTES) return@mapNotNull null
        val path = match.groupValues[2].trim()
        if (!path.startsWith("$INTERNAL_ROOT/")) return@mapNotNull null
        DiskFile(path = path, name = path.substringAfterLast('/'), bytes = bytes)
    }
    .distinctBy { it.path }
    .sortedByDescending { it.bytes }
    .take(200)
    .toList()

/**
 * 失效文件夹：已卸载应用留下的 `Android/data|obb/<包名>`，以及缩略图 / 回收站。
 *
 * 只认这几类路径，避免误删；删除前还有确认。
 */
private fun findJunkDirs(context: Context): List<JunkDir> {
    val installed = runCatching {
        context.packageManager.getInstalledPackages(0)
            .mapNotNull { it.applicationInfo?.packageName }
            .toMutableSet()
    }.getOrElse { mutableSetOf<String>() }
    // 被「为当前用户移除」的应用也叫已卸载，但它还能恢复，数据目录不算垃圾
    runCatching {
        Root.exec("pm list packages -u", 20_000)
            .lineSequence()
            .map { it.trim().removePrefix("package:") }
            .filter { it.isNotEmpty() }
            .forEach { installed.add(it) }
    }

    val result = ArrayList<JunkDir>()
    // Android/data 与 obb 是纯应用数据，媒体目录（Android/media）可能存着聊天软件收到的照片，
    // 和 SD Maid 的 CorpseFinder 一样标成谨慎项，不默认勾选。
    for ((base, risky) in listOf(
        "$INTERNAL_ROOT/Android/data" to false,
        "$INTERNAL_ROOT/Android/obb" to false,
        "$INTERNAL_ROOT/Android/media" to true,
    )) {
        val entries = Root.exec("ls -1pA ${BoxShell.quote(base)} 2>/dev/null", 20_000)
            .lineSequence()
            .map { it.trimEnd('\r') }
            .filter { it.isNotEmpty() }
            .toList()
        for (entry in entries) {
            val name = entry.trimEnd('/')
            if (installed.contains(name)) continue
            val path = "$base/$name"
            val bytes = duBytes(path)
            result.add(
                JunkDir(
                    path = path,
                    name = name,
                    reason = when {
                        base.endsWith("obb") -> "已卸载应用的 OBB 残留"
                        base.endsWith("media") -> "已卸载应用的媒体目录"
                        else -> "已卸载应用的数据残留"
                    },
                    bytes = bytes,
                    risky = risky,
                ),
            )
        }
    }

    // 常见缓存目录：相册缩略图、回收站、下载缓存
    val known = listOf(
        "$INTERNAL_ROOT/DCIM/.thumbnails",
        "$INTERNAL_ROOT/Pictures/.thumbnails",
        "$INTERNAL_ROOT/.thumbnails",
        "$INTERNAL_ROOT/.trash",
        "$INTERNAL_ROOT/.recycle",
        "$INTERNAL_ROOT/Android/.cache",
    )
    for (path in known) {
        val exists = Root.exec("test -d ${BoxShell.quote(path)} && echo yes", 8_000).contains("yes")
        if (!exists) continue
        result.add(
            JunkDir(
                path = path,
                name = path.substringAfter(INTERNAL_ROOT).trim('/'),
                reason = "缩略图 / 回收站缓存",
                bytes = duBytes(path),
            ),
        )
    }

    return result.sortedByDescending { it.bytes }
}

private fun duBytes(path: String): Long {
    val out = Root.exec("du -kx -s ${BoxShell.quote(path)} 2>/dev/null", 30_000)
    val kb = Regex("^(\\d+)").find(out.trim())?.groupValues?.get(1)?.toLongOrNull() ?: return 0L
    return kb * 1024
}

/** 应用缓存总量：只统计 cache / code_cache / 外部 cache 三类目录。 */
private fun readCacheSummary(): Pair<Long, Int> {
    val out = Root.exec(
        "du -sk /data/data/*/cache /data/data/*/code_cache " +
            "$INTERNAL_ROOT/Android/data/*/cache 2>/dev/null",
        60_000,
    )
    val packages = HashSet<String>()
    var bytes = 0L
    out.lineSequence().forEach { line ->
        val match = Regex("^(\\d+)\\s+(.+)$").find(line.trim()) ?: return@forEach
        val kb = match.groupValues[1].toLongOrNull() ?: return@forEach
        val path = match.groupValues[2]
        val pkg = Regex("/(?:data/data|Android/data)/([^/]+)/")
            .find(path)?.groupValues?.get(1) ?: return@forEach
        packages.add(pkg)
        bytes += kb * 1024
    }
    return bytes to packages.size
}

/** 给应用缓存页复用：每个应用的缓存大小（内 + 外）。 */
internal fun readCacheSizes(root: String = INTERNAL_ROOT): Map<String, Long> {
    val out = Root.exec(
        "du -sk /data/data/*/cache /data/data/*/code_cache $root/Android/data/*/cache 2>/dev/null",
        90_000,
    )
    val sizes = HashMap<String, Long>()
    out.lineSequence().forEach { line ->
        val match = Regex("^(\\d+)\\s+(.+)$").find(line.trim()) ?: return@forEach
        val kb = match.groupValues[1].toLongOrNull() ?: return@forEach
        val path = match.groupValues[2]
        val pkg = Regex("/(?:data/data|Android/data)/([^/]+)/")
            .find(path)?.groupValues?.get(1) ?: return@forEach
        sizes[pkg] = (sizes[pkg] ?: 0L) + kb * 1024
    }
    return sizes
}
