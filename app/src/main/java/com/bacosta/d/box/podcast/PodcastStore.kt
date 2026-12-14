package com.bacosta.d.box.podcast

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader

/**
 * 订阅与收听状态的本地存储。
 *
 * 对应 podium 的 PodcastSubscription / PodcastModel 那层：用 SharedPreferences
 * 存一份 JSON（box 没有 Room，音乐工具的收藏也是这套），进程内做缓存避免重组时反复解析。
 * feed 元数据与剧集整份缓存下来，离线也能看列表；刷新时按 eTag / Last-Modified 增量。
 */
class PodcastStore(context: Context) {

    private val sp = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Volatile
    private var cache: List<PodcastFeed>? = null

    @Volatile
    private var hiddenCache: Set<String>? = null

    /** 全部订阅，按添加顺序。 */
    fun feeds(): List<PodcastFeed> = cache ?: run {
        val parsed = readAll(sp.getString(KEY_FEEDS, null))
        cache = parsed
        parsed
    }

    fun find(origin: String): PodcastFeed? = feeds().firstOrNull { it.origin == origin }

    fun isSubscribed(origin: String): Boolean = feeds().any { it.origin == origin }

    /** 新增或更新一个订阅（按 origin 匹配）。返回更新后的整份列表。 */
    fun upsert(feed: PodcastFeed): List<PodcastFeed> {
        val current = feeds().toMutableList()
        val index = current.indexOfFirst { it.origin == feed.origin }
        if (index >= 0) current[index] = feed else current.add(feed)
        save(current)
        return current
    }

    fun remove(origin: String): List<PodcastFeed> {
        val current = feeds().filterNot { it.origin == origin }
        save(current)
        // 这个订阅下的单集隐藏记录一并清掉
        val prefix = key(origin, "")
        val nextHidden = hiddenKeys().filterNot { it.startsWith(prefix) }.toSet()
        saveHidden(nextHidden)
        return current
    }

    /** 只更新剧集与校验头，保留本地的播放记录/续播位置。 */
    fun updateEpisodes(
        origin: String,
        episodes: List<PodcastEpisode>,
        eTag: String,
        lastModified: String,
    ): List<PodcastFeed> {
        val current = feeds().toMutableList()
        val index = current.indexOfFirst { it.origin == origin }
        if (index < 0) return feeds()
        val old = current[index]
        val liveUids = episodes.map { it.uid }.toSet()
        val prefix = key(origin, "")
        val nextHidden = hiddenKeys().filter { h ->
            !h.startsWith(prefix) || h.removePrefix(prefix) in liveUids
        }.toSet()
        current[index] = old.copy(
            episodes = episodes,
            eTag = eTag.ifBlank { old.eTag },
            lastModified = lastModified.ifBlank { old.lastModified },
            fetchedAt = System.currentTimeMillis(),
            // 已被移除的剧集其收听记录不再保留，避免 uid 复用时误判
            played = old.played.filter { it in liveUids }.toSet(),
            positions = old.positions.filterKeys { it in liveUids },
        )
        save(current)
        saveHidden(nextHidden)
        return current
    }

    // --------------------------------------------------------------- 播放列表隐藏项

    /** 播放列表里删掉的单集：用 feed 地址 + uid 定位，不影响订阅本身。 */
    fun key(origin: String, uid: String): String = "$origin\u0001$uid"

    fun hiddenKeys(): Set<String> = hiddenCache ?: run {
        val parsed = parseSet(sp.getString(KEY_HIDDEN, null))
        hiddenCache = parsed
        parsed
    }

    fun isHidden(origin: String, uid: String): Boolean = hiddenKeys().contains(key(origin, uid))

    /** 隐藏单集；返回更新后的隐藏集合。 */
    fun hide(origin: String, uid: String): Set<String> {
        val next = hiddenKeys() + key(origin, uid)
        saveHidden(next)
        return next
    }

    /** 批量隐藏；返回更新后的隐藏集合。 */
    fun hideAll(pairs: Collection<Pair<String, String>>): Set<String> {
        val next = hiddenKeys() + pairs.map { key(it.first, it.second) }
        saveHidden(next)
        return next
    }

    /** 恢复所有被移出播放列表的单集。 */
    fun clearHidden(): Set<String> {
        saveHidden(emptySet())
        return emptySet()
    }

    private fun saveHidden(set: Set<String>) {
        hiddenCache = set
        sp.edit().putString(KEY_HIDDEN, JSONArray(set.toList()).toString()).apply()
    }

    private fun parseSet(raw: String?): Set<String> {
        if (raw.isNullOrBlank()) return emptySet()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptySet()
        return (0 until arr.length()).mapNotNull { i -> arr.optString(i, "").ifBlank { null } }.toSet()
    }

    fun markPlayed(origin: String, uid: String, played: Boolean): List<PodcastFeed> {
        val current = feeds().toMutableList()
        val index = current.indexOfFirst { it.origin == origin }
        if (index < 0) return feeds()
        val feed = current[index]
        val next = if (played) feed.played + uid else feed.played - uid
        current[index] = feed.copy(played = next)
        save(current)
        return current
    }

