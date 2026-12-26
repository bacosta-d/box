package com.bacosta.d.box.podcast

import android.content.ComponentName
import android.content.Context
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.bacosta.d.box.AppPlayer
import com.bacosta.d.box.PlaybackMemory
import com.bacosta.d.box.music.MusicPlaybackService
import com.bacosta.d.box.radio.RadioPlayer
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 播客播放器的进程内门面。
 *
 * ★ **与音乐工具共用同一套播放器**：不自建 MediaSessionService，
 * 而是连到 [MusicPlaybackService] 的同一个 MediaSession。这样全 App 只有一个
 * ExoPlayer、一条系统媒体通知，也避免了两个服务用同一个默认 Session ID 时
 * media3 抛 "Session ID must be unique"（曾导致进播客即闪退）。
 *
 * 服务里的 LazyUriDataSource 对「按 mediaId 查不到直链」的条目会原样用 URI 请求，
 * 播客单集的 enclosure 正是完整直链，因此直接可播，无需改服务。
 *
 * 两个门面共享同一个 player，靠 mediaId 归属做隔离：
 * 播客条目 mediaId 带 [UID_PREFIX]，音乐门面遇到非自己队列的 id 不会去换源重试，
 * 播客这边也只把属于自己队列的 id 当成当前单集。
 *
 * 界面只订阅 [state] / [current]；单集带 origin（所属订阅）与 uid，续播位置由页面写回 [PodcastStore]。
 */
object PodcastPlayer {

    const val ACTION_OPEN_PODCAST = "com.bacosta.d.box.action.OPEN_MUSIC"

    /** 播客条目的 mediaId 前缀，用于与音乐条目区分归属（音乐门面也要判断）。 */
    const val UID_PREFIX = "podcast:"

    /** 当前由播客占用播放器：媒体通知点回来时据此进播客页而不是音乐页。 */
    @Volatile
    var ownsPlayback: Boolean = false

    data class State(
        val isPlaying: Boolean = false,
        val buffering: Boolean = false,
        val positionMs: Long = 0L,
        val durationMs: Long = 0L,
        val currentIndex: Int = -1,
        val speed: Float = 1f,
        val error: String? = null,
    ) {
        val progress: Float
            get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    }

    private const val TAG = "PodcastPlayer"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** 当前播放队列（含 origin，方便页面回写续播位置）。 */
    /** [origin] 是 feed 地址（唯一键与续播回写用），[feedTitle] 是节目名（界面展示用）。 */
    data class Item(val origin: String, val episode: PodcastEpisode, val feedTitle: String = "")

    private val _current = MutableStateFlow<Item?>(null)
    val current: StateFlow<Item?> = _current.asStateFlow()

    private var queue: List<Item> = emptyList()
    private var context: Context? = null
    private var tickerStarted = false

    /** 队列与当前索引：播放器页的分页器订阅它。 */
    private val _queueState = MutableStateFlow(emptyList<Item>() to -1)
    val queueState: StateFlow<Pair<List<Item>, Int>> = _queueState.asStateFlow()

    private fun publishQueue() {
        _queueState.value = queue to currentIndexForSave
    }

