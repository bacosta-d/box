package com.bacosta.d.box

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxShell
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSheetHeader
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class PropEntry(val key: String, val value: String)

private const val PROP_ROW_LIMIT = 400

/**
 * 系统属性编辑：读 `getprop`，写 `resetprop`（Magisk）或退回 `setprop`。
 *
 * resetprop 改的是内存里的属性存储，重启失效；没有 Magisk 时退而用 setprop，
 * 只影响当前启动。两类写入都只限 `[A-Za-z0-9_.-]` 的键名，避免拼出奇怪命令。
 */
@Composable
fun PropPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var props by remember { mutableStateOf<List<PropEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }
    var backend by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<PropEntry?>(null) }

    LaunchedEffect(reload) {
        loading = true
        val result = withContext(Dispatchers.IO) { loadProps() }
        props = result.first
        backend = result.second
        loading = false
    }

    val shown = remember(props, query) {
        if (query.isBlank()) props.take(PROP_ROW_LIMIT)
        else props.filter {
            it.key.contains(query, true) || it.value.contains(query, true)
        }.take(PROP_ROW_LIMIT)
    }

    PrismScaffold(
        title = "系统属性",
        subtitle = when {
            loading -> "读取中…"
            backend == "resetprop" -> "${props.size} 项 · resetprop"
            else -> "${props.size} 项 · ${backend.ifEmpty { "setprop" }}"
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
                PrismSearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "搜索属性名或值",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
            item {
                PrismSectionHeader("属性", caption = "共 ${shown.size} 项，点开可修改")
            }
            if (loading) {
                item { BoxLoadingHint("读取系统属性…") }
            } else if (shown.isEmpty()) {
                item { BoxEmptyState(title = "没有匹配的属性", message = "换个关键词试试") }
            } else {
                item {
                    PrismListGroup {
                        shown.forEachIndexed { index, entry ->
                            PrismListRow(
                                title = entry.key,
                                subtitle = entry.value.ifEmpty { "（空）" },
                                showDivider = index != shown.lastIndex,
                                onClick = { editing = entry },
                                trailing = {
                                    Text(
                                        text = if (entry.value.isEmpty()) "空" else "改",
                                        style = PrismType.Caption2,
                                        color = colors.onSurfaceVariant,
                                    )
                                },
                            )
                        }
                    }
                }
            }
            item {
                PrismListFooter(
                    "写入优先用 resetprop（Magisk，重启失效）；没有 Magisk 时退回 setprop，" +
                        "只影响当前开机。改错属性可能导致开机异常，改之前记下原值。",
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    val editingEntry = editing
    if (editingEntry != null) {
        PropEditSheet(
            entry = editingEntry,
            backend = backend,
            onDismiss = { editing = null },
            onApply = { value ->
                editing = null
                scope.launch {
                    val out = withContext(Dispatchers.IO) { applyProp(editingEntry.key, value, backend) }
                    toast(context, out)
                    reload++
                }
            },
        )
    }
}

@Composable
private fun PropEditSheet(
    entry: PropEntry,
    backend: String,
    onDismiss: () -> Unit,
    onApply: (String) -> Unit,
) {
    val colors = LocalPrismColors.current
    var value by remember(entry.key) { mutableStateOf(entry.value) }

    PrismModalSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        Column(Modifier.fillMaxWidth()) {
            PrismSheetHeader(title = entry.key, subtitle = "当前值")
            PrismCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                Text(
                    text = entry.value.ifEmpty { "（空）" },
                    style = PrismType.Footnote,
                    color = colors.onSurface,
                )
            }
            Spacer(Modifier.height(12.dp))
            PrismSearchField(
                value = value,
                onValueChange = { value = it },
                placeholder = "新值",
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (backend == "resetprop") {
                    "用 resetprop 写入，重启后回到系统值"
                } else {
                    "没有 resetprop，用 setprop 写入，只影响当前开机"
                },
                style = PrismType.Caption2,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PrismTonalButton(
                    text = "恢复原值",
                    modifier = Modifier.weight(1f),
                    onClick = { value = entry.value },
                )
                PrismButton(
                    text = "写入",
                    modifier = Modifier.weight(1f),
                    onClick = { onApply(value) },
                )
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

private fun loadProps(): Pair<List<PropEntry>, String> {
    val backend = if (Root.exec("command -v resetprop 2>/dev/null", 8_000).trim().isNotEmpty()) {
        "resetprop"
    } else {
        "setprop"
    }
    val out = Root.exec("getprop 2>/dev/null", 20_000)
    val entries = out.lineSequence().mapNotNull { line ->
        val match = Regex("^\\[(.+?)]: \\[(.*)]").find(line.trim())
            ?: return@mapNotNull null
        PropEntry(match.groupValues[1], match.groupValues[2])
    }.sortedBy { it.key }.toList()
    return entries to backend
}

private fun applyProp(key: String, value: String, backend: String): String {
    if (!Regex("^[A-Za-z0-9_.-]+$").matches(key)) return "属性名不合法"
    val quotedKey = BoxShell.quote(key)
    val quotedValue = BoxShell.quote(value)
    val cmd = if (backend == "resetprop") {
        "resetprop $quotedKey $quotedValue"
    } else {
        "setprop $quotedKey $quotedValue"
    }
    val result = Root.exec(cmd, 15_000).trim()
    val check = Root.exec("getprop $quotedKey", 8_000).trim()
    return if (check == value) {
        "已写入 $key"
    } else {
        "写入结果：${result.ifEmpty { check }.take(120)}"
    }
}
