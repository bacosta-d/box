package com.bacosta.d.box.widget

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bacosta.d.box.AppPlayer
import com.bacosta.d.box.AutomationEngine
import com.bacosta.d.box.BingCardCache
import com.bacosta.d.box.BoxPrefs
import com.bacosta.d.box.ChargePower
import com.bacosta.d.box.CpuCoreFreq
import com.bacosta.d.box.CpuLoad
import com.bacosta.d.box.DashboardWidget
import com.bacosta.d.box.DeviceInfo
import com.bacosta.d.box.DeviceSnapshot
import com.bacosta.d.box.MemSnapshot
import com.bacosta.d.box.PermissionAudit
import com.bacosta.d.box.RichCardSeeds
import com.bacosta.d.box.RichDashboardCard
import com.bacosta.d.box.RichHint
import com.bacosta.d.box.RichRow
import com.bacosta.d.box.RichStat
import com.bacosta.d.box.ToolIconTile
import com.bacosta.d.box.ToolsRegistry
import com.bacosta.d.box.copyText
import com.bacosta.d.box.formatBytes
import com.bacosta.d.box.music.MusicLibrary
import com.bacosta.d.box.music.MusicPlayer
import com.bacosta.d.box.notes.NotesStore
import com.bacosta.d.box.podcast.PodcastPlayer
import com.bacosta.d.box.radio.RadioPlayer
import com.bacosta.d.box.rss.RssStore
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismGlassStyle
import io.github.prism.ui.PrismSurface
import io.github.prism.ui.PrismType
import io.github.prism.ui.squircle
import io.github.prism.ui.tabular
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 桌面小部件内容：直接复用面板页的卡片组件（[RichDashboardCard]、PrismCard 等），
 * 只按小部件实际长宽做两档自适应（紧凑 / 宽敞），不另写一套卡片样式。
 *
 * 外观：无论是玻璃模式还是标准模式，小部件底色都透明（[Color.Transparent]）
 * ——玻璃模式在卡片内容外包一层「半透明玻璃面 + 顶部高光 + 亮边」，壁纸从
 * 卡片四周和玻璃面里透出来；标准模式就是面板页卡片本身。两种模式都不画标题。
 */
@Composable
fun WidgetCardContent(
    config: HomeWidgetConfig,
    widthPx: Int,
    heightPx: Int,
) {
    val density = LocalContext.current.resources.displayMetrics.density
    val widthDp = widthPx / density
    val heightDp = heightPx / density
    val compact = heightDp < 150f || widthDp < 230f

    if (config.glass) {
        GlassCardFrame(config, heightDp) {
            WidgetCardBody(config.card, compact)
        }
    } else {
        // 标准模式：直接就是面板页卡片，外面不垫任何不透明底色
        Box(Modifier.fillMaxSize()) {
            WidgetCardBody(config.card, compact)
        }
    }
}

/**
 * 液态玻璃外框：透明底 + 半透明玻璃面 + 顶部高光 + 亮边。
 * 不画不透明底色，壁纸能直接透出来。
 */
@Composable
private fun GlassCardFrame(
    config: HomeWidgetConfig,
    heightDp: Float,
    content: @Composable () -> Unit,
) {
    val colors = LocalPrismColors.current
    val shape = RoundedCornerShape(config.radiusDp.dp)
    val glass = PrismGlassStyle.fallbackOf(colors)
    // 玻璃面板偏半透明：深色约 70%，浅色约 82%，让壁纸隐约透出来
    val base = glass.copy(alpha = if (colors.dark) 0.72f else 0.82f)
    val sheen = Color.White.copy(alpha = if (colors.dark) 0.10f else 0.30f)
    val rim = Color.White.copy(alpha = if (colors.dark) 0.16f else 0.42f)
    Box(
        Modifier
            .fillMaxSize()
            .clip(shape)
            .background(base)
            .background(Brush.verticalGradient(listOf(sheen, Color.Transparent)))
            .border(1.dp, rim, shape)
            .padding(if (heightDp < 150f) 8.dp else 12.dp),
    ) {
        content()
    }
}

