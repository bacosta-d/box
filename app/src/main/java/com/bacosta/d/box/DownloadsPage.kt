package com.bacosta.d.box

import ui.feice.mochi.icons.MochiLucideIcon

import android.content.Context
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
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
import com.bacosta.d.box.dl.DownloadEditor
import com.bacosta.d.box.dl.DownloadStatus
import com.bacosta.d.box.dl.DownloadStore
import com.bacosta.d.box.dl.FileOpener
import com.bacosta.d.box.dl.SegmentedProgressBar
import com.bacosta.d.box.dl.formatDuration
import com.bacosta.d.box.dl.formatSize
import com.bacosta.d.box.dl.formatSpeed
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismTonalButton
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
    // 解析框自己在跑（取直链 / 进目录）：标题栏据此换成「取消」
    var parsing by remember { mutableStateOf(false) }
    /** 已完成列表长按进入多选，删除按钮统一放到卡片上方。 */
    var finishedSelecting by remember { mutableStateOf(false) }
    var finishedSelected by remember { mutableStateOf(setOf<Long>()) }
    var trail by remember { mutableStateOf<List<com.bacosta.d.box.parse.ShareFile>>(emptyList()) }
    /** 网盘逐级返回：每进一层就压入当前结果，返回时弹栈恢复，不重新联网解析。 */
    var resultStack by remember { mutableStateOf<List<UniversalParse.Result>>(emptyList()) }
    val prefs = remember { BoxPrefs(context) }

    /** 进入网盘分享里的子目录。 */
    fun openFolder(dir: com.bacosta.d.box.parse.ShareFile) {
        val previous = picked ?: return
        val current = previous.context as? UniversalParse.Result.Source.Cloud ?: return
        scope.launch {
            universalBusy = true
            runCatching { UniversalParse.listDir(current.share, dir) }
                .onSuccess {
                    resultStack = resultStack + previous
                    picked = it
                    selection = emptySet()
                    trail = trail + dir
                }
                .onFailure { toast(context, it.universalMessage()) }
            universalBusy = false
        }
    }

    /** 回到上一层：有压栈结果就直接恢复；栈空时才用原链接重新解析回根目录。 */
    fun goUp() {
        if (resultStack.isNotEmpty()) {
            val previous = resultStack.last()
            resultStack = resultStack.dropLast(1)
            picked = previous
            selection = emptySet()
            trail = trail.dropLast(1)
            return
        }
        val text = UniversalDraft.text?.trim().orEmpty()
        if (text.isBlank()) return
        trail = emptyList()
        resultStack = emptyList()
        scope.launch {
            universalBusy = true
            runCatching { UniversalParse.parse(context, text, prefs) }
                .onSuccess { picked = it; selection = emptySet() }
                .onFailure { toast(context, it.universalMessage()) }
            universalBusy = false
        }
    }

    /**
     * 放弃这次解析：关掉候选列表（连同网盘目录栈）、清掉勾选，输入框里的链接也清空。
     *
     * 解析本身不取消（它已经在后台跑），跑完的结果不再有人看——
     * 用户不想要这份结果时，至少能把它从眼前关掉、回到「没有解析结果」的状态。
     */
    fun cancelParse() {
        picked = null
        selection = emptySet()
        trail = emptyList()
        resultStack = emptyList()
        // 先作废这份结果（版本自增），再清草稿：
        // 解析卡片观察到的结果随之变空，不会把刚收起的旧结果再回传上来。
        UniversalDraft.invalidate()
        UniversalDraft.clear()
    }

    /** 退出已完成列表的多选态。 */
    fun exitFinishedSelection() {
        finishedSelecting = false
        finishedSelected = emptySet()
    }

    /** 删除已勾选的已完成任务；删除入口统一在卡片上方，行内不再放删除按钮。 */
    fun deleteFinishedSelected() {
        if (finishedSelected.isEmpty()) return
        val count = finishedSelected.size
        DownloadStore.remove(finishedSelected, withFile = false)
        toast(context, "已删除 $count 个任务")
        exitFinishedSelection()
    }

    // 任务被其它入口删掉时同步收缩多选集合，空了就退出多选态。
    val finishedIds = remember(finishedItems) { finishedItems.map { it.id }.toSet() }
    LaunchedEffect(finishedIds) {
        val still = finishedSelected intersect finishedIds
        if (still != finishedSelected) finishedSelected = still
        if (finishedSelecting && still.isEmpty()) finishedSelecting = false
    }

    // 网盘分享目录的逐级返回：系统返回键先退目录，退到根再退出下载中心。
    BackHandler(enabled = trail.isNotEmpty()) { goUp() }
    // 多选态下返回键先取消选择。
    BackHandler(enabled = finishedSelecting) { exitFinishedSelection() }
    // 有解析结果（候选列表 / 正在解析）时：返回键先关掉解析，不直接退出下载中心。
    BackHandler(enabled = picked != null || parsing) { cancelParse() }

    /** 把勾选的条目加入下载队列。 */
    fun enqueuePicked() {
        val result = picked ?: return
        if (selection.isEmpty() || universalBusy) return
        universalBusy = true
        scope.launch {
            runCatching { UniversalParse.enqueue(context, result, selection) }
                .onSuccess { count ->
                    toast(context, "已加入 $count 个下载：${result.title}")
                    // 入队后结果已用掉：连带清掉解析框里的链接与状态，输入框不留旧链接。
                    UniversalDraft.invalidate()
                    UniversalDraft.clear()
                    picked = null
                    selection = emptySet()
                    trail = emptyList()
                    resultStack = emptyList()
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
            // 有解析结果或正在解析：先给一个明确的出口，把解析结果关掉。
            if (picked != null || parsing) {
                PrismBarButton(onClick = ::cancelParse) {
                    MochiLucideIcon(
                        name = "x",
                        contentDescription = "取消解析",
                        tint = colors.onSurface,
                        size = 22.dp,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            // 万能解析：滚回首项卡片
            PrismBarButton(onClick = { scope.launch { listState.animateScrollToItem(0) } }) {
                MochiLucideIcon(
                    name = "sparkles",
                    contentDescription = "万能解析",
                    tint = colors.onSurface,
                    size = 22.dp,
                    modifier = Modifier.size(22.dp),
                )
            }
            // 标题栏右侧：新建任务（ADM 编辑器）
            PrismBarButton(onClick = { editorTarget = EditorTarget(id = null) }) {
                MochiLucideIcon(
                    name = "plus",
                    contentDescription = "新建下载",
                    tint = colors.onSurface,
                    size = 22.dp,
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
                        onBusyChange = { parsing = it },
                        onResult = { result ->
                            picked = result
                            selection = emptySet()
                            trail = emptyList()
                            resultStack = emptyList()
                        },
                        showOpenButton = false,
                    )
                }

                val result = picked
                if (result != null) {
                    item(key = "picked-list") {
                        Column {
                            Spacer(Modifier.height(14.dp))
                            // 候选列表的标题行：这一份结果从哪来、怎么关掉。
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = result.title,
                                        style = PrismType.SubheadlineEmphasized,
                                        color = colors.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${result.kind} · ${result.options.count { !it.folder }} 个可下载条目",
                                        style = PrismType.Footnote,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                                PrismTonalButton(text = "取消", onClick = ::cancelParse)
                            }
                            Spacer(Modifier.height(6.dp))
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
                                            MochiLucideIcon(
                                                name = if (checked) "check" else "plus",
                                                contentDescription = if (checked) "已选" else "选择",
                                                tint = if (checked) colors.primary else colors.onSurfaceVariant,
                                                size = 22.dp,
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
                                text = if (selection.isEmpty()) "选择要下载的条目" else "加入 ${selection.size} 个下载",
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
                        PrismSectionHeader("进行中（${activeItems.size}）", first = true)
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
                        if (finishedSelecting) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                PrismTonalButton(text = "取消", onClick = ::exitFinishedSelection)
                                Spacer(Modifier.weight(1f))
                                Text(
                                    text = "已选 ${finishedSelected.size}",
                                    style = PrismType.Footnote,
                                    color = colors.onSurfaceVariant,
                                )
                                Spacer(Modifier.width(8.dp))
                                PrismButton(
                                    text = if (finishedSelected.isEmpty()) "删除" else "删除 ${finishedSelected.size} 个",
                                    enabled = finishedSelected.isNotEmpty(),
                                    onClick = ::deleteFinishedSelected,
                                )
                            }
                        } else {
                            PrismSectionHeader(
                                "已完成（${finishedItems.size}）",
                                caption = "长按可多选",
                            )
                        }
                    }
                    item(key = "finished-list") {
                        PrismListGroup {
                            finishedItems.forEachIndexed { index, item ->
                                TaskRow(
                                    item = item,
                                    showDivider = index != finishedItems.lastIndex,
                                    selecting = finishedSelecting,
                                    selected = item.id in finishedSelected,
                                    onLongClick = {
                                        finishedSelecting = true
                                        finishedSelected = setOf(item.id)
                                    },
                                    onToggleSelect = {
                                        finishedSelected = if (item.id in finishedSelected) {
                                            finishedSelected - item.id
                                        } else {
                                            finishedSelected + item.id
                                        }
                                    },
                                )
                            }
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
private fun TaskRow(
    item: com.bacosta.d.box.dl.DownloadItem,
    showDivider: Boolean,
    selecting: Boolean = false,
    selected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onToggleSelect: (() -> Unit)? = null,
) {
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
            leading = if (selecting) {
                {
                    MochiLucideIcon(
                        name = if (selected) "circle-check" else "circle",
                        contentDescription = if (selected) "已选择" else "未选择",
                        tint = if (selected) colors.primary else colors.onSurfaceVariant,
                        size = 22.dp,
                        modifier = Modifier.size(22.dp),
                    )
                }
            } else {
                null
            },
            showDivider = showDivider,
            onClick = {
                if (selecting) {
                    onToggleSelect?.invoke()
                    return@PrismListRow
                }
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
            onLongClick = onLongClick,
            trailing = if (selecting) {
                null
            } else {
                {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        when (item.status) {
                            DownloadStatus.Downloading, DownloadStatus.Queued -> RowIcon(
                                "pause", "暂停",
                            ) { act(DownloadStore::stopDownload) }
                            DownloadStatus.Stopped, DownloadStatus.Error -> RowIcon(
                                "play", "继续",
                            ) { act(DownloadStore::resumeDownload) }
                            DownloadStatus.Finished -> RowIcon(
                                "rotate-ccw", "重新下载",
                            ) { act(DownloadStore::restart) }
                            else -> {}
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

@Composable
private fun RowIcon(
    icon: String,
    desc: String,
    onClick: () -> Unit,
) {
    val colors = LocalPrismColors.current
    PrismBarButton(onClick = onClick) {
        MochiLucideIcon(
            name = icon,
            contentDescription = desc,
            tint = colors.onSurfaceVariant,
            size = 22.dp,
            modifier = Modifier
                .width(22.dp)
                .height(22.dp),
        )
    }
}
