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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismGlyphs
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class ActivityEntry(
    val pkg: String,
    val activity: String,
    val label: String,
)

@Composable
fun ShortcutPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current

    var entries by remember { mutableStateOf<List<ActivityEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var version by remember { mutableIntStateOf(0) }

    LaunchedEffect(version) {
        loading = true
        entries = withContext(Dispatchers.IO) { loadActivities(context) }
        loading = false
    }

    val shown = entries.filter { e ->
        query.isBlank() ||
            e.label.contains(query, true) ||
            e.pkg.contains(query, true) ||
            e.activity.contains(query, true)
    }

    PrismScaffold(
        title = "快捷方式",
        subtitle = if (loading) "读取中…" else "${shown.size} 个 Activity",
        leading = { PrismGlyphs.Chevron(color = colors.onSurface, pointingRight = false) },
        leadingOnClick = onBack,
        actions = {
            PrismBarButton(onClick = { version++ }) {
                Icon(
                    Icons.Rounded.Refresh,
                    contentDescription = "刷新",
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
                    caption = if (loading) "读取中" else "按应用名排序",
                    first = true,
                )
                if (!loading && shown.isEmpty()) {
                    PrismListGroup {
                        PrismListRow(title = "没有匹配的 Activity", subtitle = "换个关键词试试")
                    }
                }
            }
            items(shown, key = { "${it.pkg}/${it.activity}" }) { entry ->
                PrismListRow(
                    title = entry.activity.substringAfterLast('.'),
                    subtitle = "${entry.label} · ${entry.pkg}",
                    onClick = {
                        val intent = Intent().apply {
                            component = ComponentName(entry.pkg, entry.activity)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        runCatching { context.startActivity(intent) }
                            .onSuccess { toast(context, "已打开 ${entry.activity.substringAfterLast('.')}") }
                            .onFailure {
                                toast(
                                    context,
                                    "打开失败：" + (it.message ?: it.javaClass.simpleName),
                                )
                            }
                    },
                )
            }
            item {
                PrismListFooter("只列出没有桌面入口的 exported Activity；部分页面需要额外参数，打开后可能空白或直接退出。")
                Spacer(Modifier.height(16.dp))
            }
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
