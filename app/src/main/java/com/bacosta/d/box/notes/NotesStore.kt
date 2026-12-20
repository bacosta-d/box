package com.bacosta.d.box.notes

import android.content.Context
import com.bacosta.d.box.markdownPlainText
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * 一条 Markdown 笔记。
 *
 * 正文直接存原始 markdown 文本，预览时再渲染；这样编辑时所见即所得，
 * 不被富文本格式反过来改写成一堆标记。
 */
data class Note(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val content: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val pinned: Boolean = false,
) {
    /** 列表卡片上的摘要：正文首行去掉 markdown 标记，空则给个占位。 */
    val preview: String get() = markdownPlainText(content).lineSequence()
        .map { it.trim() }
        .firstOrNull { it.isNotBlank() }
        ?: "空笔记"
}

/**
 * 笔记的本地存储：SharedPreferences 里一份 JSON 数组，和电台/播客用的同一套模式。
 *
 * 笔记量小（几十到几百条），整份读整份写最省事，也避免 SQLite 样板代码；
 * 每次写入前按 updatedAt 倒序、置顶在前重排一次，列表页直接拿来显示。
 */
class NotesStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("box_notes", Context.MODE_PRIVATE)

    /** 内存缓存：编辑时每敲一个字都会 save，避免每次都把整份 JSON 重新解析一遍。 */
    private var cache: MutableList<Note>? = null

    private fun load(): MutableList<Note> {
        cache?.let { return it }
        val raw = prefs.getString(KEY_NOTES, null)
        val list = runCatching {
            val array = JSONArray(raw ?: "[]")
            (0 until array.length())
                .mapNotNull { array.optJSONObject(it)?.let(::fromJson) }
                .sortedWith(compareByDescending<Note> { it.pinned }.thenByDescending { it.updatedAt })
                .toMutableList()
        }.getOrElse { mutableListOf() }
        cache = list
        return list
    }

    fun list(): List<Note> = load().toList()

    fun get(id: String): Note? = load().firstOrNull { it.id == id }

    /** 新增或更新一条（按 id 匹配）。返回保存后的整份列表。 */
    fun save(note: Note): List<Note> {
        val all = load()
        val index = all.indexOfFirst { it.id == note.id }
        if (index >= 0) all[index] = note else all.add(0, note)
        write(all)
        return list()
    }

    fun delete(id: String): List<Note> {
        write(load().filterNot { it.id == id })
        return list()
    }

    fun togglePin(id: String): List<Note> {
        write(load().map { if (it.id == id) it.copy(pinned = !it.pinned) else it })
        return list()
    }

    private fun write(notes: List<Note>) {
        val sorted = notes.sortedWith(
            compareByDescending<Note> { it.pinned }.thenByDescending { it.updatedAt },
        )
        cache = sorted.toMutableList()
        val array = JSONArray()
        sorted.forEach { array.put(toJson(it)) }
        prefs.edit().putString(KEY_NOTES, array.toString()).apply()
    }

    companion object {
        private const val KEY_NOTES = "notes"

        private fun toJson(n: Note) = JSONObject()
            .put("id", n.id)
            .put("title", n.title)
            .put("content", n.content)
            .put("createdAt", n.createdAt)
            .put("updatedAt", n.updatedAt)
            .put("pinned", n.pinned)

        private fun fromJson(o: JSONObject) = Note(
            id = o.optString("id", "").ifBlank { UUID.randomUUID().toString() },
            title = o.optString("title", ""),
            content = o.optString("content", ""),
            createdAt = o.optLong("createdAt", System.currentTimeMillis()),
            updatedAt = o.optLong("updatedAt", System.currentTimeMillis()),
            pinned = o.optBoolean("pinned", false),
        )
    }
}
