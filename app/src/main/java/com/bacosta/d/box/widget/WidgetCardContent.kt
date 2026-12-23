package com.bacosta.d.box.widget

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bacosta.d.box.AppPlayer
import com.bacosta.d.box.AutomationEngine
import com.bacosta.d.box.BingCardCache
import com.bacosta.d.box.BoxPrefs
import com.bacosta.d.box.ChargePower
import com.bacosta.d.box.CpuLoad
import com.bacosta.d.box.DashboardWidget
import com.bacosta.d.box.DeviceInfo
import com.bacosta.d.box.PermissionAudit
import com.bacosta.d.box.ToolsRegistry
import com.bacosta.d.box.formatBytes
import com.bacosta.d.box.music.MusicPlayer
import com.bacosta.d.box.notes.NotesStore
import com.bacosta.d.box.podcast.PodcastPlayer
import com.bacosta.d.box.radio.RadioPlayer
import com.bacosta.d.box.rss.RssStore
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 桌面小部件卡片内容：与面板页卡片同一套视觉语言，但按小部件尺寸自适应，
 * 并在「液态玻璃」模式下用半透明渐变 + 亮边 + 高光模拟玻璃。
 */
@Composable
fun WidgetCardContent(
    config: HomeWidgetConfig,
    widthPx: Int,
    heightPx: Int,
    interactive: Boolean = false,
) {
    val colors = LocalPrismColors.current
    val density = LocalContext.current.resources.displayMetrics.density
    val widthDp = widthPx / density
    val heightDp = heightPx / density
    val compact = heightDp < 150f || widthDp < 220f
    val radius = RoundedCornerShape(config.radiusDp.dp)

    val glassBase = if (colors.dark) Color(0xFF1E1E22) else Color(0xFFF4F4F8)
    val tintA = if (config.glass) {
        glassBase.copy(alpha = 0.72f)
    } else {
        colors.surfaceContainerLowest
    }
    val tintB = if (config.glass) {
        colors.primary.copy(alpha = 0.16f)
    } else {
        tintA
    }
    val rim = if (config.glass) {
        Color.White.copy(alpha = if (colors.dark) 0.22f else 0.55f)
    } else {
        colors.outlineVariant.copy(alpha = 0.35f)
    }

    Box(
        Modifier
            .fillMaxSize()
            .clip(radius)
            .background(
                Brush.linearGradient(
                    listOf(tintA, tintB),
                ),
            )
            .then(
                if (config.glass) {
                    Modifier.background(
                        Brush.verticalGradient(
                            listOf(Color.White.copy(alpha = if (colors.dark) 0.10f else 0.35f), Color.Transparent),
                        ),
                    )
                } else {
                    Modifier
                },
            )
            .border(1.dp, rim, radius)
            .padding(if (compact) 12.dp else 16.dp),
    ) {
        WidgetCardInner(
            card = config.card,
            compact = compact,
            interactive = interactive,
        )
    }
}

@Composable
private fun WidgetCardInner(card: DashboardWidget, compact: Boolean, interactive: Boolean) {
    val colors = LocalPrismColors.current
    val context = LocalContext.current
    val prefs = remember { BoxPrefs(context) }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            WidgetIconBadge(card)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = card.title,
                    style = if (compact) PrismType.SubheadlineEmphasized else PrismType.Headline,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!compact) {
                    Text(
                        text = card.summary,
                        style = PrismType.Caption1,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(if (compact) 8.dp else 12.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (card) {
                DashboardWidget.STATUS -> StatusWidgetBody(compact)
                DashboardWidget.CPU -> CpuWidgetBody(compact)
                DashboardWidget.PARSE -> ParseWidgetBody(compact)
                DashboardWidget.FAVORITES -> FavoritesWidgetBody(compact)
                DashboardWidget.BING -> BingWidgetBody(compact)
                DashboardWidget.MUSIC -> MusicWidgetBody(compact, interactive)
                DashboardWidget.RSS -> RssWidgetBody(compact)
                DashboardWidget.NOTES -> NotesWidgetBody(compact)
                DashboardWidget.CLIP -> ClipWidgetBody(compact)
                DashboardWidget.PRIVACY -> PrivacyWidgetBody(compact)
                DashboardWidget.AUTOMATION -> AutomationWidgetBody(compact)
            }
        }
    }
}

