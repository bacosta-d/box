package com.bacosta.d.box

import ui.feice.mochi.basic.MochiTextField

import ui.feice.mochi.icons.MochiLucideIcon

import android.speech.tts.TextToSpeech
import android.content.ClipboardManager
import android.content.Context
import android.media.MediaPlayer
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import ui.feice.mochi.basic.Text
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntOffset
import com.bacosta.d.box.novel.NovelApi
import com.bacosta.d.box.novel.NovelBook
import com.bacosta.d.box.novel.NovelChapter
import com.bacosta.d.box.novel.NovelStore
import com.bacosta.d.box.novel.NovelReadPlayer
import com.bacosta.d.box.novel.NovelReaderPage
import com.bacosta.d.box.novel.NovelSource
import com.bacosta.d.box.novel.NovelTts
import com.bacosta.d.box.novel.ShelfBook
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismGlassSurface
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismSheetHeader
import io.github.prism.ui.PrismSwitch
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import io.github.prism.ui.squircle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.io.File
import kotlin.math.abs

/**
 * 文件名里的非法字符（路径分隔符等）。
 *
 * 之前这里每次调用都新建一个 [Regex]：Regex 的编译不便宜，
 * 而这个名字要走书名、章节名逐个地算，属于白花的钱。提到顶层只编译一次。
 */
private val UNSAFE_FS_NAME = Regex("""[\\/:*?"<>|]""")

/**
 * 「小说」：书源驱动的小说阅读器。
 *
 * 书源 JSON 与规则语法沿用阅读（Legado），见 novel/NovelRule.kt。
 * 三个页签：书架（本地进度）/ 搜索（跨书源）/ 书源（导入与管理），
 * 点书进入详情取目录，再点章节进阅读页；进度实时落盘。
 */
