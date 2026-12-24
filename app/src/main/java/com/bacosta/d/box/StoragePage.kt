package com.bacosta.d.box

import android.content.Context
import android.os.StatFs
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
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
import io.github.prism.ui.PrismSurface
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 只看内部存储：`/data` 与 `/system` 不能动，分析它们没有意义。 */
internal const val INTERNAL_ROOT = "/storage/emulated/0"

private const val BIG_FILE_BYTES = 20L * 1024 * 1024

/** 空文件 / 空目录只在用户自己的媒体目录里动，且最多往下 4 层。 */
private const val EMPTY_DEPTH = 4

/**
 * 扫描时允许触碰的系统目录。
 *
 * 全部是写死的常量：UI 只能勾选分类，不能自己造路径，删除前的 [canTouch] 还会再挡一道。
 */
private val SYSTEM_DIRS = setOf(
    "/data/data",
    "/data/local/tmp",
    "/data/log",
    "/data/anr",
    "/data/tombstones",
    "/data/system/dropbox",
)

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

/** 一个清理分类怎么统计、怎么删。 */
internal enum class CleanMode {
    /** 各应用的 `cache` / `code_cache` 内容，目录本身保留。 */
    CACHE,

    /** 目录内容整体删除，目录本身保留。 */
    DIR,

    /** 只删 log / anr / tombstone / dropbox 这类文件，目录里的其他内容不动。 */
    LOGS,

    /** 0 字节文件与空目录，按「项」计数。 */
    EMPTY,

    /** 已卸载应用留在 Android/data|obb|media 下的目录，整个删掉。 */
    ORPHAN,
}

internal data class CleanCategory(
    val id: String,
    val title: String,
    val desc: String,
    val mode: CleanMode,
    val paths: List<String> = emptyList(),
    val bytes: Long = 0L,
    /** EMPTY / LOGS 的条目数，用来显示「N 项」。 */
    val items: Int = 0,
    val risky: Boolean = false,
) {
    val hasContent: Boolean get() = bytes > 0L || items > 0
}

internal data class StorageScan(
    val usage: StorageUsage,
    val categories: List<CleanCategory>,
    val orphanDirs: List<JunkDir>,
    val bigFiles: List<DiskFile>,
    val error: String? = null,
) {
    /** 分类 + 残留目录里能腾出来的空间（不含大文件，大文件由用户逐条确认）。 */
    val reclaimable: Long get() = categories.sumOf { it.bytes } + orphanDirs.sumOf { it.bytes }
}

/**
 * 存储分析：按分类扫描再一次性清理，目标只有一个 —— 腾地方。
 *
 * 分类模型参考 vivo 工具箱的存储清理：每类有固定的扫描口径、固定的删除命令、
 * 单独的大小与勾选状态，清理前把「清哪些类、能腾多少、哪一类有风险」写清楚。
 *
 * - 应用缓存：各应用的 `cache` 与 `code_cache`、SD 卡上的 `Android/data/&lt;包名&gt;/cache`，只清内容；
 * - 临时文件 / 缩略图与回收站：写死几个目录，整体清空；
 * - 系统日志：只删 log / anr / tombstone / dropbox 里的日志文件；
 * - 空文件与空文件夹：只在 Download、Documents、Pictures、DCIM、Movies 里动，最多 4 层；
 * - 已卸载应用残留：`Android/data|obb|media` 下不属于已装应用的目录（media 标「谨慎」）；
 * - 大文件：20 MB 以上，逐条勾选删除。
 *
 * 扫描只读（`du` / `find` / `pm list`），删除走 root 的 `rm -rf` / `find -delete`，
 * 路径必须落在 [INTERNAL_ROOT] 或 [SYSTEM_DIRS] 下，删除前统一弹确认。
 */
