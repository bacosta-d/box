package com.bacosta.d.box

import ui.feice.mochi.icons.MochiLucideIcon

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismType
import io.github.prism.ui.tabular
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 首页（本机状态）。
 *
 * @param isCurrent 当前是否就停在这一页；false 时停止 1Hz 实时刷新，
 *                  避免切到别的 tab 后仍在后台读 cpufreq。
 * @param listState 由宿主持有，切回来时保持原滚动位置与已测量的项。
 */
@Composable
fun DashboardPage(
    isCurrent: Boolean = true,
    listState: LazyListState = rememberLazyListState(),
    /** 万能解析卡 → 下载中心 */
    onOpenDownloads: () -> Unit = {},
    /** 收藏卡 / 工具箱入口：用 title 打开具体工具，null 表示只切到工具箱。 */
    onOpenTool: (String?) -> Unit = {},
    /** 壁纸图库入口（每日必应卡右下角）。 */
    onOpenWallpaperGallery: () -> Unit = {},
    /** 工具箱里的全部工具，收藏卡按这一份渲染。 */
    tools: List<ToolItem> = emptyList(),
    /** 音乐卡片：点击进入音乐工具。 */
    onOpenMusic: () -> Unit = {},
    /** 播客卡片：播客在播时点击进入播客工具。 */
    onOpenPodcast: () -> Unit = {},
    onOpenRadio: () -> Unit = {},
    onOpenRss: () -> Unit = {},
    onOpenNotes: () -> Unit = {},
    onOpenClipText: () -> Unit = {},
    onOpenPrivacy: () -> Unit = {},
    onOpenAutomation: () -> Unit = {},
    /** 快捷开关卡片：点标题栏进入快捷开关工具页。 */
    onOpenQuickToggles: () -> Unit = {},
) {
    val context = LocalContext.current
    val prefs = remember { BoxPrefs(context) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var hidden by remember { mutableStateOf(prefs.hiddenDashboardCards) }
    var order by remember { mutableStateOf(prefs.dashboardOrder) }
    // 收藏在工具箱里改过、切回来时要刷新：每次本机页重新进入可见态就读一次
    var favorites by remember { mutableStateOf(prefs.favoriteTools) }
    LaunchedEffect(isCurrent) {
        if (isCurrent) favorites = prefs.favoriteTools
    }
    // 卡片列表只取决于 hidden 与 order；把它们作为 key 缓存住，
    // 避免每次重组都重跑一遍 filter + sort（sortBy 里的 indexOf 是 O(n²)）。
    val visibleWidgets = remember(hidden, order) { DashboardWidget.shown(hidden, order) }
    // 收藏工具的过滤同理：之前写在 LazyColumn 的 item 里，每次重组都要
    // 拿 50 多个工具逐个查一次集合。
    val favoriteTools = remember(tools, favorites) { tools.filter { it.title in favorites } }

    fun persistOrder(next: List<DashboardWidget>) {
        val ids = next.map { it.id }
        order = ids
        prefs.dashboardOrder = ids
    }

    /** 把 index 处的卡片与相邻位置交换。 */
    fun moveWidget(index: Int, delta: Int) {
        val target = index + delta
        if (target < 0 || target >= visibleWidgets.size) return
        val next = visibleWidgets.toMutableList()
        java.util.Collections.swap(next, index, target)
        persistOrder(next)
    }

    fun setHidden(next: Set<String>) {
        hidden = next
        prefs.hiddenDashboardCards = next
    }
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var snapshot by remember { mutableStateOf<DeviceSnapshot?>(null) }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var powerSheet by remember { mutableStateOf(false) }
    var powerAsk by remember { mutableStateOf<PowerAction?>(null) }
    var powerNotice by remember { mutableStateOf<Pair<String, String>?>(null) }
    var cpuFreqs by remember { mutableStateOf<List<CpuCoreFreq>>(emptyList()) }
    var mem by remember { mutableStateOf<MemSnapshot?>(null) }
    var battery by remember { mutableStateOf<ChargePower.Reading?>(null) }
    var cpuPreset by remember { mutableStateOf(-1) }
    var cpuPresetBusy by remember { mutableStateOf(false) }
    var rootChecking by remember { mutableStateOf(false) }

    val coreCount = remember { Runtime.getRuntime().availableProcessors() }

    // 三个数据源用途不同、变化快慢不同，拆成独立循环按各自节奏刷新：
    //  - CPU 频率：1 秒（实时性要求最高）
    //  - 运行内存：5 秒（ActivityManager 读一次不便宜，且变化缓慢）
    //  - 充电功率：仅充电状态下每 3 秒；没插电时完全不读（root 读小米日志较重）。
    // 每个循环都同时受三个条件约束，任何一个不满足就**彻底停掉**、不再产生读取：
    //  1. Activity RESUMED（后台时停）；
    //  2. 当前停在首页（后台虚拟屏 / 分屏里仍是 RESUMED，靠 isCurrent 兜住）；
    //  3. 对应的卡片没有被用户隐藏 —— 卡片不在页面上就不再采样，省电也省 root exec。
    val lifecycleOwner = LocalLifecycleOwner.current
    val showCpu = DashboardWidget.CPU in visibleWidgets
    // 状态卡用到内存与充电读数，所以没有对应卡片也要按状态卡是否可见来采样。
    val showStatusExtras = DashboardWidget.STATUS in visibleWidgets
    val sampling = isCurrent

    LaunchedEffect(lifecycleOwner, sampling, showCpu) {
        if (!sampling || !showCpu) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                cpuFreqs = withContext(Dispatchers.IO) { CpuLoad.read(coreCount) }
                delay(1000)
            }
        }
    }

    LaunchedEffect(lifecycleOwner, sampling, showStatusExtras) {
        if (!sampling || !showStatusExtras) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                mem = withContext(Dispatchers.IO) { DeviceInfo.memoryOnly(context) }
                delay(5000)
            }
        }
    }

    LaunchedEffect(lifecycleOwner, sampling, showStatusExtras) {
        if (!sampling || !showStatusExtras) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val charging = withContext(Dispatchers.IO) { ChargePower.isCharging(context) }
                if (charging) {
                    battery = withContext(Dispatchers.IO) { ChargePower.read(context) }
                } else if (battery != null) {
                    battery = null
                }
                delay(3000)
            }
        }
    }

    fun refresh() {
        scope.launch {
            busy = true
            error = null
            runCatching { withContext(Dispatchers.IO) { DeviceInfo.load(context) } }
                .onSuccess { snapshot = it }
                // 失败时保留旧快照：其它卡片（CPU / 存储 / 电源 / 网络）
                // 靠它继续显示上次读到的值；把 snapshot 清空会让整页空掉。
                // 状态卡靠 error 字段单独感知失败。
                .onFailure { error = it.message ?: it.toString() }
            busy = false
        }
    }

    LaunchedEffect(Unit) { refresh() }

    /** 点状态卡「Root 状态」单独重测 Root，不重读整份设备快照。 */
    fun refreshRoot() {
        if (rootChecking) return
        rootChecking = true
        scope.launch {
            val rooted = withContext(Dispatchers.IO) { DeviceInfo.rootOnly() }
            val current = snapshot
            if (current != null) {
                snapshot = current.copy(rooted = rooted)
            } else {
                snapshot = runCatching { withContext(Dispatchers.IO) { DeviceInfo.load(context) } }.getOrNull()
            }
            rootChecking = false
            toast(context, "Root 状态已刷新")
        }
    }

    // 状态卡片的分段按钮：进入面板、或从 CPU 调度页切回来时重新对齐当前预设。
    LaunchedEffect(isCurrent) {
        if (!isCurrent) return@LaunchedEffect
        cpuPreset = withContext(Dispatchers.IO) {
            runCatching {
                CpuSchedule.presetIndexOf(context, CpuSchedule.clusters())
            }.getOrDefault(-1)
        }
    }

    fun applyCpuPreset(index: Int) {
        if (cpuPresetBusy) return
        if (snapshot?.rooted != true) {
            toast(context, "改 CPU 调度需要 ROOT")
            return
        }
        cpuPresetBusy = true
        scope.launch {
            val (msg, updated) = withContext(Dispatchers.IO) {
                runCatching {
                    val preset = CpuSchedule.presets.getOrNull(index)
                        ?: return@runCatching ("预设不存在" to -1)
                    val list = CpuSchedule.clusters()
                    if (list.isEmpty()) return@runCatching ("未读到 CPU 调度节点" to -1)
                    val ok = CpuSchedule.applyPresetToKernel(context, list, preset)
                    if (ok == 0) {
                        "应用失败：cpufreq 节点拒绝写入（需要 ROOT）" to -1
                    } else {
                        "已切换为「${preset.name}」" to CpuSchedule.presetIndexOf(context, list)
                    }
                }.getOrElse { ("出错：${it.message ?: it}" to -1) }
            }
            cpuPresetBusy = false
            if (updated >= 0) cpuPreset = updated
            toast(context, msg)
        }
    }

    val d = snapshot

    PrismScaffold(
        title = "面板",
        // 副标题是页面级说明，不拿它当加载态指示器：
        // 读取中与失败都交给状态卡表达（那里本来就有位置）。
        subtitle = "设备与系统",
        actions = {
            // 管理卡片：进入编辑态（卡片可晃动、可移除，底部出现「可添加」）
            PrismBarButton(
                onClick = {
                    val next: Boolean = if (editing) false else true
                    editing = next
                },
            ) {
                MochiLucideIcon(
                    name = if (editing) "check" else "layout-dashboard",
                    contentDescription = if (editing) "完成" else "管理卡片",
                    tint = colors.onSurface,
                    size = 22.dp,
                    modifier = Modifier.size(22.dp),
                )
            }
            PrismBarButton(onClick = { powerSheet = true }) {
                MochiLucideIcon(
                    name = "power",
                    contentDescription = "高级重启",
                    tint = colors.onSurface,
                    size = 22.dp,
                    modifier = Modifier.size(22.dp),
                )
            }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            contentPadding = withDockBottom(padding),
        ) {
            visibleWidgets.forEachIndexed { index, widget ->
                item(key = widget.id) {
                    if (index != 0) Spacer(Modifier.height(10.dp))
                    EditableCard(
                        widget = widget,
                        editing = editing,
                        onRemove = { setHidden(hidden + widget.id) },
                        canMoveUp = editing && index > 0,
                        canMoveDown = editing && index < visibleWidgets.lastIndex,
                        onMoveUp = { moveWidget(index, -1) },
                        onMoveDown = { moveWidget(index, 1) },
                    ) {
                        when (widget) {
                            DashboardWidget.STATUS -> StatusCard(
                                device = d,
                                memory = mem,
                                live = battery,
                                cpuPreset = cpuPreset,
                                cpuPresetBusy = cpuPresetBusy,
                                onCpuPreset = ::applyCpuPreset,
                                rootChecking = rootChecking,
                                onRefreshRoot = ::refreshRoot,
                            )
                            DashboardWidget.CPU -> CpuCard(device = d, cores = cpuFreqs)
                            DashboardWidget.PARSE -> ParseCard(
                                onOpenDownloads = onOpenDownloads,
                                active = isCurrent,
                            )
                            DashboardWidget.FAVORITES -> FavoritesCard(
                                tools = favoriteTools,
                                onOpenTools = { onOpenTool(null) },
                                onOpenTool = { onOpenTool(it.title) },
                            )
                            DashboardWidget.BING -> BingCard(
                                active = isCurrent,
                                onOpenGallery = onOpenWallpaperGallery,
                            )
                            DashboardWidget.MUSIC -> DashboardMusicCard(
                                onOpenMusic = onOpenMusic,
                                onOpenPodcast = onOpenPodcast,
                                onOpenRadio = onOpenRadio,
                            )
                            DashboardWidget.RSS -> RssDashboardCard(
                                active = isCurrent,
                                onOpenRss = onOpenRss,
                            )
                            DashboardWidget.NOTES -> NotesDashboardCard(
                                active = isCurrent,
                                onOpenNotes = onOpenNotes,
                            )
                            DashboardWidget.CLIP -> ClipboardDashboardCard(
                                active = isCurrent,
                                onOpenClipText = onOpenClipText,
                            )
                            DashboardWidget.PRIVACY -> PrivacyDashboardCard(
                                active = isCurrent,
                                onOpenPrivacy = onOpenPrivacy,
                            )
                            DashboardWidget.AUTOMATION -> AutomationDashboardCard(
                                active = isCurrent,
                                onOpenAutomation = onOpenAutomation,
                            )
                            DashboardWidget.TOGGLES -> QuickTogglesDashboardCard(
                                active = isCurrent,
                                onOpenQuickToggles = onOpenQuickToggles,
                            )
                        }
                    }
                }
            }
            if (editing) {
                item(key = "addable") {
                    AddableCardsSection(hidden) { widget -> setHidden(hidden - widget.id) }
                }
            }
            item(key = "bottom-space") { Spacer(Modifier.height(16.dp)) }
        }
    }

    if (powerSheet) {
        PowerActionSheet(
            onDismiss = { powerSheet = false },
            onPick = { action ->
                powerSheet = false
                if (d?.rooted == true) {
                    powerAsk = action
                } else {
                    powerNotice = "需要 root" to
                        "重启指令要以 root 执行。到 KernelSU / Magisk 里允许「自用工具箱」，然后在状态卡上点刷新重新检测。"
                }
            },
        )
    }

    powerAsk?.let { action ->
        PrismAlert(
            title = "确认${action.label}？",
            message = "${action.command}\n\n设备会立刻响应，正在进行的操作都会中断。",
            confirmText = action.label,
            destructive = true,
            onConfirm = {
                powerAsk = null
                scope.launch {
                    val result = withContext(Dispatchers.IO) { PowerRunner.run(action) }
                    powerNotice = if (result.ok) {
                        "已提交：${action.label}" to result.detail.ifBlank {
                            "${action.command}\n\n若 10 秒内没有反应，说明这台机器或系统不支持这个重启目标。"
                        }
                    } else {
                        "执行失败" to result.detail
                    }
                }
            },
            onDismiss = { powerAsk = null },
        )
    }

    powerNotice?.let { (title, message) ->
        PrismAlert(
            title = title,
            message = message,
            confirmText = "好",
            dismissText = null,
            onConfirm = { powerNotice = null },
            onDismiss = { powerNotice = null },
        )
    }
}

