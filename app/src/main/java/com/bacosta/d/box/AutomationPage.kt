package com.bacosta.d.box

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismButtonRow
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSheetHeader
import io.github.prism.ui.PrismSwitch
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismType
import io.github.prism.ui.squircle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun formatRunAt(ms: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(ms))

/** 自动化规则页：总开关、规则列表、新建 / 编辑 / 删除。 */
@Composable
fun AutomationPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    var rules by remember { mutableStateOf(AutomationEngine.list(context)) }
    var master by remember { mutableStateOf(AutomationEngine.isMasterEnabled(context)) }
    var busy by remember { mutableStateOf(false) }
    var editor by remember { mutableStateOf<AutomationEngine.Rule?>(null) }
    var editorIsNew by remember { mutableStateOf(true) }
    var pendingDelete by remember { mutableStateOf<AutomationEngine.Rule?>(null) }

    fun reload() {
        rules = AutomationEngine.list(context)
        master = AutomationEngine.isMasterEnabled(context)
    }

    PrismScaffold(
        title = "自动化规则",
        subtitle = when {
            !master -> "总开关未开启 · ${rules.size} 条规则"
            else -> "${rules.count { it.enabled }}/${rules.size} 条规则运行中"
        },
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = { BoxRefreshButton { reload() } },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = 120.dp,
            ),
        ) {
            item {
                PrismCard(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "启用自动化",
                                style = PrismType.Headline,
                                color = colors.onSurface,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = if (master) {
                                    "后台服务每分钟检查电量、充电状态与每日定时"
                                } else {
                                    "开启后由前台服务读取电量并按时触发规则"
                                },
                                style = PrismType.Footnote,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        PrismSwitch(
                            checked = master,
                            enabled = !busy,
                            onCheckedChange = { next ->
                                if (!busy) {
                                    busy = true
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            AutomationEngine.setMasterEnabled(context, next)
                                        }
                                        busy = false
                                        reload()
                                        toast(
                                            context,
                                            if (next) "自动化已开启" else "自动化已关闭",
                                        )
                                    }
                                }
                            },
                        )
                    }
                }
            }
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "规则",
                        style = PrismType.Headline,
                        color = colors.onSurface,
                    )
                    PrismButton(
                        text = "新建规则",
                        onClick = {
                            editor = AutomationEngine.Rule(
                                id = "r_${System.currentTimeMillis()}",
                                name = "",
                                trigger = AutomationEngine.Trigger.CHARGING_START,
                                command = "",
                            )
                            editorIsNew = true
                        },
                    )
                }
            }
            if (rules.isEmpty()) {
                item {
                    BoxEmptyState(
                        title = "还没有自动化规则",
                        message = "点「新建规则」，选择触发条件并填写要执行的 root 命令。",
                    )
                }
            } else {
                items(rules, key = { it.id }) { rule ->
                    RuleCard(
                        rule = rule,
                        onClick = {
                            editor = rule
                            editorIsNew = false
                        },
                        onToggle = { enabled ->
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    AutomationEngine.toggle(context, rule.id, enabled)
                                }
                                reload()
                            }
                        },
                    )
                }
            }
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(
                        text = "提示：命令以 root shell 执行，超时 30 秒。电量阈值只在跨过阈值时触发一次；每日定时在到达设定时刻后的首次检查触发。",
                        style = PrismType.Caption2,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }

    editor?.let { rule ->
        AutomationRuleSheet(
            initial = rule,
            isNew = editorIsNew,
            onDismiss = { editor = null },
            onSave = { saved ->
                scope.launch {
                    withContext(Dispatchers.IO) { AutomationEngine.upsert(context, saved) }
                    editor = null
                    reload()
                    toast(context, if (editorIsNew) "已添加规则「${saved.name}」" else "已保存规则")
                }
            },
            onDelete = {
                editor = null
                pendingDelete = rule
            },
        )
    }

    pendingDelete?.let { rule ->
        PrismAlert(
            title = "删除这条规则？",
            message = "「${rule.name.ifBlank { rule.trigger.label }}」删除后不会再次触发。",
            confirmText = "删除",
            destructive = true,
            onDismiss = { pendingDelete = null },
            onConfirm = {
                pendingDelete = null
                scope.launch {
                    withContext(Dispatchers.IO) { AutomationEngine.delete(context, rule.id) }
                    reload()
                    toast(context, "已删除规则")
                }
            },
        )
    }
}