@Composable
fun StoragePage(onBack: () -> Unit, onOpenAppCaches: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    // 进页面不自动扫描：永远是「未扫描」状态，刷新或开始扫描才真正跑
    var scan by remember { mutableStateOf<StorageScan?>(null) }
    var started by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var cleaning by remember { mutableStateOf(false) }
    var request by remember { mutableIntStateOf(0) }
    var selectedCats by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedOrphans by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedFiles by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirm by remember { mutableStateOf(false) }

    LaunchedEffect(request) {
        if (request == 0) return@LaunchedEffect
        scanning = true
        val result = withContext(Dispatchers.IO) { scanStorage(context) }
        scan = result
        // 有内容的分类默认全选（和 vivo 工具箱一致），残留与大文件要用户自己点头
        selectedCats = result.categories.filter { it.hasContent }.map { it.id }.toSet()
        selectedOrphans = emptySet()
        selectedFiles = emptySet()
        scanning = false
    }

    val current = scan
    val chosenCats = current?.categories.orEmpty().filter { it.id in selectedCats && it.hasContent }
    val chosenOrphans = current?.orphanDirs.orEmpty().filter { it.path in selectedOrphans }
    val chosenFiles = current?.bigFiles.orEmpty().filter { it.path in selectedFiles }
    val chosenBytes = chosenCats.sumOf { it.bytes } + chosenOrphans.sumOf { it.bytes } +
        chosenFiles.sumOf { it.bytes }
    val chosenItems = chosenCats.sumOf { it.items }
    val chosenCount = chosenCats.size + chosenOrphans.size + chosenFiles.size
    // 有选中项时底部悬浮一条清理按钮；没扫描、扫描中、清理中都不占地方
    val showBar = current?.error == null && !scanning && chosenCount > 0

    fun startClean() {
        if (chosenCount == 0) {
            toast(context, "没有可清理的项目")
            return
        }
        cleaning = true
        scope.launch {
            val message = withContext(Dispatchers.IO) {
                cleanAll(chosenCats, chosenOrphans, chosenFiles)
            }
            cleaning = false
            toast(context, message)
            request++
        }
    }

    PrismScaffold(
        title = "存储分析",
        subtitle = when {
            cleaning -> "清理中…"
            scanning -> "扫描中…"
            !started -> "还没扫描"
            current?.error != null -> "读取失败"
            else -> "内部存储，${BoxFormat.bytes(current?.usage?.available ?: 0)} 可用"
        },
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxRefreshButton {
                started = true
                request++
            }
        },
    ) { padding ->
        val pageColor = PrismSurface.Page.colorOf(colors)
        Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                // 悬浮条下面留出按钮与渐隐条的高度，滚到底也压不到最后一行
                bottom = if (showBar) 132.dp else 40.dp,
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
                item { UsageCard(usage = current.usage, reclaimable = current.reclaimable) }

                item {
                    PrismCard(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        onClick = onOpenAppCaches,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "应用缓存明细",
                                    style = PrismType.Headline,
                                    color = colors.onSurface,
                                )
                                Text(
                                    text = "按应用看占了多少，可单个清理；QQ / 微信只清缓存，聊天记录不碰",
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
                        "清理项目",
                        caption = "${current.categories.count { it.hasContent }} 类有内容，勾选后一次清理",
                    )
                }
                item {
                    PrismListGroup {
                        current.categories.forEachIndexed { index, cat ->
                            CategoryRow(
                                category = cat,
                                checked = cat.id in selectedCats,
                                showDivider = index != current.categories.lastIndex,
                                onToggle = {
                                    selectedCats = selectedCats.toggle(cat.id)
                                },
                            )
                        }
                    }
                }

                if (current.orphanDirs.isNotEmpty()) {
                    item {
                        PrismSectionHeader(
                            "已卸载应用残留",
                            caption = "${current.orphanDirs.size} 个目录，逐条确认后删",
                        )
                    }
                    item {
                        PrismListGroup {
                            current.orphanDirs.forEachIndexed { index, dir ->
                                MultiSelectRow(
                                    title = dir.name,
                                    subtitle = buildString {
                                        if (dir.risky) append("谨慎，")
                                        append(dir.reason)
                                        append("，")
                                        append(displayPath(dir.path))
                                    },
                                    bytes = dir.bytes,
                                    checked = dir.path in selectedOrphans,
                                    showDivider = index != current.orphanDirs.lastIndex,
                                    onToggle = {
                                        selectedOrphans = selectedOrphans.toggle(dir.path)
                                    },
                                )
                            }
                        }
                    }
                }

                item {
                    PrismSectionHeader(
                        "大文件",
                        caption = "${current.bigFiles.size} 个文件，20 MB 以上",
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
                    PrismListFooter(
                        "只分析内部存储（/storage/emulated/0）与几个系统日志目录。系统缓存清掉后，" +
                            "应用首次启动会稍慢；空文件夹删除不进回收站；应用缓存与聊天记录是两回事。",
                    )
                    Spacer(Modifier.height(16.dp))
                }
            }
        }

            // 清理按钮悬浮在底部：勾完分类不用翻回列表末尾找按钮，滚动内容被渐隐条压住。
            if (showBar) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(24.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(pageColor.copy(alpha = 0f), pageColor),
                            ),
                        ),
                )
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(pageColor)
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 14.dp),
                ) {
                    PrismButton(
                        text = buildString {
                            append("清理选中 $chosenCount 项")
                            if (chosenBytes > 0) append("（${BoxFormat.bytes(chosenBytes)}）")
                            if (chosenBytes == 0L && chosenItems > 0) {
                                append("（$chosenItems 个文件/目录）")
                            }
                        },
                        enabled = !cleaning,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { confirm = true },
                    )
                }
            }
        }
    }

    if (confirm) {
        PrismAlert(
            title = "清理 $chosenCount 项？",
            message = buildString {
                chosenCats.forEach { append("· ${it.title}  ${formatCategorySize(it)}\n") }
                if (chosenOrphans.isNotEmpty()) {
                    append("· 已卸载应用残留  ${chosenOrphans.size} 个目录\n")
                }
                if (chosenFiles.isNotEmpty()) {
                    append("· 大文件  ${chosenFiles.size} 个\n")
                }
                if (chosenBytes > 0) append("\n共 ${BoxFormat.bytes(chosenBytes)}，删掉之后无法恢复。")
                if (chosenOrphans.any { it.risky }) {
                    append("\n其中包含 Android/media 下的目录，可能存着聊天软件收到的照片或视频。")
                }
                append("\n\n系统日志只删 log / anr / tombstone / dropbox 里的文件；空文件夹删除不进回收站。")
            },
            confirmText = "清理",
            destructive = true,
            onConfirm = {
                confirm = false
                startClean()
            },
            onDismiss = { confirm = false },
        )
    }
}

