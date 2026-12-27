package com.bacosta.d.box

import ui.feice.mochi.icons.MochiLucideIcon

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.bacosta.d.box.core.BoxArguments
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSwitch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 文本选中菜单里的一个自定义选项（由某个 App 的 Activity 提供）。 */
private data class ProcessTextEntry(
    val label: String,
    val pkg: String,
    val cls: String,
    val enabled: Boolean,
    val isSelf: Boolean = false,
) {
    val component: String get() = "$pkg/$cls"
}

/** box 自带的「复制」选项（通过 activity-alias 注册，默认禁用）。 */
private fun selfCopyEntry(context: Context): ProcessTextEntry {
    val aliasCls = "${context.packageName}.ProcessTextCopyAlias"
    val cn = ComponentName(context.packageName, aliasCls)
    val state = runCatching {
        context.packageManager.getComponentEnabledSetting(cn)
    }.getOrDefault(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
    return ProcessTextEntry(
        label = "复制",
        pkg = context.packageName,
        cls = aliasCls,
        // 别名的 manifest 默认是 enabled=false，因此只有显式 ENABLED 才算打开。
        enabled = state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
        isSelf = true,
    )
}

/** 扫描所有提供 ACTION_PROCESS_TEXT 的 Activity，含被禁用的；并把 box 自带的复制项置顶。 */
private fun loadProcessTextEntries(context: Context): List<ProcessTextEntry> {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_PROCESS_TEXT).apply { type = "text/plain" }
    // MATCH_DISABLED_COMPONENTS：把 pm disable 掉的也列出来，才能重新启用。
    val resolved = pm.queryIntentActivities(intent, PackageManager.MATCH_DISABLED_COMPONENTS)
    val others = resolved.mapNotNull { info ->
        val ai = info.activityInfo ?: return@mapNotNull null
        // 本应用自己的别名单独处理，避免重复出现。
        if (ai.packageName == context.packageName) return@mapNotNull null
        val cn = ComponentName(ai.packageName, ai.name)
        val state = runCatching { pm.getComponentEnabledSetting(cn) }.getOrDefault(
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
        )
        val enabled = state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED &&
            state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
        val label = info.loadLabel(pm).toString().takeIf { it.isNotBlank() }
            ?: ai.name.substringAfterLast('.')
        ProcessTextEntry(label, ai.packageName, ai.name, enabled)
    }.distinctBy { it.component }

    return (listOf(selfCopyEntry(context)) + others)
        .sortedWith(compareBy({ !it.isSelf }, { !it.enabled }, { it.label }))
}

@Composable
fun ProcessTextManagerPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var entries by remember { mutableStateOf<List<ProcessTextEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var confirmRestore by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<Pair<String, String>?>(null) }

    fun reload() {
        scope.launch {
            loading = true
            entries = withContext(Dispatchers.IO) { loadProcessTextEntries(context) }
            loading = false
        }
    }

    LaunchedEffect(Unit) { reload() }

    fun toggle(entry: ProcessTextEntry) {
        scope.launch {
            val action = if (entry.enabled) "disable" else "enable"
            val result = withContext(Dispatchers.IO) {
                val component = BoxArguments.component(entry.component)
                    ?: return@withContext "组件名不合法，已取消"
                Root.exec("pm $action $component", 20000)
            }
            val ok = result.contains("new state", ignoreCase = true) ||
                result.contains("success", ignoreCase = true) ||
                result.isBlank() && Root.check()
            if (ok) {
                val message = if (entry.isSelf) {
                    if (entry.enabled) "已关闭「复制」选项" else "已启用「复制」选项，选中文字即可复制"
                } else {
                    if (entry.enabled) "已隐藏「${entry.label}」" else "已恢复「${entry.label}」"
                }
                toast(context, message)
                reload()
            } else {
                notice = "操作失败" to result.ifBlank { Root.lastError ?: "未知错误" }
            }
        }
    }

    PrismScaffold(
        title = "文本选中选项",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            PrismBarButton(onClick = { confirmRestore = true }) {
                MochiLucideIcon(
                    name = "rotate-ccw-clock",
                    contentDescription = "全部恢复",
                    tint = colors.onSurface,
                    size = 22.dp,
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
                PrismSectionHeader("选项", first = true)
            }

            if (!loading && entries.isEmpty()) {
                item {
                    BoxEmptyState(
                        title = "没有找到自定义选项",
                        message = "系统里没有提供「文本选中」操作的 App",
                    )
                }
            } else {
                item {
                    // 所有选项放在同一张分组卡里：之前每行一张卡，视觉上散成一片。
                    PrismListGroup {
                        entries.forEachIndexed { index, entry ->
                            PrismListRow(
                                title = entry.label,
                                subtitle = if (entry.isSelf) "由自用工具箱提供" else entry.pkg,
                                showDivider = index != entries.lastIndex,
                                trailing = {
                                    PrismSwitch(
                                        checked = entry.enabled,
                                        onCheckedChange = { toggle(entry) },
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmRestore) {
        PrismAlert(
            title = "恢复全部选项？",
            message = "把这里所有被关闭的选项重新启用。",
            confirmText = "恢复",
            onConfirm = {
                confirmRestore = false
                scope.launch {
                    val disabled = entries.filter { !it.enabled }
                    if (disabled.isEmpty()) {
                        toast(context, "没有被关闭的选项")
                    } else {
                        val results = withContext(Dispatchers.IO) {
                            disabled.map { entry ->
                                entry.label to Root.exec("pm enable ${entry.component}", 20000)
                            }
                        }
                        val rootOk = Root.check()
                        val failed = results.filter { (_, r) ->
                            !r.contains("new state", ignoreCase = true) &&
                                !r.contains("success", ignoreCase = true) &&
                                !(r.isBlank() && rootOk)
                        }
                        toast(context, if (failed.isEmpty()) "已恢复 ${disabled.size} 项" else "部分恢复失败")
                        reload()
                    }
                }
            },
            onDismiss = { confirmRestore = false },
        )
    }

    notice?.let { (title, message) ->
        PrismAlert(
            title = title,
            message = message,
            confirmText = "好",
            dismissText = null,
            onConfirm = { notice = null },
            onDismiss = { notice = null },
        )
    }
}
