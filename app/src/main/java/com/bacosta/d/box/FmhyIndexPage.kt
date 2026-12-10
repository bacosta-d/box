package com.bacosta.d.box

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismType
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val fmhyIntervals = longArrayOf(
    0L,
    6L * 60 * 60 * 1000,
    24L * 60 * 60 * 1000,
    72L * 60 * 60 * 1000,
    168L * 60 * 60 * 1000,
)

private fun fmhyIntervalLabel(ms: Long): String = when (ms) {
    0L -> "关闭"
    6L * 60 * 60 * 1000 -> "每 6 小时"
    24L * 60 * 60 * 1000 -> "每天"
    72L * 60 * 60 * 1000 -> "每 3 天"
    168L * 60 * 60 * 1000 -> "每周"
    else -> "每 ${ms / (60 * 60 * 1000)} 小时"
}

private fun fmhyTime(ms: Long): String = if (ms <= 0L) {
    "内置快照"
} else {
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ms))
}

private fun fmhySubtitle(entry: FmhyEntry): String {
    val category = FmhyIndexRepository.titleOf(entry.categoryId)
    val body = entry.desc.ifBlank { category }
    return if (entry.section.isBlank() || entry.section == "资源") {
        "$body · $category"
    } else {
        "$body · $category / ${entry.section}"
    }
}

private fun fmhyOpen(context: Context, url: String) {
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }.onFailure { toast(context, "没有浏览器能打开") }
}

@Composable
fun FmhyIndexPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val prefs = remember { BoxPrefs(context) }
    val scope = rememberCoroutineScope()

    var snapshot by remember { mutableStateOf(FmhyIndexRepository.snapshot(context)) }
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("all") }
    var limit by remember { mutableIntStateOf(80) }
    var busy by remember { mutableStateOf(false) }
    var interval by remember { mutableLongStateOf(prefs.fmhyUpdateIntervalMs) }

    LaunchedEffect(Unit) {
        val updated = FmhyIndexRepository.refreshIfDue(context)
        if (updated != null) {
            snapshot = updated
            toast(context, "资源索引已自动更新")
        }
    }
    LaunchedEffect(query, category) { limit = 80 }

    fun refresh() {
        if (busy) return
        busy = true
        scope.launch {
            val result = runCatching { FmhyIndexRepository.pull(context, force = true) }
            busy = false
            result.onSuccess {
                snapshot = it
                toast(context, "资源索引已刷新")
            }.onFailure {
                toast(context, "更新失败：${it.message ?: "未知错误"}")
            }
        }
    }

    val filtered = remember(snapshot, query, category) {
        FmhyIndexRepository.search(snapshot, query, category)
    }
    val visible = filtered.take(limit)
    val chips = remember(snapshot) {
        listOf("all" to "全部") + snapshot.categories.map { it.id to it.title }
    }
    val fetched = fmhyTime(snapshot.fetchedAt)
    val menuOptions = listOf(
        "auto" to "自动更新：${fmhyIntervalLabel(interval)}",
        "refresh" to if (busy) "正在刷新…" else "立即刷新",
    )

    PrismScaffold(
        title = "资源索引",
        subtitle = "${snapshot.entries.size} 条 · $fetched",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxDropdownAnchor(
                options = menuOptions,
                selected = "",
                onPick = { key ->
                    when (key) {
                        "auto" -> {
                            val index = fmhyIntervals.indexOf(interval)
                            val next = fmhyIntervals[(index + 1) % fmhyIntervals.size]
                            prefs.fmhyUpdateIntervalMs = next
                            interval = next
                        }
                        "refresh" -> refresh()
                    }
                },
            ) { onClick ->
                PrismBarButton(onClick = onClick) {
                    Icon(
                        Icons.Rounded.MoreVert,
                        contentDescription = "更多",
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = 40.dp,
            ),
        ) {
            item {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    PrismSearchField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = "搜名称、说明或分类",
                    )
                }
            }

            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    chips.forEach { (id, title) ->
                        PrismChip(
                            text = title,
                            selected = category == id,
                            onClick = { category = id },
                        )
                    }
                }
            }

            item {
                PrismSectionHeader(
                    title = "资源",
                    caption = "共 ${filtered.size} 条",
                    first = true,
                )
                if (filtered.isEmpty()) {
                    androidx.compose.material3.Text(
                        text = if (query.isBlank()) "这个分类还没有资源" else "没有匹配“$query”的资源",
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp),
                    )
                } else {
                    PrismListGroup {
                        visible.forEachIndexed { index, entry ->
                            PrismListRow(
                                title = entry.name,
                                titleStyle = PrismType.SubheadlineEmphasized,
                                subtitle = fmhySubtitle(entry),
                                subtitleStyle = PrismType.Footnote,
                                showDivider = index != visible.lastIndex,
                                onClick = { fmhyOpen(context, entry.url) },
                                trailing = { BoxCopyButton(entry.url, "复制") },
                            )
                        }
                    }
                }
            }

            if (filtered.size > visible.size) {
                item {
                    Spacer(Modifier.height(12.dp))
                    PrismButton(
                        text = "显示更多（还有 ${filtered.size - visible.size} 条）",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        onClick = { limit += 80 },
                    )
                }
            }

            item {
                PrismListFooter("数据来自 fmhy/edit 的 docs 文档；点条目用浏览器打开，右侧「复制」只复制完整地址。")
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}
