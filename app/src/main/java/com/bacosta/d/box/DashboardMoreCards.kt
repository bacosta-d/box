package com.bacosta.d.box

import ui.feice.mochi.icons.MochiLucideIcon

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import ui.feice.mochi.basic.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxFormat
import com.bacosta.d.box.notes.Note
import com.bacosta.d.box.notes.NoteImages
import com.bacosta.d.box.notes.NotesStore
import com.bacosta.d.box.rss.RssArticle
import com.bacosta.d.box.rss.RssFeed
import com.bacosta.d.box.rss.RssStore
import com.bacosta.d.box.wall.WallpaperImageLoader
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.LocalPrismSurface
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismType
import io.github.prism.ui.squircle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val NOTE_MD_IMAGE = Regex("""!\[[^\]]*]\(([^)\s]+)(?:\s+"[^"]*")?\)""")
private val NOTE_HTML_IMAGE = Regex("""<img[^>]+src\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)

private fun firstNoteImagePath(note: Note): String? =
    NOTE_MD_IMAGE.find(note.content)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
        ?: NOTE_HTML_IMAGE.find(note.content)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }

/** 只解码到 320px 以内的笔记缩略图，避免长文里的原图撑占内存。 */
private fun loadNoteThumb(context: Context, path: String): Bitmap? {
    val file = NoteImages.resolve(context, path) ?: return null
    if (!file.isFile) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    var longest = maxOf(bounds.outWidth, bounds.outHeight)
    while (longest / (sample * 2) >= 256) sample *= 2
    val options = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.RGB_565
    }
    return runCatching { BitmapFactory.decodeFile(file.absolutePath, options) }.getOrNull()
}

/** RSS 未读卡：最新未读文章缩略图 / 来源徽标。 */
@Composable
fun RssDashboardCard(
    active: Boolean,
    onOpenRss: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    var feeds by remember { mutableStateOf<List<RssFeed>>(emptyList()) }
    var readKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var loaded by remember { mutableStateOf(false) }
    var thumbs by remember { mutableStateOf<Map<String, Bitmap?>>(emptyMap()) }

    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        val snapshot = withContext(Dispatchers.IO) {
            val store = RssStore(context)
            store.feeds() to store.readKeys()
        }
        feeds = snapshot.first
        readKeys = snapshot.second
        loaded = true
    }

    val all = remember(feeds) {
        feeds.flatMap { f -> f.articles.map { f to it } }
            .sortedWith(compareByDescending<Pair<RssFeed, RssArticle>> { it.second.timestamp }
                .thenByDescending { it.second.uid })
    }
    val unread = remember(all, readKeys, feeds) {
        all.filter { (f, a) -> "${f.origin}\u0001${a.uid}" !in readKeys }
    }
    val shown = (unread.ifEmpty { all }).take(2)
    val thumbUrls = remember(shown) {
        shown.map { it.second.imageUrl.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    LaunchedEffect(active, thumbUrls) {
        if (!active) return@LaunchedEffect
        if (thumbUrls.isEmpty()) {
            thumbs = emptyMap()
            return@LaunchedEffect
        }
        thumbs = withContext(Dispatchers.IO) {
            WallpaperImageLoader.init(context)
            thumbUrls.associateWith { url ->
                runCatching { WallpaperImageLoader.thumbnail(listOf(url), maxSide = 200) }.getOrNull()
            }
        }
    }

    val subtitle = when {
        !loaded -> "读取中…"
        feeds.isEmpty() -> "还没有订阅"
        unread.isNotEmpty() -> "${feeds.size} 个订阅，${unread.size} 篇未读"
        else -> "${feeds.size} 个订阅，全部已读"
    }

    RichDashboardCard(
        accent = RichCardAccents.Rss,
        icon = "rss",
        title = "RSS 未读",
        subtitle = subtitle,
        onClick = onOpenRss,
    ) {
        if (shown.isEmpty()) {
            RichHint(
                text = if (loaded) "去 rss订阅 添加一个订阅源。" else "正在读取本地订阅…",
                icon = "rss",
            )
            return@RichDashboardCard
        }
        shown.forEach { (feed, article) ->
            Spacer(Modifier.height(8.dp))
            RichRow(onClick = onOpenRss) {
                RssThumb(feedTitle = feed.title, bitmap = thumbs[article.imageUrl.trim()])
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (unread.isNotEmpty()) {
                            Box(
                                Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(colors.primary),
                            )
                            Spacer(Modifier.width(5.dp))
                        }
                        Text(
                            text = article.title.ifBlank { "无标题" },
                            style = PrismType.FootnoteEmphasized,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    val time = remember(article.timestamp) {
                        if (article.timestamp > 0) {
                            // 共用的时间格式化（内部有线程内的 SimpleDateFormat 复用）
                            BoxFormat.shortTime(article.timestamp)
                        } else article.pubDate.take(16)
                    }
                    Text(
                        text = listOf(feed.title.ifBlank { "RSS" }, time)
                            .filter { it.isNotBlank() }
                            .joinToString(" · "),
                        style = PrismType.Caption1,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun RssThumb(feedTitle: String, bitmap: Bitmap?) {
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = null,
            modifier = Modifier
                .size(46.dp)
                .clip(squircle(PrismCorners.md)),
            contentScale = ContentScale.Crop,
        )
        return
    }
    val colors = LocalPrismColors.current
    val letter = feedTitle.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "R"
    Box(
        Modifier
            .size(46.dp)
            .clip(squircle(PrismCorners.md))
            .background(LocalPrismSurface.current.next.colorOf(colors)),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = letter, style = PrismType.Headline, color = colors.onSurfaceVariant)
    }
}

/** 笔记卡：显示置顶与最近更新的两篇笔记，文内首图作为缩略图。 */
@Composable
fun NotesDashboardCard(
    active: Boolean,
    onOpenNotes: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    var notes by remember { mutableStateOf<List<Note>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var thumbs by remember { mutableStateOf<Map<String, Bitmap>>(emptyMap()) }

    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        notes = withContext(Dispatchers.IO) {
            runCatching { NotesStore(context).list() }.getOrDefault(emptyList())
        }
        loaded = true
    }

    LaunchedEffect(active, notes) {
        if (!active || notes.isEmpty()) return@LaunchedEffect
        val targets = notes.take(2).mapNotNull { note ->
            firstNoteImagePath(note)?.let { path -> note.id to path }
        }
        if (targets.isEmpty()) {
            thumbs = emptyMap()
            return@LaunchedEffect
        }
        thumbs = withContext(Dispatchers.IO) {
            targets.mapNotNull { (id, path) ->
                loadNoteThumb(context, path)?.let { bitmap -> id to bitmap }
            }.toMap()
        }
    }

    val pinned = notes.count { it.pinned }
    val subtitle = when {
        !loaded -> "读取中…"
        notes.isEmpty() -> "还没有笔记"
        pinned > 0 -> "${notes.size} 篇笔记，$pinned 篇置顶"
        else -> "${notes.size} 篇 Markdown 笔记"
    }

    RichDashboardCard(
        accent = RichCardAccents.Notes,
        icon = "file-text",
        title = "笔记",
        subtitle = subtitle,
        onClick = onOpenNotes,
    ) {
        if (notes.isEmpty()) {
            RichHint(
                text = if (loaded) "记点东西，置顶的笔记会排在最前面。" else "正在读取本地笔记…",
                icon = "file-text",
            )
            return@RichDashboardCard
        }
        notes.take(2).forEach { note ->
            Spacer(Modifier.height(8.dp))
            RichRow(onClick = onOpenNotes) {
                NoteThumb(bitmap = thumbs[note.id])
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (note.pinned) {
                            MochiLucideIcon(
                                name = "pin",
                                contentDescription = null,
                                tint = colors.warning,
                                size = 22.dp,
                                modifier = Modifier.size(14.dp),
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
                    Spacer(Modifier.height(2.dp))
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
}

@Composable
private fun NoteThumb(bitmap: Bitmap?) {
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = null,
            modifier = Modifier
                .size(46.dp)
                .clip(squircle(PrismCorners.md)),
            contentScale = ContentScale.Crop,
        )
        return
    }
    val colors = LocalPrismColors.current
    Box(
        Modifier
            .size(46.dp)
            .clip(squircle(PrismCorners.md))
            .background(LocalPrismSurface.current.next.colorOf(colors)),
        contentAlignment = Alignment.Center,
    ) {
        MochiLucideIcon(
            name = "file-text",
            contentDescription = null,
            tint = colors.onSurfaceVariant,
            size = 22.dp,
            modifier = Modifier.size(22.dp),
        )
    }
}

/** 剪贴板卡：显示最近三条历史，点一下再次复制。 */
@Composable
fun ClipboardDashboardCard(
    active: Boolean,
    onOpenClipText: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val prefs = remember { BoxPrefs(context) }
    var history by remember { mutableStateOf<List<String>>(emptyList()) }

    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        history = prefs.clipHistory
    }

    RichDashboardCard(
        accent = RichCardAccents.Clip,
        icon = "clipboard-paste",
        title = "剪贴板",
        subtitle = if (history.isEmpty()) "还没有历史" else "最近 ${history.size} 条，点条目复制",
        onClick = onOpenClipText,
    ) {
        if (history.isEmpty()) {
            RichHint(
                text = "在剪贴板工具里读取或开启后台采集后，最近内容会显示在这里。",
                icon = "clipboard-paste",
            )
            return@RichDashboardCard
        }
        Spacer(Modifier.height(10.dp))
        history.take(3).forEachIndexed { index, text ->
            if (index > 0) Spacer(Modifier.height(8.dp))
            RichRow(onClick = { copyText(context, text, "内容") }) {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(squircle(10.dp))
                        .background(LocalPrismSurface.current.next.colorOf(colors)),
                    contentAlignment = Alignment.Center,
                ) {
                    MochiLucideIcon(
                        name = "clipboard-paste",
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                        size = 22.dp,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = text.replace('\n', ' '),
                    style = PrismType.Footnote,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "复制",
                    style = PrismType.Caption1,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}
