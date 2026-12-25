package com.bacosta.d.box

import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxFiles
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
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

private sealed interface MangaPageRef {
    data class ZipPage(val name: String) : MangaPageRef
    data class UriPage(val uri: Uri) : MangaPageRef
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
        }
        cache.get(key)?.let { return it }
        val open: () -> java.io.InputStream? = when (ref) {
            is MangaPageRef.ZipPage -> {
                { zip?.getEntry(ref.name)?.let { e -> runCatching { zip.getInputStream(e) }.getOrNull() } }
            }
            is MangaPageRef.UriPage -> {
                { runCatching { context.contentResolver.openInputStream(ref.uri) }.getOrNull() }
            }
        }
        val bitmap = runCatching {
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
        }.getOrNull()
        if (bitmap != null) cache.put(key, bitmap)
        return bitmap
    }
}

@Composable
fun MangaPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    val store = remember { MangaStore(context) }
    var library by remember { mutableStateOf(store.list()) }
    var opened by remember { mutableStateOf<MangaEntry?>(null) }
    var busy by remember { mutableStateOf(false) }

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

    PrismScaffold(
        title = "漫画",
        subtitle = "本地 CBZ / ZIP 与图片文件夹阅读器",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 6.dp,
                bottom = 40.dp,
            ),
        ) {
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
                        message = "选择一个漫画压缩包或装图片的文件夹开始阅读",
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
    }
}

private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
}.getOrNull()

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
