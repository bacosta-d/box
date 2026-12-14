package com.bacosta.d.box.rss

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader

/**
 * 订阅与阅读状态的本地存储。
 *
 * 与播客工具的 PodcastStore 同一套做法：SharedPreferences 里存一份 JSON，
 * 进程内缓存避免重组时反复解析。feed 元数据和文章整份缓存，离线也能看列表；
 * 刷新时按 eTag / Last-Modified 增量。「已读」「收藏」单独存成两个键集合，
 * 用 feed 地址 + 文章 uid 组合定位，删订阅时一并清掉。
 */
class RssStore(context: Context) {

    private val sp = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Volatile
    private var feedCache: List<RssFeed>? = null

    @Volatile
    private var readCache: Set<String>? = null

    @Volatile
    private var savedCache: Set<String>? = null

    /** 全部订阅，按添加顺序。 */
    fun feeds(): List<RssFeed> = feedCache ?: run {
        val parsed = readAll(sp.getString(KEY_FEEDS, null))
        feedCache = parsed
        parsed
    }

    fun find(origin: String): RssFeed? = feeds().firstOrNull { it.origin == origin }

    fun isEmpty(): Boolean = feeds().isEmpty()

    /** 新增或更新一个订阅（按 origin 匹配）。返回更新后的整份列表。 */
    fun upsert(feed: RssFeed): List<RssFeed> {
        val current = feeds().toMutableList()
        val index = current.indexOfFirst { it.origin == feed.origin }
        if (index >= 0) current[index] = feed else current.add(feed)
        saveFeeds(current)
        return current
    }

    fun remove(origin: String): List<RssFeed> {
        val current = feeds().filterNot { it.origin == origin }
        saveFeeds(current)
        // 该来源下的已读 / 收藏记录一并清掉，避免 uid 复用时误判
        val prefix = keyPrefix(origin)
        saveRead(readKeys().filterNot { it.startsWith(prefix) }.toSet())
        saveSaved(savedKeys().filterNot { it.startsWith(prefix) }.toSet())
        return current
    }

    /** 刷新时只替换文章与校验头，保留订阅元数据。 */
    fun updateArticles(
        origin: String,
        articles: List<RssArticle>,
        eTag: String,
        lastModified: String,
    ): List<RssFeed> {
        val current = feeds().toMutableList()
        val index = current.indexOfFirst { it.origin == origin }
        if (index < 0) return feeds()
        val old = current[index]
        current[index] = old.copy(
            articles = articles,
            eTag = eTag.ifBlank { old.eTag },
            lastModified = lastModified.ifBlank { old.lastModified },
            fetchedAt = System.currentTimeMillis(),
        )
        saveFeeds(current)
        return current
    }

    // --------------------------------------------------------------- 阅读 / 收藏

    fun key(origin: String, uid: String): String = "$origin\u0001$uid"

    private fun keyPrefix(origin: String): String = "$origin\u0001"

    fun readKeys(): Set<String> = readCache ?: run {
        val s = parseSet(sp.getString(KEY_READ, null))
        readCache = s
        s
    }

    fun savedKeys(): Set<String> = savedCache ?: run {
        val s = parseSet(sp.getString(KEY_SAVED, null))
        savedCache = s
        s
    }

    fun isRead(origin: String, uid: String): Boolean = readKeys().contains(key(origin, uid))

    fun isSaved(origin: String, uid: String): Boolean = savedKeys().contains(key(origin, uid))

    fun markRead(origin: String, uid: String, read: Boolean): Set<String> {
        val k = key(origin, uid)
        val next = if (read) readKeys() + k else readKeys() - k
        saveRead(next)
        return next
    }

    fun setSaved(origin: String, uid: String, saved: Boolean): Set<String> {
        val k = key(origin, uid)
        val next = if (saved) savedKeys() + k else savedKeys() - k
        saveSaved(next)
        return next
    }

    fun toggleSaved(origin: String, uid: String): Set<String> =
        setSaved(origin, uid, !isSaved(origin, uid))

    // --------------------------------------------------------------- OPML

