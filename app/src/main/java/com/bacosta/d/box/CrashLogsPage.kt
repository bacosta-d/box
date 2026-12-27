package com.bacosta.d.box

import ui.feice.mochi.icons.MochiLucideIcon

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val FILTER_ALL = 0
private const val FILTER_APP = 1
private const val FILTER_SYSTEM = 2
private const val FILTER_NATIVE = 3

@Composable
fun CrashLogsPage(
    onBack: () -> Unit,
    onOpen: (CrashLogs.Entry) -> Unit,
    showSystemLogs: Boolean,
) {
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var entries by remember { mutableStateOf<List<CrashLogs.Entry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var filter by remember { mutableIntStateOf(FILTER_ALL) }

    fun load() {
        scope.launch {
            loading = true
            error = null
            runCatching { withContext(Dispatchers.IO) { CrashLogs.list() } }
                .onSuccess { entries = it }
                .onFailure { error = it.message ?: it.toString() }
            loading = false
        }
    }

    LaunchedEffect(Unit) { load() }

    val shown = remember(entries, showSystemLogs, filter) {
        entries.filter { e ->
            if (!showSystemLogs && isSystemEntry(e)) return@filter false
            when (filter) {
                FILTER_APP -> e.rawName.startsWith("data_app")
                FILTER_SYSTEM -> e.rawName.startsWith("system_")
                FILTER_NATIVE -> e.source == CrashLogs.Source.Tombstone ||
                    e.rawName.contains("native_crash")
                else -> true
            }
        }
    }

    PrismScaffold(
        title = "系统异常日志",
        subtitle = when {
            loading -> "读取中…"
            error != null -> "读取失败"
            else -> "共 ${shown.size} 条"
        },
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxHelpButton(
                ToolHelp(
                    title = "系统异常日志",
                    sections = listOf(
                        helpText(
                            "只读：不会删除或修改系统日志。点一条查看全文。",
                        ),
                    ),
                ),
            )
            BoxRefreshButton { load() }
        },
    ) { padding ->
        BoxSwipeTabs(
            options = listOf("全部", "应用", "系统", "原生"),
            selected = filter,
            onSelect = { filter = it },
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding()),
            pageModifier = Modifier.fillMaxSize(),
        ) { page ->
            val pageShown = remember(entries, showSystemLogs, page) {
                entries.filter { e ->
                    if (!showSystemLogs && isSystemEntry(e)) return@filter false
                    when (page) {
                        1 -> e.rawName.startsWith("data_app")
                        2 -> e.rawName.startsWith("system_")
                        3 -> e.source == CrashLogs.Source.Tombstone ||
                            e.rawName.contains("native_crash")
                        else -> true
                    }
                }
            }
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 40.dp),
            ) {
                val errorText = error
                if (errorText != null) {
                    item {
                        BoxEmptyState(
                            title = "读取失败",
                            message = "$errorText\n\n确认 root 已授权，然后点右上角刷新。",
                        )
                    }
                }
                if (loading) {
                    item {
                        BoxLoadingHint("正在扫描 /data/system/dropbox 与 /data/tombstones…")
                    }
                } else if (pageShown.isEmpty() && error == null) {
                    item {
                        BoxEmptyState(
                            title = "没有异常记录",
                            message = "系统 dropbox 和 tombstone 里都没有崩溃、ANR 或看门狗记录。",
                        )
                    }
                }
                if (pageShown.isNotEmpty()) {
                    item {
                        PrismSectionHeader("记录", caption = "按时间倒序", first = true)
                        PrismListGroup {
                            pageShown.forEachIndexed { index, entry ->
                                PrismListRow(
                                    title = entry.title,
                                    subtitle = entrySubtitle(entry),
                                    showDivider = index != pageShown.lastIndex,
                                    onClick = { onOpen(entry) },
                                    leading = {
                                        MochiLucideIcon(
                                            name = iconFor(entry),
                                            contentDescription = null,
                                            tint = colors.onSurfaceVariant,
                                            size = 22.dp,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    },
                                    trailing = {
                                        Text(
                                            text = entry.sizeBytes.formatBytes(),
                                            style = PrismType.Caption2,
                                            color = colors.onSurfaceVariant,
                                        )
                                    },
                                )
                            }
                        }
                        Spacer(Modifier.height(32.dp))
                    }
                }
            }
        }
    }
}

private fun entrySubtitle(entry: CrashLogs.Entry): String {
    val time = if (entry.timeMs == 0L) "当前缓冲区" else entry.timeMs.formatTime()
    return "$time · ${entry.rawName}"
}

private fun iconFor(entry: CrashLogs.Entry): String = when (entry.source) {
    CrashLogs.Source.Tombstone -> "cpu"
    CrashLogs.Source.Logcat -> "newspaper"
    CrashLogs.Source.Dropbox -> "bug"
}

private fun isSystemEntry(entry: CrashLogs.Entry): Boolean =
    entry.rawName.startsWith("system_") || entry.rawName.contains("watchdog")

private fun withBottom(padding: PaddingValues): PaddingValues =
    PaddingValues(top = padding.calculateTopPadding(), bottom = 40.dp)
