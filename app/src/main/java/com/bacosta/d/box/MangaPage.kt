package com.bacosta.d.box

import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxFiles
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismSheetHeader
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

private data class MangaEntry(
    val id: String,
    val name: String,
    val kind: String, // zip / folder
    val path: String = "",
    val treeUri: String = "",
    val pageCount: Int = 0,
    val lastPage: Int = 0,
)

internal sealed interface MangaPageRef {
    data class ZipPage(val name: String) : MangaPageRef
    data class UriPage(val uri: Uri) : MangaPageRef
    data class RemotePage(
        val url: String,
        val referer: String = "",
        val headers: Map<String, String> = emptyMap(),
    ) : MangaPageRef
}

private class MangaStore(context: Context) {
    private val sp = context.applicationContext
        .getSharedPreferences("box_manga", Context.MODE_PRIVATE)

    fun list(): List<MangaEntry> = runCatching {
        val arr = JSONArray(sp.getString("items", "[]"))
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    MangaEntry(
                        id = o.optString("id"),
                        name = o.optString("name"),
                        kind = o.optString("kind"),
                        path = o.optString("path"),
                        treeUri = o.optString("treeUri"),
                        pageCount = o.optInt("pageCount"),
                        lastPage = o.optInt("lastPage"),
                    ),
                )
            }
        }
    }.getOrDefault(emptyList())

    fun save(list: List<MangaEntry>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject()
                    .put("id", it.id)
                    .put("name", it.name)
                    .put("kind", it.kind)
                    .put("path", it.path)
                    .put("treeUri", it.treeUri)
                    .put("pageCount", it.pageCount)
                    .put("lastPage", it.lastPage),
            )
        }
        sp.edit().putString("items", arr.toString()).apply()
    }

    fun sources(): List<MangaSource> =
        MangaSourceCodec.parseStored(sp.getString("sources", null))

    fun saveSources(list: List<MangaSource>) {
        sp.edit().putString("sources", MangaSourceCodec.encode(list)).apply()
    }
}

private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "avif")

private fun isImageName(name: String): Boolean =
    name.substringAfterLast('.', "").lowercase(Locale.US) in IMAGE_EXT

private fun naturalOrder(a: String, b: String): Int {
    val ra = Regex("""(\d+)""").replace(a) { "%08d".format(it.value.toLongOrNull() ?: 0L) }
    val rb = Regex("""(\d+)""").replace(b) { "%08d".format(it.value.toLongOrNull() ?: 0L) }
    return ra.compareTo(rb, ignoreCase = true)
}

private object MangaPages {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = maxOf(1, value.byteCount)
    }

    fun zipPages(file: File): List<MangaPageRef.ZipPage> = runCatching {
        ZipFile(file).use { zip ->
            zip.entries().asSequence()
                .filter { !it.isDirectory && !it.name.startsWith("__MACOSX") && isImageName(it.name) }
                .map { it.name }
                .toList()
                .sortedWith(::naturalOrder)
                .map { MangaPageRef.ZipPage(it) }
        }
    }.getOrDefault(emptyList())

    fun folderPages(context: Context, treeUri: Uri): List<MangaPageRef.UriPage> {
        return runCatching {
            val rootId = DocumentsContract.getTreeDocumentId(treeUri)
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootId)
            val resolver = context.contentResolver
            val out = ArrayList<Pair<String, Uri>>()
            resolver.query(
                children,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                ),
                null,
                null,
                null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0)
                    val name = c.getString(1) ?: continue
                    val mime = c.getString(2).orEmpty()
                    if (mime.startsWith("image/") || isImageName(name)) {
                        out.add(name to DocumentsContract.buildDocumentUriUsingTree(treeUri, id))
                    }
                }
            }
            out.sortedWith { a, b -> naturalOrder(a.first, b.first) }.map { MangaPageRef.UriPage(it.second) }
        }.getOrDefault(emptyList())
    }

    fun load(
        context: Context,
        ref: MangaPageRef,
        zip: ZipFile?,
        maxWidth: Int,
    ): Bitmap? {
        val key = when (ref) {
            is MangaPageRef.ZipPage -> "${zip?.name}#${ref.name}"
            is MangaPageRef.UriPage -> ref.uri.toString()
            is MangaPageRef.RemotePage -> "remote:$maxWidth:${ref.url}"
        }
        cache.get(key)?.let { return it }
        val bitmap = runCatching {
            if (ref is MangaPageRef.RemotePage) {
                decodeRemote(
                    MangaHttp.bytes(ref.url, ref.referer, ref.headers),
                    maxWidth,
                )
            } else {
                val open: () -> java.io.InputStream? = when (ref) {
                    is MangaPageRef.ZipPage -> {
                        { zip?.getEntry(ref.name)?.let { e -> runCatching { zip.getInputStream(e) }.getOrNull() } }
                    }
                    is MangaPageRef.UriPage -> {
                        { runCatching { context.contentResolver.openInputStream(ref.uri) }.getOrNull() }
                    }
                }
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                open()?.use { BitmapFactory.decodeStream(it, null, bounds) }
                val w = bounds.outWidth
                if (w <= 0) return@runCatching null
                var sample = 1
                while (w / sample > maxWidth) sample *= 2
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                open()?.use { BitmapFactory.decodeStream(it, null, opts) }
            }
        }.getOrNull()
        if (bitmap != null) cache.put(key, bitmap)
        return bitmap
    }

    private fun decodeRemote(bytes: ByteArray, maxWidth: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val w = bounds.outWidth
        if (w <= 0) return null
        var sample = 1
        while (w / sample > maxWidth) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }
}