private fun formatCategorySize(category: CleanCategory): String = when {
    category.bytes > 0 -> BoxFormat.bytes(category.bytes)
    category.mode == CleanMode.EMPTY -> "${category.items} 项"
    category.items > 0 -> "${category.items} 个文件"
    else -> "已空"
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
            text = "只看 /storage/emulated/0 和几个系统日志目录",
            style = PrismType.Footnote,
            color = colors.onSurfaceVariant,
        )
        Spacer(Modifier.height(22.dp))
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                "应用缓存、临时文件、缩略图",
                "系统日志（只删日志文件）",
                "空文件与空文件夹",
                "已卸载应用的残留目录",
                "20 MB 以上的大文件",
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
            text = "按分类统计大小，文件多要十几秒；扫描期间可以退出页面",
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
        BoxLoadingHint("正在按分类统计…")
        Spacer(Modifier.height(12.dp))
        Text(
            text = "缓存、临时文件、日志、空目录和大文件各算一遍，文件多时需要十几秒",
            style = PrismType.Caption2,
            color = LocalPrismColors.current.onSurfaceVariant,
        )
    }
}

@Composable
private fun UsageCard(usage: StorageUsage, reclaimable: Long) {
    val colors = LocalPrismColors.current
    val used = (usage.total - usage.available).coerceAtLeast(0L)
    val fraction = if (usage.total > 0) (used.toDouble() / usage.total.toDouble()).toFloat() else 0f

    PrismCard(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Text(
            text = "可清理",
            style = PrismType.Caption2,
            color = colors.onSurfaceVariant,
        )
        Text(
            text = BoxFormat.bytes(reclaimable),
            style = PrismType.LargeTitle,
            color = colors.primary,
        )
        Spacer(Modifier.height(10.dp))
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
private fun CategoryRow(
    category: CleanCategory,
    checked: Boolean,
    showDivider: Boolean,
    onToggle: () -> Unit,
) {
    val colors = LocalPrismColors.current
    PrismListRow(
        title = category.title,
        subtitle = category.desc,
        showDivider = showDivider,
        enabled = category.hasContent,
        onClick = onToggle,
        leading = {
            PrismCheckbox(
                checked = checked && category.hasContent,
                onCheckedChange = { onToggle() },
                enabled = category.hasContent,
            )
        },
        trailing = {
            Text(
                text = if (category.hasContent) formatCategorySize(category) else "已空",
                style = PrismType.FootnoteEmphasized,
                color = if (category.hasContent) colors.onSurface else colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
    )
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
                overflow = TextOverflow.Ellipsis,
                softWrap = false,
            )
        },
    )
}

private fun Set<String>.toggle(path: String): Set<String> =
    if (path in this) this - path else this + path

private fun displayPath(path: String): String =
    path.replaceFirst(INTERNAL_ROOT, "/sdcard")

// ---------------------------------------------------------------- 扫描

private fun scanStorage(context: Context): StorageScan {
    val usage = runCatching {
        val stat = StatFs(INTERNAL_ROOT)
        StorageUsage(stat.totalBytes, stat.availableBytes)
    }.getOrElse { StorageUsage(0L, 0L) }

    val categories = listOf(
        cacheCategory(),
        dirCategory(
            id = "tmp",
            title = "临时文件",
            desc = "安装残留与调试临时目录，整体清空",
            paths = listOf(
                "/data/local/tmp",
                "$INTERNAL_ROOT/tmp",
                "$INTERNAL_ROOT/.tmp",
            ),
        ),
        dirCategory(
            id = "thumbs",
            title = "缩略图与回收站",
            desc = "相册、文件管理器的缩略图缓存与回收站",
            paths = listOf(
                "$INTERNAL_ROOT/DCIM/.thumbnails",
                "$INTERNAL_ROOT/Pictures/.thumbnails",
                "$INTERNAL_ROOT/.thumbnails",
                "$INTERNAL_ROOT/.trash",
                "$INTERNAL_ROOT/.recycle",
            ),
        ),
        logsCategory(),
        emptyCategory(),
    )
    val orphans = findOrphanDirs(context)
    val bigFiles = findBigFiles(INTERNAL_ROOT)

    if (categories.none { it.hasContent } && orphans.isEmpty() && bigFiles.isEmpty() &&
        usage.total == 0L
    ) {
        return StorageScan(
            usage = usage,
            categories = categories,
            orphanDirs = emptyList(),
            bigFiles = emptyList(),
            error = "读不到内部存储。root 未授权，或 /storage/emulated/0 不可访问。",
        )
    }
    return StorageScan(usage, categories, orphans, bigFiles)
}

/** 应用缓存：只统计 `cache` 与 `code_cache`，返回内容大小。 */
private fun cacheCategory(): CleanCategory {
    val out = Root.exec(
        "du -skx -s /data/data/*/cache /data/data/*/code_cache " +
            "$INTERNAL_ROOT/Android/data/*/cache 2>/dev/null",
        90_000,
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
    return CleanCategory(
        id = "cache",
        title = "应用缓存",
        desc = if (packages.isEmpty()) {
            "各应用的 cache / code_cache，目录本身保留"
        } else {
            "${packages.size} 个应用的 cache / code_cache，目录本身保留"
        },
        mode = CleanMode.CACHE,
        paths = listOf("/data/data/*/cache", "$INTERNAL_ROOT/Android/data/*/cache"),
        bytes = bytes,
    )
}

/** 整目录清空：给一组写死的路径，统计它们的 `du` 之和。 */
private fun dirCategory(
    id: String,
    title: String,
    desc: String,
    paths: List<String>,
): CleanCategory {
    val existing = existingDirs(paths)
    return CleanCategory(
        id = id,
        title = title,
        desc = desc,
        mode = CleanMode.DIR,
        paths = existing,
        bytes = duSizes(existing).values.sum(),
    )
}

/** 系统日志：只算 log / anr / tombstone / dropbox 里的日志文件。 */
private fun logsCategory(): CleanCategory {
    val paths = listOf("/data/log", "/data/anr", "/data/tombstones", "/data/system/dropbox")
        .let { existingDirs(it) }
    var bytes = 0L
    var items = 0
    for (path in paths) {
        val out = Root.exec(
            "find ${BoxShell.quote(path)} -maxdepth 1 -type f " +
                "\\( ${LOG_NAME_TEST.joinToString(" -o ")} \\) -exec stat -c '%s' {} + 2>/dev/null",
            60_000,
        )
        out.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
            val size = line.toLongOrNull() ?: return@forEach
            bytes += size
            items++
        }
    }
    return CleanCategory(
        id = "logs",
        title = "系统日志",
        desc = "log / anr / tombstone / dropbox 里的日志文件，目录内其他内容不动",
        mode = CleanMode.LOGS,
        paths = paths,
        bytes = bytes,
        items = items,
    )
}

/** 空文件与空文件夹：只数不删，返回「项」。 */
private fun emptyCategory(): CleanCategory {
    val roots = listOf(
        "$INTERNAL_ROOT/Download",
        "$INTERNAL_ROOT/Documents",
        "$INTERNAL_ROOT/Pictures",
        "$INTERNAL_ROOT/DCIM",
        "$INTERNAL_ROOT/Movies",
    ).let { existingDirs(it) }
    var items = 0
    for (root in roots) {
        val quoted = BoxShell.quote(root)
        items += count("find $quoted -maxdepth $EMPTY_DEPTH -type f -empty " +
            "! -name '.*' ! -iname 'nomedia' 2>/dev/null | wc -l")
        items += count(
            "find $quoted -maxdepth $EMPTY_DEPTH -depth -type d -empty " +
                "! -name '.*' ! -name 'Android' 2>/dev/null | wc -l",
        )
    }
    return CleanCategory(
        id = "empty",
        title = "空文件与空文件夹",
        desc = "0 字节文件与空目录，只在 Download、Documents、Pictures、DCIM、Movies 里动",
        mode = CleanMode.EMPTY,
        paths = roots,
        items = items,
    )
}

private val LOG_NAME_TEST = listOf(
    "-name '*.log'",
    "-name 'anr_*'",
    "-name 'tombstone*'",
    "-name '*.txt'",
    "-name '*.gz'",
    "-name '*.zip'",
)

private fun count(cmd: String): Int =
    Root.exec(cmd, 60_000).trim().toIntOrNull() ?: 0

/** 一次 root 调用挑出真正存在的目录：每个目录单开一次 su 太慢，扫 20 个目录要等两秒。 */
private fun existingDirs(paths: List<String>): List<String> {
    if (paths.isEmpty()) return emptyList()
    val script = paths.joinToString("\n") {
        "[ -d ${BoxShell.quote(it)} ] && echo ${BoxShell.quote(it)}"
    }
    val found = Root.exec(script, 30_000).lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toSet()
    return paths.filter { it in found }
}

/** 一条 `du` 收一批目录的字节数；缺失的路径不会出现在结果里。 */
private fun duSizes(paths: List<String>): Map<String, Long> {
    if (paths.isEmpty()) return emptyMap()
    val cmd = paths.joinToString(" ") { "du -skx -s ${BoxShell.quote(it)} 2>/dev/null" }
    val sizes = HashMap<String, Long>(paths.size)
    Root.exec(cmd, 180_000).lineSequence().forEach { line ->
        val match = Regex("^(\\d+)\\s+(.+)$").find(line.trim()) ?: return@forEach
        val kb = match.groupValues[1].toLongOrNull() ?: return@forEach
        sizes[match.groupValues[2].trim()] = kb * 1024
    }
    return sizes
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
 * 已卸载应用残留：`Android/data|obb|media` 下不属于已装应用的目录。
 *
 * 只认这三个目录，避免误删；`Android/media` 可能存着聊天软件收到的照片，标成谨慎项。
 */
private fun findOrphanDirs(context: Context): List<JunkDir> {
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
    val pending = ArrayList<Pair<String, String>>() // path to 来源
    for (base in listOf(
        "$INTERNAL_ROOT/Android/data",
        "$INTERNAL_ROOT/Android/obb",
        "$INTERNAL_ROOT/Android/media",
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
            pending.add(path to base)
        }
    }
    val sizes = duSizes(pending.map { it.first })
    for ((path, base) in pending) {
        result.add(
            JunkDir(
                path = path,
                name = path.substringAfterLast('/'),
                reason = when {
                    base.endsWith("obb") -> "已卸载应用的 OBB 残留"
                    base.endsWith("media") -> "已卸载应用的媒体目录"
                    else -> "已卸载应用的数据残留"
                },
                bytes = sizes[path] ?: 0L,
                risky = base.endsWith("media"),
            ),
        )
    }
    return result.sortedByDescending { it.bytes }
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

// ---------------------------------------------------------------- 清理

/** 删除前最后一道：只允许内部存储与几个写死的系统目录。 */
private fun canTouch(path: String): Boolean {
    if (path.contains("..")) return false
    if (path in SYSTEM_DIRS) return true
    return path.startsWith("$INTERNAL_ROOT/")
}

private fun cleanAll(
    categories: List<CleanCategory>,
    orphans: List<JunkDir>,
    files: List<DiskFile>,
): String {
    if (categories.isEmpty() && orphans.isEmpty() && files.isEmpty()) return "没有可清理的项目"

    var freed = 0L
    var categoryCount = 0
    var orphanCount = 0
    var fileCount = 0
    val failed = ArrayList<String>()

    for (category in categories) {
        val script = when (category.mode) {
            CleanMode.CACHE -> cacheScript()
            CleanMode.DIR -> dirScript(category.paths)
            CleanMode.LOGS -> logsScript(category.paths)
            CleanMode.EMPTY -> emptyScript(category.paths)
            CleanMode.ORPHAN -> orphanScript(category.paths)
        }
        if (script.isBlank()) continue
        val out = Root.exec(script, 300_000).trim()
        if (out.isNotEmpty()) failed.add("${category.title}：${out.take(80)}")
        freed += category.bytes
        categoryCount++
    }

    val orphanTargets = orphans.map { it.path }.filter(::canTouch)
    if (orphanTargets.isNotEmpty()) {
        val out = Root.exec(orphanScript(orphanTargets), 120_000).trim()
        if (out.isNotEmpty()) failed.add("残留目录：${out.take(80)}")
        freed += orphans.filter { it.path in orphanTargets }.sumOf { it.bytes }
        orphanCount = orphanTargets.size
    }

    val fileTargets = files.map { it.path }.filter(::canTouch)
    if (fileTargets.isNotEmpty()) {
        val out = Root.exec(deleteFilesScript(fileTargets), 120_000).trim()
        if (out.isNotEmpty()) failed.add("大文件：${out.take(80)}")
        freed += files.filter { it.path in fileTargets }.sumOf { it.bytes }
        fileCount = fileTargets.size
    }

    return buildString {
        val parts = buildList {
            if (categoryCount > 0) add("$categoryCount 类")
            if (orphanCount > 0) add("$orphanCount 个残留目录")
            if (fileCount > 0) add("$fileCount 个大文件")
        }
        append("已清理 ${parts.joinToString("、")}")
        if (freed > 0) append("，释放 ${BoxFormat.bytes(freed)}")
        if (failed.isNotEmpty()) append("，${failed.size} 处有问题：${failed.first()}")
    }
}

private fun cacheScript(): String = """
    for d in /data/data/*/cache /data/data/*/code_cache $INTERNAL_ROOT/Android/data/*/cache; do
      [ -d "${'$'}d" ] || continue
      rm -rf "${'$'}d"/* "${'$'}d"/.[!.]* 2>/dev/null
    done
""".trimIndent()

private fun dirScript(paths: List<String>): String = paths
    .filter(::canTouch)
    .joinToString("\n") {
        "find ${BoxShell.quote(it)} -mindepth 1 -maxdepth 1 -exec rm -rf {} + 2>/dev/null"
    }

private fun logsScript(paths: List<String>): String = paths
    .filter(::canTouch)
    .joinToString("\n") {
        "find ${BoxShell.quote(it)} -maxdepth 1 -type f " +
            "\\( ${LOG_NAME_TEST.joinToString(" -o ")} \\) -delete 2>/dev/null"
    }

private fun emptyScript(paths: List<String>): String = paths
    .filter(::canTouch)
    .joinToString("\n") { root ->
        val quoted = BoxShell.quote(root)
        "find $quoted -maxdepth $EMPTY_DEPTH -type f -empty ! -name '.*' ! -iname 'nomedia' -delete 2>/dev/null\n" +
            "find $quoted -maxdepth $EMPTY_DEPTH -depth -type d -empty ! -name '.*' ! -name 'Android' -delete 2>/dev/null"
    }

private fun orphanScript(paths: List<String>): String = paths
    .filter(::canTouch)
    .joinToString("\n") { "rm -rf ${BoxShell.quote(it)} 2>/dev/null" }

private fun deleteFilesScript(paths: List<String>): String = paths
    .filter(::canTouch)
    .joinToString("\n") { "rm -f ${BoxShell.quote(it)} 2>/dev/null" }
