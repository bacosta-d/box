package com.bacosta.d.box.music

import android.content.ComponentName
import android.content.Context
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.bacosta.d.box.AppPlayer
import com.bacosta.d.box.radio.RadioPlayer
import com.bacosta.d.box.PlaybackMemory
import com.bacosta.d.box.podcast.PodcastPlayer
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 音乐播放器的进程内门面。
 *
 * 播放走 `:media3` 的 MediaSessionService（[MusicPlaybackService]），
 * 所以退到后台 / 锁屏时由系统媒体通知接管；界面只订阅这里的 [state]。
 *
 * 直链要等详情接口解析完才有（且带签名会过期），所以播到哪首才解析哪首：
 * [playCurrent] 先解析，再把带直链的 MediaItem 交给播放器。
 */
object MusicPlayer {

    private const val TAG = "MusicPlayer"

    data class State(
        val currentUid: String? = null,
        val isPlaying: Boolean = false,
        val buffering: Boolean = false,
        val positionMs: Long = 0L,
        val durationMs: Long = 0L,
        val playMode: PlayMode = PlayMode.LIST,
        val error: String? = null,
    ) {
        val progress: Float
            get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * 通知栏「回到播放器」的一次性标记。
     *
     * 音乐工具默认落在发现页，但从媒体通知点回来时语义是「回到播放器」。
     * MainActivity 消费 pendingOpenMusic 时置位，MusicPage 进页读取并清除；
     * 用一次性标记而不是常驻状态，避免普通进入音乐工具也被带到播放器。
     */
    private var openPlayerRequested = false
    fun requestOpenPlayer() { openPlayerRequested = true }
    fun consumeOpenPlayerRequest(): Boolean {
        val requested = openPlayerRequested
        openPlayerRequested = false
        return requested
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /**
     * 当前曲目（已解析出直链与歌词的那一份）。
     *
     * 界面不能拿 uid 去搜索结果里反查：结果列表里的条目还没解析过，
     * 没有直链也没有歌词，播放页会一直显示「没有歌词」。
     */
    private val _track = MutableStateFlow<MusicTrack?>(null)
    val track: StateFlow<MusicTrack?> = _track.asStateFlow()

    /** 当前播放队列（uid 顺序），用于上一首 / 下一首与歌词切换。 */
    private var queue: List<MusicTrack> = emptyList()
    private var queueIndex: Int = -1

    /** 队列与当前索引：界面订阅它来驱动分页器与播放列表，避免读缓存的旧值。 */
    private val _queueState = MutableStateFlow(emptyList<MusicTrack>() to -1)
    val queueState: StateFlow<Pair<List<MusicTrack>, Int>> = _queueState.asStateFlow()

    /** 队列或索引变化时显式发布一次，避免 setter 分两次发中间态。 */
    private fun publishQueue() {
        _queueState.value = queue to queueIndex
    }
    private var context: Context? = null

    /** 播放请求代次：每次发起播放/清空自增，用于丢弃解析期间的过期结果。 */
    private var playGeneration = 0

    /** 恢复上次播放时，下一次真正开播要从这里接着放；普通点播为 0。 */
    private var pendingSeekMs = 0L

    /** 已重试过换签名的曲目 uid，避免一首歌无限重解析。新队列提交时清空。 */
    private val retriedUids = mutableSetOf<String>()

    @Volatile
    private var controller: MediaController? = null

    private var tickerStarted = false

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            sync(player)
        }

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            // 与播客共用同一个 player：当前若是播客条目在播，换源重试只能认音乐队列，
            // 直接返回，交给 PodcastPlayer 处理，别拿音乐逻辑去 replace 播客的条目。
            val currentId = controller?.currentMediaItem?.mediaId.orEmpty()
            if (currentId.startsWith(PodcastPlayer.UID_PREFIX) ||
                currentId.startsWith(RadioPlayer.UID_PREFIX)
            ) return
            Log.w(TAG, "playback error: ${error.errorCodeName}", error)
            _state.update { it.copy(error = "播放失败：${error.errorCodeName}") }
            // ★ 直链带签名会过期：整队入队时解析的直链，轮到后面几首时往往已失效
            // （酷我 410 / QQ vkey 过期 → ERROR_CODE_IO_BAD_HTTP_STATUS）。
            // 失败先强制重解析这首歌拿一条新签名重试一次，仍失败再跳下一首。
            val player = controller
            val idx = player?.currentMediaItemIndex ?: -1
            val failed = queue.getOrNull(idx)
            if (player != null && failed != null && failed.uid !in retriedUids) {
                retriedUids += failed.uid
                val gen = playGeneration
                scope.launch {
                    val fresh = runCatching { MusicApi.ensureDetails(failed, force = true) }
                        .getOrDefault(failed)
                    // 重试期间用户又切了歌（或清空）：别动新队列，直接退出
                    if (gen != playGeneration) return@launch
                    if (fresh.audioUrl.isNullOrBlank()) {
                        next(auto = true)
                        return@launch
                    }
                    // fresh 可能来自换源、uid 不同：一并记下避免反复重试同一首
                    retriedUids += fresh.uid
                    queue = queue.toMutableList().also { if (idx in it.indices) it[idx] = fresh }
                    publishQueue()
                    _track.value = fresh
                    _state.update { it.copy(error = null) }
                    player.replaceMediaItem(idx, fresh.toMediaItem())
                    player.prepare()
                    player.play()
                }
            } else {
                // 没有可重试的曲目（或这首已重试过）：跳到下一首，不让一首卡住整队
                scope.launch {
                    delay(600)
                    next(auto = true)
                }
            }
        }