@Composable
fun MangaPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    val store = remember { MangaStore(context) }
    var library by remember { mutableStateOf<List<MangaEntry>>(emptyList()) }
    var opened by remember { mutableStateOf<MangaEntry?>(null) }
    var busy by remember { mutableStateOf(false) }
    var mode by remember { mutableIntStateOf(0) }
    // 书源表也要解析整份 JSON（规则比较多），同样放 IO 线程读。
    var sources by remember { mutableStateOf<List<MangaSource>>(emptyList()) }
    var sourceId by remember { mutableStateOf(sources.firstOrNull()?.id.orEmpty()) }
    var sourceRevision by remember { mutableIntStateOf(0) }
    val source = sources.firstOrNull { it.id == sourceId } ?: sources.firstOrNull()
    var showManageSources by remember { mutableStateOf(false) }
    var showImportSource by remember { mutableStateOf(false) }
    var showNetworkSource by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var submittedQuery by remember { mutableStateOf("") }
    var remoteList by remember { mutableStateOf<List<RemoteComic>>(emptyList()) }
    var remotePage by remember { mutableIntStateOf(1) }
    var remoteHasMore by remember { mutableStateOf(false) }
    var remoteLoading by remember { mutableStateOf(false) }
    var remoteError by remember { mutableStateOf<String?>(null) }
    var remoteDetail by remember { mutableStateOf<RemoteComicDetail?>(null) }
    var detailLoading by remember { mutableStateOf(false) }
    var remoteReading by remember { mutableStateOf<Pair<RemoteComicDetail, RemoteChapter>?>(null) }
    var remoteRequestId by remember { mutableIntStateOf(0) }
    var detailRequestId by remember { mutableIntStateOf(0) }

    // 书架索引与书源规则都要解析整份 JSON，之前在 remember 里同步解析，
    // 组合期就把主线程占住了。改成 IO 线程读，读完再落到 state。
    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) { store.list() to store.sources() }
        library = loaded.first
        sources = loaded.second
        if (sourceId.isBlank()) sourceId = loaded.second.firstOrNull()?.id.orEmpty()
    }

    fun closeRemoteDetail() {
        detailRequestId++
        remoteDetail = null
        detailLoading = false
    }

    fun applySources(updated: List<MangaSource>, selectedId: String? = null) {
        sources = updated
        store.saveSources(updated)
        sourceId = when {
            selectedId != null -> selectedId
            updated.any { it.id == sourceId } -> sourceId
            else -> updated.firstOrNull()?.id.orEmpty()
        }
        sourceRevision++
    }

    fun mergeSources(current: List<MangaSource>, incoming: List<MangaSource>): List<MangaSource> {
        val map = LinkedHashMap<String, MangaSource>()
        current.forEach { map[it.id] = it }
        incoming.forEach { map[it.id] = it }
        return map.values.toList()
    }

    fun importSourceText(text: String) {
        runCatching { MangaSourceCodec.parseInput(text) }
            .onSuccess { imported ->
                applySources(mergeSources(sources, imported), imported.first().id)
                showImportSource = false
                showManageSources = false
                toast(context, "已添加 ${imported.size} 个网络源")
            }
            .onFailure { toast(context, "添加失败：${it.message ?: "未知错误"}") }
    }

    fun importSourceUrl(url: String) {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { MangaSourceCodec.fetchAndParse(url) }
            }
            result.onSuccess { imported ->
                applySources(mergeSources(sources, imported), imported.first().id)
                showNetworkSource = false
                showManageSources = false
                toast(context, "已添加 ${imported.size} 个网络源")
            }.onFailure {
                toast(context, "网络导入失败：${it.message ?: "未知错误"}")
            }
        }
    }

    /** 把选中的 CBZ/ZIP 复制到应用私有目录，后续翻页可以随机读 zip 条目，不受 URI 授权失效影响。 */
    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null || busy) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val resolver = context.contentResolver
                    val name = queryDisplayName(context, uri) ?: "comic.cbz"
                    val dir = File(context.filesDir, "manga").apply { mkdirs() }
                    val target = File(dir, "${System.currentTimeMillis()}_${BoxFiles.sanitizeName(name)}")
                    resolver.openInputStream(uri)?.use { input ->
                        target.outputStream().use { out -> input.copyTo(out) }
                    } ?: error("无法读取文件")
                    val pages = MangaPages.zipPages(target)
                    if (pages.isEmpty()) {
                        target.delete()
                        error("压缩包里没有找到图片（支持 jpg/png/webp/gif/bmp）")
                    }
                    val entry = MangaEntry(
                        id = "zip_${System.currentTimeMillis()}",
                        name = name.substringBeforeLast('.').ifBlank { "漫画" },
                        kind = "zip",
                        path = target.absolutePath,
                        pageCount = pages.size,
                    )
                    entry
                }
            }
            busy = false
            result.onSuccess { entry ->
                library = listOf(entry) + library
                store.save(library)
                opened = entry
            }.onFailure { toast(context, "打开失败：${it.message ?: "未知错误"}") }
        }
    }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null || busy) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val pages = MangaPages.folderPages(context, uri)
                    if (pages.isEmpty()) error("这个文件夹里没有图片")
                    val label = DocumentsContract.getTreeDocumentId(uri)
                        .substringAfterLast(':').substringAfterLast('/')
                        .ifBlank { "漫画文件夹" }
                    MangaEntry(
                        id = "dir_${System.currentTimeMillis()}",
                        name = label,
                        kind = "folder",
                        treeUri = uri.toString(),
                        pageCount = pages.size,
                    )
                }
            }
            busy = false
            result.onSuccess { entry ->
                library = listOf(entry) + library
                store.save(library)
                opened = entry
            }.onFailure { toast(context, "打开失败：${it.message ?: "未知错误"}") }
        }
    }

    fun runRemoteSearch(nextPage: Int, append: Boolean) {
        if (remoteLoading) return
        val pickedSource = source ?: run {
            remoteList = emptyList()
            remoteError = "请先添加一个网络漫画源"
            return
        }
        val keyword = query.trim()
        val requestId = ++remoteRequestId
        if (nextPage == 1) {
            submittedQuery = keyword
            remoteList = emptyList()
            remoteHasMore = false
            closeRemoteDetail()
        }
        remoteLoading = true
        remoteError = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    if (keyword.isBlank()) MangaRemote.browse(pickedSource, nextPage)
                    else MangaRemote.search(pickedSource, keyword, nextPage)
                }
            }
            if (requestId != remoteRequestId) return@launch
            result.onSuccess { pageResult ->
                remoteList = if (append) remoteList + pageResult.comics else pageResult.comics
                remotePage = nextPage
                remoteHasMore = pageResult.hasMore
                if (remoteList.isEmpty()) remoteError = if (keyword.isBlank()) "暂无内容" else "没有找到「$keyword」相关漫画"
            }.onFailure { error ->
                if (append) {
                    toast(context, "加载更多失败：${error.message ?: "未知错误"}")
                } else {
                    remoteList = emptyList()
                    remoteError = error.message ?: "加载失败"
                }
            }
            remoteLoading = false
        }
    }

    fun openRemoteDetail(comic: RemoteComic) {
        if (detailLoading) return
        val requestId = ++detailRequestId
        detailLoading = true
        remoteDetail = null
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { MangaRemote.detail(comic) } }
            if (requestId != detailRequestId) return@launch
            result.onSuccess {
                remoteDetail = it
                detailLoading = false
            }.onFailure {
                detailLoading = false
                toast(context, "详情加载失败：${it.message ?: "未知错误"}")
            }
        }
    }

    // 切到网络漫画、切换网络源或重新导入源时，默认加载推荐列表
    LaunchedEffect(mode, sourceId, sourceRevision) {
        if (mode != 1) return@LaunchedEffect
        val requestId = ++remoteRequestId
        query = ""
        submittedQuery = ""
        remoteList = emptyList()
        remotePage = 1
        remoteHasMore = false
        remoteError = null
        closeRemoteDetail()
        val picked = source
        if (picked == null) {
            remoteLoading = false
            return@LaunchedEffect
        }
        if (picked.browse == null) {
            remoteLoading = false
            remoteError = "该网络源未配置推荐浏览，请输入关键词搜索"
            return@LaunchedEffect
        }
        remoteLoading = true
        val result = withContext(Dispatchers.IO) { runCatching { MangaRemote.browse(picked, 1) } }
        if (requestId != remoteRequestId) return@LaunchedEffect
        result.onSuccess { pageResult ->
            remoteList = pageResult.comics
            remotePage = 1
            remoteHasMore = pageResult.hasMore
            if (pageResult.comics.isEmpty()) remoteError = "暂无内容"
        }.onFailure { remoteError = it.message ?: "加载失败" }
        remoteLoading = false
    }

    if (opened != null) {
        MangaReader(
            entry = opened!!,
            onBack = { opened = null },
            onProgress = { page ->
                val current = opened ?: return@MangaReader
                val updated = current.copy(lastPage = page)
                opened = updated
                library = library.map { if (it.id == updated.id) updated else it }
                store.save(library)
            },
        )
        return
    }

    remoteReading?.let { (detail, chapter) ->
        RemoteMangaReader(
            detail = detail,
            chapter = chapter,
            onBack = { remoteReading = null },
        )
        return
    }

    val detailOpen = mode == 1 && (detailLoading || remoteDetail != null)

    PrismScaffold(
        title = if (detailOpen) remoteDetail?.title ?: "漫画详情" else "漫画",
        subtitle = if (detailOpen) {
            remoteDetail?.source?.name ?: "网络源"
        } else {
            "本地 CBZ / ZIP · 图片文件夹 · 自定义网络源"
        },
        leading = { BoxBackGlyph() },
        leadingOnClick = {
            if (detailOpen) closeRemoteDetail() else onBack()
        },
        actions = {
            if (mode == 1 && !detailOpen) {
                PrismBarButton(onClick = { showImportSource = true }) {
                    MochiLucideIcon(
                        name = "plus",
                        contentDescription = "添加网络源",
                        tint = colors.onSurface,
                        size = 22.dp,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        },
    ) { padding ->
        if (detailOpen) {
            RemoteMangaDetailView(
                detail = remoteDetail,
                loading = detailLoading,
                padding = padding,
                onBack = { closeRemoteDetail() },
                onOpenChapter = { chapter ->
                    val current = remoteDetail
                    if (current != null) remoteReading = current to chapter
                },
            )
            return@PrismScaffold
        }
        BoxSwipeTabs(
            options = listOf("本地漫画", "网络漫画"),
            selected = mode,
            onSelect = { mode = it },
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding() + 6.dp),
            pageModifier = Modifier.fillMaxSize(),
        ) { page ->
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 40.dp),
            ) {
                if (page == 0) {
                item {
                    PrismCard(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        padding = PaddingValues(14.dp),
                    ) {
                        Text(
                            text = "本地漫画库",
                            style = PrismType.Headline,
                            color = colors.onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "CBZ / ZIP 会复制到应用私有目录，翻页无需再次授权；文件夹保留读取权限。阅读进度自动保存。",
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PrismButton(
                                text = if (busy) "处理中…" else "打开 CBZ/ZIP",
                                onClick = { zipPicker.launch(arrayOf("*/*")) },
                                enabled = !busy,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PrismButton(
                                text = if (busy) "处理中…" else "打开图片文件夹",
                                onClick = { folderPicker.launch(null) },
                                enabled = !busy,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                if (library.isEmpty()) {
                    item {
                        BoxEmptyState(
                            title = "漫画库是空的",
                            message = "选择一个漫画压缩包或装图片的文件夹开始阅读，也可以切到「网络漫画」搜索在线漫画",
                        )
                    }
                } else {
                    item {
                        Text(
                            text = "最近阅读",
                            style = PrismType.SectionTitle,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(start = 20.dp, top = 18.dp, bottom = 6.dp),
                        )
                    }
                    items(library, key = { it.id }) { entry ->
                        val progress = if (entry.pageCount > 0) {
                            "${entry.lastPage + 1}/${entry.pageCount} 页 · ${entry.kind.uppercase()}"
                        } else entry.kind.uppercase()
                        PrismListRow(
                            title = entry.name,
                            subtitle = progress,
                            leading = {
                                MochiLucideIcon(
                                    name = "book-open",
                                    contentDescription = null,
                                    tint = colors.primary,
                                    size = 22.dp,
                                    modifier = Modifier.size(24.dp),
                                )
                            },
                            trailing = {
                                PrismBarButton(onClick = {
                                    library = library.filterNot { it.id == entry.id }
                                    store.save(library)
                                    if (entry.kind == "zip" && entry.path.isNotBlank()) {
                                        runCatching { File(entry.path).delete() }
                                    }
                                }) {
                                    MochiLucideIcon(
                                        name = "trash",
                                        contentDescription = "删除记录",
                                        tint = colors.onSurfaceVariant,
                                        size = 18.dp,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            },
                            showDivider = true,
                            onClick = { opened = entry },
                        )
                    }
                }
                }
                if (page == 1) {
                if (sources.isEmpty()) {
                    item {
                        PrismCard(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            padding = PaddingValues(14.dp),
                        ) {
                            Text(
                                text = "还没有网络漫画源",
                                style = PrismType.Headline,
                                color = colors.onSurface,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "应用不内置任何在线漫画站点。请自行添加网络源 JSON，填写列表、详情与章节图片规则后即可搜索阅读。",
                                style = PrismType.Footnote,
                                color = colors.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PrismButton(
                                    text = "粘贴 JSON 添加",
                                    onClick = { showImportSource = true },
                                    modifier = Modifier.weight(1f),
                                )
                                PrismTonalButton(
                                    text = "网络地址导入",
                                    onClick = { showNetworkSource = true },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                } else {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            sources.forEach { item ->
                                PrismChip(
                                    text = item.name,
                                    selected = item.id == source?.id,
                                    onClick = { if (sourceId != item.id) sourceId = item.id },
                                )
                            }
                            PrismChip(
                                text = "管理源",
                                selected = false,
                                onClick = { showManageSources = true },
                            )
                        }
                    }
                }
                if (source != null) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PrismSearchField(
                                value = query,
                                onValueChange = { query = it },
                                modifier = Modifier.weight(1f),
                                placeholder = "搜索${source.name}，如 恋爱",
                                keyboardOptions = KeyboardOptions(
                                    imeAction = ImeAction.Search,
                                    autoCorrectEnabled = false,
                                ),
                                keyboardActions = KeyboardActions(onSearch = { runRemoteSearch(1, false) }),
                            )
                            Spacer(Modifier.width(8.dp))
                            PrismButton(
                                text = if (remoteLoading && remotePage == 1) "…" else "搜索",
                                onClick = { runRemoteSearch(1, false) },
                                enabled = !remoteLoading,
                                modifier = Modifier.width(76.dp),
                            )
                        }
                    }
                    when {
                        remoteLoading && remoteList.isEmpty() -> {
                            item { BoxLoadingHint("正在加载${source.name}…") }
                        }
                        remoteError != null && remoteList.isEmpty() -> {
                            item {
                                BoxEmptyState(
                                    title = "加载失败",
                                    message = remoteError ?: "未知错误",
                                    action = {
                                        PrismButton(
                                            text = "重试",
                                            onClick = { runRemoteSearch(1, false) },
                                        )
                                    },
                                )
                            }
                        }
                        remoteList.isEmpty() && !remoteLoading -> {
                            item {
                                BoxEmptyState(
                                    title = "搜索网络漫画",
                                    message = "输入关键词搜索${source.name}，或清空关键词浏览推荐",
                                )
                            }
                        }
                    }
                    if (remoteList.isNotEmpty()) {
                        item {
                            Text(
                                text = if (submittedQuery.isBlank()) "${source.name} · 推荐" else "搜索结果 · ${submittedQuery}",
                                style = PrismType.SectionTitle,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 6.dp),
                            )
                        }
                        items(remoteList, key = { "${it.source.id}:${it.id}" }) { comic ->
                            RemoteComicCard(
                                comic = comic,
                                onClick = { openRemoteDetail(comic) },
                            )
                        }
                        if (remoteHasMore) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    PrismButton(
                                        text = if (remoteLoading) "加载中…" else "加载更多",
                                        onClick = { runRemoteSearch(remotePage + 1, true) },
                                        enabled = !remoteLoading,
                                    )
                                }
                            }
                        }
                    }
                }
                }
            }
        }
    }

    if (showManageSources) {
        MangaSourceManagerSheet(
            sources = sources,
            onDismiss = { showManageSources = false },
            onAddPaste = {
                showManageSources = false
                showImportSource = true
            },
            onAddNetwork = {
                showManageSources = false
                showNetworkSource = true
            },
            onDelete = { id -> applySources(sources.filterNot { it.id == id }) },
        )
    }
    if (showImportSource) {
        MangaImportSheet(
            onDismiss = { showImportSource = false },
            onImport = { importSourceText(it) },
        )
    }
    if (showNetworkSource) {
        MangaNetworkImportSheet(
            onDismiss = { showNetworkSource = false },
            onImport = { importSourceUrl(it) },
        )
    }
}
private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
}.getOrNull()

