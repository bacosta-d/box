package com.bacosta.d.box.music

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 收藏与歌单的本地存储。
 *
 * 对应上游 musicsquare 的 `LIBRARY_STORAGE_KEY`（localStorage）那一层：
 * 同一份「收藏 + 若干歌单」的结构，字段名保持一致，导出 / 导入的 JSON 互相兼容。
 *
 * 上游 serializeTrack 会把 `audioUrl` / `lrc` 置空再存——直链带签名会过期，
 * 存下来下次也是失效的；播放时由 [MusicApi.ensureDetails] 重新解析。
 */
class MusicLibrary(context: Context) {

    private val sp = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    data class Playlist(val id: String, val name: String, val tracks: List<MusicTrack>)

    /**
     * 进程内缓存：进歌单页会反复读 favorites()/playlists()，
     * 每次都读 SharedPreferences + 解析整份 JSON 太慢（歌多时首屏卡顿）。
     * 写入时同步刷新缓存，保证读写一致。
     */
    @Volatile
    private var favoritesCache: List<MusicTrack>? = null

    @Volatile
    private var playlistsCache: List<Playlist>? = null

    // ------------------------------------------------------------ 读取

    fun favorites(): List<MusicTrack> = favoritesCache ?: run {
        val parsed = readTracks(sp.getString(KEY_FAVORITES, null))
        favoritesCache = parsed
        parsed
    }

    fun playlists(): List<Playlist> = playlistsCache ?: run {
        val raw = sp.getString(KEY_PLAYLISTS, null)
        val parsed = if (raw.isNullOrBlank()) {
            emptyList()
        } else {
            val array = runCatching { JSONArray(raw) }.getOrNull() ?: JSONArray()
            (0 until array.length()).mapNotNull { i ->
                val it = array.optJSONObject(i) ?: return@mapNotNull null
                Playlist(
                    id = it.optString("id"),
                    name = it.optString("name").ifBlank { "未命名歌单" },
                    tracks = readTracks(it.optJSONArray("tracks")),
                )
            }
        }
        playlistsCache = parsed
        parsed
    }

    // ------------------------------------------------------------ 写入

    fun saveFavorites(tracks: List<MusicTrack>) {
        favoritesCache = tracks
        sp.edit().putString(KEY_FAVORITES, writeTracks(tracks)).apply()
    }

    fun savePlaylists(playlists: List<Playlist>) {
        val array = JSONArray()
        playlists.forEach { pl ->
            array.put(
                JSONObject()
                    .put("id", pl.id)
                    .put("name", pl.name)
                    .put("tracks", JSONArray(writeTracks(pl.tracks))),
            )
        }
        playlistsCache = playlists
        sp.edit().putString(KEY_PLAYLISTS, array.toString()).apply()
    }

    fun isFavorite(track: MusicTrack): Boolean = favorites().any { it.uid == track.uid }

    /** 切换收藏；返回 true 表示这次是「加入收藏」。 */
    fun toggleFavorite(track: MusicTrack): Boolean {
        val current = favorites().toMutableList()
        val index = current.indexOfFirst { it.uid == track.uid }
        val added = index < 0
        if (added) current += track.stripped() else current.removeAt(index)
        saveFavorites(current)
        return added
    }

    fun createPlaylist(name: String): Playlist {
        val playlists = playlists().toMutableList()
        val clean = name.trim().ifBlank { "新建歌单" }
        val created = Playlist(
            id = "pl-" + System.currentTimeMillis() + "-" + (0..0xFFFF).random().toString(16),
            name = clean,
            tracks = emptyList(),
        )
        playlists += created
        savePlaylists(playlists)
        return created
    }

    fun deletePlaylist(id: String) {
        savePlaylists(playlists().filterNot { it.id == id })
    }

    fun renamePlaylist(id: String, name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        savePlaylists(playlists().map { if (it.id == id) it.copy(name = clean) else it })
    }

    /** 把一首加进歌单；已在里面返回 false。 */
    fun addToPlaylist(id: String, track: MusicTrack): Boolean {
        val playlists = playlists().toMutableList()
        val index = playlists.indexOfFirst { it.id == id }
        if (index < 0) return false
        val playlist = playlists[index]
        if (playlist.tracks.any { it.uid == track.uid }) return false
        playlists[index] = playlist.copy(tracks = playlist.tracks + track.stripped())
        savePlaylists(playlists)
        return true
    }

    fun removeFromPlaylist(id: String, uid: String) {
        val playlists = playlists().map { pl ->
            if (pl.id == id) pl.copy(tracks = pl.tracks.filterNot { it.uid == uid }) else pl
        }
        savePlaylists(playlists)
    }

    // ------------------------------------------------------------ 导出 / 导入

    /** 与上游 getLibrarySnapshot 同构：{version, savedAt, favorites, playlists}。 */
    fun exportJson(): String {
        val root = JSONObject()
            .put("version", 1)
            .put("savedAt", java.time.Instant.now().toString())
            .put("favorites", JSONArray(writeTracks(favorites())))
        val playlists = JSONArray()
        this.playlists().forEach { pl ->
            playlists.put(
                JSONObject()
                    .put("id", pl.id)
                    .put("name", pl.name)
                    .put("tracks", JSONArray(writeTracks(pl.tracks))),
            )
        }
        root.put("playlists", playlists)
        return root.toString()
    }

