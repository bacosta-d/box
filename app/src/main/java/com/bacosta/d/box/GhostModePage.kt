package com.bacosta.d.box

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.ghost.GhostGraph
import com.bacosta.d.box.ghost.data.CommandLogEntry
import com.bacosta.d.box.ghost.data.SimSlotMode
import com.bacosta.d.box.ghost.domain.DiagnosticsReport
import com.bacosta.d.box.ghost.domain.FailureReason
import com.bacosta.d.box.ghost.domain.TurnOutcome
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismSpinner
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismSheetHeader
import io.github.prism.ui.PrismSwitch
import io.github.prism.ui.PrismType
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * 幽灵模式：Foxlape/GhostMode 核心层在 box 里的工具页。
 *
 * 开启后对方听到「用户不可达」，但移动数据保持在线；原理是关闭 IMS（VoLTE/VoWiFi）
 * 并把调制解调器锁到 LTE，关掉时按开启前记录的快照逐项还原。引擎、预设与日志均在
 * :ghost 模块里，这一页只负责 prism 界面与交互。
 */
@Composable
fun GhostModePage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val graph = remember { GhostGraph.of(context) }
    val scope = rememberCoroutineScope()

    val isOn by graph.state.isOn.collectAsStateWithLifecycle()
    val busy by graph.controller.isBusy.collectAsStateWithLifecycle()
    val presetId by graph.state.activePresetId.collectAsStateWithLifecycle()
    val presets by graph.presets.presets.collectAsStateWithLifecycle()
    val simMode by graph.state.simSlotMode.collectAsStateWithLifecycle()
    val logs by graph.state.logEntries.collectAsStateWithLifecycle()
    val pending by graph.state.pendingRestoreCommands.collectAsStateWithLifecycle()

    var diagnostics by remember { mutableStateOf<DiagnosticsReport?>(null) }
    var showAllLogs by remember { mutableStateOf(false) }
    var presetSheet by remember { mutableStateOf(false) }

    fun toggle() {
        scope.launch {
            val outcome = graph.controller.toggle()
            diagnostics = null
            toast(context, outcome.message(if (isOn) "已关闭" else "已开启"))
        }
    }

    PrismScaffold(
        title = "幽灵模式",
        subtitle = "屏蔽来电但不中断网络",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            if (busy) {
                PrismBarButton(onClick = {}) { PrismSpinner() }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            // 独立路由页：底部没有浮动 Dock，别留 108dp 的空档。
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding(),
                bottom = 40.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item(key = "hero") {
                PrismCard(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    padding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                    onClick = { if (!busy) toggle() },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.VisibilityOff,
                            contentDescription = null,
                            tint = if (isOn) colors.primary else colors.onSurfaceVariant,
                            modifier = Modifier.size(32.dp),
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = if (isOn) "幽灵模式已开启" else "幽灵模式已关闭",
                                style = PrismType.Headline,
                                color = colors.onSurface,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        PrismSwitch(checked = isOn, onCheckedChange = { if (!busy) toggle() })
                    }
                }
            }

            if (pending.isNotEmpty()) {
                item(key = "pending") {
                    PrismSectionHeader("待恢复命令 · ${pending.size}")
                    PrismListGroup {
                        PrismListRow(
                            title = "上次关闭时有命令失败",
                            subtitle = "先重试；确认无法恢复再忽略，避免下次开启被拦截",
                            showDivider = true,
                            onClick = {
                                scope.launch {
                                    val outcome = graph.controller.retryRestore()
                                    toast(context, outcome.message("已恢复"))
                                }
                            },
                        )
                        PrismListRow(
                            title = "忽略失败项",
                            subtitle = "放弃恢复，设置保持当前值",
                            onClick = {
                                graph.controller.dismissPendingRestore()
                                toast(context, "已忽略")
                            },
                        )
                    }
                }
            }

            item(key = "preset-header") { PrismSectionHeader("预设", first = true) }
            item(key = "presets") {
                val current = presets.firstOrNull { it.id == presetId }?.title ?: "未选择"
                PrismListGroup {
                    PrismListRow(
                        title = current,
                        onClick = {
                            if (isOn) {
                                toast(context, "请先关闭幽灵模式再换预设")
                            } else {
                                presetSheet = true
                            }
                        },
                        trailing = {
                            Icon(
                                Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "选择预设",
                                tint = colors.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        },
                    )
                }
            }

            item(key = "sim-header") { PrismSectionHeader("作用 SIM 卡") }
            item(key = "sim") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    PrismSegmentedControl(
                        options = listOf("双卡", "卡 1", "卡 2"),
                        selected = when (simMode) {
                            SimSlotMode.ALL -> 0
                            SimSlotMode.SIM_1 -> 1
                            SimSlotMode.SIM_2 -> 2
                        },
                        onSelect = { index ->
                            if (isOn) {
                                toast(context, "请先关闭幽灵模式再切换 SIM")
                            } else {
                                graph.state.setSimSlotMode(
                                    when (index) {
                                        0 -> SimSlotMode.ALL
                                        1 -> SimSlotMode.SIM_1
                                        else -> SimSlotMode.SIM_2
                                    }
                                )
                            }
                        },
                    )
                }
            }

            item(key = "tools-header") { PrismSectionHeader("工具") }
            item(key = "tools") {
                PrismListGroup {
                    PrismListRow(
                        title = "诊断",
                        subtitle = "读取每张卡的网络掩码、IMS 绑定与禁用包",
                        showDivider = true,
                        onClick = {
                            scope.launch {
                                val report = graph.controller.runDiagnostics()
                                diagnostics = report
                                if (report == null) toast(context, "root 不可用，无法诊断")
                            }
                        },
                    )
                    if (graph.controller.needsReapply()) {
                        PrismListRow(
                            title = "重新应用",
                            subtitle = "手机重启后部分命令失效，按快照再执行一次",
                            showDivider = true,
                            onClick = {
                                scope.launch {
                                    val outcome = graph.controller.reapply()
                                    toast(context, outcome.message("已重新应用"))
                                }
                            },
                        )
                    }
                    PrismListRow(
                        title = if (showAllLogs) "收起命令日志" else "命令日志 · ${logs.size}",
                        subtitle = "开启 / 关闭时每条命令的退出码与输出",
                        onClick = { showAllLogs = !showAllLogs },
                    )
                }
            }

            diagnostics?.let { report ->
                item(key = "diagnostics") {
                    PrismSectionHeader("诊断结果")
                    PrismListGroup {
                        report.slots.forEachIndexed { index, slot ->
                            PrismListRow(
                                title = "卡 ${slot.slot + 1} · ${if (slot.blocksLegacyVoice == true) "无 2G/3G 回落" else "可能仍可回落"}",
                                subtitle = "掩码 ${slot.networkMask ?: "未知"} · IMS ${slot.boundImsPackages.ifEmpty { listOf("无绑定") }.joinToString("、")}",
                                showDivider = index != report.slots.lastIndex || report.disabledImsPackages.isNotEmpty(),
                                onClick = {},
                            )
                        }
                        if (report.disabledImsPackages.isNotEmpty()) {
                            PrismListRow(
                                title = "已禁用 IMS 包",
                                subtitle = report.disabledImsPackages.joinToString("、"),
                                onClick = {},
                            )
                        }
                    }
                    Text(
                        text = if (report.callsLikelyBlocked) "判断：来电很可能已被拦截" else "判断：仍可能接到电话，换预设再试",
                        style = PrismType.Footnote,
                        color = if (report.callsLikelyBlocked) colors.primary else colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                    )
                }
            }

            if (showAllLogs) {
                item(key = "log-header") { PrismSectionHeader("命令日志 · ${logs.size}") }
                if (logs.isEmpty()) {
                    item(key = "log-empty") {
                        Text(
                            text = "还没有执行过命令",
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        )
                    }
                } else {
                    val shown = logs.asReversed().take(60)
                    // 日志条目可能内容相同（同毫秒的两条命令），
                    // key 用「时间戳 + 整条内容」保证唯一。
                    items(shown.size, key = { shown[it].timestampMs.toString() + shown[it].command }) { index ->
                        LogRow(shown[index], index != shown.lastIndex)
                    }
                }
                if (logs.isNotEmpty()) {
                    item(key = "log-clear") {
                        PrismButton(
                            text = "清空日志",
                            onClick = { graph.state.clearLog(); toast(context, "已清空") },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
            }

        }
    }

    if (presetSheet) {
        PrismModalSheet(
            onDismissRequest = { presetSheet = false },
            skipPartiallyExpanded = true,
        ) {
            PrismSheetHeader(title = "预设")
            PrismListGroup {
                presets.forEachIndexed { index, preset ->
                    PrismListRow(
                        title = preset.title,
                        showDivider = index != presets.lastIndex,
                        onClick = {
                            graph.state.setActivePresetId(preset.id)
                            presetSheet = false
                            toast(context, "已选「${preset.title}」")
                        },
                        trailing = {
                            if (preset.id == presetId) {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = "当前预设",
                                    tint = colors.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun LogRow(entry: CommandLogEntry, showDivider: Boolean) {
    val colors = LocalPrismColors.current
    val time = remember(entry.timestampMs) {
        SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(entry.timestampMs)
    }
    PrismListRow(
        title = entry.command,
        subtitle = "$time · ${if (entry.isSuccess) "成功" else "失败 ${entry.exitCode}"}" +
            if (entry.stderr.isNotBlank()) " · ${entry.stderr.take(80)}" else "",
        titleStyle = PrismType.FootnoteEmphasized,
        subtitleStyle = PrismType.Footnote,
        showDivider = showDivider,
        onClick = {},
    )
}

private fun TurnOutcome.message(default: String): String = when (this) {
    is TurnOutcome.Success -> default
    is TurnOutcome.Partial -> when {
        imsStillActive && volteForcedOn -> "$default，但 IMS 仍在注册、VoLTE 被运营商强制开启"
        imsStillActive -> "$default，但 IMS 服务仍在注册，可能还能接电话"
        volteForcedOn -> "$default，但运营商强制开启了 VoLTE"
        else -> "$default，部分命令失败（见日志）"
    }
    is TurnOutcome.Failure -> when (reason) {
        FailureReason.BUSY -> "正在执行，请稍候"
        FailureReason.NOT_READY -> "root 不可用"
        FailureReason.NO_PRESET -> "没有可用预设"
        FailureReason.ALL_COMMANDS_FAILED -> "命令全部失败，请查看日志"
        FailureReason.PENDING_RESTORE -> "有未恢复的命令，请先重试或忽略"
    }
}