/** 市场名（如 Xiaomi 17 Pro Max）优先，读不到时退回型号代号。 */
private fun displayModel(name: String): String =
    name.replaceFirst("Xiaomi ", "小米 ")
        .replaceFirst("Redmi ", "红米 ")

private fun systemLine(d: DeviceSnapshot): String {
    val os = d.osVersion
    return if (os.startsWith("Android")) {
        "Android ${d.androidVersion} · API ${d.sdkInt}"
    } else {
        "$os · Android ${d.androidVersion} · API ${d.sdkInt}"
    }
}

/**
 * 状态卡充电一栏：充电时只给功率（如「9.7 W」），读不到功率就说「充电中」，
 * 没插电就是「未充电」。优先用实时读数，没有时退回手动刷新拿到的快照。
 */
private fun chargePowerText(live: ChargePower.Reading?, d: DeviceSnapshot?): String {
    val charging = live?.charging ?: d?.charging ?: return "—"
    if (!charging) return "未充电"
    val w = live?.displayWatts ?: d?.chargeWatts
    return if (w != null) String.format(java.util.Locale.US, "%.1f W", w) else "充电中"
}

@Composable
private fun Glyph(icon: String, tint: Color) {
    MochiLucideIcon(
        name = icon,
        contentDescription = null,
        tint = tint,
        size = 20.dp,
        modifier = Modifier.size(20.dp),
    )
}