    @Volatile
    private var controller: MediaController? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = sync(player)

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val mediaId = mediaItem?.mediaId ?: return
            if (!mediaId.startsWith(UID_PREFIX)) return // 音乐条目，交给音乐门面
            val uid = mediaId.removePrefix(UID_PREFIX)
            val index = queue.indexOfFirst { it.episode.uid == uid }
            if (index in queue.indices) {
                _current.value = queue[index]
                currentIndexForSave = index
                publishQueue()
            }
            controller?.let { sync(it) }
        }

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            // 音乐条目播错时不要污染播客页的状态
            if (controller?.currentMediaItem?.mediaId?.startsWith(UID_PREFIX) != true) return
            Log.w(TAG, "playback error: ${error.errorCodeName}", error)
            _state.update { it.copy(error = "播放失败：${error.errorCodeName}", buffering = false) }
        }
    }

    fun init(context: Context) {
        if (this.context != null) return
        this.context = context.applicationContext
        val app = context.applicationContext
        PlaybackMemory.init(app)
        // 与音乐工具共用同一个 MediaSession（同一个 Service / ExoPlayer / 通知）
        val token = SessionToken(app, ComponentName(app, MusicPlaybackService::class.java))
        val future = MediaController.Builder(app, token).buildAsync()
        future.addListener(
            {
                runCatching { future.get() }
                    .onSuccess { connected ->
                        controller = connected
                        connected.addListener(listener)
                        sync(connected)
                    }
                    .onFailure { Log.w(TAG, "controller 连接失败", it) }
            },
            MoreExecutors.directExecutor(),
        )
        startTicker()
    }

    /** 只记住播放列表（当前这档播客的单集队列），不记进度、不自动恢复。 */
    private fun savePlaylist() {
        if (queue.isEmpty()) return
        PlaybackMemory.save(
            PlaybackMemory.Snapshot.Podcast(
                PlaybackMemory.PodcastSnapshot(
                    items = queue.map { Triple(it.origin, it.episode, it.feedTitle) },
                    index = 0,
                    positionMs = 0L,
                    speed = _state.value.speed,
                )
            )
        )
    }

    /**
     * 从某集开始播放整份列表。startUid 为空时从第 0 集。
     * [resumePositionMs] 是该集的续播位置（页面从 PodcastStore.positions 读出传入）。
     */
    fun play(items: List<Item>, startUid: String = "", resumePositionMs: Long = 0L) {
        if (items.isEmpty()) return
        queue = items.filter { it.episode.enclosureUrl.isNotBlank() }
        if (queue.isEmpty()) return
        val startIndex = queue.indexOfFirst { it.episode.uid == startUid }.let { if (it < 0) 0 else it }
        _current.value = queue[startIndex]
        currentIndexForSave = startIndex
        publishQueue()
        val player = controller
        if (player == null) {
            _state.update { it.copy(error = "播放器尚未就绪") }
            return
        }
        ownsPlayback = true
        RadioPlayer.ownsPlayback = false
        AppPlayer.activatePodcast()
        _state.update { it.copy(error = null, buffering = true, positionMs = 0L) }
        savePlaylist()
        player.setMediaItems(queue.map { it.toMediaItem() }, startIndex, resumePositionMs.coerceAtLeast(0L))
        player.setPlaybackSpeed(_state.value.speed)
        player.prepare()
        player.play()
        sync(player)
    }

    fun togglePlayPause() {
        val player = controller ?: return
        if (player.isPlaying) player.pause() else player.play()
    }

    fun next() {
        val player = controller ?: return
        if (!player.hasNextMediaItem()) return
        player.seekToNextMediaItem()
        player.play()
    }

    /** 跳到队列中的第 [index] 集（分页器滑动切集用）。 */
    fun playAt(index: Int) {
        val player = controller ?: return
        if (index !in queue.indices) return
        currentIndexForSave = index
        _current.value = queue[index]
        publishQueue()
        player.seekTo(index, 0L)
        player.play()
    }

    fun previous() {
        val player = controller ?: return
        if (player.currentPosition > 3_000L) {
            player.seekTo(0L)
            return
        }
        if (player.hasPreviousMediaItem()) player.seekToPreviousMediaItem()
        player.play()
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs.coerceAtLeast(0L))
        _state.update { it.copy(positionMs = positionMs) }
    }

    fun skipBy(deltaMs: Long) {
        val player = controller ?: return
        player.seekTo((player.currentPosition + deltaMs).coerceAtLeast(0L))
    }

    /** 0.5x / 0.75x / 1x / 1.25x / 1.5x / 2x / 3x 循环。 */
    fun cycleSpeed() {
        val steps = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f)
        val idx = steps.indexOfFirst { it >= _state.value.speed - 0.01f }
        val next = steps[(idx + 1) % steps.size]
        _state.update { it.copy(speed = next) }
        controller?.setPlaybackSpeed(next)
    }

    /** 停掉播放并清空当前单集（关闭迷你播放条时用）。 */
    fun stop() {
        ownsPlayback = false
        AppPlayer.deactivate()
        queue = emptyList()
        currentIndexForSave = -1
        publishQueue()
        _current.value = null
        _state.value = State()
        controller?.run {
            stop()
            clearMediaItems()
        }
    }

    /** 供页面回写续播位置。传 null 表示取消登记。 */
    fun setPositionWriter(writer: ((origin: String, uid: String, positionMs: Long) -> Unit)?) {
        positionWriter = writer
    }
    private var positionWriter: ((String, String, Long) -> Unit)? = null

    private var currentIndexForSave = -1

    private fun sync(player: Player) {
        // 共享播放器已经交给音乐 / 电台时，播客页只保留自己的队列，
        // 不读取对方的播放态与进度。
        if (AppPlayer.kind.value != AppPlayer.Kind.PODCAST) {
            if (_current.value != null) _current.value = null
            if (_state.value.isPlaying || _state.value.buffering) {
                _state.update { it.copy(isPlaying = false, buffering = false) }
            }
            return
        }
        // 只同步播客自己的条目：当前不是播客在播时，把当前单集清掉，迷你条随之消失
        val mediaId = player.currentMediaItem?.mediaId
        if (mediaId == null || !mediaId.startsWith(UID_PREFIX)) {
            if (_current.value != null && player.mediaItemCount > 0 && player.currentMediaItemIndex >= 0) {
                _current.value = null
            }
            return
        }
        val uid = mediaId.removePrefix(UID_PREFIX)
        val index = queue.indexOfFirst { it.episode.uid == uid }
        if (index !in queue.indices) return
        _state.update {
            it.copy(
                isPlaying = player.isPlaying,
                buffering = player.playbackState == Player.STATE_BUFFERING,
                positionMs = player.currentPosition.coerceAtLeast(0L),
                durationMs = player.duration.takeIf { d -> d > 0L } ?: it.durationMs,
                currentIndex = index,
            )
        }
    }

    private fun startTicker() {
        if (tickerStarted) return
        tickerStarted = true
        scope.launch {
            var sinceSave = 0L
            while (true) {
                delay(500L)
                val player = controller
                if (player == null || !player.isPlaying) continue
                val mediaId = player.currentMediaItem?.mediaId ?: continue
                if (!mediaId.startsWith(UID_PREFIX)) continue
                val position = player.currentPosition.coerceAtLeast(0L)
                _state.update {
                    it.copy(
                        positionMs = position,
                        durationMs = player.duration.takeIf { d -> d > 0L } ?: it.durationMs,
                    )
                }
                // 每 10 秒把续播位置写回 PodcastStore（这是每集续播位置，独立的，
                // 与「记住上次播放」无关，保留）。不再写 PlaybackMemory。
                sinceSave += 500L
                if (sinceSave >= 10_000L) {
                    sinceSave = 0L
                    val item = queue.getOrNull(_state.value.currentIndex)
                    if (item != null && position > 0L) {
                        positionWriter?.invoke(item.origin, item.episode.uid, position)
                    }
                }
            }
        }
    }

    private fun Item.toMediaItem(): MediaItem {
        val ep = episode
        return MediaItem.Builder()
            .setUri(ep.enclosureUrl)
            // 加前缀区分归属；音乐门面按 uid 找不到它就不会去换源重试
            .setMediaId(UID_PREFIX + ep.uid)
            .setMimeType(mimeOf(ep))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(ep.title)
                    .setArtist(origin)
                    .setArtworkUri(ep.imageUrl.ifBlank { null }?.let { android.net.Uri.parse(it) })
                    .build()
            )
            .build()
    }

    private fun mimeOf(ep: PodcastEpisode): String? {
        val mime = ep.mimeType.lowercase()
        if (mime.startsWith("audio/")) return mime
        val path = ep.enclosureUrl.substringBefore('?').lowercase()
        return when {
            path.endsWith(".mp3") -> "audio/mpeg"
            path.endsWith(".m4a") || path.endsWith(".aac") || path.endsWith(".mp4") -> "audio/mp4"
            path.endsWith(".ogg") -> "audio/ogg"
            path.endsWith(".opus") -> "audio/opus"
            path.endsWith(".wav") -> "audio/wav"
            else -> null
        }
    }
}