@Composable
private fun WidgetIconBadge(card: DashboardWidget) {
    val colors = LocalPrismColors.current
    val tint = when (card) {
        DashboardWidget.STATUS -> colors.primary
        DashboardWidget.CPU -> Color(0xFF2ED08A)
        DashboardWidget.PARSE -> Color(0xFF4A6CFF)
        DashboardWidget.FAVORITES -> Color(0xFFFFB020)
        DashboardWidget.BING -> Color(0xFF22D3EE)
        DashboardWidget.MUSIC -> Color(0xFFEC4899)
        DashboardWidget.RSS -> Color(0xFFE86A2C)
        DashboardWidget.NOTES -> Color(0xFF2C9C74)
        DashboardWidget.CLIP -> Color(0xFF3578E5)
        DashboardWidget.PRIVACY -> Color(0xFF6857D9)
        DashboardWidget.AUTOMATION -> Color(0xFF8A55D6)
    }
    Box(
        Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(tint.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = card.icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(19.dp),
        )
    }
}

@Composable
private fun StatLine(label: String, value: String, valueColor: Color? = null) {
    val colors = LocalPrismColors.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = PrismType.Caption1,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = PrismType.FootnoteEmphasized,
            color = valueColor ?: colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun StatusWidgetBody(compact: Boolean) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    var device by remember { mutableStateOf<com.bacosta.d.box.DeviceSnapshot?>(null) }
    var mem by remember { mutableStateOf<com.bacosta.d.box.MemSnapshot?>(null) }
    var live by remember { mutableStateOf<ChargePower.Reading?>(null) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        runCatching { DeviceInfo.load(context) }.onSuccess { device = it }
        runCatching { DeviceInfo.memoryOnly(context) }.onSuccess { mem = it }
        runCatching { ChargePower.read(context) }.onSuccess { live = it }
    }
    Column(verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 6.dp)) {
        StatLine(
            label = "Root",
            value = when {
                device == null -> "检测中…"
                device!!.rooted -> "已授权"
                else -> "无 Root"
            },
            valueColor = when {
                device == null -> null
                device!!.rooted -> colors.success
                else -> colors.error
            },
        )
        StatLine("内存", mem?.let { it.avail.formatBytes() } ?: "—")
        StatLine("存储", device?.let { it.freeStorage.formatBytes() } ?: "—")
        if (!compact) {
            StatLine(
                "电池",
                device?.let {
                    val temp = String.format(Locale.US, "%.1f℃", it.batteryTemp)
                    val watts = live?.displayWatts?.let { w -> String.format(Locale.US, " %.1fW", w) } ?: ""
                    "${it.batteryPercent}% $temp$watts"
                } ?: "—",
            )
        }
    }
}

@Composable
private fun CpuWidgetBody(compact: Boolean) {
    val colors = LocalPrismColors.current
    val cores = remember { Runtime.getRuntime().availableProcessors() }
    var freqs by remember { mutableStateOf<List<com.bacosta.d.box.CpuCoreFreq>>(emptyList()) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        freqs = runCatching { CpuLoad.read(cores) }.getOrDefault(emptyList())
    }
    if (freqs.isEmpty()) {
        Text(
            text = "读取 CPU 频率需要 root 或 sysfs 权限",
            style = PrismType.Footnote,
            color = colors.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        return
    }
    val top = freqs.maxOfOrNull { it.maxMhz } ?: 1
    val avg = freqs.map { it.mhz }.average().toInt()
    Column(verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 5.dp)) {
        Text(
            text = "平均 $avg MHz",
            style = PrismType.FootnoteEmphasized,
            color = colors.onSurface,
        )
        Row(
            Modifier.fillMaxWidth().weight(1f, fill = false),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            freqs.forEach { core ->
                val fraction = (core.mhz.toFloat() / top).coerceIn(0.08f, 1f)
                Box(
                    Modifier
                        .weight(1f)
                        .height((if (compact) 26.dp else 42.dp) * fraction)
                        .clip(RoundedCornerShape(3.dp))
                        .background(colors.primary.copy(alpha = 0.78f)),
                )
            }
        }
    }
}