/** 按卡片类型复用面板页卡片组件。 */
@Composable
private fun WidgetCardBody(card: DashboardWidget, compact: Boolean) {
    when (card) {
        DashboardWidget.STATUS -> StatusWidgetBody(compact)
        DashboardWidget.CPU -> CpuWidgetBody(compact)
        DashboardWidget.PARSE -> ParseWidgetBody()
        DashboardWidget.FAVORITES -> FavoritesWidgetBody()
        DashboardWidget.BING -> BingWidgetBody()
        DashboardWidget.MUSIC -> MusicWidgetBody(compact)
        DashboardWidget.RSS -> RssWidgetBody()
        DashboardWidget.NOTES -> NotesWidgetBody()
        DashboardWidget.CLIP -> ClipWidgetBody()
        DashboardWidget.PRIVACY -> PrivacyWidgetBody(compact)
        DashboardWidget.AUTOMATION -> AutomationWidgetBody(compact)
    }
}

// ---------------------------------------------------------------- 状态卡（复用面板页 3×2 网格）

@Composable
private fun StatusWidgetBody(compact: Boolean) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val device = remember { runCatching { DeviceInfo.load(context) }.getOrNull() }
    val memory = remember { runCatching { DeviceInfo.memoryOnly(context) }.getOrNull() }
    val live = remember { runCatching { ChargePower.read(context) }.getOrNull() }
    val rooted = device?.rooted == true
    Column(
        Modifier.fillMaxSize().padding(horizontal = if (compact) 4.dp else 8.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp, Alignment.CenterVertically),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            StatusCell("Root 状态", when {
                device == null -> "—"
                device.rooted -> "已授权"
                else -> "无 Root"
            }, Modifier.weight(1f), when {
                device == null -> null
                rooted -> colors.success
                else -> colors.error
            })
            StatusRule()
            StatusCell("活跃槽", device?.slot ?: "—", Modifier.weight(1f))
            StatusRule()
            StatusCell("内存", memory?.let { it.avail.formatBytes() } ?: "—", Modifier.weight(1f))
        }
        if (!compact) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                StatusCell("存储", device?.let { it.freeStorage.formatBytes() } ?: "—", Modifier.weight(1f))
                StatusRule()
                StatusCell(
                    "电池温度",
                    device?.let { String.format(Locale.US, "%.1f ℃", it.batteryTemp) } ?: "—",
                    Modifier.weight(1f),
                )
                StatusRule()
                StatusCell("充电功率", chargePowerText(live, device), Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun StatusCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color? = null,
) {
    val colors = LocalPrismColors.current
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = PrismType.Caption1,
            color = valueColor ?: colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = PrismType.Caption1,
            color = colors.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun StatusRule() {
    val colors = LocalPrismColors.current
    Box(
        Modifier
            .fillMaxHeight()
            .width(1.dp)
            .padding(vertical = 4.dp)
            .background(colors.outlineVariant.copy(alpha = 0.5f)),
    )
}

private fun chargePowerText(live: ChargePower.Reading?, d: DeviceSnapshot?): String {
    val charging = live?.charging ?: d?.charging ?: return "—"
    if (!charging) return "未充电"
    val w = live?.displayWatts ?: d?.chargeWatts
    return if (w != null) String.format(Locale.US, "%.1f W", w) else "充电中"
}

// ---------------------------------------------------------------- 实时负载（复用面板页频谱）

@Composable
private fun CpuWidgetBody(compact: Boolean) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val cores = remember { Runtime.getRuntime().availableProcessors() }
    val freqs = remember { runCatching { CpuLoad.read(cores) }.getOrDefault(emptyList()) }
    if (freqs.isEmpty()) {
        Text(
            text = "读取 CPU 频率需要 root，请在 KernelSU / Magisk 里授权本应用",
            style = PrismType.Footnote,
            color = colors.onSurfaceVariant,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        return
    }
    CpuSpectrum(freqs, Modifier.fillMaxSize(), compact = compact)
}

/**
 * CPU 频谱：与面板页同一套画法（连续小方格柱 + 渐隐倒影），
 * 高度交给外层约束，小部件里不会撑出卡片。
 */
@Composable
private fun CpuSpectrum(cores: List<CpuCoreFreq>, modifier: Modifier = Modifier, compact: Boolean) {
    val colors = LocalPrismColors.current
    val topMhz = cores.maxOfOrNull { it.maxMhz } ?: 0
    val fractions = cores.map { core ->
        if (topMhz > 0) (core.mhz.toFloat() / topMhz).coerceIn(0.08f, 1f) else 0.08f
    }
    val coreCount = cores.size.coerceAtLeast(1)
    val barsPerCore = (24 / coreCount).coerceAtLeast(1)
    val totalBars = barsPerCore * coreCount
    val lit = colors.primary
    val dim = colors.primary.copy(alpha = 0.12f)

    Column(modifier) {
        Row(Modifier.fillMaxWidth()) {
            cores.forEach { core ->
                Column(
                    modifier = Modifier.weight(barsPerCore.toFloat()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "${core.mhz} MHz",
                        style = PrismType.Caption1.tabular(),
                        color = colors.onSurface,
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.height(2.dp))
        Canvas(Modifier.fillMaxWidth().weight(1f)) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas
            val midY = h / 2f
            val rows = 13
            val cellGap = 2.dp.toPx()
            val cellH = ((midY - cellGap * (rows + 1)) / rows).coerceAtLeast(1f)
            val barW = w / totalBars
            val cellW = (barW - 0.5.dp.toPx()).coerceAtLeast(1f)
            for (i in 0 until totalBars) {
                val frac = fractions[i / barsPerCore]
                val litRows = (frac * rows).toInt().coerceIn(1, rows)
                val x = i * barW + (barW - cellW) / 2f
                for (r in 0 until rows) {
                    val top = midY - cellGap - (r + 1) * cellH - r * cellGap
                    drawRect(if (r < litRows) lit else dim, topLeft = Offset(x, top), size = Size(cellW, cellH))
                }
                for (r in 0 until rows) {
                    val top = midY + cellGap + r * (cellH + cellGap)
                    val base = if (r < litRows) lit else dim
                    val fade = (0.42f * (1f - r.toFloat() / rows)).coerceIn(0.05f, 0.42f)
                    drawRect(base.copy(alpha = base.alpha * fade), topLeft = Offset(x, top), size = Size(cellW, cellH))
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth()) {
            cores.forEach { core ->
                Column(
                    modifier = Modifier.weight(barsPerCore.toFloat()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "C${core.index}",
                        style = PrismType.Caption1,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 万能解析（面板页同款提示块）

@Composable
private fun ParseWidgetBody() {
    val colors = LocalPrismColors.current
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "粘贴链接直接解析",
            style = PrismType.Headline,
            color = colors.onSurface,
            maxLines = 1,
        )
        Text(
            text = "GitHub · 网盘 · 视频 · B 站，复制链接后点这里打开下载中心",
            style = PrismType.Footnote,
            color = colors.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(squircle(PrismCorners.md))
                .background(colors.onSurface.copy(alpha = 0.06f))
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                text = "打开下载中心",
                style = PrismType.FootnoteEmphasized,
                color = colors.primary,
                maxLines = 1,
            )
        }
    }
}

// ---------------------------------------------------------------- 工具收藏（复用四列快捷网格）

@Composable
private fun FavoritesWidgetBody() {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val prefs = remember { BoxPrefs(context) }
    val favorites = remember { prefs.favoriteTools }
    val tools = remember(favorites) {
        val fav = ToolsRegistry.tools.filter { it.title in favorites }
        fav.ifEmpty { ToolsRegistry.tools.filter { it.title in prefs.recentTools.toSet() } }
    }
    if (tools.isEmpty()) {
        Text(
            text = "还没有收藏。去工具箱长按工具卡片即可收藏，收藏的工具会排在最前面。",
            style = PrismType.Footnote,
            color = colors.onSurfaceVariant,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        return
    }
    Column(
        Modifier.fillMaxSize().padding(horizontal = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        tools.take(8).chunked(4).forEach { rowTools ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                rowTools.forEach { tool ->
                    Column(
                        Modifier.weight(1f).padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        ToolIconTile(tool = tool, size = 36.dp)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = tool.title,
                            style = PrismType.Caption1,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                repeat(4 - rowTools.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

// ---------------------------------------------------------------- 每日必应（整张卡片就是壁纸，同面板页）

@Composable
private fun BingWidgetBody() {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val diskBitmap = remember {
        runCatching {
            val file = java.io.File(java.io.File(context.applicationContext.filesDir, "bing-card"), "last.jpg")
            if (file.isFile) android.graphics.BitmapFactory.decodeFile(file.absolutePath) else null
        }.getOrNull()
    }
    val bitmap: Bitmap? = BingCardCache.bitmap ?: diskBitmap
    val title = BingCardCache.title ?: BingCardCache.wallpaper?.title
    if (bitmap != null) {
        Box(Modifier.fillMaxSize()) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "今日必应壁纸",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3000000))))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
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
    } else {
        Box(
            Modifier
                .fillMaxSize()
                .clip(squircle(PrismCorners.md))
                .background(colors.surfaceContainerHigh),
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

// ---------------------------------------------------------------- 音乐（复用面板页播放卡布局）

@Composable
private fun MusicWidgetBody(compact: Boolean) {
    val context = LocalContext.current
    val baseColors = LocalPrismColors.current
    remember {
        runCatching { MusicPlayer.init(context) }
        runCatching { PodcastPlayer.init(context) }
        runCatching { RadioPlayer.init(context) }
        true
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

    val seedColor = remember(cover) { com.bacosta.d.box.CoverMonet.cachedSeed(cover) }
    val cardBrush = remember(seedColor, baseColors.dark) {
        com.bacosta.d.box.CoverMonet.gradient(seedColor, baseColors.dark)
    }
    val colors = remember(seedColor, baseColors.dark, cardBrush) {
        if (seedColor == null || cardBrush == null) {
            baseColors
        } else {
            com.bacosta.d.box.CoverMonet.whiteInkScheme(seedColor, baseColors.dark)
        }
    }

    CompositionLocalProvider(LocalPrismColors provides colors) {
        if (compact) {
            // 紧凑布局：封面缩小，保留歌名 + 进度条，按钮由小部件 RemoteViews 的媒体键接管
            Column(Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(56.dp)
                            .clip(squircle(PrismCorners.md))
                            .background(colors.onSurface.copy(alpha = 0.08f)),
                    ) {
                        com.bacosta.d.box.music.MusicCover(
                            cover,
                            modifier = Modifier.fillMaxSize(),
                            fill = true,
                            corner = 12.dp,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = PrismType.SubheadlineEmphasized,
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
                    }
                }
                Spacer(Modifier.height(8.dp))
                MusicProgressRow(isRadio, positionMs, durationMs, progress, colors, Modifier.fillMaxWidth())
            }
        } else {
            // 宽敞布局：与面板页播放卡同款「左封面 + 右侧歌名 / 进度」
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                com.bacosta.d.box.music.MusicCover(
                    cover,
                    modifier = Modifier
                        .width(96.dp)
                        .fillMaxHeight(),
                    fill = true,
                    corner = 12.dp,
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = PrismType.SubheadlineEmphasized,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = subtitle,
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(8.dp))
                    MusicProgressRow(isRadio, positionMs, durationMs, progress, colors, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun MusicProgressRow(
    isRadio: Boolean,
    positionMs: Long,
    durationMs: Long,
    progress: Float,
    colors: io.github.prism.ui.PrismColors,
    modifier: Modifier = Modifier,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (isRadio) "LIVE" else formatMs(positionMs),
            style = PrismType.Footnote.tabular(),
            color = if (isRadio) colors.primary else colors.onSurfaceVariant,
        )
        Spacer(Modifier.width(8.dp))
        io.github.prism.ui.PrismMeter(
            fraction = if (isRadio) 1f else if (progress.isNaN()) 0f else progress,
            height = 6.dp,
            animate = false,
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

private fun formatMs(ms: Long): String {
    if (ms <= 0L) return "00:00"
    val total = ms / 1000
    return "%02d:%02d".format(total / 60, total % 60)
}

// ---------------------------------------------------------------- 渐变大卡（直接复用 RichDashboardCard）

@Composable
private fun RssWidgetBody() {
    val context = LocalContext.current
    val snapshot = remember {
        runCatching {
            val store = RssStore(context)
            store.feeds() to store.readKeys()
        }.getOrDefault(emptyList<com.bacosta.d.box.rss.RssFeed>() to emptySet())
    }
    val feeds = snapshot.first
    val readKeys = snapshot.second
    val all = remember(feeds) {
        feeds.flatMap { f -> f.articles.map { f to it } }
            .sortedWith(
                compareByDescending<Pair<com.bacosta.d.box.rss.RssFeed, com.bacosta.d.box.rss.RssArticle>> { it.second.timestamp }
                    .thenByDescending { it.second.uid },
            )
    }
    val unread = remember(all, readKeys) {
        all.filter { (f, a) -> "${f.origin}\u0001${a.uid}" !in readKeys }
    }
    val shown = (unread.ifEmpty { all }).take(2)
    val subtitle = when {
        feeds.isEmpty() -> "还没有订阅"
        unread.isNotEmpty() -> "${feeds.size} 个订阅 · ${unread.size} 篇未读"
        else -> "${feeds.size} 个订阅 · 全部已读"
    }
    RichDashboardCard(
        seed = RichCardSeeds.Rss,
        icon = Icons.Rounded.RssFeed,
        title = "RSS 未读",
        subtitle = subtitle,
        modifier = Modifier.fillMaxSize(),
    ) {
        if (shown.isEmpty()) {
            RichHint(text = "去 rss订阅 添加一个订阅源。", icon = Icons.Rounded.RssFeed)
            return@RichDashboardCard
        }
        shown.forEach { (feed, article) ->
            Spacer(Modifier.height(8.dp))
            RichRow {
                RssThumb(feed.title)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (unread.isNotEmpty()) {
                            Box(
                                Modifier.size(6.dp).clip(CircleShape).background(Color(0xFFFFD166)),
                            )
                            Spacer(Modifier.width(5.dp))
                        }
                        Text(
                            text = article.title.ifBlank { "无标题" },
                            style = PrismType.FootnoteEmphasized,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    val time = remember(article.timestamp) {
                        if (article.timestamp > 0) {
                            SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(article.timestamp))
                        } else article.pubDate.take(16)
                    }
                    Text(
                        text = listOf(feed.title.ifBlank { "RSS" }, time).filter { it.isNotBlank() }.joinToString(" · "),
                        style = PrismType.Caption1,
                        color = Color.White.copy(alpha = 0.68f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun RssThumb(feedTitle: String) {
    val letter = feedTitle.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "R"
    Box(
        Modifier
            .size(46.dp)
            .clip(squircle(PrismCorners.md))
            .background(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.13f)))),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = letter, style = PrismType.Headline, color = Color.White)
    }
}

@Composable
private fun NotesWidgetBody() {
    val context = LocalContext.current
    val notes = remember {
        runCatching { NotesStore(context).list() }.getOrDefault(emptyList())
    }
    val pinned = notes.count { it.pinned }
    val subtitle = when {
        notes.isEmpty() -> "还没有笔记"
        pinned > 0 -> "${notes.size} 篇 · $pinned 篇置顶"
        else -> "${notes.size} 篇 · Markdown"
    }
    RichDashboardCard(
        seed = RichCardSeeds.Notes,
        icon = Icons.Rounded.Description,
        title = "笔记",
        subtitle = subtitle,
        modifier = Modifier.fillMaxSize(),
    ) {
        if (notes.isEmpty()) {
            RichHint(text = "记点东西，置顶的笔记会排在最前面。", icon = Icons.Rounded.Description)
            return@RichDashboardCard
        }
        notes.take(2).forEach { note ->
            Spacer(Modifier.height(8.dp))
            RichRow {
                NoteThumb()
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (note.pinned) {
                            Icon(
                                Icons.Rounded.PushPin,
                                contentDescription = null,
                                tint = Color(0xFFFFE08A),
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(
                            text = note.title.ifBlank { "无标题" },
                            style = PrismType.FootnoteEmphasized,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = note.preview,
                        style = PrismType.Caption1,
                        color = Color.White.copy(alpha = 0.70f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun NoteThumb() {
    Box(
        Modifier
            .size(46.dp)
            .clip(squircle(PrismCorners.md))
            .background(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.32f), Color.White.copy(alpha = 0.12f)))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.Description, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun ClipWidgetBody() {
    val context = LocalContext.current
    val prefs = remember { BoxPrefs(context) }
    val history = remember { prefs.clipHistory }
    RichDashboardCard(
        seed = RichCardSeeds.Clip,
        icon = Icons.Rounded.ContentPaste,
        title = "剪贴板",
        subtitle = if (history.isEmpty()) "还没有历史" else "最近 ${history.size} 条 · 点条目复制",
        modifier = Modifier.fillMaxSize(),
    ) {
        if (history.isEmpty()) {
            RichHint(text = "在剪贴板工具里读取或开启后台采集后，最近内容会显示在这里。", icon = Icons.Rounded.ContentPaste)
            return@RichDashboardCard
        }
        Spacer(Modifier.height(10.dp))
        history.take(3).forEachIndexed { index, text ->
            if (index > 0) Spacer(Modifier.height(8.dp))
            RichRow {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(squircle(10.dp))
                        .background(Color.White.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.ContentPaste, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = text.replace('\n', ' '),
                    style = PrismType.Footnote,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(text = "复制", style = PrismType.Caption1, color = Color.White.copy(alpha = 0.62f))
            }
        }
    }
}

@Composable
private fun PrivacyWidgetBody(compact: Boolean) {
    val context = LocalContext.current
    val snapshot = remember {
        val scanned = runCatching { PermissionAudit.scan(context) }.getOrDefault(emptyList())
        scanned to PermissionAudit.summarize(scanned)
    }
    val apps = snapshot.first
    val summary = snapshot.second
    val subtitle = when {
        apps.isEmpty() -> "没有发现请求敏感权限的应用"
        summary.appsWithGrant == 0 -> "${apps.size} 个应用 · 当前没有已授权敏感权限"
        else -> "${summary.appsWithGrant} 个应用 · ${summary.grantedTotal} 项敏感权限已授权"
    }
    RichDashboardCard(
        seed = RichCardSeeds.Privacy,
        icon = Icons.Rounded.Security,
        title = "隐私体检",
        subtitle = subtitle,
        modifier = Modifier.fillMaxSize(),
    ) {
        if (summary.topApps.isEmpty()) {
            RichHint(text = "敏感权限均处于未授权状态。", icon = Icons.Rounded.Security)
            return@RichDashboardCard
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RichStat("已授权权限", "${summary.grantedTotal} 项", Modifier.weight(1f))
            RichStat("涉及应用", "${summary.appsWithGrant} 个", Modifier.weight(1f))
            if (!compact) RichStat("已扫描", "${apps.size} 个", Modifier.weight(1f))
        }
        summary.topApps.take(if (compact) 1 else 2).forEach { app ->
            Spacer(Modifier.height(8.dp))
            RichRow {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(squircle(PrismCorners.md))
                        .background(Color.White.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Security, contentDescription = null, tint = Color.White, modifier = Modifier.size(17.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = app.label,
                        style = PrismType.FootnoteEmphasized,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = app.packageName,
                        style = PrismType.Caption1,
                        color = Color.White.copy(alpha = 0.65f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "${app.grantedCount} 项",
                    style = PrismType.Caption2,
                    color = Color(0xFFFFE08A),
                )
            }
        }
    }
}

@Composable
private fun AutomationWidgetBody(compact: Boolean) {
    val context = LocalContext.current
    val snapshot = remember {
        val rules = runCatching { AutomationEngine.list(context) }.getOrDefault(emptyList())
        rules to runCatching { AutomationEngine.isMasterEnabled(context) }.getOrDefault(true)
    }
    val rules = snapshot.first
    val master = snapshot.second
    val enabled = rules.count { it.enabled }
    val latest = remember(rules) {
        rules.filter { it.lastRunAt > 0L }.sortedByDescending { it.lastRunAt }.take(2)
    }
    val subtitle = when {
        !master -> if (rules.isEmpty()) "还没有规则" else "总开关未开启 · ${rules.size} 条规则"
        rules.isEmpty() -> "总开关已开启 · 还没有规则"
        else -> "$enabled/${rules.size} 条规则运行中"
    }
    RichDashboardCard(
        seed = RichCardSeeds.Automation,
        icon = Icons.Rounded.AutoMode,
        title = "自动化",
        subtitle = subtitle,
        modifier = Modifier.fillMaxSize(),
    ) {
        if (rules.isEmpty()) {
            RichHint(text = "按电量、充电、开机或每日时间自动执行 root 命令。", icon = Icons.Rounded.AutoMode)
            return@RichDashboardCard
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RichStat("规则总数", "${rules.size} 条", Modifier.weight(1f))
            RichStat("已启用", "$enabled 条", Modifier.weight(1f))
            if (!compact) RichStat("总开关", if (master) "已开启" else "已关闭", Modifier.weight(1f))
        }
        if (latest.isEmpty()) {
            RichHint(
                text = if (master) "$enabled 条规则已启用，等待触发条件…" else "开启总开关后规则才会自动触发。",
                icon = Icons.Rounded.AutoMode,
            )
            return@RichDashboardCard
        }
        latest.take(if (compact) 1 else 2).forEach { rule ->
            Spacer(Modifier.height(8.dp))
            RichRow {
                val ok = rule.lastOk == true
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(squircle(PrismCorners.md))
                        .background(Color.White.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.AutoMode,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = rule.name.ifBlank { rule.trigger.label },
                        style = PrismType.FootnoteEmphasized,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(rule.lastRunAt))} · ${rule.summary}",
                        style = PrismType.Caption1,
                        color = Color.White.copy(alpha = 0.68f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (ok) "成功" else "失败",
                    style = PrismType.Caption2,
                    color = if (ok) Color(0xFFB9F6CA) else Color(0xFFFFB4AB),
                )
            }
        }
    }
}
