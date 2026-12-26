package com.bacosta.d.box

import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.bacosta.d.box.core.BoxHttp
import com.bacosta.d.box.music.MusicCover
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSheetHeader
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

data class LiveChannel(
    val name: String,
    val url: String,
    val group: String,
    val logo: String,
)

data class LivePlaylist(
    val name: String,
    val url: String,
    val mirrors: List<String> = emptyList(),
)

/** 直播源缓存：订阅地址、收藏频道都按频道 URL 做键，存 SharedPreferences。 */
private class LiveStore(context: Context) {
    private val sp = context.applicationContext
        .getSharedPreferences("box_live_tv", Context.MODE_PRIVATE)

    /**
     * 订阅列表的进程内缓存。
     *
     * 之前每次 [playlists] 都要把整份 JSON 读出来重新解析，
     * 而播放页每次切台都会问一次「当前播的是哪个订阅」。缓存后只解析一次。
     */
    @Volatile
    private var playlistCache: List<LivePlaylist>? = null

    /** 收藏的进程内缓存：切台时要反复问「这个台收藏了吗」。 */
    @Volatile
    private var favoriteCache: Set<String>? = null

    private fun parseList(raw: String): List<LivePlaylist> = runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name")
                val url = o.optString("url")
                val marr = o.optJSONArray("mirrors")
                val mirrors = buildList {
                    if (marr != null) {
                        for (j in 0 until marr.length()) {
                            val m = marr.optString(j)
                            if (m.isNotBlank()) add(m)
                        }
                    }
                }
                if (name.isNotBlank() && url.isNotBlank()) add(LivePlaylist(name, url, mirrors))
            }
        }
    }.getOrDefault(emptyList())

    fun playlists(): List<LivePlaylist> {
        playlistCache?.let { return it }
        val raw = sp.getString("playlists", null)
        if (raw == null) {
            val defaults = defaultPlaylists()
            savePlaylists(defaults)
            sp.edit()
                .putInt("defaults_version", DEFAULTS_VERSION)
                .putString("last_playlist", PRIMARY.url)
                .apply()
            playlistCache = defaults
            return defaults
        }
        var list = parseList(raw)
        if (sp.getInt("defaults_version", 0) < DEFAULTS_VERSION) {
            if (list.none { it.url == PRIMARY.url || it.name == PRIMARY.name }) {
                list = listOf(PRIMARY) + list
            }
            savePlaylists(list)
            val last = sp.getString("last_playlist", "").orEmpty()
            val editor = sp.edit().putInt("defaults_version", DEFAULTS_VERSION)
            if (last.isBlank() || last in LEGACY_DEFAULT_URLS) {
                editor.putString("last_playlist", PRIMARY.url)
            }
            editor.apply()
        }
        playlistCache = list
        return list
    }

    fun savePlaylists(list: List<LivePlaylist>) {
        val arr = JSONArray()
        list.forEach {
            val mirrors = JSONArray()
            it.mirrors.forEach { m -> mirrors.put(m) }
            arr.put(
                JSONObject()
                    .put("name", it.name)
                    .put("url", it.url)
                    .put("mirrors", mirrors),
            )
        }
        sp.edit().putString("playlists", arr.toString()).apply()
        playlistCache = list
    }

    private companion object {
        const val DEFAULTS_VERSION = 2
        const val CN_URL = "https://iptv-org.github.io/iptv/countries/cn.m3u"
        const val ZHO_URL = "https://iptv-org.github.io/iptv/languages/zho.m3u"
        val LEGACY_DEFAULT_URLS = setOf(CN_URL, ZHO_URL)
        val PRIMARY = LivePlaylist(
            name = "中文综合（推荐）",
            url = "https://ghproxy.net/https://raw.githubusercontent.com/vbskycn/iptv/master/tv/iptv4.m3u",
            mirrors = listOf(
                "https://cdn.jsdelivr.net/gh/vbskycn/iptv@master/tv/iptv4.m3u",
            ),
        )

        fun defaultPlaylists(): List<LivePlaylist> = listOf(
            PRIMARY,
            LivePlaylist("iptv-org 中国", CN_URL),
            LivePlaylist("iptv-org 中文", ZHO_URL),
        )
    }

    fun favorites(): Set<String> = favoriteCache
        ?: (sp.getStringSet("favorites", emptySet())?.toSet() ?: emptySet())
            .also { favoriteCache = it }

    fun toggleFavorite(key: String): Boolean {
        val set = favorites().toMutableSet()
        val added = if (set.contains(key)) {
            set.remove(key)
            false
        } else {
            set.add(key)
            true
        }
        sp.edit().putStringSet("favorites", set).apply()
        favoriteCache = set
        return added
    }

    var lastPlaylist: String
        get() = sp.getString("last_playlist", "").orEmpty()
        set(value) = sp.edit().putString("last_playlist", value).apply()
}

