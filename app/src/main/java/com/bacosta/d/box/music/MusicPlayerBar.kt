package com.bacosta.d.box.music

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismMeter
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSheetNote
import io.github.prism.ui.PrismSpinner
import io.github.prism.ui.PrismType

/**
 * 播放器主界面（音乐工具的默认页）。
 *
 * 布局自上而下：
 * 1. 大封面卡（占上半屏），卡内底部是当前歌词；
 * 2. 当前行 + 下一行歌词预览；
 * 3. 歌名 + 音质 / 来源标签，歌手行；
 * 4. 进度条；
 * 5. 底部三个控件：播放模式、播放 / 暂停、播放列表。
 *
 * **上下滑动切歌**：整页放进 [VerticalPager]，一页一首歌，滑到相邻页就切歌。
 * 底部控件与进度条固定在页面外，不跟着滑。
 */
@Composable
fun MusicPlayerScreen(
    track: MusicTrack?,
    state: MusicPlayer.State,
    favorite: Boolean,
    lyrics: List<LrcLine>,
    queue: List<MusicTrack>,
    queueIndex: Int,
    onSearch: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onCycleMode: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDownload: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenQueue: () -> Unit,
    onPlayAt: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPrismColors.current
    // 没在播歌时也要显示播放器布局（不是空白页）：占位曲目走同一套 UI，
    // 控件点了就跳搜索（见下面的 onXxx 包装）。
    val placeholder = remember {
        MusicTrack(
            uid = "__placeholder__",
            source = MusicSource.NETEASE,
            songId = "",
            title = "还没有播放",
            artist = "搜歌名或歌手，点一下就能播放",
        )
    }
    val shown = track ?: placeholder
    val empty = track == null

    // 当前唱到第几行：最后一条时间不超过播放位置的歌词
    val active = remember(state.positionMs, lyrics) {
        if (lyrics.isEmpty()) -1 else lyrics.indexOfLast { it.time <= state.positionMs / 1000.0 }
    }

    // 分页器跟随播放器：播放器切歌（通知栏、播完自动下一首）时滑过去
    val pagerState = rememberPagerState(initialPage = queueIndex.coerceAtLeast(0)) {
        maxOf(1, queue.size)
    }
    LaunchedEffect(queueIndex) {
        val target = queueIndex.coerceAtLeast(0)
        if (target < pagerState.pageCount && pagerState.currentPage != target) {
            pagerState.animateScrollToPage(target)
        }
    }
    // 手指滑到新页：切过去。settledPage 是「停稳了」，避免拖动过程中反复触发。
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { page ->
            if (page != queueIndex && page in queue.indices) onPlayAt(page)
        }
    }

    Column(modifier.fillMaxSize()) {
        VerticalPager(
            state = pagerState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            // 队列里历史数据可能有重复 uid，key 必须带上页码才能保证唯一
            key = { index -> "${queue.getOrNull(index)?.uid ?: "empty"}#$index" },
        ) { page ->
            val item = queue.getOrNull(page) ?: shown
            val isCurrent = item.uid == shown.uid
            TrackPage(
                track = item,
                // 空态时封面下方给一行引导文案，代替歌词
                hint = if (empty) "去搜索一首歌开始播放" else null,
                lyrics = if (isCurrent) lyrics else emptyList(),
                active = if (isCurrent) active else -1,
                error = if (isCurrent) state.error else null,
                // 收藏 / 下载只挂在当前这一页的歌手名下方；空态点了就跳搜索
                favorite = favorite,
                showActions = isCurrent,
                onToggleFavorite = if (empty) onSearch else onToggleFavorite,
                onDownload = if (empty) onSearch else onDownload,
            )
        }

        // 进度条与底部控件固定在页面下方，不参与滑动。
        // 与上方歌手信息留出更宽的间距，避免歌手名贴着进度条。
        Spacer(Modifier.height(16.dp))
        SeekableProgressBar(
            state = state,
            enabled = !empty && state.durationMs > 0L,
            onSeek = onSeek,
            modifier = Modifier.padding(horizontal = 22.dp),
        )
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 22.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PrismBarButton(onClick = if (empty) onSearch else onCycleMode) {
                Icon(
                    imageVector = when (state.playMode) {
                        PlayMode.LIST -> Icons.Rounded.Repeat
                        PlayMode.SINGLE -> Icons.Rounded.RepeatOne
                        PlayMode.SHUFFLE -> Icons.Rounded.Shuffle
                    },
                    contentDescription = state.playMode.label,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(24.dp),
                )
            }
            PrismBarButton(onClick = if (empty) onSearch else onToggle) {
                if (state.buffering) {
                    PrismSpinner(diameter = 28.dp)
                } else {
                    Icon(
                        if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (state.isPlaying) "暂停" else "播放",
                        tint = colors.onSurface,
                        modifier = Modifier.size(34.dp),
                    )
                }
            }
            PrismBarButton(onClick = if (empty) onSearch else onOpenQueue) {
                Icon(
                    Icons.Rounded.QueueMusic,
                    contentDescription = "播放列表",
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** 分页里的一页：大封面卡 + 歌词预览 + 歌名歌手。 */
@Composable
private fun TrackPage(
    track: MusicTrack,
    hint: String? = null,
    lyrics: List<LrcLine>,
    active: Int,
    error: String?,
    favorite: Boolean = false,
    showActions: Boolean = false,
    onToggleFavorite: () -> Unit = {},
    onDownload: () -> Unit = {},
) {
    val colors = LocalPrismColors.current
    // 三块（封面 / 歌词 / 歌名歌手）用 SpaceBetween 均分剩余空间：
    // 歌词上下间距一致、整体被抬高，歌名歌手紧贴底部，留白不会堆在某一处。
    Column(
        Modifier.fillMaxSize().padding(horizontal = 22.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // 大封面卡：**正方形**（高度 = 宽度），不再吃掉整屏剩余高度。
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(20.dp))
                .background(colors.onSurface.copy(alpha = 0.06f)),
        ) {
            MusicCover(
                url = track.cover,
                fill = true,
                corner = 0.dp,
                modifier = Modifier.fillMaxSize(),
            )
        }

        // 歌词预览：当前行 + 后三行（原来的两行太少，歌名上方空得慌）
        if (hint != null) {
            Text(
                text = hint,
                style = PrismType.Title3,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else if (lyrics.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                (active..minOf(active + 3, lyrics.lastIndex)).forEach { i ->
                    if (i < 0) return@forEach
                    val line = lyrics[i]
                    Text(
                        text = line.text,
                        style = if (i == active) PrismType.Title3 else PrismType.Body,
                        color = if (i == active) colors.onSurface else colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            Text(
                text = "这首歌没有歌词",
                style = PrismType.Body,
                color = colors.onSurfaceVariant,
            )
        }

        // 歌名 + 歌手（一组，紧贴底部，与上方歌词之间由 SpaceBetween 均分剩余空间）
        Column {
            // 歌名 + 标签行
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = track.displayTitle,
                    style = PrismType.Title2,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(10.dp))
                MusicTag(text = track.source.label)
                track.quality?.takeIf { it.isNotBlank() }?.let {
                    Spacer(Modifier.width(6.dp))
                    MusicTag(text = it)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = track.displayArtist + if (track.album.isNotBlank()) " | ${track.album}" else "",
                style = PrismType.Body,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            // 歌手名下方：收藏 + 下载（从播放列表挪过来）
            if (showActions) {
                Spacer(Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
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
                }
            }

            if (error != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = error,
                    style = PrismType.Caption1,
                    color = colors.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 歌名右侧的小标签：来源、音质。 */
@Composable
private fun MusicTag(text: String) {
    val colors = LocalPrismColors.current
    Text(
        text = text,
        style = PrismType.Caption2,
        color = colors.onSurfaceVariant,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(colors.onSurface.copy(alpha = 0.10f))
            .padding(horizontal = 6.dp, vertical = 3.dp),
    )
}

/** 搜索框 + 来源开关，搜索页顶部用。 */
@Composable
fun MusicSearchHeader(
    keyword: String,
    onKeyword: (String) -> Unit,
    onSearch: () -> Unit,
    sources: Set<MusicSource>,
    onToggleSource: (MusicSource) -> Unit,
    searching: Boolean,
) {
    val colors = LocalPrismColors.current
    Column(Modifier.fillMaxWidth()) {
        PrismSearchField(
            value = keyword,
            onValueChange = onKeyword,
            placeholder = "歌名或歌手，回车搜索",
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MusicSource.entries.forEach { source ->
                val on = source in sources
                Text(
                    text = source.label,
                    style = if (on) PrismType.FootnoteEmphasized else PrismType.Footnote,
                    color = if (on) colors.primary else colors.onSurfaceVariant,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            if (on) colors.primary.copy(alpha = 0.14f)
                            else colors.onSurface.copy(alpha = 0.06f),
                        )
                        .clickable { onToggleSource(source) }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            if (searching) PrismSpinner(diameter = 18.dp)
        }
    }
}

/**
 * 可拖动的播放进度条。
 *
 * - 拖动中只更新本地预览，不反复 seek（避免卡顿与抢播放器），松手才真正 [onSeek]；
 * - 单击轨道任意位置直接跳到该位置；
 * - 轨道加高触摸区（28dp）方便手指点按，视觉上仍是 4dp 细条；
 * - 下方显示「已播 / 总时长」，拖动时左边显示预览位置。
 */
@Composable
private fun SeekableProgressBar(
    state: MusicPlayer.State,
    enabled: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPrismColors.current
    val duration = state.durationMs.coerceAtLeast(0L)
    // 拖动中的预览位置（毫秒）；null 表示没在拖，跟随播放进度
    var dragging by remember { mutableStateOf<Long?>(null) }
    var trackWidth by remember { mutableIntStateOf(0) }

    val shownMs = (dragging ?: state.positionMs).coerceIn(0L, duration.coerceAtLeast(0L))
    val fraction = if (duration > 0L) (shownMs.toFloat() / duration).coerceIn(0f, 1f) else state.progress

    fun positionFor(x: Float): Long {
        if (trackWidth <= 0 || duration <= 0L) return 0L
        val f = (x / trackWidth).coerceIn(0f, 1f)
        return (f * duration).toLong()
    }

    Column(modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(28.dp)
                .pointerInput(enabled, trackWidth, duration) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        dragging = positionFor(down.position.x)
                        var lastX = down.position.x
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                if (change.position.x != lastX) {
                                    dragging = positionFor(change.position.x)
                                }
                                val target = dragging
                                dragging = null
                                if (target != null) onSeek(target)
                                change.consume()
                                break
                            }
                            lastX = change.position.x
                            dragging = positionFor(lastX)
                            change.consume()
                        }
                    }
                }
                .onGloballyPositioned { trackWidth = it.size.width },
            contentAlignment = Alignment.CenterStart,
        ) {
            // 视觉轨道（加高触摸区内的细条）
            PrismMeter(
                fraction = fraction,
                height = 4.dp,
                animate = dragging == null,
                modifier = Modifier.fillMaxWidth(),
            )
            // 拖动中显示一个小圆点，跟手指位置走
            if (dragging != null && trackWidth > 0) {
                val x = (fraction * trackWidth).coerceIn(0f, trackWidth.toFloat())
                Box(
                    Modifier
                        .offset { IntOffset(x.roundToInt() - 6.dp.roundToPx(), -4.dp.roundToPx()) }
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(colors.primary),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (dragging != null) formatMs(shownMs) else formatMs(state.positionMs),
                style = PrismType.Caption2,
                color = if (dragging != null) colors.primary else colors.onSurfaceVariant,
            )
            Text(
                text = formatMs(duration),
                style = PrismType.Caption2,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

/** 进度条之外的时长文案；`--:--` 表示还不知道。 */
internal fun formatMs(ms: Long): String {
    if (ms <= 0L) return "--:--"
    val total = ms / 1000
    return "%d:%02d".format(total / 60, total % 60)
}
