package com.bacosta.d.box

import ui.feice.mochi.icons.MochiLucideIcon

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import ui.feice.mochi.basic.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.bacosta.d.box.notes.Note
import com.bacosta.d.box.notes.NoteImages
import com.bacosta.d.box.notes.NotesStore
import com.bacosta.d.box.notes.NoteStore
import com.bacosta.d.box.notes.ExternalNoteWriter
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismSheetHeader
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType

/**
 * Markdown 笔记工具。
 *
 * 落地页是笔记列表：两列卡片，点卡片进编辑器，右上角 + 新建。
 * 正文存原始 markdown，编辑页可在「编辑 / 预览」间切换（预览用共用的 [MarkdownText]）。
 * 输入即自动保存；长按卡片可置顶 / 删除。
 */
@Composable
fun NotesPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { NotesStore(context) }
    val scope = rememberCoroutineScope()

    // 笔记正文落在磁盘上：加载要读索引 + 逐个读 .md 文件（还有目录迁移），
    // 不能在组合期同步做，否则首帧会被磁盘 IO 卡住。改成先给空列表，
    // 再在 IO 线程上加载。
    var notes by remember { mutableStateOf<List<Note>>(emptyList()) }
    var keyword by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Note?>(null) }
    var editingNew by remember { mutableStateOf(false) }
    var editingUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var pendingDelete by remember { mutableStateOf<Note?>(null) }
    var hasAccess by remember { mutableStateOf(NoteImages.hasPublicAccess(context)) }
    // 打开任意文本 / Markdown 文件：读进来直接落成一条笔记（内容为纯文本，按 markdown 渲染）。
    val openPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { NoteStore.open(context, uri) }
            }
            result.onSuccess { note ->
                notes = store.save(note)
                editing = note
                editingNew = false
                editingUri = uri
                toast(context, "已打开并导入 ${note.title}")
            }.onFailure {
                toast(context, "读取失败：${it.message ?: it}")
            }
        }
    }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current

    LaunchedEffect(Unit) {
        notes = withContext(Dispatchers.IO) { store.list() }
    }
    // 用户去系统设置开完「所有文件访问」回来后，重新检查并触发迁移
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                val now = NoteImages.hasPublicAccess(context)
                if (now != hasAccess) {
                    hasAccess = now
                    scope.launch {
                        notes = withContext(Dispatchers.IO) {
                            store.reload()
                            store.list()
                        }
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    /** 重新从存储读一遍列表（写盘在后台线程，读也放 IO 线程）。 */
    fun reload() {
        scope.launch { notes = withContext(Dispatchers.IO) { store.list() } }
    }

    fun closeEditor() {
        val cur = editing
        if (cur != null && editingNew && cur.title.isBlank() && cur.content.isBlank()) {
            store.delete(cur.id) // 新建后什么都没写，不留空笔记
        }
        editing = null
        editingNew = false
        editingUri = null
        reload()
    }

    fun updateEditing(next: Note) {
        editing = next
        // save 会写文件（已放后台线程）并更新索引，这里直接用返回的列表
        notes = store.save(next)
    }

    fun requestAccess() {
        val activity = findActivity(context)
        if (activity == null) {
            toast(context, "请到系统设置给 box 开启「所有文件访问权限」")
            return
        }
        runCatching {
            val intent = android.content.Intent(
                android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                android.net.Uri.parse("package:${activity.packageName}"),
            )
            activity.startActivity(intent)
        }.onFailure {
            runCatching {
                activity.startActivity(
                    android.content.Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
                )
            }.onFailure { toast(context, "打不开系统权限页") }
        }
    }

    fun refreshFromDisk() {
        // 刷新要从磁盘重读全部正文 + 扫目录收编外部 .md：同样放 IO 线程。
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                store.reload()
                val added = store.importExternal()
                added to store.list()
            }
            notes = result.second
            val added = result.first
            toast(context, if (added > 0) "已从目录导入 $added 篇" else "已刷新（没有新的 .md 文件）")
        }
    }

    BackHandler {
        if (editing != null) closeEditor() else onBack()
    }

    val current = editing
    if (current != null) {
        NoteEditorScreen(
            note = current,
            onChange = ::updateEditing,
            onBack = ::closeEditor,
            onDelete = { pendingDelete = current },
            storageHint = editingUri?.let { "已关联文件，可保存回原位置" }
                ?: if (hasAccess) NoteImages.publicNotesPath(context) else null,
            onRequestAccess = { requestAccess() },
            externalUri = editingUri,
            onSaveExternal = {
                val target = editingUri
                if (target != null) {
                    scope.launch {
                        val latest = editing ?: current
                        val ok = withContext(Dispatchers.IO) {
                            ExternalNoteWriter.save(context, target, latest.content)
                        }
                        toast(context, if (ok) "已保存回原文件" else "保存回原文件失败")
                    }
                }
            },
        )
    } else {
        NotesListScreen(
            notes = notes,
            keyword = keyword,
            onKeyword = { keyword = it },
            onOpen = { note ->
                editing = note
                editingNew = false
            },
            onNew = {
                editing = Note()
                editingNew = true
            },
            onPin = { note ->
                notes = store.togglePin(note.id)
            },
            onDelete = { pendingDelete = it },
            onBack = onBack,
            hasAccess = hasAccess,
            onRequestAccess = { requestAccess() },
            onRefresh = { refreshFromDisk() },
            onOpenFile = {
                runCatching { openPicker.launch(arrayOf("text/*", "application/octet-stream")) }
                    .onFailure { toast(context, "没有可用的文件选择器") }
            },
        )
    }

    val target = pendingDelete
    if (target != null) {
        PrismAlert(
            title = "删除这条笔记？",
            message = "「${target.title.ifBlank { "无标题" }}」删除后无法恢复。",
            onDismiss = { pendingDelete = null },
            confirmText = "删除",
            destructive = true,
            onConfirm = {
                store.delete(target.id)
                pendingDelete = null
                if (editing?.id == target.id) editing = null
                reload()
                toast(context, "已删除")
            },
        )
    }
}

