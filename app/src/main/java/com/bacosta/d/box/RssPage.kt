package com.bacosta.d.box

import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.effect.overscroll.rememberMochiOverscrollEffect
import ui.feice.mochi.effect.overscroll.mochiContainedScroll
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.basic.rememberMochiRefreshState
import ui.feice.mochi.basic.mochiRefreshHold
import ui.feice.mochi.basic.MochiRefreshIndicator
import androidx.compose.foundation.lazy.rememberLazyListState

import ui.feice.mochi.icons.MochiLucideIcon

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.bacosta.d.box.rss.RssApi
import com.bacosta.d.box.rss.RssArticle
import com.bacosta.d.box.rss.RssFeed
import com.bacosta.d.box.rss.RssStore
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.LocalPrismSurface
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismColors
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSheetHeader
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import io.github.prism.ui.squircle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 「rss订阅」：RSS / Atom 订阅阅读器。
 *
 * 列表页按参考图的布局排：一列圆角卡片，每张是「标题 + 来源与时间」；
 * 顶部可搜索、只看收藏、管理订阅源、添加订阅。点开一张卡片进入阅读页，
 * 展示正文纯文本并可跳浏览器打开原文；长按卡片收藏，未读标题更深、已读转淡。
 */
@Composable
fun RssPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    val store = remember { RssStore(context) }

    var feeds by remember { mutableStateOf(store.feeds()) }
    var readKeys by remember { mutableStateOf(store.readKeys()) }
    var savedKeys by remember { mutableStateOf(store.savedKeys()) }

    var reading by remember { mutableStateOf<FeedArticle?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var savedOnly by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var subscribing by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }
    var showFeeds by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<RssFeed?>(null) }

    val allArticles = remember(feeds) {
        feeds.flatMap { f -> f.articles.map { FeedArticle(f, it) } }
            .sortedWith(
                compareByDescending<FeedArticle> { it.article.timestamp }
                    .thenByDescending { it.article.uid },
            )
    }
    val unreadCount = remember(allArticles, readKeys) {
        allArticles.count { !readKeys.contains(store.key(it.feed.origin, it.article.uid)) }
    }
    val lowerQuery = query.trim().lowercase()
    val shown = remember(allArticles, lowerQuery, savedOnly, savedKeys) {
        allArticles.filter { fa ->
            val k = store.key(fa.feed.origin, fa.article.uid)
            (!savedOnly || savedKeys.contains(k)) &&
                (
                    lowerQuery.isEmpty() ||
                        fa.article.title.lowercase().contains(lowerQuery) ||
                        fa.article.summary.lowercase().contains(lowerQuery) ||
                        fa.feed.title.lowercase().contains(lowerQuery)
                    )
        }
    }

    suspend fun refreshFeed(origin: String, fresh: Boolean): RssApi.FetchResult {
        val existing = store.find(origin)
        val result = try {
            withContext(Dispatchers.IO) {
                RssApi.fetch(
                    origin,
                    if (fresh) "" else existing?.eTag.orEmpty(),
                    if (fresh) "" else existing?.lastModified.orEmpty(),
                )
            }
        } catch (e: Exception) {
            return RssApi.FetchResult.Error(e.message ?: e.javaClass.simpleName)
        }
        return when (result) {
            is RssApi.FetchResult.Success -> {
                feeds = store.updateArticles(
                    origin,
                    result.feed.articles,
                    result.feed.eTag,
                    result.feed.lastModified,
                )
                result
            }
            RssApi.FetchResult.NotModified -> result
            is RssApi.FetchResult.Error -> result
        }
    }

    suspend fun refreshAll(fresh: Boolean) {
        if (refreshing) return
        refreshing = true
        var failed = 0
        var firstError: String? = null
        try {
            val results = coroutineScope {
                store.feeds().map { f -> async { refreshFeed(f.origin, fresh) } }.awaitAll()
            }
            for (result in results) {
                if (result is RssApi.FetchResult.Error) {
                    failed++
                    if (firstError == null) firstError = result.message
                }
            }
        } finally {
            refreshing = false
            feeds = store.feeds()
        }
        if (failed > 0) {
            val detail = firstError?.takeIf { it.isNotBlank() }?.let { "：$it" }.orEmpty()
            toast(context, "$failed 个订阅刷新失败$detail")
        }
    }

    suspend fun subscribe(rawUrl: String, quiet: Boolean = false): Boolean {
        val url = normalizeFeedUrl(rawUrl)
        if (!url.startsWith("http")) {
            if (!quiet) toast(context, "请输入有效的 RSS 地址")
            return false
        }
        if (store.find(url) != null) {
            if (!quiet) toast(context, "已经订阅过了")
            return false
        }
        subscribing = true
        val result = withContext(Dispatchers.IO) { RssApi.fetch(url) }
        subscribing = false
        return when (result) {
            is RssApi.FetchResult.Success -> {
                val p = result.feed
                val title = p.title.ifBlank { hostOf(url) }
                feeds = store.upsert(
                    RssFeed(
                        origin = url,
                        title = title,
                        siteLink = p.siteLink,
                        description = p.description,
                        articles = p.articles,
                        fetchedAt = System.currentTimeMillis(),
                        eTag = p.eTag,
                        lastModified = p.lastModified,
                    ),
                )
                if (!quiet) toast(context, "已订阅「$title」")
                true
            }
            RssApi.FetchResult.NotModified -> false
            is RssApi.FetchResult.Error -> {
                if (!quiet) toast(context, "订阅失败：${result.message}")
                false
            }
        }
    }

    suspend fun importOpmlText(text: String) {
        val urls = store.importOpml(text)
        if (urls.isEmpty()) {
            toast(context, "OPML 里没有新的订阅")
            return
        }
        toast(context, "正在导入 ${urls.size} 个订阅…")
        var added = 0
        var failed = 0
        for (u in urls) {
            if (subscribe(u, quiet = true)) added++ else failed++
        }
        feeds = store.feeds()
        toast(
            context,
            when {
                added == 0 -> "没有导入成功的订阅（$failed 个失败）"
                failed > 0 -> "导入 $added 个订阅，$failed 个失败"
                else -> "导入了 $added 个订阅"
            },
        )
    }

    fun openArticle(fa: FeedArticle) {
        reading = fa
        val k = store.key(fa.feed.origin, fa.article.uid)
        if (!readKeys.contains(k)) {
            readKeys = store.markRead(fa.feed.origin, fa.article.uid, true)
        }
    }

    fun toggleSaved(fa: FeedArticle): Set<String> {
        val next = store.toggleSaved(fa.feed.origin, fa.article.uid)
        savedKeys = next
        return next
    }

    // 本地 OPML：选一个 .opml / .xml 文件，抽出里面的 xmlUrl 逐个订阅
    val opmlPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val outcome = runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        input.readBytes().toString(Charsets.UTF_8)
                    } ?: throw IllegalStateException("读不到这个文件")
                }
            }
            outcome.onSuccess { text -> importOpmlText(text) }
                .onFailure { toast(context, "导入失败：${it.message ?: "读取不到文件"}") }
        }
    }

    // 回页面时若订阅已过期（超过 10 分钟）自动增量刷新一次
    LaunchedEffect(Unit) {
        val now = System.currentTimeMillis()
        val stale = store.feeds().any { now - it.fetchedAt > 10 * 60 * 1000 }
        if (store.feeds().isNotEmpty() && stale) refreshAll(fresh = false)
    }

    BackHandler {
        when {
            reading != null -> reading = null
            searchOpen -> { searchOpen = false; query = "" }
            else -> onBack()
        }
    }

    val current = reading
    if (current != null) {
        ArticleReader(
            item = current,
            saved = savedKeys.contains(store.key(current.feed.origin, current.article.uid)),
            onBack = { reading = null },
            onToggleSaved = { toggleSaved(current) },
        )
    } else {
        PrismScaffold(
            title = "rss订阅",
            subtitle = when {
                refreshing -> "正在刷新订阅…"
                feeds.isEmpty() -> "RSS / Atom 订阅阅读"
                else -> "${feeds.size} 个订阅，${unreadCount} 篇未读"
            },
            leading = { BoxBackGlyph() },
            leadingOnClick = { onBack() },
            actions = {
                PrismBarButton(onClick = {
                    searchOpen = !searchOpen
                    if (!searchOpen) query = ""
                }) {
                    MochiLucideIcon(
                        name = "search",
                        contentDescription = "搜索",
                        tint = if (searchOpen) colors.primary else colors.onSurface,
                        size = 22.dp,
                        modifier = Modifier.size(22.dp),
                    )
                }
                PrismBarButton(onClick = { savedOnly = !savedOnly }) {
                    MochiLucideIcon(
                        name = if (savedOnly) "bookmark" else "bookmark",
                        contentDescription = "只看收藏",
                        tint = if (savedOnly) colors.primary else colors.onSurface,
                        size = 22.dp,
                        modifier = Modifier.size(22.dp),
                    )
                }
                PrismBarButton(onClick = { showFeeds = true }) {
                    MochiLucideIcon(
                        name = "rss",
                        contentDescription = "订阅源",
                        tint = colors.onSurface,
                        size = 22.dp,
                        modifier = Modifier.size(22.dp),
                    )
                }
                PrismBarButton(onClick = { showAdd = true }) {
                    MochiLucideIcon(
                        name = "plus",
                        contentDescription = "添加订阅",
                        tint = colors.onSurface,
                        size = 22.dp,
                        modifier = Modifier.size(22.dp),
                    )
                }
            },
        ) { padding ->
            val overscroll = rememberMochiOverscrollEffect()
            val listState = rememberLazyListState()
            val refresh = rememberMochiRefreshState(overscroll, listState) {
                if (!refreshing && feeds.isNotEmpty()) refreshAll(fresh = true)
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = padding.calculateTopPadding()),
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .mochiRefreshHold(refresh)
                        .mochiContainedScroll(overscroll),
                    state = listState,
                    overscrollEffect = overscroll,
                    flingBehavior = MochiScrollDefaults.flingBehavior(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 40.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (searchOpen) {
                        item(key = "search") {
                            PrismSearchField(
                                value = query,
                                onValueChange = { query = it },
                                placeholder = "搜索文章或来源",
                                modifier = Modifier.padding(bottom = 4.dp),
                            )
                        }
                    }
                    when {
                        feeds.isEmpty() -> item(key = "empty-feeds") {
                            BoxEmptyState(
                                title = "还没有订阅",
                                message = "点右上角 + 添加一个 RSS / Atom 地址，开始阅读",
                                action = { PrismButton(text = "添加订阅", onClick = { showAdd = true }) },
                            )
                        }
                        shown.isEmpty() && refreshing -> item(key = "loading") {
                            BoxLoadingHint("正在刷新订阅…")
                        }
                        shown.isEmpty() -> item(key = "empty-list") {
                            BoxEmptyState(
                                title = when {
                                    lowerQuery.isNotEmpty() -> "没有匹配的文章"
                                    savedOnly -> "还没有收藏"
                                    else -> "还没有文章"
                                },
                                message = when {
                                    lowerQuery.isNotEmpty() -> "换个关键词试试"
                                    savedOnly -> "长按文章卡片可以收藏"
                                    else -> "下拉刷新，拉取最新文章"
                                },
                            )
                        }
                        else -> itemsIndexed(
                            shown,
                            key = { _, fa -> "${fa.feed.origin}#${fa.article.uid}" },
                        ) { _, fa ->
                            val k = store.key(fa.feed.origin, fa.article.uid)
                            ArticleCard(
                                title = fa.article.title,
                                source = fa.feed.title,
                                timeText = formatDate(fa.article.timestamp, fa.article.pubDate),
                                unread = !readKeys.contains(k),
                                saved = savedKeys.contains(k),
                                onClick = { openArticle(fa) },
                                onLongClick = {
                                    val now = toggleSaved(fa)
                                    toast(context, if (now.contains(k)) "已收藏" else "已取消收藏")
                                },
                            )
                        }
                    }
                }
                MochiRefreshIndicator(refresh, Modifier.align(Alignment.TopCenter))
            }
        }
    }

    if (showAdd) {
        AddFeedSheet(
            loading = subscribing,
            onDismiss = { if (!subscribing) showAdd = false },
            onSubmit = { url -> scope.launch { if (subscribe(url)) showAdd = false } },
            onImportOpml = { showAdd = false; opmlPicker.launch(arrayOf("*/*")) },
        )
    }

    if (showFeeds) {
        FeedsSheet(
            feeds = feeds,
            onDismiss = { showFeeds = false },
            onAdd = { showFeeds = false; showAdd = true },
            onRefreshAll = { scope.launch { refreshAll(fresh = true) } },
            onRefresh = { origin ->
                scope.launch {
                    val result = refreshFeed(origin, true)
                    feeds = store.feeds()
                    if (result is RssApi.FetchResult.Error) {
                        toast(context, "刷新失败：${result.message}")
                    }
                }
            },
            onDelete = { feed -> showFeeds = false; pendingDelete = feed },
        )
    }

    pendingDelete?.let { feed ->
        PrismAlert(
            title = "删除订阅",
            message = "将从「rss订阅」移除「${feed.title}」及其缓存文章。",
            confirmText = "删除",
            destructive = true,
            onConfirm = {
                feeds = store.remove(feed.origin)
                readKeys = store.readKeys()
                savedKeys = store.savedKeys()
                pendingDelete = null
                toast(context, "已删除「${feed.title}」")
            },
            onDismiss = { pendingDelete = null },
        )
    }
}

