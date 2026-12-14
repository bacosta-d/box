package com.bacosta.d.box.novel

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 书源、书架与阅读设置的本地存储：SharedPreferences 一份 JSON，进程内缓存避免重组反复解析。 */
class NovelStore(context: Context) {

    private val sp = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Volatile
    private var sourceCache: List<NovelSource>? = null

    @Volatile
    private var shelfCache: List<ShelfBook>? = null

    fun sources(): List<NovelSource> = sourceCache ?: run {
        val parsed = readSources(sp.getString(KEY_SOURCES, null))
        sourceCache = parsed
        parsed
    }

    fun enabledSources(): List<NovelSource> = sources().filter { it.enabled && it.searchUrl.isNotBlank() }

    fun findSource(url: String): NovelSource? = sources().firstOrNull { it.url == url }

    /** 合并导入：按 bookSourceUrl 去重，已存在的更新规则但沿用旧的启用状态。 */
    fun importSources(incoming: List<NovelSource>): NovelImportResult {
        val current = sources().toMutableList()
        var added = 0
        var updated = 0
        incoming.forEach { src ->
            val index = current.indexOfFirst { it.url == src.url }
            if (index >= 0) {
                current[index] = src.copy(enabled = current[index].enabled)
                updated++
            } else {
                current.add(src)
                added++
            }
        }
        sourceCache = current
        sp.edit().putString(KEY_SOURCES, writeSources(current)).apply()
        return NovelImportResult(current, added, updated)
    }

    fun setSourceEnabled(url: String, enabled: Boolean): List<NovelSource> {
        val current = sources().map { if (it.url == url) it.copy(enabled = enabled) else it }
        saveSources(current)
        return current
    }

    fun removeSource(url: String): List<NovelSource> {
        val current = sources().filterNot { it.url == url }
        saveSources(current)
        return current
    }

    // ---------------------------------------------------------------- 书架

    fun shelf(): List<ShelfBook> = shelfCache ?: run {
        val parsed = readShelf(sp.getString(KEY_SHELF, null))
        shelfCache = parsed
        parsed
    }

    fun findBook(key: String): ShelfBook? = shelf().firstOrNull { it.book.key == key }

    fun putBook(book: NovelBook, chapters: List<NovelChapter> = emptyList(), index: Int = 0): List<ShelfBook> {
        val current = shelf().toMutableList()
        val i = current.indexOfFirst { it.book.key == book.key }
        val old = current.getOrNull(i)
        val entry = ShelfBook(
            book = book.copy(tocUrl = book.tocUrl.ifBlank { old?.book?.tocUrl.orEmpty() }),
            chapters = chapters.ifEmpty { old?.chapters.orEmpty() },
            chapterIndex = if (index > 0) index else old?.chapterIndex ?: 0,
            addedAt = old?.addedAt ?: System.currentTimeMillis(),
            lastReadAt = System.currentTimeMillis(),
        )
        if (i >= 0) current[i] = entry else current.add(entry)
        saveShelf(current)
        return current
    }

    fun updateProgress(key: String, index: Int, chapters: List<NovelChapter>? = null): List<ShelfBook> {
        val current = shelf().map { item ->
            if (item.book.key != key) item else item.copy(
                chapterIndex = index.coerceAtLeast(0),
                chapters = chapters ?: item.chapters,
                lastReadAt = System.currentTimeMillis(),
            )
        }
        saveShelf(current)
        return current
    }

    fun removeBook(key: String): List<ShelfBook> {
        val current = shelf().filterNot { it.book.key == key }
        saveShelf(current)
        return current
    }

    // ---------------------------------------------------------------- 设置

    var fontSize: Float
        get() = runCatching { sp.getFloat(KEY_FONT, 18f) }.getOrDefault(18f)
        set(value) = sp.edit().putFloat(KEY_FONT, value.coerceIn(12f, 32f)).apply()

    var lineSpacing: Float
        get() = runCatching { sp.getFloat(KEY_LINE, 1.55f) }.getOrDefault(1.55f)
        set(value) = sp.edit().putFloat(KEY_LINE, value.coerceIn(1.1f, 2.4f)).apply()

    /** 阅读背景：0 白 / 1 黑 / 2 深灰 / 3 浅灰 / 4 护眼。 */
    var readerTheme: Int
        get() = sp.getInt(KEY_THEME, 0)
        set(value) = sp.edit().putInt(KEY_THEME, value.coerceIn(0, 4)).apply()

    /** 翻页方式：0 滑动 / 1 翻页 / 2 滚动 / 3 仿真。 */
    var readerPage: Int
        get() = sp.getInt(KEY_PAGE, 0)
        set(value) = sp.edit().putInt(KEY_PAGE, value.coerceIn(0, 3)).apply()

