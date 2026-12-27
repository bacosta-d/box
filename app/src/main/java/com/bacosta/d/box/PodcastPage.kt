package com.bacosta.d.box

import ui.feice.mochi.basic.MochiTextField

import ui.feice.mochi.basic.MochiSlider

import ui.feice.mochi.icons.MochiLucideIcon

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.shape.CircleShape
import ui.feice.mochi.basic.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxFormat
import com.bacosta.d.box.music.MusicCover
import com.bacosta.d.box.podcast.ParsedFeed
import com.bacosta.d.box.podcast.PodcastApi
import com.bacosta.d.box.podcast.PodcastEpisode
import com.bacosta.d.box.podcast.PodcastFeed
import com.bacosta.d.box.podcast.PodcastPlayer
import com.bacosta.d.box.podcast.PodcastPreview
import com.bacosta.d.box.podcast.PodcastPlayerScreen
import com.bacosta.d.box.podcast.PodcastStore
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.LocalPrismSurface
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismCorners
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
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import io.github.prism.ui.squircle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 播客工具。
 *
 * 数据源：发现/搜索走 podium 的 Apple Podcasts 接口，订阅内容从 RSS / Atom feed 解析。
 * 两页：订阅（已订节目 + 单集列表 + 播放/下载/续播）与 发现（搜索 + 榜单）。
 * 支持粘贴 RSS 地址直接订阅，以及 OPML 导入/导出。
 */
