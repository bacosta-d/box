package com.bacosta.d.box

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * FMHY 资源索引的数据层。
 *
 * 数据来自 fmhy/edit 仓库 docs 目录下的 markdown：首次打开用随包内置的快照，之后按偏好设置的
 * 间隔（默认 1 天）检查 GitHub API 的文件 SHA，只在内容变化时重新拉取文档并重建索引。
 * 拉取失败时保留上一次成功的快照，不把索引清空。
 */
data class FmhyEntry(
    val name: String,
    val url: String,
    val desc: String,
    val categoryId: String,
    val section: String,
)

data class FmhyCategory(
    val id: String,
    val title: String,
    val count: Int,
)

data class FmhySnapshot(
    val entries: List<FmhyEntry>,
    val categories: List<FmhyCategory>,
    val fetchedAt: Long,
    /** docs 文件名 -> GitHub blob SHA，用来判断是否需要重新拉取。 */
    val files: Map<String, String>,
)

object FmhyIndexRepository {

    private const val CONTENTS_URL = "https://api.github.com/repos/fmhy/edit/contents/docs"
    private const val RAW_URL = "https://raw.githubusercontent.com/fmhy/edit/main/docs/"
    private const val CACHE_FILE = "fmhy_index.json"
    private const val BUNDLE_FILE = "fmhy_index_bundle.json"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pullLock = Mutex()

    @Volatile
    private var memory: FmhySnapshot? = null

    private val titles = linkedMapOf(
        "ai" to "AI",
        "audio" to "音频",
        "beginners-guide" to "入门指南",
        "developer-tools" to "开发工具",
        "downloading" to "下载",
        "educational" to "教育",
        "file-tools" to "文件工具",
        "gaming-tools" to "游戏工具",
        "gaming" to "游戏",
        "image-tools" to "图片工具",
        "internet-tools" to "网络工具",
        "linux-macos" to "Linux/macOS",
        "misc" to "杂项",
        "mobile" to "移动端",
        "non-english" to "非英语",
        "privacy" to "隐私",
        "reading" to "阅读",
        "social-media-tools" to "社交媒体",
        "storage" to "存储",
        "system-tools" to "系统工具",
        "text-tools" to "文本工具",
        "torrenting" to "BT 下载",
        "video-tools" to "视频工具",
        "video" to "影音",
        "unsafe" to "风险提示",
        "feedback" to "反馈",
        "index" to "首页",
        "posts" to "文章",
        "sandbox" to "沙盒",
        "startpage" to "起始页",
    )
    private val order = titles.keys.toList()

    private val linkRegex = Regex("""\[([^\]\n]+)\]\((https?://[^)\s]+)(?:\s+"[^"]*")?\)""")
    private val markdownLinkRegex = Regex("""\[([^\]]+)\]\([^)]*\)""")
    private val zeroWidthRegex = Regex("[\u200B\u200C\u200D\u2060\uFEFF]")
    private val spaceRegex = Regex("""\s+""")
    private val dashRegex = Regex("""^[-—–]\s*(.+)$""")

    /** 当前快照：内存 -> 本地文件 -> 内置 JSON。 */
    fun snapshot(context: Context): FmhySnapshot {
        memory?.let { return it }
        val loaded = readDisk(context) ?: readAsset(context)
            ?: FmhySnapshot(emptyList(), emptyList(), 0L, emptyMap())
        memory = loaded
        return loaded
    }

    /** 应用启动时静默检查；是否到期由偏好设置里的间隔决定。 */
    fun scheduleLaunchCheck(context: Context) {
        val app = context.applicationContext
        scope.launch {
            runCatching { refreshIfDue(app) }
        }
    }

    /**
     * 到期则拉取一次。返回 null 表示未到期或拉取失败（调用方继续用旧快照）。
     */
    suspend fun refreshIfDue(context: Context): FmhySnapshot? {
        val prefs = BoxPrefs(context)
        val interval = prefs.fmhyUpdateIntervalMs
        if (interval <= 0L) return null
        if (System.currentTimeMillis() - prefs.fmhyLastPullMs < interval) return null
        return runCatching { pull(context, force = false) }.getOrNull()
    }

