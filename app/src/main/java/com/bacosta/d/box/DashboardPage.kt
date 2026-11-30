package com.bacosta.d.box

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismType
import io.github.prism.ui.tabular
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DashboardPage() {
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
                        Box(
                            Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(colors.primary)
                                .clickable { refresh() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.Refresh,
                                contentDescription = "刷新",
                                tint = colors.onPrimary,
                                modifier = Modifier.size(26.dp),
                            )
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
                    title = "运行环境",
                    icon = { Glyph(Icons.Rounded.Security, colors.onSurfaceVariant) },
                    modifier = Modifier.padding(horizontal = 16.dp),
                    padding = PaddingValues(18.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = when {
                                d == null -> "正在检测 su…"
                                d.rooted -> "su 可用：工具箱里的操作以 uid=0 执行"
                                else -> "未获得 root：在 KernelSU / Magisk 里允许本应用"
                            },
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(10.dp))
                        StatusPill(
                            text = when {
                                d == null -> "检测中"
                                d.rooted -> "已授权"
                                else -> "未授权"
                            },
                            tint = when {
                                d == null -> colors.onSurfaceVariant
                                d.rooted -> colors.success
                                else -> colors.error
                            },
                        )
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
                        val memUsed = (d?.totalMem ?: 0L) - (d?.availMem ?: 0L)
                        StatBlock(
                            title = "内存",
                            value = d?.let { it.totalMem.formatBytes() } ?: "—",
                            caption = d?.let { "可用 ${it.availMem.formatBytes()}" } ?: "",
                            fraction = d?.let {
                                if (it.totalMem > 0) memUsed.toFloat() / it.totalMem else 0f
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
                            MetricLine("状态", if (d?.charging == true) "充电中" else "未充电")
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

@Composable
private fun Glyph(icon: ImageVector, tint: Color) {
    Icon(
        imageVector = icon,
        contentDescription = null,
        tint = tint,
        modifier = Modifier.size(20.dp),
    )
}
