package com.bacosta.d.box

import com.bacosta.d.box.core.BoxFormat
import com.bacosta.d.box.core.BoxShell
import org.json.JSONObject

/**
 * 旧调用点的兼容壳：实现已全部搬到 `:core`（[BoxFormat] / [BoxShell]），
 * 让 AppStore / Theme / GitHub / 解析层不必逐个改签名。
 */
object Format {

    fun urlEncode(value: String): String = BoxFormat.urlEncode(value)

    fun urlEncodePath(value: String): String = BoxFormat.urlEncodePath(value)

    fun queryString(query: Map<String, String>): String = BoxFormat.queryString(query)

    fun https(url: String): String = BoxFormat.https(url)

    fun first(json: JSONObject, vararg keys: String): String = BoxFormat.first(json, *keys)

    fun optStringOrNull(json: JSONObject, key: String): String? =
        BoxFormat.optStringOrNull(json, key)

    fun shellQuote(value: String): String = BoxShell.quote(value)
}
