package com.bacosta.d.box

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bacosta.d.box.music.MusicCover
import com.bacosta.d.box.music.MusicLibrary
import com.bacosta.d.box.music.MusicPlayer
import com.bacosta.d.box.music.PlayMode
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismMeter
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.PrismSpinner
import io.github.prism.ui.PrismType
import io.github.prism.ui.tabular

/**
 * 面板页的音乐卡片：不进音乐工具就能控制播放。
 *
 * 布局：封面 + 歌名 / 歌手；第二行是播放顺序、上一首、播放暂停、下一首、
 * 收藏（播放顺序在最左、收藏在最右，三个播放控件居中）；
 * 最下面一行是进度条与两侧时间。
 *
 * 没在播歌时也显示播放器布局（占位封面 + 控件 + 进度条），点控件进音乐工具搜歌。
 * 卡片跟着 [MusicPlayer] 的状态流刷新，
 * 所以后台播放、切歌、暂停都会即时反映在这里。
 */
@Composable
fun DashboardMusicCard(
    onOpenMusic: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val library = remember { MusicLibrary(context) }

    // 面板页可能先于音乐工具启动，控制器要在这里就连上
    LaunchedEffect(Unit) { MusicPlayer.init(context) }
    val player by MusicPlayer.state.collectAsStateWithLifecycle()
    val track by MusicPlayer.track.collectAsStateWithLifecycle()
    val current = track

    // 没在播歌时也显示播放器布局（封面占位 + 控件 + 进度条），不是空白页。
    // 控件点了就跳音乐工具去搜歌。
    val placeholder = remember {
        com.bacosta.d.box.music.MusicTrack(
            uid = "__placeholder__",
            source = com.bacosta.d.box.music.MusicSource.NETEASE,
            songId = "",
            title = "还没有播放",
            artist = "点这里搜歌名或歌手",
        )
    }
    val shown = current ?: placeholder
    val empty = current == null

    PrismCard(
        modifier = Modifier.padding(horizontal = 16.dp),
        padding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
        radius = PrismCorners.xl,
    ) {
        // ---- 第一行：封面 + 歌名歌手
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.clickable(onClick = onOpenMusic)) {
                MusicCover(shown.cover, size = 56.dp, corner = 12.dp)
            }
            Spacer(Modifier.width(14.dp))
            Column(
                Modifier
                    .weight(1f)
                    .clickable(onClick = onOpenMusic),
            ) {
                Text(
                    text = shown.displayTitle,
                    style = PrismType.Title3,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = shown.displayArtist,
                    style = PrismType.Subheadline,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        // ---- 第二行：播放顺序在最左，上一首 / 播放暂停 / 下一首居中，收藏在最右
        // 收藏状态用可观察 state：切换后要立刻变图标（实心 / 空心 + 主题色），
        // 换歌时按新的 uid 重新读一次收藏表。
        var favorite by remember(shown.uid) {
            mutableStateOf(library.favorites().any { it.uid == shown.uid })
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 播放顺序：列表循环 / 单曲循环 / 随机播放，循环切换。样式与收藏统一（无底色）。
            CardGlyph(
                onClick = {
                    if (empty) {
                        onOpenMusic()
                    } else {
                        val next = when (player.playMode) {
                            PlayMode.LIST -> PlayMode.SINGLE
                            PlayMode.SINGLE -> PlayMode.SHUFFLE
                            PlayMode.SHUFFLE -> PlayMode.LIST
                        }
                        MusicPlayer.cyclePlayMode()
                        toast(context, next.label)
                    }
                },
            ) {
                Icon(
                    imageVector = when (player.playMode) {
                        PlayMode.LIST -> Icons.Rounded.Repeat
                        PlayMode.SINGLE -> Icons.Rounded.RepeatOne
                        PlayMode.SHUFFLE -> Icons.Rounded.Shuffle
                    },
                    contentDescription = "播放顺序",
                    tint = colors.onSurface,
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CardGlyph(onClick = { if (empty) onOpenMusic() else MusicPlayer.previous() }) {
                    Icon(
                        Icons.Rounded.SkipPrevious,
                        contentDescription = "上一首",
                        tint = colors.onSurface,
                        modifier = Modifier.size(28.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                CardGlyph(onClick = { if (empty) onOpenMusic() else MusicPlayer.togglePlayPause() }) {
                    if (player.buffering) {
                        PrismSpinner(diameter = 30.dp)
                    } else {
                        Icon(
                            if (player.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (player.isPlaying) "暂停" else "播放",
                            tint = colors.onSurface,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                CardGlyph(onClick = { if (empty) onOpenMusic() else MusicPlayer.next() }) {
                    Icon(
                        Icons.Rounded.SkipNext,
                        contentDescription = "下一首",
                        tint = colors.onSurface,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            // 收藏：实心 + 主题色表示已收藏，空心表示未收藏；点击立即更新
            CardGlyph(onClick = {
                if (empty) {
                    onOpenMusic()
                } else {
                    val added = library.toggleFavorite(shown)
                    favorite = added
                    toast(context, if (added) "已加入收藏" else "已从收藏移除")
                }
            }) {
                Icon(
                    if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = if (favorite) "取消收藏" else "收藏",
                    tint = if (favorite) colors.primary else colors.onSurface,
                    modifier = Modifier.size(24.dp),
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        // ---- 第三行：时间 + 进度条 + 时间
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = formatMs(player.positionMs),
                style = PrismType.Footnote.tabular(),
                color = colors.onSurfaceVariant,
            )
            Spacer(Modifier.width(12.dp))
            PrismMeter(
                fraction = player.progress,
                height = 6.dp,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = formatMs(player.durationMs),
                style = PrismType.Footnote.tabular(),
                color = colors.onSurfaceVariant,
            )
        }
    }
}

/** 卡片里的圆形图标按钮：48dp 命中区，按压有收缩。 */
@Composable
private fun CardGlyph(
    onClick: () -> Unit,
    background: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Transparent,
    content: @Composable () -> Unit,
) {
    PrismPressSurface(
        shape = CircleShape,
        modifier = Modifier.size(48.dp),
        fill = background,
        delay = false,
        pressScale = 0.9f,
        onClick = onClick,
    ) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { content() }
    }
}

private fun formatMs(ms: Long): String {
    if (ms <= 0L) return "00:00"
    val total = ms / 1000
    return "%02d:%02d".format(total / 60, total % 60)
}
