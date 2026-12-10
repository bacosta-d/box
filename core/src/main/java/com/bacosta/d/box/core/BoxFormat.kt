package com.bacosta.d.box.core

import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 全 App 唯一的格式化 / URL / JSON 取值实现。
 *
 * 来源：`app/Format.kt`（URL 编码、https、JSON 首值）、`dl/DownloadModels.kt`
 * （体积、速度、时长）、`AppStore.parseSize`、`FlashPage.timestamp`。
 * 这些函数以前在 AppStore / Theme / GitHub / 下载 / 快捷工具里各抄一份，
 * 连「空字段」「MB 换算」的口径都不一样。
 */
object BoxFormat {

    // ------------------------------------------------------------ 体积 / 速度 / 时长

    /** 1024 进制，>=100 时不留小数：`273 MB`、`1.4 GB`。 */
    fun bytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = listOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var unit = -1
        while (value >= 1024 && unit < units.lastIndex) {
            value /= 1024
            unit++
        }
        return if (value >= 100) {
            String.format(Locale.US, "%.0f %s", value, units[unit])
        } else {
            String.format(Locale.US, "%.1f %s", value, units[unit])
        }
    }

    fun speed(bytesPerSecond: Long): String =
        if (bytesPerSecond <= 0L) "0 KB/s" else "${bytes(bytesPerSecond)}/s"

    /**
     * 字节数转可读文案；0 视为「大小未知」。
     *
     * 云盘分享列表里文件大小经常缺字段，之前的本地实现会显示 `0 B`，
     * 看起来像「空文件」。这里单独给一个口径，其余地方仍用 [bytes]。
     */
    fun bytesOrUnknown(bytes: Long): String =
        if (bytes <= 0L) "大小未知" else bytes(bytes)

    /** `--:--` 未知道，小于一小时 `mm:ss`。 */
    fun duration(seconds: Long?): String {
        if (seconds == null) return "--:--"
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%02d:%02d", m, s)
        }
    }

    /** `"273.06MB"` / `"1.63G"` → 字节数，认不出返回 0。 */
    fun parseBytes(text: String): Long {
        val match = Regex("([\\d.]+)\\s*([KMGT])B?", RegexOption.IGNORE_CASE).find(text) ?: return 0
        val value = match.groupValues[1].toDoubleOrNull() ?: return 0
        val unit = when (match.groupValues[2].uppercase()) {
            "K" -> 1024.0
            "M" -> 1024.0 * 1024
            "G" -> 1024.0 * 1024 * 1024
            "T" -> 1024.0 * 1024 * 1024 * 1024
            else -> return 0
        }
        return (value * unit).toLong()
    }

    /** 文件名时间戳，默认 `20261206-2208`。 */
    fun timestamp(pattern: String = "yyyyMMdd-HHmmss"): String =
        SimpleDateFormat(pattern, Locale.US).format(Date())

    // ------------------------------------------------------------ URL

    /** URL 编码：空格转 `%20` 而不是 `+`。 */
    fun urlEncode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    /** 路径段编码：斜杠保留原样。 */
    fun urlEncodePath(value: String): String =
        urlEncode(value).replace("%2F", "/")

    /** 拼 query 串：`a=1&b=2`，值会编码。 */
    fun queryString(query: Map<String, String>): String =
        query.entries.joinToString("&") { (k, v) -> "$k=${urlEncode(v)}" }

    /** 补全 / 归一化 https 前缀；`//host` 这种协议相对 URL 也认。 */
    fun https(url: String): String {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return trimmed
        val withScheme = when {
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.contains("://") -> trimmed
            else -> "https://$trimmed"
        }
        return if (withScheme.startsWith("http://")) {
            "https://" + withScheme.substring("http://".length)
        } else {
            withScheme
        }
    }

    // ------------------------------------------------------------ JSON

    /** 从 JSON 里取第一个非空字符串字段。 */
    fun first(json: JSONObject, vararg keys: String): String {
        keys.forEach { key ->
            val value = optStringOrNull(json, key)
            if (!value.isNullOrBlank()) return value
        }
        return ""
    }

    /**
     * 从 JSON 里取字符串，没有或为空时返回 null。
     * org.json 的 optString 遇到 JSON null 会吐出 "null" 字符串，这里要挡掉。
     */
    fun optStringOrNull(json: JSONObject, key: String): String? {
        if (!json.has(key) || json.isNull(key)) return null
        val value = (json.opt(key) as? String)?.trim().orEmpty()
        return value.ifBlank { null }
    }
}
