package com.bacosta.d.box

import android.content.Context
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalDensity
import com.bacosta.d.box.dl.DownloadEditor
import com.bacosta.d.box.dl.DownloadStatus
import com.bacosta.d.box.dl.DownloadStore
import com.bacosta.d.box.dl.FileOpener
import com.bacosta.d.box.dl.SegmentedProgressBar
import com.bacosta.d.box.dl.formatDuration
import com.bacosta.d.box.dl.formatSize
import com.bacosta.d.box.dl.formatSpeed
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.ListInset
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismType
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * 编辑器打开的对象：null id 表示新建。
 */
data class EditorTarget(val id: Long?, val prefillUrl: String? = null)

/**
 * 下载中心：自建下载器（`dl` 包）的任务列表与操作。
 *
 * 顶部的万能解析与本机页共用同一个 [ParseCard]：输入链接 → 解析出候选 →
 * 勾选后才入队。引擎来自 ADM-COUI 的移植（分片多线程 + Range 续传 + 并发排队 +
 * 真名探测 + 每任务请求头），所有工具的下载都从这里走。
 */
@Composable
fun DownloadsPage(
    onBack: () -> Unit,
    prefill: String? = null,
    listState: LazyListState = rememberLazyListState(),
    onEditorConsumed: () -> Unit = {},
) {
    val context = LocalContext.current
    val items by DownloadStore.items.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val colors = LocalPrismColors.current
    val activeItems = remember(items) {
        items.filter { it.status == DownloadStatus.Downloading || it.status == DownloadStatus.Queued }
    }
    val finishedItems = remember(items) {
        items.filter { it.status != DownloadStatus.Downloading && it.status != DownloadStatus.Queued }
    }

    /** 编辑器打开的对象：null = 关闭 */
    var editorTarget by remember { mutableStateOf<EditorTarget?>(null) }
    // 候选解析的忙碌态（进目录 / 取直链 / 入队；输入框本身的忙碌由 ParseCard 管）
    var universalBusy by remember { mutableStateOf(false) }
    // 已解析出的候选：由 ParseCard 通过 onResult 回传，用户勾选后才入队
    var picked by remember { mutableStateOf<UniversalParse.Result?>(null) }
    var selection by remember { mutableStateOf<Set<String>>(emptySet()) }
    var trail by remember { mutableStateOf<List<com.bacosta.d.box.parse.ShareFile>>(emptyList()) }
    val prefs = remember { BoxPrefs(context) }

    /** 进入网盘分享里的子目录。 */
    fun openFolder(dir: com.bacosta.d.box.parse.ShareFile) {
        val current = picked?.context as? UniversalParse.Result.Source.Cloud ?: return
        scope.launch {
            universalBusy = true
            runCatching { UniversalParse.listDir(current.share, dir) }
                .onSuccess {
                    picked = it
                    selection = emptySet()
                    trail = trail + dir
                }
                .onFailure { toast(context, it.universalMessage()) }
            universalBusy = false
        }
    }

    /** 回到分享根目录：用保存的原链接重新解析。 */
    fun goUp() {
        val text = UniversalDraft.text?.trim().orEmpty()
        if (text.isBlank()) return
        trail = emptyList()
        scope.launch {
            universalBusy = true
            runCatching { UniversalParse.parse(context, text, prefs) }
                .onSuccess { picked = it; selection = emptySet() }
                .onFailure { toast(context, it.universalMessage()) }
            universalBusy = false
        }
    }

    /** 把勾选的条目加入下载队列。 */
    fun enqueuePicked() {
        val result = picked ?: return
        if (selection.isEmpty() || universalBusy) return
        universalBusy = true
        scope.launch {
            runCatching { UniversalParse.enqueue(context, result, selection) }
                .onSuccess { count ->
                    toast(context, "已加入 $count 个下载 · ${result.title}")
                    UniversalDraft.clear()
                    picked = null
                    selection = emptySet()
                    trail = emptyList()
                }
                .onFailure { toast(context, it.universalMessage()) }
            universalBusy = false
        }
    }

    // 外部（分享 / VIEW）递来的链接：进编辑器让用户确认
    LaunchedEffect(prefill) {
        if (prefill != null) {
            editorTarget = EditorTarget(id = null, prefillUrl = prefill)
            onEditorConsumed()
        }
    }

    PrismScaffold(
        title = "下载中心",
        actions = {
            // 万能解析：滚回首项卡片
            PrismBarButton(onClick = { scope.launch { listState.animateScrollToItem(0) } }) {
                Icon(
                    Icons.Rounded.AutoAwesome,
                    contentDescription = "万能解析",
                    tint = colors.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
            // 标题栏右侧：新建任务（ADM 编辑器）
            PrismBarButton(onClick = { editorTarget = EditorTarget(id = null) }) {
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
                Modifier.fillMaxWidth(),
                state = listState,
                contentPadding = withDockBottom(padding),
            ) {
                // 与本机页同一张万能解析卡片：输入回车即解析，结果回传给下面的候选列表
                item(key = "universal-input") {
                    ParseCard(
                        active = true,
                        onResult = { result ->
                            picked = result
                            selection = emptySet()
                            trail = emptyList()
                        },
                        showOpenButton = false,
                    )
                }

                val result = picked
                if (result != null) {
                    item(key = "picked-list") {
                        Column {
                            Spacer(Modifier.height(14.dp))
                            PrismListGroup {
                            result.options.forEachIndexed { index, option ->
                                val checked = option.id in selection
                                PrismListRow(
                                    title = option.title,
                                    subtitle = option.detail,
                                    showDivider = index != result.options.lastIndex,
                                    onClick = {
                                        if (option.folder) {
                                            val dir = (result.context as? UniversalParse.Result.Source.Cloud)
                                                ?.files?.get(option.id)
                                            if (dir != null) openFolder(dir)
                                        } else {
                                            selection = if (checked) selection - option.id else selection + option.id
                                        }
                                    },
                                    trailing = if (option.folder) {
                                        { BoxInlineAction("打开") {} }
                                    } else {
                                        {
                                            Icon(
                                                if (checked) Icons.Rounded.Check else Icons.Rounded.Add,
                                                contentDescription = if (checked) "已选" else "选择",
                                                tint = if (checked) colors.primary else colors.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    },
                                )
                            }
                        }
                        }
                    }
                    item(key = "picked-actions") {
                        Column {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (trail.isNotEmpty()) BoxInlineAction("返回上级") { goUp() }
                            Spacer(Modifier.weight(1f))
                            PrismButton(
                                text = if (selection.isEmpty()) "选择要下载的条目" else "加入下载 · ${selection.size}",
                                enabled = selection.isNotEmpty() && !universalBusy,
                                onClick = { enqueuePicked() },
                            )
                        }
                        }
                    }
                    // 解析区与下载任务区之间留白
                    item(key = "parse-tail-gap") { Spacer(Modifier.height(16.dp)) }
                }

                if (items.isEmpty()) {
                    item(key = "empty") {
                        BoxEmptyState(
                            title = "没有下载任务",
                            message = "解析、应用商店、主题等工具的下载会出现在这里",
                        )
                    }
                }
                if (activeItems.isNotEmpty()) {
                    item(key = "active-header") {
                        PrismSectionHeader("进行中 · ${activeItems.size}", first = true)
                    }
                    item(key = "active-list") {
                        PrismListGroup {
                            activeItems.forEachIndexed { index, item ->
                                TaskRow(item, showDivider = index != activeItems.lastIndex)
                            }
                        }
                    }
                }
                if (finishedItems.isNotEmpty()) {
                    item(key = "finished-header") {
                        PrismSectionHeader("已完成 · ${finishedItems.size}")
                    }
                    item(key = "finished-list") {
                        Column(
                            modifier = Modifier.padding(horizontal = ListInset.margin()),
                            // 用户指定 3px（物理像素，不是 3dp）：按屏幕密度换算。
                            verticalArrangement = Arrangement.spacedBy(with(LocalDensity.current) { 3.toDp() }),
                        ) {
                            finishedItems.forEach { item -> FinishedTaskCard(item) }
                        }
                    }
                }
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
                DownloadStore.add(item)
                DownloadStore.startDownload(context, item.id)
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
        if (item.status == DownloadStatus.Downloading) {
            SegmentedProgressBar(
                progress = item.progress,
                slotProgress = item.slots.takeIf { it.isNotEmpty() },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
    }
}

/**
 * 已完成分组的单行卡片：文件名与状态各占一段，行尾保留重新下载 / 删除。
 * 失败与暂停的任务也落在这个分组里，点按继续而不是打开文件。
 */
@Composable
private fun FinishedTaskCard(item: com.bacosta.d.box.dl.DownloadItem) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    fun act(action: (Context, Long) -> Unit) {
        scope.launch { action(context, item.id) }
    }

    val detail = when (item.status) {
        DownloadStatus.Error -> item.message ?: "失败"
        DownloadStatus.Finished -> formatSize(item.sizeBytes)
        DownloadStatus.Queued -> "排队中"
        else -> formatSize(item.sizeBytes.takeIf { it > 0 } ?: item.downloadedBytes)
    }

    PrismCard(
        // 已完成是纯信息行：上下收紧到 1dp，卡间 3dp，一屏能多看到几条记录。
        padding = PaddingValues(horizontal = 16.dp, vertical = 1.dp),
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
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = item.name,
                style = PrismType.Headline,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = detail,
                style = PrismType.Footnote,
                color = if (item.status == DownloadStatus.Error) colors.primary else colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 120.dp),
            )
            Spacer(Modifier.width(2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                when (item.status) {
                    DownloadStatus.Stopped, DownloadStatus.Error -> RowIcon(
                        Icons.Rounded.PlayArrow, "继续", compact = true,
                    ) { act(DownloadStore::resumeDownload) }
                    DownloadStatus.Finished -> RowIcon(
                        Icons.Rounded.Replay, "重新下载", compact = true,
                    ) { act(DownloadStore::restart) }
                    else -> {}
                }
                RowIcon(Icons.Rounded.Delete, "删除", compact = true) {
                    DownloadStore.remove(setOf(item.id), withFile = false)
                }
            }
        }
    }
}

@Composable
private fun RowIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String,
    /** 已完成卡片用 28dp 的紧凑按钮，行高不再被 44dp 的按钮撑开。 */
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = LocalPrismColors.current
    PrismBarButton(
        onClick = onClick,
        modifier = if (compact) Modifier.size(28.dp) else Modifier,
    ) {
        Icon(
            icon,
            contentDescription = desc,
            tint = colors.onSurfaceVariant,
            modifier = Modifier.size(if (compact) 18.dp else 22.dp),
        )
    }
}
