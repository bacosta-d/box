package com.bacosta.d.box.notes

import android.content.Context
import com.bacosta.d.box.markdownPlainText
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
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
    /** 落盘的 `.md` 文件名（不含目录）；空表示还没写过盘。 */
    val fileName: String = "",
) {
    /** 列表卡片上的摘要：正文首行去掉 markdown 标记，空则给个占位。 */
    val preview: String get() = markdownPlainText(content).lineSequence()
        .map { it.trim() }
        .firstOrNull { it.isNotBlank() }
        ?: "空笔记"
}

/**
 * 笔记存储：正文落成公共目录的 `.md` 文件，元数据留在 SharedPreferences 索引里。
 *
 * - 文件位置：`/sdcard/Download/box/notes/<标题>.md`（跟随设置里的输出根目录）；
 *   没有「所有文件访问权限」时退回 App 私有目录 `files/notes/`；
 * - 文件内容：第一行 `# 标题`（若正文开头没有标题行），空行后接正文，便于外部编辑器打开；
 * - 索引（`box_notes` 的 `notes` 键）只记 id / 文件名 / 创建与更新时间 / 置顶，
 *   正文以文件为准，启动时从文件重读；
 * - 外部放进目录的 `.md` 文件可通过 [importExternal] 收编为笔记。
 */
class NotesStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("box_notes", Context.MODE_PRIVATE)
    private var cache: MutableList<Note>? = null

    /**
     * 文件写入串行放到后台线程：编辑时每敲一个字都会保存，主线程同步写文件会卡输入。
     * 单线程执行器保证「后一次输入」覆盖「前一次」的顺序不乱。
     */
    private val io = java.util.concurrent.Executors.newSingleThreadExecutor()

    private fun enqueue(task: () -> Unit) {
        runCatching { io.execute { runCatching(task) } }
    }

    /** 等之前的写盘任务都完成（显式刷新 / 导入前用，避免读到旧文件）。 */
    private fun flush() {
        runCatching {
            val done = java.util.concurrent.CountDownLatch(1)
            io.execute { done.countDown() }
            done.await(2, java.util.concurrent.TimeUnit.SECONDS)
        }
    }

    private fun load(): MutableList<Note> {
        cache?.let { return it }
        // 已获公共目录权限时，把之前落在私有 notes/ 里的文件和图片迁过去
        migratePrivateToPublic()
        val raw = prefs.getString(KEY_NOTES, null)
        val indexed = runCatching {
            val array = JSONArray(raw ?: "[]")
            (0 until array.length())
                .mapNotNull { array.optJSONObject(it)?.let(::fromJson) }
                .toMutableList()
        }.getOrElse { mutableListOf() }

        // 文件是正文的唯一来源：索引里有文件名就读文件，文件丢了就跳过并清理索引。
        // 旧版本（正文只存 SharedPreferences）的条目在这里迁移成 .md 文件。
        val kept = mutableListOf<Note>()
        var dirty = false
        indexed.forEach { meta ->
            val file = meta.fileName.takeIf { it.isNotBlank() }?.let { File(NoteImages.baseDir(appContext), it) }
            if (file != null && file.isFile) {
                val (title, content) = readMarkdown(file)
                kept += meta.copy(title = title, content = content, fileName = file.name)
            } else if (meta.title.isNotBlank() || meta.content.isNotBlank()) {
                val name = uniqueFileName(meta.title)
                runCatching {
                    File(NoteImages.baseDir(appContext), name)
                        .writeText(toMarkdownFileText(meta.title, meta.content), Charsets.UTF_8)
                }
                kept += meta.copy(fileName = name)
                dirty = true
            } else {
                dirty = true
            }
        }
        val sorted = kept.sortedWith(
            compareByDescending<Note> { it.pinned }.thenByDescending { it.updatedAt },
        ).toMutableList()
        cache = sorted
        if (dirty) writeIndex(sorted)
        return sorted
    }

    fun list(): List<Note> = load().toList()

    /** 新增或更新一条（按 id 匹配），同时把正文写进对应的 `.md` 文件。 */
    fun save(note: Note): List<Note> {
        val all = load()
        val index = all.indexOfFirst { it.id == note.id }
        val old = all.getOrNull(index)
        val dir = NoteImages.baseDir(appContext)
        // 标题决定文件名：新笔记或标题改动时按新标题取唯一名，并删掉旧文件
        val titleChanged = old == null || old.title != note.title
        val fileName = when {
            titleChanged -> uniqueFileName(note.title, exclude = old?.fileName)
            else -> old?.fileName?.takeIf { it.isNotBlank() } ?: uniqueFileName(note.title)
        }
        if (old != null && old.fileName.isNotBlank() && old.fileName != fileName) {
            val oldName = old.fileName
            enqueue { File(dir, oldName).delete() }
        }
        val saved = note.copy(fileName = fileName, updatedAt = System.currentTimeMillis())
        val text = toMarkdownFileText(saved.title, saved.content)
        enqueue { File(dir, fileName).writeText(text, Charsets.UTF_8) }
        if (index >= 0) all[index] = saved else all.add(0, saved)
        writeIndex(all)
        return list()
    }

    fun delete(id: String): List<Note> {
        val all = load()
        val target = all.firstOrNull { it.id == id }
        if (target != null && target.fileName.isNotBlank()) {
            val dir = NoteImages.baseDir(appContext)
            val name = target.fileName
            enqueue { File(dir, name).delete() }
        }
        writeIndex(all.filterNot { it.id == id })
        return list()
    }

    fun togglePin(id: String): List<Note> {
        writeIndex(load().map { if (it.id == id) it.copy(pinned = !it.pinned) else it })
        return list()
    }

    /**
     * 收编目录里「索引没有记录」的外部 `.md` 文件（用户自己拷进来的）。
     * 返回新增的条数；不覆盖已有笔记的记录。
     */
    fun importExternal(): Int {
        flush()
        val all = load()
        val known = all.map { it.fileName }.toSet()
        val dir = NoteImages.baseDir(appContext)
        val files = runCatching { dir.listFiles() }.getOrNull().orEmpty()
            .filter { it.isFile && it.extension.equals("md", ignoreCase = true) && it.name !in known }
        var added = 0
        files.forEach { file ->
            val (title, content) = readMarkdown(file)
            if (title.isBlank() && content.isBlank()) return@forEach
            val modified = file.lastModified().takeIf { it > 0 } ?: System.currentTimeMillis()
            all.add(
                0,
                Note(
                    id = UUID.randomUUID().toString(),
                    title = title,
                    content = content,
                    createdAt = modified,
                    updatedAt = modified,
                    fileName = file.name,
                ),
            )
            added++
        }
        if (added > 0) writeIndex(all)
        return added
    }

    /** 重新从磁盘读取全部正文（外部编辑器改过文件后刷新）。 */
    fun reload() {
        flush()
        cache = null
        load()
    }

    /** 拿到公共目录权限后，把私有 notes/ 里以前的笔记与图片搬到公共目录（不删旧文件，防止半途失败丢数据）。 */
    private fun migratePrivateToPublic() {
        if (!NoteImages.hasPublicAccess(appContext)) return
        val priv = File(appContext.filesDir, "notes")
        if (!priv.isDirectory) return
        val pub = NoteImages.baseDir(appContext)
        if (pub.canonicalFile == priv.canonicalFile) return
        runCatching {
            priv.listFiles().orEmpty().forEach { src ->
                if (src.isFile) {
                    val dst = File(pub, src.name)
                    if (!dst.exists()) src.copyTo(dst, overwrite = false)
                } else if (src.isDirectory) {
                    val imageDst = File(pub, src.name).apply { mkdirs() }
                    src.listFiles().orEmpty().filter { it.isFile }.forEach { img ->
                        val dst = File(imageDst, img.name)
                        if (!dst.exists()) img.copyTo(dst, overwrite = false)
                    }
                }
            }
        }
    }

    private fun writeIndex(notes: List<Note>) {
        val sorted = notes.sortedWith(
            compareByDescending<Note> { it.pinned }.thenByDescending { it.updatedAt },
        )
        cache = sorted.toMutableList()
        val array = JSONArray()
        sorted.forEach { array.put(toJson(it)) }
        prefs.edit().putString(KEY_NOTES, array.toString()).apply()
    }

    /** 标题 → 安全的文件名；同名时加 `-2` 后缀。 */
    private fun uniqueFileName(title: String, exclude: String? = null): String {
        val base = safeFileName(title)
        val dir = NoteImages.baseDir(appContext)
        var name = base
        var n = 2
        while (runCatching { File(dir, name).exists() }.getOrDefault(false) && name != exclude) {
            name = "${base.removeSuffix(".md")}-${n}.md"
            n++
        }
        return name
    }

    companion object {
        private const val KEY_NOTES = "notes"

        private fun toJson(n: Note) = JSONObject()
            .put("id", n.id)
            .put("fileName", n.fileName)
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
            fileName = o.optString("fileName", ""),
        )

        /** 标题转成安全的文件名（去非法字符，空标题用「未命名」）。 */
        fun safeFileName(title: String): String {
            val cleaned = title.trim()
                .replace(Regex("""[\\/:*?"<>|\n\r\t]"""), "_")
                .trim('.', ' ')
                .take(60)
                .ifBlank { "未命名" }
            return "$cleaned.md"
        }

        /**
         * 写入文件的内容：保证第一行是 `# 标题`（正文已有同级标题就不重复加），
         * 空行后接正文；读回时再拆开。
         */
        fun toMarkdownFileText(title: String, content: String): String {
            val t = title.trim()
            val c = content.trim('\n')
            if (t.isEmpty()) return c + "\n"
            val hasHeading = c.lineSequence().firstOrNull()?.trim()?.let { first ->
                HEADING.matches(first) && first.removePrefix("#").trim() == t
            } == true
            if (hasHeading) return c + "\n"
            return if (c.isBlank()) "# $t\n" else "# $t\n\n$c\n"
        }

        /** 解析文件：第一行若是 `# 标题` 就拆成标题 + 正文，否则按内容推断标题。 */
        fun readMarkdown(file: File): Pair<String, String> {
            val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull().orEmpty()
            val lines = text.lines()
            val firstIdx = lines.indexOfFirst { it.isNotBlank() }
            val title: String
            val content: String
            if (firstIdx >= 0 && HEADING.matches(lines[firstIdx].trim())) {
                title = lines[firstIdx].trim().removePrefix("#").trim()
                content = lines.drop(firstIdx + 1).joinToString("\n").trim('\n')
            } else {
                title = file.nameWithoutExtension
                content = text.trim('\n')
            }
            return title to content
        }

        private val HEADING = Regex("""^#\s+.+$""")
    }
}

