package com.bacosta.d.box.share

import android.content.Context
import com.bacosta.d.box.BoxPrefs
import org.json.JSONArray
import org.json.JSONObject

/**
 * 分享保存的本地配置：同名策略、相册通知与最近记录。
 *
 * 保存位置不再单独维护一份列表，统一跟随 box 设置里的「输出路径」
 * （[BoxPrefs.outputDir]），和下载中心、壁纸、开机动画等工具用同一个根目录。
 */
object ShareSaveStore {
    private const val PREFS = "box_share_save"
    private const val KEY_STRATEGY = "duplicate_strategy"
    private const val KEY_SCAN = "scan_media"
    private const val KEY_HISTORY = "history"
    private const val HISTORY_LIMIT = 40

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 当前统一输出目录。路径的默认值与规范化都交给 BoxPrefs / BoxPaths。 */
    fun outputFolder(context: Context): SaveLocation =
        SaveLocation("box", "输出路径", BoxPrefs(context).outputDir)

    fun duplicateStrategy(context: Context): DuplicateStrategy =
        DuplicateStrategy.fromKey(prefs(context).getString(KEY_STRATEGY, null))

    fun setDuplicateStrategy(context: Context, strategy: DuplicateStrategy) {
        prefs(context).edit().putString(KEY_STRATEGY, strategy.key).apply()
    }

    fun scanMedia(context: Context): Boolean = prefs(context).getBoolean(KEY_SCAN, true)

    fun setScanMedia(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SCAN, enabled).apply()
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
}