@Composable
private fun RuleCard(
    rule: AutomationEngine.Rule,
    onClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val colors = LocalPrismColors.current
    PrismCard(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        onClick = onClick,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = rule.name.ifBlank { rule.trigger.label },
                    style = PrismType.Headline,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = rule.summary,
                    style = PrismType.Footnote,
                    color = if (rule.enabled) colors.primary else colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "$ ${rule.command}",
                    style = PrismType.Caption2.copy(fontFamily = FontFamily.Monospace),
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (rule.lastRunAt > 0L) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "最近执行 ${formatRunAt(rule.lastRunAt)} · " +
                            (if (rule.lastOk == true) "成功" else "失败") +
                            (rule.lastOutput.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                        style = PrismType.Caption2,
                        color = if (rule.lastOk == true) colors.onSurfaceVariant else colors.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            PrismSwitch(checked = rule.enabled, onCheckedChange = onToggle)
        }
    }
}

@Composable
private fun AutomationRuleSheet(
    initial: AutomationEngine.Rule,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (AutomationEngine.Rule) -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalPrismColors.current
    var name by remember(initial.id) { mutableStateOf(initial.name) }
    var trigger by remember(initial.id) { mutableStateOf(initial.trigger) }
    var thresholdText by remember(initial.id) { mutableStateOf(initial.threshold.toString()) }
    var time by remember(initial.id) { mutableStateOf(initial.time) }
    var command by remember(initial.id) { mutableStateOf(initial.command) }
    var error by remember(initial.id) { mutableStateOf<String?>(null) }

    PrismModalSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        PrismSheetHeader(
            title = if (isNew) "新建规则" else "编辑规则",
            subtitle = "触发后执行一条 root shell 命令",
            trailing = { PrismTonalButton(text = "关闭", onClick = onDismiss) },
        )
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 36.dp),
        ) {
            AutoTextField(
                label = "名称",
                value = name,
                onValueChange = { name = it; error = null },
                placeholder = "例如：低电量自动省电",
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = "触发条件",
                style = PrismType.Caption2,
                color = colors.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            PrismListGroup {
                AutomationEngine.Trigger.entries.forEachIndexed { index, item ->
                    PrismListRow(
                        title = item.label,
                        subtitle = item.hint,
                        showDivider = index != AutomationEngine.Trigger.entries.lastIndex,
                        onClick = {
                            trigger = item
                            error = null
                        },
                        trailing = if (item == trigger) {
                            {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = "已选择",
                                    tint = colors.primary,
                                )
                            }
                        } else null,
                    )
                }
            }
            if (trigger.needsThreshold) {
                Spacer(Modifier.height(14.dp))
                AutoTextField(
                    label = "电量阈值（%）",
                    value = thresholdText,
                    onValueChange = { thresholdText = it; error = null },
                    placeholder = "1 - 100",
                    keyboardType = KeyboardType.Number,
                )
            }
            if (trigger.needsTime) {
                Spacer(Modifier.height(14.dp))
                AutoTextField(
                    label = "每日时间（HH:mm）",
                    value = time,
                    onValueChange = { time = it; error = null },
                    placeholder = "08:00",
                )
            }
            Spacer(Modifier.height(14.dp))
            AutoTextField(
                label = "执行命令",
                value = command,
                onValueChange = { command = it; error = null },
                placeholder = "例如：settings put global low_power 1",
                singleLine = false,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "以 root 身份执行，30 秒超时；请确认命令可以安全重复运行。",
                style = PrismType.Caption2,
                color = colors.onSurfaceVariant,
            )
            error?.let {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = it,
                    style = PrismType.Footnote,
                    color = colors.error,
                )
            }
            Spacer(Modifier.height(18.dp))
            PrismButtonRow {
                PrismButton(
                    text = "保存",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val cmd = command.trim()
                        if (cmd.isEmpty()) {
                            error = "请输入要执行的命令"
                            return@PrismButton
                        }
                        val threshold = if (trigger.needsThreshold) {
                            thresholdText.trim().toIntOrNull()?.takeIf { it in 1..100 }
                                ?: run {
                                    error = "电量阈值需为 1 - 100 的整数"
                                    return@PrismButton
                                }
                        } else 20
                        if (trigger.needsTime &&
                            !Regex("""^([01]\d|2[0-3]):[0-5]\d$""").matches(time.trim())
                        ) {
                            error = "时间格式应为 HH:mm，例如 08:00"
                            return@PrismButton
                        }
                        onSave(
                            initial.copy(
                                name = name.trim().ifBlank { trigger.label },
                                trigger = trigger,
                                threshold = threshold,
                                time = if (trigger.needsTime) time.trim() else initial.time,
                                command = cmd,
                                enabled = if (isNew) true else initial.enabled,
                            ),
                        )
                    },
                )
                if (!isNew) {
                    PrismTonalButton(text = "删除", onClick = onDelete)
                }
            }
        }
    }
}