/**
 * 状态卡：三列 × 两行概览 —— Root 状态、活跃槽、内存、存储、电池温度、充电。
 */
@Composable
private fun StatusCard(
    device: DeviceSnapshot?,
    memory: MemSnapshot?,
    live: ChargePower.Reading?,
    cpuPreset: Int,
    cpuPresetBusy: Boolean,
    onCpuPreset: (Int) -> Unit,
    rootChecking: Boolean = false,
    onRefreshRoot: () -> Unit = {},
) {
    val colors = LocalPrismColors.current
    val rooted = device?.rooted == true
    PrismCard(
        modifier = Modifier.padding(horizontal = 16.dp),
        padding = PaddingValues(horizontal = 6.dp, vertical = 12.dp),
        radius = PrismCorners.card,
    ) {
        Column(Modifier.fillMaxWidth()) {
            // 分段按钮放到卡片顶部，不显示文字标题。
            PrismSegmentedControl(
                options = listOf("省电", "均衡", "性能"),
                // 尚未保存过 CPU 配置时按「均衡」显示，避免误示意当前是省电。
                selected = if (cpuPreset in 0..2) cpuPreset else 1,
                onSelect = { if (!cpuPresetBusy) onCpuPreset(it) },
                modifier = Modifier.padding(horizontal = 6.dp),
                height = 36.dp,
            )
            Spacer(Modifier.height(10.dp))
            Row(Modifier.height(IntrinsicSize.Min)) {
                StatusCell(
                    label = "Root 状态",
                    value = when {
                        rootChecking -> "检测中…"
                        device == null -> "—"
                        device.rooted -> "已授权"
                        else -> "无 Root"
                    },
                    modifier = Modifier.weight(1f),
                    valueColor = when {
                        rootChecking || device == null -> null
                        rooted -> colors.success
                        else -> colors.error
                    },
                    onClick = onRefreshRoot,
                    enabled = !rootChecking,
                )
                StatusRule()
                StatusCell(
                    label = "活跃槽",
                    value = device?.slot ?: "—",
                    modifier = Modifier.weight(1f),
                )
                StatusRule()
                StatusCell(
                    label = "内存",
                    value = memory?.let { it.avail.formatBytes() } ?: "—",
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.height(IntrinsicSize.Min)) {
                StatusCell(
                    label = "存储",
                    value = device?.let { it.freeStorage.formatBytes() } ?: "—",
                    modifier = Modifier.weight(1f),
                )
                StatusRule()
                StatusCell(
                    label = "电池温度",
                    value = device?.let { String.format(java.util.Locale.US, "%.1f ℃", it.batteryTemp) } ?: "—",
                    modifier = Modifier.weight(1f),
                )
                StatusRule()
                StatusCell(
                    label = "充电功率",
                    value = chargePowerText(live, device),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** 状态卡的一格：状态值在上、状态名在下，同用 caption1 字阶，不突出数值。 */
@Composable
private fun StatusCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color? = null,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    val colors = LocalPrismColors.current
    val content: @Composable BoxScope.() -> Unit = {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = value,
                // 状态值不是重要字体，与状态名同级 caption1 12/16，仅用颜色区分。
                style = PrismType.Caption1.copy(textAlign = TextAlign.Center),
                color = valueColor ?: colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = label,
                style = PrismType.Caption1,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                softWrap = false,
            )
        }
    }
    if (onClick != null) {
        PrismPressSurface(
            shape = RoundedCornerShape(10.dp),
            modifier = modifier,
            enabled = enabled,
            onClick = onClick,
            content = content,
        )
    } else {
        Box(modifier, contentAlignment = Alignment.Center, content = content)
    }
}

/** 状态卡同一行里的内嵌竖线；上下两行之间不加线。 */
@Composable
private fun StatusRule(modifier: Modifier = Modifier) {
    val colors = LocalPrismColors.current
    Box(
        modifier
            .fillMaxHeight()
            .width(1.dp)
            .padding(vertical = 4.dp)
            .background(colors.outlineVariant.copy(alpha = 0.5f)),
    )
}

/** 实时负载卡：各核心频率 + 频谱。 */
@Composable
private fun CpuCard(device: DeviceSnapshot?, cores: List<CpuCoreFreq>) {
    val colors = LocalPrismColors.current
    DashboardCard(
        modifier = Modifier.padding(horizontal = 16.dp),
        padding = PaddingValues(12.dp),
    ) {
        if (cores.isEmpty()) {
            Text(
                text = when {
                    device == null -> "正在读取 CPU 频率…"
                    device.rooted -> "未读取到 CPU 频率数据"
                    else -> "读取 CPU 频率需要 root，请在 KernelSU / Magisk 里授权本应用"
                },
                style = PrismType.Footnote,
                color = colors.onSurfaceVariant,
            )
        } else {
            CpuSpectrum(cores = cores, modifier = Modifier.fillMaxWidth())
        }
    }
}

/**
 * CPU 频谱：一排连续的小方格柱，按当前频率点亮；下方是渐隐倒影。
 * 总柱数以 24 为基准按核心数平分，每个核心分到相同数量的连续柱子（如 8 核每核 3 根）。
 * 右侧是频率 Y 轴：沿用 mochi 图表的样式——绘图区与轴标签之间留一段空隙、不画竖直轴线，
 * 三档刻度（0 / 一半 / 满量程）各带一条横向网格线，数字垂直居中贴在网格线右端。
 * 下方显示核心名称。不绘制背景，沿用卡片原有背景色。
 */
@Composable
private fun CpuSpectrum(cores: List<CpuCoreFreq>, modifier: Modifier = Modifier) {
    val colors = LocalPrismColors.current
    val topMhz = cores.maxOfOrNull { it.maxMhz } ?: 0
    // 柱高比例：只在核心数据变了才重算（之前每次重组都重新 map 一遍）。
    val fractions = remember(cores, topMhz) {
        cores.map { core ->
            if (topMhz > 0) (core.mhz.toFloat() / topMhz).coerceIn(0.08f, 1f) else 0.08f
        }
    }
    val coreCount = cores.size.coerceAtLeast(1)
    // 24 根柱子平分给各核心，每核心柱数相同；核心数超过 24 时至少分到 1 根。
    val barsPerCore = (24 / coreCount).coerceAtLeast(1)
    val totalBars = barsPerCore * coreCount
    val lit = colors.primary
    val dim = colors.primary.copy(alpha = 0.12f)

    // 频率 Y 轴：三档刻度（0 / 一半 / 满量程）；满量程 ≥ 1GHz 用 GHz，否则 MHz。
    val measurer = rememberTextMeasurer()
    val axisStyle = PrismType.Caption2.tabular().copy(color = colors.onSurfaceVariant)
    val useGhz = topMhz >= 1000
    val unitLabel = if (useGhz) "GHz" else "MHz"
    val axisLabels = remember(topMhz, useGhz) {
        listOf(0, topMhz / 2, topMhz).map { mhz ->
            if (useGhz) String.format(java.util.Locale.US, "%.1f", mhz / 1000f) else mhz.toString()
        }
    }
    val labelLayouts = remember(axisLabels, axisStyle) {
        axisLabels.map { measurer.measure(it, axisStyle, maxLines = 1, softWrap = false) }
    }
    val unitLayout = remember(unitLabel, axisStyle) {
        measurer.measure(unitLabel, axisStyle, maxLines = 1, softWrap = false)
    }
    val density = LocalDensity.current
    // mochi 图表的间距：绘图区到纵轴标签 6dp，横轴标签 4dp。
    val axisGap = 6.dp          // 柱子区到轴数字的距离
    val labelH = labelLayouts.maxOf { it.size.height }.toFloat()
    val textWidth = maxOf(
        labelLayouts.maxOf { it.size.width },
        unitLayout.size.width,
    ).toFloat()
    // 轴区宽度：柱子区与核心名都让出这一段。
    val rulerWidthPx = with(density) { axisGap.toPx() + textWidth }
    val rulerWidth = with(density) { rulerWidthPx.toDp() }
    // 顶部留白：最上面那档数字居中贴在轴顶，不能被裁。
    val unitH = unitLayout.size.height.toFloat()
    val unitGap = 2.dp   // 0 档数字与单位之间的距离
    val axisInset = with(density) { (labelH / 2f).toDp() }
    val plotHeight = 100.dp

    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(axisInset + plotHeight)) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            val top = axisInset.toPx()
            val midY = top + plotHeight.toPx() / 2f
            val rows = 13
            val cellGap = 2.dp.toPx()
            val cellH = (plotHeight.toPx() / 2f - cellGap * (rows + 1)) / rows
            val barsW = (w - rulerWidthPx).coerceAtLeast(1f)
            val barW = barsW / totalBars                // 柱子平分左侧宽度、紧密连续
            val cellW = (barW - 0.5.dp.toPx()).coerceAtLeast(1f)

            for (i in 0 until totalBars) {
                val frac = fractions[i / barsPerCore]   // 同一个核心的柱子共用频率
                val litRows = (frac * rows).toInt().coerceIn(1, rows)
                val x = i * barW + (barW - cellW) / 2f
                // 上半：方格自中线向上堆叠，未点亮的画暗格形成轮廓
                for (r in 0 until rows) {
                    val cellTop = midY - cellGap - (r + 1) * cellH - r * cellGap
                    drawRect(
                        if (r < litRows) lit else dim,
                        topLeft = Offset(x, cellTop),
                        size = Size(cellW, cellH),
                    )
                }
                // 下半：完整镜像倒影，高度与上半一致，颜色越往下越淡
                for (r in 0 until rows) {
                    val cellTop = midY + cellGap + r * (cellH + cellGap)
                    val base = if (r < litRows) lit else dim
                    val fade = (0.42f * (1f - r.toFloat() / rows)).coerceIn(0.05f, 0.42f)
                    drawRect(
                        base.copy(alpha = base.alpha * fade),
                        topLeft = Offset(x, cellTop),
                        size = Size(cellW, cellH),
                    )
                }
            }

            // 频率 Y 轴：横向网格线 + 右侧数字，不画竖直轴线（与 mochi 图表一致）。
            val gridColor = colors.outlineVariant.copy(alpha = 0.5f)
            val gridWidth = max(1f, 0.5.dp.toPx())
            val textLeft = barsW + axisGap.toPx()
            axisLabels.forEachIndexed { i, label ->
                val y = midY - (midY - top) * i / 2f
                drawLine(
                    gridColor,
                    Offset(0f, y),
                    Offset(barsW, y),
                    strokeWidth = gridWidth,
                )
                val layout = labelLayouts[i]
                drawText(
                    textMeasurer = measurer,
                    text = label,
                    topLeft = Offset(textLeft, y - layout.size.height / 2f),
                    style = axisStyle,
                    maxLines = 1,
                    softWrap = false,
                    size = Size(layout.size.width.toFloat(), layout.size.height.toFloat()),
                )
            }
            // 单位单独一行放在轴底（0 那一档下面），与数字列左对齐。
            drawText(
                textMeasurer = measurer,
                text = unitLabel,
                topLeft = Offset(textLeft, midY + labelH / 2f + unitGap.toPx()),
                style = axisStyle,
                maxLines = 1,
                softWrap = false,
                size = Size(unitLayout.size.width.toFloat(), unitH),
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth().padding(end = rulerWidth)) {
            cores.forEach { core ->
                Column(
                    modifier = Modifier.weight(barsPerCore.toFloat()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "C${core.index}",
                        style = PrismType.Caption1,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
