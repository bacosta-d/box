package com.bacosta.d.box

import ui.feice.mochi.icons.MochiLucideIcon

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.LocalPrismSurface
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSheetHeader
import io.github.prism.ui.PrismSwitch
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import io.github.prism.ui.squircle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 隐私体检：扫描桌面应用请求的敏感权限，汇总授权情况，
 * 点进单个应用可撤销 / 授予权限，并管理高风险 AppOps（需 root）。
 */
@Composable
fun PermissionAuditPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    var apps by remember { mutableStateOf<List<PermissionAudit.AppAudit>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var reload by remember { mutableIntStateOf(0) }
    var rootReady by remember { mutableStateOf(false) }
    var rootChecked by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<PermissionAudit.AppAudit?>(null) }

    LaunchedEffect(reload) {
        loading = true
        val needRootCheck = !rootChecked
        val loaded = withContext(Dispatchers.IO) {
            val root = if (needRootCheck) {
                runCatching { com.bacosta.d.box.core.BoxShell.checkRoot(4_000).isRoot }
                    .getOrDefault(false)
            } else {
                rootReady
            }
            root to runCatching { PermissionAudit.scan(context) }.getOrDefault(emptyList())
        }
        rootReady = loaded.first
        rootChecked = true
        apps = loaded.second
        selected = selected?.let { current ->
            loaded.second.firstOrNull { it.packageName == current.packageName } ?: current
        }
        loading = false
    }

    val summary = remember(apps) { PermissionAudit.summarize(apps) }
    val filtered = remember(apps, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) apps
        else apps.filter {
            it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
        }
    }

    PrismScaffold(
        title = "权限与 AppOps",
        subtitle = if (loading) "正在扫描…" else "${summary.appsWithGrant} 个应用，${summary.grantedTotal} 项敏感权限已授权",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxHelpButton(
                ToolHelp(
                    title = "权限与 AppOps",
                    sections = listOf(
                        helpText(
                            "权限修改通过 pm grant / pm revoke 在后台完成，应用可能需要重启后生效。",
                        ),
                        helpText(
                            "AppOps 修改通过 cmd appops set 完成；部分权限仍需应用自身处理或重启后生效。",
                        ),
                    ),
                ),
            )
            BoxRefreshButton { rootChecked = false; reload++ }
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
                PrismCard(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    padding = PaddingValues(16.dp),
                ) {
                    Text(
                        text = "${summary.grantedTotal} 项敏感权限已授权",
                        style = PrismType.Title2,
                        color = colors.onSurface,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "涉及 ${summary.appsWithGrant} 个桌面应用，共扫描 ${apps.size} 个请求过敏感权限的应用。",
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                    )
                    if (summary.topApps.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        summary.topApps.forEach { app ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = app.label,
                                    style = PrismType.Footnote,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "${app.grantedCount} 项",
                                    style = PrismType.Caption2,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    if (!rootReady) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "未检测到 root：可以查看体检结果，但撤销 / 授予权限和切换 AppOps 需要 root。",
                            style = PrismType.Caption2,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
            item {
                PrismSearchField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    placeholder = "搜索应用名或包名",
                )
            }
            item {
                PrismSectionHeader("应用列表", first = true)
            }
            if (loading && apps.isEmpty()) {
                item { BoxLoadingHint("正在扫描已安装应用…") }
            } else if (filtered.isEmpty()) {
                item {
                    BoxEmptyState(
                        title = if (query.isBlank()) "没有发现敏感权限" else "没有匹配的应用",
                        message = if (query.isBlank()) "当前已安装应用没有请求列表内的敏感权限。" else "换个关键词试试。",
                    )
                }
            } else {
                items(filtered, key = { it.packageName }) { app ->
                    PrismCard(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        onClick = { selected = app },
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = app.label,
                                    style = PrismType.Headline,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = app.packageName,
                                    style = PrismType.Caption2,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = if (app.grantedCount > 0) "已授权 ${app.grantedCount}" else "均未授权",
                                    style = PrismType.FootnoteEmphasized,
                                    color = if (app.grantedCount > 0) colors.primary else colors.onSurfaceVariant,
                                )
                                Text(
                                    text = "请求 ${app.requestedCount} 项",
                                    style = PrismType.Caption2,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val sheetApp = selected
    if (sheetApp != null) {
        PermissionAppSheet(
            app = sheetApp,
            rootReady = rootReady,
            onDismiss = { selected = null },
            onChanged = { reload++ },
        )
    }
}

@Composable
private fun PermissionAppSheet(
    app: PermissionAudit.AppAudit,
    rootReady: Boolean,
    onDismiss: () -> Unit,
    onChanged: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    var ops by remember(app.packageName) { mutableStateOf<List<PermissionAudit.AppOpEntry>>(emptyList()) }
    var opsLoaded by remember(app.packageName) { mutableStateOf(false) }
    var opsReload by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var confirmRevoke by remember { mutableStateOf<Pair<String, String>?>(null) }

    LaunchedEffect(app.packageName, opsReload, rootReady) {
        opsLoaded = false
        ops = withContext(Dispatchers.IO) {
            if (rootReady) runCatching { PermissionAudit.appOps(app.packageName) }.getOrDefault(emptyList())
            else emptyList()
        }
        opsLoaded = true
    }

    PrismModalSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        PrismSheetHeader(
            title = app.label,
            subtitle = app.packageName,
            trailing = { PrismTonalButton(text = "关闭", onClick = onDismiss) },
        )
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(top = 4.dp, bottom = 36.dp),
        ) {
            PrismSectionHeader("敏感权限", first = true)
            PrismListGroup {
                app.perms.forEachIndexed { index, perm ->
                    PrismListRow(
                        title = perm.label,
                        subtitle = if (perm.granted) "已授权，${perm.permission}" else "未授权，${perm.permission}",
                        subtitleStyle = PrismType.Caption2.copy(
                            color = if (perm.granted) colors.primary else colors.onSurfaceVariant,
                        ),
                        showDivider = index != app.perms.lastIndex,
                        trailing = {
                            PrismTonalButton(
                                text = if (perm.granted) "撤销" else "授予",
                                onClick = {
                                    if (busy || !rootReady) {
                                        if (!rootReady) toast(context, "需要 root 才能修改权限")
                                        return@PrismTonalButton
                                    }
                                    if (perm.granted) {
                                        confirmRevoke = app.packageName to perm.permission
                                    } else {
                                        busy = true
                                        scope.launch {
                                            val ok = withContext(Dispatchers.IO) {
                                                PermissionAudit.grant(app.packageName, perm.permission)
                                            }
                                            busy = false
                                            toast(context, if (ok) "已授予「${perm.label}」" else "授予失败")
                                            onChanged()
                                        }
                                    }
                                },
                            )
                        },
                    )
                }
            }

            PrismSectionHeader("高风险 AppOps")
            if (!rootReady) {
                PrismListGroup {
                    PrismListRow(
                        title = "需要 root",
                        subtitle = "授权后可以读取并切换该应用的高风险 AppOps",
                    )
                }
            } else if (!opsLoaded) {
                BoxLoadingHint("正在读取 AppOps…")
            } else if (ops.isEmpty()) {
                PrismListGroup {
                    PrismListRow(
                        title = "没有发现高风险 AppOps",
                        subtitle = "该应用未使用列表内的 AppOps",
                    )
                }
            } else {
                PrismListGroup {
                    ops.forEachIndexed { index, op ->
                        PrismListRow(
                            title = op.label,
                            subtitle = "${op.op} · ${op.mode}",
                            showDivider = index != ops.lastIndex,
                            trailing = {
                                PrismSwitch(
                                    checked = op.allowed,
                                    enabled = !busy,
                                    onCheckedChange = { allow ->
                                        if (busy) return@PrismSwitch
                                        busy = true
                                        scope.launch {
                                            val ok = withContext(Dispatchers.IO) {
                                                PermissionAudit.setAppOp(app.packageName, op.op, allow)
                                            }
                                            busy = false
                                            toast(
                                                context,
                                                if (ok) "已将「${op.label}」设为${if (allow) "允许" else "忽略"}" else "修改失败",
                                            )
                                            opsReload++
                                        }
                                    },
                                )
                            },
                        )
                    }
                }
            }
        }
    }

    confirmRevoke?.let { (pkg, permission) ->
        PrismAlert(
            title = "撤销该权限？",
            message = "将从 $pkg 撤销 ${permission.substringAfterLast('.')}，依赖它的功能可能无法使用。",
            confirmText = "撤销",
            destructive = true,
            onDismiss = { confirmRevoke = null },
            onConfirm = {
                confirmRevoke = null
                if (busy) return@PrismAlert
                busy = true
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { PermissionAudit.revoke(pkg, permission) }
                    busy = false
                    toast(context, if (ok) "已撤销权限" else "撤销失败")
                    onChanged()
                }
            },
        )
    }
}

/** 面板隐私体检卡：渐变底色 + 应用图标，汇总已授权敏感权限与高风险应用。 */
@Composable
fun PrivacyDashboardCard(
    active: Boolean,
    onOpenPrivacy: () -> Unit,
) {
    val context = LocalContext.current
    var apps by remember { mutableStateOf<List<PermissionAudit.AppAudit>>(emptyList()) }
    var icons by remember { mutableStateOf<Map<String, Bitmap>>(emptyMap()) }
    var loaded by remember { mutableStateOf(false) }

    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        val snapshot = withContext(Dispatchers.IO) {
            val scanned = runCatching { PermissionAudit.scan(context) }.getOrDefault(emptyList())
            val top = PermissionAudit.summarize(scanned).topApps
            val pm = context.packageManager
            val iconMap = top.mapNotNull { app ->
                runCatching {
                    pm.getApplicationIcon(app.packageName).toBitmap(84, 84)
                }.getOrNull()?.let { icon -> app.packageName to icon }
            }.toMap()
            scanned to iconMap
        }
        apps = snapshot.first
        icons = snapshot.second
        loaded = true
    }

    val summary = remember(apps) { PermissionAudit.summarize(apps) }
    val colors = LocalPrismColors.current
    RichDashboardCard(
        accent = RichCardAccents.Privacy,
        icon = "shield",
        title = "隐私体检",
        subtitle = when {
            !loaded -> "扫描中…"
            apps.isEmpty() -> "没有发现请求敏感权限的应用"
            summary.appsWithGrant == 0 -> "${apps.size} 个应用，当前没有已授权敏感权限"
            else -> "${summary.appsWithGrant} 个应用，${summary.grantedTotal} 项敏感权限已授权"
        },
        onClick = onOpenPrivacy,
    ) {
        if (!loaded) {
            RichHint(text = "正在扫描已安装应用…", icon = "shield")
            return@RichDashboardCard
        }
        if (summary.topApps.isEmpty()) {
            RichHint(text = "敏感权限均处于未授权状态。", icon = "shield")
            return@RichDashboardCard
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RichStat("已授权权限", "${summary.grantedTotal} 项", Modifier.weight(1f))
            RichStat("涉及应用", "${summary.appsWithGrant} 个", Modifier.weight(1f))
            RichStat("已扫描", "${apps.size} 个", Modifier.weight(1f))
        }
        summary.topApps.forEach { app ->
            Spacer(Modifier.height(8.dp))
            RichRow {
                val bitmap = icons[app.packageName]
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier
                            .size(34.dp)
                            .clip(squircle(PrismCorners.md)),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(squircle(PrismCorners.md))
                            .background(LocalPrismSurface.current.next.colorOf(colors)),
                        contentAlignment = Alignment.Center,
                    ) {
                        MochiLucideIcon(
                            name = "shield",
                            contentDescription = null,
                            tint = colors.onSurfaceVariant,
                            size = 22.dp,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = app.label,
                        style = PrismType.FootnoteEmphasized,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = app.packageName,
                        style = PrismType.Caption1,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                RichPill(text = "${app.grantedCount} 项", tint = colors.warning)
            }
        }
    }
}
