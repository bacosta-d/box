package com.bacosta.d.box

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.PlaylistRemove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bacosta.d.box.music.MusicApi
import com.bacosta.d.box.music.MusicCover
import com.bacosta.d.box.music.MusicLibrary
import com.bacosta.d.box.music.MusicPlayer
import com.bacosta.d.box.music.MusicPlayerScreen
import com.bacosta.d.box.music.MusicSearchHeader
import com.bacosta.d.box.music.MusicSource
import com.bacosta.d.box.music.MusicTrack
import com.bacosta.d.box.music.ShareImporter
import com.bacosta.d.box.music.SharePlaylistParser
import com.bacosta.d.box.music.parseLrc
import io.github.prism.ui.ListInset
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.LocalPrismSurface
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismEmptyState
import io.github.prism.ui.PrismHairline
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismMetrics
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismSheetHeader
import io.github.prism.ui.PrismSheetNote
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import io.github.prism.ui.squircle
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 音乐工具：CharlesPikachu/musicsquare 的原生实现。
 *
 * 上游是一个纯前端单页站（搜索、播放、歌词、歌单、收藏、导出导入），
 * 这里把同一套功能搬进 box：
 *
 * - 默认页就是**发现页**（榜单 + 搜索），播放器 / 收藏 / 歌单是二级页；
 * - 搜索 / 详情走 [MusicApi]（四个平台并发 + 交错合并）；
 * - 播放走 ExoPlayer + MediaSession（后台可播、通知栏可控）；
 * - 下载交给 box 自己的下载器（`SystemDownload`），落到公共下载目录；
 * - 界面按 box 的 prism 规范重写（上游是皮卡丘霓虹主题，这里不沿用）。
 */
private enum class MusicView { PLAYER, DISCOVER, SEARCH, LIBRARY }

