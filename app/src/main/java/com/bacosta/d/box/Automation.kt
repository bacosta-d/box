package com.bacosta.d.box

import android.content.Context
import com.bacosta.d.box.core.BoxShell
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 自动化规则：按电池 / 充电 / 开机 / 每日时刻触发一条 root 命令。
 *
 * 规则存 SharedPreferences，服务每分钟检查一次电池和定时；
 * 电量阈值与充放电只在状态跨过阈值时触发一次，避免重复执行。
 */
object AutomationEngine {

    private const val PREF = "box_automation"
    private const val KEY_RULES = "rules"
    private const val KEY_MASTER = "master_enabled"
    private const val KEY_LAST_PLUGGED = "last_plugged"
    private const val KEY_PLUGGED_KNOWN = "plugged_known"

    enum class Trigger(val label: String, val hint: String) {
        CHARGING_START("开始充电", "插入充电器时执行"),
        CHARGING_STOP("停止充电", "拔掉充电器时执行"),
        BATTERY_LOW("电量低于阈值", "电量降到设定值或以下时执行"),
        BATTERY_HIGH("电量达到阈值", "电量升到设定值或以上时执行"),
        BOOT("开机完成", "设备开机后执行一次"),
        TIME_DAILY("每日定时", "每天到达设定时刻后执行");

        val needsThreshold: Boolean get() = this == BATTERY_LOW || this == BATTERY_HIGH
        val needsTime: Boolean get() = this == TIME_DAILY
    }