private object LiveM3u {
    private val attr = Regex("""([a-zA-Z0-9_-]+)="([^"]*)"""")

    fun parse(text: String): List<LiveChannel> {
        val out = ArrayList<LiveChannel>()
        var pendingName = ""
        var pendingGroup = ""
        var pendingLogo = ""
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXTINF")) {
                val attrs = attr.findAll(line).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                pendingGroup = attrs["group-title"].orEmpty().ifBlank { "未分组" }
                pendingLogo = attrs["tvg-logo"].orEmpty()
                pendingName = line.substringAfterLast(',', "").trim()
                if (pendingName.isBlank()) pendingName = attrs["tvg-name"].orEmpty()
            } else if (!line.startsWith("#")) {
                if (pendingName.isNotBlank() && (line.startsWith("http://") || line.startsWith("https://") || line.startsWith("rtmp://"))) {
                    out.add(LiveChannel(pendingName, line, pendingGroup, pendingLogo))
                }
                pendingName = ""
                pendingGroup = ""
                pendingLogo = ""
            }
        }
        return out
    }

    suspend fun fetch(playlist: LivePlaylist): List<LiveChannel> = withContext(Dispatchers.IO) {
        var lastError: Throwable? = null
        for (url in listOf(playlist.url) + playlist.mirrors) {
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
                    .build()
                val list = BoxHttp.client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    val body = resp.body?.string() ?: error("空内容")
                    parse(body)
                }
                if (list.isNotEmpty()) return@withContext list
                lastError = IllegalStateException("订阅里没有频道")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("读取直播源失败")
    }
}

