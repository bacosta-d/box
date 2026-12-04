package com.bacosta.d.box

import org.json.JSONObject
import java.net.URLEncoder

/**
 * 格式化与小工具的公共实现。
 *
 * 这些函数之前散在 AppStore / Theme / GitHub / CrashLogs 各文件里，
 * 同样的「URL 编码」「取第一个非空字段」写了好几遍，行为还略有差别。
 * 这里收成一处，行为以最常用的那种为准。
 */
object Format {

    /**
     * URL 编码：空格转 %20 而不是 +。
     * query 段和 path 段都用这个；path 里要保留斜杠时先编码再还原。
     */
    fun urlEncode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    /** 路径段编码：斜杠保留原样。 */
    fun urlEncodePath(value: String): String =
        urlEncode(value).replace("%2F", "/")

    /** 拼 query 串：`a=1&b=2`，值会编码。 */
    fun queryString(query: Map<String, String>): String =
        query.entries.joinToString("&") { (k, v) -> "$k=${urlEncode(v)}" }

    /** 补全 / 归一化 https 前缀。 */
    fun https(url: String): String {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return trimmed
        val withScheme = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        return if (withScheme.startsWith("http://")) {
            "https://" + withScheme.substring("http://".length)
        } else {
            withScheme
        }
    }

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

    /** shell 单引号包裹，避免命令里的空格和引号被拆开。 */
    fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
