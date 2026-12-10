package com.bacosta.d.box

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.style.TextOverflow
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
    var segment by remember { mutableIntStateOf(0) }
    var powerSheet by remember { mutableStateOf(false) }
    var powerAsk by remember { mutableStateOf<PowerAction?>(null) }
    var powerNotice by remember { mutableStateOf<Pair<String, String>?>(null) }
    var cpuFreqs by remember { mutableStateOf<List<CpuCoreFreq>>(emptyList()) }
    var mem by remember { mutableStateOf<MemSnapshot?>(null) }
    var battery by remember { mutableStateOf<ChargePower.Reading?>(null) }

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
    val showStorage = DashboardWidget.STORAGE in visibleWidgets
    // 充电功率同时被「性能与电源」和「网络与构建」用到：任一张可见就需要采样。
    val showPower = DashboardWidget.POWER in visibleWidgets || DashboardWidget.NETWORK in visibleWidgets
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

    LaunchedEffect(lifecycleOwner, sampling, showStorage) {
        if (!sampling || !showStorage) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                mem = withContext(Dispatchers.IO) { DeviceInfo.memoryOnly(context) }
                delay(5000)
            }
        }
    }

    LaunchedEffect(lifecycleOwner, sampling, showPower) {
        if (!sampling || !showPower) return@LaunchedEffect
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
                Icon(
                    if (editing) Icons.Rounded.Check else Icons.Rounded.DashboardCustomize,
                    contentDescription = if (editing) "完成" else "管理卡片",
                    tint = colors.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
            PrismBarButton(onClick = { powerSheet = true }) {
                Icon(
                    Icons.Rounded.PowerSettingsNew,
                    contentDescription = "高级重启",
                    tint = colors.onSurface,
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
                    if (index != 0) Spacer(Modifier.height(14.dp))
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
                                error = error,
                                busy = busy,
                                onRefresh = { refresh() },
                            )
                            DashboardWidget.CPU -> CpuCard(device = d, cores = cpuFreqs)
                            DashboardWidget.STORAGE -> StorageCard(device = d, memory = mem)
                            DashboardWidget.POWER -> PowerCard(
                                device = d,
                                live = battery,
                                segment = segment,
                                onSegment = { segment = it },
                            )
                            DashboardWidget.NETWORK -> NetworkCard(device = d)
                            DashboardWidget.PARSE -> ParseCard(
                                onOpenDownloads = onOpenDownloads,
                                active = isCurrent,
                            )
                            DashboardWidget.FAVORITES -> FavoritesCard(
                                tools = tools.filter { it.title in favorites },
                                onOpenTools = { onOpenTool(null) },
                                onOpenTool = { onOpenTool(it.title) },
                            )
                            DashboardWidget.BING -> BingCard(
                                active = isCurrent,
                                onOpenGallery = onOpenWallpaperGallery,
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
            item(key = "bottom-space") { Spacer(Modifier.height(32.dp)) }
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
 * 电池状态文案：
 * 充电时显示充电功率（如「充电中 9.7 W」），读不到功率就退回「充电中」；
 * 未充电时显示「未充电」。
 *
 * 优先用每秒刷新的实时读数，没有时退回手动刷新拿到的快照。
 */
private fun batteryStateText(live: ChargePower.Reading?, d: DeviceSnapshot?): String {
    val charging = live?.charging ?: d?.charging ?: return "—"
    if (!charging) return "未充电"
    val w = live?.displayWatts ?: d?.chargeWatts
    return if (w != null) String.format(java.util.Locale.US, "充电中 %.1f W", w) else "充电中"
}

@Composable
private fun Glyph(icon: ImageVector, tint: Color) {
    Icon(
        imageVector = icon,
        contentDescription = null,
        tint = tint,
        modifier = Modifier.size(20.dp),
    )
}

/** 状态卡：机型、系统、Root 状态 + 刷新按钮。不可移除。 */
@Composable
private fun StatusCard(
    device: DeviceSnapshot?,
    error: String?,
    busy: Boolean,
    onRefresh: () -> Unit,
) {
    val colors = LocalPrismColors.current
    PrismCard(
        modifier = Modifier.padding(horizontal = 16.dp),
        padding = PaddingValues(22.dp),
        radius = PrismCorners.dashboardCard,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Glyph(Icons.Rounded.Devices, colors.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            Text("状态", style = PrismType.Headline, color = colors.onSurface)
            Spacer(Modifier.width(10.dp))
            if (error != null) {
                // 刷新失败：pill 说清楚失败了，机型那行仍显示上次读到的值，
                // 不至于让整张卡片空掉。
                StatusPill("读取失败", colors.error)
            } else if (device != null) {
                StatusPill(
                    text = if (device.rooted) "Root 已授权" else "无 Root",
                    tint = if (device.rooted) colors.success else colors.error,
                )
            } else {
                StatusPill("读取中", colors.onSurfaceVariant)
            }
            Spacer(Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = device?.let { displayModel(it.marketName) } ?: (error ?: "—"),
                    style = PrismType.Title1,
                    // 没有旧数据可显示、且这次读失败了：把错误染成 error 色，
                    // 别和正常机型名长得一样。
                    color = if (device == null && error != null) colors.error else colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = when {
                        error != null -> if (device != null) {
                            "读取失败，显示的是上次的结果 · 点右侧按钮重试"
                        } else {
                            "读取系统信息失败，点右侧按钮重试"
                        }
                        device != null -> systemLine(device)
                        busy -> "正在读取系统信息"
                        else -> "—"
                    },
                    style = PrismType.Footnote,
                    color = if (error != null) colors.error else colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(12.dp))
            PrismPressSurface(
                shape = CircleShape,
                modifier = Modifier.size(56.dp),
                fill = colors.primary,
                delay = false,
                pressScale = 0.94f,
                onClick = onRefresh,
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Rounded.Refresh,
                        contentDescription = "刷新",
                        tint = colors.onPrimary,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            KeyValue(
                label = "运行时长",
                value = device?.uptimeMs?.formatUptime() ?: "—",
                modifier = Modifier.weight(1f),
            )
            KeyValue(
                label = "活跃槽",
                value = device?.slot ?: "—",
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** 实时负载卡：各核心频率 + 频谱。 */
@Composable
private fun CpuCard(device: DeviceSnapshot?, cores: List<CpuCoreFreq>) {
    val colors = LocalPrismColors.current
    DashboardCard(
        title = "实时负载",
        icon = { Glyph(Icons.AutoMirrored.Rounded.TrendingUp, colors.onSurfaceVariant) },
        modifier = Modifier.padding(horizontal = 16.dp),
        padding = PaddingValues(18.dp),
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

/** 内存与存储卡。 */
@Composable
private fun StorageCard(device: DeviceSnapshot?, memory: MemSnapshot?) {
    DashboardCard(
        title = "内存与存储",
        icon = { Glyph(Icons.Rounded.Storage, LocalPrismColors.current.onSurfaceVariant) },
        modifier = Modifier.padding(horizontal = 16.dp),
        padding = PaddingValues(20.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val memUsed = (memory?.total ?: 0L) - (memory?.avail ?: 0L)
            StatBlock(
                title = "内存",
                value = memory?.let { it.total.formatBytes() } ?: "—",
                caption = memory?.let { "可用 ${it.avail.formatBytes()}" } ?: "",
                fraction = memory?.let { if (it.total > 0) memUsed.toFloat() / it.total else 0f } ?: 0f,
                modifier = Modifier.weight(1f),
            )
            val storageUsed = (device?.totalStorage ?: 0L) - (device?.freeStorage ?: 0L)
            StatBlock(
                title = "存储",
                value = device?.let { it.totalStorage.formatBytes() } ?: "—",
                caption = device?.let { "可用 ${it.freeStorage.formatBytes()}" } ?: "",
                fraction = device?.let {
                    if (it.totalStorage > 0) storageUsed.toFloat() / it.totalStorage else 0f
                } ?: 0f,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** 性能与电源卡：处理器 / 电池 / 网络三段。 */
@Composable
private fun PowerCard(
    device: DeviceSnapshot?,
    live: ChargePower.Reading?,
    segment: Int,
    onSegment: (Int) -> Unit,
) {
    DashboardCard(
        title = "性能与电源",
        icon = { Glyph(Icons.Rounded.Speed, LocalPrismColors.current.onSurfaceVariant) },
        modifier = Modifier.padding(horizontal = 16.dp),
        padding = PaddingValues(20.dp),
    ) {
        PrismSegmentedControl(
            options = listOf("处理器", "电池", "网络"),
            selected = segment,
            onSelect = onSegment,
            height = 38.dp,
        )
        Spacer(Modifier.height(8.dp))
        when (segment) {
            0 -> {
                MetricLine("处理器", device?.soc ?: "—")
                MetricLine("核心数", device?.let { "${it.cores} 核" } ?: "—")
                MetricLine("架构", device?.abi ?: "—")
                MetricLine("硬件代号", device?.hardware ?: "—")
            }
            1 -> {
                MetricLine("电量", device?.let { "${it.batteryPercent}%" } ?: "—")
                MetricLine(
                    "温度",
                    device?.let { String.format(java.util.Locale.US, "%.1f ℃", it.batteryTemp) } ?: "—",
                )
                MetricLine("健康", device?.batteryHealth ?: "—")
                MetricLine("状态", batteryStateText(live, device))
            }
            else -> {
                MetricLine("连接方式", device?.networkType ?: "—")
                MetricLine("内网 IP", device?.localIp ?: "—")
                MetricLine("构建编号", device?.buildId ?: "—")
                MetricLine("构建类型", device?.buildType ?: "—")
            }
        }
    }
}

/** 网络与构建卡：单独放网络和构建信息，不用切段。 */
@Composable
private fun NetworkCard(device: DeviceSnapshot?) {
    DashboardCard(
        title = "网络与构建",
        icon = { Glyph(Icons.Rounded.Wifi, LocalPrismColors.current.onSurfaceVariant) },
        modifier = Modifier.padding(horizontal = 16.dp),
        padding = PaddingValues(20.dp),
    ) {
        MetricLine("连接方式", device?.networkType ?: "—")
        MetricLine("内网 IP", device?.localIp ?: "—")
        MetricLine("构建编号", device?.buildId ?: "—")
        MetricLine("构建类型", device?.buildType ?: "—")
        MetricLine("安全补丁", device?.securityPatch ?: "—")
    }
}

/**
 * CPU 频谱：一排连续的小方格柱，按当前频率点亮；下方是渐隐倒影。
 * 总柱数以 24 为基准按核心数平分，每个核心分到相同数量的连续柱子（如 8 核每核 3 根）。
 * 频谱上方显示每个核心的实时频率（带 MHz 单位），下方显示核心名称。不绘制背景，沿用卡片原有背景色。
 */
@Composable
private fun CpuSpectrum(cores: List<CpuCoreFreq>, modifier: Modifier = Modifier) {
    val colors = LocalPrismColors.current
    val topMhz = cores.maxOfOrNull { it.maxMhz } ?: 0
    val fractions = cores.map { core ->
        if (topMhz > 0) (core.mhz.toFloat() / topMhz).coerceIn(0.08f, 1f) else 0.08f
    }
    val coreCount = cores.size.coerceAtLeast(1)
    // 24 根柱子平分给各核心，每核心柱数相同；核心数超过 24 时至少分到 1 根。
    val barsPerCore = (24 / coreCount).coerceAtLeast(1)
    val totalBars = barsPerCore * coreCount
    val lit = colors.primary
    val dim = colors.primary.copy(alpha = 0.12f)

    Column(modifier) {
        // 上方：每个核心的实时频率（带 MHz 单位），与下方柱子分组对齐
        Row(Modifier.fillMaxWidth()) {
            cores.forEach { core ->
                Column(
                    modifier = Modifier.weight(barsPerCore.toFloat()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "${core.mhz} MHz",
                        style = PrismType.Caption2.tabular(),
                        color = colors.onSurface,
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Canvas(Modifier.fillMaxWidth().height(118.dp)) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            val midY = h / 2f
            val rows = 13
            val cellGap = 2.dp.toPx()
            val cellH = (midY - cellGap * (rows + 1)) / rows
            val barW = w / totalBars                    // 柱子平分总宽、紧密连续
            val cellW = (barW - 0.5.dp.toPx()).coerceAtLeast(1f)

            for (i in 0 until totalBars) {
                val frac = fractions[i / barsPerCore]   // 同一个核心的柱子共用频率
                val litRows = (frac * rows).toInt().coerceIn(1, rows)
                val x = i * barW + (barW - cellW) / 2f
                // 上半：方格自中线向上堆叠，未点亮的画暗格形成轮廓
                for (r in 0 until rows) {
                    val top = midY - cellGap - (r + 1) * cellH - r * cellGap
                    drawRect(
                        if (r < litRows) lit else dim,
                        topLeft = Offset(x, top),
                        size = Size(cellW, cellH),
                    )
                }
                // 下半：完整镜像倒影，高度与上半一致，颜色越往下越淡
                for (r in 0 until rows) {
                    val top = midY + cellGap + r * (cellH + cellGap)
                    val base = if (r < litRows) lit else dim
                    val fade = (0.42f * (1f - r.toFloat() / rows)).coerceIn(0.05f, 0.42f)
                    drawRect(
                        base.copy(alpha = base.alpha * fade),
                        topLeft = Offset(x, top),
                        size = Size(cellW, cellH),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth()) {
            cores.forEach { core ->
                Column(
                    modifier = Modifier.weight(barsPerCore.toFloat()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "C${core.index}",
                        style = PrismType.Caption2,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
