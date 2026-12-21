package com.bacosta.d.box

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bacosta.d.box.dl.DownloadItem
import com.bacosta.d.box.dl.DownloadStatus
import com.bacosta.d.box.dl.DownloadStore
import com.bacosta.d.box.dl.formatDuration
import com.bacosta.d.box.dl.formatSize
import com.bacosta.d.box.dl.formatSpeed
import com.bacosta.d.box.notes.Note
import com.bacosta.d.box.notes.NotesStore
import com.bacosta.d.box.rss.RssArticle
import com.bacosta.d.box.rss.RssFeed
import com.bacosta.d.box.rss.RssStore
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismMeter
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 卡片头部：左边标题 + 说明，右边一个轻量入口按钮。 */
@Composable
internal fun CardHeader(
    title: String,
    subtitle: String,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val colors = LocalPrismColors.current
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f)) {
            Text(text = title, style = PrismType.Headline, color = colors.onSurface, maxLines = 1)
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (action != null && onAction != null) {
            Spacer(Modifier.width(10.dp))
            PrismTonalButton(text = action, onClick = onAction)
        }
    }
}

private fun downloadDetail(item: DownloadItem): String = when (item.status) {
    DownloadStatus.Downloading ->
        "${formatSize(item.downloadedBytes)} / ${formatSize(item.sizeBytes)} · ${formatSpeed(item.speedBps)}" +
            (item.etaSeconds?.let { " · 剩余 ${formatDuration(it)}" } ?: "")
    DownloadStatus.Error -> item.message ?: "失败"
    DownloadStatus.Finished -> formatSize(item.sizeBytes)
    DownloadStatus.Queued -> "排队中"
    else -> formatSize(item.sizeBytes.takeIf { it > 0 } ?: item.downloadedBytes)
}

/**
 * 活跃下载卡：显示正在下载 / 排队的任务，带进度条与暂停 / 继续；
 * 没有活跃任务时退回显示最近一条任务，方便接着处理。
 */