    /** 手动刷新，忽略间隔；失败时抛异常由界面提示，旧快照保持不变。 */
    suspend fun pull(context: Context, force: Boolean = true): FmhySnapshot = pullLock.withLock {
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            val prefs = BoxPrefs(app)
            val current = snapshot(app)
            val array = JSONArray(
                Net.getText(
                    CONTENTS_URL,
                    headers = mapOf("Accept" to "application/vnd.github+json"),
                    connectTimeoutMs = 20_000,
                    readTimeoutMs = 30_000,
                ),
            )
            val remote = LinkedHashMap<String, String>()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                if (item.optString("type") != "file") continue
                val name = item.optString("name")
                if (!name.endsWith(".md")) continue
                remote[name] = item.optString("sha")
            }
            if (remote.isEmpty()) throw IOException("仓库里没有文档文件")

            val changed = remote.any { (name, sha) -> force || current.files[name] != sha }
            if (!changed) {
                val touched = current.copy(fetchedAt = System.currentTimeMillis())
                persist(app, touched)
                prefs.fmhyLastPullMs = touched.fetchedAt
                memory = touched
                return@withContext touched
            }

            val entries = ArrayList<FmhyEntry>()
            var success = 0
            for ((name, _) in remote) {
                val fetched = runCatching { fetchDoc(name) }
                if (fetched.isSuccess) {
                    success++
                    entries += parseMarkdown(name, fetched.getOrThrow())
                } else {
                    // 单个文档失败时保留该分类的上一次结果，不让整份索引缩水。
                    val id = name.removeSuffix(".md")
                    entries += current.entries.filter { it.categoryId == id }
                }
            }
            if (success == 0) throw IOException("所有文档拉取失败，保留本地索引")

