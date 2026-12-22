package com.bacosta.d.box

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.music.MusicCover
import com.bacosta.d.box.radio.RadioApi
import com.bacosta.d.box.radio.RadioPlayer
import com.bacosta.d.box.radio.RadioStation
import com.bacosta.d.box.radio.RadioStore
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 在线电台工具（国内电台）。
 *
 * 目录走 radio-browser.info，请求固定带 `countrycode=CN`，只列国内电台；
 * 支持按标签筛选、按名称搜索、收藏。播放复用音乐 · 播客共用的那个
 * MediaSession 播放器（靠 mediaId 前缀区分归属），后台与通知栏随之接管。
 *
 * 分页与播客工具一致：首屏只取一小页，滚到底部续下一页（带 offset，不重复）。
 *
 * ★ 续页触发要**独立于列表本身的状态**：这一页的「正在播放」条会在播放状态变化时
 * 重组整个 Column，列表作为其中的子项会被重新组合，`layoutInfo` 会瞬间清空；
 * 把触发逻辑绑在 `snapshotFlow { layoutInfo }` 上的话，它会长期读到空布局，
 * 用户怎么滑都不再续页（早期版本就是这样「滚到底不加载」）。因此这里分两层：
 * 1. 观察 `listState.isScrollInProgress` 与首屏条数变化，每次落手都重新判断一次；
 * 2. 列表底部放一个「自动续页哨兵」item，它被组合出来就说明已经滚到底，
 *    直接触发加载，与布局回收无关。
 */
