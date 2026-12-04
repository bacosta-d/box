package com.bacosta.d.box

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismGlyphs
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 一次渲染多少行；「显示更多」每次再加这么多。 */
private const val PAGE = 100

private data class AppEntry(
    val pkg: String,
    val label: String,
    val system: Boolean,
    val enabled: Boolean,
    val installed: Boolean,
)

private enum class AppAction(val label: String) {
    Uninstall("卸载"),
    Disable("禁用"),
    Enable("启用"),
    Clear("清除数据"),
    Restore("恢复"),
}

private val filters = listOf("全部", "用户", "系统", "已禁用", "可恢复")

@Composable
fun AppManagerPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableIntStateOf(0) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<AppEntry?>(null) }
    var confirm by remember { mutableStateOf<Pair<AppEntry, AppAction>?>(null) }
    // 应用列表可能有几百个，分批渲染。
    var limit by remember { mutableIntStateOf(PAGE) }

    LaunchedEffect(refreshKey) {
        loading = true
        apps = withContext(Dispatchers.IO) { loadApps(context) }
        loading = false
    }

    // 搜索或筛选变化时回到第一页
    LaunchedEffect(query, filter) { limit = PAGE }

    val shown = apps.filter { app ->
        val hit = when (filter) {
            1 -> !app.system
            2 -> app.system && app.installed
            3 -> !app.enabled && app.installed
            4 -> !app.installed
            else -> true
        }
        hit && (query.isBlank() ||
            app.label.contains(query, true) ||
            app.pkg.contains(query, true))
    }

    fun execute(app: AppEntry, action: AppAction) {
        scope.launch {
            val cmd = when (action) {
                AppAction.Uninstall -> "pm uninstall --user 0 ${app.pkg}"
                AppAction.Disable -> "pm disable-user --user 0 ${app.pkg}"
                AppAction.Enable -> "pm enable ${app.pkg}"
                AppAction.Clear -> "pm clear ${app.pkg}"
                AppAction.Restore -> "cmd package install-existing --user 0 ${app.pkg}"
            }
            val out = withContext(Dispatchers.IO) {
                Root.exec(cmd, 25000).trim().ifEmpty { "无输出" }
            }
            toast(context, "${action.label}：${out.take(80)}")
            refreshKey++
        }
    }

    PrismScaffold(
        title = "应用管理",
        subtitle = when {
            loading -> "读取中…"
            else -> "${apps.size} 个应用"
        },
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxRefreshButton { refreshKey++ }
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
                        placeholder = "搜索应用名或包名",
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
                    filters.forEachIndexed { index, name ->
                        PrismChip(
                            text = name,
                            selected = filter == index,
                            onClick = { filter = index },
                        )
                    }
                }
            }
            item {
                PrismSectionHeader(
                    "应用",
                    caption = if (loading) "读取中" else "共 ${shown.size} 个",
                    first = true,
                )
            }
            if (!loading && shown.isEmpty()) {
                item {
                    BoxEmptyState(
                        title = "没有匹配的应用",
                        message = "换个关键词或筛选条件",
                    )
                }
            }
            // 应用可能有几百个，整份列表放在一张分组卡里；
            // 分批渲染，避免一次创建全部节点。
            item {
                val visible = shown.take(limit)
                PrismListGroup {
                    visible.forEachIndexed { index, app ->
                        AppRow(
                            app = app,
                            showDivider = index != visible.lastIndex,
                            onClick = { selected = app },
                        )
                    }
                }
            }
            if (shown.size > limit) {
                item {
                    Spacer(Modifier.height(12.dp))
                    PrismButton(
                        text = "显示更多（还有 ${shown.size - limit} 个）",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        onClick = { limit += PAGE },
                    )
                }
            }
            item {
                PrismListFooter(
                    "卸载走的是「为当前用户移除」，系统应用也能一键恢复；" +
                        "禁用是 pm disable-user，浅灰应用在重启后仍保持禁用。",
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    val current = selected
    if (current != null) {
        AppActionSheet(
            app = current,
            onDismiss = { selected = null },
            onAction = { action ->
                selected = null
                when (action) {
                    AppAction.Uninstall, AppAction.Clear, AppAction.Disable ->
                        confirm = current to action
                    else -> execute(current, action)
                }
            },
            onOpenInfo = {
                selected = null
                runCatching {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:${current.pkg}"),
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            },
        )
    }

    val pending = confirm
    if (pending != null) {
        val (app, action) = pending
        PrismAlert(
            title = "${action.label} ${app.label}？",
            message = when (action) {
                AppAction.Uninstall -> "会为当前用户移除这个应用（系统应用也能用「恢复」回来），数据保留。"
                AppAction.Disable -> "禁用后该应用不会运行，也不会出现在桌面；可以随时启用。"
                else -> "会清除该应用的全部数据，不可撤销。"
            },
            confirmText = action.label,
            destructive = true,
            onConfirm = {
                confirm = null
                execute(app, action)
            },
            onDismiss = { confirm = null },
        )
    }
}

@Composable
private fun AppRow(app: AppEntry, showDivider: Boolean = false, onClick: () -> Unit) {
    val colors = LocalPrismColors.current
    val status = when {
        !app.installed -> "可恢复"
        !app.enabled -> "已禁用"
        app.system -> "系统"
        else -> "用户"
    }
    PrismListRow(
        title = app.label,
        subtitle = app.pkg,
        onClick = onClick,
        showDivider = showDivider,
        leading = { AppIcon(app.pkg) },
        trailing = {
            Text(
                text = status,
                style = PrismType.Caption2,
                color = when (status) {
                    "可恢复" -> colors.success
                    "已禁用" -> colors.warning
                    else -> colors.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
    )
}

@Composable
private fun AppIcon(pkg: String) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val bitmap = remember(pkg) {
        runCatching {
            context.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap()
        }.getOrNull()
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(8.dp)),
        )
    } else {
        Box(
            Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.onSurface.copy(alpha = 0.1f)),
        )
    }
}

@Composable
private fun AppActionSheet(
    app: AppEntry,
    onDismiss: () -> Unit,
    onAction: (AppAction) -> Unit,
    onOpenInfo: () -> Unit,
) {
    val colors = LocalPrismColors.current
    PrismModalSheet(
        onDismissRequest = onDismiss,
        skipPartiallyExpanded = true,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.padding(start = 22.dp, end = 22.dp, top = 4.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(app.pkg)
                Spacer(Modifier.size(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = app.label,
                        style = PrismType.PageTitle,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = app.pkg,
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            PrismListGroup {
                if (!app.installed) {
                    PrismListRow(
                        title = "恢复应用",
                        subtitle = "重新为当前用户安装（cmd package install-existing）",
                        showDivider = true,
                        onClick = { onAction(AppAction.Restore) },
                    )
                }
                if (app.installed) {
                    if (app.enabled) {
                        PrismListRow(
                            title = "禁用",
                            subtitle = "pm disable-user --user 0",
                            showDivider = true,
                            onClick = { onAction(AppAction.Disable) },
                        )
                    } else {
                        PrismListRow(
                            title = "启用",
                            subtitle = "pm enable",
                            showDivider = true,
                            onClick = { onAction(AppAction.Enable) },
                        )
                    }
                    PrismListRow(
                        title = "卸载（当前用户）",
                        subtitle = if (app.system) "系统应用也能通过「恢复」装回来" else "pm uninstall --user 0",
                        showDivider = true,
                        onClick = { onAction(AppAction.Uninstall) },
                    )
                    PrismListRow(
                        title = "清除数据",
                        subtitle = "pm clear，不可撤销",
                        showDivider = true,
                        onClick = { onAction(AppAction.Clear) },
                    )
                }
                PrismListRow(
                    title = "应用信息",
                    subtitle = "打开系统的应用详情页",
                    onClick = onOpenInfo,
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

private fun loadApps(context: Context): List<AppEntry> {
    val pm = context.packageManager
    val installed = runCatching { pm.getInstalledPackages(0) }.getOrDefault(emptyList())
    val list = ArrayList<AppEntry>(installed.size)
    for (info in installed) {
        val ai = info.applicationInfo ?: continue
        val label = runCatching { pm.getApplicationLabel(ai).toString() }
            .getOrDefault(info.packageName)
        list.add(
            AppEntry(
                pkg = info.packageName,
                label = label,
                system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                enabled = ai.enabled,
                installed = true,
            ),
        )
    }

    val known = list.mapTo(HashSet()) { it.pkg }
    val removable = runCatching {
        val out = Root.exec("pm list packages -u", 20000)
        out.lineSequence()
            .map { it.trim().removePrefix("package:") }
            .filter { it.isNotEmpty() }
            .filter { it !in known }
            .toList()
    }.getOrDefault(emptyList())
    for (pkg in removable.distinct()) {
        list.add(
            AppEntry(
                pkg = pkg,
                label = pkg,
                system = true,
                enabled = false,
                installed = false,
            ),
        )
    }

    return list.sortedWith(compareBy({ !it.installed }, { !it.system }, { it.label.lowercase() }))
}

/** 读取应用安装包大小，列表里暂时不用，但保留给后续详情页。 */
private fun apkSize(context: Context, pkg: String): Long = runCatching {
    val ai = context.packageManager.getApplicationInfo(pkg, 0)
    File(ai.sourceDir).length()
}.getOrDefault(0L)
