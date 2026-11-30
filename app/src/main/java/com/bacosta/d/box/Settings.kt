package com.bacosta.d.box

import android.content.Context

enum class ThemeMode(val label: String) {
    System("跟随系统"),
    Light("浅色"),
    Dark("深色"),
}

/**
 * 轻量偏好存储。只用 SharedPreferences，读写在 UI 线程也是微秒级，
 * 所以这里不做异步包装。
 */
class BoxPrefs(context: Context) {

    private val sp = context.applicationContext
        .getSharedPreferences("box_settings", Context.MODE_PRIVATE)

    var themeMode: ThemeMode
        get() = runCatching {
            ThemeMode.valueOf(sp.getString("theme", ThemeMode.System.name)!!)
        }.getOrDefault(ThemeMode.System)
        set(value) = sp.edit().putString("theme", value.name).apply()

    var paletteIndex: Int
        get() = sp.getInt("palette", 0)
        set(value) = sp.edit().putInt("palette", value).apply()

    var pureBlack: Boolean
        get() = sp.getBoolean("pure_black", false)
        set(value) = sp.edit().putBoolean("pure_black", value).apply()

    var glassDock: Boolean
        get() = sp.getBoolean("glass_dock", false)
        set(value) = sp.edit().putBoolean("glass_dock", value).apply()

    var showSystemLogs: Boolean
        get() = sp.getBoolean("show_system_logs", true)
        set(value) = sp.edit().putBoolean("show_system_logs", value).apply()

    /** 终端命令历史，换行分隔，只留最近 50 条。 */
    var terminalHistory: List<String>
        get() = sp.getString("terminal_history", "")
            .orEmpty()
            .split('\n')
            .filter { it.isNotBlank() }
        set(value) = sp.edit()
            .putString("terminal_history", value.take(50).joinToString("\n"))
            .apply()
}