    fun savePosition(origin: String, uid: String, positionMs: Long): List<PodcastFeed> {
        val current = feeds().toMutableList()
        val index = current.indexOfFirst { it.origin == origin }
        if (index < 0) return feeds()
        val feed = current[index]
        current[index] = feed.copy(positions = feed.positions + (uid to positionMs))
        save(current)
        return current
    }

    private fun save(list: List<PodcastFeed>) {
        cache = list
        sp.edit().putString(KEY_FEEDS, writeAll(list)).apply()
    }

    // --------------------------------------------------------------- JSON

    private fun readAll(raw: String?): List<PodcastFeed> {
        if (raw.isNullOrBlank()) return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val origin = o.optString("origin", "").ifBlank { return@mapNotNull null }
            val episodes = o.optJSONArray("episodes").orEmptyObjects().mapNotNull(::episodeFrom)
            PodcastFeed(
                origin = origin,
                title = o.optString("title", ""),
                author = o.optString("author", ""),
                imageUrl = o.optString("imageUrl", ""),
                description = o.optString("description", ""),
                link = o.optString("link", ""),
                language = o.optString("language", ""),
                episodes = episodes,
                fetchedAt = o.optLong("fetchedAt", 0L),
                eTag = o.optString("eTag", ""),
                lastModified = o.optString("lastModified", ""),
                played = o.optJSONArray("played").orEmptyStrings().toSet(),
                positions = buildMap {
                    o.optJSONObject("positions")?.let { p ->
                        p.keys().forEach { key -> put(key, p.optLong(key, 0L)) }
                    }
                },
            )
        }
    }

    private fun writeAll(list: List<PodcastFeed>): String {
        val array = JSONArray()
        list.forEach { f ->
            array.put(
                JSONObject()
                    .put("origin", f.origin)
                    .put("title", f.title)
                    .put("author", f.author)
                    .put("imageUrl", f.imageUrl)
                    .put("description", f.description)
                    .put("link", f.link)
                    .put("language", f.language)
                    .put("fetchedAt", f.fetchedAt)
                    .put("eTag", f.eTag)
                    .put("lastModified", f.lastModified)
                    .put("episodes", JSONArray().also { arr -> f.episodes.forEach { arr.put(episodeTo(it)) } })
                    .put("played", JSONArray(f.played))
                    .put("positions", JSONObject().also { o -> f.positions.forEach { (k, v) -> o.put(k, v) } }),
            )
        }
        return array.toString()
    }

    private fun episodeTo(e: PodcastEpisode) = JSONObject()
        .put("guid", e.guid)
        .put("title", e.title)
        .put("enclosureUrl", e.enclosureUrl)
        .put("durationSec", e.durationSec)
        .put("pubDate", e.pubDate)
        .put("description", e.description)
        .put("imageUrl", e.imageUrl)
        .put("mimeType", e.mimeType)
        .put("fileSize", e.fileSize)

    private fun episodeFrom(o: JSONObject) = PodcastEpisode(
        guid = o.optString("guid", ""),
        title = o.optString("title", ""),
        enclosureUrl = o.optString("enclosureUrl", ""),
        durationSec = o.optLong("durationSec", 0L),
        pubDate = o.optString("pubDate", ""),
        description = o.optString("description", ""),
        imageUrl = o.optString("imageUrl", ""),
        mimeType = o.optString("mimeType", ""),
        fileSize = o.optLong("fileSize", 0L),
    )

    // --------------------------------------------------------------- OPML

    /** 导出为 OPML 1.0（podium 的备份格式，通用播客 App 都能导入）。 */
    fun exportOpml(): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<opml version=\"2.0\"><head><title>box 播客订阅</title></head><body>\n")
        feeds().forEach { f ->
            sb.append("<outline type=\"rss\" text=\"${xml(f.title)}\" title=\"${xml(f.title)}\" ")
            sb.append("xmlUrl=\"${xml(f.origin)}\" />\n")
        }
        sb.append("</body></opml>")
        return sb.toString()
    }

    /** 从 OPML 里抽出所有 outline 的 xmlUrl；去重并排除已订阅的。 */
    fun importOpml(opml: String): List<String> {
        val found = linkedSetOf<String>()
        try {
            val parser = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }.newPullParser()
            parser.setInput(StringReader(opml))
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.name.lowercase() == "outline") {
                    val url = parser.getAttributeValue(null, "xmlUrl")
                        ?: parser.getAttributeValue(null, "xmlurl")
                    if (!url.isNullOrBlank() && url.startsWith("http")) found.add(url)
                }
                event = parser.next()
            }
        } catch (_: Exception) {
            return emptyList()
        }
        val existing = feeds().map { it.origin }.toSet()
        return found.filterNot { it in existing }.toList()
    }

    private fun xml(s: String) = s.replace("&", "&amp;").replace("\"", "&quot;")
        .replace("<", "&lt;").replace(">", "&gt;")

    private fun JSONArray?.orEmptyObjects(): List<JSONObject> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { optJSONObject(it) }
    }

    private fun JSONArray?.orEmptyStrings(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { optString(it, "").ifBlank { null } }
    }

    companion object {
        private const val PREFS = "box_podcast"
        private const val KEY_FEEDS = "feeds"
        private const val KEY_HIDDEN = "playlist_hidden"
    }
}