@Composable
fun LiveTvPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    val store = remember { LiveStore(context) }
    // 订阅列表要解析整份 JSON（首次还要落一次默认表），放 IO 线程读。
    var playlists by remember { mutableStateOf<List<LivePlaylist>>(emptyList()) }
    var playlistUrl by remember { mutableStateOf("") }
    var channels by remember { mutableStateOf(emptyList<LiveChannel>()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var stamp by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var group by remember { mutableStateOf("全部") }
    var onlyFav by remember { mutableStateOf(false) }
    var favorites by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) { store.playlists() to store.favorites() }
        playlists = loaded.first
        favorites = loaded.second
        val saved = store.lastPlaylist
        playlistUrl = saved.takeIf { u -> loaded.first.any { it.url == u } }
            ?: loaded.first.firstOrNull()?.url.orEmpty()
    }
    var current by remember { mutableStateOf<LiveChannel?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var newUrl by remember { mutableStateOf("") }

    LaunchedEffect(playlistUrl, stamp) {
        if (playlistUrl.isBlank()) return@LaunchedEffect
        loading = true
        error = null
        channels = emptyList()
        group = "全部"
        runCatching {
            val playlist = playlists.firstOrNull { it.url == playlistUrl }
                ?: LivePlaylist("", playlistUrl)
            LiveM3u.fetch(playlist)
        }
            .onSuccess {
                channels = it
                if (it.isEmpty()) error = "这个订阅里没有解析到频道"
            }
            .onFailure { error = it.message ?: "读取直播源失败" }
        loading = false
    }

    if (current != null) {
        LivePlayerScreen(
            channel = current!!,
            favorite = current!!.url in favorites,
            onToggleFavorite = {
                val added = store.toggleFavorite(current!!.url)
                favorites = store.favorites()
                toast(context, if (added) "已收藏频道" else "已取消收藏")
            },
            onBack = { current = null },
        )
        return
    }

    val groups = remember(channels) {
        listOf("全部") + channels.groupingBy { it.group }.eachCount()
            .entries.sortedByDescending { it.value }.map { it.key }
    }
    val shown = remember(channels, query, group, onlyFav, favorites) {
        val word = query.trim().lowercase()
        channels.filter { ch ->
            (!onlyFav || ch.url in favorites) &&
                (group == "全部" || ch.group == group) &&
                (word.isEmpty() || ch.name.lowercase().contains(word) || ch.group.lowercase().contains(word))
        }
    }

    PrismScaffold(
        title = "tv",
        subtitle = "IPTV / M3U 订阅与播放",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            PrismBarButton(onClick = { showAdd = true }) {
                MochiLucideIcon(
                    name = "plus",
                    contentDescription = "添加订阅",
                    tint = colors.onSurface,
                    size = 22.dp,
                    modifier = Modifier.size(22.dp),
                )
            }
            BoxRefreshButton(onClick = { stamp++ })
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(playlists, key = { it.url }) { p ->
                    PrismChip(
                        text = p.name,
                        selected = p.url == playlistUrl,
                        onClick = {
                            playlistUrl = p.url
                            store.lastPlaylist = p.url
                        },
                    )
                }
            }
            PrismSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = "搜索频道",
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(8.dp))
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    PrismChip(
                        text = "收藏 ${favorites.size}",
                        selected = onlyFav,
                        onClick = { onlyFav = !onlyFav },
                    )
                }
                items(groups, key = { it }) { g ->
                    PrismChip(text = g, selected = group == g, onClick = { group = g })
                }
            }
            Spacer(Modifier.height(6.dp))
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    loading -> BoxLoadingHint("正在读取直播源…")
                    error != null && channels.isEmpty() -> BoxEmptyState(
                        title = "读取失败",
                        message = error ?: "检查订阅地址或网络",
                    )
                    shown.isEmpty() -> BoxEmptyState(
                        title = "没有频道",
                        message = if (onlyFav) "在播放页点收藏，或在列表里收藏喜欢的频道" else "换个分组或关键词试试",
                    )
                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 24.dp),
                    ) {
                        itemsIndexed(shown, key = { index, ch -> "$index|${ch.url}|${ch.name}" }) { _, ch ->
                            val fav = ch.url in favorites
                            PrismListRow(
                                title = ch.name,
                                subtitle = ch.group,
                                leading = {
                                    MusicCover(
                                        url = ch.logo.ifBlank { null },
                                        size = 40.dp,
                                        corner = 10.dp,
                                    )
                                },
                                trailing = {
                                    PrismBarButton(onClick = {
                                        val added = store.toggleFavorite(ch.url)
                                        favorites = store.favorites()
                                        toast(context, if (added) "已收藏" else "已取消收藏")
                                    }) {
                                        MochiLucideIcon(
                                            name = "heart",
                                            contentDescription = "收藏",
                                            tint = if (fav) colors.primary else colors.onSurfaceVariant,
                                            size = 20.dp,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                },
                                showDivider = true,
                                onClick = { current = ch },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        PrismModalSheet(onDismissRequest = { showAdd = false }) {
            PrismSheetHeader(title = "添加直播源")
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                MochiTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    placeholder = "名称，例如 我的源",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                MochiTextField(
                    value = newUrl,
                    onValueChange = { newUrl = it },
                    placeholder = "M3U / M3U8 订阅地址（https://…）",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(14.dp))
                PrismTonalButton(
                    text = "保存并使用",
                    enabled = newUrl.trim().startsWith("http"),
                    onClick = {
                        val name = newName.trim().ifBlank { "自定义源 ${playlists.size + 1}" }
                        val url = newUrl.trim()
                        if (playlists.none { it.url == url }) {
                            playlists = playlists + LivePlaylist(name, url)
                            store.savePlaylists(playlists)
                        }
                        playlistUrl = url
                        store.lastPlaylist = url
                        newName = ""
                        newUrl = ""
                        showAdd = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun LivePlayerScreen(
    channel: LiveChannel,
    favorite: Boolean,
    onToggleFavorite: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    var playing by remember { mutableStateOf(true) }
    var buffering by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var retryTick by remember { mutableIntStateOf(0) }
    var videoAspect by remember { mutableStateOf<Float?>(null) }
    var fullscreen by remember { mutableStateOf(false) }
    var overlayVisible by remember { mutableStateOf(true) }
    val view = LocalView.current
    val activity = context as? Activity
    val window = activity?.window
    val originalOrientation = remember(activity) {
        activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
    BackHandler {
        if (fullscreen) fullscreen = false else onBack()
    }

    DisposableEffect(activity, fullscreen) {
        if (activity != null) {
            activity.requestedOrientation = if (fullscreen) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                originalOrientation
            }
        }
        onDispose {
            if (fullscreen) activity?.requestedOrientation = originalOrientation
        }
    }
    DisposableEffect(window, view, fullscreen, overlayVisible) {
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false
        val hideBars = fullscreen && !overlayVisible
        if (hideBars) {
            controller?.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {}
    }
    DisposableEffect(window, view) {
        onDispose {
            window?.let { w ->
                WindowCompat.getInsetsController(w, view).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    val player = remember {
        val dataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
            .setConnectTimeoutMs(6_000)
            .setReadTimeoutMs(10_000)
            .setAllowCrossProtocolRedirects(true)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(2_000, 20_000, 1_000, 2_000)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setLoadControl(loadControl)
            .build()
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                playing = player.playWhenReady && state != Player.STATE_ENDED
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }
            override fun onPlayerError(err: PlaybackException) {
                error = when (err.errorCode) {
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "连接超时"
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> "网络连接失败"
                    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "源地址返回错误"
                    PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "源地址不存在"
                    PlaybackException.ERROR_CODE_IO_UNSPECIFIED -> "网络读取失败"
                    PlaybackException.ERROR_CODE_DECODING_FAILED -> "解码失败"
                    else -> err.errorCodeName
                }
                buffering = false
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                val ratio = if (videoSize.width > 0 && videoSize.height > 0) {
                    videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                } else 0f
                videoAspect = ratio.takeIf { it > 0f }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(fullscreen) {
        if (fullscreen) overlayVisible = true
    }
    LaunchedEffect(error) {
        if (error != null) overlayVisible = true
    }
    LaunchedEffect(channel.url, retryTick) {
        error = null
        videoAspect = null
        buffering = true
        runCatching {
            player.setMediaItem(MediaItem.fromUri(channel.url))
            player.prepare()
            player.playWhenReady = true
        }.onFailure { error = it.message ?: "无法播放" }
    }

    Box(
        modifier = Modifier.fillMaxSize().background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            modifier = videoAspect?.let { Modifier.aspectRatio(it) } ?: Modifier.fillMaxSize(),
            factory = { ctx ->
                android.view.SurfaceView(ctx).apply {
                    keepScreenOn = true
                    player.setVideoSurfaceView(this)
                }
            },
        )
        if (fullscreen) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { overlayVisible = !overlayVisible },
            )
        }
        // 顶部返回 / 标题 / 收藏
        if (!fullscreen || overlayVisible) Row(
            modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter)
                .background(Color.Black.copy(alpha = 0.55f))
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PrismBarButton(onClick = onBack) {
                MochiLucideIcon(
                    name = "arrow-left",
                    contentDescription = "返回",
                    tint = Color.White,
                    size = 22.dp,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                Text(
                    text = channel.name,
                    style = PrismType.SubheadlineEmphasized,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (error != null) "播放失败" else if (buffering) "缓冲中…" else channel.group,
                    style = PrismType.Caption2,
                    color = Color.White.copy(alpha = 0.7f),
                )
            }
            PrismBarButton(onClick = onToggleFavorite) {
                MochiLucideIcon(
                    name = "heart",
                    contentDescription = "收藏",
                    tint = if (favorite) colors.primary else Color.White,
                    size = 22.dp,
                    modifier = Modifier.size(20.dp),
                )
            }
            PrismBarButton(onClick = {
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(channel.url))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }) {
                MochiLucideIcon(
                    name = "external-link",
                    contentDescription = "外部播放器",
                    tint = Color.White,
                    size = 22.dp,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        if (error != null) {
            Column(
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = if (error == "连接超时") "这个频道连接超时，可能已失效，换一个频道试试" else "这个频道暂时播不了（$error）",
                    style = PrismType.Body,
                    color = Color.White,
                )
                Spacer(Modifier.height(12.dp))
                PrismTonalButton(text = "重试", onClick = { retryTick++ })
            }
        }

        // 底部控制
        if (!fullscreen || overlayVisible) Row(
            modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                .background(Color.Black.copy(alpha = 0.5f))
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            PrismBarButton(onClick = {
                if (player.isPlaying) player.pause() else {
                    player.play()
                    playing = true
                }
            }) {
                MochiLucideIcon(
                    name = if (playing) "pause" else "play",
                    contentDescription = if (playing) "暂停" else "播放",
                    tint = Color.White,
                    size = 24.dp,
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(Modifier.width(16.dp))
            PrismBarButton(onClick = {
                error = null
                retryTick++
            }) {
                MochiLucideIcon(
                    name = "rotate-cw",
                    contentDescription = "重连",
                    tint = Color.White,
                    size = 22.dp,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(16.dp))
            PrismBarButton(onClick = { fullscreen = !fullscreen }) {
                MochiLucideIcon(
                    name = if (fullscreen) "minimize" else "maximize",
                    contentDescription = if (fullscreen) "退出全屏" else "全屏",
                    tint = Color.White,
                    size = 22.dp,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}
