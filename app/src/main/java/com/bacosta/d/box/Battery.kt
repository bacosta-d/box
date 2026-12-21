package com.bacosta.d.box

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import com.bacosta.d.box.core.BoxShell
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 电池信息采集：优先读 Android 电池广播与 BatteryManager 属性，
 * 再补 `/sys/class/power_supply/battery` 的容量、循环次数等扩展字段。
 * 普通应用读不到 sysfs 时走一次 root 批量读取（15 秒缓存），避免反复起 su。
 * 容量节点统一换算成 mAh 展示。
 */
object BatteryInfoReader {

    data class Info(
        val percent: Int,
        val charging: Boolean,
        val statusText: String,
        val tempC: Float?,
        val voltageV: Double?,
        val currentA: Double?,
        val powerW: Double?,
        val chargeCounterMah: Long?,
        val designMah: Long?,
        val fullMah: Long?,
        val cycleCount: Int?,
        val healthText: String,
        val technology: String,
        val timeToFullMin: Long?,
        val timeToEmptyMin: Long?,
    ) {
        /** 当前满充容量 / 设计容量；任一缺失或异常时为空。 */
        val healthPercent: Int?
            get() {
                val design = designMah ?: return null
                val full = fullMah ?: return null
                if (design <= 0L || full <= 0L) return null
                val ratio = full.toDouble() / design
                if (ratio !in 0.3..1.5) return null
                return (ratio * 100).roundToInt().coerceIn(0, 150)
            }
    }

    private const val SYS = "/sys/class/power_supply/battery"
    private const val XM_FG = "/sys/devices/virtual/xm_power/fg_master"
    private const val ROOT_TTL_MS = 15_000L
    private val ROOT_FIELDS = listOf(
        "charge_full" to "$SYS/charge_full",
        "charge_full_design" to "$SYS/charge_full_design",
        "charge_counter" to "$SYS/charge_counter",
        "cycle_count" to "$SYS/cycle_count",
        // 部分小米机型标准 cycle_count 只给占位值，真实累计循环在厂商电量计节点里。
        "qmax_cyclecount" to "$XM_FG/qmax_cyclecount",
        "im_qmax_cc" to "$XM_FG/im_qmax_cc",
        "soh_learn1_cc" to "$XM_FG/soh_learn1_cc",
        "soh_learn2_cc" to "$XM_FG/soh_learn2_cc",
        "soh_learn3_cc" to "$XM_FG/soh_learn3_cc",
        "health" to "$SYS/health",
        "technology" to "$SYS/technology",
        "temp" to "$SYS/temp",
        "voltage_now" to "$SYS/voltage_now",
        "current_now" to "$SYS/current_now",
        "capacity" to "$SYS/capacity",
        "time_to_full_now" to "$SYS/time_to_full_now",
        "time_to_empty_now" to "$SYS/time_to_empty_now",
    )

    @Volatile private var rootCacheAt = 0L
    @Volatile private var rootCache: Map<String, String> = emptyMap()

