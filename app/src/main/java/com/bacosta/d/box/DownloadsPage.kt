package com.bacosta.d.box

import android.content.Context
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.dl.DownloadDirs
import com.bacosta.d.box.dl.DownloadEditor
import com.bacosta.d.box.dl.DownloadItem
import com.bacosta.d.box.dl.DownloadStatus
import com.bacosta.d.box.dl.DownloadStore
import com.bacosta.d.box.dl.FileOpener
import com.bacosta.d.box.dl.SegmentedProgressBar
import com.bacosta.d.box.dl.formatDuration
import com.bacosta.d.box.dl.formatSize
import com.bacosta.d.box.dl.formatSpeed
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismType
import kotlinx.coroutines.launch

/**
 * 编辑器打开的对象：null id 表示新建（移植自 ADM 的 EditorTarget）。
 */
data class EditorTarget(val id: Long?, val prefillUrl: String? = null)

/**
 * 下载中心：自建下载器（`dl` 包）的任务列表与操作。
 *
 * 引擎来自 ADM-COUI 的移植（分片多线程 + Range 续传 + 并发排队 + 真名探测 +
 * 每任务请求头），所有工具的下载都从这里走。右下角 FAB 新建任务（ADM 编辑器），
 * 外部分享的链接也进这个编辑器。
 */
@Composable
fun DownloadsPage(onBack: () -> Unit, prefill: String? = null, onEditorConsumed: () -> Unit = {}) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val items by DownloadStore.items.collectAsState()
    val scope = rememberCoroutineScope()
    // 编辑器打开的对象：null = 关闭；EditorTarget(null) = 新建
    var editorTarget by remember { mutableStateOf<EditorTarget?>(null) }

    // 外部（分享 / VIEW）递来的链接：进编辑面板让用户确认
    LaunchedEffect(prefill) {
        if (prefill != null) {
            editorTarget = EditorTarget(id = null, prefillUrl = prefill)
            onEditorConsumed()
        }
    }

    fun start(item: DownloadItem) {
        DownloadStore.add(item)
        DownloadStore.startDownload(context, item.id)
    }

    PrismScaffold(
        title = "下载中心",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            // ADM 的「新建下载」入口
            IconButton(onClick = { editorTarget = EditorTarget(id = null) }) {
                Icon(
                    Icons.Rounded.Add,
                    contentDescription = "新建下载",
                    tint = colors.onSurface,
                    modifier = Modifier.size(24.dp),
                )
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier
                .fillMaxWidth()
                .padding(padding),
        ) {
            if (items.isEmpty()) {
                item {
                    BoxEmptyState(
                        title = "没有下载任务",
                        message = "解析、应用商店、主题等工具的下载会出现在这里",
                    )
                }
            }
            if (items.any { it.status == DownloadStatus.Downloading || it.status == DownloadStatus.Queued }) {
                item {
                    PrismSectionHeader(
                        "进行中 · ${items.count { it.status == DownloadStatus.Downloading || it.status == DownloadStatus.Queued }}",
                        first = true,
                    )
                }
                item {
                    PrismListGroup {
                        items
                            .filter { it.status == DownloadStatus.Downloading || it.status == DownloadStatus.Queued }
                            .forEachIndexed { index, item -> TaskRow(item, showDivider = true) }
                    }
                }
            }
            val finished = items.filter {
                it.status != DownloadStatus.Downloading && it.status != DownloadStatus.Queued
            }
            if (finished.isNotEmpty()) {
                item { PrismSectionHeader("其他 · ${finished.size}") }
                item {
                    PrismListGroup {
                        finished.forEachIndexed { index, item ->
                            TaskRow(item, showDivider = index != finished.lastIndex)
                        }
                    }
                }
            }
            item {
                PrismListFooter(
                    "下载器内置多线程与断点续传；文件在 ${DownloadDirs.boxDl()}。" +
                        "点完成的任务直接打开，右上角 + 新建任务。",
                )
            }
        }
        // ADM 式 FAB：右下角新建下载
        Surface(
            onClick = { editorTarget = EditorTarget(id = null) },
            shape = CircleShape,
            color = colors.primary,
            shadowElevation = 6.dp,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 22.dp, bottom = 28.dp),
        ) {
            Icon(
                Icons.Rounded.Add,
                contentDescription = "新建下载",
                tint = colors.onPrimary,
                modifier = Modifier
                    .padding(16.dp)
                    .size(26.dp),
            )
        }
        }
    }

    val editing = editorTarget
    if (editing != null) {
        DownloadEditor(
            existing = editing.id?.let { DownloadStore.find(it) },
            initialUrl = editing.prefillUrl,
            onSave = { item ->
                editorTarget = null
                start(item)
            },
            onCancel = { editorTarget = null },
        )
    }
}

