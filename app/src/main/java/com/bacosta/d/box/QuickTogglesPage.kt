package com.bacosta.d.box

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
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
import ui.feice.mochi.basic.Text
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSwitch
import io.github.prism.ui.PrismType
import ui.feice.mochi.icons.MochiLucideIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 快捷开关：读写系统 `settings` 里的一批常用开关，每个开关都走 root shell。
 *
 * 开关项与读写逻辑都在 [QuickToggles] 里，面板卡（图标网格）用的是同一份。
 */
@Composable
fun QuickTogglesPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var states by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var loading by remember { mutableStateOf(true) }
    var busyKey by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(reload) {
        loading = true
        val read = withContext(Dispatchers.IO) { QuickToggles.readAll() }
        states = read
        loading = false
    }

    fun toggle(spec: QuickToggleSpec, next: Boolean) {
        if (busyKey != null) return
        busyKey = spec.key
        scope.launch {
            val result = withContext(Dispatchers.IO) { QuickToggles.writeOne(spec, next) }
            busyKey = null
            if (result == null) {
                note = "${spec.title}：已${if (next) "开启" else "关闭"}"
                reload++
            } else {
                note = "${spec.title}：$result"
            }
        }
    }

    PrismScaffold(
        title = "快捷开关",
        subtitle = if (loading) "读取中…" else "共 ${QuickToggles.specs.size} 项",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxHelpButton(
                ToolHelp(
                    title = "快捷开关",
                    sections = listOf(
                        helpText(
                            "这些开关直接改系统设置：改完会立即生效，部分需要重启对应服务或设备。" +
                                "误改可在此页再拨回来，或用终端手动写回。",
                        ),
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
            item { PrismSectionHeader("系统开关", caption = "写 settings，均需 root；无障碍为跳转入口", first = true) }
            item {
                PrismListGroup {
                    QuickToggles.specs.forEachIndexed { index, spec ->
                        val target = spec.target
                        PrismListRow(
                            title = spec.title,
                            subtitle = spec.subtitle.ifBlank { null },
                            showDivider = index != QuickToggles.specs.lastIndex,
                            enabled = busyKey != spec.key,
                            onClick = if (spec.entryOnly && target != null) {
                                {
                                    if (!openQuickToggleTarget(context, target)) {
                                        note = "${spec.title}：打不开系统设置页"
                                    }
                                }
                            } else {
                                null
                            },
                            trailing = {
                                if (spec.entryOnly) {
                                    MochiLucideIcon(
                                        name = "chevron-right",
                                        contentDescription = null,
                                        tint = colors.onSurfaceVariant,
                                        size = 20.dp,
                                        modifier = Modifier.size(20.dp),
                                    )
                                } else {
                                    PrismSwitch(
                                        checked = states[spec.key] ?: false,
                                        onCheckedChange = { toggle(spec, it) },
                                        enabled = busyKey == null && !loading,
                                    )
                                }
                            },
                        )
                    }
                }
            }
            if (note.isNotBlank()) {
                item {
                    Text(
                        text = note,
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}