/** 一条聚合后的文章（带上它来自哪个订阅）。 */
private data class FeedArticle(val feed: RssFeed, val article: RssArticle)

// ---------------------------------------------------------------- 卡片

@Composable
private fun ArticleCard(
    title: String,
    source: String,
    timeText: String,
    unread: Boolean,
    saved: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val colors = LocalPrismColors.current
    val fill = LocalPrismSurface.current.next.colorOf(colors)
    PrismPressSurface(
        shape = squircle(PrismCorners.card),
        modifier = Modifier.fillMaxWidth(),
        fill = fill,
        onLongClick = onLongClick,
        onClick = onClick,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp)) {
            Text(
                text = title,
                style = PrismType.Title3,
                color = if (unread) colors.onSurface else colors.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = buildString {
                        append(source)
                        if (timeText.isNotBlank()) {
                            append("  ")
                            append(timeText)
                        }
                    },
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (saved) {
                    Spacer(Modifier.width(8.dp))
                    MochiLucideIcon(
                        name = "bookmark",
                        contentDescription = "已收藏",
                        tint = colors.primary,
                        size = 22.dp,
                        modifier = Modifier.size(14.dp),
                    )
                }
                if (unread) {
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.size(7.dp).background(colors.primary, CircleShape))
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 阅读页

@Composable
private fun ArticleReader(
    item: FeedArticle,
    saved: Boolean,
    onBack: () -> Unit,
    onToggleSaved: () -> Unit,
) {
    val colors = LocalPrismColors.current
    val context = LocalContext.current
    val article = item.article
    val feed = item.feed
    val body = article.content.ifBlank { article.summary }

    PrismScaffold(
        title = "阅读",
        subtitle = feed.title,
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            PrismBarButton(onClick = onToggleSaved) {
                MochiLucideIcon(
                    name = if (saved) "bookmark" else "bookmark",
                    contentDescription = "收藏",
                    tint = if (saved) colors.primary else colors.onSurface,
                    size = 22.dp,
                    modifier = Modifier.size(22.dp),
                )
            }
            PrismBarButton(onClick = { openOriginal(context, article.link) }) {
                MochiLucideIcon(
                    name = "external-link",
                    contentDescription = "在浏览器打开",
                    tint = colors.onSurface,
                    size = 22.dp,
                    modifier = Modifier.size(22.dp),
                )
            }
        },
    ) { padding ->
        // feed 里带 HTML（图片 / 链接 / 排版）时用 WebView 渲染，纯文本仍走原生 Text
        if (article.contentHtml.contains('<')) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(top = padding.calculateTopPadding()),
            ) {
                ArticleWebView(item = item, colors = colors)
            }
        } else {
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = article.title,
                style = PrismType.Title2,
                color = colors.onSurface,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = buildString {
                    append(feed.title)
                    val t = formatDate(article.timestamp, article.pubDate)
                    if (t.isNotBlank()) {
                        append("  ")
                        append(t)
                    }
                    if (article.author.isNotBlank()) {
                        append("  ")
                        append(article.author)
                    }
                },
                style = PrismType.Footnote,
                color = colors.onSurfaceVariant,
            )
            Spacer(Modifier.height(18.dp))
            if (body.isBlank()) {
                Text(
                    text = "这篇内容没有正文，点右上角在浏览器打开原文。",
                    style = PrismType.Body,
                    color = colors.onSurfaceVariant,
                )
            } else {
                SelectionContainer {
                    Text(text = body, style = PrismType.Body, color = colors.onSurface)
                }
            }
            Spacer(Modifier.height(24.dp))
            PrismTonalButton(
                text = "在浏览器打开原文",
                enabled = article.link.isNotBlank(),
                onClick = { openOriginal(context, article.link) },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(40.dp))
        }
        }
    }
}

