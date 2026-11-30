package com.bacosta.d.box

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismGlyphs
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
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

private const val ROLE_HOME = "android.app.role.HOME"
private const val ROLE_BROWSER = "android.app.role.BROWSER"

@Composable
fun DefaultAppsPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val pm = context.packageManager
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    val apkPath = remember { context.applicationInfo.sourceDir }
    val bridge = remember { RootBridge(apkPath) }

    var loading by remember { mutableStateOf(true) }
    var rootOk by remember { mutableStateOf(false) }
    var rootError by remember { mutableStateOf<String?>(null) }
    var records by remember { mutableStateOf<List<PrefRecord>>(emptyList()) }
    var roleMap by remember { mutableStateOf<Map<String, String?>>(emptyMap()) }
    var picker by remember { mutableStateOf<Picker?>(null) }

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
                        roleMap = Roles.holders(listOf(ROLE_HOME, ROLE_BROWSER))
                    }
                }.onFailure { rootError = it.message ?: it.toString() }
            }
            loading = false
        }
    }

    LaunchedEffect(Unit) { reload() }

    fun setRole(role: String, pkg: String) {
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching { Roles.set(role, pkg) }
                    .onSuccess {
                        roleMap = Roles.holders(listOf(ROLE_HOME, ROLE_BROWSER))
                        toast(context, "已设置为 ${Apps.labelOf(pm, pkg)}")
                    }
                    .onFailure { toast(context, "设置失败：" + (it.message ?: it)) }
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
            rootOk -> "${records.size} 条记录"
            else -> rootError ?: "需要 root 授权"
        },
        leading = { PrismGlyphs.Chevron(color = colors.onSurface, pointingRight = false) },
        leadingOnClick = onBack,
        actions = {
            PrismBarButton(onClick = { reload() }) {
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
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = 40.dp),
        ) {
            item {
                PrismSectionHeader("系统默认", first = true)
                PrismListGroup {
                    val homeHolder = roleMap[ROLE_HOME]
                    PrismValueRow(
                        title = "默认桌面",
                        value = homeHolder?.let { Apps.labelOf(pm, it) } ?: "未设置",
                        showDivider = true,
                        enabled = rootOk,
                        onClick = {
                            val items = Apps.candidates(
                                pm, Catalog.A_MAIN, null, null,
                                listOf(Catalog.HOME, Catalog.DEFAULT),
                            ).map { PickItem(it.id.substringBefore('/'), it.label, it.sub) }
                                .distinctBy { it.id }
                            picker = Picker(
                                title = "默认桌面",
                                note = "只列出声明了主屏幕的应用；切换后按 Home 键即回到它。",
                                items = items,
                                currentId = homeHolder,
                                allLoader = { Apps.installedApps(pm) },
                                onSelect = { id -> setRole(ROLE_HOME, id.substringBefore('/')) },
                            )
                        },
                    )
                    val browserHolder = roleMap[ROLE_BROWSER]
                    PrismValueRow(
                        title = "默认浏览器",
                        value = browserHolder?.let { Apps.labelOf(pm, it) } ?: "未设置",
                        enabled = rootOk,
                        onClick = {
                            val items = Apps.candidates(
                                pm, Catalog.A_VIEW, null, "https://example.com",
                                listOf(Catalog.DEFAULT),
                            ).map { PickItem(it.id.substringBefore('/'), it.label, it.sub) }
                                .distinctBy { it.id }
                            picker = Picker(
                                title = "默认浏览器",
                                note = "只列出能打开网页链接的应用；设置后系统会把 BROWSER 角色交给它。",
                                items = items,
                                currentId = browserHolder,
                                allLoader = { Apps.installedApps(pm) },
                                onSelect = { id -> setRole(ROLE_BROWSER, id.substringBefore('/')) },
                            )
                        },
                    )
                }
            }

            item {
                PrismSectionHeader("打开方式")
                PrismListGroup {
                    Catalog.rules.forEachIndexed { index, rule ->
                        val rec = Catalog.currentFor(records, rule)
                        val label = rec?.let { Apps.labelOfComponent(pm, it.component) } ?: "每次询问"
                        PrismValueRow(
                            title = rule.title,
                            value = label,
                            showDivider = index != Catalog.rules.lastIndex,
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

            item { Spacer(Modifier.height(24.dp)) }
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

@Composable
private fun PickerSheet(request: Picker, onDismiss: () -> Unit) {
    val colors = LocalPrismColors.current
    var items by remember(request) { mutableStateOf(request.items) }
    var query by remember(request) { mutableStateOf("") }
    val shown = items.filter {
        query.isBlank() || it.label.contains(query, true) || it.sub.contains(query, true)
    }

    PrismModalSheet(
        onDismissRequest = onDismiss,
        skipPartiallyExpanded = true,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Text(
                text = request.title,
                style = PrismType.PageTitle,
                color = colors.onSurface,
                modifier = Modifier.padding(start = 22.dp, top = 4.dp),
            )
            if (request.note != null) {
                Text(
                    text = request.note,
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 4.dp),
                )
            }
            Box(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                PrismSearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "搜索应用",
                )
            }
            if (shown.isEmpty()) {
                Text(
                    text = "没有匹配的应用",
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp),
                )
            } else {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                    items(shown, key = { it.id }) { item ->
                        PrismListRow(
                            title = item.label,
                            subtitle = item.sub,
                            onClick = {
                                request.onSelect(item.id)
                                onDismiss()
                            },
                            trailing = if (item.id == request.currentId) {
                                {
                                    Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = "当前",
                                        tint = colors.primary,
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