/**
 * 从系统文件选择器读入任意文本 / Markdown 文件，转成一条笔记。
 *
 * 读失败（二进制 / 超过 2 MiB）直接抛异常，由界面提示；
 * 标题取文件名（去掉扩展名），正文保持原文不改写。
 */
object NoteStore {

    private const val MAX_BYTES = 2 * 1024 * 1024

    fun open(context: Context, uri: android.net.Uri): Note {
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val buffer = input.readNBytes(MAX_BYTES + 1)
                buffer
            }
        }.getOrNull() ?: throw IllegalStateException("无法读取文件")
        if (bytes.isEmpty()) throw IllegalStateException("文件是空的")
        if (bytes.size > MAX_BYTES) throw IllegalStateException("文件超过 2 MiB，只适合纯文本编辑")
        // 粗判二进制：含 NUL 就按二进制拒绝，避免把图片 / 压缩包读成乱码写进笔记。
        if (bytes.any { it == 0.toByte() }) throw IllegalStateException("不是纯文本文件（包含二进制数据）")
        val text = String(bytes, Charsets.UTF_8)
        val name = queryDisplayName(context, uri) ?: "未命名.txt"
        val title = name.substringBeforeLast('.', name).ifBlank { name }
        return Note(title = title, content = text)
    }

    private fun queryDisplayName(context: Context, uri: android.net.Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }
}

/** 把打开的外部文本文件写回原位置（只在用户显式「保存回文件」时调用）。 */
object ExternalNoteWriter {
    fun save(context: Context, uri: android.net.Uri, content: String): Boolean = runCatching {
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(content.toByteArray(Charsets.UTF_8)) } != null
    }.getOrDefault(false)
}