/** 带图片的正文：用 WebView 渲染 feed 原始 HTML，样式跟随当前 prism 主题。 */
@Composable
private fun ArticleWebView(item: FeedArticle, colors: PrismColors) {
    val context = LocalContext.current
    val article = item.article
    val html = remember(item, colors) { buildArticleHtml(article, item.feed, colors) }
    val baseUrl = remember(item) {
        // 正文里的相对图片路径按原文地址解析最准，其次才是站点首页
        item.article.link.ifBlank { item.feed.siteLink }
            .ifBlank { item.feed.origin }
            .ifBlank { "about:blank" }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            WebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                settings.javaScriptEnabled = false
                settings.loadsImagesAutomatically = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.domStorageEnabled = false
                settings.mediaPlaybackRequiresUserGesture = true
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                // 正文常是 https 页里嵌 http 图片，兼容模式会按类型放行
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean {
                        val url = request?.url?.toString().orEmpty()
                        if (url.startsWith("http")) {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        }
                        return true
                    }
                }
            }
        },
        update = { webView -> webView.loadDataWithBaseURL(baseUrl, html, "text/html", "UTF-8", null) },
    )
}

private fun Color.css(): String =
    "#" + (toArgb() and 0xFFFFFF).toString(16).padStart(6, '0')