private fun readMangaClipboard(context: Context): String? = runCatching {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    manager?.primaryClip?.getItemAt(0)?.text?.toString()
}.getOrNull()

@Composable
private fun MangaSourceManagerSheet(
    sources: List<MangaSource>,
    onDismiss: () -> Unit,
    onAddPaste: () -> Unit,
    onAddNetwork: () -> Unit,
    onDelete: (String) -> Unit,
) {
    val colors = LocalPrismColors.current
    PrismModalSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        PrismSheetHeader(title = "网络漫画源", subtitle = "管理自行添加的网络源，不内置任何站点")
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrismTonalButton(text = "粘贴 JSON", onClick = onAddPaste, modifier = Modifier.weight(1f))
                PrismTonalButton(text = "网络地址", onClick = onAddNetwork, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            if (sources.isEmpty()) {
                BoxEmptyState(
                    title = "还没有网络源",
                    message = "添加源 JSON 后即可搜索、浏览并阅读在线漫画",
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(sources, key = { _, it -> it.id }) { _, item ->
                        PrismCard(
                            modifier = Modifier.fillMaxWidth(),
                            padding = PaddingValues(12.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = item.name,
                                        style = PrismType.Subheadline,
                                        color = colors.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (item.baseUrl.isNotBlank()) {
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = item.baseUrl,
                                            style = PrismType.Caption1,
                                            color = colors.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                PrismBarButton(onClick = { onDelete(item.id) }) {
                                    MochiLucideIcon(
                                        name = "trash",
                                        contentDescription = "删除网络源",
                                        tint = colors.onSurfaceVariant,
                                        size = 18.dp,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            PrismButton(text = "完成", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun MangaImportSheet(
    onDismiss: () -> Unit,
    onImport: (String) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    PrismModalSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        PrismSheetHeader(title = "添加网络漫画源", subtitle = "粘贴源 JSON（对象或数组）")
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
            MochiTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = "网络源 JSON",
                singleLine = false,
                maxLines = 8,
                clearButton = false,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrismTonalButton(
                    text = "剪贴板",
                    onClick = { readMangaClipboard(context)?.let { text = it } },
                    modifier = Modifier.weight(1f),
                )
                PrismTonalButton(
                    text = "示例模板",
                    onClick = { text = MangaSourceCodec.sampleJson },
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "支持 format：html（CSS 选择器 @text/@href/@src）、json / nuxt（JSONPath 与管道）。示例模板可修改为实际站点规则。",
                style = PrismType.Caption1,
                color = colors.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            PrismButton(
                text = "添加",
                enabled = text.isNotBlank(),
                onClick = { onImport(text) },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun MangaNetworkImportSheet(
    onDismiss: () -> Unit,
    onImport: (String) -> Unit,
) {
    var url by remember { mutableStateOf("") }
    val context = LocalContext.current
    PrismModalSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        PrismSheetHeader(title = "网络导入漫画源", subtitle = "填写返回源 JSON 的 http(s) 地址")
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
            MochiTextField(
                value = url,
                onValueChange = { url = it },
                placeholder = "源 JSON 地址",
                leading = {
                    MochiLucideIcon(
                        name = "link",
                        size = 22.dp,
                        contentDescription = null,
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { if (url.isNotBlank()) onImport(url.trim()) }),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            PrismTonalButton(
                text = "从剪贴板粘贴",
                onClick = { readMangaClipboard(context)?.let { url = it } },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            PrismButton(
                text = "导入",
                enabled = url.isNotBlank(),
                onClick = { onImport(url.trim()) },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun RemoteCover(
    cover: String,
    source: MangaSource,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val ref = remember(cover, source) {
        MangaPageRef.RemotePage(
            url = cover,
            referer = source.baseUrl,
            headers = source.headers,
        )
    }
    val bitmap by produceState<Bitmap?>(null, cover, source) {
        value = withContext(Dispatchers.IO) {
            if (cover.isBlank()) null else MangaPages.load(context, ref, null, 180)
        }
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(colors.onSurface.copy(alpha = 0.08f)),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            MochiLucideIcon(
                name = "book-open",
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                size = 18.dp,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun RemoteComicCard(
    comic: RemoteComic,
    onClick: () -> Unit,
) {
    val colors = LocalPrismColors.current
    PrismCard(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        padding = PaddingValues(10.dp),
        onClick = onClick,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RemoteCover(
                cover = comic.cover,
                source = comic.source,
                modifier = Modifier
                    .width(48.dp)
                    .height(64.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = comic.title,
                    style = PrismType.Headline,
                    color = colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val sub = listOf(comic.author, comic.subtitle)
                    .filter { it.isNotBlank() }
                    .distinct()
                    .joinToString(" · ")
                if (sub.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = sub,
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun RemoteMangaDetailView(
    detail: RemoteComicDetail?,
    loading: Boolean,
    padding: PaddingValues,
    onBack: () -> Unit,
    onOpenChapter: (RemoteChapter) -> Unit,
) {
    val colors = LocalPrismColors.current
    val context = LocalContext.current
    BackHandler { onBack() }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = padding.calculateTopPadding() + 6.dp,
            bottom = 40.dp,
        ),
    ) {
        when {
            loading -> item { BoxLoadingHint("正在读取漫画详情…") }
            detail == null -> item {
                BoxEmptyState(
                    title = "详情加载失败",
                    message = "请返回列表后重试",
                )
            }
            else -> {
                item {
                    PrismCard(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        padding = PaddingValues(14.dp),
                    ) {
                        Row(verticalAlignment = Alignment.Top) {
                            RemoteCover(
                                cover = detail.cover,
                                source = detail.source,
                                modifier = Modifier
                                    .width(86.dp)
                                    .height(116.dp),
                            )
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = detail.title,
                                    style = PrismType.Title3,
                                    color = colors.onSurface,
                                )
                                if (detail.author.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "作者：${detail.author}",
                                        style = PrismType.Footnote,
                                        color = colors.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "${detail.source.name} · ${detail.chapters.size} 章",
                                    style = PrismType.Caption1,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                        if (detail.description.isNotBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = detail.description.trim(),
                                style = PrismType.Footnote,
                                color = colors.onSurfaceVariant,
                                maxLines = 6,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        val firstReadable = detail.chapters.firstOrNull { !it.locked }
                        if (firstReadable != null) {
                            Spacer(Modifier.height(12.dp))
                            PrismButton(
                                text = "开始阅读",
                                onClick = { onOpenChapter(firstReadable) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                item {
                    Text(
                        text = "章节 · ${detail.chapters.size}",
                        style = PrismType.SectionTitle,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 6.dp),
                    )
                }
                items(detail.chapters, key = { it.id }) { chapter ->
                    PrismListRow(
                        title = chapter.title,
                        subtitle = if (chapter.locked) "需登录或付费" else null,
                        leading = {
                            MochiLucideIcon(
                                name = "book-open",
                                contentDescription = null,
                                tint = if (chapter.locked) colors.onSurfaceVariant else colors.primary,
                                size = 20.dp,
                                modifier = Modifier.size(20.dp),
                            )
                        },
                        showDivider = true,
                        onClick = {
                            if (chapter.locked) {
                                toast(context, "该章节需要登录或付费")
                            } else {
                                onOpenChapter(chapter)
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun RemoteMangaReader(
    detail: RemoteComicDetail,
    chapter: RemoteChapter,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    BackHandler { onBack() }
    var pages by remember(chapter.id) { mutableStateOf<List<MangaPageRef.RemotePage>>(emptyList()) }
    var loading by remember(chapter.id) { mutableStateOf(true) }
    var error by remember(chapter.id) { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(chapter.id, retry) {
        loading = true
        error = null
        val result = withContext(Dispatchers.IO) {
            runCatching { MangaRemote.chapterPages(detail, chapter) }
        }
        result.onSuccess {
            pages = it
            loading = false
        }.onFailure {
            error = it.message ?: "加载失败"
            loading = false
        }
    }
    val config = LocalConfiguration.current
    val density = LocalDensity.current
    val maxWidth = remember(config.screenWidthDp, density) {
        (config.screenWidthDp * density.density).toInt().coerceAtLeast(720)
    }
    PrismScaffold(
        title = detail.title,
        subtitle = "${chapter.title} · ${detail.source.name}",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color.Black),
        ) {
            when {
                loading -> BoxLoadingHint(
                    "正在读取章节…",
                    modifier = Modifier.align(Alignment.Center),
                )
                error != null -> Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "章节加载失败",
                        style = PrismType.Headline,
                        color = Color.White,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = error ?: "未知错误",
                        style = PrismType.Footnote,
                        color = Color.White.copy(alpha = 0.7f),
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(14.dp))
                    PrismButton(
                        text = "重试",
                        onClick = { retry++ },
                    )
                }
                pages.isEmpty() -> Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "没有读到图片",
                        style = PrismType.Headline,
                        color = Color.White,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "该章节可能是空内容或格式不受支持",
                        style = PrismType.Footnote,
                        color = Color.White.copy(alpha = 0.7f),
                    )
                }
                else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(pages.size, key = { it }) { index ->
                        MangaPageView(
                            ref = pages[index],
                            context = context,
                            zipFile = null,
                            maxWidth = maxWidth,
                        )
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}

@Composable
private fun MangaReader(
    entry: MangaEntry,
    onBack: () -> Unit,
    onProgress: (Int) -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    BackHandler { onBack() }
    val treeUri = remember(entry.treeUri) { entry.treeUri.takeIf { it.isNotBlank() }?.let(Uri::parse) }
    val zipFile = remember(entry.path) {
        if (entry.kind == "zip") runCatching { ZipFile(entry.path) }.getOrNull() else null
    }
    DisposableEffect(zipFile) {
        onDispose { runCatching { zipFile?.close() } }
    }
    var pages by remember(entry.id) { mutableStateOf<List<MangaPageRef>>(emptyList()) }
    var loading by remember(entry.id) { mutableStateOf(true) }
    LaunchedEffect(entry.id) {
        loading = true
        pages = withContext(Dispatchers.IO) {
            when (entry.kind) {
                "zip" -> MangaPages.zipPages(File(entry.path))
                "folder" -> treeUri?.let { MangaPages.folderPages(context, it) }.orEmpty()
                else -> emptyList()
            }
        }
        loading = false
    }

    val listState = rememberLazyListState()
    var currentPage by remember(entry.id) { mutableIntStateOf(entry.lastPage) }
    var restored by remember(entry.id) { mutableStateOf(false) }
    LaunchedEffect(pages.size, loading) {
        if (!loading && pages.isNotEmpty() && !restored) {
            restored = true
            val start = entry.lastPage.coerceIn(0, pages.lastIndex)
            listState.scrollToItem(start)
            currentPage = start
        }
    }
    val pagesNow by rememberUpdatedState(pages)
    val progressNow by rememberUpdatedState(onProgress)
    LaunchedEffect(listState, pages.isNotEmpty()) {
        if (pagesNow.isEmpty()) return@LaunchedEffect
        androidx.compose.runtime.snapshotFlow { listState.firstVisibleItemIndex }
            .collect { index ->
                currentPage = index.coerceIn(0, pagesNow.lastIndex)
                delay(350)
                progressNow(currentPage)
            }
    }

    val config = LocalConfiguration.current
    val density = LocalDensity.current
    val maxWidth = remember(config.screenWidthDp, density) {
        (config.screenWidthDp * density.density).toInt().coerceAtLeast(720)
    }

    PrismScaffold(
        title = entry.name,
        subtitle = if (pages.isEmpty()) "读取中…" else "${currentPage + 1} / ${pages.size} 页",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color.Black),
        ) {
            when {
                loading -> BoxLoadingHint("正在读取漫画…")
                pages.isEmpty() -> BoxEmptyState(
                    title = "没有读到图片",
                    message = "如果文件已移动或文件夹授权失效，请重新导入",
                )
                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(pages.size, key = { it }) { index ->
                        MangaPageView(
                            ref = pages[index],
                            context = context,
                            zipFile = zipFile,
                            maxWidth = maxWidth,
                        )
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}

@Composable
private fun MangaPageView(
    ref: MangaPageRef,
    context: Context,
    zipFile: ZipFile?,
    maxWidth: Int,
) {
    val bitmap by produceState<Bitmap?>(initialValue = null, ref, zipFile, maxWidth) {
        value = withContext(Dispatchers.IO) {
            MangaPages.load(context, ref, zipFile, maxWidth)
        }
    }
    Box(
        modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(420.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "加载中…",
                    style = PrismType.Footnote,
                    color = Color.White.copy(alpha = 0.6f),
                )
            }
        }
    }
}
