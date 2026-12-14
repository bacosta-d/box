package com.bacosta.d.box.radio

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.bacosta.d.box.AppPlayer
import com.bacosta.d.box.music.MusicPlaybackService
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * 在线电台的进程内播放器门面。
 *
 * 与音乐 / 播客共用同一个 [MusicPlaybackService]（同一个 ExoPlayer、同一条系统通知），
 * 靠 mediaId 前缀 [UID_PREFIX] 区分归属：音乐门面遇到非自己队列的 id 不会换源重试，
 * 本门面也只把带此前缀的条目当成电台。这样全 App 始终只有一个播放器实例。
 *
 * 电台是直播流，没有总时长 / 进度 / 倍速，所以状态只有播放中、缓冲中与错误。
 */
object RadioPlayer {

    const val UID_PREFIX = "radio:"

    /** 媒体通知点回来时据此进电台页而不是音乐 / 播客页。 */
    @Volatile
    var ownsPlayback: Boolean = false

    data class State(
        val isPlaying: Boolean = false,
        val buffering: Boolean = false,
        val error: String? = null,
    )

    private const val TAG = "RadioPlayer"

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val _current = MutableStateFlow<RadioStation?>(null)
    val current: StateFlow<RadioStation?> = _current.asStateFlow()

    @Volatile
    private var controller: MediaController? = null

    @Volatile
    private var lastStation: RadioStation? = null

    /** 每次显式 play 只自动重连一次，避免流失效时无限重试。 */
    @Volatile
    private var retryLeft = 0

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = sync(player)

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            // 非电台条目报错时不要污染电台页状态
            if (controller?.currentMediaItem?.mediaId?.startsWith(UID_PREFIX) != true) return
            Log.w(TAG, "playback error: ${error.errorCodeName}", error)
            val station = lastStation
            // 直播流偶尔会断一下，IO 错误自动重连一次再报失败
            if (retryLeft > 0 && station != null && error.errorCodeName.startsWith("ERROR_CODE_IO_")) {
                retryLeft = 0
                Log.w(TAG, "radio IO error, retry once: ${error.errorCodeName}")
                controller?.run {
                    setMediaItems(listOf(station.toMediaItem()), 0, 0L)
                    prepare()
                    play()
                }
                _state.update { it.copy(buffering = true, error = null, isPlaying = false) }
                return
            }
            _state.update {
                it.copy(error = "播放失败：${error.errorCodeName}", buffering = false, isPlaying = false)
            }
        }
    }

    fun init(context: Context) {
        if (controller != null) return
        val app = context.applicationContext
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
    }

    /** 开始播放一台电台。流地址已在 [RadioApi] 解析阶段校验过，直接交给播放器。 */
    fun play(station: RadioStation, store: RadioStore? = null) {
        val player = controller
        if (player == null) {
            _state.update { it.copy(error = "播放器尚未就绪") }
            return
        }
        ownsPlayback = true
        AppPlayer.activateRadio()
        store?.saveLast(station)
        lastStation = station
        retryLeft = 1
        _current.value = station
        _state.update { it.copy(error = null, buffering = true) }

        player.setMediaItems(listOf(station.toMediaItem()), 0, 0L)
        player.setPlaybackSpeed(1f)
        player.prepare()
        player.play()
        sync(player)

        // 上报点击，帮公开目录统计热度；异步，失败无感。
        RadioApi.notifyOpen(station.uuid)
    }

    fun togglePlayPause() {
        val player = controller ?: return
        if (player.isPlaying) player.pause() else player.play()
    }

    /** 关闭播放并清空当前台（面板 / 页面上的关闭按钮）。 */
    fun stop() {
        ownsPlayback = false
        AppPlayer.deactivate()
        lastStation = null
        retryLeft = 0
        _current.value = null
        _state.value = State()
        controller?.run {
            stop()
            clearMediaItems()
        }
    }

    private fun sync(player: Player) {
        val mediaId = player.currentMediaItem?.mediaId
        if (mediaId == null || !mediaId.startsWith(UID_PREFIX)) {
            // 当前不是电台在播：清掉当前台，面板上的电台卡片随之消失
            if (_current.value != null) _current.value = null
            if (_state.value.isPlaying || _state.value.buffering) {
                _state.update { it.copy(isPlaying = false, buffering = false) }
            }
            return
        }
        _state.update {
            it.copy(
                isPlaying = player.isPlaying,
                buffering = player.playbackState == Player.STATE_BUFFERING,
            )
        }
    }

    private fun RadioStation.toMediaItem(): MediaItem = MediaItem.Builder()
        .setUri(streamUrl)
        .setMediaId(UID_PREFIX + uid)
        .setMimeType(mimeOf(streamUrl))
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(name)
                .setArtist(subtitle)
                .setArtworkUri(favicon.ifBlank { null }?.let { Uri.parse(it) })
                .build(),
        )
        .build()

    private fun mimeOf(url: String): String? {
        val path = url.substringBefore('?').lowercase()
        return when {
            path.endsWith(".mp3") -> "audio/mpeg"
            path.endsWith(".m4a") || path.endsWith(".aac") -> "audio/mp4"
            path.endsWith(".ogg") -> "audio/ogg"
            path.endsWith(".opus") -> "audio/opus"
            path.endsWith(".m3u8") -> MimeTypes.APPLICATION_M3U8
            else -> null
        }
    }
}