private fun htmlEscape(text: String): String = text
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")

private val RSS_DATE = ThreadLocal.withInitial {
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
}
private val HTML_SCRIPT = Regex("(?is)<script[^>]*>.*?</script>")
private val HTML_STYLE = Regex("(?is)<style[^>]*>.*?</style>")
private val HTML_IFRAME = Regex("(?is)<iframe[^>]*>.*?</iframe>")
private val HTML_BASE = Regex("(?is)<base\\b[^>]*>")
private val HTML_SHELL = Regex("(?is)</?html[^>]*>|</?head[^>]*>|</?body[^>]*>")
private val HTML_EVENT_ATTR = Regex("(?is)\\son[a-z]+\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)")
private val HTML_JS_HREF = Regex("(?is)href\\s*=\\s*([\"'])javascript:[^\"']*\\1")
private val HTML_IMG = Regex("(?is)<img\\b([^>]*)>")
private val HTML_LAZY_SRC = Regex("(?is)\\bdata-(?:original|src|lazy-src)\\s*=\\s*[\"']([^\"']+)[\"']")
private val HTML_SRC_ATTR = Regex("(?is)\\bsrc\\s*=")

/** 只留正文里安全的排版与图片，去掉脚本、样式覆盖、事件属性和懒加载占位。 */
private fun sanitizeRssHtml(html: String): String {
    var s = html
    s = HTML_SCRIPT.replace(s, "")
    s = HTML_STYLE.replace(s, "")
    s = HTML_IFRAME.replace(s, "")
    s = HTML_BASE.replace(s, "")
    s = HTML_SHELL.replace(s, "")
    s = HTML_EVENT_ATTR.replace(s, "")
    s = HTML_JS_HREF.replace(s, "href=\"#\"")
    // 不少站点把图片放在 data-src / data-original，WebView 不跑 JS 时补回 src
    s = HTML_IMG.replace(s) { m ->
        val attrs = m.groupValues[1]
        val lazy = HTML_LAZY_SRC.find(attrs)?.groupValues?.get(1)
        if (!lazy.isNullOrBlank() && !HTML_SRC_ATTR.containsMatchIn(attrs)) {
            "<img src=\"${lazy.replace("\"", "%22")}\"$attrs>"
        } else {
            m.value
        }
    }
    return s
}