            val merged = entries
                .distinctBy { it.name.lowercase() + "\n" + it.url }
                .sortedWith(compareBy({ order.indexOf(it.categoryId).let { i -> if (i < 0) 999 else i } }, { it.name }))
            val result = FmhySnapshot(
                entries = merged,
                categories = categoriesOf(merged),
                fetchedAt = System.currentTimeMillis(),
                files = remote.toMap(),
            )
            persist(app, result)
            prefs.fmhyLastPullMs = result.fetchedAt
            memory = result
            result
        }
    }

    fun titleOf(id: String): String = titles[id] ?: id

    /** 每个关键词都要命中标题、说明、小节或分类名之一。 */
    fun search(snapshot: FmhySnapshot, query: String, categoryId: String): List<FmhyEntry> {
        val tokens = query.trim().lowercase().split(spaceRegex).filter { it.isNotBlank() }
        return snapshot.entries.filter { entry ->
            (categoryId == "all" || entry.categoryId == categoryId) &&
                tokens.all { token ->
                    entry.name.lowercase().contains(token) ||
                        entry.desc.lowercase().contains(token) ||
                        entry.section.lowercase().contains(token) ||
                        titleOf(entry.categoryId).lowercase().contains(token)
                }
        }
    }

    /** 把 docs 下的一个 markdown 文件拆成条目。 */
    fun parseMarkdown(file: String, text: String): List<FmhyEntry> {
        val id = file.removeSuffix(".md")
        var section = "资源"
        val result = ArrayList<FmhyEntry>()
        val seen = HashSet<String>()
        for (raw in text.lineSequence()) {
            val line = raw.trimEnd()
            when {
                line.startsWith("# ") || line.startsWith("###") -> continue
                line.startsWith("## ") -> {
                    val label = stripSymbols(line.substring(3))
                    if (label.isNotBlank()) section = label
                }
                line.startsWith("* ") || line.startsWith("- ") -> {
                    val body = line.substring(2)
                    val match = linkRegex.find(body) ?: continue
                    val name = clean(match.groupValues[1])
                    val url = match.groupValues[2]
                    if (name.length < 2 || !url.startsWith("http")) continue
                    var tail = body.substring(match.range.last + 1).trimStart()
                    while (tail.startsWith("**") || tail.startsWith("__")) {
                        tail = tail.substring(2).trimStart()
                    }
                    val desc = dashRegex.find(tail)?.groupValues?.get(1)?.let { clean(it).take(280) }.orEmpty()
                    val key = name.lowercase() + "\n" + url
                    if (seen.add(key)) result += FmhyEntry(name, url, desc, id, section)
                }
            }
        }
        return result
    }

    private fun categoriesOf(entries: List<FmhyEntry>): List<FmhyCategory> {
        val counts = LinkedHashMap<String, Int>()
        for (entry in entries) counts[entry.categoryId] = (counts[entry.categoryId] ?: 0) + 1
        return counts.toList()
            .sortedWith(compareBy({ order.indexOf(it.first).let { i -> if (i < 0) 999 else i } }, { it.first }))
            .map { FmhyCategory(it.first, titleOf(it.first), it.second) }
    }

    private fun fetchDoc(name: String): String {
        val candidates = listOf(
            RAW_URL + name,
            "https://cdn.jsdelivr.net/gh/fmhy/edit@main/docs/$name",
            "https://github.com/fmhy/edit/raw/refs/heads/main/docs/$name",
        )
        var lastError: Throwable? = null
        for (url in candidates) {
            val attempt = runCatching {
                Net.getText(url, connectTimeoutMs = 15_000, readTimeoutMs = 40_000)
            }
            if (attempt.isSuccess) return attempt.getOrThrow()
            lastError = attempt.exceptionOrNull()
        }
        throw IOException("拉取 $name 失败", lastError)
    }

    private fun stripSymbols(text: String): String =
        clean(text.dropWhile { !(it.isLetterOrDigit() || it == '[') })

    private fun clean(text: String): String {
        var out = zeroWidthRegex.replace(text, "")
        out = out.replace("**", "").replace("`", "")
        out = markdownLinkRegex.replace(out) { it.groupValues[1] }
        return spaceRegex.replace(out, " ").trim()
    }

    private fun persist(context: Context, snapshot: FmhySnapshot) {
        val files = JSONObject()
        snapshot.files.forEach { (key, value) -> files.put(key, value) }
        val categories = JSONArray()
        snapshot.categories.forEach {
            categories.put(JSONObject().put("id", it.id).put("title", it.title).put("count", it.count))
        }
        val entries = JSONArray()
        snapshot.entries.forEach {
            entries.put(
                JSONObject()
                    .put("n", it.name)
                    .put("u", it.url)
                    .put("d", it.desc)
                    .put("c", it.categoryId)
                    .put("s", it.section),
            )
        }
        val root = JSONObject()
            .put("fetchedAt", snapshot.fetchedAt)
            .put("commit", "")
            .put("files", files)
            .put("categories", categories)
            .put("entries", entries)
        val dir = context.filesDir
        val tmp = File(dir, "$CACHE_FILE.tmp")
        tmp.writeText(root.toString(), Charsets.UTF_8)
        val final = File(dir, CACHE_FILE)
        if (!tmp.renameTo(final)) {
            final.writeText(root.toString(), Charsets.UTF_8)
            tmp.delete()
        }
    }

    private fun readDisk(context: Context): FmhySnapshot? {
        val file = File(context.filesDir, CACHE_FILE)
        if (!file.exists()) return null
        return runCatching { parseJson(file.readText(Charsets.UTF_8)) }.getOrNull()
    }

    private fun readAsset(context: Context): FmhySnapshot? = runCatching {
        context.assets.open(BUNDLE_FILE).use { it.bufferedReader(Charsets.UTF_8).readText() }
    }.getOrNull()?.let { runCatching { parseJson(it) }.getOrNull() }

    private fun parseJson(text: String): FmhySnapshot {
        val root = JSONObject(text)
        val files = HashMap<String, String>()
        val fileObj = root.optJSONObject("files")
        if (fileObj != null) {
            val keys = fileObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                files[key] = fileObj.optString(key)
            }
        }
        val categories = ArrayList<FmhyCategory>()
        val catArray = root.optJSONArray("categories")
        if (catArray != null) {
            for (i in 0 until catArray.length()) {
                val o = catArray.optJSONObject(i) ?: continue
                categories += FmhyCategory(
                    o.optString("id"),
                    o.optString("title"),
                    o.optInt("count"),
                )
            }
        }
        val entries = ArrayList<FmhyEntry>()
        val entryArray = root.optJSONArray("entries")
        if (entryArray != null) {
            for (i in 0 until entryArray.length()) {
                val o = entryArray.optJSONObject(i) ?: continue
                entries += FmhyEntry(
                    o.optString("n"),
                    o.optString("u"),
                    o.optString("d"),
                    o.optString("c"),
                    o.optString("s"),
                )
            }
        }
        return FmhySnapshot(entries, categories, root.optLong("fetchedAt"), files)
    }
}