@Composable
fun NovelPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    val store = remember { NovelStore(context) }

    var sources by remember { mutableStateOf(store.sources()) }
    var shelf by remember { mutableStateOf(store.shelf()) }
    var tab by remember { mutableIntStateOf(0) }
    // 书架按最近阅读排序：之前排序写在 LazyColumn 的 itemsIndexed 参数里，
    // 每次重组都要重排整架书。提到组合期用 remember 缓存。
    val shelfSorted = remember(shelf) { shelf.sortedByDescending { it.lastReadAt } }

    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<NovelBook>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }

    var detail by remember { mutableStateOf<NovelBook?>(null) }
    var chapters by remember { mutableStateOf<List<NovelChapter>>(emptyList()) }
    var detailLoading by remember { mutableStateOf(false) }

    var reading by remember { mutableStateOf<ShelfBook?>(null) }
    val audioState by NovelReadPlayer.state.collectAsStateWithLifecycle()
    var readIndex by remember { mutableIntStateOf(0) }
    var readText by remember { mutableStateOf("") }
    var readLoading by remember { mutableStateOf(false) }
    var pendingAudioRestart by remember { mutableStateOf(false) }
    var showToc by remember { mutableStateOf(false) }
    var fontSize by remember { mutableStateOf(store.fontSize) }
    var lineSpacing by remember { mutableStateOf(store.lineSpacing) }
    var readerTheme by remember { mutableIntStateOf(store.readerTheme) }
    var readerPage by remember { mutableIntStateOf(store.readerPage) }
    var ttsProvider by remember { mutableIntStateOf(store.ttsProvider) }
    var ttsApiKey by remember { mutableStateOf(store.ttsApiKey) }
    var ttsVoice by remember { mutableStateOf(store.ttsVoice) }

    var showImport by remember { mutableStateOf(false) }
    var showNetImport by remember { mutableStateOf(false) }
    var showEngine by remember { mutableStateOf(false) }
    var showSourceSwitch by remember { mutableStateOf(false) }
    var pendingDeleteBook by remember { mutableStateOf<ShelfBook?>(null) }
    var pendingDeleteSource by remember { mutableStateOf<String?>(null) }

    fun importSourceText(text: String) {
        scope.launch {
            val input = text.trim()
            // 网络导入面板给的是订阅地址，必须先把它拉下来再按 JSON 解析。
            val isUrl = input.startsWith("http://", true) || input.startsWith("https://", true)
            val parsed = withContext(Dispatchers.IO) {
                if (isUrl) NovelApi.fetchSourceSubscription(input) else NovelApi.parseSources(input)
            }
            val incoming = if (parsed.message.startsWith("SUBSCRIBE:")) {
                val urls = parsed.message.removePrefix("SUBSCRIBE:").split("\n").filter { it.isNotBlank() }
                withContext(Dispatchers.IO) {
                    urls.flatMap { url -> runCatching { NovelApi.fetchSourceSubscription(url).sources }.getOrDefault(emptyList()) }
                }
            } else parsed.sources
            if (incoming.isEmpty()) {
                toast(context, parsed.message.ifBlank { "没有导入有效书源" })
                return@launch
            }
            val result = store.importSources(incoming)
            sources = store.sources()
            showImport = false
            showNetImport = false
            toast(context, "导入完成：新增 ${result.added}，更新 ${result.updated}")
        }
    }

    val sourcePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        // 书源文件可能有好几 MB，之前在回调里同步读完整个文件（主线程），
        // 组合外的 IO 也会卡住首帧。改到 IO 线程读。
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }.getOrNull().orEmpty()
            }
            if (text.isBlank()) toast(context, "文件读取失败") else importSourceText(text)
        }
    }

    fun runSearch() {
        val key = query.trim()
        if (key.isBlank()) return
        val enabled = store.enabledSources()
        if (enabled.isEmpty()) {
            toast(context, "先到「书源」导入并启用至少一个书源")
            return
        }
        searching = true
        results = emptyList()
        scope.launch {
            val found = withContext(Dispatchers.IO) {
                enabled.map { src ->
                    async(Dispatchers.IO) { runCatching { NovelApi.search(src, key) }.getOrDefault(emptyList()) }
                }.awaitAll().flatten()
            }
            results = found.distinctBy { it.bookUrl }.sortedBy { it.name }
            searching = false
            if (found.isEmpty()) toast(context, "没有搜到书，换个关键词或书源试试")
        }
    }

    fun openBook(book: NovelBook) {
        detail = book
        val cached = store.findBook(book.key)
        chapters = cached?.chapters.orEmpty()
        if (chapters.isNotEmpty()) return
        detailLoading = true
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val src = store.findSource(book.sourceUrl) ?: return@withContext book to emptyList()
                val info = runCatching { NovelApi.bookInfo(src, book) }.getOrDefault(book)
                val list = runCatching { NovelApi.toc(src, info) }.getOrDefault(emptyList())
                info to list
            }
            detail = loaded.first
            chapters = loaded.second
            shelf = store.putBook(loaded.first, loaded.second, 0)
            detailLoading = false
        }
    }

    /** 从阅读页 / 目录 / 书籍详情都能进正文；详情进来时 reading 还是空的。 */
    fun openChapter(index: Int, entry: ShelfBook? = null) {
        val book = entry ?: reading ?: detail?.let { d ->
            store.findBook(d.key) ?: store.putBook(d, chapters, 0).let { store.findBook(d.key) }
        } ?: return
        if (index !in book.chapters.indices) return
        readIndex = index
        readLoading = true
        showToc = false
        shelf = store.updateProgress(book.book.key, index)
        reading = store.findBook(book.book.key) ?: book
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                val src = store.findSource(book.book.sourceUrl)
                    ?: return@withContext "这个书源已经被删除，无法获取正文"
                runCatching { NovelApi.content(src, book.chapters[index], book.book.tocUrl) }
                    .getOrDefault("正文获取失败，换个章节试试")
            }
            readText = text
            readLoading = false
        }
    }

    /** 下载当前章节到「下载 / box / 小说」，走 MediaStore，兼容 Android 10+。 */
    fun downloadCurrentChapter() {
        val entry = reading ?: return
        val chapter = entry.chapters.getOrNull(readIndex) ?: return
        val safe = { s: String -> s.replace(UNSAFE_FS_NAME, "_").take(60) }
        val display = "${safe(entry.book.name)}-${readIndex + 1}-${safe(chapter.title)}.txt"
        val body = "${entry.book.name}\n${chapter.title}\n\n${readText}"
        val saved = runCatching {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Downloads.DISPLAY_NAME, display)
                    put(android.provider.MediaStore.Downloads.MIME_TYPE, "text/plain")
                    put(android.provider.MediaStore.Downloads.RELATIVE_PATH, "Download/box/novel")
                }
                val uri = context.contentResolver.insert(
                    android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values,
                ) ?: return@runCatching false
                context.contentResolver.openOutputStream(uri)?.use { it.write(body.toByteArray()) }
                    ?: return@runCatching false
            } else {
                val dir = File("/sdcard/Download/box/novel")
                dir.mkdirs()
                File(dir, display).writeText(body)
            }
            true
        }.getOrDefault(false)
        toast(context, if (saved) "已下载到 下载/box/novel" else "下载失败，请检查存储权限")
    }

    /** 朗读：在线引擎先合成音频，系统 TTS 直接读文本，然后显示悬浮朗读条。 */
    fun startAudioMode() {
        val entry = reading ?: return
        val chapter = entry.chapters.getOrNull(readIndex) ?: return
        val content = readText
        if (content.isBlank()) {
            toast(context, "正文还没加载好")
            return
        }
        scope.launch {
            var path: String? = null
            if (ttsProvider != 0) {
                val bytes = withContext(Dispatchers.IO) {
                    NovelTts.synthesize(ttsProvider, ttsApiKey, ttsVoice, content)
                }
                if (bytes == null) {
                    toast(context, "朗读失败，请检查 API Key / 音色设置")
                    return@launch
                }
                val ext = if (ttsProvider == 1) "wav" else "mp3"
                val file = File(context.cacheDir, "novel_tts.$ext")
                file.writeBytes(bytes)
                path = file.absolutePath
            }
            NovelReadPlayer.setContext(entry.book.key, readIndex, content)
            NovelReadPlayer.play(
                context,
                path,
                content,
                chapter.title.ifBlank { "第 ${readIndex + 1} 章" },
                entry.book.name,
            )
        }
    }

    // 只有悬浮条的上一章/下一章触发的换章才重新合成；重进页面不刷新
    LaunchedEffect(readIndex, readText, readLoading) {
        if (pendingAudioRestart && !readLoading && readText.isNotBlank()) {
            pendingAudioRestart = false
            startAudioMode()
        }
    }

    // 进入小说页时恢复正在朗读的书与章节；悬浮条在整个 App 层，事件在这里接住
    LaunchedEffect(Unit) {
        val ctx = NovelReadPlayer.state.value
        if (ctx.audioActive && ctx.currentBookKey.isNotBlank()) {
            store.findBook(ctx.currentBookKey)?.let { entry ->
                reading = entry
                readIndex = ctx.currentChapterIndex.coerceIn(0, entry.chapters.lastIndex)
                // 直接复用缓存正文，不重新请求，朗读进度与高亮保持连续
                readText = ctx.currentText
                if (readText.isBlank()) {
                    // 缓存丢失时兜底取一次正文，避免跳回来一片空白
                    openChapter(readIndex, entry)
                } else {
                    readLoading = false
                }
            }
        }
        NovelReadPlayer.chapterEvents.collect { delta ->
            val state = NovelReadPlayer.state.value
            if (reading == null && state.audioActive) {
                store.findBook(state.currentBookKey)?.let { entry ->
                    reading = entry
                    readIndex = state.currentChapterIndex.coerceIn(0, entry.chapters.lastIndex)
                }
            }
            val target = readIndex + delta
            if (reading != null && target in reading!!.chapters.indices) {
                pendingAudioRestart = true
                openChapter(target)
            }
        }
    }

    /** 换源：在选中的书源里按书名重新搜索，命中后直接打开那本书。 */
    fun openShelfBook(entry: ShelfBook) {
        if (entry.chapters.isEmpty()) {
            // 没有目录就先去详情页刷新，避免进到空白阅读页
            detail = entry.book
            chapters = emptyList()
            return
        }
        reading = entry
        readIndex = entry.chapterIndex.coerceIn(0, entry.chapters.lastIndex)
        openChapter(readIndex, entry)
    }

    fun switchSource(url: String) {
        scope.launch {
            val src = store.findSource(url) ?: return@launch
            val title = reading?.book?.name.orEmpty().ifBlank { detail?.name.orEmpty() }
            val match = withContext(Dispatchers.IO) {
                val found = runCatching { NovelApi.search(src, title) }.getOrDefault(emptyList())
                found.firstOrNull { it.name.contains(title, ignoreCase = true) } ?: found.firstOrNull()
            }
            showSourceSwitch = false
            if (match == null) {
                toast(context, "这个书源没搜到《$title》")
            } else {
                reading = null
                detail = null
                openBook(match)
            }
        }
    }

    BackHandler {
        when {
            reading != null -> reading = null
            detail != null -> detail = null
            else -> onBack()
        }
    }

    when {
        reading != null -> {
            NovelReaderPage(
                book = reading!!,
                index = readIndex,
                text = readText,
                loading = readLoading,
                fontSize = fontSize,
                lineSpacing = lineSpacing,
                readerTheme = readerTheme,
                readerPage = readerPage,
                onFontSize = { fontSize = it; store.fontSize = it },
                onLineSpacing = { lineSpacing = it; store.lineSpacing = it },
                onTheme = { readerTheme = it; store.readerTheme = it },
                onPageMode = { readerPage = it; store.readerPage = it },
                onBack = { reading = null },
                onToc = { showToc = true },
                onPrev = { openChapter(readIndex - 1) },
                onNext = { openChapter(readIndex + 1) },
                onReload = { openChapter(readIndex) },
                onJump = { openChapter(it) },
                onSwitchSource = { showSourceSwitch = true },
                onDownload = { downloadCurrentChapter() },
                onEngine = { showEngine = true },
                onSpeak = { startAudioMode() },
                audioActive = audioState.audioActive,
                highlightStart = audioState.highlightStart,
                highlightEnd = audioState.highlightEnd,
            )
            if (showToc) {
                PrismModalSheet(onDismissRequest = { showToc = false }, skipPartiallyExpanded = true) {
                    PrismSheetHeader(title = "目录", subtitle = "共 ${reading!!.chapters.size} 章，当前第 ${readIndex + 1} 章")
                    ChapterList(
                        chapters = reading!!.chapters,
                        current = readIndex,
                        modifier = Modifier.heightIn(max = 480.dp),
                        onClick = { openChapter(it) },
                    )
                }
            }

        }

        detail != null -> {
            DetailScreen(
                book = detail!!,
                chapters = chapters,
                loading = detailLoading,
                sourceName = sources.firstOrNull { it.url == detail!!.sourceUrl }?.name.orEmpty(),
                onBack = { detail = null },
                onRead = {
                    val entry = store.findBook(detail!!.key)
                    if (entry == null || entry.chapters.isEmpty()) {
                        toast(context, "还没有取到目录，点右上角刷新试试")
                    } else {
                        openChapter(entry.chapterIndex, entry)
                    }
                },
                onChapter = { openChapter(it, store.findBook(detail!!.key)) },
                onRefresh = {
                    detailLoading = true
                    scope.launch {
                        val list = withContext(Dispatchers.IO) {
                            val src = store.findSource(detail!!.sourceUrl)
                            val info = src?.let { runCatching { NovelApi.bookInfo(it, detail!!) }.getOrDefault(detail!!) } ?: detail!!
                            src?.let { NovelApi.toc(it, info) }.orEmpty()
                        }
                        chapters = list
                        shelf = store.putBook(detail!!, list, 0)
                        detailLoading = false
                    }
                },
            )
        }

        else -> {
            PrismScaffold(
                title = "小说",
                subtitle = "书源阅读，书架 ${shelf.size} 本",
                actions = {
                    PrismBarButton(onClick = { tab = 2; showImport = true }) {
                        MochiLucideIcon(
                            name = "plus",
                            contentDescription = "导入书源",
                            tint = colors.onSurface,
                            size = 22.dp,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                },
            ) { padding ->
                BoxSwipeTabs(
                    options = listOf("书架", "搜索", "书源"),
                    selected = tab,
                    onSelect = { tab = it },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = padding.calculateTopPadding() + 8.dp),
                    pageModifier = Modifier.fillMaxSize(),
                ) { page ->
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 32.dp),
                    ) {
                        when (page) {
                            0 -> shelfTab(
                                shelf = shelfSorted,
                                onOpen = { openShelfBook(it) },
                                onDelete = { pendingDeleteBook = it },
                                onGoSearch = { tab = 1 },
                            )
                            1 -> searchTab(
                                query = query,
                                onQuery = { query = it },
                                searching = searching,
                                results = results,
                                onSearch = { runSearch() },
                                onOpen = { openBook(it) },
                            )
                            else -> sourcesTab(
                                sources = sources,
                                onImport = { showImport = true },
                                onNetImport = { showNetImport = true },
                                onPickFile = { sourcePicker.launch(arrayOf("*/*")) },
                                onToggle = { url, enabled -> sources = store.setSourceEnabled(url, enabled) },
                                onDelete = { pendingDeleteSource = it },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showImport) {
        ImportSheet(
            onDismiss = { showImport = false },
            onImport = { importSourceText(it) },
            onPickFile = { sourcePicker.launch(arrayOf("*/*")) },
            onNetwork = { showNetImport = true },
        )
    }
    if (showNetImport) {
        NetworkImportSheet(
            onDismiss = { showNetImport = false },
            onSubmit = { importSourceText(it) },
        )
    }
    if (showEngine) {
        EngineSheet(
            provider = ttsProvider,
            apiKey = ttsApiKey,
            voice = ttsVoice,
            onProvider = { ttsProvider = it; store.ttsProvider = it },
            onKey = { ttsApiKey = it; store.ttsApiKey = it },
            onVoice = { ttsVoice = it; store.ttsVoice = it },
            onDismiss = { showEngine = false },
        )
    }
    if (showSourceSwitch) {
        SourceSwitchSheet(
            sources = sources,
            currentUrl = reading?.book?.sourceUrl ?: detail?.sourceUrl.orEmpty(),
            onDismiss = { showSourceSwitch = false },
            onSelect = { switchSource(it) },
        )
    }
    pendingDeleteBook?.let { item ->
        PrismAlert(
            title = "从书架移除",
            message = "「${item.book.name}」的阅读进度也会一起删除，书源不受影响。",
            onDismiss = { pendingDeleteBook = null },
            confirmText = "移除",
            destructive = true,
            onConfirm = {
                shelf = store.removeBook(item.book.key)
                pendingDeleteBook = null
            },
        )
    }
    pendingDeleteSource?.let { url ->
        PrismAlert(
            title = "删除书源",
            message = sources.firstOrNull { it.url == url }?.name.orEmpty(),
            onDismiss = { pendingDeleteSource = null },
            confirmText = "删除",
            destructive = true,
            onConfirm = {
                sources = store.removeSource(url)
                pendingDeleteSource = null
            },
        )
    }
}

// ---------------------------------------------------------------- 三个页签

private fun LazyListScope.shelfTab(
    shelf: List<ShelfBook>,
    onOpen: (ShelfBook) -> Unit,
    onDelete: (ShelfBook) -> Unit,
    onGoSearch: () -> Unit,
) {
    if (shelf.isEmpty()) {
        item {
            BoxEmptyState(
                title = "书架还是空的",
                message = "去「搜索」找一本书，或从书源导入开始阅读",
                action = { PrismButton(text = "去搜索", onClick = onGoSearch) },
            )
        }
        return
    }
    item { PrismSectionHeader("最近阅读") }
    // 排序由调用方算好传进来（[LazyListScope] 不是组合上下文，不能用 remember）：
    // 之前排序写在 itemsIndexed 的参数里，每次重组都要重排一遍整架书。
    itemsIndexed(shelf, key = { _, it -> it.book.key }) { _, item ->
        ShelfCard(item, onOpen = { onOpen(item) }, onLongClick = { onDelete(item) })
    }
}

private fun LazyListScope.searchTab(
    query: String,
    onQuery: (String) -> Unit,
    searching: Boolean,
    results: List<NovelBook>,
    onSearch: () -> Unit,
    onOpen: (NovelBook) -> Unit,
) {
    item {
        PrismSearchField(
            value = query,
            onValueChange = onQuery,
            placeholder = "输入书名或作者，回车搜索所有启用的书源",
            onSearch = { if (query.isNotBlank() && !searching) onSearch() },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )
    }
    if (searching) {
        item { BoxLoadingHint("正在请求各个书源…") }
    } else if (results.isEmpty()) {
        item { BoxEmptyState(title = "没有结果", message = "换个关键词，或先导入几个小说书源") }
    } else {
        item { PrismSectionHeader("找到 ${results.size} 本") }
        itemsIndexed(results, key = { _, it -> it.bookUrl }) { i, book ->
            PrismCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .combinedClickable(onClick = { onOpen(book) }),
                padding = PaddingValues(16.dp),
                radius = PrismCorners.card,
            ) {
                Text(book.name, style = PrismType.Headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                Text(
                    listOf(book.author, book.lastChapter).filter { it.isNotBlank() }.joinToString(" · ")
                        .ifBlank { "作者未知" },
                    style = PrismType.Footnote,
                    color = LocalPrismColors.current.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (book.intro.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        book.intro,
                        style = PrismType.Footnote,
                        color = LocalPrismColors.current.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    book.sourceName.ifBlank { book.sourceUrl },
                    style = PrismType.Caption1,
                    color = LocalPrismColors.current.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun LazyListScope.sourcesTab(
    sources: List<com.bacosta.d.box.novel.NovelSource>,
    onImport: () -> Unit,
    onNetImport: () -> Unit,
    onPickFile: () -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onDelete: (String) -> Unit,
) {
    item {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            Text(
                "书源沿用阅读（Legado）的 JSON 格式：粘贴 JSON、导入本地文件或填写网络订阅地址。",
                style = PrismType.Footnote,
                color = LocalPrismColors.current.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrismTonalButton(text = "粘贴 / 文件", onClick = onImport, modifier = Modifier.weight(1f))
                PrismTonalButton(text = "网络导入", onClick = onNetImport, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(4.dp))
            PrismTonalButton(text = "从文件导入书源 JSON", onClick = onPickFile, modifier = Modifier.fillMaxWidth())
        }
    }
    if (sources.isEmpty()) {
        item { BoxEmptyState(title = "还没有书源", message = "导入一个书源 JSON，就能搜索并阅读小说") }
    } else {
        item { PrismSectionHeader("已导入 ${sources.size} 个书源") }
        itemsIndexed(sources, key = { _, it -> it.url }) { i, source ->
            PrismCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                padding = PaddingValues(14.dp),
                radius = PrismCorners.card,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(source.name, style = PrismType.Headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            listOf(source.group, source.url).filter { it.isNotBlank() }.joinToString(" · "),
                            style = PrismType.Footnote,
                            color = LocalPrismColors.current.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    PrismSwitch(
                        checked = source.enabled,
                        onCheckedChange = { onToggle(source.url, it) },
                    )
                    MochiLucideIcon(
                        name = "trash",
                        contentDescription = "删除书源",
                        tint = LocalPrismColors.current.onSurfaceVariant,
                        size = 22.dp,
                        modifier = Modifier
                            .size(22.dp)
                            .combinedClickable(onClick = { onDelete(source.url) }),
                    )
                }
            }
        }
    }
}

@Composable
private fun ShelfCard(item: ShelfBook, onOpen: () -> Unit, onLongClick: () -> Unit) {
    val colors = LocalPrismColors.current
    PrismCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .combinedClickable(onClick = onOpen, onLongClick = onLongClick),
        padding = PaddingValues(16.dp),
        radius = PrismCorners.card,
    ) {
        Text(item.book.name, style = PrismType.Headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(6.dp))
        val chapter = item.chapters.getOrNull(item.chapterIndex)
        Text(
            listOf(item.book.author, chapter?.title.orEmpty()).filter { it.isNotBlank() }.joinToString(" · ")
                .ifBlank { "还没有目录" },
            style = PrismType.Footnote,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (item.chapters.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                "读到第 ${item.chapterIndex + 1} / ${item.chapters.size} 章",
                style = PrismType.Caption1,
                color = colors.primary,
            )
        }
    }
}

// ---------------------------------------------------------------- 详情 / 阅读

@Composable
private fun DetailScreen(
    book: NovelBook,
    chapters: List<NovelChapter>,
    loading: Boolean,
    sourceName: String,
    onBack: () -> Unit,
    onRead: () -> Unit,
    onChapter: (Int) -> Unit,
    onRefresh: () -> Unit,
) {
    val colors = LocalPrismColors.current
    PrismScaffold(
        title = "书籍详情",
        leading = {
            MochiLucideIcon(
                name = "arrow-left",
                contentDescription = "返回",
                tint = colors.onSurface,
                size = 22.dp,
            )
        },
        leadingOnClick = onBack,
        actions = {
            PrismBarButton(onClick = onRefresh) {
                MochiLucideIcon(
                    name = "rotate-cw",
                    contentDescription = "刷新目录",
                    tint = colors.onSurface,
                    size = 22.dp,
                    modifier = Modifier.size(20.dp),
                )
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text(book.name, style = PrismType.Title2, color = colors.onSurface)
                Spacer(Modifier.height(4.dp))
                Text(
                    listOf(book.author, book.kind, sourceName).filter { it.isNotBlank() }.joinToString(" · "),
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                )
                if (book.lastChapter.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text("最新：${book.lastChapter}", style = PrismType.Footnote, color = colors.onSurfaceVariant)
                }
                if (book.intro.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(book.intro, style = PrismType.Subheadline, color = colors.onSurfaceVariant)
                }
                Spacer(Modifier.height(12.dp))
                PrismButton(text = if (chapters.isEmpty()) "开始阅读" else "继续阅读", onClick = onRead)
            }
            if (loading) {
                item { BoxLoadingHint("正在取书籍信息和目录…") }
            } else if (chapters.isEmpty()) {
                item {
                    BoxEmptyState(
                        title = "没有取到目录",
                        message = "这个书源的目录规则可能不兼容，换一个书源试试",
                    )
                }
            } else {
                item { PrismSectionHeader("目录（${chapters.size} 章）") }
                itemsIndexed(chapters, key = { _, it -> it.url }) { i, chapter ->
                    PrismCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(onClick = { onChapter(i) }),
                        padding = PaddingValues(14.dp),
                        radius = PrismCorners.sm,
                    ) {
                        Text(
                            "${i + 1}. ${chapter.title.ifBlank { "第 ${i + 1} 章" }}",
                            style = PrismType.Subheadline,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** 应用层的朗读悬浮条：开始/暂停、上下章、速度 ±0.1，可收起成小胶囊。 */
@Composable
fun FloatingReadBar(
    state: com.bacosta.d.box.novel.NovelReadPlayer.State,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onToggle: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onSlower: () -> Unit,
    onFaster: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPrismColors.current
    Box(
        modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(
                start = if (expanded) 16.dp else 0.dp,
                end = if (expanded) 16.dp else 0.dp,
                top = if (expanded) 12.dp else 8.dp,
                // 收起时抬到 box 底栏上方，避免遮住 dock
                bottom = if (expanded) 12.dp else 84.dp,
            ),
        contentAlignment = if (expanded) Alignment.BottomCenter else Alignment.BottomEnd,
    ) {
        if (expanded) {
            PrismGlassSurface(
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .background(colors.surface.copy(alpha = 0.55f), CircleShape)
                    .shadow(10.dp, CircleShape),
            ) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PrismBarButton(onClick = onPrev) {
                        MochiLucideIcon(
                            name = "arrow-left",
                            contentDescription = "上一章",
                            tint = colors.onSurface,
                            size = 22.dp,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    PrismBarButton(onClick = onToggle) {
                        MochiLucideIcon(
                            name = if (state.playing) "pause" else "play",
                            contentDescription = if (state.playing) "暂停" else "开始",
                            tint = colors.primary,
                            size = 22.dp,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                    PrismBarButton(onClick = onNext) {
                        MochiLucideIcon(
                            name = "arrow-right",
                            contentDescription = "下一章",
                            tint = colors.onSurface,
                            size = 22.dp,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PrismBarButton(onClick = onSlower) {
                            Text("−", color = colors.onSurface, style = PrismType.Title3)
                        }
                        Text("${String.format(Locale.ROOT, "%.1f", state.speed)}x", style = PrismType.Footnote, color = colors.onSurface)
                        PrismBarButton(onClick = onFaster) {
                            Text("+", color = colors.onSurface, style = PrismType.Title3)
                        }
                    }
                    PrismBarButton(onClick = onClose) {
                        Text("✕", color = colors.onSurfaceVariant, style = PrismType.Subheadline)
                    }
                    PrismBarButton(onClick = onToggleExpanded) {
                        MochiLucideIcon(
                            name = "chevron-down",
                            contentDescription = "收起",
                            tint = colors.onSurfaceVariant,
                            size = 22.dp,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        } else {
            // 收起：紧贴右侧屏幕，一个暂停键 + 一个展开指示器
            PrismGlassSurface(
                shape = RoundedCornerShape(
                    topStart = 20.dp,
                    bottomStart = 20.dp,
                    topEnd = 0.dp,
                    bottomEnd = 0.dp,
                ),
                modifier = Modifier
                    .size(width = 92.dp, height = 52.dp)
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            colors.surface.copy(alpha = 0.42f),
                            RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp, topEnd = 0.dp, bottomEnd = 0.dp),
                        ),
                ) {
                    Row(
                        Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        PrismBarButton(onClick = onToggle) {
                            MochiLucideIcon(
                                name = if (state.playing) "pause" else "play",
                                contentDescription = if (state.playing) "暂停" else "播放",
                                tint = colors.primary,
                                size = 22.dp,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                        PrismBarButton(onClick = onToggleExpanded) {
                            MochiLucideIcon(
                                name = "arrow-left",
                                contentDescription = "展开朗读底栏",
                                tint = colors.onSurfaceVariant,
                                size = 22.dp,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChapterList(
    chapters: List<NovelChapter>,
    current: Int,
    modifier: Modifier = Modifier,
    onClick: (Int) -> Unit,
) {
    val colors = LocalPrismColors.current
    LazyColumn(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        itemsIndexed(chapters, key = { _, it -> it.url }) { i, chapter ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .combinedClickable(onClick = { onClick(i) })
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(6.dp)
                        .background(if (i == current) colors.primary else Color.Transparent, CircleShape),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    "${i + 1}. ${chapter.title.ifBlank { "第 ${i + 1} 章" }}",
                    style = PrismType.Subheadline,
                    color = if (i == current) colors.primary else colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ImportSheet(
    onDismiss: () -> Unit,
    onImport: (String) -> Unit,
    onPickFile: () -> Unit,
    onNetwork: () -> Unit,
) {
    var text by remember { mutableStateOf("") }
    val context = LocalContext.current
    PrismModalSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        PrismSheetHeader(title = "导入书源", subtitle = "粘贴 Legado 书源 JSON（对象或数组）")
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
            MochiTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = "书源 JSON",
                singleLine = false,
                maxLines = 6,
                clearButton = false,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrismTonalButton(
                    text = "剪贴板",
                    onClick = { readNovelClipboard(context)?.let { text = it } },
                    modifier = Modifier.weight(1f),
                )
                PrismTonalButton(text = "本地文件", onClick = onPickFile, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            PrismTonalButton(text = "改用网络订阅地址", onClick = onNetwork, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(12.dp))
            PrismButton(text = "导入", enabled = text.isNotBlank(), onClick = { onImport(text) }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun NetworkImportSheet(onDismiss: () -> Unit, onSubmit: (String) -> Unit) {
    var url by remember { mutableStateOf("") }
    val context = LocalContext.current
    PrismModalSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        PrismSheetHeader(title = "网络导入书源", subtitle = "填写返回书源 JSON 的 http(s) 地址")
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
            MochiTextField(
                value = url,
                onValueChange = { url = it },
                placeholder = "书源订阅地址",
                leading = { MochiLucideIcon(
                    name = "link",
                    size = 22.dp,
                    contentDescription = null,
                ) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { if (url.isNotBlank()) onSubmit(url.trim()) }),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            PrismTonalButton(text = "从剪贴板粘贴", onClick = { readNovelClipboard(context)?.let { url = it } }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(12.dp))
            PrismButton(text = "导入", enabled = url.isNotBlank(), onClick = { onSubmit(url.trim()) }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun EngineSheet(
    provider: Int,
    apiKey: String,
    voice: String,
    onProvider: (Int) -> Unit,
    onKey: (String) -> Unit,
    onVoice: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    PrismModalSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        PrismSheetHeader(title = "朗读引擎", subtitle = "填入 API Key 即可用内置 MiMoTTS / SeedTTS 朗读，密钥只存在本机")
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("系统", "MiMoTTS", "SeedTTS").forEachIndexed { i, name ->
                    PrismChip(text = name, selected = provider == i, onClick = { onProvider(i) })
                }
            }
            Spacer(Modifier.height(12.dp))
            if (provider == 1) {
                Text("默认音色 mimo_default，也可填 default_zh / Mia 等", style = PrismType.Footnote, color = LocalPrismColors.current.onSurfaceVariant)
            } else if (provider == 2) {
                Text("默认音色 zh_female_vv_uranus_bigtts，可填火山音色库 ID", style = PrismType.Footnote, color = LocalPrismColors.current.onSurfaceVariant)
            }
            if (provider != 0) {
                Spacer(Modifier.height(10.dp))
                MochiTextField(
                    value = apiKey,
                    onValueChange = onKey,
                    placeholder = "API Key",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                MochiTextField(
                    value = voice,
                    onValueChange = onVoice,
                    placeholder = "音色 ID（可留空）",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(16.dp))
            PrismButton(text = "完成", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun SourceSwitchSheet(
    sources: List<NovelSource>,
    currentUrl: String,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    val candidates = sources.filter { it.enabled && it.url != currentUrl }
    PrismModalSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        PrismSheetHeader(title = "换源", subtitle = "按书名在其它书源里重新搜索，命中后直接打开")
        if (candidates.isEmpty()) {
            BoxEmptyState(title = "没有可换的书源", message = "先到「书源」导入并启用更多书源")
        } else {
            LazyColumn(
                Modifier.fillMaxWidth().heightIn(max = 420.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(candidates, key = { _, it -> it.url }) { _, source ->
                    PrismCard(
                        modifier = Modifier.fillMaxWidth().clickable { onSelect(source.url) },
                        padding = PaddingValues(14.dp),
                        radius = PrismCorners.sm,
                    ) {
                        Text(source.name, style = PrismType.Subheadline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            source.group.ifBlank { source.url },
                            style = PrismType.Caption1,
                            color = LocalPrismColors.current.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

private fun readNovelClipboard(context: Context): String? = runCatching {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    manager?.primaryClip?.getItemAt(0)?.text?.toString()
}.getOrNull()