private fun buildArticleHtml(article: RssArticle, feed: RssFeed, colors: PrismColors): String {
    val bg = colors.surface.css()
    val ink = colors.onSurface.css()
    val muted = colors.onSurfaceVariant.css()
    val link = colors.primary.css()
    val line = colors.outlineVariant.css()
    val scheme = if (colors.dark) "dark" else "light"

    val meta = buildString {
        append(feed.title)
        val t = formatDate(article.timestamp, article.pubDate)
        if (t.isNotBlank()) {
            append("  ·  ").append(t)
        }
        if (article.author.isNotBlank()) {
            append("  ·  ").append(article.author)
        }
    }

    return """
        <!doctype html><html><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <style>
        :root{color-scheme:$scheme}
        html,body{margin:0;padding:0;background:$bg;color:$ink}
        body{font-family:-apple-system,BlinkMacSystemFont,"Noto Sans SC","PingFang SC","Microsoft YaHei",sans-serif;font-size:17px;line-height:1.65;padding:18px 18px 48px;word-wrap:break-word;overflow-wrap:break-word}
        h1,h2,h3,h4{line-height:1.35;font-weight:600;margin:20px 0 10px}
        h1{font-size:22px;margin:0 0 8px}
        p{margin:0 0 16px}
        a{color:$link;text-decoration:none}
        img{max-width:100%!important;height:auto!important;border-radius:12px;display:block;margin:12px auto}
        figure{margin:12px 0;text-align:center}
        figcaption{color:$muted;font-size:13px;margin-top:6px}
        blockquote{margin:16px 0;padding:6px 14px;border-left:3px solid $line;color:$muted}
        pre{white-space:pre-wrap;overflow-x:auto;background:$muted;padding:12px;border-radius:10px}
        code{font-family:monospace}
        table{max-width:100%;border-collapse:collapse;display:block;overflow-x:auto}
        td,th{border:1px solid $line;padding:6px 10px}
        hr{border:0;border-top:1px solid $line;margin:20px 0}
        .meta{color:$muted;font-size:13px;line-height:1.5;margin-bottom:14px}
        .divider{border-top:1px solid $line;margin-bottom:18px}
        iframe,video{display:none}
        </style></head><body>
        <h1>${htmlEscape(article.title)}</h1>
        <div class="meta">${htmlEscape(meta)}</div><div class="divider"></div>
        <article>${sanitizeRssHtml(article.contentHtml)}</article>
        </body></html>
    """.trimIndent()
}

