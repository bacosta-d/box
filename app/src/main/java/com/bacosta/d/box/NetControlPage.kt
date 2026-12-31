package com.bacosta.d.box

import android.content.Context
import android.content.pm.ApplicationInfo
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.bacosta.d.box.core.BoxShell
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon

/** 行尾联网图标按钮（Wi-Fi / 流量）的直径。 */
private val NetToggleSize = 34.dp

/** 应用列表首批渲染条数；“显示更多”每次再加载这么多。 */
private const val NET_PAGE = 60

private data class NetApp(
    val uid: Int,
    val pkg: String,
    val label: String,
    val system: Boolean,
)

@Composable
fun NetControlPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var loading by remember { mutableStateOf(true) }
    var rootReady by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var installed by remember { mutableStateOf<List<NetApp>>(emptyList()) }
    var rules by remember { mutableStateOf<Map<Int, NetControl.Rule>>(emptyMap()) }
    var query by remember { mutableStateOf("") }
    var scopeMode by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var reload by remember { mutableIntStateOf(0) }
    var pendingClear by remember { mutableStateOf(false) }
    var limit by remember { mutableIntStateOf(NET_PAGE) }

    LaunchedEffect(reload) {
        loading = true
        val result = withContext(Dispatchers.IO) {
            val root = runCatching { BoxShell.checkRoot(20_000).isRoot }.getOrDefault(false)
            val apps = if (root) runCatching { loadNetApps(context) }.getOrDefault(emptyList()) else emptyList()
            val loaded = if (root) NetControl.load(context) else NetControl.LoadResult(emptyMap(), false, "需要 root 才能读写联网规则")
            Triple(root, apps, loaded)
        }
        rootReady = result.first
        installed = result.second
        rules = result.third.rules
        error = result.third.error
        loading = false
    }

    val filtered = remember(installed, query, scopeMode) {
        val q = query.trim().lowercase()
        installed.filter { app ->
            (if (scopeMode == 1) app.system else !app.system) &&
                (q.isEmpty() || app.label.lowercase().contains(q) || app.pkg.lowercase().contains(q))
        }
    }
    val blockedCount = remember(rules) { rules.values.count { it.blocked } }

    // root 写入排队：iptables 的链是全局的，两个写入同时跑会互相踩。
    val applyLock = remember { Mutex() }
    // 每个 uid 最新一次请求的状态，用来判断回退时是不是已经被新的点击覆盖了。
    var pending by remember { mutableStateOf<Map<Int, Pair<Boolean, Boolean>>>(emptyMap()) }

    fun toggle(app: NetApp, wifi: Boolean, mobile: Boolean) {
        if (loading) return
        // 立刻改按钮状态（乐观更新），root 那边跑完了再决定是保留还是回退。
        // 之前是先等一长串 iptables 命令 + 回读跑完才更新，点下去像没反应；
        // 而且写盘期间按钮是禁用的，再点一下直接被吞掉，看着就是「点了没反应」。
        val previous = rules[app.uid]
        rules = if (wifi && mobile) {
            rules - app.uid
        } else {
            rules + (app.uid to NetControl.Rule(app.uid, app.pkg, wifi, mobile))
        }
        pending = pending + (app.uid to (wifi to mobile))
        busy = busy + app.uid
        scope.launch {
            val problem = withContext(Dispatchers.IO) {
                applyLock.withLock {
                    NetControl.apply(context, app.uid, app.pkg, wifi, mobile)
                }
            }
            // 只有当这次请求还是该 uid 的最新请求时才回退；被更新的点击覆盖了就别动界面。
            val stillLatest = pending[app.uid] == (wifi to mobile)
            if (stillLatest) {
                pending = pending - app.uid
                busy = busy - app.uid
            }
            if (problem != null) {
                if (stillLatest) {
                    // 没生效就把按钮退回去，并提示原因。
                    rules = if (previous == null) rules - app.uid else rules + (app.uid to previous)
                }
                toast(context, "设置失败：$problem")
            }
        }
    }

    if (pendingClear) {
        PrismAlert(
            title = "清除全部联网限制？",
            message = "会移除所有应用的 Wi-Fi 与移动数据限制，恢复默认联网。",
            confirmText = "清除",
            destructive = true,
            onDismiss = { pendingClear = false },
            onConfirm = {
                pendingClear = false
                scope.launch {
                    val problem = withContext(Dispatchers.IO) { NetControl.clearAll(context) }
                    if (problem == null) {
                        rules = emptyMap()
                    } else {
                        toast(context, "清除失败：$problem")
                    }
                }
            },
        )
    }
    PrismScaffold(
        title = "联网控制",
        subtitle = when {
            loading -> "正在读取规则…"
            !rootReady -> "需要 root"
            busy.isNotEmpty() -> "正在写入防火墙规则…"
            else -> "${blockedCount} 个应用受限，${filtered.size} 个应用可选"
        },
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxHelpButton(
                ToolHelp(
                    title = "联网控制",
                    sections = listOf(
                        helpText(
                            "按应用分别控制 Wi-Fi 与移动数据联网。关闭某个网络后，该应用的连接会被立即拒绝，重新允许后立刻恢复，无需重启应用。",
                        ),
                        helpText(
                            "限制通过 iptables 按应用 uid 写入规则，只拦该应用自身；重启后由开机广播按保存的配置自动重放。",
                        ),
                        helpSection("注意", "系统应用也允许限制，但停用后可能影响系统功能，请谨慎操作。"),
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
            if (!rootReady && !loading) {
                item {
                    PrismCard(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        padding = PaddingValues(16.dp),
                    ) {
                        Text(
                            text = "未检测到 root",
                            style = PrismType.Title3,
                            color = colors.onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = error ?: "联网控制需要读写系统防火墙规则，请先授予 root 权限。",
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                return@LazyColumn
            }
            item {
                PrismCard(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    padding = PaddingValues(16.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = if (blockedCount > 0) "$blockedCount 个应用已限制联网" else "所有应用均可联网",
                                style = PrismType.Title3,
                                color = colors.onSurface,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "点右侧的 Wi-Fi / 流量图标即可单独允许或禁止该应用的联网。",
                                style = PrismType.Footnote,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                    if (blockedCount > 0) {
                        Spacer(Modifier.height(12.dp))
                        PrismTonalButton(
                            text = "清除全部限制",
                            onClick = { pendingClear = true },
                            tint = colors.errorContainer,
                            contentColor = colors.onErrorContainer,
                        )
                    }
                }
            }
            item {
                PrismSegmentedControl(
                    options = listOf("用户应用", "系统应用"),
                    selected = scopeMode,
                    onSelect = { scopeMode = it },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            item {
                PrismSearchField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    placeholder = "搜索应用名或包名",
                )
            }
            if (loading && installed.isEmpty()) {
                item { BoxLoadingHint("正在读取应用列表与规则…") }
            } else if (filtered.isEmpty()) {
                item {
                    BoxEmptyState(
                        title = if (query.isBlank()) "没有可管理的应用" else "没有匹配的应用",
                        message = if (query.isBlank()) "当前筛选下没有应用。" else "换个关键词试试。",
                        modifier = Modifier.padding(top = 24.dp),
                    )
                }
            } else {
                item {
                    PrismSectionHeader("应用列表", first = true)
                }
                val visible = filtered.take(limit)
                item {
                    PrismListGroup {
                        visible.forEachIndexed { index, app ->
                            val rule = rules[app.uid]
                            val wifi = rule?.wifi ?: true
                            val mobile = rule?.mobile ?: true
                            PrismListRow(
                                title = app.label,
                                subtitle = app.pkg,
                                leading = { NetAppIcon(app.pkg) },
                                showDivider = index != visible.lastIndex,
                                trailing = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        NetToggleButton(
                                            allowed = wifi,
                                            icon = "wifi",
                                            label = "Wi-Fi",
                                            onClick = { toggle(app, !wifi, mobile) },
                                        )
                                        NetToggleButton(
                                            allowed = mobile,
                                            icon = "signal",
                                            label = "移动数据",
                                            onClick = { toggle(app, wifi, !mobile) },
                                        )
                                    }
                                },
                            )
                        }
                    }
                }
                if (filtered.size > limit) {
                    item {
                        Spacer(Modifier.height(12.dp))
                        PrismButton(
                            text = "显示更多（还有 ${filtered.size - limit} 个）",
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            onClick = { limit += NET_PAGE },
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
            if (loading && installed.isNotEmpty()) {
                item { BoxLoadingHint("正在刷新规则…") }
            }
        }
    }
}

/**
 * 一枚联网开关：图标按钮本身。
 * 允许时用强调色实心圆（primary / onPrimary），禁止时退成中性灰底，点一下切换。
 *
 * 按钮永远可点：状态由上层乐观更新，root 写入失败时再回退并提示。
 */
@Composable
private fun NetToggleButton(
    allowed: Boolean,
    icon: String,
    label: String,
    onClick: () -> Unit,
) {
    val colors = LocalPrismColors.current
    PrismPressSurface(
        shape = CircleShape,
        modifier = Modifier.size(NetToggleSize),
        fill = if (allowed) {
            colors.primary
        } else {
            colors.onSurface.copy(alpha = if (colors.dark) 0.16f else 0.08f)
        },
        delay = false,
        pressScale = 0.9f,
        onClick = onClick,
    ) {
        MochiLucideIcon(
            name = icon,
            contentDescription = "$label${if (allowed) "已允许" else "已禁止"}",
            tint = if (allowed) colors.onPrimary else colors.onSurfaceVariant,
            size = 20.dp,
            modifier = Modifier
                .align(Alignment.Center)
                .size(20.dp),
        )
    }
}

@Composable
private fun NetAppIcon(pkg: String) {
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
                .background(colors.surfaceContainerHighest),
        )
    }
}

private fun loadNetApps(context: Context): List<NetApp> {
    val pm = context.packageManager
    val self = context.packageName
    val installed = runCatching { pm.getInstalledPackages(0) }.getOrDefault(emptyList())
    val list = ArrayList<NetApp>(installed.size)
    for (info in installed) {
        if (info.packageName == self) continue
        val ai = info.applicationInfo ?: continue
        if (ai.uid < 0) continue
        val label = runCatching { pm.getApplicationLabel(ai).toString() }
            .getOrDefault(info.packageName)
        val system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
        list.add(
            NetApp(
                uid = ai.uid,
                pkg = info.packageName,
                label = label,
                system = system,
            ),
        )
    }
    return list.sortedWith(compareBy({ it.system }, { it.label.lowercase() }))
}