@Composable
fun RadioPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    val store = remember { RadioStore(context) }
    val listState = rememberLazyListState()

    var mode by remember { mutableIntStateOf(0) }      // 0 国内电台 / 1 搜索 / 2 收藏
    var tag by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var submittedQuery by remember { mutableStateOf("") }
    /** 换标签 / 提交搜索 / 点刷新都会 +1，用来触发同一次重拉。 */
    var searchStamp by remember { mutableIntStateOf(0) }

    var stations by remember { mutableStateOf(emptyList<RadioStation>()) }
    var favorites by remember { mutableStateOf(store.favorites()) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var hasMore by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }

    val playerState by RadioPlayer.state.collectAsState()
    val current by RadioPlayer.current.collectAsState()

    LaunchedEffect(Unit) { RadioPlayer.init(context) }

    suspend fun fetchPage(offset: Int): List<RadioStation> = withContext(Dispatchers.IO) {
        if (mode == 1 && submittedQuery.isNotBlank()) {
            RadioApi.searchByName(submittedQuery, tag = tag, offset = offset)
        } else {
            RadioApi.search(tag = tag, offset = offset)
        }
    }

    /** 条件变化：清空列表，重新拉第一页。 */
    suspend fun reload() {
        loading = true
        failed = false
        loadingMore = false
        hasMore = true
        val page = fetchPage(0)
        stations = page
        hasMore = page.size >= PAGE
        failed = page.isEmpty()
        loading = false
    }

    /** 滚到底部：按同一条件取下一页。重复进入时靠 loadingMore / hasMore 拦住。 */
    suspend fun loadMore() {
        if (loadingMore || !hasMore || loading || mode == 2) return
        loadingMore = true
        runCatching { fetchPage(stations.size) }
            .onSuccess { extra ->
                if (extra.isNotEmpty()) stations = stations + extra
                if (extra.size < PAGE) hasMore = false
            }
            .onFailure { hasMore = false }
        loadingMore = false
    }

    // 切页 / 换标签 / 提交搜索 / 刷新都会换 searchStamp，统一在这里重拉。
    LaunchedEffect(mode, tag, searchStamp) {
        if (mode != 2) reload()
    }

    // 落手后重新判断一次是否已到底：不依赖 layoutInfo 的单次快照是否可用。
    LaunchedEffect(listState, mode) {
        snapshotFlow { listState.isScrollInProgress }
            .collect { scrolling ->
                if (!scrolling) {
                    val info = listState.layoutInfo
                    val last = info.visibleItemsInfo.lastOrNull()?.index ?: return@collect
                    if (info.totalItemsCount > 0 && last >= info.totalItemsCount - 2) loadMore()
                }
            }
    }

    fun play(station: RadioStation) {
        RadioPlayer.play(station, store)
        favorites = store.favorites()
    }

    fun toggleFavorite(station: RadioStation) {
        val added = store.toggleFavorite(station)
        favorites = store.favorites()
        toast(context, if (added) "已加入收藏" else "已从收藏移除")
    }

    PrismScaffold(
        title = "电台",
        subtitle = "国内在线电台",
        leading = { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回") },
        leadingOnClick = onBack,
        actions = {
            PrismBarButton(onClick = { searchStamp++ }) {
                Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = colors.onSurface)
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {

            // ---- 两个分页：默认是国内电台列表，另有搜索与收藏
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PrismChip(text = "搜索", selected = mode == 1, onClick = { mode = 1 })
                PrismChip(text = "收藏", selected = mode == 2, onClick = {
                    favorites = store.favorites()
                    mode = 2
                })
            }
            Spacer(Modifier.height(8.dp))

            if (mode == 1) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) {
                        TextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text("搜索国内电台名称") },
                            singleLine = true,
                            keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                                onSearch = {
                                    submittedQuery = query.trim()
                                    searchStamp++
                                },
                            ),
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                imeAction = ImeAction.Search,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    PrismTonalButton(
                        text = "搜索",
                        onClick = {
                            submittedQuery = query.trim()
                            searchStamp++
                        },
                    )
                }
                Spacer(Modifier.height(8.dp))
            }

            if (mode != 2) {
                // 标签筛选：切换即按该标签重拉
                LazyRow(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(RadioApi.tags) { entry ->
                        val (value, label) = entry
                        PrismChip(
                            text = label,
                            selected = tag == value,
                            onClick = { if (tag != value) tag = value },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (mode == 2) {
                    if (favorites.isEmpty()) {
                        BoxEmptyState(title = "还没有收藏", message = "在电台列表点星标即可收藏")
                    } else {
                        StationList(
                            state = listState,
                            stations = favorites,
                            favorites = favorites,
                            loading = false,
                            loadingMore = false,
                            hasMore = false,
                            failed = false,
                            currentUid = current?.uid,
                            isPlaying = playerState.isPlaying,
                            onPlay = ::play,
                            onFavorite = ::toggleFavorite,
                            onReachEnd = {},
                        )
                    }
                } else {
                    StationList(
                        state = listState,
                        stations = stations,
                        favorites = favorites,
                        loading = loading,
                        loadingMore = loadingMore,
                        hasMore = hasMore,
                        failed = failed,
                        currentUid = current?.uid,
                        isPlaying = playerState.isPlaying,
                        onPlay = ::play,
                        onFavorite = ::toggleFavorite,
                        onReachEnd = { scope.launch { loadMore() } },
                    )
                }
            }

            // ---- 常驻「正在播放」条
            current?.let { station ->
                PrismCard(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    padding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    radius = PrismCorners.card,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MusicCover(
                            url = station.favicon.ifBlank { null },
                            size = 44.dp,
                            corner = 10.dp,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = if (playerState.buffering) "正在缓冲…" else "LIVE",
                                style = PrismType.Caption2,
                                color = colors.primary,
                            )
                            Text(
                                text = station.name,
                                style = PrismType.SubheadlineEmphasized,
                                color = colors.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (playerState.error != null) {
                                Text(
                                    text = playerState.error!!,
                                    style = PrismType.Caption2,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        PrismBarButton(onClick = { RadioPlayer.togglePlayPause() }) {
                            Icon(
                                if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (playerState.isPlaying) "暂停" else "播放",
                                tint = colors.primary,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                        PrismBarButton(onClick = { RadioPlayer.stop() }) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "关闭播放",
                                tint = colors.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 每页条数（过滤掉没有流地址的条目之后仍要凑满这么多）。
 *
 * 与播客工具一致：首屏只取一小页，界面尽快出来；滚到底部再按同一条件
 * 续下一页。目录一页里常混着无流地址的台，过滤后不足一页，所以由
 * [RadioApi] 内部补拉凑满，这边只按「已加载条数」推进 offset。
 */
private const val PAGE = RadioApi.PAGE

@Composable
private fun StationList(
    state: LazyListState,
    stations: List<RadioStation>,
    favorites: List<RadioStation>,
    loading: Boolean,
    loadingMore: Boolean,
    hasMore: Boolean,
    failed: Boolean,
    currentUid: String?,
    isPlaying: Boolean,
    onPlay: (RadioStation) -> Unit,
    onFavorite: (RadioStation) -> Unit,
    /** 列表底部的续页哨兵被组合出来时回调（已经滑到底）。 */
    onReachEnd: () -> Unit,
) {
    val colors = LocalPrismColors.current
    when {
        loading && stations.isEmpty() -> BoxLoadingHint("读取国内电台…")
        failed && stations.isEmpty() -> BoxEmptyState(
            title = "读取失败",
            message = "检查网络连接后再点右上角刷新",
        )
        stations.isEmpty() -> BoxEmptyState(title = "没有电台", message = "换个标签或关键词试试")
        else -> LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 12.dp),
        ) {
            itemsIndexed(stations, key = { _, s -> s.uid }) { _, station ->
                val isFavorite = favorites.any { it.uid == station.uid }
                val isCurrent = station.uid == currentUid
                PrismListRow(
                    title = station.name,
                    subtitle = station.subtitle,
                    leading = {
                        MusicCover(
                            url = station.favicon.ifBlank { null },
                            size = 40.dp,
                            corner = 10.dp,
                        )
                    },
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PrismBarButton(onClick = { onFavorite(station) }) {
                                Icon(
                                    if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = if (isFavorite) "取消收藏" else "收藏",
                                    tint = if (isFavorite) colors.primary else colors.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            PrismBarButton(onClick = { onPlay(station) }) {
                                Icon(
                                    if (isCurrent && isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = "播放",
                                    tint = if (isCurrent) colors.primary else colors.onSurface,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                    },
                    onClick = { onPlay(station) },
                )
            }
            // 续页哨兵：只要它进入组合就说明已经到底，直接请求下一页。
            // LaunchedEffect(key = 当前条数) 在每次新增数据后不会再触发，
            // 因此到底才组合一次，不会连拉多页。
            if (hasMore || loadingMore) {
                item(key = "load-more") {
                    LaunchedEffect(stations.size) {
                        if (!loadingMore) onReachEnd()
                    }
                    BoxLoadingHint(if (loadingMore) "加载更多…" else "下滑加载更多")
                }
            } else if (stations.isNotEmpty()) {
                item(key = "end") {
                    Text(
                        text = "已经到底了 · 共 ${stations.size} 个电台",
                        style = PrismType.Caption2,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                    )
                }
            }
        }
    }
}