// ---------------------------------------------------------------- 添加 / 管理订阅

@Composable
private fun AddFeedSheet(
    loading: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
    onImportOpml: () -> Unit,
) {
    val context = LocalContext.current
    var url by remember { mutableStateOf("") }

    PrismModalSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        PrismSheetHeader(title = "添加订阅源", subtitle = "粘贴 RSS / Atom 地址，或导入本地 OPML")
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
            MochiTextField(
                value = url,
                onValueChange = { url = it },
                placeholder = "Feed 地址",
                leading = { MochiLucideIcon(
                    name = "link",
                    size = 22.dp,
                    contentDescription = null,
                ) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = {
                    if (url.isNotBlank() && !loading) onSubmit(url.trim())
                }),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrismTonalButton(
                    text = "从剪贴板粘贴",
                    onClick = { readClipboardText(context)?.let { url = it } },
                    modifier = Modifier.weight(1f),
                )
                PrismTonalButton(
                    text = "导入本地 OPML",
                    onClick = onImportOpml,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(12.dp))
            PrismButton(
                text = if (loading) "读取中…" else "读取并订阅",
                enabled = url.isNotBlank() && !loading,
                onClick = { onSubmit(url.trim()) },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun FeedsSheet(
    feeds: List<RssFeed>,
    onDismiss: () -> Unit,
    onAdd: () -> Unit,
    onRefreshAll: () -> Unit,
    onRefresh: (String) -> Unit,
    onDelete: (RssFeed) -> Unit,
) {
    val colors = LocalPrismColors.current
    PrismModalSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        PrismSheetHeader(
            title = "订阅源",
            subtitle = if (feeds.isEmpty()) "还没有订阅" else "${feeds.size} 个来源",
            trailing = {
                PrismBarButton(onClick = onRefreshAll) {
                    MochiLucideIcon(
                        name = "rotate-cw",
                        contentDescription = "全部刷新",
                        tint = colors.onSurface,
                        size = 22.dp,
                        modifier = Modifier.size(20.dp),
                    )
                }
            },
        )
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            if (feeds.isEmpty()) {
                BoxEmptyState(title = "还没有订阅", message = "添加一个 RSS / Atom 地址开始阅读")
            } else {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 440.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    PrismListGroup {
                        feeds.forEachIndexed { i, feed ->
                            PrismListRow(
                                title = feed.title,
                                subtitle = "${feed.articles.size} 篇，来源 ${hostOf(feed.origin)}",
                                showDivider = i < feeds.lastIndex,
                                trailing = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        PrismBarButton(onClick = { onRefresh(feed.origin) }) {
                                            MochiLucideIcon(
                                                name = "rotate-cw",
                                                contentDescription = "刷新",
                                                tint = colors.onSurfaceVariant,
                                                size = 22.dp,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                        PrismBarButton(onClick = { onDelete(feed) }) {
                                            MochiLucideIcon(
                                                name = "trash",
                                                contentDescription = "删除",
                                                tint = colors.onSurfaceVariant,
                                                size = 22.dp,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            PrismButton(text = "添加订阅源", onClick = onAdd, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
        }
    }
}

// ---------------------------------------------------------------- 小工具

private fun normalizeFeedUrl(raw: String): String {
    val t = raw.trim()
    if (t.isEmpty()) return ""
    return when {
        t.startsWith("http://", true) || t.startsWith("https://", true) -> t
        t.startsWith("//") -> "https:$t"
        else -> "https://$t"
    }
}

private fun hostOf(url: String): String =
    runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("").ifBlank { url }

private fun readClipboardText(context: Context): String? = runCatching {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()?.ifBlank { null }
}.getOrNull()

private fun openOriginal(context: Context, url: String) {
    if (url.isBlank()) {
        toast(context, "这篇文章没有原文链接")
        return
    }
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }.onFailure { toast(context, "没有浏览器能打开") }
}

private fun formatDate(timestamp: Long, raw: String): String {
    if (timestamp <= 0L) return raw.take(24)
    return runCatching {
        RSS_DATE.get()!!.format(Date(timestamp))
    }.getOrDefault(raw.take(24))
}