        override fun onMediaItemTransition(
            mediaItem: androidx.media3.common.MediaItem?,
            reason: Int,
        ) {
            val uid = mediaItem?.mediaId
            if (!uid.isNullOrBlank()) {
                val index = queue.indexOfFirst { it.uid == uid }
                if (index in queue.indices) {
                    queueIndex = index
                    publishQueue()
                    _track.value = queue[index]
                    savePlaylist() // 切歌时记下当前播放列表
                }
            }
            controller?.let { sync(it) }
        }
    }

    fun init(context: Context) {
        if (this.context != null) return
        this.context = context.applicationContext
        val app = context.applicationContext
        PlaybackMemory.init(app)
        // 详情缓存要早于任何 ensureDetails 可用（服务启动前界面就可能先解析）
        MusicCache.init(app)
        // 封面磁盘缓存：注入目录，重启后封面不再重新下载
        CoverCache.init(app)
        val token = SessionToken(app, ComponentName(app, MusicPlaybackService::class.java))
        // buildAsync 在 Builder 上（不是 MediaController 的静态方法）；
        // 完成回调跑在 application looper（主线程）上，直接执行即可。
        val future = MediaController.Builder(app, token).buildAsync()
        future.addListener(
            {
                runCatching { future.get() }
                    .onSuccess { connected ->
                        controller = connected
                        connected.addListener(listener)
                        sync(connected)
                        restoreLast()
                    }
                    .onFailure { Log.w(TAG, "controller 连接失败", it) }
            },
            MoreExecutors.directExecutor(),
        )
        startTicker()
    }

    /** 记住播放列表、当前曲目与进度；下次进入工具时恢复（暂停态，不自动播放）。 */
    private fun savePlaylist() {
        if (queue.isEmpty()) return
        val player = controller
        // 切歌瞬间 _state.positionMs 还是上一首的进度；能读到播放器时按当前曲目取，
        // 否则沿用状态里的值（恢复后还没装载时就是 pendingSeekMs）。
        val positionMs = if (player != null && player.mediaItemCount > 0 &&
            player.currentMediaItemIndex == queueIndex
        ) {
            player.currentPosition.coerceAtLeast(0L)
        } else {
            _state.value.positionMs.coerceAtLeast(0L)
        }
        PlaybackMemory.save(
            PlaybackMemory.Snapshot.Music(
                PlaybackMemory.MusicSnapshot(
                    // 直链一起存：升级 / 重启后恢复的队列可以直接开播，
                    // 不用把整队重新联网解析一遍；过期由 onPlayerError 重签名兜底。
                    tracks = queue.map { it.copy(lrc = null) },
                    index = queueIndex.coerceAtLeast(0),
                    positionMs = positionMs,
                    playMode = _state.value.playMode,
                )
            )
        )
    }

    /**
     * 恢复上次的队列与当前曲目（只恢复界面状态，不动共享播放器）。
     *
     * 真正开播仍由用户点播放触发：那时 [playCurrent] 会先用缓存/网络解析直链，
     * 再从 [pendingSeekMs] 接着放。这样不会因为进入工具就抢占播客/电台的播放。
     */
    private fun restoreLast() {
        if (queue.isNotEmpty()) return
        scope.launch {
            val snap = withContext(Dispatchers.IO) {
                (PlaybackMemory.load() as? PlaybackMemory.Snapshot.Music)?.value
            } ?: return@launch
            if (queue.isNotEmpty()) return@launch
            val tracks = snap.tracks
            if (tracks.isEmpty()) return@launch
            queue = tracks
            queueIndex = snap.index.coerceIn(0, tracks.lastIndex)
            publishQueue()
            _track.value = queue.getOrNull(queueIndex)
            pendingSeekMs = snap.positionMs.coerceAtLeast(0L)
            _state.update {
                it.copy(
                    playMode = snap.playMode,
                    positionMs = pendingSeekMs,
                    durationMs = _track.value?.durationSec?.let { sec -> sec * 1000L } ?: 0L,
                )
            }
        }
    }

    /**
     * 供服务端的懒解析数据源调用：按 mediaId 找已解析好的直链。
     *
     * 队列里的曲目在 [playAll] 时已经并发解析过，所以这里通常直接命中；
     * 命中不了就返回 null，让播放器报一次错并跳到下一首。
     */
    fun resolveUri(uri: android.net.Uri): android.net.Uri? {
        val uid = uri.toString()
        val track = queue.firstOrNull { it.uid == uid } ?: return null
        val url = track.audioUrl?.takeIf { it.isNotBlank() } ?: return null
        return android.net.Uri.parse(url)
    }

    /**
     * 播放地址 → 稳定的音频缓存键（歌曲 uid）。
     *
     * 直链带签名，重新解析一次 URL 就会变；CacheDataSource 默认按 URL 做键，
     * 一换签名整首歌都要重新下载。这里把 URL 映射回 uid，让缓存片段跟着歌走，
     * 升级或重新解析后仍能命中。
     */
    fun cacheKeyFor(uri: android.net.Uri): String? {
        val url = uri.toString()
        return queue.firstOrNull { it.audioUrl == url }?.uid
    }

    /**
     * 播放一批曲目，从 [startIndex] 开始。
     *
     * 整队都交给播放器（`setMediaItems`），这样通知栏才知道「有下一首」，
     * 上一首 / 下一首也由播放器自己按播放模式算，不用界面维护索引。
     * 直链在入队前并发解析好，没解析出来的曲子会被跳过。
     */
    fun playAll(tracks: List<MusicTrack>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        pendingSeekMs = 0L
        // 与播客共用通知：现在轮到音乐占用播放器
        PodcastPlayer.ownsPlayback = false
        // 搜索结果 / 多页加载可能出现同一首歌（同 uid）多条；Pager 用 uid 做 key，
        // 重复 key 会直接抛 IllegalArgumentException 让 App 崩溃。这里先按 uid 去重。
        val selected = tracks.getOrNull(startIndex)
        val unique = tracks.distinctBy { it.uid }
        queue = unique
        queueIndex = selected?.let { s -> unique.indexOfFirst { it.uid == s.uid } }
            ?.takeIf { it >= 0 }
            ?: startIndex.coerceIn(0, unique.lastIndex)
        publishQueue()
        savePlaylist()
        playCurrent()
    }

    /** 播放单曲（保持当前队列不变，只把这一首插到当前位置）。 */
    fun playOne(track: MusicTrack) {
        pendingSeekMs = 0L
        PodcastPlayer.ownsPlayback = false
        // 顺手把历史队列里可能残留的重复项清掉
        val base = queue.distinctBy { it.uid }
        val existing = base.indexOfFirst { it.uid == track.uid }
        queue = if (existing >= 0) base else base + track
        queueIndex = if (existing >= 0) existing else queue.lastIndex
        publishQueue()
        savePlaylist()
        playCurrent()
    }

    private fun playCurrent() {
        val player = controller
        if (player == null) {
            _state.update { it.copy(error = "播放器尚未就绪") }
            return
        }
        // 控制器就绪、真正要开播了，才登记为当前占用者：从播客 / 电台手里接管共享播放器。
        PodcastPlayer.ownsPlayback = false
        RadioPlayer.ownsPlayback = false
        AppPlayer.activateMusic()
        val startAt = queueIndex
        // 用「代次」判断解析期间用户是否又切了歌。不能用 uid 列表比对：换源兜底会把
        // 网易云这类失效来源的曲目换成别的来源，uid 随之改变，旧比对会把正常的兜底
        // 结果当成「队列已变」丢弃，表现就是点了歌一直转圈却不出声（实测 2026-12）。
        // playAll / playOne / clear 每次都会 ++generation，这里记下提交时的值，解析完再比对。
        val generation = ++playGeneration
        retriedUids.clear()  // 新的一批曲目，重试计数从头来
        val submitQueue = queue
        _state.update { it.copy(error = null, buffering = true, positionMs = 0L) }

        scope.launch {
            // 直链要先解析出来再入队：详情接口是网络请求，不能在播放器线程上等。
            // 并发解析（每首 4 个来源里挑一个），整队通常一两秒内就绪。
            val resolved = coroutineScope {
                submitQueue.map { track ->
                    async {
                        // 已有直链（上次播放恢复的队列，或本次进程里解析过）就直接用：
                        // 详情缓存命中也要读一遍文件，没命中的歌更会联网把整队开播卡住。
                        // 直链真过期时播放器报错，onPlayerError 会强制重解析换新签名。
                        if (!track.audioUrl.isNullOrBlank()) {
                            // 只从本地缓存补回歌词，不再联网探测直链
                            val cached = runCatching { MusicApi.cachedDetails(track) }.getOrNull()
                            if (track.lrc.isNullOrBlank() && cached?.lrc != null) {
                                track.copy(lrc = cached.lrc)
                            } else {
                                track
                            }
                        } else {
                            runCatching { MusicApi.ensureDetails(track) }.getOrDefault(track)
                        }
                    }
                }.map { it.await() }
            }
            // 解析期间用户又发起了一次播放（或清空），丢弃这次的过期结果
            if (generation != playGeneration) return@launch
            queue = resolved

            val playable = resolved.filter { !it.audioUrl.isNullOrBlank() }
            if (playable.isEmpty()) {
                _state.update { it.copy(error = "这一批歌都解析不到播放地址", buffering = false) }
                return@launch
            }
            // 目标曲目解析失败时退到第一首能播的
            val wanted = resolved.getOrNull(startAt)
            val startIndex = if (wanted != null && !wanted.audioUrl.isNullOrBlank()) {
                playable.indexOfFirst { it.uid == wanted.uid }
            } else {
                0
            }
            if (wanted != null && wanted.audioUrl.isNullOrBlank()) {
                _state.update { it.copy(error = "「${wanted.displayTitle}」解析不到播放地址，已跳过") }
            }
            _track.value = playable.getOrNull(startIndex)

            player.setMediaItems(
                playable.map { it.toMediaItem() },
                startIndex.coerceAtLeast(0),
                pendingSeekMs.coerceAtLeast(0L),
            )
            pendingSeekMs = 0L
            player.prepare()
            player.play()
            applyPlayMode(player)
            sync(player)
            // 解析出的直链立刻落盘：下次开工具（尤其升级后）不用再把整队重新联网解析
            savePlaylist()
        }
    }

    fun togglePlayPause() {
        // 音乐页的播放键在播客 / 电台占用播放器时，应把音乐接管回来，
        // 不能直接 toggle 共享 ExoPlayer（那会暂停 / 继续播客）。
        // 刚恢复的队列还没装载进播放器（mediaItemCount == 0）时也要走一次 playCurrent。
        val player = controller ?: return
        if (AppPlayer.kind.value != AppPlayer.Kind.MUSIC || player.mediaItemCount == 0) {
            if (queue.isEmpty()) return
            playCurrent()
            return
        }
        if (player.isPlaying) {
            player.pause()
            savePlaylist() // 暂停时记下进度
        } else {
            player.play()
        }
    }

    /** 上一首 / 下一首交给播放器自己处理（它知道队列与播放模式）。 */
    fun next(auto: Boolean = false) {
        val player = controller
        if (AppPlayer.kind.value != AppPlayer.Kind.MUSIC || player == null || player.mediaItemCount == 0) {
            if (queue.isEmpty()) return
            val nextIndex = if (queueIndex + 1 in queue.indices) queueIndex + 1 else 0
            queueIndex = nextIndex
            pendingSeekMs = 0L
            publishQueue()
            playCurrent()
            return
        }
        if (!player.hasNextMediaItem()) return
        player.seekToNextMediaItem()
        player.play()
    }

    fun previous() {
        val player = controller
        if (AppPlayer.kind.value != AppPlayer.Kind.MUSIC || player == null || player.mediaItemCount == 0) {
            if (queue.isEmpty()) return
            val prevIndex = (queueIndex - 1).coerceAtLeast(0)
            queueIndex = prevIndex
            pendingSeekMs = 0L
            publishQueue()
            playCurrent()
            return
        }
        // 播过 3 秒就回到开头，否则才退到上一首（主流播放器的手感）
        if (player.currentPosition > 3_000L) {
            player.seekTo(0L)
            return
        }
        if (player.hasPreviousMediaItem()) player.seekToPreviousMediaItem()
        player.play()
    }

    fun seekTo(positionMs: Long) {
        // 不能把音乐页的进度条 seek 到共享 ExoPlayer 当前正在播的播客 / 电台上。
        if (AppPlayer.kind.value != AppPlayer.Kind.MUSIC) return
        controller?.seekTo(positionMs.coerceAtLeast(0L))
        _state.update { it.copy(positionMs = positionMs) }
    }

    fun cyclePlayMode() {
        val next = when (_state.value.playMode) {
            PlayMode.LIST -> PlayMode.SINGLE
            PlayMode.SINGLE -> PlayMode.SHUFFLE
            PlayMode.SHUFFLE -> PlayMode.LIST
        }
        _state.update { it.copy(playMode = next) }
        controller?.let { applyPlayMode(it) }
    }

    /**
     * 把界面上的播放模式落到 ExoPlayer 上。
     *
     * 列表循环 / 单曲循环用 repeatMode，随机用 shuffleModeEnabled；
     * 单曲循环时播放器自己在播完时重播，不需要界面再插一手。
     */
    private fun applyPlayMode(player: Player) {
        val mode = _state.value.playMode
        player.repeatMode = if (mode == PlayMode.SINGLE) {
            Player.REPEAT_MODE_ONE
        } else {
            Player.REPEAT_MODE_ALL
        }
        player.shuffleModeEnabled = mode == PlayMode.SHUFFLE
    }

    /** 外部（例如下载时）请求当前曲目的元信息。 */
    fun currentTrack(): MusicTrack? = queue.getOrNull(queueIndex)

    /** 当前队列（已解析过直链的顺序），播放器页的队列面板与滑动切歌要用。 */
    fun queue(): List<MusicTrack> = queue

    /** 当前曲目在队列里的位置；队列为空时为 -1。 */
    fun queueIndex(): Int = queueIndex

    /**
     * 跳到队列里的第 [index] 首。
     *
     * 整队已经在播放器里，所以直接 seek；单首循环模式下 seek 会被播放器的
     * repeatMode 接管（仍会切过去，只是播完会重复这一首）。
     */
    fun playAt(index: Int) {
        val player = controller ?: return
        if (index !in queue.indices) return
        // seekTo 是异步的：此时 player.currentMediaItem 还是旧的，
        // 绝不能调 sync()（它会从播放器反查索引，把这里刚设的覆盖回旧曲目）。
        queueIndex = index
        publishQueue()
        _track.value = queue.getOrNull(index)
        _state.update {
            it.copy(
                currentUid = queue.getOrNull(index)?.uid,
                error = null,
                buffering = true,
                positionMs = 0L,
                durationMs = 0L,
            )
        }
        // 滑动切歌时如果播客 / 电台仍占着共享播放器，先重建成音乐队列，
        // 否则 seekTo(index) 会落到播客的队列上（用户看到的是播客被切集）。
        if (AppPlayer.kind.value != AppPlayer.Kind.MUSIC) {
            playCurrent()
            return
        }
        player.seekTo(index, 0L)
        player.play()
    }

    /** 停掉播放并清空当前曲目（清空队列时用）。 */
    fun clear() {
        playGeneration++  // 让正在解析的旧队列结果作废
        PlaybackMemory.clear()  // 清空后下次进入不再恢复旧队列
        queue = emptyList()
        queueIndex = -1
        publishQueue()
        _track.value = null
        _state.value = State(playMode = _state.value.playMode)
        controller?.run {
            stop()
            clearMediaItems()
        }
    }

    private fun sync(player: Player) {
        // 共享播放器由播客 / 电台占用时，音乐页只保留自己的曲目与暂停态，
        // 不读取对方的 isPlaying / position / buffering。
        if (AppPlayer.kind.value != AppPlayer.Kind.MUSIC) {
            if (_state.value.isPlaying || _state.value.buffering) {
                _state.update { it.copy(isPlaying = false, buffering = false) }
            }
            return
        }
        val duration = player.duration.takeIf { it > 0L } ?: 0L
        val uid = player.currentMediaItem?.mediaId
        // 注意：这里不再从播放器反写 queueIndex / _track。
        // seekTo 异步，切歌后立刻 sync 读到的是旧曲目，会把索引覆盖回去
        // （表现为「翻页了但播的还是第一首」）。曲目切换统一由
        // onMediaItemTransition 处理，那才是播放器真正切过去的时机。
        _state.update {
            it.copy(
                currentUid = uid ?: it.currentUid,
                isPlaying = player.isPlaying,
                buffering = player.playbackState == Player.STATE_BUFFERING,
                positionMs = player.currentPosition.coerceAtLeast(0L),
                durationMs = duration,
            )
        }
    }

    /** 进度每 500ms 同步一次；播放位置在播放器线程上，读它很便宜。 */
    private fun startTicker() {
        if (tickerStarted) return
        tickerStarted = true
        scope.launch {
            var saveTick = 0
            while (true) {
                delay(500L)
                val player = controller ?: continue
                if (!player.isPlaying) continue
                _state.update { it.copy(positionMs = player.currentPosition.coerceAtLeast(0L)) }
                // 每 10 秒把进度落盘一次，进程被杀也能续上
                if (++saveTick >= 20) {
                    saveTick = 0
                    savePlaylist()
                }
            }
        }
    }
}