@Composable
private fun AutoTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
) {
    val colors = LocalPrismColors.current
    Column(Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = PrismType.Caption2,
            color = colors.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = if (singleLine) 44.dp else 88.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(colors.onSurface.copy(alpha = 0.05f))
                .padding(horizontal = 12.dp, vertical = 11.dp),
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    style = PrismType.Body,
                    color = colors.onSurfaceVariant.copy(alpha = 0.55f),
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                textStyle = PrismType.Body.copy(
                    color = colors.onSurface,
                    fontFamily = if (label == "执行命令") FontFamily.Monospace else null,
                ),
                cursorBrush = SolidColor(colors.primary),
                singleLine = singleLine,
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** 面板自动化状态卡：渐变底色、规则统计与最近一次执行结果。 */
@Composable
fun AutomationDashboardCard(
    active: Boolean,
    onOpenAutomation: () -> Unit,
) {
    val context = LocalContext.current
    var rules by remember { mutableStateOf<List<AutomationEngine.Rule>>(emptyList()) }
    var master by remember { mutableStateOf(false) }

    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        while (true) {
            rules = AutomationEngine.list(context)
            master = AutomationEngine.isMasterEnabled(context)
            delay(5000)
        }
    }

    val enabled = rules.count { it.enabled }
    val latest = remember(rules) {
        rules.filter { it.lastRunAt > 0L }.sortedByDescending { it.lastRunAt }.take(2)
    }

    RichDashboardCard(
        seed = RichCardSeeds.Automation,
        icon = Icons.Rounded.AutoMode,
        title = "自动化",
        subtitle = when {
            !master -> if (rules.isEmpty()) "还没有规则" else "总开关未开启 · ${rules.size} 条规则"
            rules.isEmpty() -> "总开关已开启 · 还没有规则"
            else -> "$enabled/${rules.size} 条规则运行中"
        },
        onClick = onOpenAutomation,
    ) {
        if (rules.isEmpty()) {
            RichHint(
                text = "按电量、充电、开机或每日时间自动执行 root 命令。",
                icon = Icons.Rounded.AutoMode,
            )
            return@RichDashboardCard
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RichStat("规则总数", "${rules.size} 条", Modifier.weight(1f))
            RichStat("已启用", "$enabled 条", Modifier.weight(1f))
            RichStat("总开关", if (master) "已开启" else "已关闭", Modifier.weight(1f))
        }
        if (latest.isEmpty()) {
            RichHint(
                text = if (master) "$enabled 条规则已启用，等待触发条件…" else "开启总开关后规则才会自动触发。",
                icon = Icons.Rounded.AutoMode,
            )
            return@RichDashboardCard
        }
        latest.forEach { rule ->
            Spacer(Modifier.height(8.dp))
            RichRow {
                val ok = rule.lastOk == true
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(squircle(PrismCorners.md))
                        .background(Color.White.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoMode,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = rule.name.ifBlank { rule.trigger.label },
                        style = PrismType.FootnoteEmphasized,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${formatRunAt(rule.lastRunAt)} · ${rule.summary}",
                        style = PrismType.Caption1,
                        color = Color.White.copy(alpha = 0.68f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                RichPill(
                    text = if (ok) "成功" else "失败",
                    tint = if (ok) Color(0xFFB9F6CA) else Color(0xFFFFB4AB),
                )
            }
        }
    }
}
