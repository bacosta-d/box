package com.bacosta.d.box

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import ui.feice.mochi.basic.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxFormat
import com.bacosta.d.box.core.BoxShell
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismCheckbox
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class CacheEntry(
    val pkg: String,
    val label: String,
    val bytes: Long,
    val userApp: Boolean,
    /** 聊天记录是高价值数据，这类应用只清缓存，文案要写明。 */
    val social: Boolean,
)

/** 常见的社交 / 通讯应用：缓存可以清，聊天记录、图片、数据库一律不碰。 */
private val socialPackages = setOf(
    "com.tencent.mm",
    "com.tencent.mobileqq",
    "com.tencent.tim",
    "com.tencent.wework",
    "com.alibaba.android.rimet",
    "com.ss.android.lark",
    "org.telegram.messenger",
    "com.whatsapp",
)

/**
 * 应用缓存：按应用列出缓存占用，支持单个或批量清理。
 *
 * 清理范围写死在 [clearCaches] 里，只有：
 * `/data/data/<pkg>/cache`、`/data/data/<pkg>/code_cache`、`/sdcard/Android/data/<pkg>/cache`。
 * 微信 / QQ 的 `MicroMsg`、`Tencent` 目录（聊天记录、图片、文件）完全不在范围内。
 */
@Composable
fun AppCachePage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var entries by remember { mutableStateOf<List<CacheEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var reload by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pending by remember { mutableStateOf<List<CacheEntry>?>(null) }

    LaunchedEffect(reload) {
        loading = true
        entries = withContext(Dispatchers.IO) { loadCaches(context) }
        selected = emptySet()
        loading = false
    }

    val (total, chosen, chosenBytes) = remember(entries, selected) {
        var totalBytes = 0L
        var selectedBytes = 0L
        val chosenList = ArrayList<CacheEntry>()
        for (e in entries) {
            totalBytes += e.bytes
            if (e.pkg in selected) {
                chosenList += e
                selectedBytes += e.bytes
            }
        }
        Triple(totalBytes, chosenList, selectedBytes)
    }

    fun clear(targets: List<CacheEntry>) {
        if (targets.isEmpty()) return
        scope.launch {
            val message = withContext(Dispatchers.IO) { clearCaches(targets.map { it.pkg }) }
            toast(context, message)
            reload++
        }
    }

    PrismScaffold(
        title = "应用缓存",
        subtitle = when {
            loading -> "统计中…"
            else -> "${entries.size} 个应用，共 ${BoxFormat.bytes(total)}"
        },
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxHelpButton(
                ToolHelp(
                    title = "应用缓存",
                    sections = listOf(
                        helpText(
                            "只删 cache / code_cache 目录里的内容，应用的数据库、聊天记录、" +
                                "图片与下载文件都不动。微信、QQ 的 MicroMsg / Tencent 目录不在清理范围。",
                        ),
                    ),
                ),
            )
            BoxRefreshButton { reload++ }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = 40.dp,
            ),
        ) {
            if (loading) {
                item { BoxLoadingHint("正在统计各应用的缓存…") }
            } else if (entries.isEmpty()) {
                item {
                    BoxEmptyState(
                        title = "没有可清理的缓存",
                        message = "各应用的 cache 目录都是空的",
                    )
                }
            } else {
                item {
                    PrismSectionHeader(
                        "缓存占用",
                        caption = if (selected.isEmpty()) {
                            "点一下选中，可批量清理"
                        } else {
                            "已选 ${selected.size} 个应用，共 ${BoxFormat.bytes(chosenBytes)}"
                        },
                        trailing = {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (selected.isEmpty()) {
                                    PrismChip(
                                        text = "全选",
                                        selected = false,
                                        onClick = { selected = entries.map { it.pkg }.toSet() },
                                    )
                                } else {
                                    PrismChip(
                                        text = "取消",
                                        selected = true,
                                        onClick = { selected = emptySet() },
                                    )
                                }
                                PrismTonalButton(
                                    text = if (selected.isEmpty()) "清理全部" else "清理",
                                    onClick = {
                                        pending = if (selected.isEmpty()) entries else chosen
                                    },
                                )
                            }
                        },
                    )
                }
                item {
                    PrismListGroup {
                        entries.forEachIndexed { index, entry ->
                            CacheRow(
                                entry = entry,
                                checked = entry.pkg in selected,
                                showDivider = index != entries.lastIndex,
                                onToggle = {
                                    selected = if (entry.pkg in selected) {
                                        selected - entry.pkg
                                    } else {
                                        selected + entry.pkg
                                    }
                                },
                            )
                        }
                    }
                }
                item {
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }

    val targets = pending
    if (targets != null) {
        val bytes = targets.sumOf { it.bytes }
        val humans = targets.take(3).joinToString("、") { it.label }
        PrismAlert(
            title = "清理 ${targets.size} 个应用的缓存？",
            message = "${if (targets.size > 3) "$humans 等" else humans}，约 ${BoxFormat.bytes(bytes)}。" +
                "只清 cache 目录，聊天记录与图片不动。",
            confirmText = "清理",
            destructive = true,
            onConfirm = {
                pending = null
                clear(targets)
            },
            onDismiss = { pending = null },
        )
    }
}