@Composable
fun PodcastPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    val store = remember { PodcastStore(context) }

    // 参考音乐工具：默认落在发现页，资料库（订阅 / 播放列表）是二级页，节目详情再进一层
    var view by remember { mutableStateOf(PodcastView.DISCOVER) }
    var libraryTab by remember { mutableIntStateOf(0) } // 资料库：0 订阅 / 1 播放列表
    var feeds by remember { mutableStateOf(store.feeds()) }
    var detailOrigin by remember { mutableStateOf<String?>(null) }
    // 发现页点开的节目详情（尚未订阅）：显示介绍 + 剧集列表，可选集播放 / 订阅
    var previewDetail by remember { mutableStateOf<PendingSubscribe?>(null) }
    var showPlayer by remember { mutableStateOf(false) } // 播客全屏播放器（与音乐一致）
    var showAddSheet by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<PendingSubscribe?>(null) }
    var hiddenKeys by remember { mutableStateOf(store.hiddenKeys()) }
    var pendingDeleteFeed by remember { mutableStateOf<PodcastFeed?>(null) }
    var pendingClear by remember { mutableStateOf(false) }

    val playerState by PodcastPlayer.state.collectAsStateWithLifecycle()
    val currentItem by PodcastPlayer.current.collectAsStateWithLifecycle()
    val playerQueue by PodcastPlayer.queueState.collectAsStateWithLifecycle()

    // 播放页整屏莫奈渐变：跟随当前单集封面取色。
    val playerCover = currentItem?.episode?.imageUrl?.ifBlank { null }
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
    val playerBackground = playerBrush.takeIf { showPlayer }
    val topBarColors = if (playerBackground != null) playerColors else colors

    // 回写续播位置的回调要随页面一起注销：
    // 之前用 LaunchedEffect(Unit) 登记，页面退出时回调还留着，
    // 它又捕获了页面的 scope —— 页面被回收后回调仍在被调用。
    DisposableEffect(Unit) {
        PodcastPlayer.init(context)
        PodcastPlayer.setPositionWriter { origin, uid, pos ->
            scope.launch { feeds = store.savePosition(origin, uid, pos) }
        }
        onDispose { PodcastPlayer.setPositionWriter(null) }
    }

    // 订阅 → 拉取/刷新一个 feed（返回是否成功）
    suspend fun refreshFeed(origin: String, fresh: Boolean = false): Boolean {
        val existing = store.find(origin)
        val result = withContext(Dispatchers.IO) {
            if (fresh) {
                // 手动刷新走全量，跳过 304 增量（用户明确要重新拉取）
                PodcastApi.fetch(origin)
            } else {
                PodcastApi.fetch(origin, existing?.eTag.orEmpty(), existing?.lastModified.orEmpty())
            }
        }
        return when (result) {
            is PodcastApi.FetchResult.Success -> {
                val parsed = result.feed
                val base = existing
                if (base == null) {
                    feeds = store.upsert(
                        PodcastFeed(
                            origin = origin,
                            title = parsed.title.ifBlank { "未命名播客" },
                            author = parsed.author,
                            imageUrl = parsed.imageUrl,
                            description = parsed.description,
                            link = parsed.link,
                            language = parsed.language,
                            episodes = parsed.episodes,
                            fetchedAt = System.currentTimeMillis(),
                            eTag = parsed.eTag,
                            lastModified = parsed.lastModified,
                        )
                    )
                } else {
                    feeds = store.updateEpisodes(origin, parsed.episodes, parsed.eTag, parsed.lastModified)
                    hiddenKeys = store.hiddenKeys()
                }
                true
            }
            is PodcastApi.FetchResult.NotModified -> true
            is PodcastApi.FetchResult.Error -> {
                toast(context, "刷新失败：${result.message}")
                false
            }
        }
    }

    // 解析一个「可能是 itunes-lookup / 榜单引用 / 直链」的地址成待订阅预览
    suspend fun prepare(origin: String): PendingSubscribe? {
        val url = withContext(Dispatchers.IO) { PodcastApi.resolveFeedUrl(origin.trim()) }
        if (url.isBlank() || !url.startsWith("http")) {
            toast(context, "解析不到 RSS 地址")
            return null
        }
        val result = withContext(Dispatchers.IO) { PodcastApi.fetch(url) }
        return when (result) {
            is PodcastApi.FetchResult.Success -> PendingSubscribe(url, result.feed)
            is PodcastApi.FetchResult.NotModified -> null
            is PodcastApi.FetchResult.Error -> {
                toast(context, "读取 feed 失败：${result.message}")
                null
            }
        }
    }

    fun confirmSubscribe(p: PendingSubscribe, thenOpenDetail: Boolean = false) {
        if (store.isSubscribed(p.origin)) {
            toast(context, "已经订阅过了")
        } else {
            feeds = store.upsert(
                PodcastFeed(
                    origin = p.origin,
                    title = p.parsed.title.ifBlank { "未命名播客" },
                    author = p.parsed.author,
                    imageUrl = p.parsed.imageUrl,
                    description = p.parsed.description,
                    link = p.parsed.link,
                    language = p.parsed.language,
                    episodes = p.parsed.episodes,
                    fetchedAt = System.currentTimeMillis(),
                    eTag = p.parsed.eTag,
                    lastModified = p.parsed.lastModified,
                )
            )
            toast(context, "已订阅「${p.parsed.title}」")
        }
        pending = null
        if (thenOpenDetail) {
            previewDetail = null
            detailOrigin = p.origin
            view = PodcastView.LIBRARY
        }
    }

    val detail = detailOrigin?.let { o -> feeds.firstOrNull { it.origin == o } }

    // 返回：全屏播放器 → 收起；预览详情 → 发现；订阅详情 → 资料库；资料库/发现 → 离开
    fun goBack() {
        when {
            showPlayer -> showPlayer = false
            previewDetail != null -> previewDetail = null
            detailOrigin != null -> { detailOrigin = null; view = PodcastView.LIBRARY }
            view != PodcastView.DISCOVER -> view = PodcastView.DISCOVER
            else -> onBack()
        }
    }
    BackHandler { goBack() }

    val preview = previewDetail // 捕获到本地 val，便于 when 里 smart cast
    val title = when {
        showPlayer -> "正在播放"
        preview != null -> preview.parsed.title.ifBlank { "节目详情" }
        detail != null -> detail.title
        view == PodcastView.DISCOVER -> "发现播客"
        else -> "我的播客"
    }
    val subtitle = when {
        showPlayer -> currentItem?.episode?.title ?: "播客播放器"
        preview != null -> preview.parsed.author.ifBlank { null }
        detail != null -> detail.author.ifBlank { null }
        view == PodcastView.DISCOVER -> "Apple Podcasts，搜索与榜单"
        else -> "${feeds.size} 个订阅"
    }

    PrismScaffold(
        title = title,
        subtitle = subtitle,
        leading = { BoxBackGlyph() },
        leadingOnClick = { goBack() },
        background = playerBackground,
        transparentBar = playerBackground != null,
        barColors = if (playerBackground != null) playerColors else null,
        actions = {
            if (showPlayer) {
                PrismBarButton(onClick = { showPlayer = false }) {
                    MochiLucideIcon(
                        name = "chevron-down",
                        contentDescription = "收起播放器",
                        tint = topBarColors.onSurface,
                        size = 22.dp,
                        modifier = Modifier.size(24.dp),
                    )
                }
            } else if (previewDetail != null) {
                // 预览详情：一键订阅该节目
                PrismBarButton(onClick = {
                    val p = previewDetail ?: return@PrismBarButton
                    confirmSubscribe(p, thenOpenDetail = true)
                }) {
                    MochiLucideIcon(
                        name = "plus",
                        contentDescription = "订阅此节目",
                        tint = colors.primary,
                        size = 22.dp,
                        modifier = Modifier.size(24.dp),
                    )
                }
            } else {
                // 标题栏右侧常驻「+」：添加订阅（用户指定，无需在别处再放入口）
                PrismBarButton(onClick = { showAddSheet = true }) {
                    MochiLucideIcon(
                        name = "plus",
                        contentDescription = "添加订阅",
                        tint = colors.onSurface,
                        size = 22.dp,
                        modifier = Modifier.size(22.dp),
                    )
                }
                if (detail == null && view != PodcastView.LIBRARY) {
                    PrismBarButton(onClick = { view = PodcastView.LIBRARY }) {
                        MochiLucideIcon(
                            name = "library",
                            contentDescription = "我的播客",
                            tint = colors.onSurface,
                            size = 22.dp,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                if (detail != null) {
                    PrismBarButton(onClick = {
                        scope.launch { refreshFeed(detail.origin, fresh = true) }
                    }) {
                        MochiLucideIcon(
                            name = "rotate-cw",
                            contentDescription = "刷新",
                            tint = colors.onSurface,
                            size = 22.dp,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        },
    ) { padding ->
        CompositionLocalProvider(
            LocalPrismColors provides if (playerBackground != null) playerColors else colors,
        ) {
        Box(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
            when {
                showPlayer && currentItem != null -> PodcastPlayerScreen(
                    item = currentItem,
                    queue = playerQueue.first,
                    currentIndex = playerQueue.second,
                    state = playerState,
                    onToggle = { PodcastPlayer.togglePlayPause() },
                    onPlayAt = { PodcastPlayer.playAt(it) },
                    onCycleSpeed = { PodcastPlayer.cycleSpeed() },
                    onSeek = { PodcastPlayer.seekTo(it) },
                    onDownload = {
                        val ep = currentItem!!.episode
                        val name = safeName(ep.title) + extensionOf(ep)
                        SystemDownload.file(context, ep.enclosureUrl, name, SystemDownload.Sub.PODCAST)
                        toast(context, "已加入下载中心")
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                previewDetail != null -> PreviewDetail(
                    pending = previewDetail!!,
                    subscribed = store.isSubscribed(previewDetail!!.origin),
                    playerState = playerState,
                    currentUid = currentItem?.episode?.uid,
                    onPlay = { ep ->
                        val p = previewDetail!!
                        val items = p.parsed.episodes.map { PodcastPlayer.Item(p.origin, it, p.parsed.title) }
                        val resume = store.find(p.origin)?.positions?.get(ep.uid) ?: 0L
                        PodcastPlayer.play(items, ep.uid, resume)
                    },
                    onDownload = { ep ->
                        val name = safeName(ep.title) + extensionOf(ep)
                        SystemDownload.file(context, ep.enclosureUrl, name, SystemDownload.Sub.PODCAST)
                        toast(context, "已加入下载中心")
                    },
                    onSubscribe = { confirmSubscribe(previewDetail!!, thenOpenDetail = true) },
                )
                detail != null -> FeedDetail(
                    feed = detail,
                    playerState = playerState,
                    currentUid = currentItem?.episode?.uid,
                    onPlay = { ep ->
                        val items = detail.episodes.map { PodcastPlayer.Item(detail.origin, it, detail.title) }
                        val resume = detail.positions[ep.uid] ?: 0L
                        PodcastPlayer.play(items, ep.uid, resume)
                        feeds = store.markPlayed(detail.origin, ep.uid, true)
                    },
                    onDownload = { ep ->
                        val name = safeName(ep.title) + extensionOf(ep)
                        SystemDownload.file(context, ep.enclosureUrl, name, SystemDownload.Sub.PODCAST)
                        toast(context, "已加入下载中心")
                    },
                    onTogglePlayed = { ep ->
                        val next = ep.uid !in detail.played
                        feeds = store.markPlayed(detail.origin, ep.uid, next)
                    },
                )
                view == PodcastView.LIBRARY -> Library(
                    feeds = feeds,
                    tab = libraryTab,
                    onTab = { libraryTab = it },
                    onOpen = { detailOrigin = it.origin },
                    onAdd = { showAddSheet = true },
                    onRefresh = { origin -> scope.launch { refreshFeed(origin) } },
                    hiddenKeys = hiddenKeys,
                    onDeleteFeed = { pendingDeleteFeed = it },
                    onDeleteEpisode = { feed, ep ->
                        hiddenKeys = store.hide(feed.origin, ep.uid)
                        toast(context, "已从播放列表移除")
                    },
                    onClearPlaylist = { pendingClear = true },
                    onRestorePlaylist = {
                        hiddenKeys = store.clearHidden()
                        toast(context, "已恢复所有单集")
                    },
                    onPlay = { feed, ep ->
                        val items = feed.episodes.map { PodcastPlayer.Item(feed.origin, it, feed.title) }
                        PodcastPlayer.play(items, ep.uid, feed.positions[ep.uid] ?: 0L)
                        feeds = store.markPlayed(feed.origin, ep.uid, true)
                    },
                    onDownload = { ep ->
                        val name = safeName(ep.title) + extensionOf(ep)
                        SystemDownload.file(context, ep.enclosureUrl, name, SystemDownload.Sub.PODCAST)
                        toast(context, "已加入下载中心")
                    },
                    currentUid = currentItem?.episode?.uid,
                    playerState = playerState,
                )
                else -> Discover(
                    onPreview = { preview ->
                        scope.launch { prepare(preview.fetchUrl)?.let { previewDetail = it } }
                    },
                )
            }

            // 底部迷你播放条：任何一页都可能正在播（全屏播放器时不重复显示）
            val active = currentItem
            if (active != null && !showPlayer) {
                MiniPlayer(
                    modifier = Modifier.align(Alignment.BottomCenter),
                    title = active.episode.title,
                    subtitle = active.feedTitle.ifBlank { active.origin },
                    onOpen = { showPlayer = true },
                    state = playerState,
                    onToggle = { PodcastPlayer.togglePlayPause() },
                    onNext = { PodcastPlayer.next() },
                    onSkipBack = { PodcastPlayer.skipBy(-15_000L) },
                    onSkipForward = { PodcastPlayer.skipBy(30_000L) },
                    onSpeed = { PodcastPlayer.cycleSpeed() },
                    onSeek = { PodcastPlayer.seekTo(it) },
                    onClose = { PodcastPlayer.stop() },
                )
            }
        }
        }
    }

    if (showAddSheet) {
        AddFeedSheet(
            onDismiss = { showAddSheet = false },
            onSubmit = { url ->
                showAddSheet = false
                scope.launch { prepare(url)?.let { pending = it } }
            },
            onImportOpml = { text ->
                showAddSheet = false
                val urls = store.importOpml(text)
                if (urls.isEmpty()) {
                    toast(context, "OPML 里没有新订阅")
                } else {
                    scope.launch {
                        var added = 0
                        for (u in urls) if (refreshFeed(u)) added++
                        toast(context, "导入了 $added 个订阅")
                    }
                }
            },
            onExportOpml = {
                copyToClipboard(context, store.exportOpml())
                toast(context, "OPML 已复制到剪贴板")
            },
        )
    }

    pending?.let { p -> SubscribePreviewSheet(p, onDismiss = { pending = null }, onConfirm = { confirmSubscribe(p) }) }

    pendingDeleteFeed?.let { feed ->
        PrismAlert(
            title = "删除订阅",
            message = "将取消订阅「${feed.title}」，并清除它的播放列表与收听记录。",
            confirmText = "删除",
            destructive = true,
            onConfirm = {
                feeds = store.remove(feed.origin)
                hiddenKeys = store.hiddenKeys()
                if (detailOrigin == feed.origin) detailOrigin = null
                pendingDeleteFeed = null
                toast(context, "已删除「${feed.title}」")
            },
            onDismiss = { pendingDeleteFeed = null },
        )
    }

    if (pendingClear) {
        PrismAlert(
            title = "清空播放列表",
            message = "把当前所有单集从播放列表移除，订阅和收听记录不受影响。",
            confirmText = "清空",
            destructive = true,
            onConfirm = {
                val pairs = feeds.flatMap { f ->
                    f.episodes
                        .filterNot { store.key(f.origin, it.uid) in hiddenKeys }
                        .map { f.origin to it.uid }
                }
                hiddenKeys = store.hideAll(pairs)
                pendingClear = false
                toast(context, if (pairs.isEmpty()) "播放列表已经是空的" else "已清空 ${pairs.size} 集")
            },
            onDismiss = { pendingClear = false },
        )
    }
}

/** 页面层级：发现（默认）→ 我的播客 → 节目详情。 */
private enum class PodcastView { DISCOVER, LIBRARY }

private data class PendingSubscribe(val origin: String, val parsed: ParsedFeed)

// ---------------------------------------------------------------- 资料库（订阅 / 播放列表）

@Composable
private fun Library(
    feeds: List<PodcastFeed>,
    tab: Int,
    onTab: (Int) -> Unit,
    onOpen: (PodcastFeed) -> Unit,
    onAdd: () -> Unit,
    onRefresh: (String) -> Unit,
    hiddenKeys: Set<String>,
    onDeleteFeed: (PodcastFeed) -> Unit,
    onDeleteEpisode: (PodcastFeed, PodcastEpisode) -> Unit,
    onClearPlaylist: () -> Unit,
    onRestorePlaylist: () -> Unit,
    onPlay: (PodcastFeed, PodcastEpisode) -> Unit,
    onDownload: (PodcastEpisode) -> Unit,
    currentUid: String?,
    playerState: PodcastPlayer.State,
) {
    val colors = LocalPrismColors.current
    val flat = remember(feeds, hiddenKeys) {
        feeds.flatMap { feed ->
            feed.episodes
                .filterNot { "${feed.origin}\u0001${it.uid}" in hiddenKeys }
                .map { feed to it }
        }
            .sortedByDescending { (_, ep) -> ep.pubDate }
    }
    val pagerState = rememberPagerState(initialPage = tab.coerceIn(0, 1)) { 2 }
    LaunchedEffect(tab) {
        if (pagerState.currentPage != tab) pagerState.scrollToPage(tab)
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.distinctUntilChanged().collect { page ->
            if (page != tab) onTab(page)
        }
    }

    BoxSwipeTabs(
        options = listOf("订阅", "播放列表"),
        selected = tab,
        onSelect = { onTab(it) },
        modifier = Modifier.fillMaxSize(),
        pageModifier = Modifier.fillMaxSize(),
    ) { page ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(PrismMetrics.listCardGap),
        ) {
            if (page == 0) {
            // 订阅：对应音乐的「收藏」，一行一个节目
            item(key = "sub-header") {
                PrismSectionHeader(title = "订阅", caption = "${feeds.size} 个节目", first = true)
            }
            if (feeds.isEmpty()) {
                item(key = "sub-empty") {
                    BoxEmptyState(
                        title = "还没有订阅",
                        message = "点右上角 + 添加 RSS 地址，或在「发现」里搜索节目",
                        action = { PrismButton(text = "添加订阅", onClick = onAdd) },
                    )
                }
                } else {
                item(key = "sub-list") {
                    PrismListGroup {
                        feeds.forEachIndexed { i, feed ->
                            PrismListRow(
                                title = feed.title,
                                subtitle = buildString {
                                    if (feed.author.isNotBlank()) append(feed.author)
                                    if (feed.episodes.isNotEmpty()) {
                                        if (isNotEmpty()) append(" · ")
                                        append("${feed.episodes.size} 集")
                                    }
                                    if (feed.unplayedCount > 0) {
                                        if (isNotEmpty()) append(" · ")
                                        append("${feed.unplayedCount} 未听")
                                    }
                                }.ifBlank { feed.origin },
                                leading = {
                                    MusicCover(url = feed.imageUrl.ifBlank { null }, size = 44.dp, corner = 10.dp)
                                },
                                trailing = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        PrismBarButton(onClick = { onRefresh(feed.origin) }) {
                                            MochiLucideIcon(
                                                name = "rotate-cw",
                                                contentDescription = "刷新",
                                                tint = colors.onSurfaceVariant,
                                                size = 22.dp,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                        PrismBarButton(onClick = { onDeleteFeed(feed) }) {
                                            MochiLucideIcon(
                                                name = "trash",
                                                contentDescription = "删除订阅",
                                                tint = colors.onSurfaceVariant,
                                                size = 22.dp,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                },
                                showDivider = i < feeds.lastIndex,
                                onClick = { onOpen(feed) },
                            )
                        }
                    }
                }
            }
        } else {
            // 播放列表：对应音乐的「歌单」，把所有订阅的单集汇总成一条可播放列表
            item(key = "pl-header") {
                PrismSectionHeader(
                    title = "播放列表",
                    caption = "共 ${flat.size} 集",
                    first = true,
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (hiddenKeys.isNotEmpty()) {
                                BoxInlineAction(text = "恢复", onClick = onRestorePlaylist)
                            }
                            BoxInlineAction(text = "清空", onClick = onClearPlaylist)
                        }
                    },
                )
            }
            if (flat.isEmpty()) {
                item(key = "pl-empty") {
                    BoxEmptyState(title = "还没有单集", message = "订阅节目后，单集会汇总到这里")
                }
            } else {
                itemsIndexed(flat, key = { i, pair -> "${pair.second.uid}#$i" }) { i, (feed, ep) ->
                    PrismListGroup {
                        PrismListRow(
                            title = ep.title,
                            subtitle = buildString {
                                append(feed.title)
                                if (ep.pubDate.isNotBlank()) {
                                    append(" · ")
                                    append(ep.pubDate.take(22))
                                }
                                if (ep.durationSec > 0) {
                                    append(" · ")
                                    append(BoxFormat.duration(ep.durationSec))
                                }
                            },
                            leading = {
                                PrismBarButton(onClick = { onPlay(feed, ep) }) {
                                    MochiLucideIcon(
                                        name = if (ep.uid == currentUid && playerState.isPlaying) "pause" else "play",
                                        contentDescription = "播放",
                                        tint = LocalPrismColors.current.primary,
                                        size = 22.dp,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            },
                            trailing = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    PrismBarButton(onClick = { onDeleteEpisode(feed, ep) }) {
                                        MochiLucideIcon(
                                            name = "trash",
                                            contentDescription = "从播放列表移除",
                                            tint = colors.onSurfaceVariant,
                                            size = 22.dp,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    PrismBarButton(onClick = { onDownload(ep) }) {
                                        MochiLucideIcon(
                                            name = "download",
                                            contentDescription = "下载",
                                            tint = colors.onSurfaceVariant,
                                            size = 22.dp,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            },
                            showDivider = i < flat.lastIndex,
                            onClick = { onPlay(feed, ep) },
                        )
                    }
                }
            }            }
        }
    }
}

// ---------------------------------------------------------------- 发现页点开的节目详情（介绍 + 选集）

@Composable
private fun PreviewDetail(
    pending: PendingSubscribe,
    subscribed: Boolean,
    playerState: PodcastPlayer.State,
    currentUid: String?,
    onPlay: (PodcastEpisode) -> Unit,
    onDownload: (PodcastEpisode) -> Unit,
    onSubscribe: () -> Unit,
) {
    val colors = LocalPrismColors.current
    val parsed = pending.parsed
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 96.dp),
        // 每项是一张独立卡片：用 prism 统一的卡片间距，别让它们贴在一起
        verticalArrangement = Arrangement.spacedBy(PrismMetrics.listCardGap),
    ) {
        item {
            // 介绍头：封面 + 标题 + 作者 + 简介 + 订阅按钮
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MusicCover(url = parsed.imageUrl.ifBlank { null }, size = 88.dp, corner = 16.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            parsed.title.ifBlank { "未命名播客" },
                            style = PrismType.Title3,
                            color = colors.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            parsed.author.ifBlank { parsed.language.ifBlank { "Apple Podcasts" } },
                            style = PrismType.Subheadline,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (parsed.description.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        parsed.description,
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                        maxLines = 5,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(14.dp))
                PrismTonalButton(
                    text = if (subscribed) "已订阅" else "订阅节目",
                    enabled = !subscribed,
                    onClick = onSubscribe,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        item {
            PrismSectionHeader(
                title = "单集",
                caption = "共 ${parsed.episodes.size} 集，点选播放",
                first = true,
            )
        }
        if (parsed.episodes.isEmpty()) {
            item { BoxEmptyState(title = "没有单集", message = "这个节目暂时没有可播放的内容") }
        } else {
            itemsIndexed(parsed.episodes, key = { _, ep -> ep.uid }) { i, ep ->
                PrismListGroup {
                    PrismListRow(
                        title = ep.title,
                        subtitle = buildString {
                            if (ep.pubDate.isNotBlank()) append(ep.pubDate.take(22))
                            if (ep.durationSec > 0) {
                                if (isNotEmpty()) append(" · ")
                                append(BoxFormat.duration(ep.durationSec))
                            }
                        }.ifBlank { "可播放" },
                        leading = {
                            PrismBarButton(onClick = { onPlay(ep) }) {
                                MochiLucideIcon(
                                    name = if (ep.uid == currentUid && playerState.isPlaying) "pause" else "play",
                                    contentDescription = "播放",
                                    tint = colors.primary,
                                    size = 22.dp,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        },
                        trailing = {
                            PrismBarButton(onClick = { onDownload(ep) }) {
                                MochiLucideIcon(
                                    name = "download",
                                    contentDescription = "下载",
                                    tint = colors.onSurfaceVariant,
                                    size = 22.dp,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        },
                        showDivider = i < parsed.episodes.lastIndex,
                        onClick = { onPlay(ep) },
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 节目详情（单集列表）

@Composable
private fun FeedDetail(
    feed: PodcastFeed,
    playerState: PodcastPlayer.State,
    currentUid: String?,
    onPlay: (PodcastEpisode) -> Unit,
    onDownload: (PodcastEpisode) -> Unit,
    onTogglePlayed: (PodcastEpisode) -> Unit,
) {
    if (feed.episodes.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            BoxEmptyState(title = "没有单集", message = "这个 feed 暂时没有可播放的节目")
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 96.dp),
        // 每项是一张独立卡片：用 prism 统一的卡片间距，别让它们贴在一起
        verticalArrangement = Arrangement.spacedBy(PrismMetrics.listCardGap),
    ) {
        item {
            PrismSectionHeader(
                title = "全部单集",
                caption = "共 ${feed.episodes.size} 集，${feed.unplayedCount} 集未听",
                first = true,
            )
        }
        item {
            PrismListGroup {
                feed.episodes.forEachIndexed { i, ep ->
                    val isPlaying = ep.uid == currentUid && playerState.isPlaying
                    PrismListRow(
                        title = ep.title,
                        subtitle = buildString {
                            if (ep.pubDate.isNotBlank()) append(ep.pubDate.take(22))
                            if (ep.durationSec > 0) {
                                if (isNotEmpty()) append(" · ")
                                append(BoxFormat.duration(ep.durationSec))
                            }
                        }.ifBlank { "可播放" },
                        leading = {
                            PrismBarButton(onClick = { onPlay(ep) }) {
                                MochiLucideIcon(
                                    name = if (isPlaying) "pause" else "play",
                                    contentDescription = if (isPlaying) "暂停" else "播放",
                                    tint = LocalPrismColors.current.primary,
                                    size = 22.dp,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        },
                        trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                PrismBarButton(onClick = { onTogglePlayed(ep) }) {
                                    MochiLucideIcon(
                                        name = "check",
                                        contentDescription = "标记已听",
                                        tint = if (ep.uid in feed.played) LocalPrismColors.current.primary
                                        else LocalPrismColors.current.onSurfaceVariant.copy(alpha = 0.4f),
                                        size = 22.dp,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                PrismBarButton(onClick = { onDownload(ep) }) {
                                    MochiLucideIcon(
                                        name = "download",
                                        contentDescription = "下载",
                                        tint = LocalPrismColors.current.onSurfaceVariant,
                                        size = 22.dp,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        },
                        showDivider = i < feed.episodes.lastIndex,
                        onClick = { onPlay(ep) },
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 发现页

@Composable
private fun Discover(onPreview: (PodcastPreview) -> Unit) {
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    var mode by remember { mutableIntStateOf(1) } // 0 搜索 / 1 榜单（默认榜单）
    var query by remember { mutableStateOf("") }
    var genre by remember { mutableStateOf("") }

    var all by remember { mutableStateOf<List<PodcastPreview>>(emptyList()) } // 已取回的全部
    var shownCount by remember { mutableIntStateOf(0) } // 当前展示条数（本地分页）
    var searchOffset by remember { mutableIntStateOf(0) } // 搜索下一页 offset
    var hasMore by remember { mutableStateOf(true) } // 是否还有更多
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }

    val pageSize = 24

    /** 搜索：首次或换分类时从头拉；loadMore 时按 offset 拉下一页并去重追加。 */
    suspend fun runSearch(reset: Boolean = true) {
        if (reset) {
            loading = true; searchOffset = 0; hasMore = true
        } else {
            if (!hasMore || loadingMore) return
            loadingMore = true
        }
        searched = true
        val page = withContext(Dispatchers.IO) {
            PodcastApi.search(query, PodcastApi.DEFAULT_REGION, genre, searchOffset, pageSize)
        }
        val seen = if (reset) HashSet<String>() else HashSet(all.map { it.fetchUrl })
        val fresh = page.filter { seen.add(it.fetchUrl) }
        all = if (reset) fresh else all + fresh
        searchOffset += page.size
        // 返回不足一页说明到头了；Apple 的 offset 越界会返回空
        hasMore = page.size >= pageSize
        if (reset) shownCount = all.size
        loading = false; loadingMore = false
    }

    /** 榜单：一次拉 200 条，滚动时本地分批放开，避免重复请求。 */
    suspend fun runTop() {
        loading = true; searched = true
        hasMore = true; searchOffset = 0
        all = withContext(Dispatchers.IO) {
            PodcastApi.top(PodcastApi.DEFAULT_REGION, genre, 200)
        }
        shownCount = minOf(pageSize, all.size)
        hasMore = shownCount < all.size
        loading = false
    }

    suspend fun loadMore() {
        if (loading || loadingMore || !hasMore) return
        if (mode == 1) {
            // 榜单：本地放开下一批
            val next = minOf(shownCount + pageSize, all.size)
            shownCount = next
            hasMore = next < all.size
        } else {
            runSearch(reset = false)
        }
    }

    LaunchedEffect(Unit) { runTop() }

    // 滚到底部（倒数 4 项内）触发加载更多
    LaunchedEffect(gridState) {
        snapshotFlow {
            val info = gridState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            last >= info.totalItemsCount - 4 && info.totalItemsCount > 0
        }.collect { atEnd ->
            if (atEnd) loadMore()
        }
    }

    val shown = all.take(shownCount)

    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 榜单 / 搜索 切换
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrismChip(text = "榜单", selected = mode == 1, onClick = {
                    if (mode == 1) return@PrismChip
                    mode = 1
                    all = emptyList(); shownCount = 0; searched = false; hasMore = true
                    scope.launch { runTop() }
                })
                PrismChip(text = "搜索", selected = mode == 0, onClick = {
                    if (mode == 0) return@PrismChip
                    mode = 0
                    all = emptyList(); shownCount = 0; searched = false; hasMore = true
                    if (query.isNotBlank()) scope.launch { runSearch() }
                })
            }
        }
        // 搜索框（仅搜索模式）
        if (mode == 0) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                PrismSearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "搜索播客节目，回车搜索",
                    onSearch = { scope.launch { runSearch() } },
                )
            }
        }
        // 分类横排 chip（参考小米壁纸）；切换即按该分类重新拉取
        item(span = { GridItemSpan(maxLineSpan) }) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(PodcastApi.genres, key = { _, entry -> entry.first }) { _, entry ->
                    val (id, label) = entry
                    PrismChip(
                        text = label,
                        selected = genre == id,
                        onClick = {
                            if (genre == id) return@PrismChip
                            genre = id
                            scope.launch { if (mode == 0) runSearch() else runTop() }
                        },
                    )
                }
            }
        }
        // 计数 / 数据源说明
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text(
                text = buildString {
                    append(if (loading) "读取中…" else "已显示 ${shown.size} 个节目")
                    append("，Apple Podcasts（中国大陆）")
                },
                style = PrismType.Caption2,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 2.dp),
            )
        }
        when {
            loading && all.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                BoxLoadingHint("读取 Apple Podcasts…")
            }
            all.isEmpty() && searched -> item(span = { GridItemSpan(maxLineSpan) }) {
                BoxEmptyState(title = "没有结果", message = "换个分类或关键词试试")
            }
            else -> {
                gridItemsIndexed(shown, key = { _, p -> p.fetchUrl }) { _, p ->
                    PodcastGridCell(preview = p, onClick = { onPreview(p) })
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    when {
                        loadingMore -> BoxLoadingHint("加载更多…")
                        hasMore -> BoxLoadingHint("继续下滑加载更多")
                        all.isNotEmpty() -> Text(
                            text = "已加载全部 ${all.size} 个节目",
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

/** 发现页两列网格里的一个节目卡片：封面 + 标题 + 作者，布局对齐小米壁纸网格。 */
@Composable
private fun PodcastGridCell(preview: PodcastPreview, onClick: () -> Unit) {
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
                url = preview.imageUrl.ifBlank { null },
                modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                corner = 0.dp,
                fill = true,
            )
            Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                // 名称过长时滚动显示
                MarqueeText(
                    text = preview.title,
                    style = PrismType.Subheadline,
                    color = colors.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = preview.author.ifBlank { preview.genre },
                    style = PrismType.Caption2,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// ---------------------------------------------------------------- 预览 / 添加 / 播放条

@Composable
private fun SubscribePreviewSheet(p: PendingSubscribe, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    PrismModalSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        PrismSheetHeader(title = p.parsed.title.ifBlank { "订阅播客" }, subtitle = p.parsed.author.ifBlank { null })
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MusicCover(url = p.parsed.imageUrl.ifBlank { null }, size = 72.dp, corner = 14.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = p.parsed.description.ifBlank { "共 ${p.parsed.episodes.size} 集" },
                        style = PrismType.Footnote,
                        color = LocalPrismColors.current.onSurfaceVariant,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            PrismButton(text = "订阅（${p.parsed.episodes.size} 集）", onClick = onConfirm, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun AddFeedSheet(
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
    onImportOpml: (String) -> Unit,
    onExportOpml: () -> Unit,
) {
    val context = LocalContext.current
    var url by remember { mutableStateOf("") }
    var showOpml by remember { mutableStateOf(false) }
    var opmlText by remember { mutableStateOf("") }
    PrismModalSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        PrismSheetHeader(title = "添加订阅源", subtitle = "粘贴 RSS 地址，或导入 OPML 备份")
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
            MochiTextField(
                value = url,
                onValueChange = { url = it },
                placeholder = "RSS / Atom feed 地址",
                leading = { MochiLucideIcon(
                    name = "link",
                    size = 22.dp,
                    contentDescription = null,
                ) },
                singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onGo = {
                    if (url.isNotBlank()) onSubmit(url.trim())
                }),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            PrismButton(
                text = "继续",
                enabled = url.isNotBlank(),
                onClick = { onSubmit(url.trim()) },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrismTonalButton(text = "导入 OPML", onClick = {
                    opmlText = readClipboard(context)
                    showOpml = true
                }, modifier = Modifier.weight(1f))
                PrismTonalButton(text = "导出 OPML", onClick = onExportOpml, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
        }
        if (showOpml) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text("剪贴板内容（OPML）：", style = PrismType.Footnote, color = LocalPrismColors.current.onSurfaceVariant)
                MochiTextField(
                    value = opmlText,
                    onValueChange = { opmlText = it },
                    singleLine = false,
                    maxLines = 6,
                    clearButton = false,
                    modifier = Modifier.fillMaxWidth().height(120.dp),
                )
                Spacer(Modifier.height(8.dp))
                PrismButton(text = "导入", enabled = opmlText.isNotBlank(), onClick = { onImportOpml(opmlText) }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun MiniPlayer(
    modifier: Modifier,
    title: String,
    subtitle: String,
    onOpen: () -> Unit,
    state: PodcastPlayer.State,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onSkipBack: () -> Unit,
    onSkipForward: () -> Unit,
    onSpeed: () -> Unit,
    onSeek: (Long) -> Unit,
    onClose: () -> Unit,
) {
    val colors = LocalPrismColors.current
    // 播放器条改为不透明：用surface的下一级实色，而不是叠加在内容上的半透明层
    val fill = LocalPrismSurface.current.next.colorOf(colors)
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
            .background(fill)
            .clickable(onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = PrismType.SubheadlineEmphasized, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = PrismType.Caption2, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            PrismBarButton(onClick = onSpeed) {
                Text("${state.speed}x", style = PrismType.Caption1, color = colors.primary)
            }
            PrismBarButton(onClick = onClose) {
                MochiLucideIcon(
                    name = "trash",
                    contentDescription = "关闭播放",
                    tint = colors.onSurfaceVariant,
                    size = 22.dp,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        MochiSlider(
            value = if (state.progress.isNaN()) 0f else state.progress,
            onValueChange = { onSeek((it * state.durationMs).toLong()) },
            modifier = Modifier.fillMaxWidth().height(20.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
            PrismBarButton(onClick = onSkipBack) { MochiLucideIcon(
                name = "rewind",
                contentDescription = "退 15 秒",
                tint = colors.onSurface,
                size = 22.dp,
                modifier = Modifier.size(22.dp),
            ) }
            Spacer(Modifier.width(12.dp))
            PrismBarButton(onClick = onToggle) {
                MochiLucideIcon(
                    name = if (state.isPlaying) "pause" else "play",
                    contentDescription = if (state.isPlaying) "暂停" else "播放",
                    tint = colors.primary,
                    size = 22.dp,
                    modifier = Modifier.size(28.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            PrismBarButton(onClick = onSkipForward) { MochiLucideIcon(
                name = "fast-forward",
                contentDescription = "进 30 秒",
                tint = colors.onSurface,
                size = 22.dp,
                modifier = Modifier.size(22.dp),
            ) }
            Spacer(Modifier.width(12.dp))
            PrismBarButton(onClick = onNext) { Text("下一集", style = PrismType.Caption1, color = colors.onSurface) }
        }
    }
}

// ---------------------------------------------------------------- 小工具

/**
 * 文件名里的非法字符（路径分隔符等）。
 *
 * 之前这里每次调用都新建一个 [Regex]：Regex 的编译不便宜，
 * 而这个名字要走一集一集地算，属于白花的钱。提到顶层只编译一次。
 */
private val UNSAFE_FS_NAME = Regex("""[\\/:*?"<>|]""")

private fun safeName(title: String): String = title.trim()
    .replace(UNSAFE_FS_NAME, "_")
    .ifBlank { "podcast-episode" }
    .take(120)

private fun extensionOf(ep: PodcastEpisode): String {
    val mime = ep.mimeType.lowercase()
    val fromMime = when {
        mime.contains("mpeg") || mime.contains("mp3") -> ".mp3"
        mime.contains("mp4") || mime.contains("m4a") || mime.contains("aac") -> ".m4a"
        mime.contains("ogg") -> ".ogg"
        mime.contains("opus") -> ".opus"
        mime.contains("wav") -> ".wav"
        else -> ""
    }
    if (fromMime.isNotBlank()) return fromMime
    val urlPath = ep.enclosureUrl.substringBefore('?').lowercase()
    return listOf(".mp3", ".m4a", ".aac", ".ogg", ".opus", ".wav", ".flac")
        .firstOrNull { urlPath.endsWith(it) } ?: ".mp3"
}

private fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(android.content.ClipData.newPlainText("OPML", text))
}

private fun readClipboard(context: Context): String = runCatching {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
}.getOrDefault("")