@Composable
private fun ParseWidgetBody(compact: Boolean) {
    val colors = LocalPrismColors.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "粘贴链接直接下载",
            style = PrismType.FootnoteEmphasized,
            color = colors.onSurface,
            maxLines = 1,
        )
        Text(
            text = "GitHub · 网盘 · 视频 · B 站",
            style = PrismType.Caption1,
            color = colors.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (!compact) {
            Text(
                text = "点卡片打开下载中心",
                style = PrismType.Caption2,
                color = colors.primary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun FavoritesWidgetBody(compact: Boolean) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val prefs = remember { BoxPrefs(context) }
    val favorites = remember { prefs.favoriteTools }
    val recent = remember { prefs.recentTools }
    val names = favorites.ifEmpty { recent.toSet() }.take(if (compact) 3 else 4).toList()
    if (names.isEmpty()) {
        Text(
            text = "还没有收藏工具",
            style = PrismType.Footnote,
            color = colors.onSurfaceVariant,
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 5.dp)) {
        names.forEach { name ->
            val icon = ToolsRegistry.tools.firstOrNull { it.title == name }?.icon ?: Icons.Rounded.Star
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = colors.primary, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = name,
                    style = PrismType.Footnote,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun BingWidgetBody(compact: Boolean) {
    val colors = LocalPrismColors.current
    val bitmap = BingCardCache.bitmap
    val title = BingCardCache.title ?: BingCardCache.wallpaper?.title
    if (bitmap != null) {
        Box(
            Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)),
        ) {
            androidx.compose.foundation.Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "今日必应壁纸",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            if (!compact) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3000000))),
                        )
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = title?.ifBlank { "今日必应壁纸" } ?: "今日必应壁纸",
                        style = PrismType.FootnoteEmphasized,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    } else {
        Box(
            Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(colors.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = title ?: "打开面板加载今日壁纸",
                style = PrismType.Footnote,
                color = colors.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun MusicWidgetBody(compact: Boolean, interactive: Boolean) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    androidx.compose.runtime.LaunchedEffect(Unit) {
        runCatching { MusicPlayer.init(context) }
        runCatching { PodcastPlayer.init(context) }
        runCatching { RadioPlayer.init(context) }
    }
    val kind by AppPlayer.kind.collectAsStateWithLifecycle()
    val musicState by MusicPlayer.state.collectAsStateWithLifecycle()
    val musicTrack by MusicPlayer.track.collectAsStateWithLifecycle()
    val podcastState by PodcastPlayer.state.collectAsStateWithLifecycle()
    val podcastItem by PodcastPlayer.current.collectAsStateWithLifecycle()
    val radioState by RadioPlayer.state.collectAsStateWithLifecycle()
    val radioStation by RadioPlayer.current.collectAsStateWithLifecycle()

    val title = when {
        kind == AppPlayer.Kind.PODCAST && podcastItem != null -> podcastItem!!.episode.title
        kind == AppPlayer.Kind.RADIO && radioStation != null -> radioStation!!.name
        kind == AppPlayer.Kind.MUSIC && musicTrack != null -> musicTrack!!.displayTitle
        else -> "还没有播放"
    }
    val subtitle = when {
        kind == AppPlayer.Kind.PODCAST && podcastItem != null -> podcastItem!!.feedTitle
        kind == AppPlayer.Kind.RADIO && radioStation != null -> "LIVE · ${radioStation!!.country.ifBlank { radioStation!!.subtitle }}"
        kind == AppPlayer.Kind.MUSIC && musicTrack != null -> musicTrack!!.displayArtist
        else -> "点卡片打开音乐工具"
    }
    val playing = when (kind) {
        AppPlayer.Kind.PODCAST -> podcastState.isPlaying
        AppPlayer.Kind.RADIO -> radioState.isPlaying
        AppPlayer.Kind.MUSIC -> musicState.isPlaying
        else -> false
    }
    val progress = when (kind) {
        AppPlayer.Kind.PODCAST -> podcastState.progress
        AppPlayer.Kind.MUSIC -> musicState.progress
        else -> 0f
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = title,
            style = PrismType.FootnoteEmphasized,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = subtitle,
            style = PrismType.Caption1,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (progress > 0f) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(colors.outlineVariant.copy(alpha = 0.4f)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .height(3.dp)
                        .background(colors.primary),
                )
            }
        }
        if (!compact) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WidgetTransportButton(Icons.Rounded.SkipPrevious, "上一首")
                WidgetTransportButton(
                    if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    if (playing) "暂停" else "播放",
                )
                WidgetTransportButton(Icons.Rounded.SkipNext, "下一首")
            }
        }
    }
}

