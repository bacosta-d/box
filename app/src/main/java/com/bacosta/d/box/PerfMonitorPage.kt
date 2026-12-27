package com.bacosta.d.box

import android.content.Context
import android.os.BatteryManager
import android.os.Process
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxShell
import io.github.prism.ui.LocalPrismColors
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.basic.Text
import io.github.prism.ui.PrismBarButton
import androidx.compose.foundation.layout.size
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismMeter
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * 性能监控：每秒采一次 CPU 频率 / 温度、内存占用、电池与进程数。
 *
 * 数据来源：cpufreq sysfs、/proc/stat、/proc/meminfo、battery sysfs。
 * 普通应用可读的部分直接读，读不到的走一次 root 批量读取。
 */
private data class PerfSnapshot(
    val cpuFreqs: List<Int>,
    val cpuTempC: Float?,
    val batteryTempC: Float?,
    val memTotalMb: Long,
    val memUsedMb: Long,
    val batteryPercent: Int,
    val charging: Boolean,
    val processCount: Int,
    val uptimeSec: Long,
)

@Composable
fun PerfMonitorPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current

    var snapshot by remember { mutableStateOf<PerfSnapshot?>(null) }
    var history by remember { mutableStateOf<List<Float>>(emptyList()) }
    var running by remember { mutableStateOf(true) }
    var note by remember { mutableStateOf("") }

    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        while (isActive) {
            val next = withContext(Dispatchers.IO) { readPerf(context) }
            snapshot = next
            // 记录最近 30 秒的 CPU 平均负载（相对最高频）
            val load = if (next.cpuFreqs.isEmpty()) 0f else {
                val max = next.cpuFreqs.maxOrNull()?.takeIf { it > 0 } ?: 1
                next.cpuFreqs.average().toFloat() / max
            }
            history = (history + load).takeLast(30)
            note = ""
            delay(1000)
        }
    }

    PrismScaffold(
        title = "性能监控",
        subtitle = if (running) "每秒刷新" else "已暂停",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            PrismBarButton(onClick = { running = !running }) {
                MochiLucideIcon(
                    name = if (running) "circle-pause" else "circle-play",
                    contentDescription = if (running) "暂停" else "继续",
                    tint = colors.onSurface,
                    size = 22.dp,
                    modifier = Modifier.size(22.dp),
                )
            }
        },
    ) { padding ->
        val snap = snapshot
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = 40.dp,
            ),
        ) {
            item { PrismSectionHeader("实时", caption = "CPU / 内存 / 电池", first = true) }
            item {
                if (snap == null) {
                    BoxLoadingHint("正在采集第一组数据…")
                } else {
                    PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column {
                                Text(
                                    text = "CPU 平均负载",
                                    style = PrismType.Headline,
                                    color = colors.onSurface,
                                )
                                Text(
                                    text = if (snap.cpuFreqs.isEmpty()) "读不到频率"
                                    else snap.cpuFreqs.joinToString(" · ") { "${it / 1000} MHz" },
                                    style = PrismType.Caption2,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = "${(history.lastOrNull() ?: 0f).let { (it * 100).toInt() }}%",
                                style = PrismType.Title2,
                                color = colors.primary,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        PrismMeter(
                            fraction = history.lastOrNull() ?: 0f,
                            height = 8.dp,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "CPU 温度：${snap.cpuTempC?.let { String.format(Locale.US, "%.1f°C", it) } ?: "读不到"}",
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
            if (snap != null) {
                item {
                    PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        val usedPct = if (snap.memTotalMb > 0) snap.memUsedMb.toFloat() / snap.memTotalMb else 0f
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("内存占用", style = PrismType.Headline, color = colors.onSurface)
                            Text(
                                text = "${snap.memUsedMb} / ${snap.memTotalMb} MB",
                                style = PrismType.Footnote,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        PrismMeter(fraction = usedPct, height = 8.dp)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "可用 ${snap.memTotalMb - snap.memUsedMb} MB",
                            style = PrismType.Caption2,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                item {
                    PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("电池", style = PrismType.Headline, color = colors.onSurface)
                            Text(
                                text = "${snap.batteryPercent}% ${if (snap.charging) "充电中" else ""}",
                                style = PrismType.Footnote,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        PrismMeter(fraction = snap.batteryPercent / 100f, height = 8.dp)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "温度：${snap.batteryTempC?.let { String.format(Locale.US, "%.1f°C", it) } ?: "读不到"}",
                            style = PrismType.Caption2,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                item {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        StatCard("进程数", snap.processCount.toString(), Modifier.weight(1f))
                        StatCard("运行时长", formatUptime(snap.uptimeSec), Modifier.weight(1f))
                    }
                }
                item {
                    PrismSectionHeader("近 30 秒负载")
                }
                item {
                    PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        LoadChart(history)
                    }
                }
            }
            item {
                PrismListFooter(
                    "频率、温度、进程数读不到时说明系统节点受限（普通应用看不到），" +
                        "多数情况下需要 root；页面本身只读，不改任何设置。",
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    val colors = LocalPrismColors.current
    PrismCard(modifier = modifier, padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
        Text(label, style = PrismType.Caption2, color = colors.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Text(value, style = PrismType.Title3, color = colors.onSurface)
    }
}

/** 简单的柱状图：近 30 秒负载，越高越靠上。 */
@Composable
private fun LoadChart(values: List<Float>) {
    val colors = LocalPrismColors.current
    val padded = values + List((30 - values.size).coerceAtLeast(0)) { 0f }
    Row(
        Modifier
            .fillMaxWidth()
            .height(72.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        padded.forEach { value ->
            Box(
                Modifier
                    .weight(1f)
                    .height((72 * value.coerceIn(0f, 1f)).coerceAtLeast(2f).dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (value > 0.8f) colors.error else colors.primary),
            )
        }
    }
}

private fun readPerf(context: Context): PerfSnapshot {
    val freqs = readFreqs()
    val cpuTemp = readCpuTemp()
    val mem = readMem()
    val battery = readBattery(context)
    val procs = readProcessCount()
    val uptime = runCatching {
        File("/proc/uptime").readText().trim().substringBefore(' ').toDoubleOrNull()?.toLong() ?: 0L
    }.getOrDefault(0L)
    return PerfSnapshot(
        cpuFreqs = freqs,
        cpuTempC = cpuTemp,
        batteryTempC = battery.third,
        memTotalMb = mem.first,
        memUsedMb = mem.second,
        batteryPercent = battery.first,
        charging = battery.second,
        processCount = procs,
        uptimeSec = uptime,
    )
}

private fun readFreqs(): List<Int> {
    val dirs = File("/sys/devices/system/cpu").listFiles { f -> f.name.matches(Regex("cpu[0-9]+")) }
        ?.sortedBy { it.name.removePrefix("cpu").toIntOrNull() ?: 0 }
        .orEmpty()
    val fromSys = dirs.mapNotNull { dir ->
        runCatching {
            File("${dir.absolutePath}/cpufreq/scaling_cur_freq").readText().trim().toIntOrNull()?.let { it / 1000 }
        }.getOrNull()
    }
    if (fromSys.isNotEmpty()) return fromSys
    // 普通应用读不到时走 root 批量读
    val script = dirs.joinToString("; ") { dir ->
        "echo -n \"${dir.name}=\$(cat ${dir.absolutePath}/cpufreq/scaling_cur_freq 2>/dev/null)\"; "
    }
    val out = runCatching { BoxShell.exec(script, 4_000).output }.getOrDefault("")
    return out.lineSequence().flatMap { it.split(' ') }
        .mapNotNull { it.substringAfter('=', "").trim().toIntOrNull()?.let { khz -> khz / 1000 } }
        .toList()
}

private fun readCpuTemp(): Float? {
    val zones = File("/sys/class/thermal").listFiles { f -> f.name.startsWith("thermal_zone") }.orEmpty()
    for (zone in zones) {
        val type = runCatching { File(zone, "type").readText().trim().lowercase() }.getOrDefault("")
        if (!type.contains("cpu") && !type.contains("soc") && !type.contains("core")) continue
        val raw = runCatching { File(zone, "temp").readText().trim().toFloatOrNull() }.getOrNull() ?: continue
        return if (raw > 1000f) raw / 1000f else raw
    }
    return null
}

private fun readMem(): Pair<Long, Long> {
    val lines = runCatching { File("/proc/meminfo").readLines() }.getOrDefault(emptyList())
    var totalKb = 0L
    var availKb = 0L
    lines.forEach { line ->
        when {
            line.startsWith("MemTotal:") -> totalKb = line.filter { it.isDigit() }.toLongOrNull() ?: 0L
            line.startsWith("MemAvailable:") -> availKb = line.filter { it.isDigit() }.toLongOrNull() ?: 0L
        }
    }
    if (totalKb <= 0L) return 0L to 0L
    val used = (totalKb - availKb).coerceAtLeast(0L)
    return totalKb / 1024 to used / 1024
}

private fun readBattery(context: Context): Triple<Int, Boolean, Float?> {
    val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
    val percent = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
    val intent = context.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
    val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val temp = (intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
    val plugged = (intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    return Triple(percent.takeIf { it in 0..100 } ?: level.coerceAtLeast(0), plugged, temp.takeIf { it > 0f })
}

private fun readProcessCount(): Int = runCatching {
    File("/proc").listFiles { f -> f.name.all { it.isDigit() } }?.size ?: 0
}.getOrDefault(0)

private fun formatUptime(sec: Long): String {
    val h = sec / 3600
    val m = (sec % 3600) / 60
    return if (h > 0) "${h}时${m}分" else "${m}分"
}
