package com.bacosta.d.box.novel

import org.json.JSONArray
import org.json.JSONObject

/**
 * 小说阅读器的数据模型。
 *
 * 书源字段照抄阅读（Legado）的 `BookSource`：顶层 bookSourceUrl 是唯一 id，
 * 五组 rule* 是「字段名 → 规则串」的对象（也可能是 JSON 字符串）。
 * 这里只保留文本小说需要的字段，登录 / 图片解密 / 全脚本书源不进模型。
 */

/** 一组规则字段名到规则串的映射。 */
typealias NovelRules = Map<String, String>

data class NovelSource(
    val url: String,
    val name: String,
    val group: String = "",
    val type: Int = 0,
    val searchUrl: String = "",
    val exploreUrl: String = "",
    val header: String = "",
    val enabled: Boolean = true,
    /** 原始 JSON，重导出或调试时原样保留。 */
    val raw: String = "",
    val ruleSearch: NovelRules = emptyMap(),
    val ruleExplore: NovelRules = emptyMap(),
    val ruleBookInfo: NovelRules = emptyMap(),
    val ruleToc: NovelRules = emptyMap(),
    val ruleContent: NovelRules = emptyMap(),
) {
    fun rule(group: String, key: String): String = when (group) {
        "ruleSearch" -> ruleSearch[key]
        "ruleExplore" -> ruleExplore[key]
        "ruleBookInfo" -> ruleBookInfo[key]
        "ruleToc" -> ruleToc[key]
        "ruleContent" -> ruleContent[key]
        else -> null
    }.orEmpty()

    companion object {
        /** 解析单个书源对象；不是 http(s) 书源的条目直接跳过。 */
        fun parse(obj: JSONObject, forceEnabled: Boolean? = null): NovelSource? {
            val url = obj.optString("bookSourceUrl", "").trim()
            if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return null
            return NovelSource(
                url = url,
                name = obj.optString("bookSourceName", "").ifBlank { hostOf(url) },
                group = obj.optString("bookSourceGroup", ""),
                type = obj.optInt("bookSourceType", 0),
                searchUrl = obj.optString("searchUrl", ""),
                exploreUrl = obj.optString("exploreUrl", ""),
                header = obj.optString("header", ""),
                enabled = forceEnabled ?: obj.optBoolean("enabled", true),
                raw = obj.toString(),
                ruleSearch = rules(obj.opt("ruleSearch")),
                ruleExplore = rules(obj.opt("ruleExplore")),
                ruleBookInfo = rules(obj.opt("ruleBookInfo")),
                ruleToc = rules(obj.opt("ruleToc")),
                ruleContent = rules(obj.opt("ruleContent")),
            )
        }

        /** rule* 既可能是对象，也可能是被序列化成字符串的 JSON 对象。 */
        private fun rules(value: Any?): NovelRules {
            val obj = when (value) {
                is JSONObject -> value
                is String -> runCatching { JSONObject(value) }.getOrNull()
                else -> null
            } ?: return emptyMap()
            return (0 until obj.length()).associate { key ->
                val k = obj.names()?.optString(key).orEmpty()
                k to obj.optString(k, "")
            }.filter { it.key.isNotBlank() }
        }

        private fun hostOf(url: String): String = runCatching {
            java.net.URL(url).host
        }.getOrDefault(url.take(32))
    }

    /** 把书源重新序列化成 Legado 能导入的 JSON 对象。 */
    fun toJsonObject(): JSONObject {
        val obj = runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
        obj.put("bookSourceUrl", url)
        obj.put("bookSourceName", name)
        obj.put("bookSourceGroup", group)
        obj.put("bookSourceType", type)
        obj.put("searchUrl", searchUrl)
        obj.put("header", header)
        obj.put("enabled", enabled)
        fun putRules(key: String, value: NovelRules) {
            if (value.isEmpty()) return
            val ruleObj = JSONObject()
            value.forEach { (k, v) -> ruleObj.put(k, v) }
            obj.put(key, ruleObj)
        }
        putRules("ruleSearch", ruleSearch)
        putRules("ruleExplore", ruleExplore)
        putRules("ruleBookInfo", ruleBookInfo)
        putRules("ruleToc", ruleToc)
        putRules("ruleContent", ruleContent)
        return obj
    }
}

data class NovelImportResult(
    val sources: List<NovelSource> = emptyList(),
    val added: Int = 0,
    val updated: Int = 0,
    val invalid: Int = 0,
    val message: String = "",
)

/** 搜索结果 / 书籍详情共用一份字段。 */
data class NovelBook(
    val sourceUrl: String,
    /** 书源名称，搜索结果列表里展示，避免直接甩一串域名。 */
    val sourceName: String = "",
    val bookUrl: String,
    val name: String,
    val author: String = "",
    val coverUrl: String = "",
    val intro: String = "",
    val kind: String = "",
    val lastChapter: String = "",
    val tocUrl: String = "",
) {
    val key: String get() = "$sourceUrl\u0001$bookUrl"
}

data class NovelChapter(
    val url: String,
    val title: String,
)

/** 书架上的书：目录与阅读进度一起落盘，离线也能从上次位置继续。 */
data class ShelfBook(
    val book: NovelBook,
    val chapters: List<NovelChapter> = emptyList(),
    val chapterIndex: Int = 0,
    val addedAt: Long = 0L,
    val lastReadAt: Long = 0L,
)