@Composable
private fun WidgetTransportButton(icon: ImageVector, label: String) {
    val colors = LocalPrismColors.current
    Box(
        Modifier
            .size(30.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(colors.onSurface.copy(alpha = 0.10f))
            .then(
                if (false) Modifier else Modifier,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, tint = colors.onSurface, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun RssWidgetBody(compact: Boolean) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    var feeds by remember { mutableStateOf<List<com.bacosta.d.box.rss.RssFeed>>(emptyList()) }
    var readKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val store = RssStore(context)
        feeds = runCatching { store.feeds() }.getOrDefault(emptyList())
        readKeys = runCatching { store.readKeys() }.getOrDefault(emptySet())
    }
    val all = remember(feeds) {
        feeds.flatMap { f -> f.articles.map { f to it } }
            .sortedByDescending { it.second.timestamp }
    }
    val unread = remember(all, readKeys) {
        all.filter { (f, a) -> "${f.origin}\u0001${a.uid}" !in readKeys }
    }
    val shown = (unread.ifEmpty { all }).take(if (compact) 2 else 3)
    if (shown.isEmpty()) {
        Text(
            text = if (feeds.isEmpty()) "还没有订阅" else "全部已读",
            style = PrismType.Footnote,
            color = colors.onSurfaceVariant,
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 5.dp)) {
        Text(
            text = "${feeds.size} 个订阅 · ${unread.size} 篇未读",
            style = PrismType.Caption1,
            color = colors.onSurfaceVariant,
        )
        shown.forEach { (feed, article) ->
            Text(
                text = article.title.ifBlank { "无标题" },
                style = PrismType.Footnote,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun NotesWidgetBody(compact: Boolean) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    var notes by remember { mutableStateOf<List<com.bacosta.d.box.notes.Note>>(emptyList()) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        notes = runCatching { NotesStore(context).list() }.getOrDefault(emptyList())
    }
    val shown = remember(notes) {
        notes.sortedWith(
            compareByDescending<com.bacosta.d.box.notes.Note> { it.pinned }
                .thenByDescending { it.updatedAt },
        ).take(if (compact) 2 else 3)
    }
    if (shown.isEmpty()) {
        Text(
            text = "还没有笔记",
            style = PrismType.Footnote,
            color = colors.onSurfaceVariant,
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 5.dp)) {
        shown.forEach { note ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (note.pinned) {
                    Icon(
                        Icons.Rounded.PushPin,
                        null,
                        tint = colors.primary,
                        modifier = Modifier.size(12.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = note.title.ifBlank { "无标题" },
                    style = PrismType.FootnoteEmphasized,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!compact) {
                Text(
                    text = note.preview,
                    style = PrismType.Caption1,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ClipWidgetBody(compact: Boolean) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val prefs = remember { BoxPrefs(context) }
    val history = remember { prefs.clipHistory }
    if (history.isEmpty()) {
        Text(
            text = "剪贴板历史为空",
            style = PrismType.Footnote,
            color = colors.onSurfaceVariant,
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 5.dp)) {
        history.take(if (compact) 2 else 3).forEach { item ->
            Text(
                text = item.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty(),
                style = PrismType.Footnote,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PrivacyWidgetBody(compact: Boolean) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    var summary by remember { mutableStateOf<PermissionAudit.Summary?>(null) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val scanned = runCatching { PermissionAudit.scan(context) }.getOrDefault(emptyList())
        summary = PermissionAudit.summarize(scanned)
    }
    val s = summary
    Column(verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 5.dp)) {
        StatLine("已授权敏感权限", s?.grantedTotal?.toString() ?: "检测中…")
        StatLine("涉及应用", s?.appsWithGrant?.toString() ?: "—")
        if (!compact && s != null) {
            s.topApps.firstOrNull()?.let { app ->
                Text(
                    text = "${app.label} · ${app.grantedCount} 项",
                    style = PrismType.Caption1,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun AutomationWidgetBody(compact: Boolean) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    var rules by remember { mutableStateOf<List<AutomationEngine.Rule>>(emptyList()) }
    var master by remember { mutableStateOf(true) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        rules = runCatching { AutomationEngine.list(context) }.getOrDefault(emptyList())
        master = runCatching { AutomationEngine.isMasterEnabled(context) }.getOrDefault(true)
    }
    Column(verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 5.dp)) {
        StatLine(
            label = "总开关",
            value = if (master) "已开启" else "已关闭",
            valueColor = if (master) colors.success else colors.onSurfaceVariant,
        )
        StatLine("规则", "${rules.count { it.enabled }} / ${rules.size} 启用")
        if (!compact) {
            rules.firstOrNull()?.let { rule ->
                Text(
                    text = rule.name,
                    style = PrismType.Caption1,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
