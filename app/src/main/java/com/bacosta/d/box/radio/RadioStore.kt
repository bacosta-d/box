package com.bacosta.d.box.radio

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 电台工具的本地状态：收藏列表 + 上次播放的台。
 *
 * 收藏整条存下来（而不是只存 uuid），这样断网时收藏页仍能列出、
 * 并能直接用保存下来的流地址重试播放。
 */
class RadioStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("box_radio", Context.MODE_PRIVATE)

    /** 收藏按加入时间倒序：新加的排在最前。 */
    fun favorites(): List<RadioStation> {
        val raw = prefs.getString(KEY_FAVORITES, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { array.optJSONObject(it)?.let(::fromJson) }
        }.getOrDefault(emptyList())
    }

    fun isFavorite(uid: String): Boolean = favorites().any { it.uid == uid }

    /** 返回操作后是否处于收藏状态。 */
    fun toggleFavorite(station: RadioStation): Boolean {
        val list = favorites().toMutableList()
        val wasFavorite = list.any { it.uid == station.uid }
        if (wasFavorite) {
            list.removeAll { it.uid == station.uid }
        } else {
            list.add(0, station)
        }
        val array = JSONArray()
        list.forEach { array.put(toJson(it)) }
        prefs.edit().putString(KEY_FAVORITES, array.toString()).apply()
        return !wasFavorite
    }

    fun saveLast(station: RadioStation) {
        prefs.edit().putString(KEY_LAST, toJson(station).toString()).apply()
    }

    fun last(): RadioStation? = prefs.getString(KEY_LAST, null)
        ?.let { raw -> runCatching { fromJson(JSONObject(raw)) }.getOrNull() }

    companion object {
        private const val KEY_FAVORITES = "favorites"
        private const val KEY_LAST = "last"

        private fun toJson(s: RadioStation) = JSONObject()
            .put("uuid", s.uuid)
            .put("name", s.name)
            .put("streamUrl", s.streamUrl)
            .put("favicon", s.favicon)
            .put("homepage", s.homepage)
            .put("tags", s.tags)
            .put("country", s.country)
            .put("countryCode", s.countryCode)
            .put("language", s.language)
            .put("codec", s.codec)
            .put("bitrate", s.bitrate)
            .put("votes", s.votes)
            .put("clickCount", s.clickCount)

        private fun fromJson(o: JSONObject) = RadioStation(
            uuid = o.optString("uuid", ""),
            name = o.optString("name", ""),
            streamUrl = o.optString("streamUrl", ""),
            favicon = o.optString("favicon", ""),
            homepage = o.optString("homepage", ""),
            tags = o.optString("tags", ""),
            country = o.optString("country", ""),
            countryCode = o.optString("countryCode", ""),
            language = o.optString("language", ""),
            codec = o.optString("codec", ""),
            bitrate = o.optInt("bitrate", 0),
            votes = o.optInt("votes", 0),
            clickCount = o.optInt("clickCount", 0),
        )
    }
}
