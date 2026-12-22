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
import androidx.compose.material.icons.rounded.FastForward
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bacosta.d.box.music.MusicCover
import com.bacosta.d.box.music.MusicLibrary
import com.bacosta.d.box.music.MusicPlayer
import com.bacosta.d.box.music.MusicTrack
import com.bacosta.d.box.music.PlayMode
import com.bacosta.d.box.podcast.PodcastPlayer
import com.bacosta.d.box.radio.RadioPlayer
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismMeter
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.PrismSpinner
import io.github.prism.ui.PrismType
import io.github.prism.ui.tabular
import io.github.prism.ui.prismGlassCapsule

/**
 * 面板页的播放卡片：不进工具就能控制正在播放的内容。
 *
 * 音乐与播客共用底层播放器（[AppPlayer]），这里跟着 [AppPlayer.kind] 判断当前是谁在播：
 * - 音乐：封面 / 歌名歌手 / 播放顺序 + 收藏，控制走 MusicPlayer；
 * - 播客：封面 / 单集名 / 订阅名，控制走 PodcastPlayer，左侧第一枚显示倍速。
 *
 * 没在播任何东西时仍显示播放器布局（占位 + 控件），点控件进音乐工具。
 */
@Composable
fun DashboardMusicCard(
    onOpenMusic: () -> Unit,
    onOpenPodcast: () -> Unit = {},
    onOpenRadio: () -> Unit = {},
) {
    val context = LocalContext.current
    val baseColors = LocalPrismColors.current
    val library = remember { MusicLibrary(context) }

    // 面板页可能先于工具启动，控制器在这里就连上
    LaunchedEffect(Unit) {
        MusicPlayer.init(context)
        PodcastPlayer.init(context)
        RadioPlayer.init(context)
    }
    val kind by AppPlayer.kind.collectAsStateWithLifecycle()
    val musicState by MusicPlayer.state.collectAsStateWithLifecycle()
    val musicTrack by MusicPlayer.track.collectAsStateWithLifecycle()
    val podcastState by PodcastPlayer.state.collectAsStateWithLifecycle()
    val podcastItem by PodcastPlayer.current.collectAsStateWithLifecycle()
    val radioState by RadioPlayer.state.collectAsStateWithLifecycle()
    val radioStation by RadioPlayer.current.collectAsStateWithLifecycle()

    val isPodcast = kind == AppPlayer.Kind.PODCAST && podcastItem != null
    val isRadio = kind == AppPlayer.Kind.RADIO && radioStation != null
    val isMusic = kind == AppPlayer.Kind.MUSIC && musicTrack != null

    // 统一展示字段
    val title: String
    val subtitle: String
    val cover: String?
    val playing: Boolean
    val buffering: Boolean
    val positionMs: Long
    val durationMs: Long
    val progress: Float
    when {
        isRadio -> {
            val s = radioStation!!
            title = s.name
            subtitle = "LIVE · ${s.country.ifBlank { s.subtitle }}"
            cover = s.favicon.ifBlank { null }
            playing = radioState.isPlaying
            buffering = radioState.buffering
            positionMs = 0L
            durationMs = 0L
            progress = 0f
        }
        isPodcast -> {
            val ep = podcastItem!!.episode
            title = ep.title
            subtitle = podcastItem!!.feedTitle.ifBlank { podcastItem!!.origin }
            cover = ep.imageUrl.ifBlank { null }
            playing = podcastState.isPlaying
            buffering = podcastState.buffering
            positionMs = podcastState.positionMs
            durationMs = podcastState.durationMs
            progress = podcastState.progress
        }
        isMusic -> {
            val t = musicTrack!!
            title = t.displayTitle
            subtitle = t.displayArtist
            cover = t.cover
            playing = musicState.isPlaying
            buffering = musicState.buffering
            positionMs = musicState.positionMs
            durationMs = musicState.durationMs
            progress = musicState.progress
        }
        else -> {
            title = "还没有播放"
            subtitle = "点这里搜歌名或歌手"
            cover = null
            playing = false
            buffering = false
            positionMs = 0L
            durationMs = 0L
            progress = 0f
        }
    }

    // 封面 → 莫奈渐变：主色从封面图提取，渐变与白字配色统一由 CoverMonet 生成。
    var coverSeed by remember(cover) { mutableStateOf(CoverMonet.cachedSeed(cover)) }
    LaunchedEffect(cover) {
        coverSeed = CoverMonet.loadSeed(cover)
    }
    val seedColor = coverSeed
    val cardBrush = remember(seedColor, baseColors.dark) {
        CoverMonet.gradient(seedColor, baseColors.dark)
    }
    val colors = remember(seedColor, baseColors.dark, cardBrush) {
        if (seedColor == null || cardBrush == null) {
            baseColors
        } else {
            CoverMonet.whiteInkScheme(seedColor, baseColors.dark)
        }
    }

    val empty = !isPodcast && !isMusic && !isRadio
    val openActive = if (isPodcast) onOpenPodcast else if (isRadio) onOpenRadio else onOpenMusic

    CompositionLocalProvider(LocalPrismColors provides colors) {
    PrismCard(
        modifier = Modifier.padding(horizontal = 16.dp),
        padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        radius = PrismCorners.card,
        brush = cardBrush,
    ) {
        // ---- 第一行：左封面；右侧歌名 / 歌手 + 控制按钮
        var favorite by remember(musicTrack?.uid) {
            mutableStateOf(musicTrack?.let { library.favorites().any { f -> f.uid == it.uid } } == true)
        }
        Layout(
            modifier = Modifier.fillMaxWidth(),
            content = {
                // 宽度固定 96dp；高度不写死，等右侧内容量出来再按同样的高度摆放。
                // 不依赖 IntrinsicSize：封面里的图片本身有内在尺寸，会把整行撑高。
                MusicCover(
                    cover,
                    modifier = Modifier
                        .width(96.dp)
                        .clickable(onClick = openActive),
                    fill = true,
                    corner = 12.dp,
                )
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // 歌名与歌手同一行：subhead 15/20，歌名 Medium、歌手常规，靠字重区分。
                    Text(
                        text = buildAnnotatedString {
                            withStyle(
                                SpanStyle(
                                    fontWeight = FontWeight.Medium,
                                    color = colors.onSurface,
                                ),
                            ) { append(title) }
                            if (subtitle.isNotBlank()) {
                                withStyle(
                                    SpanStyle(
                                        fontWeight = FontWeight.Normal,
                                        color = colors.onSurfaceVariant,
                                    ),
                                ) {
                                    append("  ·  ")
                                    append(subtitle)
                                }
                            }
                        },
                        style = PrismType.Subheadline,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = openActive),
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        CardGlyph(
                            size = 34.dp,
                            onClick = {
                                if (empty) {
                                    onOpenMusic()
                                } else if (isPodcast) {
                                    PodcastPlayer.cycleSpeed()
                                    toast(context, "${podcastState.speed}x")
                                } else if (isRadio) {
                                    onOpenRadio()
                                } else {
                                    val next = when (musicState.playMode) {
                                        PlayMode.LIST -> PlayMode.SINGLE
                                        PlayMode.SINGLE -> PlayMode.SHUFFLE
                                        PlayMode.SHUFFLE -> PlayMode.LIST
                                    }
                                    MusicPlayer.cyclePlayMode()
                                    toast(context, next.label)
                                }
                            },
                        ) {
                            if (isPodcast) {
                                Text("${podcastState.speed}x", style = PrismType.Caption1, color = colors.onSurface)
                            } else {
                                Icon(
                                    imageVector = when (musicState.playMode) {
                                        PlayMode.LIST -> Icons.Rounded.Repeat
                                        PlayMode.SINGLE -> Icons.Rounded.RepeatOne
                                        PlayMode.SHUFFLE -> Icons.Rounded.Shuffle
                                    },
                                    contentDescription = "播放顺序",
                                    tint = colors.onSurface,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        CardGlyph(size = 34.dp, onClick = {
                            if (empty) onOpenMusic()
                            else if (isRadio) toast(context, "直播电台不支持上一首")
                            else AppPlayer.previous()
                        }) {
                            Icon(
                                Icons.Rounded.SkipPrevious,
                                contentDescription = "上一首",
                                tint = colors.onSurface,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        CardGlyph(size = 38.dp, onClick = { if (empty) onOpenMusic() else AppPlayer.togglePlayPause() }) {
                            if (buffering) {
                                PrismSpinner(diameter = 26.dp)
                            } else {
                                Icon(
                                    if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (playing) "暂停" else "播放",
                                    tint = colors.onSurface,
                                    modifier = Modifier.size(32.dp),
                                )
                            }
                        }
                        CardGlyph(size = 34.dp, onClick = {
                            if (empty) onOpenMusic()
                            else if (isRadio) toast(context, "直播电台不支持下一首")
                            else AppPlayer.next()
                        }) {
                            if (isPodcast) {
                                Icon(
                                    Icons.Rounded.FastForward,
                                    contentDescription = "下一集",
                                    tint = colors.onSurface,
                                    modifier = Modifier.size(24.dp),
                                )
                            } else {
                                Icon(
                                    Icons.Rounded.SkipNext,
                                    contentDescription = "下一首",
                                    tint = colors.onSurface,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                        }
                        // 收藏只对音乐有意义；播客 / 电台时这一枚改为进对应工具
                        CardGlyph(size = 34.dp, onClick = {
                            when {
                                empty -> onOpenMusic()
                                isPodcast -> onOpenPodcast()
                                isRadio -> onOpenRadio()
                                else -> {
                                    musicTrack?.let { t ->
                                        val added = library.toggleFavorite(t)
                                        favorite = added
                                        toast(context, if (added) "已加入收藏" else "已从收藏移除")
                                    }
                                }
                            }
                        }) {
                            when {
                                empty || isPodcast -> Icon(
                                    Icons.Rounded.FavoriteBorder,
                                    contentDescription = if (isPodcast) "播客" else "收藏",
                                    tint = colors.onSurface,
                                    modifier = Modifier.size(20.dp),
                                )
                                else -> Icon(
                                    if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = if (favorite) "取消收藏" else "收藏",
                                    tint = if (favorite) colors.primary else colors.onSurface,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    // ---- 进度：时间 + 条 + 时间（右侧栏内）
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (isRadio) "LIVE" else formatMs(positionMs),
                            style = PrismType.Footnote.tabular(),
                            color = if (isRadio) colors.primary else colors.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(8.dp))
                        PrismMeter(
                            fraction = if (isRadio) 1f else if (progress.isNaN()) 0f else progress,
                            height = 6.dp,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (isRadio) "直播" else formatMs(durationMs),
                            style = PrismType.Footnote.tabular(),
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            },
        ) { measurables, constraints ->
            val coverWidth = 96.dp.roundToPx()
            val gap = 14.dp.roundToPx()
            val rightWidth = (constraints.maxWidth - coverWidth - gap).coerceAtLeast(0)
            // 只让右侧内容决定整行高度，封面被动跟随
            val column = measurables[1].measure(
                Constraints(minWidth = rightWidth, maxWidth = rightWidth),
            )
            val coverPlaceable = measurables[0].measure(
                Constraints(
                    minWidth = coverWidth,
                    maxWidth = coverWidth,
                    minHeight = column.height,
                    maxHeight = column.height,
                ),
            )
            layout(constraints.maxWidth, column.height) {
                coverPlaceable.placeRelative(0, 0)
                column.placeRelative(coverWidth + gap, 0)
            }
        }
    }
    }
}

/** 卡片里的圆形图标按钮：44dp 命中区，按压有收缩。 */
@Composable
private fun CardGlyph(
    onClick: () -> Unit,
    size: androidx.compose.ui.unit.Dp = 44.dp,
    background: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Transparent,
    content: @Composable () -> Unit,
) {
    PrismPressSurface(
        shape = CircleShape,
        modifier = Modifier
            .size(size)
            .prismGlassCapsule(tint = background.takeIf { it.alpha > 0f }),
        delay = false,
        pressScale = 0.9f,
        onClick = onClick,
    ) {
        Box(Modifier.size(size), contentAlignment = Alignment.Center) { content() }
    }
}

private fun formatMs(ms: Long): String {
    if (ms <= 0L) return "00:00"
    val total = ms / 1000
    return "%02d:%02d".format(total / 60, total % 60)
}