    /**
     * 从 OPML 文本里抽出所有 outline 的 xmlUrl；去重并排除已订阅的。
     * 兼容各家导出的写法：xmlUrl / xmlurl，大小写不敏感。
     */
    fun importOpml(opml: String): List<String> {
        val found = linkedSetOf<String>()
        try {
            val text = opml.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
            val parser = XmlPullParserFactory.newInstance()
                .apply { isNamespaceAware = false }
                .newPullParser()
            parser.setInput(StringReader(text))
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.name.equals("outline", ignoreCase = true)) {
                    val url = parser.getAttributeValue(null, "xmlUrl")
                        ?: parser.getAttributeValue(null, "xmlurl")
                    if (!url.isNullOrBlank()) {
                        val u = url.trim()
                        if (u.startsWith("http://", true) || u.startsWith("https://", true)) found.add(u)
                    }
                }
                event = parser.next()
            }
        } catch (_: Exception) {
            return emptyList()
        }
        val existing = feeds().map { it.origin }.toSet()
        return found.filterNot { it in existing }.toList()
    }

    // --------------------------------------------------------------- JSON

    private fun saveFeeds(list: List<RssFeed>) {
        feedCache = list
        sp.edit().putString(KEY_FEEDS, writeAll(list)).apply()
    }

    private fun saveRead(set: Set<String>) {
        readCache = set
        sp.edit().putString(KEY_READ, JSONArray(set.toList()).toString()).apply()
    }

    private fun saveSaved(set: Set<String>) {
        savedCache = set
        sp.edit().putString(KEY_SAVED, JSONArray(set.toList()).toString()).apply()
    }

    private fun parseSet(raw: String?): Set<String> {
        if (raw.isNullOrBlank()) return emptySet()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptySet()
        return (0 until arr.length()).mapNotNull { i ->
            arr.optString(i, "").ifBlank { null }
        }.toSet()
    }

    private fun readAll(raw: String?): List<RssFeed> {
        if (raw.isNullOrBlank()) return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val origin = o.optString("origin", "").ifBlank { return@mapNotNull null }
            val articles = o.optJSONArray("articles").orEmptyObjects().mapNotNull(::articleFrom)
            RssFeed(
                origin = origin,
                title = o.optString("title", ""),
                siteLink = o.optString("siteLink", ""),
                description = o.optString("description", ""),
                articles = articles,
                fetchedAt = o.optLong("fetchedAt", 0L),
                eTag = o.optString("eTag", ""),
                lastModified = o.optString("lastModified", ""),
            )
        }
    }

    private fun writeAll(list: List<RssFeed>): String {
        val array = JSONArray()
        list.forEach { f ->
            array.put(
                JSONObject()
                    .put("origin", f.origin)
                    .put("title", f.title)
                    .put("siteLink", f.siteLink)
                    .put("description", f.description)
                    .put("fetchedAt", f.fetchedAt)
                    .put("eTag", f.eTag)
                    .put("lastModified", f.lastModified)
                    .put("articles", JSONArray().also { a -> f.articles.forEach { a.put(articleTo(it)) } }),
            )
        }
        return array.toString()
    }

    private fun articleTo(a: RssArticle) = JSONObject()
        .put("uid", a.uid)
        .put("title", a.title)
        .put("link", a.link)
        .put("author", a.author)
        .put("pubDate", a.pubDate)
        .put("timestamp", a.timestamp)
        .put("summary", a.summary)
        .put("content", a.content)
        .put("contentHtml", a.contentHtml)
        .put("imageUrl", a.imageUrl)

    private fun articleFrom(o: JSONObject) = RssArticle(
        uid = o.optString("uid", "").ifBlank { o.optString("link", "") },
        title = o.optString("title", "（无标题）"),
        link = o.optString("link", ""),
        author = o.optString("author", ""),
        pubDate = o.optString("pubDate", ""),
        timestamp = o.optLong("timestamp", 0L),
        summary = o.optString("summary", ""),
        content = o.optString("content", ""),
        contentHtml = o.optString("contentHtml", ""),
        imageUrl = o.optString("imageUrl", ""),
    )

    private fun JSONArray?.orEmptyObjects(): List<JSONObject> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { optJSONObject(it) }
    }

    companion object {
        private const val PREFS = "box_rss"
        private const val KEY_FEEDS = "feeds"
        private const val KEY_READ = "read"
        private const val KEY_SAVED = "saved"
    }
}
