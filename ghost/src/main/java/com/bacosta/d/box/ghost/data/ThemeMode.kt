package com.bacosta.d.box.ghost.data

/**
 * 主题偏好随状态一起持久化，但显示主题由 box 自己决定，这里只保留值。
 */
enum class ThemeMode {
    SYSTEM, DARK, LIGHT;

    companion object {
        fun fromStorage(value: String?): ThemeMode =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: SYSTEM
    }
}
