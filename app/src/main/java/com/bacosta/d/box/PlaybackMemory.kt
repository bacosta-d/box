package com.bacosta.d.box

import android.content.Context
import com.bacosta.d.box.music.MusicSource
import com.bacosta.d.box.music.MusicTrack
import com.bacosta.d.box.music.PlayMode
import com.bacosta.d.box.podcast.PodcastEpisode
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * 上次播放的持久化快照（音乐与播客共用一份，只记当时占用播放器的那一方）。
 *
 * 只存「能重建队列」的持久字段：音乐不存会过期的 audioUrl\/lrc（重启后重新解析），
 * 播客存 enclosure 直链（稳定）与所属订阅 origin（回写续播位置用）。
 * 恢复时停在暂停态、定位到上次的进度，由用户点一下才播。
 */
object PlaybackMemory {

    private const val PREFS = "box_playback_memory"
    private const val KEY = "last"

    data class MusicSnapshot(
        val tracks: List<MusicTrack>,
        val index: Int,
        val positionMs: Long,
        val playMode: PlayMode,
    )

    data class PodcastSnapshot(
        val items: List<Triple<String, PodcastEpisode, String>>, // origin, episode, feedTitle
        val index: Int,
        val positionMs: Long,
        val speed: Float,
    )

    sealed interface Snapshot {
        data class Music(val value: MusicSnapshot) : Snapshot
        data class Podcast(val value: PodcastSnapshot) : Snapshot
    }

    private var prefs: android.content.SharedPreferences? = null

    fun init(context: Context) {
        if (prefs == null) prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    /** 序列化与落盘都在 IO 线程做，绝不阻塞调用方（ticker 跑在主线程）。 */
    private val scope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO
    )

    fun save(snapshot: Snapshot) {
        val p = prefs ?: return
        scope.launch {
            runCatching { saveNow(p, snapshot) }
        }
    }

    private fun saveNow(p: android.content.SharedPreferences, snapshot: Snapshot) {
        val root = JSONObject()
        when (snapshot) {
            is Snapshot.Music -> {
                val m = snapshot.value
                root.put("kind", "music")
                root.put("tracks", JSONArray().also { arr ->
                    m.tracks.forEach { t ->
                        arr.put(
                            JSONObject()
                                .put("uid", t.uid)
                                .put("source", t.source.id)
                                .put("songid", t.songId)
                                .put("title", t.title)
                                .put("artist", t.artist)
                                .put("album", t.album)
                                .put("cover", t.cover.orEmpty())
                                .put("durationSec", t.durationSec)
                                .put("keyword", t.keyword)
                                .put("index", t.index)
                                .put("quality", t.quality.orEmpty())
                                .put("pageUrl", t.pageUrl.orEmpty())
                                .put("badge", t.badge.orEmpty()),
                        )
                    }
                })
                root.put("index", m.index)
                root.put("positionMs", m.positionMs)
                root.put("playMode", m.playMode.name)
            }
            is Snapshot.Podcast -> {
                val pod = snapshot.value
                root.put("kind", "podcast")
                root.put("items", JSONArray().also { arr ->
                    pod.items.forEach { (origin, ep, feedTitle) ->
                        arr.put(
                            JSONObject()
                                .put("origin", origin)
                                .put("feedTitle", feedTitle)
                                .put("guid", ep.guid)
                                .put("title", ep.title)
                                .put("enclosureUrl", ep.enclosureUrl)
                                .put("durationSec", ep.durationSec)
                                .put("pubDate", ep.pubDate)
                                .put("description", ep.description)
                                .put("imageUrl", ep.imageUrl)
                                .put("mimeType", ep.mimeType)
                                .put("fileSize", ep.fileSize),
                        )
                    }
                })
                root.put("index", pod.index)
                root.put("positionMs", pod.positionMs)
                root.put("speed", pod.speed.toDouble())
            }
        }
        p.edit().putString(KEY, root.toString()).apply()
    }

    fun load(): Snapshot? {
        val raw = prefs?.getString(KEY, null) ?: return null
        if (raw.isBlank()) return null
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        return when (root.optString("kind", "")) {
            "music" -> {
                val arr = root.optJSONArray("tracks") ?: return null
                val tracks = (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val source = MusicSource.of(o.optString("source", "")) ?: return@mapNotNull null
                    val uid = o.optString("uid", "")
                    if (uid.isBlank()) return@mapNotNull null
                    MusicTrack(
                        uid = uid,
                        source = source,
                        songId = o.optString("songid", ""),
                        title = o.optString("title", ""),
                        artist = o.optString("artist", ""),
                        album = o.optString("album", ""),
                        cover = o.optString("cover", "").ifBlank { null },
                        durationSec = o.optLong("durationSec", 0L),
                        keyword = o.optString("keyword", ""),
                        index = o.optInt("index", 0),
                        quality = o.optString("quality", "").ifBlank { null },
                        pageUrl = o.optString("pageUrl", "").ifBlank { null },
                        badge = o.optString("badge", "").ifBlank { null },
                    )
                }
                if (tracks.isEmpty()) null else Snapshot.Music(
                    MusicSnapshot(
                        tracks = tracks,
                        index = root.optInt("index", 0).coerceIn(0, tracks.lastIndex),
                        positionMs = root.optLong("positionMs", 0L),
                        playMode = runCatching { PlayMode.valueOf(root.optString("playMode", "LIST")) }
                            .getOrDefault(PlayMode.LIST),
                    )
                )
            }
            "podcast" -> {
                val arr = root.optJSONArray("items") ?: return null
                val items = (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val ep = PodcastEpisode(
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
                    if (ep.enclosureUrl.isBlank()) return@mapNotNull null
                    Triple(o.optString("origin", ""), ep, o.optString("feedTitle", ""))
                }
                if (items.isEmpty()) null else Snapshot.Podcast(
                    PodcastSnapshot(
                        items = items,
                        index = root.optInt("index", 0).coerceIn(0, items.lastIndex),
                        positionMs = root.optLong("positionMs", 0L),
                        speed = root.optDouble("speed", 1.0).toFloat(),
                    )
                )
            }
            else -> null
        }
    }
}