    /** 在线朗读引擎：0 系统 / 1 MiMoTTS / 2 SeedTTS。 */
    var ttsProvider: Int
        get() = sp.getInt(KEY_TTS_PROVIDER, 0)
        set(value) = sp.edit().putInt(KEY_TTS_PROVIDER, value.coerceIn(0, 2)).apply()

    var ttsApiKey: String
        get() = sp.getString(KEY_TTS_KEY, "").orEmpty()
        set(value) = sp.edit().putString(KEY_TTS_KEY, value.trim()).apply()

    var ttsVoice: String
        get() = sp.getString(KEY_TTS_VOICE, "").orEmpty()
        set(value) = sp.edit().putString(KEY_TTS_VOICE, value.trim()).apply()

    // ---------------------------------------------------------------- JSON

    private fun saveSources(list: List<NovelSource>) {
        sourceCache = list
        sp.edit().putString(KEY_SOURCES, writeSources(list)).apply()
    }

    private fun saveShelf(list: List<ShelfBook>) {
        shelfCache = list
        sp.edit().putString(KEY_SHELF, writeShelf(list)).apply()
    }

    private fun readSources(raw: String?): List<NovelSource> {
        if (raw.isNullOrBlank()) return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val sourceRaw = o.optString("raw", "")
            val obj = runCatching { JSONObject(sourceRaw) }.getOrNull() ?: return@mapNotNull null
            NovelSource.parse(obj, o.optBoolean("enabled", true))
        }
    }

    private fun writeSources(list: List<NovelSource>): String {
        val array = JSONArray()
        list.forEach {
            array.put(
                JSONObject()
                    .put("url", it.url)
                    .put("enabled", it.enabled)
                    .put("raw", it.toJsonObject().toString()),
            )
        }
        return array.toString()
    }

    private fun readShelf(raw: String?): List<ShelfBook> {
        if (raw.isNullOrBlank()) return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val b = o.optJSONObject("book") ?: return@mapNotNull null
            val book = NovelBook(
                sourceUrl = b.optString("sourceUrl", ""),
                sourceName = b.optString("sourceName", ""),
                bookUrl = b.optString("bookUrl", ""),
                name = b.optString("name", ""),
                author = b.optString("author", ""),
                coverUrl = b.optString("coverUrl", ""),
                intro = b.optString("intro", ""),
                kind = b.optString("kind", ""),
                lastChapter = b.optString("lastChapter", ""),
                tocUrl = b.optString("tocUrl", ""),
            )
            if (book.bookUrl.isBlank()) return@mapNotNull null
            val chapters = (0 until (o.optJSONArray("chapters")?.length() ?: 0)).mapNotNull { j ->
                val c = o.optJSONArray("chapters")?.optJSONObject(j) ?: return@mapNotNull null
                val url = c.optString("url", "")
                if (url.isBlank()) null else NovelChapter(url, c.optString("title", ""))
            }
            ShelfBook(
                book = book,
                chapters = chapters,
                chapterIndex = o.optInt("chapterIndex", 0),
                addedAt = o.optLong("addedAt", 0L),
                lastReadAt = o.optLong("lastReadAt", 0L),
            )
        }
    }

    private fun writeShelf(list: List<ShelfBook>): String {
        val array = JSONArray()
        list.forEach { item ->
            val b = JSONObject()
                .put("sourceUrl", item.book.sourceUrl)
                .put("sourceName", item.book.sourceName)
                .put("bookUrl", item.book.bookUrl)
                .put("name", item.book.name)
                .put("author", item.book.author)
                .put("coverUrl", item.book.coverUrl)
                .put("intro", item.book.intro)
                .put("kind", item.book.kind)
                .put("lastChapter", item.book.lastChapter)
                .put("tocUrl", item.book.tocUrl)
            val chapters = JSONArray()
            item.chapters.forEach { chapters.put(JSONObject().put("url", it.url).put("title", it.title)) }
            array.put(
                JSONObject()
                    .put("book", b)
                    .put("chapters", chapters)
                    .put("chapterIndex", item.chapterIndex)
                    .put("addedAt", item.addedAt)
                    .put("lastReadAt", item.lastReadAt),
            )
        }
        return array.toString()
    }

    companion object {
        private const val PREFS = "box_novel"
        private const val KEY_SOURCES = "sources"
        private const val KEY_SHELF = "shelf"
        private const val KEY_FONT = "fontSize"
        private const val KEY_LINE = "lineSpacing"
        private const val KEY_THEME = "readerTheme"
        private const val KEY_PAGE = "readerPage"
        private const val KEY_TTS_PROVIDER = "ttsProvider"
        private const val KEY_TTS_KEY = "ttsApiKey"
        private const val KEY_TTS_VOICE = "ttsVoice"
    }
}
