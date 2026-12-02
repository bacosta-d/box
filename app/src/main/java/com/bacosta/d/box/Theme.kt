package com.bacosta.d.box

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 小米主题商店直连（移植自本机 com.chayedan.hyperthemetool 的链路）。
 *
 * 整条流程只有三段 GET，没有签名、没有登录、没有 deviceId：
 *  1. 搜索  /app/v9/uipages/search/{THEME|FONT}/index 或国际版 /thm/search/v2/npage
 *  2. 详情  /app/v9/uipages/theme/{uuid}（国际版 font/{uuid}）
 *  3. 直链  /thm/download/v2/{uuid} → apiData.downloadUrl
 *
 * 国内站直链无签名长期有效；国际站直链带 t/s 参数，过期需重新解析。
 *
 * 本模块只负责「拿到直链」，落盘交给系统（ACTION_VIEW + octet-stream + chooser）。
 */
object ThemeMarket {

    const val REGION_CN = "CN"
    const val REGION_GLOBAL = "GLOBAL"

    const val KIND_THEME = "THEME"
    const val KIND_FONT = "FONT"

    private const val CN_SEARCH = "https://api.zhuti.xiaomi.com"
    private const val CN_DL = "https://thm.market.xiaomi.com"
    private const val INTL = "https://thm.market.intl.xiaomi.com"
    private const val USER_AGENT = "okhttp/3.12.2"

    /** OS4 / OS3 / OS2 → 商店的 miuiUIVersion */
    val versions = listOf("V180" to "OS 4", "V170" to "OS 3", "V160" to "OS 2")

    fun versionLabel(api: String): String =
        versions.firstOrNull { it.first == api }?.second ?: api

    data class Item(
        val uuid: String,
        val name: String,
        val author: String?,
        val kind: String,
        val region: String,
        val os: String,
    )

    data class Detail(
        val name: String,
        val fileSize: Long,
        val version: String?,
        val downloadUrl: String?,
        val fileServer: String?,
    )

    data class Asset(
        val url: String,
        val fileHash: String?,
        val sizeBytes: Long,
    )

    // ---------------------------------------------------------------- 搜索

    suspend fun search(
        keyword: String,
        kind: String,
        os: String,
        region: String,
        start: Int = 0,
    ): List<Item> = withContext(Dispatchers.IO) {
        val word = keyword.trim()
        val json = if (region == REGION_GLOBAL) {
            val query = linkedMapOf(
                "category" to if (kind == KIND_FONT) "Font" else "Compound",
                "keywords" to word,
                "page" to start.toString(),
            )
            if (kind == KIND_THEME) query["miuiUIVersion"] = os
            get(intl("$INTL/thm/search/v2/npage", query))
        } else {
            val query = linkedMapOf("keywords" to word, "cardStart" to start.toString())
            if (kind == KIND_THEME) {
                query["miuiUIVersion"] = os
                query["region"] = "CN"
            }
            get("$CN_SEARCH/app/v9/uipages/search/$kind/index?" + encode(query))
        }
        val data = json.optJSONObject("apiData") ?: JSONObject()
        val out = mutableListOf<Item>()
        val cards = data.optJSONArray("cards") ?: JSONArray()
        for (i in 0 until cards.length()) {
            val products = cards.optJSONObject(i)?.optJSONArray("products") ?: continue
            for (j in 0 until products.length()) {
                val p = products.optJSONObject(j) ?: continue
                val uuid = p.optString("uuid")
                if (uuid.isBlank()) continue
                val name = first(p, "name", "title").ifBlank { uuid.take(8) }
                out += Item(
                    uuid = uuid,
                    name = name,
                    author = first(p, "authorName", "designer").ifBlank { null },
                    kind = kind,
                    region = region,
                    os = os,
                )
            }
        }
        out
    }

    // ---------------------------------------------------------------- 详情