@Composable
private fun CacheRow(
    entry: CacheEntry,
    checked: Boolean,
    showDivider: Boolean,
    onToggle: () -> Unit,
) {
    val colors = LocalPrismColors.current
    PrismListRow(
        title = entry.label,
        subtitle = buildString {
            append(entry.pkg)
            if (entry.social) append("，只清缓存，聊天记录不动")
        },
        showDivider = showDivider,
        onClick = onToggle,
        leading = {
            PrismCheckbox(checked = checked, onCheckedChange = { onToggle() })
        },
        trailing = {
            Text(
                text = BoxFormat.bytes(entry.bytes),
                style = PrismType.FootnoteEmphasized,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
    )
}

private fun loadCaches(context: Context): List<CacheEntry> {
    val sizes = readCacheSizes()
    if (sizes.isEmpty()) return emptyList()
    val pm = context.packageManager
    val result = ArrayList<CacheEntry>(sizes.size)
    for ((pkg, bytes) in sizes) {
        if (bytes <= 0L) continue
        val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()
        if (info == null) continue
        val label = runCatching { pm.getApplicationLabel(info).toString() }.getOrDefault(pkg)
        result.add(
            CacheEntry(
                pkg = pkg,
                label = label,
                bytes = bytes,
                userApp = (info.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0,
                social = pkg in socialPackages,
            ),
        )
    }
    return result.sortedWith(compareByDescending<CacheEntry> { it.bytes }.thenBy { it.label })
}

/**
 * 清理缓存：只动 cache / code_cache 里的内容，目录本身保留（属主与 SELinux 上下文不变）。
 *
 * 明确不碰：`/data/data/<pkg>` 下除 cache 以外的一切、
 * `/sdcard/Android/data/<pkg>` 下除 cache 以外的一切。
 */
private fun clearCaches(packages: List<String>): String {
    if (packages.isEmpty()) return "没有要清理的应用"
    val safe = packages.filter { BoxFormat.PACKAGE_RE.matches(it) }
    if (safe.isEmpty()) return "包名不合法，已取消"

    val script = safe.joinToString("\n") { pkg ->
        """
        for d in /data/data/$pkg/cache /data/data/$pkg/code_cache $INTERNAL_ROOT/Android/data/$pkg/cache; do
          [ -d "${'$'}d" ] || continue
          rm -rf "${'$'}d"/* "${'$'}d"/.[!.]* 2>/dev/null
        done
        """.trimIndent()
    }
    val out = Root.exec(script, 180_000).trim()
    return if (out.isEmpty()) "已清理 ${safe.size} 个应用的缓存" else "清理完成：${out.take(120)}"
}
