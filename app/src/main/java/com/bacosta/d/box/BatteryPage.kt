package com.bacosta.d.box

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class BatteryInfo(
    val level: Int,
    val temperatureC: Double,
    val voltageMv: Int,
    val status: String,
    val health: String,
    val charging: Boolean,
)

private data class PowerUse(val label: String, val uid: Int, val value: Double)

private data class WakeLock(val name: String)

private data class BatteryReport(
    val info: BatteryInfo,
    val uses: List<PowerUse>,
    val locks: List<WakeLock>,
)

/**
 * 电池与唤醒：读 `dumpsys battery`、`dumpsys batterystats` 的耗电估算，
 * 以及 `dumpsys power` 的唤醒锁列表。
 *
 * 全是只读分析，不做「冻结/限制」这类动作；冻结在应用管理里。
 */
@Composable
fun BatteryPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    var report by remember { mutableStateOf<BatteryReport?>(null) }
    var loading by remember { mutableStateOf(true) }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(reload) {
        loading = true
        report = withContext(Dispatchers.IO) { readBattery(context) }
        loading = false
    }

    PrismScaffold(
        title = "电池与唤醒",
        subtitle = when {
            loading -> "读取中…"
            else -> report?.info?.let { "${it.level}% · ${it.status}" } ?: "读取失败"
        },
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = { BoxRefreshButton { reload++ } },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = 40.dp,
            ),
        ) {
            if (loading) {
                item { BoxLoadingHint("读取电池与耗电统计…") }
            } else if (report != null) {
                item {
                    PrismSectionHeader("电池", first = true)
                }
                item {
                    PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            KeyValue("电量", "${report!!.info.level}%", Modifier.weight(1f))
                            KeyValue("温度", "%.1f ℃".format(report!!.info.temperatureC), Modifier.weight(1f))
                            KeyValue("电压", "${report!!.info.voltageMv} mV", Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(8.dp))
                        MetricLine("状态", report!!.info.status)
                        MetricLine("健康", report!!.info.health)
                        MetricLine("供电", if (report!!.info.charging) "正在充电" else "电池供电")
                    }
                }

                item {
                    PrismSectionHeader(
                        "耗电估算",
                        caption = "来自 batterystats，单位是估算的 mAh",
                    )
                }
                if (report!!.uses.isEmpty()) {
                    item {
                        BoxEmptyState(
                            title = "没有耗电数据",
                            message = "系统还没攒够统计，过一段时间再看",
                        )
                    }
                } else {
                    item {
                        PrismListGroup {
                            report!!.uses.forEachIndexed { index, use ->
                                PrismListRow(
                                    title = use.label,
                                    subtitle = "uid ${use.uid}",
                                    showDivider = index != report!!.uses.lastIndex,
                                    trailing = {
                                        Text(
                                            text = "%.1f".format(use.value),
                                            style = PrismType.FootnoteEmphasized,
                                            color = colors.onSurface,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }

                item {
                    PrismSectionHeader("唤醒锁", caption = "dumpsys power")
                }
                if (report!!.locks.isEmpty()) {
                    item {
                        BoxEmptyState(title = "当前没有唤醒锁", message = "没有应用持有 PARTIAL_WAKE_LOCK")
                    }
                } else {
                    item {
                        PrismListGroup {
                            report!!.locks.forEachIndexed { index, lock ->
                                PrismListRow(
                                    title = lock.name,
                                    showDivider = index != report!!.locks.lastIndex,
                                )
                            }
                        }
                    }
                }

                item {
                    PrismListFooter(
                        "数据来自系统 dumpsys，只读；不同 ROM 的统计口径不一样，" +
                            "耗电估算只能横向比较，不是精确电量。",
                    )
                    Spacer(Modifier.height(16.dp))
                }
            } else {
                item {
                    BoxEmptyState(
                        title = "读取失败",
                        message = "root 未授权，或者 dumpsys 被 SELinux 限制",
                    )
                }
            }
        }
    }
}

/** `u0a123` → 10123；纯数字原样返回。 */
private fun parseUid(raw: String): Int? {
    if (!raw.startsWith("u")) return raw.toIntOrNull()
    val match = Regex("^u(\\d+)a(\\d+)$").find(raw) ?: return null
    val user = match.groupValues[1].toIntOrNull() ?: return null
    val app = match.groupValues[2].toIntOrNull() ?: return null
    return user * 100_000 + 10_000 + app
}

private fun readBattery(context: Context): BatteryReport? {
    val batteryOut = Root.exec("dumpsys battery 2>/dev/null", 15_000)
    if (batteryOut.isBlank()) return null
    val values = HashMap<String, String>()
    batteryOut.lineSequence().forEach { line ->
        val parts = line.trim().split(':', limit = 2)
        if (parts.size == 2) values[parts[0].trim()] = parts[1].trim()
    }

    val level = values["level"]?.toIntOrNull() ?: 0
    val scale = values["scale"]?.toIntOrNull()?.takeIf { it > 0 } ?: 100
    val temperature = (values["temperature"]?.toIntOrNull() ?: 0) / 10.0
    val voltage = values["voltage"]?.toIntOrNull() ?: 0
    val statusCode = values["status"]?.toIntOrNull() ?: 1
    val healthCode = values["health"]?.toIntOrNull() ?: 1
    val ac = values["AC powered"] == "true"
    val usb = values["USB powered"] == "true"
    val wireless = values["Wireless powered"] == "true"

    val status = when (statusCode) {
        2 -> "充电中"
        3 -> "放电中"
        4 -> "未充电"
        5 -> "已充满"
        else -> "未知"
    }
    val health = when (healthCode) {
        2 -> "良好"
        3 -> "过热"
        4 -> "已损坏"
        5 -> "过压"
        6 -> "故障"
        7 -> "过冷"
        else -> "未知"
    }
    val charging = ac || usb || wireless || statusCode == 2 || statusCode == 5

    val pm = context.packageManager
    val labelOfUid = { uid: Int ->
        runCatching {
            pm.getPackagesForUid(uid)?.firstOrNull()
                ?.let { pkg -> pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }
        }.getOrNull() ?: "uid $uid"
    }

    val statsOut = Root.exec(
        "dumpsys batterystats 2>/dev/null | sed -n '/Estimated power use/,/^$/p' | head -80",
        30_000,
    )
    val uses = ArrayList<PowerUse>()
    statsOut.lineSequence().forEach { line ->
        val match = Regex("^\\s*Uid\\s+(\\S+):\\s*([\\d.]+)").find(line) ?: return@forEach
        val uid = parseUid(match.groupValues[1]) ?: return@forEach
        val value = match.groupValues[2].toDoubleOrNull() ?: return@forEach
        uses.add(PowerUse(label = labelOfUid(uid), uid = uid, value = value))
    }

    val locksOut = Root.exec(
        "dumpsys power 2>/dev/null | sed -n '/Wake Locks:/,/^$/p' | head -40",
        15_000,
    )
    val locks = locksOut.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("Wake Locks") }
        .map { WakeLock(it) }
        .toList()

    return BatteryReport(
        info = BatteryInfo(level, temperature, voltage, status, health, charging),
        uses = uses.distinctBy { it.uid }.sortedByDescending { it.value }.take(20),
        locks = locks,
    )
}