    data class Rule(
        val id: String,
        val name: String,
        val trigger: Trigger,
        val threshold: Int = 20,
        val time: String = "08:00",
        val command: String,
        val enabled: Boolean = true,
        val lastRunAt: Long = 0L,
        val lastOk: Boolean? = null,
        val lastOutput: String = "",
    ) {
        val summary: String
            get() = when (trigger) {
                Trigger.BATTERY_LOW -> "电量 ≤ ${threshold}% 时"
                Trigger.BATTERY_HIGH -> "电量 ≥ ${threshold}% 时"
                Trigger.TIME_DAILY -> "每天 $time 后"
                else -> trigger.hint
            }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun list(context: Context): List<Rule> {
        val raw = prefs(context).getString(KEY_RULES, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val trigger = runCatching {
                        Trigger.valueOf(o.optString("trigger", Trigger.CHARGING_START.name))
                    }.getOrDefault(Trigger.CHARGING_START)
                    val lastOkRaw = o.optInt("lastOk", -1)
                    add(
                        Rule(
                            id = o.optString("id").ifBlank { "r_${System.currentTimeMillis()}_$i" },
                            name = o.optString("name"),
                            trigger = trigger,
                            threshold = o.optInt("threshold", 20).coerceIn(1, 100),
                            time = o.optString("time", "08:00").ifBlank { "08:00" },
                            command = o.optString("command"),
                            enabled = o.optBoolean("enabled", true),
                            lastRunAt = o.optLong("lastRunAt", 0L),
                            lastOk = when (lastOkRaw) {
                                1 -> true
                                0 -> false
                                else -> null
                            },
                            lastOutput = o.optString("lastOutput"),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun save(context: Context, rules: List<Rule>) {
        val arr = JSONArray()
        rules.forEach { r ->
            arr.put(
                JSONObject()
                    .put("id", r.id)
                    .put("name", r.name)
                    .put("trigger", r.trigger.name)
                    .put("threshold", r.threshold)
                    .put("time", r.time)
                    .put("command", r.command)
                    .put("enabled", r.enabled)
                    .put("lastRunAt", r.lastRunAt)
                    .put("lastOk", when (r.lastOk) { true -> 1; false -> 0; null -> -1 })
                    .put("lastOutput", r.lastOutput),
            )
        }
        prefs(context).edit().putString(KEY_RULES, arr.toString()).apply()
    }

    fun upsert(context: Context, rule: Rule) {
        val current = list(context).toMutableList()
        val index = current.indexOfFirst { it.id == rule.id }
        if (index >= 0) current[index] = rule else current.add(rule)
        save(context, current)
    }

    fun delete(context: Context, id: String) {
        save(context, list(context).filterNot { it.id == id })
        val p = prefs(context)
        p.edit()
            .remove("cond_$id")
            .remove("daily_$id")
            .apply()
    }

    fun toggle(context: Context, id: String, enabled: Boolean) {
        save(context, list(context).map { if (it.id == id) it.copy(enabled = enabled) else it })
    }

    fun isMasterEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MASTER, false)

    fun setMasterEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_MASTER, enabled).apply()
        if (enabled) {
            val info = runCatching { BatteryInfoReader.read(context) }.getOrNull()
            if (info != null) {
                prefs(context).edit()
                    .putBoolean(KEY_LAST_PLUGGED, info.charging)
                    .putBoolean(KEY_PLUGGED_KNOWN, true)
                    .apply()
            }
            AutomationService.start(context)
        } else {
            AutomationService.stop(context)
        }
    }

    private fun updateRule(context: Context, id: String, transform: (Rule) -> Rule) {
        val rules = list(context)
        val index = rules.indexOfFirst { it.id == id }
        if (index < 0) return
        val next = rules.toMutableList()
        next[index] = transform(next[index])
        save(context, next)
    }

    private fun runCommand(command: String): Pair<Boolean, String> {
        val cmd = command.trim()
        if (cmd.isEmpty()) return false to "命令为空"
        val result = runCatching { BoxShell.exec(cmd, 30_000) }
            .getOrElse { return false to "启动失败：${it.message ?: it}" }
        val ok = result.ok
        val message = when {
            result.error != null -> result.error.orEmpty()
            result.timedOut -> "执行超时"
            result.output.isNotBlank() ->
                result.output.trim().lineSequence().filter { it.isNotBlank() }.take(3).joinToString(" | ")
            ok -> "执行成功"
            else -> "退出码 ${result.exitCode}"
        }
        return ok to message.take(300)
    }

    private fun executeRule(context: Context, ruleId: String) {
        val rule = list(context).firstOrNull { it.id == ruleId } ?: return
        val (ok, message) = runCommand(rule.command)
        updateRule(context, ruleId) {
            it.copy(
                lastRunAt = System.currentTimeMillis(),
                lastOk = ok,
                lastOutput = message,
            )
        }
    }

    private fun runMatching(context: Context, trigger: Trigger) {
        val ids = list(context).filter { it.enabled && it.trigger == trigger }.map { it.id }
        ids.forEach { executeRule(context, it) }
    }

    /** 开机广播：执行所有 BOOT 规则。 */
    fun onBoot(context: Context) {
        if (!isMasterEnabled(context)) return
        runMatching(context, Trigger.BOOT)
    }

    /** 充放电切换：边沿触发一次。 */
    fun onPowerEvent(context: Context, plugged: Boolean) {
        if (!isMasterEnabled(context)) return
        val p = prefs(context)
        val known = p.getBoolean(KEY_PLUGGED_KNOWN, false)
        val last = p.getBoolean(KEY_LAST_PLUGGED, false)
        p.edit().putBoolean(KEY_LAST_PLUGGED, plugged).putBoolean(KEY_PLUGGED_KNOWN, true).apply()
        if (!known || last == plugged) return
        runMatching(context, if (plugged) Trigger.CHARGING_START else Trigger.CHARGING_STOP)
    }

    /** 服务每分钟调用：电池阈值、充放电变化与每日定时。 */
    fun tick(context: Context) {
        if (!isMasterEnabled(context)) return
        val info = runCatching { BatteryInfoReader.read(context) }.getOrNull()
        if (info != null) {
            onPowerEvent(context, info.charging)
            checkBatteryThresholds(context, info.percent)
        }
        checkDaily(context)
    }

    private fun checkBatteryThresholds(context: Context, percent: Int) {
        val p = prefs(context)
        val rules = list(context)
        for (rule in rules) {
            if (!rule.enabled || !rule.trigger.needsThreshold) continue
            val key = "cond_${rule.id}"
            val was = p.getBoolean(key, false)
            val nowActive = when (rule.trigger) {
                Trigger.BATTERY_LOW ->
                    percent <= rule.threshold || (was && percent <= rule.threshold + 2)
                Trigger.BATTERY_HIGH ->
                    percent >= rule.threshold || (was && percent >= rule.threshold - 2)
                else -> false
            }
            if (nowActive != was) p.edit().putBoolean(key, nowActive).apply()
            if (nowActive && !was) executeRule(context, rule.id)
        }
    }

    private fun parseMinutes(time: String): Int? {
        val parts = time.trim().split(':')
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    private fun checkDaily(context: Context) {
        val p = prefs(context)
        val cal = Calendar.getInstance()
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val rules = list(context)
        for (rule in rules) {
            if (!rule.enabled || !rule.trigger.needsTime) continue
            val target = parseMinutes(rule.time) ?: continue
            if (nowMin < target) continue
            val key = "daily_${rule.id}"
            if (p.getString(key, "") == today) continue
            p.edit().putString(key, today).apply()
            executeRule(context, rule.id)
        }
    }
}