@Composable
fun MusicPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    val library = remember { MusicLibrary(context) }

    LaunchedEffect(Unit) { MusicPlayer.init(context) }
    val player by MusicPlayer.state.collectAsStateWithLifecycle()
    // 播放页要的是「已解析」的那一份：只有它带直链与歌词
    val currentTrack by MusicPlayer.track.collectAsStateWithLifecycle()

    var view by remember { mutableStateOf(MusicView.DISCOVER) }

    // 播放页整屏莫奈渐变：封面主色 → 渐变 Brush + 白字配色。
    val playerCover = currentTrack?.cover
    val playerSeed by produceState<Color?>(
        initialValue = CoverMonet.cachedSeed(playerCover),
        playerCover,
    ) {
        value = CoverMonet.loadSeed(playerCover)
    }
    val playerBrush = remember(playerSeed, colors.dark) {
        CoverMonet.gradient(playerSeed, colors.dark)
    }
    val playerColors = remember(playerSeed, colors.dark, playerBrush) {
        val seed = playerSeed
        if (seed == null || playerBrush == null) colors
        else CoverMonet.whiteInkScheme(seed, colors.dark)
    }
    val playerBackground = playerBrush.takeIf { view == MusicView.PLAYER }
    val topBarColors = if (playerBackground != null) playerColors else colors

    // 默认落在发现页；仅当从通知栏点回来时（MainActivity 置的一次性标记）切到播放器。
    LaunchedEffect(Unit) {
        if (MusicPlayer.consumeOpenPlayerRequest()) view = MusicView.PLAYER
    }

    // 搜索状态
    var keyword by remember { mutableStateOf("") }
    var sources by remember { mutableStateOf(MusicSource.entries.toSet()) }
    var searching by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var page by remember { mutableIntStateOf(1) }
    var noMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<MusicTrack>>(emptyList()) }

    // 收藏与歌单
    var libraryTab by remember { mutableIntStateOf(0) }
    var favorites by remember { mutableStateOf(library.favorites()) }
    var playlists by remember { mutableStateOf(library.playlists()) }
    var playlistIndex by remember { mutableIntStateOf(0) }
    var showNewPlaylist by remember { mutableStateOf(false) }
    var newPlaylistMode by remember { mutableIntStateOf(0) }
    var newPlaylistName by remember { mutableStateOf("") }
    var pendingDeletePlaylist by remember { mutableStateOf<MusicLibrary.Playlist?>(null) }
    var actionTrack by remember { mutableStateOf<MusicTrack?>(null) }
    var showQueue by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var importNote by remember { mutableStateOf<String?>(null) }
    // 歌单解析：粘贴分享链接
    var shareText by remember { mutableStateOf("") }
    var parsing by remember { mutableStateOf(false) }
    var parseNote by remember { mutableStateOf<String?>(null) }
    var parseProgress by remember { mutableStateOf("") }

    val listState = rememberLazyListState()
    val lyrics = remember(currentTrack?.uid, currentTrack?.lrc) {
        parseLrc(currentTrack?.lrc)
    }
    // 队列读自播放器（解析完直链后条目会被替换），currentTrack 变化时重取
    // 订阅播放器的队列状态：切歌后分页器要拿到最新的索引，不能用 remember 缓存旧值
    val queuePair by MusicPlayer.queueState.collectAsStateWithLifecycle()
    val queue = queuePair.first
    val queueIndex = queuePair.second

    fun reloadLibrary() {
        favorites = library.favorites()
        playlists = library.playlists()
        if (playlistIndex > playlists.lastIndex) playlistIndex = 0
    }

    fun search(reset: Boolean) {
        val kw = keyword.trim()
        if (kw.isEmpty()) {
            error = "先输入歌名或歌手"
            return
        }
        if (sources.isEmpty()) {
            error = "至少打开一个音乐来源"
            return
        }
        scope.launch {
            if (reset) {
                searching = true
                page = 1
                noMore = false
                results = emptyList()
            } else {
                if (noMore) return@launch
                loadingMore = true
            }
            error = null
            val next = if (reset) page else page + 1
            val list = if (reset) {
                MusicApi.search(kw, sources)
            } else {
                MusicApi.searchMore(kw, sources, next)
            }
            if (reset) {
                results = list
            } else {
                val known = results.map { it.uid }.toSet()
                val fresh = list.filterNot { it.uid in known }
                results = results + fresh
                if (fresh.isEmpty()) noMore = true
                page = next
            }
            if (reset && list.isEmpty()) error = "没有搜到结果，换个关键词或来源再试"
            searching = false
            loadingMore = false
        }
    }

    // 歌单导入：选一个 JSON 文件（上游 musicsquare 导出的或本工具导出的都认）
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            importing = true
            importNote = null
            val outcome = runCatching {
                val text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        input.readBytes().toString(Charsets.UTF_8)
                    } ?: throw IllegalStateException("读不到这个文件")
                }
                library.importJson(text)
            }
            importing = false
            outcome.onSuccess { result ->
                reloadLibrary()
                libraryTab = 1
                showNewPlaylist = false
                importNote = "新增 ${result.addedPlaylists} 个歌单、${result.addedTracks} 首歌、" +
                    "${result.addedFavorites} 首收藏"
                toast(context, "导入完成")
            }.onFailure {
                importNote = it.message ?: "导入失败"
                toast(context, "导入失败")
            }
        }
    }

    /**
     * 歌单解析：粘贴的分享链接 → 歌名 + 歌手 → 去四个来源搜 → 建成歌单。
     *
     * 搜不到的歌直接跳过（用户要求不用完全匹配），最后在歌单页说明跳过了几首。
     */
    fun parseShare() {
        val text = shareText.trim()
        if (text.isEmpty()) {
            parseNote = "先粘贴歌单分享链接"
            return
        }
        if (parsing) return
        scope.launch {
            parsing = true
            parseNote = null
            parseProgress = "正在解析链接…"
            val outcome = runCatching {
                val parsed = SharePlaylistParser.parse(text)
                parseProgress = "已解析 ${parsed.count} 首，正在各平台匹配…"
                val result = ShareImporter.import(parsed) { done, total ->
                    parseProgress = "匹配中 $done / $total"
                }
                val created = library.createPlaylist(result.playlistName)
                result.matched.forEach { library.addToPlaylist(created.id, it) }
                reloadLibrary()
                playlistIndex = playlists.lastIndex.coerceAtLeast(0)
                result
            }
            parsing = false
            parseProgress = ""
            outcome.onSuccess { result ->
                libraryTab = 1
                showNewPlaylist = false
                shareText = ""
                importNote = "已从${result.platform}解析「${result.playlistName}」：" +
                    "匹配到 ${result.matched.size} 首" +
                    if (result.skipped > 0) "，${result.skipped} 首没找到已跳过" else ""
                toast(context, "歌单解析完成")
            }.onFailure {
                parseNote = it.message ?: "解析失败"
                toast(context, "解析失败")
            }
        }
    }

    fun toggleFavorite(track: MusicTrack) {
        val added = library.toggleFavorite(track)
        reloadLibrary()
        toast(context, if (added) "已加入收藏" else "已从收藏移除")
    }

    fun download(track: MusicTrack) {
        scope.launch {
            val resolved = MusicApi.ensureDetails(track)
            val url = resolved.audioUrl
            if (url.isNullOrBlank()) {
                toast(context, "解析不到下载地址")
                return@launch
            }
            val ext = when {
                url.contains(".flac", true) -> "flac"
                url.contains(".ogg", true) -> "ogg"
                url.contains(".m4a", true) -> "m4a"
                else -> "mp3"
            }
            val name = "${resolved.displayTitle} - ${resolved.displayArtist}.$ext"
            SystemDownload.file(context, url, name, SystemDownload.Sub.MUSIC)
            toast(context, "已加入下载中心")
        }
    }

    // 发现页是根页：二级页（播放器 / 搜索 / 歌单）的返回键先回发现页
    BackHandler {
        if (view == MusicView.DISCOVER) onBack() else view = MusicView.DISCOVER
    }

    val title = when (view) {
        MusicView.PLAYER -> "音乐"
        MusicView.DISCOVER -> "发现音乐"
        MusicView.SEARCH -> "搜索"
        MusicView.LIBRARY -> "歌单与收藏"
    }
    val subtitle = when (view) {
        MusicView.PLAYER -> currentTrack?.let { "${it.displayTitle} · ${it.displayArtist}" }
            ?: "搜索、播放与下载"
        MusicView.DISCOVER -> "网易云榜单 · 四平台搜索"
        MusicView.SEARCH -> if (results.isEmpty()) "网易云、QQ、酷我、JOOX" else "${results.size} 首结果"
        MusicView.LIBRARY -> "${favorites.size} 首收藏 · ${playlists.size} 个歌单"
    }

    PrismScaffold(
        title = title,
        subtitle = subtitle,
        leading = { BoxBackGlyph() },
        leadingOnClick = { if (view == MusicView.DISCOVER) onBack() else view = MusicView.DISCOVER },
        background = playerBackground,
        transparentBar = playerBackground != null,
        barColors = if (playerBackground != null) playerColors else null,
        actions = {
            if (view != MusicView.PLAYER) {
                PrismBarButton(onClick = { view = MusicView.PLAYER }) {
                    Icon(
                        Icons.Rounded.MusicNote,
                        contentDescription = "播放器",
                        tint = topBarColors.onSurface,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            // 播放器页右上角只保留「歌单与收藏」，不显示发现与搜索。
            if (view != MusicView.PLAYER && view != MusicView.DISCOVER) {
                PrismBarButton(onClick = { view = MusicView.DISCOVER }) {
                    Icon(
                        Icons.Rounded.Explore,
                        contentDescription = "发现音乐",
                        tint = topBarColors.onSurface,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            if (view != MusicView.PLAYER && view != MusicView.SEARCH) {
                PrismBarButton(onClick = { view = MusicView.SEARCH }) {
                    Icon(
                        Icons.Rounded.Search,
                        contentDescription = "搜索",
                        tint = topBarColors.onSurface,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            if (view != MusicView.LIBRARY) {
                PrismBarButton(onClick = {
                    reloadLibrary()
                    view = MusicView.LIBRARY
                }) {
                    Icon(
                        Icons.Rounded.PlaylistAdd,
                        contentDescription = "歌单与收藏",
                        tint = topBarColors.onSurface,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        },
    ) { padding ->
        val top = padding.calculateTopPadding()
        CompositionLocalProvider(
            LocalPrismColors provides if (playerBackground != null) playerColors else colors,
        ) {
        when (view) {
            MusicView.PLAYER -> {
                MusicPlayerScreen(
                    track = currentTrack,
                    state = player,
                    favorite = currentTrack?.let { t -> favorites.any { it.uid == t.uid } } == true,
                    lyrics = lyrics,
                    queue = queue,
                    queueIndex = queueIndex,
                    onSearch = { view = MusicView.SEARCH },
                    onToggle = { MusicPlayer.togglePlayPause() },
                    onNext = { MusicPlayer.next() },
                    onPrevious = { MusicPlayer.previous() },
                    onSeek = { MusicPlayer.seekTo(it) },
                    onCycleMode = { MusicPlayer.cyclePlayMode() },
                    onToggleFavorite = { currentTrack?.let { toggleFavorite(it) } },
                    onDownload = { currentTrack?.let { download(it) } },
                    onOpenLibrary = {
                        reloadLibrary()
                        view = MusicView.LIBRARY
                    },
                    onOpenQueue = { showQueue = true },
                    onPlayAt = { MusicPlayer.playAt(it) },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = top),
                )
            }

            MusicView.DISCOVER -> {
                MusicDiscover(
                    onPlay = { list, index ->
                        MusicPlayer.playAll(list, index)
                        view = MusicView.PLAYER
                    },
                    modifier = Modifier.fillMaxSize().padding(top = top),
                )
            }

            MusicView.SEARCH -> {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = top, bottom = 40.dp),
                ) {
                    item(key = "search-header") {
                        Column(Modifier.padding(vertical = 8.dp)) {
                            MusicSearchHeader(
                                keyword = keyword,
                                onKeyword = { keyword = it },
                                onSearch = { search(reset = true) },
                                sources = sources,
                                onToggleSource = { source ->
                                    sources = if (source in sources) sources - source else sources + source
                                },
                                searching = searching,
                            )
                        }
                    }

                    val errorText = error
                    if (searching) {
                        item(key = "searching") { BoxLoadingHint("正在搜索四个平台…") }
                    } else if (errorText != null) {
                        item(key = "error") {
                            PrismEmptyState(
                                title = "没有结果",
                                message = errorText,
                                modifier = Modifier.padding(vertical = 24.dp),
                                action = {
                                    PrismButton(text = "重试", onClick = { search(reset = true) })
                                },
                            )
                        }
                    } else if (results.isEmpty()) {
                        item(key = "idle") {
                            PrismEmptyState(
                                title = "搜点什么",
                                message = "输入歌名或歌手，结果按来源交错排列",
                                modifier = Modifier.padding(vertical = 24.dp),
                            )
                        }
                    } else {
                        item(key = "result-header") {
                            PrismSectionHeader(
                                title = "搜索结果",
                                caption = "${results.size} 首 · 点一下播放",
                                first = true,
                            )
                        }
                        item(key = "result-list") {
                            PrismListGroup {
                                results.forEachIndexed { index, track ->
                                    TrackRow(
                                        track = track,
                                        playing = player.currentUid == track.uid,
                                        favorite = favorites.any { it.uid == track.uid },
                                        showDivider = index != results.lastIndex,
                                        onPlay = {
                                            MusicPlayer.playAll(results, index)
                                            view = MusicView.PLAYER
                                        },
                                        onToggleFavorite = { toggleFavorite(track) },
                                        onDownload = { download(track) },
                                        onMore = { actionTrack = track },
                                    )
                                }
                            }
                        }
                        item(key = "load-more") {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                PrismTonalButton(
                                    text = when {
                                        loadingMore -> "加载中…"
                                        noMore -> "没有更多了"
                                        else -> "加载更多"
                                    },
                                    enabled = !loadingMore && !noMore,
                                    onClick = { search(reset = false) },
                                )
                            }
                        }
                    }
                }
            }

            MusicView.LIBRARY -> {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = top, bottom = 40.dp),
                ) {
                    item(key = "library-tabs") {
                        PrismSegmentedControl(
                            options = listOf("收藏", "歌单"),
                            selected = libraryTab,
                            onSelect = { libraryTab = it },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }

                    if (libraryTab == 0) {
                        item(key = "fav-header") {
                            PrismSectionHeader("收藏", caption = "${favorites.size} 首", first = true)
                        }
                        if (favorites.isEmpty()) {
                            item(key = "fav-empty") {
                                PrismEmptyState(
                                    title = "还没有收藏",
                                    message = "在搜索结果或播放器里点爱心收藏歌曲",
                                    modifier = Modifier.padding(vertical = 24.dp),
                                )
                            }
                        } else {
                            item(key = "fav-list") {
                                PrismListGroup {
                                    favorites.forEachIndexed { index, track ->
                                        TrackRow(
                                            track = track,
                                            playing = player.currentUid == track.uid,
                                            favorite = true,
                                            showDivider = index != favorites.lastIndex,
                                            onPlay = {
                                                MusicPlayer.playAll(favorites, index)
                                                view = MusicView.PLAYER
                                            },
                                            onToggleFavorite = { toggleFavorite(track) },
                                            onDownload = { download(track) },
                                            onMore = { actionTrack = track },
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        item(key = "pl-header") {
                            PrismSectionHeader(
                                title = "歌单",
                                caption = "${playlists.size} 个",
                                first = true,
                                trailing = {
                                    PrismTonalButton(
                                        text = "新建",
                                        enabled = !importing && !parsing,
                                        onClick = {
                                            newPlaylistMode = 0
                                            newPlaylistName = ""
                                            shareText = ""
                                            parseNote = null
                                            showNewPlaylist = true
                                        },
                                    )
                                },
                            )
                        }
                        val note = importNote
                        if (note != null) {
                            item(key = "import-note") {
                                PrismSectionHeader("导入结果", caption = note)
                            }
                        }
                        if (playlists.isEmpty()) {
                            item(key = "pl-empty") {
                                PrismEmptyState(
                                    title = "还没有歌单",
                                    message = "可以自己新建、从本地 JSON 导入，或粘贴分享链接解析",
                                    modifier = Modifier.padding(vertical = 24.dp),
                                    action = {
                                        PrismButton(
                                            text = "新建",
                                            enabled = !importing && !parsing,
                                            onClick = {
                                                newPlaylistMode = 0
                                                newPlaylistName = ""
                                                shareText = ""
                                                parseNote = null
                                                showNewPlaylist = true
                                            },
                                        )
                                    },
                                )
                            }
                        } else {
                            item(key = "pl-picker") {
                                PrismListGroup {
                                    BoxDropdownRow(
                                        title = "当前歌单",
                                        value = playlists.getOrNull(playlistIndex)?.name ?: "—",
                                        options = playlists.mapIndexed { index, pl ->
                                            index.toString() to "${pl.name} · ${pl.tracks.size} 首"
                                        },
                                        selected = playlistIndex.toString(),
                                        onPick = { playlistIndex = it.toInt() },
                                    )
                                }
                            }
                            val playlist = playlists.getOrNull(playlistIndex)
                            val tracks = playlist?.tracks.orEmpty()
                            // 歌曲列表前要有分组标题：prism 的 group 间距是由
                            // SectionHeader 的 35dp 上间距提供的，少了它两张卡片会贴在一起。
                            item(key = "pl-tracks-header") {
                                PrismSectionHeader(
                                    title = playlist?.name ?: "歌曲",
                                    caption = if (tracks.isEmpty()) "空歌单" else "${tracks.size} 首",
                                    trailing = playlist?.let { pl ->
                                        {
                                            PrismBarButton(onClick = { pendingDeletePlaylist = pl }) {
                                                Icon(
                                                    Icons.Rounded.Delete,
                                                    contentDescription = "删除歌单",
                                                    tint = colors.onSurfaceVariant,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            }
                                        }
                                    },
                                )
                            }
                            if (tracks.isEmpty()) {
                                item(key = "pl-tracks-empty") {
                                    PrismListGroup {
                                        Text(
                                            text = "这个歌单是空的",
                                            style = PrismType.Footnote,
                                            color = colors.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                                        )
                                    }
                                }
                            } else {
                                item(key = "pl-tracks") {
                                    PrismListGroup {
                                        tracks.forEachIndexed { index, track ->
                                            TrackRow(
                                                track = track,
                                                playing = player.currentUid == track.uid,
                                                favorite = favorites.any { it.uid == track.uid },
                                                showDivider = index != tracks.lastIndex,
                                                onPlay = {
                                                    MusicPlayer.playAll(tracks, index)
                                                    view = MusicView.PLAYER
                                                },
                                                onToggleFavorite = { toggleFavorite(track) },
                                                onDownload = { download(track) },
                                                onMore = { actionTrack = track },
                                                trailingAction = {
                                                    PrismBarButton(onClick = {
                                                        playlist?.let {
                                                            library.removeFromPlaylist(it.id, track.uid)
                                                            reloadLibrary()
                                                        }
                                                    }) {
                                                        Icon(
                                                            Icons.Rounded.PlaylistRemove,
                                                            contentDescription = "从歌单移除",
                                                            tint = colors.onSurfaceVariant,
                                                            modifier = Modifier.size(20.dp),
                                                        )
                                                    }
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        }
    }

    pendingDeletePlaylist?.let { playlist ->
        PrismAlert(
            title = "删除歌单",
            message = "将删除「${playlist.name}」及其中的 ${playlist.tracks.size} 首歌，收藏不受影响。",
            onDismiss = { pendingDeletePlaylist = null },
            confirmText = "删除",
            destructive = true,
            onConfirm = {
                library.deletePlaylist(playlist.id)
                pendingDeletePlaylist = null
                reloadLibrary()
                toast(context, "已删除「${playlist.name}」")
            },
        )
    }

    // 播放列表：当前队列，点一行直接跳过去；列表可滚动，每行右侧带下载
    if (showQueue) {
        PrismModalSheet(onDismissRequest = { showQueue = false }) {
            PrismSheetHeader(
                title = "播放列表",
                subtitle = if (queue.isEmpty()) "队列是空的" else "${queue.size} 首 · 上下滑动播放器也能切歌",
            )
            if (queue.isNotEmpty()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                ) {
                    PrismListGroup {
                        queue.forEachIndexed { index, item ->
                            QueueRow(
                                track = item,
                                playing = index == queueIndex,
                                showDivider = index != queue.lastIndex,
                                onPlay = {
                                    MusicPlayer.playAt(index)
                                    showQueue = false
                                },
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }

    // 歌曲菜单：加入歌单
    val menuTrack = actionTrack
    if (menuTrack != null) {
        PrismModalSheet(onDismissRequest = { actionTrack = null }) {
            PrismSheetHeader(
                title = menuTrack.displayTitle,
                subtitle = menuTrack.displayArtist,
            )
            if (playlists.isEmpty()) {
                Text(
                    text = "还没有歌单，先到「歌单」页新建一个",
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp),
                )
            } else {
                PrismListGroup {
                    playlists.forEachIndexed { index, playlist ->
                        PrismListRow(
                            title = playlist.name,
                            subtitle = "${playlist.tracks.size} 首",
                            showDivider = index != playlists.lastIndex,
                            leading = {
                                Icon(
                                    Icons.Rounded.PlaylistAdd,
                                    contentDescription = null,
                                    tint = colors.onSurfaceVariant,
                                    modifier = Modifier.size(22.dp),
                                )
                            },
                            onClick = {
                                val added = library.addToPlaylist(playlist.id, menuTrack)
                                reloadLibrary()
                                toast(
                                    context,
                                    if (added) "已加入「${playlist.name}」" else "已在「${playlist.name}」里",
                                )
                                actionTrack = null
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp)) {
                PrismTonalButton(
                    text = "下载",
                    onClick = {
                        download(menuTrack)
                        actionTrack = null
                    },
                    leading = {
                        Icon(
                            Icons.Rounded.Download,
                            contentDescription = null,
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    // 新建面板：新建空歌单 / 本地 JSON 导入 / 歌单解析（粘贴分享链接）
    if (showNewPlaylist) {
        val busy = parsing || importing
        PrismModalSheet(onDismissRequest = { if (!busy) showNewPlaylist = false }) {
            PrismSheetHeader(
                title = "新建",
                subtitle = "自己建、导入本地文件，或解析分享链接",
            )

            PrismSegmentedControl(
                options = listOf("新建", "本地导入", "歌单解析"),
                selected = newPlaylistMode,
                onSelect = { if (!busy) newPlaylistMode = it },
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp),
            )

            when (newPlaylistMode) {
                0 -> {
                    PrismSectionHeader("新建歌单", first = true)
                    PrismSearchField(
                        value = newPlaylistName,
                        onValueChange = { newPlaylistName = it },
                        placeholder = "歌单名",
                        enabled = !busy,
                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp),
                    )
                    Spacer(Modifier.height(4.dp))
                    PrismButton(
                        text = "创建空歌单",
                        enabled = !busy,
                        onClick = {
                            library.createPlaylist(newPlaylistName)
                            reloadLibrary()
                            playlistIndex = playlists.lastIndex.coerceAtLeast(0)
                            libraryTab = 1
                            showNewPlaylist = false
                        },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp),
                    )
                }
                1 -> {
                    PrismSectionHeader("本地导入", first = true)
                    PrismSheetNote(text = "选择之前导出的 JSON 文件，收藏与歌单会合并进来。")
                    Spacer(Modifier.height(4.dp))
                    PrismTonalButton(
                        text = if (importing) "导入中…" else "选择 JSON 文件",
                        enabled = !busy,
                        onClick = {
                            // JSON 不是图片，限定类型省得选错
                            importPicker.launch(
                                arrayOf("application/json", "text/plain", "*/*"),
                            )
                        },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp),
                    )
                }
                else -> {
                    PrismSectionHeader("歌单解析", first = true)
                    PrismSearchField(
                        value = shareText,
                        onValueChange = { shareText = it },
                        placeholder = "粘贴歌单分享链接或整段分享文案",
                        enabled = !busy,
                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp),
                    )
                    val note = parseNote
                    if (note != null) {
                        Text(
                            text = note,
                            style = PrismType.Footnote,
                            color = colors.primary,
                            modifier = Modifier.padding(horizontal = 22.dp, vertical = 4.dp),
                        )
                    }
                    if (parseProgress.isNotEmpty()) {
                        Text(
                            text = parseProgress,
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 22.dp, vertical = 4.dp),
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    PrismButton(
                        text = if (parsing) "解析中…" else "解析并创建歌单",
                        enabled = !busy && shareText.isNotBlank(),
                        onClick = { parseShare() },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp),
                    )
                    PrismSheetNote(
                        text = "支持网易云、QQ 音乐、汽水音乐。解析只取歌名与歌手，" +
                            "再由本工具去四个来源匹配，搜不到的歌自动跳过。",
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 发现页

/** 发现页榜单卡片里每榜展示的条数（完整榜单通常在 100 首以上，卡片只放前几首）。 */
private const val CHART_PREVIEW = 10

/** 一个榜单卡片的状态：五个榜单并行拉取，各自独立加载 / 失败。 */
private data class ChartSection(
    val id: String,
    val name: String,
    val tracks: List<MusicTrack> = emptyList(),
    val loading: Boolean = true,
    val failed: Boolean = false,
)

/**
 * 音乐发现页：默认是五个网易云榜单卡片，可切到搜索（四平台并发 + 两列封面网格）。
 *
 * - 榜单走网易云官方榜（[MusicApi.topChart]），五个榜并行拉取，每张卡片两列：
 *   每格是排名 + 封面 + 歌名/歌手，点哪首就从那首开始播整榜，榜单结果带本地缓存；
 * - 搜索走四平台并发（[MusicApi.search] / [MusicApi.searchMore]），按页追加去重；
 * - 点卡片 / 整批搜索结果直接播放，并回到播放器。
 */
@Composable
private fun MusicDiscover(
    onPlay: (List<MusicTrack>, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    val chartState = rememberLazyListState()
    var mode by remember { mutableIntStateOf(1) } // 0 搜索 / 1 榜单（默认榜单）
    var query by remember { mutableStateOf("") }
    var sources by remember { mutableStateOf(MusicSource.entries.toSet()) }

    // 榜单：五个榜单卡片，并行拉取
    var charts by remember {
        mutableStateOf(MusicApi.charts.map { ChartSection(it.first, it.second) })
    }
    var chartsLoaded by remember { mutableStateOf(false) }

    // 搜索
    var results by remember { mutableStateOf<List<MusicTrack>>(emptyList()) }
    var searchPage by remember { mutableIntStateOf(1) }
    var hasMore by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }

    /** 五个榜单并行拉取（各自前 [CHART_PREVIEW] 首），一次取齐后一起替换。 */
    suspend fun loadCharts() {
        val fetched = withContext(Dispatchers.IO) {
            coroutineScope {
                MusicApi.charts.map { (id, _) ->
                    async {
                        id to runCatching { MusicApi.topChart(id, CHART_PREVIEW) }.getOrDefault(emptyList())
                    }
                }.map { it.await() }.toMap()
            }
        }
        charts = charts.map { section ->
            val tracks = fetched[section.id].orEmpty()
            section.copy(tracks = tracks, loading = false, failed = tracks.isEmpty())
        }
        chartsLoaded = true
    }

    /** 搜索：首次从头拉，加载更多按页取并去重追加。 */
    suspend fun runSearch(reset: Boolean = true) {
        if (query.isBlank()) {
            loading = false
            return
        }
        if (reset) {
            loading = true
            searchPage = 1
            hasMore = true
        } else {
            if (!hasMore || loadingMore) return
            loadingMore = true
        }
        searched = true
        val kw = query.trim()
        val next = if (reset) 1 else searchPage + 1
        val list = withContext(Dispatchers.IO) {
            if (reset) MusicApi.search(kw, sources) else MusicApi.searchMore(kw, sources, next)
        }
        val seen = if (reset) HashSet<String>() else HashSet(results.map { it.uid })
        val fresh = list.filter { seen.add(it.uid) }
        results = if (reset) fresh else results + fresh
        searchPage = next
        hasMore = fresh.isNotEmpty()
        loading = false
        loadingMore = false
    }

    suspend fun loadMoreSearch() {
        if (loading || loadingMore || !hasMore) return
        runSearch(reset = false)
    }

    LaunchedEffect(Unit) {
        if (!chartsLoaded) loadCharts()
    }

    // 搜索模式滚到底部（倒数 4 项内）触发加载更多
    LaunchedEffect(gridState, mode) {
        if (mode != 0) return@LaunchedEffect
        snapshotFlow {
            val info = gridState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            last >= info.totalItemsCount - 4 && info.totalItemsCount > 0
        }.collect { atEnd -> if (atEnd) loadMoreSearch() }
    }

    if (mode == 1) {
        LazyColumn(
            state = chartState,
            modifier = modifier,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "mode") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrismChip(text = "榜单", selected = true, onClick = {})
                    PrismChip(text = "搜索", selected = false, onClick = {
                        mode = 0
                        if (query.isNotBlank()) scope.launch { runSearch() }
                    })
                }
            }
            item(key = "caption") {
                Text(
                    text = if (charts.all { it.loading }) "读取榜单中…"
                    else "网易云官方榜 · 每榜前 $CHART_PREVIEW 首",
                    style = PrismType.Caption2,
                    color = colors.onSurfaceVariant,
                )
            }
            itemsIndexed(charts, key = { _, s -> s.id }) { _, section ->
                ChartCard(
                    section = section,
                    onRetry = {
                        scope.launch {
                            charts = charts.map {
                                if (it.id == section.id) it.copy(loading = true, failed = false) else it
                            }
                            val tracks = withContext(Dispatchers.IO) {
                                runCatching { MusicApi.topChart(section.id, CHART_PREVIEW, force = true) }
                                    .getOrDefault(emptyList())
                            }
                            charts = charts.map {
                                if (it.id == section.id) it.copy(
                                    tracks = tracks,
                                    loading = false,
                                    failed = tracks.isEmpty(),
                                ) else it
                            }
                        }
                    },
                    onPlay = onPlay,
                )
            }
        }
        return
    }

    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(2),
        modifier = modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 榜单 / 搜索 切换
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrismChip(text = "榜单", selected = false, onClick = { mode = 1 })
                PrismChip(text = "搜索", selected = true, onClick = {})
            }
        }

        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) {
                    PrismSearchField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = "搜索歌名或歌手",
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                            onSearch = { scope.launch { runSearch() } },
                        ),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            imeAction = ImeAction.Search,
                        ),
                    )
                }
                PrismTonalButton(text = "搜索", onClick = { scope.launch { runSearch() } })
            }
        }

        // 来源开关
        item(span = { GridItemSpan(maxLineSpan) }) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(MusicSource.entries.toList()) { _, source ->
                    val selected = source in sources
                    PrismChip(
                        text = source.label,
                        selected = selected,
                        onClick = {
                            sources = if (selected) {
                                if (sources.size == 1) sources else sources - source
                            } else sources + source
                            if (query.isNotBlank()) scope.launch { runSearch() }
                        },
                    )
                }
            }
        }

        // 计数 / 数据源说明
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text(
                text = buildString {
                    append(if (loading) "读取中…" else "已显示 ${results.size} 首")
                    append(" · 四平台搜索")
                },
                style = PrismType.Caption2,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 2.dp),
            )
        }

        when {
            loading && results.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                BoxLoadingHint("正在搜索四个平台…")
            }
            results.isEmpty() && searched -> item(span = { GridItemSpan(maxLineSpan) }) {
                PrismEmptyState(title = "没有结果", message = "换个榜单或关键词试试")
            }
            results.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                PrismEmptyState(title = "搜点什么", message = "输入歌名或歌手，点一下卡片播放")
            }
            else -> {
                gridItemsIndexed(results, key = { _, t -> t.uid }) { index, track ->
                    MusicGridCell(track = track, onClick = { onPlay(results, index) })
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    when {
                        loadingMore -> BoxLoadingHint("加载更多…")
                        hasMore -> BoxLoadingHint("继续下滑加载更多")
                        results.isNotEmpty() -> Text(
                            text = "已加载全部 ${results.size} 首",
                            style = PrismType.Caption2,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                        )
                    }
                }
            }
        }
    }
}

/** 一张榜单卡片：标题 + 两列排布的排名歌曲，整格可点，没有独立播放按钮。 */
@Composable
private fun ChartCard(
    section: ChartSection,
    onRetry: () -> Unit,
    onPlay: (List<MusicTrack>, Int) -> Unit,
) {
    val colors = LocalPrismColors.current
    PrismCard(
        modifier = Modifier.fillMaxWidth(),
        padding = PaddingValues(vertical = 6.dp),
        radius = PrismCorners.card,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = section.name,
                style = PrismType.Title3,
                color = colors.onSurface,
                modifier = Modifier.weight(1f),
            )
            when {
                section.loading -> Text(
                    text = "读取中…",
                    style = PrismType.Caption2,
                    color = colors.onSurfaceVariant,
                )
                section.failed -> PrismTonalButton(text = "重试", onClick = onRetry)
                else -> Text(
                    text = "前 ${section.tracks.size} 首",
                    style = PrismType.Caption2,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        when {
            section.loading -> BoxLoadingHint("读取${section.name}…")
            section.failed -> BoxEmptyState(title = "读取失败", message = "检查网络后再试")
            else -> {
                val rows = section.tracks.chunked(2)
                rows.forEachIndexed { rowIndex, pair ->
                    Row(Modifier.fillMaxWidth()) {
                        pair.forEachIndexed { colIndex, track ->
                            val index = rowIndex * 2 + colIndex
                            Box(Modifier.weight(1f)) {
                                ChartCell(
                                    rank = index + 1,
                                    track = track,
                                    onPlay = { onPlay(section.tracks, index) },
                                )
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                    if (rowIndex != rows.lastIndex) {
                        Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
                            PrismHairline()
                        }
                    }
                }
            }
        }
    }
}

/** 榜单卡片里的一格：排名数字 + 封面 + 歌名/歌手（两列排布，无独立播放按钮）。 */
@Composable
private fun ChartCell(
    rank: Int,
    track: MusicTrack,
    onPlay: () -> Unit,
) {
    val colors = LocalPrismColors.current
    PrismPressSurface(
        shape = RectangleShape,
        modifier = Modifier.fillMaxWidth(),
        onClick = onPlay,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = rank.toString(),
                style = PrismType.Headline,
                color = if (rank <= 3) colors.primary else colors.onSurfaceVariant,
                modifier = Modifier.width(22.dp),
            )
            MusicCover(url = track.cover, size = 36.dp, corner = 8.dp)
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = track.displayTitle,
                    style = PrismType.Body,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = track.displayArtist,
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 发现页两列网格里的一首歌：封面 + 歌名 + 歌手，布局对齐播客发现页。 */
@Composable
private fun MusicGridCell(track: MusicTrack, onClick: () -> Unit) {
    val colors = LocalPrismColors.current
    val shape = squircle(PrismCorners.md)
    PrismPressSurface(
        shape = shape,
        modifier = Modifier.fillMaxWidth(),
        fill = LocalPrismSurface.current.next.colorOf(colors),
        onClick = onClick,
    ) {
        Column(Modifier.fillMaxWidth()) {
            MusicCover(
                url = track.cover,
                modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                corner = 0.dp,
                fill = true,
            )
            Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                MarqueeText(
                    text = track.displayTitle,
                    style = PrismType.Subheadline,
                    color = colors.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = track.displayArtist,
                    style = PrismType.Caption2,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 播放列表的一行：封面 + 歌名 / 歌手（收藏与下载已挪到播放器页）。 */
@Composable
private fun QueueRow(
    track: MusicTrack,
    playing: Boolean,
    showDivider: Boolean,
    onPlay: () -> Unit,
) {
    val colors = LocalPrismColors.current
    val leadingInset = ListInset.leading()
    val trailingInset = ListInset.trailing()
    val titleStart = leadingInset + PrismMetrics.listLeadingSlot + PrismMetrics.listTitleGap

    PrismPressSurface(
        shape = RectangleShape,
        modifier = Modifier.fillMaxWidth(),
        onClick = onPlay,
    ) {
        Column(Modifier.fillMaxWidth()) {
            // 封面 + 歌名 / 歌手
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = PrismMetrics.listRowMinHeight)
                    .padding(
                        start = leadingInset,
                        end = trailingInset,
                        top = PrismMetrics.listTwoLinePadding,
                        bottom = 2.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.width(PrismMetrics.listLeadingSlot),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    MusicCover(track.cover, size = 40.dp, corner = 8.dp)
                }
                Spacer(Modifier.width(PrismMetrics.listTitleGap))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = track.displayTitle,
                        style = if (playing) PrismType.Headline else PrismType.Body,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "${track.displayArtist} · ${track.source.label}",
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (showDivider) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = titleStart, end = trailingInset),
                ) {
                    PrismHairline()
                }
            }
        }
    }
}

/** 一行歌曲：点整行播放，右侧是收藏 / 下载 / 更多。 */
@Composable
private fun TrackRow(
    track: MusicTrack,
    playing: Boolean,
    favorite: Boolean,
    showDivider: Boolean,
    onPlay: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDownload: () -> Unit,
    onMore: () -> Unit,
    trailingAction: (@Composable () -> Unit)? = null,
) {
    val colors = LocalPrismColors.current
    PrismListRow(
        title = track.displayTitle,
        subtitle = buildString {
            append(track.displayArtist)
            if (track.album.isNotBlank()) append(" · ").append(track.album)
            append(" · ").append(track.source.label)
        },
        titleStyle = if (playing) PrismType.Headline else PrismType.Body,
        leading = { MusicCover(track.cover, size = 40.dp, corner = 8.dp) },
        showDivider = showDivider,
        onClick = onPlay,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PrismBarButton(onClick = onToggleFavorite) {
                    Icon(
                        if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = if (favorite) "取消收藏" else "收藏",
                        tint = if (favorite) colors.primary else colors.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
                PrismBarButton(onClick = onDownload) {
                    Icon(
                        Icons.Rounded.Download,
                        contentDescription = "下载",
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
                trailingAction?.invoke()
                PrismBarButton(onClick = onMore) {
                    Icon(
                        Icons.Rounded.MoreVert,
                        contentDescription = "更多",
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        },
    )
}
