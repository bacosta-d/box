package com.bacosta.d.box

import android.content.Context

/**
 * 充电曲线采样：充电时每 10 秒记录一次功率、电量与温度，存 SharedPreferences。
 * 最多保留 240 个点（约 40 分钟）；间隔超过 6 小时视为新的充电会话。
 */
object BatteryCurve {

    data class Sample(
        val timestamp: Long,
        val percent: Int,
        val powerW: Double?,
        val tempC: Float?,
    )

    private const val PREF = "box_battery_curve"
    private const val KEY = "samples"
    private const val MIN_INTERVAL_MS = 10_000L
    private const val MAX_GAP_MS = 6L * 60 * 60 * 1000
    private const val MAX_POINTS = 240

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun load(context: Context): List<Sample> {
        val raw = prefs(context).getString(KEY, null) ?: return emptyList()
        return raw.lineSequence().mapNotNull { line ->
            val parts = line.split(',')
            if (parts.size < 4) return@mapNotNull null
            val ts = parts[0].toLongOrNull() ?: return@mapNotNull null
            val percent = parts[1].toIntOrNull() ?: return@mapNotNull null
            val power = parts[2].toDoubleOrNull()
            val temp = parts[3].toFloatOrNull()
            Sample(ts, percent.coerceIn(0, 100), power, temp)
        }.toList().takeLast(MAX_POINTS)
    }

    private fun save(context: Context, samples: List<Sample>) {
        val raw = samples.takeLast(MAX_POINTS).joinToString("\n") { s ->
            "${s.timestamp},${s.percent},${s.powerW ?: ""},${s.tempC ?: ""}"
        }
        prefs(context).edit().putString(KEY, raw).apply()
    }

    /** 充电中且距上次采样满 10 秒时追加一个点；返回是否有更新。 */
    fun record(context: Context, info: BatteryInfoReader.Info): Boolean {
        if (!info.charging) return false
        val now = System.currentTimeMillis()
        val existing = load(context)
        val last = existing.lastOrNull()
        val startedNewSession = last != null &&
            (now - last.timestamp > MAX_GAP_MS || info.percent < last.percent - 20)
        val base = if (startedNewSession) emptyList() else existing
        val previous = base.lastOrNull()
        if (previous != null && now - previous.timestamp < MIN_INTERVAL_MS) return false
        val next = (base + Sample(now, info.percent, info.powerW, info.tempC)).takeLast(MAX_POINTS)
        save(context, next)
        return true
    }

    fun clear(context: Context) {
        prefs(context).edit().remove(KEY).apply()
    }
}