    data class ImportResult(val addedFavorites: Int, val addedPlaylists: Int, val addedTracks: Int)

    /** 导入上游导出的 JSON；同 uid 的曲目不重复加。 */
    fun importJson(text: String): ImportResult {
        val root = runCatching { JSONObject(text) }.getOrNull()
            ?: throw IllegalArgumentException("不是有效的 JSON")
        var addedFavorites = 0
        var addedPlaylists = 0
        var addedTracks = 0

        val favorites = favorites().toMutableList()
        readTracks(root.optJSONArray("favorites")?.toString()).forEach { track ->
            if (favorites.none { it.uid == track.uid }) {
                favorites += track
                addedFavorites++
            }
        }
        saveFavorites(favorites)

        val playlists = playlists().toMutableList()
        val incoming = root.optJSONArray("playlists") ?: JSONArray()
        for (i in 0 until incoming.length()) {
            val item = incoming.optJSONObject(i) ?: continue
            val name = item.optString("name").trim().ifBlank { "导入歌单" }
            val rawId = item.optString("id").trim()
            var target = playlists.firstOrNull { rawId.isNotBlank() && it.id == rawId }
                ?: playlists.firstOrNull { it.name == name }
            if (target == null) {
                target = Playlist(
                    id = rawId.ifBlank { "pl-import-" + System.currentTimeMillis() + "-$i" },
                    name = name,
                    tracks = emptyList(),
                )
                playlists += target
                addedPlaylists++
            }
            val merged = target.tracks.toMutableList()
            readTracks(item.optJSONArray("tracks")?.toString()).forEach { track ->
                if (merged.none { it.uid == track.uid }) {
                    merged += track
                    addedTracks++
                }
            }
            val index = playlists.indexOfFirst { it.id == target.id }
            if (index >= 0) playlists[index] = playlists[index].copy(tracks = merged)
        }
        savePlaylists(playlists)
        return ImportResult(addedFavorites, addedPlaylists, addedTracks)
    }

    // ------------------------------------------------------------ 编解码

    /**
     * 读曲目数组。
     *
     * 要同时认两种字段名：本工具自己存的（`durationSec` / `index` / `quality` / `badge`），
     * 以及上游 musicsquare 导出的（`displayIndex` / `jooxIndex` / `qualityLabel` / `pay`）。
     * 不兼容的话上游导出的文件导入进来全是「缺时长、缺序号」。
     */
    private fun readTracks(raw: String?): List<MusicTrack> {
        if (raw.isNullOrBlank()) return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return readTracks(array)
    }

    /** 直接吃 JSONArray：playlists() 里已经有数组了，别再序列化成字符串重解析一遍。 */
    private fun readTracks(array: JSONArray?): List<MusicTrack> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val it = array.optJSONObject(i) ?: return@mapNotNull null
            val uid = it.optString("uid")
            val source = MusicSource.of(it.optString("source")) ?: return@mapNotNull null
            if (uid.isBlank()) return@mapNotNull null
            MusicTrack(
                uid = uid,
                source = source,
                songId = it.optString("songid").ifBlank { it.optString("songMid") },
                title = it.optString("title"),
                artist = it.optString("artist"),
                album = it.optString("album"),
                cover = it.optString("cover").takeIf { c -> c.isNotBlank() },
                durationSec = it.optLong("durationSec", 0L),
                keyword = it.optString("keyword"),
                index = firstInt(it, "index", "jooxIndex", "displayIndex"),
                quality = firstString(it, "quality", "qualityLabel"),
                pageUrl = it.optString("pageUrl").takeIf { p -> p.isNotBlank() },
                badge = firstString(it, "badge", "pay", "qqQualityText"),
            )
        }
    }

    private fun firstString(json: JSONObject, vararg keys: String): String? =
        keys.firstNotNullOfOrNull { key ->
            json.optString(key).takeIf { it.isNotBlank() }
        }

    private fun firstInt(json: JSONObject, vararg keys: String): Int =
        keys.firstNotNullOfOrNull { key ->
            json.optInt(key, -1).takeIf { it >= 0 }
        } ?: 0

    private fun writeTracks(tracks: List<MusicTrack>): String {
        val array = JSONArray()
        tracks.forEach { track ->
            array.put(
                JSONObject()
                    .put("uid", track.uid)
                    .put("source", track.source.id)
                    .put("songid", track.songId)
                    .put("title", track.title)
                    .put("artist", track.artist)
                    .put("album", track.album)
                    .put("cover", track.cover.orEmpty())
                    .put("durationSec", track.durationSec)
                    .put("keyword", track.keyword)
                    .put("index", track.index)
                    .put("quality", track.quality.orEmpty())
                    .put("pageUrl", track.pageUrl.orEmpty())
                    .put("badge", track.badge.orEmpty()),
            )
        }
        return array.toString()
    }

    private companion object {
        const val PREFS = "box_music"
        const val KEY_FAVORITES = "favorites"
        const val KEY_PLAYLISTS = "playlists"
    }
}

/** 存进歌单前去掉直链与歌词（会过期，下次播放重新解析）。 */
private fun MusicTrack.stripped(): MusicTrack = copy(
    audioUrl = null,
    lrc = null,
    loaded = false,
)
