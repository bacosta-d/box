package com.bacosta.d.box.share

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * 分享保存的本地配置：保存位置、重名策略、相册通知与最近记录。
 *
 * 配置单独放一个 SharedPreferences，不塞进 BoxPrefs：位置列表会随用户增删变化，
 * 用 JSON 存整份列表比给每个位置拆一个键简单，也不会让 BoxPrefs 继续膨胀。
 */
object ShareSaveStore {
    private const val PREFS = "box_share_save"
    private const val KEY_LOCATIONS = "locations"
    private const val KEY_STRATEGY = "duplicate_strategy"
    private const val KEY_SCAN = "scan_media"
    private const val KEY_HISTORY = "history"
    private const val KEY_LAST_LOCATION = "last_location"
    private const val HISTORY_LIMIT = 40

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun defaultLocations(): List<SaveLocation> = listOf(
        SaveLocation("pictures", "图片", "/sdcard/Pictures/box"),
        SaveLocation("downloads", "下载", "/sdcard/Download/box"),
        SaveLocation("movies", "视频", "/sdcard/Movies/box"),
        SaveLocation("music", "音乐", "/sdcard/Music/box"),
    )

    fun locations(context: Context): List<SaveLocation> {
        val raw = prefs(context).getString(KEY_LOCATIONS, null)
        if (raw.isNullOrBlank()) {
            val defaults = defaultLocations()
            saveLocations(context, defaults)
            return defaults
        }
        val parsed = runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val obj = array.optJSONObject(index) ?: continue
                    val id = obj.optString("id").ifBlank { UUID.randomUUID().toString() }
                    val name = obj.optString("name").trim()
                    val path = obj.optString("path").trim()
                    if (name.isBlank() || path.isBlank()) continue
                    add(SaveLocation(id, name, path))
                }
            }
        }.getOrNull()
        if (parsed != null) return parsed
        val defaults = defaultLocations()
        saveLocations(context, defaults)
        return defaults
    }

    fun saveLocations(context: Context, locations: List<SaveLocation>) {
        val array = JSONArray()
        locations.forEach { location ->
            array.put(
                JSONObject()
                    .put("id", location.id)
                    .put("name", location.name)
                    .put("path", location.path),
            )
        }
        prefs(context).edit().putString(KEY_LOCATIONS, array.toString()).apply()
    }

    fun addLocation(context: Context, name: String, path: String): String? {
        val cleanName = name.trim()
        val cleanPath = normalizePath(path)
        if (cleanName.isBlank()) return "给这个位置起个名字"
        val error = validatePath(cleanPath)
        if (error != null) return error
        val current = locations(context).toMutableList()
        if (current.any { normalizePath(it.path) == cleanPath }) return "这个路径已经在列表里了"
        current.add(
            SaveLocation(
                id = UUID.randomUUID().toString(),
                name = cleanName.take(20),
                path = cleanPath,
            ),
        )
        saveLocations(context, current)
        return null
    }

    fun updateLocation(context: Context, location: SaveLocation, name: String, path: String): String? {
        val cleanName = name.trim()
        val cleanPath = normalizePath(path)
        if (cleanName.isBlank()) return "给这个位置起个名字"
        val error = validatePath(cleanPath)
        if (error != null) return error
        val current = locations(context).toMutableList()
        if (current.any { it.id != location.id && normalizePath(it.path) == cleanPath }) {
            return "这个路径已经在列表里了"
        }
        val index = current.indexOfFirst { it.id == location.id }
        if (index < 0) return "这个位置已经不在了"
        current[index] = location.copy(name = cleanName.take(20), path = cleanPath)
        saveLocations(context, current)
        return null
    }

    fun removeLocation(context: Context, location: SaveLocation): Boolean {
        val current = locations(context).toMutableList()
        val removed = current.removeAll { it.id == location.id }
        if (removed) saveLocations(context, current)
        return removed
    }

    fun resetLocations(context: Context) {
        saveLocations(context, defaultLocations())
    }

    fun duplicateStrategy(context: Context): DuplicateStrategy =
        DuplicateStrategy.fromKey(prefs(context).getString(KEY_STRATEGY, null))

    fun setDuplicateStrategy(context: Context, strategy: DuplicateStrategy) {
        prefs(context).edit().putString(KEY_STRATEGY, strategy.key).apply()
    }

    fun scanMedia(context: Context): Boolean = prefs(context).getBoolean(KEY_SCAN, true)

    fun setScanMedia(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SCAN, enabled).apply()
    }

    fun lastLocationId(context: Context): String? =
        prefs(context).getString(KEY_LAST_LOCATION, null)

    fun markUsed(context: Context, location: SaveLocation) {
        prefs(context).edit().putString(KEY_LAST_LOCATION, location.id).apply()
    }

    fun history(context: Context): List<SaveRecord> {
        val raw = prefs(context).getString(KEY_HISTORY, null)
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val obj = array.optJSONObject(index) ?: continue
                    val name = obj.optString("name")
                    val path = obj.optString("path")
                    if (name.isBlank() || path.isBlank()) continue
                    add(
                        SaveRecord(
                            name = name,
                            path = path,
                            folder = obj.optString("folder"),
                            bytes = obj.optLong("bytes"),
                            mime = obj.optString("mime"),
                            time = obj.optLong("time"),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun addHistory(context: Context, folder: SaveLocation, files: List<SavedFile>) {
        if (files.isEmpty()) return
        val now = System.currentTimeMillis()
        val fresh = files.map {
            SaveRecord(
                name = it.name,
                path = it.path,
                folder = folder.name,
                bytes = it.bytes,
                mime = it.mime,
                time = now,
            )
        }
        val merged = (fresh + history(context))
            .distinctBy { it.path }
            .take(HISTORY_LIMIT)
        saveHistory(context, merged)
    }

    fun clearHistory(context: Context) {
        prefs(context).edit().remove(KEY_HISTORY).apply()
    }

    private fun saveHistory(context: Context, history: List<SaveRecord>) {
        val array = JSONArray()
        history.forEach { record ->
            array.put(
                JSONObject()
                    .put("name", record.name)
                    .put("path", record.path)
                    .put("folder", record.folder)
                    .put("bytes", record.bytes)
                    .put("mime", record.mime)
                    .put("time", record.time),
            )
        }
        prefs(context).edit().putString(KEY_HISTORY, array.toString()).apply()
    }

    /** 把用户输入整理成绝对路径：去尾斜杠，/sdcard 开头换成规范前缀。 */
    fun normalizePath(path: String): String {
        val trimmed = path.trim().trimEnd('/')
        if (trimmed.isEmpty()) return trimmed
        return when {
            trimmed == "/sdcard" -> "/storage/emulated/0"
            trimmed.startsWith("/sdcard/") -> "/storage/emulated/0/" + trimmed.removePrefix("/sdcard/")
            trimmed == "/storage/self/primary" -> "/storage/emulated/0"
            trimmed.startsWith("/storage/self/primary/") ->
                "/storage/emulated/0/" + trimmed.removePrefix("/storage/self/primary/")
            else -> trimmed
        }
    }

    private fun validatePath(path: String): String? {
        if (!path.startsWith("/") || path.length < 2) return "路径要以 / 开头"
        val segments = path.split('/').filter { it.isNotEmpty() }
        if (segments.any { it == ".." || it == "." }) return "路径不能包含 . 或 .."
        if (segments.size < 2) return "别直接存到存储根目录，换一个子目录"
        if (path == "/storage/emulated/0") return "别直接存到存储根目录，换一个子目录"
        return null
    }
}
