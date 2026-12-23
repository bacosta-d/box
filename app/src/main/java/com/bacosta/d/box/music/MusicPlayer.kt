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
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitAll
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

    /** 当前这次播放的解析任务（目标曲目 + 后台补全队列）；重新点播时取消旧的。 */
    private var resolveJob: Job? = null

    /** 播放器里的队列是否已经是完整的可播放列表（后台补全前只有当前曲目）。 */
    @Volatile
    private var playlistReady = false

    /** 正在停旧歌 / 解析目标曲目：期间忽略播放器回调，避免旧事件把新状态覆盖回去。 */
    @Volatile
    private var switching = false

    /** 恢复上次播放时，下一次真正开播要从这里接着放；普通点播为 0。 */
    private var pendingSeekMs = 0L

    /** 播放失败后已尝试过的音源（按队列下标计），全部失败就自动跳到下一首。 */
    private val triedSourcesByIndex = mutableMapOf<Int, MutableSet<MusicSource>>()

    /** 正在播放失败后的换源解析：防止同一轮错误并发重入。 */
    @Volatile
    private var recoveringUid: String? = null

    @Volatile
    private var controller: MediaController? = null

    private var tickerStarted = false

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            sync(player)
        }

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            if (switching || recoveringUid != null) return
            // 与播客共用同一个 player：当前若是播客条目在播，换源重试只能认音乐队列，
            // 直接返回，交给 PodcastPlayer 处理，别拿音乐逻辑去 replace 播客的条目。
            val currentId = controller?.currentMediaItem?.mediaId.orEmpty()
            if (currentId.startsWith(PodcastPlayer.UID_PREFIX) ||
                currentId.startsWith(RadioPlayer.UID_PREFIX)
            ) return
            Log.w(TAG, "playback error: ${error.errorCodeName}", error)
            val player = controller ?: return
            val failing = player.currentMediaItem?.mediaId.orEmpty()
            // 播放器当前可能只装了一首（后台补全前），队列索引不能直接拿播放器索引。
            val queueIdx = queue.indexOfFirst { it.uid == failing }
                .takeIf { it >= 0 } ?: queueIndex
            val failed = queue.getOrNull(queueIdx)
            if (failed == null) {
                _state.update { it.copy(error = "播放失败：${error.errorCodeName}") }
                return
            }
            recoveringUid = failed.uid
            // 记录这个来源已经失败，之后不再重试它
            val tried = triedSourcesByIndex.getOrPut(queueIdx) { mutableSetOf() }
            tried += failed.source
            _state.update { it.copy(error = "播放失败：${error.errorCodeName}，正在切换音源") }
            val gen = playGeneration
            scope.launch {
                // ★ 自动换源：按其它音源逐个解析并探测直链，跳过已经失败过的来源。
                // 全部来源都不成功（返回 null）才跳到下一首，避免一首歌卡住整队。
                val fresh = runCatching { MusicApi.fallbackFromOtherSources(failed, tried) }.getOrNull()
                // 换源期间用户又切了歌（或清空）：别动新队列，直接退出
                if (gen != playGeneration) {
                    recoveringUid = null
                    return@launch
                }
                if (fresh == null || fresh.audioUrl.isNullOrBlank()) {
                    _state.update {
                        it.copy(error = "「${failed.displayTitle}」所有音源都播放失败，已跳到下一首")
                    }
                    recoveringUid = null
                    next(auto = true)
                    return@launch
                }
                queue = queue.toMutableList().also {
                    if (queueIdx in it.indices) it[queueIdx] = fresh
                }
                publishQueue()
                if (queueIdx == queueIndex) {
                    _track.value = fresh
                    _state.update {
                        it.copy(
                            currentUid = fresh.uid,
                            error = null,
                            buffering = true,
                            positionMs = 0L,
                            durationMs = fresh.durationSec * 1000L,
                        )
                    }
                }
                savePlaylist()
                val playerIdx = player.currentMediaItemIndex
                if (playerIdx >= 0) {
                    player.replaceMediaItem(playerIdx, fresh.toMediaItem())
                } else {
                    player.setMediaItems(listOf(fresh.toMediaItem()), 0, 0L)
                    playlistReady = false
                }
                player.prepare()
                player.play()
                recoveringUid = null
            }
        }

        override fun onMediaItemTransition(
            mediaItem: androidx.media3.common.MediaItem?,
            reason: Int,
        ) {
            if (switching) return
            val uid = mediaItem?.mediaId
            // 后台补全队列前播放器里只有当前曲目，旧队列的迟到事件不能把索引改回去。
            if (!uid.isNullOrBlank() && (playlistReady || uid == _track.value?.uid)) {
                val index = queue.indexOfFirst { it.uid == uid }
                if (index in queue.indices) {
                    queueIndex = index
                    publishQueue()
                    _track.value = queue[index]
                    _state.update { it.copy(error = null) }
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
     * 先只解析并播放点中的那一首，其余曲目在后台补齐后再无感插进播放器队列：
     * 以前整队解析完才 setMediaItems，点歌后要等所有歌的网络探测 / 兜底都跑完，
     * 期间原曲一直响，表现就是「点了别的歌还在播原曲」。现在点中即还声，
     * 整队补齐后通知栏的上一首 / 下一首照常工作。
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

    /**
     * 解析一首歌：已有直链也要先探测，失效的（恢复队列里的旧链接 / 网易云 404 HTML / 酷我 410）
     * 强制重解析并换源，避免把坏链接交给 ExoPlayer 报容器解析错误；直链有效时只补歌词。
     */
    private suspend fun resolveTrack(track: MusicTrack): MusicTrack =
        runCatching { MusicApi.ensurePlayable(track) }.getOrDefault(track)

    private fun playCurrent() {
        val player = controller
        if (player == null) {
            _state.update { it.copy(error = "播放器尚未就绪") }
            return
        }
        if (queue.isEmpty()) return
        // 控制器就绪、真正要开播了，才登记为当前占用者：从播客 / 电台手里接管共享播放器。
        PodcastPlayer.ownsPlayback = false
        RadioPlayer.ownsPlayback = false
        AppPlayer.activateMusic()
        val startAt = queueIndex.coerceIn(0, queue.lastIndex)
        queueIndex = startAt
        // 用「代次」判断解析期间用户是否又切了歌。不能用 uid 列表比对：换源兜底会把
        // 网易云这类失效来源的曲目换成别的来源，uid 随之改变，旧比对会把正常的兜底
        // 结果当成「队列已变」丢弃，表现就是点了歌一直转圈却不出声（实测 2026-12）。
        // playAll / playOne / clear 每次都会 ++generation，这里记下提交时的值，解析完再比对。
        val generation = ++playGeneration
        triedSourcesByIndex.clear()  // 新的一批曲目，换源尝试记录从头来
        recoveringUid = null
        resolveJob?.cancel()
        switching = true
        playlistReady = false
        val seekMs = pendingSeekMs.coerceAtLeast(0L)
        pendingSeekMs = 0L

        // 立刻停掉旧歌：新歌解析的这 1~2 秒里不能让原曲继续响着。
        runCatching {
            player.stop()
            player.clearMediaItems()
        }

        val initial = queue.getOrNull(startAt)
        if (initial != null) {
            _track.value = initial
            _state.update {
                it.copy(
                    currentUid = initial.uid,
                    error = null,
                    isPlaying = false,
                    buffering = true,
                    positionMs = seekMs,
                    durationMs = initial.durationSec * 1000L,
                )
            }
        }
        publishQueue()

        resolveJob = scope.launch {
            val target = queue.getOrNull(startAt) ?: return@launch
            // 1) 只等点中的这一首，解析出来立刻开播
            var resolvedTarget = resolveTrack(target)
            if (generation != playGeneration) return@launch
            var targetIndex = startAt
            if (resolvedTarget.audioUrl.isNullOrBlank()) {
                // 点中的这首解析失败：退回原逻辑，整队找第一首能播的并提示跳过
                _state.update {
                    it.copy(error = "「${target.displayTitle}」解析不到播放地址，已跳过")
                }
                val all = coroutineScope {
                    queue.mapIndexed { i, track ->
                        async {
                            when {
                                i == startAt -> resolvedTarget
                                !track.audioUrl.isNullOrBlank() && track.loaded -> track
                                else -> resolveTrack(track)
                            }
                        }
                    }.awaitAll()
                }
                if (generation != playGeneration) return@launch
                val firstPlayable = all.indexOfFirst { !it.audioUrl.isNullOrBlank() }
                if (firstPlayable < 0) {
                    switching = false
                    _state.update {
                        it.copy(
                            error = "这一批歌都解析不到播放地址",
                            buffering = false,
                            isPlaying = false,
                        )
                    }
                    return@launch
                }
                queue = all
                targetIndex = firstPlayable
                queueIndex = targetIndex
                resolvedTarget = all[firstPlayable]
            } else {
                queue = queue.toMutableList().also {
                    if (startAt in it.indices) it[startAt] = resolvedTarget
                }
            }
            _track.value = resolvedTarget

            // 恢复回来的曲目只带着旧直链（loaded=false），必须逐首探测过才算解析完成：
            // 否则 allResolved 会把整队旧链接直接塞给播放器，失效的网易云 404 页到播时
            // 才炸成 UnrecognizedInputFormatException。
            val allResolved = queue.all { !it.audioUrl.isNullOrBlank() && it.loaded }
            if (allResolved) {
                // 队列里每首都有已校验的可播直链（例如已经预取过）：整队一次提交
                val idx = targetIndex.coerceIn(0, queue.lastIndex)
                player.setMediaItems(queue.map { it.toMediaItem() }, idx, seekMs)
                pendingSeekMs = 0L
                player.prepare()
                player.play()
                applyPlayMode(player)
                switching = false
                playlistReady = true
                sync(player)
                publishQueue()
                savePlaylist()
                return@launch
            }

            // 2) 先把当前这首单独装进播放器并起播
            player.setMediaItems(listOf(resolvedTarget.toMediaItem()), 0, seekMs)
            pendingSeekMs = 0L
            player.prepare()
            player.play()
            applyPlayMode(player)
            switching = false
            sync(player)
            publishQueue()
            savePlaylist()

            // 3) 后台解析其余曲目，补齐后再把队列无感插进播放器
            val snapshot = queue
            val pending = snapshot.map { it.audioUrl.isNullOrBlank() || !it.loaded }
            val resolved = coroutineScope {
                snapshot.map { track ->
                    async {
                        // 已经校验过的曲目（例如刚解析好的当前曲）不用再探测一遍
                        if (!track.audioUrl.isNullOrBlank() && track.loaded) track else resolveTrack(track)
                    }
                }.awaitAll()
            }
            if (generation != playGeneration) return@launch
            val merged = queue.mapIndexed { i, cur ->
                val orig = snapshot.getOrNull(i)
                val res = resolved.getOrNull(i)
                if (orig == null || res == null || cur.uid != orig.uid) {
                    cur
                } else if (pending.getOrElse(i) { false }) {
                    res
                } else if (cur.lrc.isNullOrBlank() && res.lrc != null) {
                    cur.copy(lrc = res.lrc)
                } else {
                    cur
                }
            }
            queue = merged
            publishQueue()

            val playable = merged.filter { !it.audioUrl.isNullOrBlank() }
            val currentId = player.currentMediaItem?.mediaId
            val currentIdx = playable.indexOfFirst { it.uid == currentId }
            if (currentIdx >= 0) {
                // 插入前后曲目不打断当前播放：加歌时临时关掉随机，避免索引顺序错位
                val shuffle = player.shuffleModeEnabled
                if (shuffle) player.shuffleModeEnabled = false
                if (currentIdx > 0) {
                    player.addMediaItems(0, playable.subList(0, currentIdx).map { it.toMediaItem() })
                }
                if (currentIdx + 1 < playable.size) {
                    player.addMediaItems(
                        currentIdx + 1,
                        playable.subList(currentIdx + 1, playable.size).map { it.toMediaItem() },
                    )
                }
                applyPlayMode(player)
            }
            playlistReady = true
            sync(player)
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
        if (AppPlayer.kind.value != AppPlayer.Kind.MUSIC || player == null ||
            player.mediaItemCount == 0 || !playlistReady
        ) {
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
        if (AppPlayer.kind.value != AppPlayer.Kind.MUSIC || player == null ||
            player.mediaItemCount == 0 || !playlistReady
        ) {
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
        // 后台队列还没补全（播放器里只有当前一首）也走重建，否则索引对不上。
        if (AppPlayer.kind.value != AppPlayer.Kind.MUSIC || !playlistReady) {
            playCurrent()
            return
        }
        val uid = queue.getOrNull(index)?.uid
        val mediaIndex = if (uid != null) {
            (0 until player.mediaItemCount).firstOrNull { player.getMediaItemAt(it).mediaId == uid }
        } else null
        if (mediaIndex == null) {
            playCurrent()
            return
        }
        player.seekTo(mediaIndex, 0L)
        player.play()
    }

    /** 停掉播放并清空当前曲目（清空队列时用）。 */
    fun clear() {
        playGeneration++  // 让正在解析的旧队列结果作废
        resolveJob?.cancel()
        resolveJob = null
        switching = false
        recoveringUid = null
        triedSourcesByIndex.clear()
        playlistReady = false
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
        if (switching) return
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
