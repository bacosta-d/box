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

    /** 应用商店当前选的来源（AppSource.id）。 */
    var appStoreSource: String
        get() = sp.getString("app_store_source", AppSource.TENCENT.id) ?: AppSource.TENCENT.id
        set(value) = sp.edit().putString("app_store_source", value).apply()

    /** 工具使用次数：key 是工具名，用来给工具箱排「常用在前」。 */
    fun toolOpens(): Map<String, Int> {
        val raw = sp.getString("tool_opens", "").orEmpty()
        if (raw.isBlank()) return emptyMap()
        return raw.split('\n').mapNotNull { line ->
            val name = line.substringBefore('=')
            val count = line.substringAfter('=', "").toIntOrNull()
            if (name.isBlank() || count == null) null else name to count
        }.toMap()
    }

    fun recordToolOpen(name: String) {
        val current = toolOpens().toMutableMap()
        current[name] = (current[name] ?: 0) + 1
        sp.edit()
            .putString("tool_opens", current.entries.joinToString("\n") { "${it.key}=${it.value}" })
            .apply()
    }

    /** 所有工具共用的输出根目录（设置里可改）。 */
    var outputDir: String
        get() {
            val saved = sp.getString("output_dir", DEFAULT_OUTPUT_DIR)?.trim().orEmpty()
            return if (saved.startsWith("/") && saved.length > 1) saved.trimEnd('/') else DEFAULT_OUTPUT_DIR
        }
        set(value) {
            val next = value.trim().trimEnd('/')
            sp.edit()
                .putString("output_dir", if (next.startsWith("/") && next.length > 1) next else DEFAULT_OUTPUT_DIR)
                .apply()
        }

    /** 统一输出路径下的子目录，例如 outputSub("bootanim")。 */
    fun outputSub(name: String): String = outputDir.trimEnd('/') + "/" + name.trim('/')

    /** 分区提取的保存目录；没单独设过就跟随统一输出路径的 images 子目录。 */
    var flashDestDir: String
        get() {
            val saved = sp.getString("flash_dest_dir", "")?.trim().orEmpty()
            return if (saved.startsWith("/") && saved != LEGACY_FLASH_DIR) {
                saved.trimEnd('/')
            } else {
                outputSub("images")
            }
        }
        set(value) = sp.edit().putString("flash_dest_dir", value.trim().trimEnd('/')).apply()

    /** 终端命令历史，换行分隔，只留最近 50 条。 */
    var terminalHistory: List<String>        get() = sp.getString("terminal_history", "")
            .orEmpty()
            .split('\n')
            .filter { it.isNotBlank() }
        set(value) = sp.edit()
            .putString("terminal_history", value.take(50).joinToString("\n"))
            .apply()

    companion object {
        /** 默认输出根目录：所有工具产物都放在它下面。 */
        const val DEFAULT_OUTPUT_DIR = "/sdcard/Download/box"

        /** 旧版本分区提取的默认目录，读到就当作"没设置过"。 */
        private const val LEGACY_FLASH_DIR = "/sdcard/Download/box-images"
    }
}