    /** 一次 root 调用批量读取所有 sysfs 字段，结果缓存 15 秒。 */
    private fun rootValues(): Map<String, String> {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - rootCacheAt in 0..ROOT_TTL_MS) return rootCache
        val script = ROOT_FIELDS.joinToString("; ") { (name, path) ->
            "echo \"$name=\$(cat $path 2>/dev/null)\""
        }
        val result = runCatching { BoxShell.exec(script, 4_000) }.getOrNull()
        val values = if (result != null && result.ok) {
            result.output.lineSequence().mapNotNull { line ->
                val idx = line.indexOf('=')
                if (idx <= 0) return@mapNotNull null
                val key = line.substring(0, idx).trim()
                val value = line.substring(idx + 1).trim()
                if (key.isEmpty()) null else key to value
            }.toMap()
        } else {
            emptyMap()
        }
        rootCache = values
        rootCacheAt = now
        return values
    }

    /** 容量节点原始值可能是 µAh（常见，7,500,000）或 mAh（7,500），统一换算成 mAh。 */
    private fun toMah(raw: Long): Long = if (raw > 100_000L) raw / 1000L else raw

    fun read(context: Context): Info {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

        val levelRaw = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val intentPercent = if (levelRaw >= 0 && scale > 0) levelRaw * 100 / scale else null
        val propPercent = runCatching { bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) }
            .getOrNull()?.takeIf { it in 0..100 }

        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val plugged = (intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val charging = plugged || status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val statusText = when (status) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "充电中"
            BatteryManager.BATTERY_STATUS_FULL -> "已充满"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "放电中"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> if (plugged) "已连接未充电" else "未充电"
            else -> if (charging) "充电中" else "未充电"
        }

        // 先读普通应用能直接访问的 sysfs 节点，缺失的再由 root 批量补一次。
        val directFull = readLong("$SYS/charge_full")?.takeIf { it > 0 }
        val directDesign = readLong("$SYS/charge_full_design")?.takeIf { it > 0 }
        val directCycle = readLong("$SYS/cycle_count")?.takeIf { it in 0..100000 }
        val directTemp = readLong("$SYS/temp")
        val directVoltage = readLong("$SYS/voltage_now")
        val directCurrent = readLong("$SYS/current_now")
        val directChargeCounter = readLong("$SYS/charge_counter")?.takeIf { it > 0 }
        val directHealth = readText("$SYS/health")
        val directTechnology = readText("$SYS/technology")
        val directTimeFull = readLong("$SYS/time_to_full_now")?.takeIf { it > 0 }
        val directTimeEmpty = readLong("$SYS/time_to_empty_now")?.takeIf { it > 0 }

        val root = if (directFull == null || directDesign == null ||
            directCycle == null || directChargeCounter == null ||
            directCycle <= 1L
        ) {
            rootValues()
        } else {
            emptyMap()
        }
        fun rootLong(key: String): Long? = root[key]?.toLongOrNull()
        fun rootText(key: String): String? = root[key]?.takeIf { it.isNotBlank() }

        val sysCapacity = readLong("$SYS/capacity")?.toInt() ?: rootLong("capacity")?.toInt()
        val percent = propPercent ?: intentPercent ?: sysCapacity?.takeIf { it in 0..100 } ?: 0

        val sysTemp = (directTemp ?: rootLong("temp"))?.let { it / 10f }
        val intentTemp = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            ?.takeIf { it != Int.MIN_VALUE }?.let { it / 10f }
        val tempC = (sysTemp ?: intentTemp)?.takeIf { it in -20f..100f }

        val sysVoltage = (directVoltage ?: rootLong("voltage_now"))?.let { it / 1_000_000.0 }
        val intentVoltage = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)
            ?.takeIf { it > 0 }?.let { it / 1000.0 }
        val voltageV = (sysVoltage?.takeIf { it > 0.5 } ?: intentVoltage)

        val currentUA = runCatching {
            bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        }.getOrNull()?.takeIf { it != Int.MIN_VALUE && it != 0 }
            ?: (directCurrent ?: rootLong("current_now"))?.toInt()
        val currentA = currentUA?.let { it / 1_000_000.0 }

        // 充电功率优先复用已有口径（小米充电日志输入侧功率更准），否则电压 × 电流。
        val chargePower = ChargePower.read(context).displayWatts
        val computedPower = if (voltageV != null && currentA != null) voltageV * abs(currentA) else null
        val powerW = chargePower ?: computedPower?.takeIf { it > 0.05 }

        val rawChargeCounter = runCatching {
            bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        }.getOrNull()?.takeIf { it > 0 }?.toLong()
            ?: directChargeCounter
            ?: rootLong("charge_counter")?.takeIf { it > 0 }
        val chargeCounter = rawChargeCounter?.let { toMah(it) }?.takeIf { it > 0 }

        val rawFull = directFull ?: rootLong("charge_full")?.takeIf { it > 0 }
        val rawDesign = directDesign ?: rootLong("charge_full_design")?.takeIf { it > 0 }
        val full = rawFull?.let { toMah(it) }?.takeIf { it > 0 }
        val design = rawDesign?.let { toMah(it) }?.takeIf { it > 0 }
        val standardCycle = (directCycle ?: rootLong("cycle_count")?.takeIf { it in 0..100000 })?.toInt()
        // 厂商电量计的累计循环计数：标准节点为 1 这类占位值时，取可用计数里的最大值。
        val vendorCycles = listOf(
            "qmax_cyclecount",
            "im_qmax_cc",
            "soh_learn1_cc",
            "soh_learn2_cc",
            "soh_learn3_cc",
        ).mapNotNull { key -> rootLong(key)?.takeIf { it in 0..100000 } }
        val cycle = (listOfNotNull(standardCycle?.toLong()) + vendorCycles).maxOrNull()?.toInt()

        val healthText = when (intent?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1) ?: -1) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "良好"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "过热"
            BatteryManager.BATTERY_HEALTH_DEAD -> "失效"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "过压"
            BatteryManager.BATTERY_HEALTH_COLD -> "过冷"
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "未知故障"
            else -> (directHealth ?: rootText("health")).orEmpty().ifBlank { "未知" }
        }
        val technology = intent?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY)
            ?.takeIf { it.isNotBlank() }
            ?: (directTechnology ?: rootText("technology")).orEmpty().ifBlank { "—" }

        val capacityMah = full ?: design
        val timeToFullMin = (directTimeFull ?: rootLong("time_to_full_now"))?.takeIf { it > 0 }
            ?.let { it / 60 }
            ?: if (charging && currentA != null && currentA > 0.05 && percent in 0..99) {
                val remainingAh = ((100 - percent) / 100.0) * ((capacityMah ?: 0L) / 1000.0)
                if (remainingAh > 0) ((remainingAh / abs(currentA)) * 60).toLong() else null
            } else null
        val timeToEmptyMin = (directTimeEmpty ?: rootLong("time_to_empty_now"))?.takeIf { it > 0 }
            ?.let { it / 60 }
            ?: if (!charging && currentA != null && currentA < -0.05 && percent in 1..100) {
                val remainingAh = (percent / 100.0) * ((capacityMah ?: 0L) / 1000.0)
                if (remainingAh > 0) ((remainingAh / abs(currentA)) * 60).toLong() else null
            } else null

        return Info(
            percent = percent,
            charging = charging,
            statusText = statusText,
            tempC = tempC,
            voltageV = voltageV,
            currentA = currentA,
            powerW = powerW,
            chargeCounterMah = chargeCounter,
            designMah = design,
            fullMah = full,
            cycleCount = cycle,
            healthText = healthText,
            technology = technology,
            timeToFullMin = timeToFullMin,
            timeToEmptyMin = timeToEmptyMin,
        )
    }

    private fun readText(path: String): String? = runCatching {
        val file = File(path)
        if (file.exists()) file.readText().trim().takeIf { it.isNotEmpty() } else null
    }.getOrNull()

    private fun readLong(path: String): Long? = readText(path)?.toLongOrNull()

    /** 预计时间文案（分钟）：`1 小时 20 分钟` / `45 分钟`。 */
    fun formatMinutes(minutes: Long): String {
        if (minutes <= 0) return "—"
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h > 0 && m > 0 -> "$h 小时 $m 分钟"
            h > 0 -> "$h 小时"
            else -> "$m 分钟"
        }
    }
}