@Composable
fun DownloadDashboardCard(
    onOpenDownloads: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val items by DownloadStore.items.collectAsStateWithLifecycle()
    val active = items.filter {
        it.status == DownloadStatus.Downloading || it.status == DownloadStatus.Queued
    }
    val shown = if (active.isNotEmpty()) active.take(3) else items.take(1)
    val subtitle = when {
        active.isNotEmpty() -> "${active.size} 个任务进行中"
        items.isNotEmpty() -> "没有进行中的任务"
        else -> "还没有下载任务"
    }

    DashboardCard(
        modifier = Modifier.padding(horizontal = 16.dp),
        padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    ) {
        CardHeader(
            title = "下载任务",
            subtitle = subtitle,
            action = "下载中心",
            onAction = onOpenDownloads,
        )
        if (shown.isEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "在任意工具里点下载，任务会出现在这里。",
                style = PrismType.Footnote,
                color = colors.onSurfaceVariant,
            )
            return@DashboardCard
        }
        shown.forEach { item ->
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = item.name,
                        style = PrismType.Subheadline,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = downloadDetail(item),
                        style = PrismType.Caption2,
                        color = if (item.status == DownloadStatus.Error) colors.error else colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(6.dp))
                when (item.status) {
                    DownloadStatus.Downloading, DownloadStatus.Queued -> PrismBarButton(onClick = {
                        DownloadStore.stopDownload(context, item.id)
                    }) {
                        Icon(
                            Icons.Rounded.Pause,
                            contentDescription = "暂停",
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    DownloadStatus.Stopped, DownloadStatus.Error -> PrismBarButton(onClick = {
                        DownloadStore.resumeDownload(context, item.id)
                    }) {
                        Icon(
                            Icons.Rounded.PlayArrow,
                            contentDescription = "继续",
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    else -> Unit
                }
            }
            if (item.status == DownloadStatus.Downloading || item.status == DownloadStatus.Queued) {
                Spacer(Modifier.height(4.dp))
                PrismMeter(fraction = item.progress, height = 6.dp)
            }
        }
    }
}

/** RSS 未读卡：显示未读数量与最新两篇未读文章。 */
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
    val subtitle = when {
        !loaded -> "读取中…"
        feeds.isEmpty() -> "还没有订阅"
        unread.isNotEmpty() -> "${feeds.size} 个订阅 · ${unread.size} 篇未读"
        else -> "${feeds.size} 个订阅 · 全部已读"
    }

    DashboardCard(
        modifier = Modifier.padding(horizontal = 16.dp),
        padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    ) {
        CardHeader(
            title = "RSS 未读",
            subtitle = subtitle,
            action = "打开",
            onAction = onOpenRss,
        )
        if (shown.isEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (loaded) "去 rss订阅 添加一个订阅源。" else "正在读取本地订阅…",
                style = PrismType.Footnote,
                color = colors.onSurfaceVariant,
            )
            return@DashboardCard
        }
        shown.forEach { (feed, article) ->
            Spacer(Modifier.height(10.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenRss),
            ) {
                Text(
                    text = article.title.ifBlank { "无标题" },
                    style = PrismType.FootnoteEmphasized,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                val time = remember(article.timestamp) {
                    if (article.timestamp > 0) {
                        SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(article.timestamp))
                    } else article.pubDate.take(16)
                }
                Text(
                    text = listOf(feed.title.ifBlank { "RSS" }, time).filter { it.isNotBlank() }.joinToString(" · "),
                    style = PrismType.Caption2,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 笔记卡：显示置顶与最近更新的两篇笔记。 */
@Composable
fun NotesDashboardCard(
    active: Boolean,
    onOpenNotes: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    var notes by remember { mutableStateOf<List<Note>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }

    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        notes = withContext(Dispatchers.IO) {
            runCatching { NotesStore(context).list() }.getOrDefault(emptyList())
        }
        loaded = true
    }

    val pinned = notes.count { it.pinned }
    DashboardCard(
        modifier = Modifier.padding(horizontal = 16.dp),
        padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    ) {
        CardHeader(
            title = "笔记",
            subtitle = when {
                !loaded -> "读取中…"
                notes.isEmpty() -> "还没有笔记"
                pinned > 0 -> "${notes.size} 篇 · $pinned 篇置顶"
                else -> "${notes.size} 篇 · Markdown"
            },
            action = "打开",
            onAction = onOpenNotes,
        )
        if (notes.isEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (loaded) "记点东西，置顶的笔记会排在最前面。" else "正在读取本地笔记…",
                style = PrismType.Footnote,
                color = colors.onSurfaceVariant,
            )
            return@DashboardCard
        }
        notes.take(2).forEach { note ->
            Spacer(Modifier.height(10.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenNotes),
            ) {
                Text(
                    text = note.title.ifBlank { "无标题" },
                    style = PrismType.FootnoteEmphasized,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = note.preview,
                    style = PrismType.Caption2,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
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

    DashboardCard(
        modifier = Modifier.padding(horizontal = 16.dp),
        padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    ) {
        CardHeader(
            title = "剪贴板",
            subtitle = if (history.isEmpty()) "还没有历史" else "最近 ${history.size} 条",
            action = "管理",
            onAction = onOpenClipText,
        )
        if (history.isEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "在剪贴板工具里读取或开启后台采集后，最近内容会显示在这里。",
                style = PrismType.Footnote,
                color = colors.onSurfaceVariant,
            )
            return@DashboardCard
        }
        history.take(3).forEachIndexed { index, text ->
            if (index > 0) Spacer(Modifier.height(6.dp))
            Text(
                text = text.replace('\n', ' '),
                style = PrismType.Footnote,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { copyText(context, text, "内容") }
                    .padding(vertical = 4.dp),
            )
        }
    }
}