// ---------------------------------------------------------------- 列表页（落地页）

@Composable
private fun NotesListScreen(
    notes: List<Note>,
    keyword: String,
    onKeyword: (String) -> Unit,
    onOpen: (Note) -> Unit,
    onNew: () -> Unit,
    onPin: (Note) -> Unit,
    onDelete: (Note) -> Unit,
    onBack: () -> Unit,
    hasAccess: Boolean,
    onRequestAccess: () -> Unit,
    onRefresh: () -> Unit,
    onOpenFile: () -> Unit,
) {
    val colors = LocalPrismColors.current
    val context = LocalContext.current
    val query = keyword.trim()
    val filtered = remember(notes, query) {
        if (query.isEmpty()) notes
        else notes.filter {
            it.title.contains(query, ignoreCase = true) || it.content.contains(query, ignoreCase = true)
        }
    }
    var menuNote by remember { mutableStateOf<Note?>(null) }

    PrismScaffold(
        title = "笔记",
        subtitle = "${notes.size} 篇 Markdown 笔记",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            PrismBarButton(onClick = onOpenFile) {
                MochiLucideIcon(
                    name = "file-input",
                    contentDescription = "打开文本文件",
                    tint = colors.onSurface,
                    size = 22.dp,
                    modifier = Modifier.size(22.dp),
                )
            }
            PrismBarButton(onClick = onRefresh) {
                MochiLucideIcon(
                    name = "rotate-cw",
                    contentDescription = "从目录刷新/导入",
                    tint = colors.onSurface,
                    size = 22.dp,
                    modifier = Modifier.size(22.dp),
                )
            }
            PrismBarButton(onClick = onNew) {
                MochiLucideIcon(
                    name = "plus",
                    contentDescription = "新建笔记",
                    tint = colors.onSurface,
                    size = 22.dp,
                    modifier = Modifier.size(24.dp),
                )
            }
        },
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding(),
                bottom = 40.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                PrismSearchField(
                    value = keyword,
                    onValueChange = onKeyword,
                    placeholder = "搜索标题或正文",
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
            // 保存位置提示：没权限时提示在私有目录并可一键去开权限
            item(span = { GridItemSpan(maxLineSpan) }) {
                if (hasAccess) {
                    Text(
                        text = "保存到 ${NoteImages.publicNotesPath(context)}",
                        style = PrismType.Caption2,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 2.dp),
                    )
                } else {
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "无所有文件访问权限，暂存私有目录",
                            style = PrismType.Caption2,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        PrismTonalButton(text = "开启", onClick = onRequestAccess)
                    }
                }
            }

            when {
                notes.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                    BoxEmptyState(
                        title = "还没有笔记",
                        message = "点右上角 + 新建第一条 Markdown 笔记",
                        action = { PrismButton(text = "新建笔记", onClick = onNew) },
                    )
                }

                filtered.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                    BoxEmptyState(title = "没有匹配项", message = "换个关键词试试")
                }

                else -> items(filtered, key = { it.id }) { note ->
                    NoteCard(
                        note = note,
                        onClick = { onOpen(note) },
                        onLongClick = { menuNote = note },
                    )
                }
            }
        }
    }

    val menu = menuNote
    if (menu != null) {
        PrismModalSheet(onDismissRequest = { menuNote = null }) {
            PrismSheetHeader(
                title = menu.title.ifBlank { "无标题" },
                subtitle = "更新于 ${formatNoteTime(menu.updatedAt)}",
            )
            PrismListGroup {
                PrismListRow(
                    title = if (menu.pinned) "取消置顶" else "置顶",
                    onClick = {
                        onPin(menu)
                        menuNote = null
                    },
                )
                PrismListRow(
                    title = "删除",
                    onClick = {
                        menuNote = null
                        onDelete(menu)
                    },
                )
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

/** 列表里的一张笔记卡片：标题 + 正文摘要 + 更新时间，置顶的带图钉。 */
@Composable
private fun NoteCard(note: Note, onClick: () -> Unit, onLongClick: () -> Unit) {
    val colors = LocalPrismColors.current
    PrismCard(
        modifier = Modifier.fillMaxWidth(),
        padding = PaddingValues(14.dp),
        onClick = onClick,
        onLongClick = onLongClick,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = note.title.ifBlank { "无标题" },
                style = PrismType.Headline,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (note.pinned) {
                MochiLucideIcon(
                    name = "pin",
                    contentDescription = "已置顶",
                    tint = colors.primary,
                    size = 22.dp,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = note.preview,
            style = PrismType.Footnote,
            color = colors.onSurfaceVariant,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = formatNoteTime(note.updatedAt),
            style = PrismType.Caption2,
            color = colors.onSurfaceVariant,
        )
    }
}

// ---------------------------------------------------------------- 编辑页

@Composable
private fun NoteEditorScreen(
    note: Note,
    onChange: (Note) -> Unit,
    onBack: () -> Unit,
    onDelete: () -> Unit,
    storageHint: String?,
    onRequestAccess: () -> Unit,
    externalUri: android.net.Uri? = null,
    onSaveExternal: () -> Unit = {},
) {
    val colors = LocalPrismColors.current
    var preview by remember(note.id) { mutableStateOf(false) }
    // 正文用 TextFieldValue 跟踪光标/选区，格式工具栏才能按选区插入标记。
    // 只在切换笔记时初始化一次，避免每次输入后被 note.content 覆盖而丢光标。
    var contentValue by remember(note.id) {
        mutableStateOf(TextFieldValue(note.content, TextRange(note.content.length)))
    }

    fun edit(title: String = note.title, content: String = note.content) {
        onChange(note.copy(title = title, content = content, updatedAt = System.currentTimeMillis()))
    }

    fun applyFormat(action: MarkdownAction) {
        if (preview) preview = false
        val next = MarkdownEdit.apply(contentValue, action)
        contentValue = next
        edit(content = next.text)
    }

    // 插入图片：复制进 App 私有目录，在光标处写入 ![alt](本地路径)
    val context = LocalContext.current
    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val path = NoteImages.import(context, uri)
        if (path == null) {
            toast(context, "读取图片失败")
            return@rememberLauncherForActivityResult
        }
        if (preview) preview = false
        val insertion = "![图片]($path)"
        val next = MarkdownEdit.replaceSelection(contentValue, insertion)
        contentValue = next
        edit(content = next.text)
    }

    fun insertImage() {
        runCatching { imagePicker.launch("image/*") }
            .onFailure { toast(context, "没有可用的图片选择器") }
    }

    PrismScaffold(
        title = "编辑笔记",
        subtitle = storageHint?.let { "自动保存到 $it" } ?: "自动保存 Markdown",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            if (externalUri != null) {
                PrismBarButton(onClick = onSaveExternal) {
                    MochiLucideIcon(
                        name = "save",
                        contentDescription = "保存回原文件",
                        tint = colors.onSurface,
                        size = 22.dp,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            PrismBarButton(onClick = onDelete) {
                MochiLucideIcon(
                    name = "trash",
                    contentDescription = "删除笔记",
                    tint = colors.onSurface,
                    size = 22.dp,
                    modifier = Modifier.size(22.dp),
                )
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            PrismSegmentedControl(
                options = listOf("编辑", "预览"),
                selected = if (preview) 1 else 0,
                onSelect = { preview = it == 1 },
                modifier = Modifier.padding(bottom = 12.dp),
            )

            if (preview) {
                if (note.title.isNotBlank()) {
                    Text(
                        text = note.title,
                        style = PrismType.Title2,
                        color = colors.onSurface,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                if (note.content.isBlank()) {
                    Text(
                        text = "还没有内容，切回「编辑」写点什么。",
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                    )
                } else {
                    MarkdownText(note.content)
                }
            } else {
                // 格式工具栏（粗体/斜体/标题/链接/代码/更多块级格式 + 插入图片）
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MarkdownToolbar(
                        onAction = ::applyFormat,
                        modifier = Modifier.weight(1f),
                    )
                    PrismBarButton(onClick = { insertImage() }) {
                        MochiLucideIcon(
                            name = "image-plus",
                            contentDescription = "插入图片",
                            tint = colors.onSurface,
                            size = 22.dp,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                // 标题
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.onSurface.copy(alpha = 0.04f))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    if (note.title.isEmpty()) {
                        Text(
                            text = "标题",
                            style = PrismType.Title3,
                            color = colors.onSurfaceVariant.copy(alpha = 0.55f),
                        )
                    }
                    BasicTextField(
                        value = note.title,
                        onValueChange = { edit(title = it) },
                        textStyle = PrismType.Title3.copy(color = colors.onSurface),
                        cursorBrush = SolidColor(colors.primary),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(12.dp))
                // 正文（markdown 原文）
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 280.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.onSurface.copy(alpha = 0.04f))
                        .padding(14.dp),
                ) {
                    if (note.content.isEmpty()) {
                        Text(
                            text = "正文，支持 # 标题、- 列表、**粗体**、`代码`、```代码块``` …",
                            style = PrismType.Body,
                            color = colors.onSurfaceVariant.copy(alpha = 0.55f),
                        )
                    }
                    BasicTextField(
                        value = contentValue,
                        onValueChange = {
                            contentValue = it
                            edit(content = it.text)
                        },
                        textStyle = PrismType.Body.copy(color = colors.onSurface),
                        cursorBrush = SolidColor(colors.primary),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Spacer(Modifier.height(40.dp))
        }
    }
}

private fun formatNoteTime(ms: Long): String = BoxFormat.shortTime(ms)

/** 从 Compose 的 Context 里找出宿主 Activity（请求权限用）。 */
private fun findActivity(context: Context): android.app.Activity? {
    var current: Context? = context
    while (current is android.content.ContextWrapper) {
        if (current is android.app.Activity) return current
        current = current.baseContext
    }
    return null
}