@Composable
private fun TaskRow(item: com.bacosta.d.box.dl.DownloadItem, showDivider: Boolean) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    fun act(action: (Context, Long) -> Unit) {
        scope.launch { action(context, item.id) }
    }

    val detail = when (item.status) {
        DownloadStatus.Downloading ->
            "${formatSize(item.downloadedBytes)} / ${formatSize(item.sizeBytes)} · ${formatSpeed(item.speedBps)}" +
                (item.etaSeconds?.let { " · 剩余 ${formatDuration(it)}" } ?: "")
        DownloadStatus.Error -> item.message ?: "失败"
        DownloadStatus.Finished -> formatSize(item.sizeBytes)
        DownloadStatus.Queued -> "排队中"
        else -> formatSize(item.sizeBytes.takeIf { it > 0 } ?: item.downloadedBytes)
    }

    Column {
        PrismListRow(
            title = item.name,
            subtitle = detail,
            subtitleStyle = if (item.status == DownloadStatus.Error) {
                PrismType.Footnote.copy(color = colors.primary)
            } else {
                null
            },
            showDivider = showDivider,
            onClick = {
                when (item.status) {
                    DownloadStatus.Finished -> {
                        if (!FileOpener.open(context, item)) {
                            toast(context, "没有应用能打开这个文件")
                        }
                    }
                    DownloadStatus.Stopped, DownloadStatus.Error -> act(DownloadStore::resumeDownload)
                    else -> {}
                }
            },
            trailing = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    when (item.status) {
                        DownloadStatus.Downloading, DownloadStatus.Queued -> RowIcon(
                            Icons.Rounded.Pause, "暂停",
                        ) { act(DownloadStore::stopDownload) }
                        DownloadStatus.Stopped, DownloadStatus.Error -> RowIcon(
                            Icons.Rounded.PlayArrow, "继续",
                        ) { act(DownloadStore::resumeDownload) }
                        DownloadStatus.Finished -> RowIcon(
                            Icons.Rounded.Replay, "重新下载",
                        ) { act(DownloadStore::restart) }
                        else -> {}
                    }
                    if (item.status != DownloadStatus.Downloading && item.status != DownloadStatus.Queued) {
                        RowIcon(Icons.Rounded.Delete, "删除") {
                            DownloadStore.remove(setOf(item.id), withFile = false)
                        }
                    }
                }
            },
        )
        // ADM 的分段进度条：每条下载线程一根，随各自分片填充。
        if (item.status == DownloadStatus.Downloading) {
            SegmentedProgressBar(
                progress = item.progress,
                slotProgress = item.slots.takeIf { it.isNotEmpty() },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun RowIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String,
    onClick: () -> Unit,
) {
    val colors = LocalPrismColors.current
    IconButton(onClick = onClick) {
        Icon(
            icon,
            contentDescription = desc,
            tint = colors.onSurfaceVariant,
            modifier = Modifier
                .width(22.dp)
                .height(22.dp),
        )
    }
}