    suspend fun detail(uuid: String, os: String, region: String): Detail = withContext(Dispatchers.IO) {
        val url = if (region == REGION_GLOBAL) {
            intl("$INTL/app/v9/uipages/font/$uuid", linkedMapOf("devicePixel" to "1080"))
        } else {
            "$CN_SEARCH/app/v9/uipages/theme/$uuid?" + encode(
                linkedMapOf("miuiUIVersion" to os, "region" to "CN"),
            )
        }
        val data = get(url).optJSONObject("apiData") ?: JSONObject()
        val theme = data.optJSONObject("extraInfo")?.optJSONObject("themeDetail") ?: JSONObject()
        Detail(
            name = theme.optString("name"),
            fileSize = theme.optLong("fileSize"),
            version = theme.optString("version").ifBlank { null },
            downloadUrl = theme.optString("downloadUrl").ifBlank { null },
            fileServer = data.optString("fileServer").ifBlank { null },
        )
    }

    // ---------------------------------------------------------------- 直链

    suspend fun resolve(uuid: String, kind: String, os: String, region: String): Asset =
        withContext(Dispatchers.IO) {
            val url = if (region == REGION_GLOBAL) {
                val query = linkedMapOf("category" to "Compound")
                if (kind == KIND_THEME) query["miuiUIVersion"] = os
                intl("$INTL/thm/download/v2/$uuid", query)
            } else {
                val query = linkedMapOf<String, String>()
                if (kind == KIND_THEME) query["miuiUIVersion"] = os
                "$CN_DL/thm/download/v2/$uuid" + (if (query.isEmpty()) "" else "?" + encode(query))
            }
            val json = get(url)
            val code = json.optInt("apiCode", -1)
            if (code != 0) {
                val why = json.opt("apiData")?.toString() ?: "apiCode=$code"
                throw IOException("解析失败 · $why")
            }
            val data = json.optJSONObject("apiData") ?: throw IOException("解析失败 · 空响应")
            val direct = data.optString("downloadUrl")
            if (direct.isBlank()) throw IOException("解析失败 · 没有 downloadUrl")
            Asset(
                url = direct,
                fileHash = data.optString("fileHash").ifBlank { null },
                sizeBytes = data.optLong("fileSize"),
            )
        }

    // ---------------------------------------------------------------- 分享串

    private val packId = Regex("packId=([a-zA-Z0-9\\-]+)", RegexOption.IGNORE_CASE)
    private val idShape = Regex("[a-zA-Z0-9]+(?:-[a-zA-Z0-9]+)*")

    /** 分享文本 / 链接 / 裸 uuid 都收；原应用的 id 长度上限是 128。 */
    fun parseShare(text: String): String? {
        val raw = text.trim()
        if (raw.isEmpty()) return null
        val decoded = runCatching { Uri.decode(raw) }.getOrDefault(raw)
        packId.find(decoded)?.groupValues?.getOrNull(1)?.let { candidate ->
            if (candidate.length < 129 && idShape.matches(candidate)) return candidate
        }
        if (raw.length < 129 && idShape.matches(raw)) return raw
        return null
    }

    // ---------------------------------------------------------------- HTTP

    private fun intl(base: String, query: Map<String, String>): String {
        val all = LinkedHashMap(query)
        all["language"] = "zh_CN"
        all["device"] = "apollo"
        all["region"] = "MC"
        all["isGlobal"] = "true"
        return "$base?" + encode(all)
    }

    private fun encode(query: Map<String, String>): String =
        query.entries.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8").replace("+", "%20")}" }

    private fun first(json: JSONObject, vararg keys: String): String {
        keys.forEach { key ->
            val v = json.optString(key)
            if (v.isNotBlank()) return v
        }
        return ""
    }

    private fun get(url: String): JSONObject {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 25_000
            instanceFollowRedirects = true
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept-Encoding", "identity")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                val body = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw IOException(if (body.isBlank()) "HTTP $code" else "HTTP $code · ${body.take(120)}")
            }
            val text = connection.inputStream.bufferedReader().use { it.readText() }
            return runCatching { JSONObject(text) }.getOrElse { throw IOException("响应不是 JSON") }
        } finally {
            connection.disconnect()
        }
    }
}
