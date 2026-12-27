package com.bacosta.d.box

import ui.feice.mochi.icons.MochiLucideIcon

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismSheetHeader
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismValueRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class Picker(
    val title: String,
    val note: String?,
    val items: List<PickItem>,
    val currentId: String?,
    val allLoader: (() -> List<PickItem>)?,
    val onSelect: (String) -> Unit,
    val onClear: (() -> Unit)? = null,
)

/** 打开方式按用途分组；默认应用页只放系统角色，两页用顶部分段切换。 */
private val RULE_GROUPS = listOf(
    "安装与文件" to listOf("install", "download", "pick", "open_doc", "open_tree", "create_doc"),
    "媒体文件" to listOf("image", "video", "audio", "pdf", "archive", "text"),
    "链接与应用" to listOf("web", "mail", "map", "create_note", "camera"),
    "分享菜单" to listOf("share_text", "share_image", "share_file"),
)

@Composable
fun DefaultAppsPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val pm = context.packageManager
    val scope = rememberCoroutineScope()
    val apkPath = remember { context.applicationInfo.sourceDir }
    val bridge = remember { RootBridge(apkPath) }

    var mode by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var rootOk by remember { mutableStateOf(false) }
    var rootError by remember { mutableStateOf<String?>(null) }
    var records by remember { mutableStateOf<List<PrefRecord>>(emptyList()) }
    var roleMap by remember { mutableStateOf<Map<String, String?>>(emptyMap()) }
    var supportedRoles by remember { mutableStateOf<Set<String>?>(null) }
    var picker by remember { mutableStateOf<Picker?>(null) }

    val roles = remember(supportedRoles) { rolesFor(supportedRoles) }

    fun reload() {
        scope.launch {
            loading = true
            withContext(Dispatchers.IO) {
                runCatching {
                    if (!rootOk) {
                        rootOk = Root.check()
                        rootError = Root.lastError
                    }
                    if (rootOk) {
                        records = bridge.records()
                        val supported = runCatching { Roles.supported() }.getOrDefault(emptySet())
                        supportedRoles = supported
                        roleMap = Roles.holders(rolesFor(supported).map { it.role })
                    }
                }.onFailure { rootError = it.message ?: it.toString() }
            }
            loading = false
        }
    }

    LaunchedEffect(Unit) { reload() }

    fun setRole(role: Catalog.RoleCategory, pkg: String) {
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching { Roles.set(role.role, pkg) }
                    .onSuccess {
                        roleMap = Roles.holders(roles.map { it.role })
                        toast(context, "已把「${role.title}」设为 ${Apps.labelOf(pm, pkg)}")
                    }
                    .onFailure { toast(context, "设置失败：" + (it.message ?: it)) }
            }
        }
    }

    fun clearRole(role: Catalog.RoleCategory, pkg: String) {
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching { Roles.clear(role.role, pkg) }
                    .onSuccess {
                        roleMap = Roles.holders(roles.map { it.role })
                        toast(context, "已清除「${role.title}」的默认应用")
                    }
                    .onFailure { toast(context, "清除失败：" + (it.message ?: it)) }
            }
        }
    }

    fun applyRule(rule: Catalog.RuleCategory, target: String) {
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    bridge.apply(rule.action, rule.type, rule.data, rule.schemes, rule.categories, target)
                }.onSuccess {
                    records = bridge.records()
                    toast(context, "已设为默认")
                }.onFailure { toast(context, "设置失败：" + (it.message ?: it)) }
            }
        }
    }

    fun clearRecord(rec: PrefRecord) {
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching { bridge.clear(rec.pkg) }
                    .onSuccess {
                        records = bridge.records()
                        toast(context, "已清除 ${Apps.labelOf(pm, rec.pkg)} 的默认设置")
                    }
                    .onFailure { toast(context, "清除失败：" + (it.message ?: it)) }
            }
        }
    }

    PrismScaffold(
        title = "默认应用",
        subtitle = when {
            loading -> "读取中…"
            rootOk -> "${roles.size} 个角色，${Catalog.rules.size} 种打开方式"
            else -> rootError ?: "需要 root 授权"
        },
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxHelpButton(
                ToolHelp(
                    title = "默认应用",
                    sections = listOf(
                        helpText(
                            "桌面、浏览器、电话、短信等由系统角色接管；列表只展示本机存在的角色。",
                        ),
                        helpText(
                            "「每次询问」表示没有首选应用；设置后会写入系统的首选 Activity 记录。",
                        ),
                    ),
                ),
            )
            BoxRefreshButton { reload() }
        },
    ) { padding ->
        BoxSwipeTabs(
            options = listOf("默认应用", "打开方式"),
            selected = mode,
            onSelect = { mode = it },
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding()),
            pageModifier = Modifier.fillMaxSize(),
        ) { page ->
            LazyColumn(
                state = rememberLazyListState(),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 40.dp),
            ) {
            if (!loading && !rootOk) {
                item {
                    BoxErrorGroup(
                        title = "需要 root 授权",
                        message = rootError ?: "默认应用与打开方式都要通过 root 写入系统记录。",
                        hint = "授权后点右上角刷新",
                    )
                }
            }

                if (page == 0) {
                item {
                    PrismSectionHeader("系统角色", first = true)
                    if (roles.isEmpty()) {
                        BoxGroupNote("本机没有可管理的系统角色")
                    } else {
                        PrismListGroup {
                            roles.forEachIndexed { index, role ->
                                val holder = roleMap[role.role]
                                PrismValueRow(
                                    title = role.title,
                                    subtitle = role.desc,
                                    value = holder?.let { Apps.labelOf(pm, it) } ?: "未设置",
                                    showDivider = index != roles.lastIndex,
                                    enabled = rootOk,
                                    onClick = {
                                        val items = roleCandidates(pm, role)
                                        picker = Picker(
                                            title = role.title,
                                            note = role.desc + "。角色是否可用由系统决定，设置失败会给出原因。",
                                            items = items,
                                            currentId = holder,
                                            allLoader = { Apps.installedApps(pm) },
                                            onSelect = { pkg -> setRole(role, pkg) },
                                            onClear = holder?.let { pkg ->
                                                { clearRole(role, pkg) }
                                            },
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
                }
                if (page == 1) {
                RULE_GROUPS.forEachIndexed { groupIndex, (title, keys) ->
                    val group = Catalog.rules.filter { it.key in keys }
                    if (group.isEmpty()) return@forEachIndexed
                    item {
                        PrismSectionHeader(title, first = groupIndex == 0)
                        PrismListGroup {
                            group.forEachIndexed { index, rule ->
                                val rec = Catalog.currentFor(records, rule)
                                PrismValueRow(
                                    title = rule.title,
                                    subtitle = rule.desc,
                                    value = rec?.let { Apps.labelOfComponent(pm, it.component) }
                                        ?: "每次询问",
                                    showDivider = index != group.lastIndex,
                                    enabled = rootOk,
                                    onClick = {
                                        val items = Apps.candidates(
                                            pm, rule.action, rule.type, rule.data, rule.categories,
                                        )
                                        picker = Picker(
                                            title = rule.title,
                                            note = if (items.isEmpty()) {
                                                "没有应用声明能处理这类请求，可以直接从全部应用里强制指定。"
                                            } else {
                                                "只有声明支持这类请求的应用才会出现在列表里。"
                                            },
                                            items = items,
                                            currentId = rec?.component,
                                            allLoader = { Apps.installedApps(pm) },
                                            onSelect = { comp -> applyRule(rule, comp) },
                                            onClear = rec?.let { r ->
                                                { clearRecord(r) }
                                            },
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }

    val current = picker
    if (current != null) {
        PickerSheet(
            request = current,
            onDismiss = { picker = null },
        )
    }
}

private fun rolesFor(supported: Set<String>?): List<Catalog.RoleCategory> {
    if (supported == null || supported.isEmpty()) return Catalog.roles
    return Catalog.roles.filter { it.alwaysShow || it.role in supported }
}

private fun roleCandidates(
    pm: android.content.pm.PackageManager,
    role: Catalog.RoleCategory,
): List<PickItem> {
    val fromAction = role.action?.let { action ->
        Apps.candidates(pm, action, role.type, role.data, role.categories)
            .map { PickItem(it.id.substringBefore('/'), it.label, it.sub) }
            .distinctBy { it.id }
    }.orEmpty()
    return if (fromAction.isEmpty()) Apps.installedApps(pm) else fromAction
}

@Composable
private fun PickerSheet(request: Picker, onDismiss: () -> Unit) {
    val colors = LocalPrismColors.current
    var items by remember(request) { mutableStateOf(request.items) }
    var query by remember(request) { mutableStateOf("") }
    val shown = remember(items, query) {
        items.filter {
            query.isBlank() || it.label.contains(query, true) || it.sub.contains(query, true)
        }
    }

    PrismModalSheet(
        onDismissRequest = onDismiss,
        skipPartiallyExpanded = true,
    ) {
        Column(Modifier.fillMaxWidth()) {
            PrismSheetHeader(title = request.title, subtitle = request.note)
            Box(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                PrismSearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "搜索应用",
                )
            }
            if (shown.isEmpty()) {
                BoxGroupNote("没有匹配的应用")
            } else {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                    item {
                        PrismListGroup {
                            shown.forEachIndexed { index, item ->
                                PrismListRow(
                                    title = item.label,
                                    subtitle = item.sub,
                                    showDivider = index != shown.lastIndex,
                                    onClick = {
                                        request.onSelect(item.id)
                                        onDismiss()
                                    },
                                    trailing = if (item.id == request.currentId) {
                                        {
                                            MochiLucideIcon(
                                                name = "check",
                                                contentDescription = "当前",
                                                tint = colors.primary,
                                                size = 22.dp,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                )
                            }
                        }
                    }
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (request.allLoader != null) {
                    PrismTonalButton(
                        text = "显示全部应用",
                        onClick = { items = request.allLoader.invoke() },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (request.onClear != null) {
                    PrismTonalButton(
                        text = "清除默认",
                        onClick = {
                            request.onClear.invoke()
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
