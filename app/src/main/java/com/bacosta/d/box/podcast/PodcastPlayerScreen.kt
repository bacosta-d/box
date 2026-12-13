package com.bacosta.d.box.podcast

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.music.MusicCover
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.LocalPrismSurface
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismMeter
import io.github.prism.ui.PrismSpinner
import io.github.prism.ui.PrismType

/**
 * 播客播放器主界面，与音乐播放器 [com.bacosta.d.box.music.MusicPlayerScreen] 结构一致：
 * 1. 大封面卡（正方形，占上半屏）；
 * 2. 当前单集的简介（类似歌词位，滚动显示几行）；
 * 3. 单集名 + 节目名；
 * 4. 进度条（固定底部，不随滑动）；
 * 5. 底部三个控件：倍速、播放 / 暂停、下载。
 *
 * 整页放进 [VerticalPager]，一页一集，滑到相邻页就切到那一集。
 */
@Composable
fun PodcastPlayerScreen(
    item: PodcastPlayer.Item?,
    queue: List<PodcastPlayer.Item>,
    currentIndex: Int,
    state: PodcastPlayer.State,
    onToggle: () -> Unit,
    onPlayAt: (Int) -> Unit,
    onCycleSpeed: () -> Unit,
    onDownload: () -> Unit,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPrismColors.current

    val pagerState = rememberPagerState(initialPage = currentIndex.coerceAtLeast(0)) {
        maxOf(1, queue.size)
    }
    // 播放器切集（通知栏、播完自动下一集）时，分页器跟过去
    LaunchedEffect(currentIndex) {
        val target = currentIndex.coerceAtLeast(0)
        if (target < pagerState.pageCount && pagerState.currentPage != target) {
            pagerState.animateScrollToPage(target)
        }
    }
    // 手指滑到新页：切过去（settledPage 停稳后才触发，避免拖动中反复切）
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { page ->
            if (page != currentIndex && page in queue.indices) onPlayAt(page)
        }
    }

    Column(modifier.fillMaxSize()) {
        VerticalPager(
            state = pagerState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            // 同一集可能在不同订阅里出现，key 带上页码避免重复 key 崩溃
            key = { index -> "${queue.getOrNull(index)?.episode?.uid ?: "empty"}#$index" },
        ) { page ->
            val shown = queue.getOrNull(page) ?: item
            EpisodePage(
                item = shown,
                isCurrent = shown != null && shown.episode.uid == item?.episode?.uid,
                error = if (shown != null && shown.episode.uid == item?.episode?.uid) state.error else null,
            )
        }

        // 进度条与底部控件固定在页面下方，不参与滑动（与音乐一致）
        Spacer(Modifier.height(16.dp))
        PrismMeter(
            fraction = if (state.progress.isNaN()) 0f else state.progress,
            height = 4.dp,
            modifier = Modifier.padding(horizontal = 22.dp),
        )
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 22.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 左：倍速（对应音乐左下的播放模式）
            PrismBarButton(onClick = onCycleSpeed) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.Speed,
                        contentDescription = "倍速",
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(2.dp))
                    Text("${state.speed}x", style = PrismType.Caption2, color = colors.onSurfaceVariant)
                }
            }
            // 中：播放 / 暂停
            PrismBarButton(onClick = onToggle) {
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
            // 右：下载（对应音乐右下的播放列表）
            PrismBarButton(onClick = onDownload) {
                Icon(
                    Icons.Rounded.Download,
                    contentDescription = "下载",
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

/** 分页里的一页：大封面卡 + 简介 + 单集名与节目名（与音乐的一页结构一致）。 */
@Composable
private fun EpisodePage(
    item: PodcastPlayer.Item?,
    isCurrent: Boolean,
    error: String?,
) {
    val colors = LocalPrismColors.current
    val surface = LocalPrismSurface.current.next.colorOf(colors)
    val ep = item?.episode
    val feedTitle = item?.feedTitle?.ifBlank { item.origin }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 22.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // 大封面卡：正方形
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(20.dp))
                .background(colors.onSurface.copy(alpha = 0.06f)),
        ) {
            MusicCover(
                url = ep?.imageUrl?.ifBlank { null },
                fill = true,
                corner = 0.dp,
                modifier = Modifier.fillMaxSize(),
            )
        }

        // 简介（类似音乐的歌词位）：单集说明，最多四行
        if (!ep?.description.isNullOrBlank()) {
            Text(
                text = ep!!.description,
                style = PrismType.Body,
                color = colors.onSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            Text(
                text = "这集没有简介",
                style = PrismType.Body,
                color = colors.onSurfaceVariant,
            )
        }

        // 单集名 + 节目名（一组，紧贴底部）
        Column {
            Text(
                text = ep?.title ?: "还没有播放",
                style = PrismType.Title2,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = feedTitle ?: "订阅一档播客后点单集开始播放",
                style = PrismType.Body,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (isCurrent && error != null) {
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
