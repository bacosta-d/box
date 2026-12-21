package com.bacosta.d.box

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 电池信息采集：优先读 Android 电池广播与 BatteryManager 属性，
 * 再补 `/sys/class/power_supply/battery` 的容量、循环次数等扩展字段。
 * 大多数节点普通应用即可读取；读不到就显示「—」，不做无意义的 root 轮询。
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

    fun read(context: Context): Info {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

        val sysCapacity = readLong("$SYS/capacity")?.toInt()
        val levelRaw = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val intentPercent = if (levelRaw >= 0 && scale > 0) levelRaw * 100 / scale else null
        val propPercent = runCatching { bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) }
            .getOrNull()?.takeIf { it in 0..100 }
        val percent = propPercent ?: intentPercent ?: sysCapacity ?: 0

        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val plugged = (intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val charging = plugged || status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val statusText = when (status) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "充电中"
            BatteryManager.BATTERY_STATUS_FULL -> if (plugged) "已充满" else "已充满"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "放电中"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> if (plugged) "已连接未充电" else "未充电"
            else -> if (charging) "充电中" else "未充电"
        }

        val sysTemp = readLong("$SYS/temp")?.let { it / 10f }
        val intentTemp = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            ?.takeIf { it != Int.MIN_VALUE }?.let { it / 10f }
        val tempC = (sysTemp ?: intentTemp)?.takeIf { it in -20f..100f }

        val sysVoltage = readLong("$SYS/voltage_now")?.let { it / 1_000_000.0 }
        val intentVoltage = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)
            ?.takeIf { it > 0 }?.let { it / 1000.0 }
        val voltageV = (sysVoltage?.takeIf { it > 0.5 } ?: intentVoltage)

        val currentUA = runCatching {
            bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        }.getOrNull()?.takeIf { it != Int.MIN_VALUE && it != 0 }
            ?: readLong("$SYS/current_now")?.toInt()
        val currentA = currentUA?.let { it / 1_000_000.0 }

        // 充电功率优先复用已有口径（小米充电日志输入侧功率更准），否则电压 × 电流。
        val chargePower = ChargePower.read(context).displayWatts
        val computedPower = if (voltageV != null && currentA != null) voltageV * abs(currentA) else null
        val powerW = chargePower ?: computedPower?.takeIf { it > 0.05 }

        val chargeCounter = runCatching {
            bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        }.getOrNull()?.takeIf { it > 0 }?.let { it / 1000L }
            ?: readLong("$SYS/charge_counter")?.let { it / 1000L }

        val full = readLong("$SYS/charge_full")?.takeIf { it > 0 }
            ?: readLong("$SYS/charge_full_design")?.takeIf { it > 0 }
            ?: chargeCounter
        val design = readLong("$SYS/charge_full_design")?.takeIf { it > 0 }
            ?: readLong("$SYS/charge_full")?.takeIf { it > 0 }
        val cycle = readLong("$SYS/cycle_count")?.takeIf { it in 0..100000 }?.toInt()

        val healthText = when (intent?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1) ?: -1) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "良好"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "过热"
            BatteryManager.BATTERY_HEALTH_DEAD -> "失效"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "过压"
            BatteryManager.BATTERY_HEALTH_COLD -> "过冷"
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "未知故障"
            else -> readText("$SYS/health").orEmpty().ifBlank { "未知" }
        }
        val technology = intent?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY)
            ?: readText("$SYS/technology").orEmpty()

        val timeToFullMin = readLong("$SYS/time_to_full_now")?.takeIf { it > 0 }?.let { it / 60 }
            ?: if (charging && currentA != null && currentA > 0.05 && percent in 0..99) {
                val remainingAh = ((100 - percent) / 100.0) * ((full ?: design)?.div(1_000_000.0) ?: 0.0)
                if (remainingAh > 0) ((remainingAh / abs(currentA)) * 60).toLong() else null
            } else null
        val timeToEmptyMin = readLong("$SYS/time_to_empty_now")?.takeIf { it > 0 }?.let { it / 60 }
            ?: if (!charging && currentA != null && currentA < -0.05 && percent in 1..100) {
                val remainingAh = (percent / 100.0) * ((full ?: design)?.div(1_000_000.0) ?: 0.0)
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
