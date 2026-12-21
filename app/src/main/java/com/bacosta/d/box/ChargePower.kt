package com.bacosta.d.box

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import java.io.File
import kotlin.math.abs

/**
 * 充电功率采集。
 *
 * 走「按能力探测」的路子，不按品牌写死路径：
 *
 * 1. 小米 / 红米：读 `/sys/class/xm_power/charge_log/`，这是厂商充电日志驱动，
 *    表头 `charge_log_head` 就是字段名，数据行 `charge_log_info` 按列对齐。
 *    - `Vbus` × `Ibus` = 充电口输入侧功率（随充电器变化，最能反映真实充电头功率）
 *    - `F_Volt` × `F_Curr` = 电池侧功率
 *    该节点需要 root，普通应用读不到，走 Root.exec 一次性取。
 * 2. 通用兜底：`/sys/class/power_supply/battery/current_now` × `voltage_now`。
 *    注意这是电池侧电流，且很多 ROM 充电时给的���是涓流小电流，
 *    乘出来会比充电器实际输出小得多（换充电器时数值几乎不变）。
 * 3. 都不行时返回 null，页面显示「充电中」而不显示错误数字。
 */
object ChargePower {

    /** 采集到的充电功率。 */
    data class Reading(
        val charging: Boolean,
        /** 输入侧功率（瓦），最贴近充电头实际输出。 */
        val inputWatts: Double?,
        /** 电池侧功率（瓦）。 */
        val batteryWatts: Double?,
    ) {
        /** 展示用功率：优先输入侧，没有就用电池侧。 */
        val displayWatts: Double? get() = inputWatts ?: batteryWatts
    }

    private const val XM_LOG_HEAD = "/sys/class/xm_power/charge_log/charge_log_head"
    private const val XM_LOG_INFO = "/sys/class/xm_power/charge_log/charge_log_info"

    /** 按空白切列；日志是定长空白分隔，字面量正则只编译一次。 */
    private val WHITESPACE = Regex("\\s+")

    @Volatile private var cachedAt = 0L
    @Volatile private var cached: Reading? = null

    /** 读取当前充电状态与功率。优先小米充电日志，其次通用 sysfs；读数缓存 2.5 秒避免多页同时重复起 su。 */
    fun read(context: Context): Reading {
        val now = android.os.SystemClock.elapsedRealtime()
        cached?.let { if (now - cachedAt in 0..2500) return it }
        val result = readFresh(context)
        cached = result
        cachedAt = now
        return result
    }

    private fun readFresh(context: Context): Reading {
        val charging = isCharging(context)
        if (!charging) return Reading(false, null, null)

        val xm = readXiaomiLog()
        if (xm != null) return Reading(true, xm.first, xm.second)

        val generic = readGenericPower()
        return Reading(true, generic, generic)
    }

    /**
     * 是否在充电：看 EXTRA_STATUS 与 EXTRA_PLUGGED，
     * 不看电流符号（拔线后电流仍有值，那是放电电流）。
     */
    fun isCharging(context: Context): Boolean {
        val intent = context.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
        )
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        return plugged != 0 &&
            (status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL)
    }

    /**
     * 读小米充电日志，返回 (输入侧瓦数, 电池侧瓦数)。
     * 节点需要 root，所以统一用 Root.exec 一次取回，避免逐次启 su。
     */
    private fun readXiaomiLog(): Pair<Double?, Double?>? {
        val out = Root.exec(
            "cat $XM_LOG_HEAD 2>/dev/null; echo; cat $XM_LOG_INFO 2>/dev/null",
            8000,
        )
        val lines = out.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.size < 2) return null

        val head = lines[0].split(WHITESPACE)
        val info = lines[1].split(WHITESPACE)
        if (head.size != info.size || head.size < 10) return null

        fun field(name: String): Int? =
            head.indexOf(name).takeIf { it >= 0 && it < info.size }?.let { info[it].toIntOrNull() }

        // 输入侧：充电口总线电压 × 总线电流，这是充电器实际送进来的功率。
        val vbus = field("Vbus")
        val ibus = field("Ibus")
        val input = if (vbus != null && ibus != null && vbus > 0 && ibus > 0) {
            roundWatts(vbus / 1000.0 * ibus / 1000.0)
        } else {
            null
        }

        // 电池侧：燃料计给的电压与电流。
        val fVolt = field("F_Volt") ?: field("Volt")
        val fCurr = field("F_Curr") ?: field("Curr")
        val battery = if (fVolt != null && fCurr != null && fVolt > 0 && fCurr != 0) {
            roundWatts(fVolt / 1000.0 * abs(fCurr) / 1000.0)
        } else {
            null
        }

        if (input == null && battery == null) return null
        return input to battery
    }

    /** 通用兜底：sysfs 的电池侧电压与电流。 */
    private fun readGenericPower(): Double? {
        val current = readLong("/sys/class/power_supply/battery/current_now")
        val voltage = readLong("/sys/class/power_supply/battery/voltage_now")
        if (current == null || voltage == null) return null
        val amps = abs(current) / 1_000_000.0
        val volts = voltage / 1_000_000.0
        if (amps <= 0 || volts <= 0) return null
        return roundWatts(amps * volts)
    }

    /** 功率保留一位小数；过小的读数（涓流抖动）按读不到处理。 */
    private fun roundWatts(w: Double): Double? =
        if (w.isFinite() && w > 0.05) String.format(java.util.Locale.US, "%.1f", w).toDouble() else null

    private fun readLong(path: String): Long? =
        runCatching { File(path).readText().trim().toLongOrNull() }.getOrNull()
}
