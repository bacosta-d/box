package com.bacosta.d.box.core

/** 版本化设置备份：只包含用户可恢复的非敏感设置。 */
object BoxBackup {
    const val SCHEMA_VERSION = 1
    const val FORMAT = "box-settings-backup"

    private val ALLOWED_KEYS = setOf(
        "theme",
        "palette",
        "pure_black",
        "color_style",
        "custom_seed",
        "dashboard_card_mode",
        "dashboard_hidden",
        "dashboard_order",
        "glass_dock",
        "output_dir",
        "download_threads",
        "download_chunk_bytes",
        "tool_favorites",
        "tool_recent",
        "tool_opens",
        "terminal_history",
    )

    fun export(values: Map<String, Any?>): String = buildString {
        append("format=").append(FORMAT).append('\n')
        append("schemaVersion=").append(SCHEMA_VERSION).append('\n')
        ALLOWED_KEYS.sorted().forEach { key ->
            val value = values[key] ?: return@forEach
            if (!isSupported(value)) return@forEach
            append("setting.").append(key).append('=')
            append(encode(value))
            append('\n')
        }
    }

    fun parse(raw: String): Map<String, Any>? {
        return runCatching {
            val lines = raw.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            val header = lines.associate { line ->
                val at = line.indexOf('=')
                if (at <= 0) return null
                line.substring(0, at) to line.substring(at + 1)
            }
            if (header["format"] != FORMAT) return null
            if (header["schemaVersion"]?.toIntOrNull() != SCHEMA_VERSION) return null
            val settings = LinkedHashMap<String, Any>()
            lines.forEach { line ->
                if (!line.startsWith("setting.")) return@forEach
                val at = line.indexOf('=')
                if (at <= "setting.".length) return@forEach
                val key = line.substring("setting.".length, at)
                if (key !in ALLOWED_KEYS) return@forEach
                decode(line.substring(at + 1))?.let { settings[key] = it }
            }
            if (settings.isEmpty() && lines.none { it.startsWith("setting.") }) null else settings
        }.getOrNull()
    }

    private fun isSupported(value: Any): Boolean =
        value is String || value is Boolean || value is Int || value is Long

    private fun encode(value: Any): String = when (value) {
        is String -> "s:" + escape(value)
        is Boolean -> "b:$value"
        is Int -> "i:$value"
        is Long -> "l:$value"
        else -> ""
    }

    private fun decode(value: String): Any? = when {
        value.startsWith("s:") -> unescape(value.removePrefix("s:"))
        value.startsWith("b:") -> value.removePrefix("b:").toBooleanStrictOrNull()
        value.startsWith("i:") -> value.removePrefix("i:").toIntOrNull()
        value.startsWith("l:") -> value.removePrefix("l:").toLongOrNull()
        else -> null
    }

    private fun escape(value: String): String = buildString(value.length) {
        value.forEach { ch ->
            when (ch) {
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '=' -> append("\\=")
                else -> append(ch)
            }
        }
    }

    private fun unescape(value: String): String {
        val out = StringBuilder(value.length)
        var index = 0
        while (index < value.length) {
            val ch = value[index++]
            if (ch != '\\' || index >= value.length) {
                out.append(ch)
                continue
            }
            when (val next = value[index++]) {
                'n' -> out.append('\n')
                'r' -> out.append('\r')
                '\\' -> out.append('\\')
                '=' -> out.append('=')
                else -> out.append(next)
            }
        }
        return out.toString()
    }
}
