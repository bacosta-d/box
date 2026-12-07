package com.bacosta.d.box

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Devices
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
 */
@Composable
fun DashboardPage(isCurrent: Boolean = true) {
    val context = LocalContext.current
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
    // 只有界面真的在眼前才跑：Activity RESUMED 且当前停在首页。仅靠生命周期不够，
    // 后台虚拟屏 / 分屏里 Activity 仍是 RESUMED，所以用 isCurrent 把「切到别的 tab」也算不可见。
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner, isCurrent) {
        if (!isCurrent) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // CPU：1 秒；CpuCoreFreq 是 data class，值没变时赋值不会触发重组
            launch {
                while (true) {
                    cpuFreqs = withContext(Dispatchers.IO) { CpuLoad.read(coreCount) }
                    delay(1000)
                }
            }
            // 内存：5 秒
            launch {
                while (true) {
                    mem = withContext(Dispatchers.IO) { DeviceInfo.memoryOnly(context) }
                    delay(5000)
                }
            }
            // 充电功率：只有在充电时才每 3 秒读一次；未充电清空读数，不产生 root exec
            launch {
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
    }

    fun refresh() {
        scope.launch {
            busy = true
            error = null
            runCatching { withContext(Dispatchers.IO) { DeviceInfo.load(context) } }
                .onSuccess { snapshot = it }
                .onFailure { error = it.message ?: it.toString() }
            busy = false
        }
    }

    LaunchedEffect(Unit) { refresh() }

    val d = snapshot

    PrismScaffold(
        title = "本机",
        subtitle = if (busy) "读取中…" else "设备与系统",
        actions = {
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
            contentPadding = withDockBottom(padding),
        ) {
            item {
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
                        if (d != null) {
                            StatusPill(
                                text = if (d.rooted) "Root 已授权" else "无 Root",
                                tint = if (d.rooted) colors.success else colors.error,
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
                                text = d?.let { displayModel(it.marketName) } ?: (error ?: "—"),
                                style = PrismType.Title1,
                                color = colors.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = d?.let { systemLine(it) } ?: "正在读取系统信息",
                                style = PrismType.Footnote,
                                color = colors.onSurfaceVariant,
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
                            onClick = { refresh() },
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
                            value = d?.uptimeMs?.formatUptime() ?: "—",
                            modifier = Modifier.weight(1f),
                        )
                        KeyValue(
                            label = "活跃槽",
                            value = d?.slot ?: "—",
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            item {
                Spacer(Modifier.height(14.dp))
                DashboardCard(
                    title = "实时负载",
                    icon = { Glyph(Icons.AutoMirrored.Rounded.TrendingUp, colors.onSurfaceVariant) },
                    modifier = Modifier.padding(horizontal = 16.dp),
                    padding = PaddingValues(18.dp),
                ) {
                    if (cpuFreqs.isEmpty()) {
                        Text(
                            text = when {
                                d == null -> "正在读取 CPU 频率…"
                                d.rooted -> "未读取到 CPU 频率数据"
                                else -> "读取 CPU 频率需要 root，请在 KernelSU / Magisk 里授权本应用"
                            },
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                        )
                    } else {
                        CpuSpectrum(cores = cpuFreqs, modifier = Modifier.fillMaxWidth())
                    }
                }
            }

            item {
                Spacer(Modifier.height(14.dp))
                DashboardCard(
                    title = "内存与存储",
                    icon = { Glyph(Icons.Rounded.Storage, colors.onSurfaceVariant) },
                    modifier = Modifier.padding(horizontal = 16.dp),
                    padding = PaddingValues(20.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val memUsed = (mem?.total ?: 0L) - (mem?.avail ?: 0L)
                        StatBlock(
                            title = "内存",
                            value = mem?.let { it.total.formatBytes() } ?: "—",
                            caption = mem?.let { "可用 ${it.avail.formatBytes()}" } ?: "",
                            fraction = mem?.let {
                                if (it.total > 0) memUsed.toFloat() / it.total else 0f
                            } ?: 0f,
                            modifier = Modifier.weight(1f),
                        )
                        val storageUsed = (d?.totalStorage ?: 0L) - (d?.freeStorage ?: 0L)
                        StatBlock(
                            title = "存储",
                            value = d?.let { it.totalStorage.formatBytes() } ?: "—",
                            caption = d?.let { "可用 ${it.freeStorage.formatBytes()}" } ?: "",
                            fraction = d?.let {
                                if (it.totalStorage > 0) storageUsed.toFloat() / it.totalStorage else 0f
                            } ?: 0f,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            item {
                Spacer(Modifier.height(14.dp))
                DashboardCard(
                    title = "性能与电源",
                    icon = { Glyph(Icons.Rounded.Speed, colors.onSurfaceVariant) },
                    modifier = Modifier.padding(horizontal = 16.dp),
                    padding = PaddingValues(20.dp),
                ) {
                    PrismSegmentedControl(
                        options = listOf("处理器", "电池", "网络"),
                        selected = segment,
                        onSelect = { segment = it },
                        height = 38.dp,
                    )
                    Spacer(Modifier.height(8.dp))
                    when (segment) {
                        0 -> {
                            MetricLine("处理器", d?.soc ?: "—")
                            MetricLine("核心数", d?.let { "${it.cores} 核" } ?: "—")
                            MetricLine("架构", d?.abi ?: "—")
                            MetricLine("硬件代号", d?.hardware ?: "—")
                        }
                        1 -> {
                            MetricLine("电量", d?.let { "${it.batteryPercent}%" } ?: "—")
                            MetricLine(
                                "温度",
                                d?.let { String.format(java.util.Locale.US, "%.1f ℃", it.batteryTemp) } ?: "—",
                            )
                            MetricLine("健康", d?.batteryHealth ?: "—")
                            MetricLine("状态", batteryStateText(battery, d))
                        }
                        else -> {
                            MetricLine("连接方式", d?.networkType ?: "—")
                            MetricLine("内网 IP", d?.localIp ?: "—")
                            MetricLine("构建编号", d?.buildId ?: "—")
                            MetricLine("构建类型", d?.buildType ?: "—")
                        }
                    }
                }
                Spacer(Modifier.height(32.dp))
            }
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
