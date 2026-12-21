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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material3.Icon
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismMeter
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import io.github.prism.ui.PrismValueRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.max

private fun fmtTemp(v: Float?): String =
    if (v == null) "—" else String.format(Locale.US, "%.1f ℃", v)

private fun fmtVoltage(v: Double?): String =
    if (v == null) "—" else String.format(Locale.US, "%.2f V", v)

private fun fmtCurrent(v: Double?): String =
    if (v == null) "—" else String.format(Locale.US, "%d mA", (v * 1000).toInt())

private fun fmtPower(v: Double?): String =
    if (v == null) "—" else String.format(Locale.US, "%.1f W", v)

private fun fmtMah(v: Long?): String = if (v == null) "—" else "$v mAh"

/** 电池健康工具页：概览 + 容量 / 循环 / 实时读数，自动每秒刷新。 */
@Composable
fun BatteryPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    var info by remember { mutableStateOf<BatteryInfoReader.Info?>(null) }
    var root by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    var curve by remember { mutableStateOf<List<BatteryCurve.Sample>>(emptyList()) }

    LaunchedEffect(Unit) {
        root = withContext(Dispatchers.IO) {
            runCatching { com.bacosta.d.box.core.BoxShell.checkRoot(4_000).isRoot }.getOrDefault(false)
        }
    }
    LaunchedEffect(Unit) {
        curve = withContext(Dispatchers.IO) { BatteryCurve.load(context) }
    }
    LaunchedEffect(tick) {
        while (true) {
            val snapshot = withContext(Dispatchers.IO) {
                val reading = runCatching { BatteryInfoReader.read(context) }.getOrNull()
                val added = reading != null &&
                    runCatching { BatteryCurve.record(context, reading) }.getOrDefault(false)
                Triple(reading, added, if (added) BatteryCurve.load(context) else null)
            }
            info = snapshot.first
            snapshot.third?.let { curve = it }
            delay(3000)
        }
    }

    PrismScaffold(
        title = "电池健康",
        subtitle = "电量、温度与充电曲线",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = { BoxRefreshButton { tick++ } },
    ) { padding ->
        val d = info
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 96.dp,
            ),
        ) {
            item {
                PrismCard(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    padding = PaddingValues(18.dp),
                ) {
                    Text(
                        text = if (d == null) "读取中…" else "${d.percent}%",
                        style = PrismType.LargeTitle,
                        color = colors.onSurface,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = when {
                            d == null -> "正在读取电池信息"
                            d.charging && d.timeToFullMin != null ->
                                "${d.statusText} · 预计 ${BatteryInfoReader.formatMinutes(d.timeToFullMin)} 充满"
                            !d.charging && d.timeToEmptyMin != null ->
                                "${d.statusText} · 预计可用 ${BatteryInfoReader.formatMinutes(d.timeToEmptyMin)}"
                            else -> d.statusText
                        },
                        style = PrismType.Footnote,
                        color = if (d?.charging == true) colors.primary else colors.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    PrismMeter(fraction = (d?.percent ?: 0) / 100f, height = 10.dp)
                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        KeyValue("温度", fmtTemp(d?.tempC))
                        KeyValue("功率", fmtPower(d?.powerW))
                        KeyValue("电压", fmtVoltage(d?.voltageV))
                    }
                }
            }
            item {
                ChargingCurveCard(
                    samples = curve,
                    onClear = {
                        BatteryCurve.clear(context)
                        curve = emptyList()
                        toast(context, "已清空充电曲线")
                    },
                )
            }
            item {
                PrismSectionHeader("状态", first = true)
                PrismListGroup {
                    PrismValueRow("充电状态", d?.statusText ?: "—", showDivider = true)
                    PrismValueRow("健康状态", d?.healthText ?: "—", showDivider = true)
                    PrismValueRow("健康度估算", d?.healthPercent?.let { "$it%" } ?: "—", showDivider = true)
                    PrismValueRow("电池技术", d?.technology?.ifBlank { "—" } ?: "—")
                }
                PrismListFooter("健康度按满充容量 / 设计容量估算；循环次数优先采用厂商电量计的累计计数，部分机型不提供时显示「—」。")
            }
            item {
                PrismSectionHeader("容量与循环")
                PrismListGroup {
                    PrismValueRow("设计容量", fmtMah(d?.designMah), showDivider = true)
                    PrismValueRow("当前满充容量", fmtMah(d?.fullMah), showDivider = true)
                    PrismValueRow("当前电量计", fmtMah(d?.chargeCounterMah), showDivider = true)
                    PrismValueRow("循环次数", d?.cycleCount?.toString() ?: "—")
                }
            }
            item {
                PrismSectionHeader("实时读数")
                PrismListGroup {
                    PrismValueRow("电流", fmtCurrent(d?.currentA), showDivider = true)
                    PrismValueRow("电压", fmtVoltage(d?.voltageV), showDivider = true)
                    PrismValueRow("温度", fmtTemp(d?.tempC), showDivider = true)
                    PrismValueRow("充电功率", fmtPower(d?.powerW), showDivider = true)
                    PrismValueRow("预计充满", d?.timeToFullMin?.let { BatteryInfoReader.formatMinutes(it) } ?: "—")
                }
                if (!root) {
                    PrismListFooter("未检测到 root；部分机型节点不可读时可能显示不全。")
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

/** 面板页电池卡：渐变底色 + 环形电量，显示健康度 / 循环 / 温度 / 功率 / 预计时间。 */
@Composable
fun BatteryDashboardCard(
    active: Boolean,
    onOpenBattery: () -> Unit,
) {
    val context = LocalContext.current
    var info by remember { mutableStateOf<BatteryInfoReader.Info?>(null) }

    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        while (true) {
            info = withContext(Dispatchers.IO) {
                val reading = runCatching { BatteryInfoReader.read(context) }.getOrNull()
                if (reading != null) {
                    runCatching { BatteryCurve.record(context, reading) }
                }
                reading
            }
            delay(5000)
        }
    }

    val d = info
    val charging = d?.charging == true
    val subtitle = when {
        d == null -> "读取中…"
        charging -> buildString {
            append(d.statusText)
            d.timeToFullMin?.let { append(" · 预计 ${BatteryInfoReader.formatMinutes(it)} 充满") }
        }
        else -> buildString {
            append(d.statusText)
            d.timeToEmptyMin?.let { append(" · 预计可用 ${BatteryInfoReader.formatMinutes(it)}") }
        }
    }

    RichDashboardCard(
        seed = RichCardSeeds.Battery,
        icon = Icons.Rounded.BatteryChargingFull,
        title = "电池",
        subtitle = subtitle,
        onClick = onOpenBattery,
    ) {
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            BatteryRing(
                percent = d?.percent ?: 0,
                charging = charging,
                modifier = Modifier.size(76.dp),
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = d?.let { "${it.percent}% 电量" } ?: "—",
                    style = PrismType.Title3,
                    color = Color.White,
                    maxLines = 1,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = d?.let { info ->
                        listOfNotNull(
                            info.healthPercent?.let { "健康度 $it%" },
                            info.cycleCount?.let { "循环 $it 次" },
                        ).joinToString(" · ").ifBlank { info.healthText }
                    } ?: "正在读取电池信息",
                    style = PrismType.Footnote,
                    color = Color.White.copy(alpha = 0.76f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RichStat("温度", fmtTemp(d?.tempC), Modifier.weight(1f))
            RichStat("功率", fmtPower(d?.powerW), Modifier.weight(1f))
            RichStat(
                if (charging) "预计充满" else "预计可用",
                when {
                    d == null -> "—"
                    charging -> d.timeToFullMin?.let { BatteryInfoReader.formatMinutes(it) } ?: "—"
                    else -> d.timeToEmptyMin?.let { BatteryInfoReader.formatMinutes(it) } ?: "—"
                },
                Modifier.weight(1.35f),
            )
        }
    }
}

@Composable
private fun BatteryRing(
    percent: Int,
    charging: Boolean,
    modifier: Modifier = Modifier,
) {
    val fraction = (percent / 100f).coerceIn(0f, 1f)
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 7.dp.toPx()
            val inset = stroke / 2f
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(
                color = Color.White.copy(alpha = 0.18f),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            drawArc(
                color = Color.White,
                startAngle = -90f,
                sweepAngle = 360f * fraction,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (charging) {
                Icon(
                    imageVector = Icons.Rounded.Bolt,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(
                text = "$percent%",
                style = PrismType.Subheadline,
                color = Color.White,
                maxLines = 1,
            )
        }
    }
}

/** 充电曲线：主色折线为充电功率（W），虚线为电量（%），横轴按采样时间排布。 */
@Composable
private fun ChargingCurveCard(
    samples: List<BatteryCurve.Sample>,
    onClear: () -> Unit,
) {
    val colors = LocalPrismColors.current
    val powerColor = colors.primary
    val percentColor = colors.onSurfaceVariant
    val gridColor = colors.onSurface.copy(alpha = 0.08f)
    val first = samples.firstOrNull()
    val last = samples.lastOrNull()
    val powerValues = remember(samples) { samples.mapNotNull { it.powerW } }
    val peak = powerValues.maxOrNull()
    val average = if (powerValues.isEmpty()) null else powerValues.average()
    val minutes = if (first != null && last != null && last.timestamp > first.timestamp) {
        (last.timestamp - first.timestamp) / 60_000.0
    } else 0.0

    PrismCard(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        padding = PaddingValues(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "充电曲线",
                    style = PrismType.Headline,
                    color = colors.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = when {
                        samples.isEmpty() -> "充电时每 10 秒采样一次"
                        samples.size < 2 -> "${samples.size} 个采样点，继续充电后开始绘制"
                        minutes >= 1.0 -> String.format(
                            Locale.US,
                            "近 %.0f 分钟 · 电量 %d%% → %d%% · %d 个采样点",
                            minutes, first?.percent ?: 0, last?.percent ?: 0, samples.size,
                        )
                        else -> "电量 ${first?.percent ?: 0}% → ${last?.percent ?: 0}% · ${samples.size} 个采样点"
                    },
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            if (samples.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                PrismTonalButton(text = "清空", onClick = onClear)
            }
        }

        if (samples.size < 2) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "插上充电器并保持这个页面（或面板电池卡）在前台，至少记录两个点后这里会画出功率与电量曲线。",
                style = PrismType.Footnote,
                color = colors.onSurfaceVariant,
            )
            return@PrismCard
        }

        Spacer(Modifier.height(12.dp))
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(150.dp),
        ) {
            val h = size.height
            val w = size.width
            val padY = 4.dp.toPx()
            val chartH = (h - padY * 2).coerceAtLeast(1f)
            val t0 = samples.first().timestamp
            val t1 = samples.last().timestamp
            val span = (t1 - t0).coerceAtLeast(1L).toFloat()
            val maxPower = max(1.0, (peak ?: 1.0) * 1.15)
            fun xOf(ts: Long): Float = ((ts - t0).toFloat() / span).coerceIn(0f, 1f) * w
            fun yOfPower(p: Double): Float =
                padY + chartH - (p / maxPower).toFloat().coerceIn(0f, 1f) * chartH
            fun yOfPercent(p: Int): Float =
                padY + chartH - (p / 100f).coerceIn(0f, 1f) * chartH

            repeat(4) { index ->
                val y = padY + chartH * index / 3f
                drawLine(
                    color = gridColor,
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = 1f,
                )
            }

            val percentPath = Path()
            samples.forEachIndexed { index, sample ->
                val x = xOf(sample.timestamp)
                val y = yOfPercent(sample.percent)
                if (index == 0) percentPath.moveTo(x, y) else percentPath.lineTo(x, y)
            }
            drawPath(
                path = percentPath,
                color = percentColor.copy(alpha = 0.55f),
                style = Stroke(
                    width = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(
                        floatArrayOf(6.dp.toPx(), 5.dp.toPx()),
                        0f,
                    ),
                ),
            )

            val powerPath = Path()
            var started = false
            samples.forEach { sample ->
                val power = sample.powerW ?: return@forEach
                val x = xOf(sample.timestamp)
                val y = yOfPower(power)
                if (!started) {
                    powerPath.moveTo(x, y)
                    started = true
                } else {
                    powerPath.lineTo(x, y)
                }
            }
            if (started) {
                drawPath(
                    path = powerPath,
                    color = powerColor,
                    style = Stroke(
                        width = 2.5.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            KeyValue("峰值功率", peak?.let { fmtPower(it) } ?: "—", Modifier.weight(1f), centered = true)
            KeyValue("平均功率", average?.let { fmtPower(it) } ?: "—", Modifier.weight(1f), centered = true)
            KeyValue("持续时间", String.format(Locale.US, "%.0f 分钟", minutes), Modifier.weight(1f), centered = true)
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "— 功率 (W)",
                style = PrismType.Caption2,
                color = colors.primary,
            )
            Spacer(Modifier.width(14.dp))
            Text(
                text = "┄ 电量 (%)",
                style = PrismType.Caption2,
                color = colors.onSurfaceVariant,
            )
        }
    }
}
