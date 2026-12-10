package com.bacosta.d.box

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.prism.ui.ListInset
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismHairline
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.bacosta.d.box.core.BoxAgents
import com.bacosta.d.box.core.BoxHttp
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 应用商店：搜应用宝 / 应用汇 / 7723 / 好游快爆，
 * 点一下把直链交给系统下载，应用自己不下、不装。
 */
@Composable
fun AppStorePage(onBack: () -> Unit, onOpenDownloads: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    val prefs = remember { BoxPrefs(context) }

    var source by remember { mutableStateOf(AppSource.fromId(prefs.appStoreSource)) }
    var keyword by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<AppStore.App>>(emptyList()) }
    // 是否已经搜过：没搜过不显示空状态，搜过还没结果才提示。
    var searched by remember { mutableStateOf(false) }
    var resolving by remember { mutableStateOf<AppStore.App?>(null) }
    var pickerOpen by remember { mutableStateOf(false) }

    fun runSearch() {
        val word = keyword.trim()
        if (word.isEmpty()) {
            toast(context, "先输入应用名")
            return
        }
        scope.launch {
            loading = true
            results = emptyList()
            searched = true
            runCatching { AppStore.search(source, word) }
                .onSuccess { results = it }
                .onFailure { toast(context, it.message ?: it.toString()) }
            loading = false
        }
    }

    PrismScaffold(
        title = "应用商店",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = 40.dp,
            ),
        ) {
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BoxSelector(
                        value = source.label,
                        onClick = { pickerOpen = true },
                        modifier = Modifier.width(104.dp),
                    )
                    Spacer(Modifier.size(8.dp))
                    PrismSearchField(
                        value = keyword,
                        onValueChange = { keyword = it },
                        modifier = Modifier.weight(1f),
                        placeholder = "搜应用名，如 微信",
                        keyboardOptions = KeyboardOptions(
                            imeAction = ImeAction.Search,
                            autoCorrectEnabled = false,
                        ),
                        keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                    )
                }
            }

            if (loading) {
                // 联网搜索期间给出过渡，避免点搜索后一片空白
                item {
                    BoxLoadingHint(
                        "正在搜索「${keyword.trim()}」…",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else if (results.isNotEmpty()) {
                item {
                    PrismSectionHeader(
                        title = "结果",
                        caption = "${results.size} 个 · 来源 ${source.label}",
                        first = true,
                    )
                    PrismListGroup {
                        results.forEachIndexed { index, app ->
                            AppRow(
                                app = app,
                                showDivider = index != results.lastIndex,
                                resolving = resolving == app,
                                onClick = {
                                    scope.launch {
                                        resolving = app
                                        val url = runCatching { AppStore.resolveUrl(app) }
                                            .getOrElse { e ->
                                                toast(context, e.message ?: e.toString())
                                                null
                                            }
                                        resolving = null
                                        if (url.isNullOrBlank()) {
                                            toast(context, "没解析到下载地址")
                                        } else {
                                            SystemDownload.file(
                                                context,
                                                url,
                                                "${app.name}_${app.version}.apk",
                                                SystemDownload.Sub.APPS,
                                            )
                                            onOpenDownloads()
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            } else if (searched) {
                // 搜过但没结果时也要给个说法，不能留一片空白。
                item {
                    BoxEmptyState(
                        title = "没有搜到应用",
                        message = "换个关键词，或者换个应用来源再试",
                    )
                }
            } else {
                // 还没搜过：给一句引导，别只留一个输入框
                item {
                    BoxEmptyState(
                        title = "搜点什么",
                        message = "输入应用名后回车搜索；来源可在左侧切换",
                    )
                }
            }
        }
    }

    if (pickerOpen) {
        BoxPickerSheet(
            title = "应用来源",
            options = AppStore.sources.map { it.id to it.label },
            selected = source.id,
            onPick = {
                val picked = AppSource.fromId(it)
                source = picked
                prefs.appStoreSource = picked.id
                results = emptyList()
            },
            onDismiss = { pickerOpen = false },
        )
    }
}

/** 一条搜索结果：图标 + 名称 + 版本/大小/分类，右侧一个下载标记。 */
@Composable
private fun AppRow(
    app: AppStore.App,
    showDivider: Boolean,
    resolving: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalPrismColors.current
    PrismPressSurface(
        shape = RectangleShape,
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(
                        start = ListInset.leading(),
                        end = ListInset.trailing(),
                        top = 12.dp,
                        bottom = 12.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(app.icon, app.name)
                Spacer(Modifier.size(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = app.name,
                        style = PrismType.Body,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            if (app.version.isNotBlank()) {
                                append(app.version)
                                append(" · ")
                            }
                            if (app.sizeBytes > 0) {
                                append(app.sizeBytes.formatBytes())
                                append(" · ")
                            }
                            append(app.category.ifBlank { app.source.label })
                        }.trimEnd(' ', '·', ' '),
                        style = PrismType.Subheadline,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (app.intro.isNotBlank()) {
                        Text(
                            text = app.intro,
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.size(8.dp))
                if (resolving) {
                    Text(
                        text = "解析中…",
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                    )
                } else {
                    Icon(
                        Icons.Rounded.Download,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            if (showDivider) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = ListInset.leading() + 56.dp, end = ListInset.trailing()),
                ) {
                    PrismHairline()
                }
            }
        }
    }
}



/** 应用图标：远程拉一次，内存里缓存；拉不到就退回首字。 */
@Composable
private fun AppIcon(url: String, name: String, size: Dp = 44.dp) {
    val colors = LocalPrismColors.current
    val bitmap by produceState<Bitmap?>(null, url) {
        value = if (url.isBlank()) null else withContext(Dispatchers.IO) { loadIcon(url) }
    }
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(size / 4))
            .background(colors.onSurface.copy(alpha = 0.08f)),
        contentAlignment = Alignment.Center,
    ) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(size),
            )
        } else {
            Text(
                text = name.take(1),
                style = PrismType.SubheadlineEmphasized,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

/** 图标下载用的客户端：共享连接池，超时比接口短。 */
private val iconClient: OkHttpClient by lazy {
    BoxHttp.withTimeouts(connectMs = 10_000, readMs = 15_000)
}

/**
 * 应用图标的内存缓存。
 *
 * 之前写成 `LruCache<String, Bitmap>(64)` 但 `sizeOf` 返回的是 KB，
 * 于是「64」被当成了 64 KB —— 一屏 20 个图标（每个 128×128 ARGB 约 64 KB）
 * 刚塞进 8 个就全被淘汰，滚动时反复重新下载。
 * 这里改成按字节算，容量给 16 MiB，够放一屏图标还留余量。
 */
private object IconCache {
    /** 缓存上限 16 MiB。 */
    private const val MAX_BYTES = 16 * 1024 * 1024

    private val cache = object : LruCache<String, Bitmap>(MAX_BYTES) {
        // 按字节计；至少记 1，避免极小图算出 0 而「放不下」。
        override fun sizeOf(key: String, value: Bitmap): Int = maxOf(1, value.byteCount)
    }

    fun get(url: String): Bitmap? = cache.get(url)

    fun put(url: String, bitmap: Bitmap) {
        cache.put(url, bitmap)
    }
}

private fun loadIcon(url: String): Bitmap? {
    IconCache.get(url)?.let { return it }
    val bytes = runCatching {
        // 走共享的 OkHttpClient：搜索结果的图标多半来自同一个 CDN，
        // 复用连接省掉反复握手。
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", BoxAgents.CHROME_MOBILE)
            .build()
        iconClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) null else response.body?.bytes()
        }
    }.getOrNull() ?: return null

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (bounds.outWidth / sample > 128 || bounds.outHeight / sample > 128) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.also { IconCache.put(url, it) }
}

/**
 * 把直链交给系统：显式声明 octet-stream，再让 chooser 里的下载器接手；
 * 实在没有能处理的 app，就把链接交给分享面板。
 */
