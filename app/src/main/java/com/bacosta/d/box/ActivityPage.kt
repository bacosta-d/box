package com.bacosta.d.box

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class ActivityEntry(
    val pkg: String,
    val activity: String,
    val label: String,
)

/** 一次渲染多少行；「显示更多」每次再加这么多。 */
private const val PAGE = 100

/** 打开一个 Activity，失败时给出提示。 */
private fun openEntry(context: Context, entry: ActivityEntry) {
    val intent = Intent().apply {
        component = ComponentName(entry.pkg, entry.activity)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
        .onSuccess { toast(context, "已打开 ${entry.activity.substringAfterLast('.')}") }
        .onFailure {
            toast(context, "打开失败：" + (it.message ?: it.javaClass.simpleName))
        }
}

/**
 * Activity 页：列出各应用里没有桌面入口的 exported Activity，点击直接启动。
 *
 * 与进程页同属「Activity 和进程」工具，由 ActivityProcessPage 在两页之间切换。
 */
@Composable
fun ActivityPage(onBack: () -> Unit, header: (@Composable () -> Unit)? = null) {
    val context = LocalContext.current

    var entries by remember { mutableStateOf<List<ActivityEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var version by remember { mutableIntStateOf(0) }
    // Activity 可能有上千个，一次全渲染会卡；先出一批，用户往下翻再继续。
    var limit by remember { mutableIntStateOf(PAGE) }

    LaunchedEffect(version) {
        loading = true
        entries = withContext(Dispatchers.IO) { loadActivities(context) }
        loading = false
    }

    val shown = remember(entries, query) {
        entries.filter { e ->
            query.isBlank() ||
                e.label.contains(query, true) ||
                e.pkg.contains(query, true) ||
                e.activity.contains(query, true)
        }
    }
    // 搜索词变化时回到第一页
    LaunchedEffect(query) { limit = PAGE }

    PrismScaffold(
        title = "Activity",
        // 副标题是页面级说明，不拿它当加载指示器；条数与加载态都放内容区。
        subtitle = "直接打开应用的 Activity",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxHelpButton(
                ToolHelp(
                    title = "Activity 和进程",
                    sections = listOf(
                        helpText(
                            "只列出没有桌面入口的 exported Activity；" +
                                "部分页面需要额外参数，打开后可能空白或直接退出。",
                        ),
                    ),
                ),
            )
            BoxRefreshButton { version++ }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = 40.dp,
            ),
        ) {
            if (header != null) {
                item {
                    Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { header() }
                }
            }
            item {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    PrismSearchField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = "搜索应用、包名或 Activity",
                    )
                }
            }
            item {
                PrismSectionHeader(
                    "可直接打开",
                    caption = if (loading) {
                        "读取中"
                    } else {
                        "${shown.size} 个，按应用名排序"
                    },
                    first = true,
                )
            }
            if (!loading && shown.isEmpty()) {
                item {
                    BoxEmptyState(
                        title = "没有匹配的 Activity",
                        message = "换个关键词试试",
                    )
                }
            } else {
                // 整个列表放在一张分组卡里：行与行之间用发丝线，而不是一堆散卡。
                // Activity 可能有上千个，分批渲染避免一次创建全部节点。
                val visible = shown.take(limit)
                item {
                    PrismListGroup {
                        visible.forEachIndexed { index, entry ->
                            PrismListRow(
                                title = entry.activity.substringAfterLast('.'),
                                subtitle = "${entry.label} · ${entry.pkg}",
                                showDivider = index != visible.lastIndex,
                                onClick = { openEntry(context, entry) },
                            )
                        }
                    }
                }
                if (shown.size > visible.size) {
                    item {
                        Spacer(Modifier.height(12.dp))
                        PrismButton(
                            text = "显示更多（还有 ${shown.size - visible.size} 个）",
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            onClick = { limit += PAGE },
                        )
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

private fun loadActivities(context: Context): List<ActivityEntry> {
    val pm = context.packageManager
    val launcherKeys = runCatching {
        pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            0,
        ).mapNotNull { info ->
            info.activityInfo?.let { "${it.packageName}/${it.name}" }
        }.toSet()
    }.getOrDefault(emptySet())

    val packages = runCatching {
        pm.getInstalledPackages(PackageManager.GET_ACTIVITIES)
    }.getOrDefault(emptyList())

    val list = ArrayList<ActivityEntry>(packages.size * 2)
    for (info in packages) {
        val app = info.applicationInfo ?: continue
        val label = runCatching { pm.getApplicationLabel(app).toString() }
            .getOrDefault(info.packageName)
        info.activities?.forEach { activity: ActivityInfo ->
            if (!activity.exported || !activity.enabled) return@forEach
            val key = "${activity.packageName}/${activity.name}"
            if (key in launcherKeys) return@forEach
            list.add(
                ActivityEntry(
                    pkg = activity.packageName,
                    activity = activity.name,
                    label = label,
                ),
            )
        }
    }
    return list
        .distinctBy { "${it.pkg}/${it.activity}" }
        .sortedWith(
            compareBy<ActivityEntry> { it.label.lowercase() }
                .thenBy { it.activity },
        )
}
