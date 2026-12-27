package com.bacosta.d.box

import ui.feice.mochi.icons.MochiLucideIcon

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import ui.feice.mochi.basic.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import io.github.prism.ui.PrismValueRow
import io.github.prism.ui.squircle
import com.bacosta.d.box.core.BoxAgents
import com.bacosta.d.box.core.BoxHttp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * GitHub 商店（代码货架）：推荐 / 星榜 / 搜索 + 项目详情与多版本下载。
 * 推荐与 Release 均滚动到底部加载更多，详情可翻译简介与 README。
 */
@Composable
fun GitHubStorePage(onBack: () -> Unit, onOpenDownloads: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var tab by remember { mutableIntStateOf(0) }
    var keyword by remember { mutableStateOf("") }
    var submittedKeyword by remember { mutableStateOf("") }
    var searchStamp by remember { mutableIntStateOf(0) }
    var results by remember { mutableStateOf<List<GitHubStore.Repo>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var moreError by remember { mutableStateOf<String?>(null) }
    var searched by remember { mutableStateOf(false) }
    var searchPage by remember { mutableIntStateOf(1) }
    var searchHasMore by remember { mutableStateOf(false) }
    var searchToken by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()

    var minStars by remember { mutableIntStateOf(0) }
    var language by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf("") }

    var recommended by remember { mutableStateOf(GitHubStore.recommendedPage(0)) }
    var recommendPage by remember { mutableIntStateOf(1) }

    /** 点开的项目：非空时整个页面切到详情。 */
    var detailFull by remember { mutableStateOf<String?>(null) }

    fun loadMoreRecommended() {
        val page = GitHubStore.recommendedPage(recommendPage)
        if (page.isEmpty()) return
        recommended = recommended + page
        recommendPage += 1
    }

    var rankItems by remember { mutableStateOf<List<GitHubStore.Repo>>(emptyList()) }
    var rankPage by remember { mutableIntStateOf(1) }
    var rankHasMore by remember { mutableStateOf(true) }
    var rankLoading by remember { mutableStateOf(false) }
    var rankError by remember { mutableStateOf<String?>(null) }

    fun loadRank() {
        if (rankLoading || !rankHasMore) return
        rankLoading = true
        scope.launch {
            runCatching { GitHubStore.rankPage(rankPage) }
                .onSuccess { list ->
                    if (list.isEmpty()) {
                        rankHasMore = false
                    } else {
                        rankItems = rankItems + list
                        rankPage += 1
                        if (list.size < 20) rankHasMore = false
                    }
                    rankError = null
                }
                .onFailure { rankError = it.message ?: "加载星榜失败" }
            rankLoading = false
        }
    }

    // 详情页的系统返回键先退回商店列表；列表再退才离开工具。
    BackHandler(enabled = detailFull != null) { detailFull = null }

    fun runSearch() {
        val word = keyword.trim()
        if (word.isEmpty()) return
        // 粘贴 GitHub 链接 / owner/repo 时直接进详情，不走搜索。
        val link = GitHubStore.parseLink(word)
        if (link != null) {
            detailFull = link
            return
        }
        submittedKeyword = word
        searchStamp += 1
    }

    // 提交关键词、切换排序或筛选条件时都重新拉第一页：结果跟着排序方式走，不是本地过滤。
    // LaunchedEffect 会在条件再次变化时取消上一轮请求，token 再兜底拦住迟到结果。
    LaunchedEffect(submittedKeyword, sort, language, minStars, searchStamp) {
        val word = submittedKeyword
        if (word.isEmpty()) return@LaunchedEffect
        val token = ++searchToken
        loading = true
        loadingMore = false
        searched = true
        error = null
        moreError = null
        results = emptyList()
        searchPage = 1
        searchHasMore = false
        if (listState.firstVisibleItemIndex > 0) listState.scrollToItem(0)
        val outcome = try {
            Result.success(
                GitHubStore.search(
                    word,
                    page = 1,
                    sort = sort,
                    language = language,
                    minStars = minStars,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
        if (token != searchToken) return@LaunchedEffect
        outcome.onSuccess { list ->
            results = list
            searchHasMore = list.size >= GitHubStore.SEARCH_PER_PAGE
        }.onFailure { error = it.message ?: it.toString() }
        loading = false
    }

    /** 搜索结果滚动到底部：按当前关键词、排序与筛选条件取下一页并去重追加。 */
    fun loadMoreSearch() {
        if (loading || loadingMore || !searchHasMore || submittedKeyword.isBlank()) return
        val token = searchToken
        val word = submittedKeyword
        val next = searchPage + 1
        loadingMore = true
        moreError = null
        scope.launch {
            val outcome = try {
                Result.success(
                    GitHubStore.search(
                        word,
                        page = next,
                        sort = sort,
                        language = language,
                        minStars = minStars,
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Result.failure(e)
            }
            if (token != searchToken) return@launch
            loadingMore = false
            outcome.onSuccess { list ->
                val known = results.mapTo(HashSet()) { it.full }
                val fresh = list.filter { known.add(it.full) }
                results = results + fresh
                searchPage = next
                searchHasMore = list.size >= GitHubStore.SEARCH_PER_PAGE && fresh.isNotEmpty()
            }.onFailure { moreError = it.message ?: it.toString() }
        }
    }

    // 搜索结果滚到底部（倒数 2 项内）自动取下一页；条件或排序变化后由 token 拦住旧分页。
    LaunchedEffect(listState, tab) {
        if (tab != 2) return@LaunchedEffect
        snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            last to info.totalItemsCount
        }.collect { (last, total) ->
            if (total > 0 && last >= total - 2) loadMoreSearch()
        }
    }

    if (detailFull != null) {
        GitHubStoreDetailScreen(
            full = detailFull!!,
            onBack = { detailFull = null },
            onOpenDownloads = onOpenDownloads,
        )
        return
    }

    PrismScaffold(
        title = "GitHub 商店",
        subtitle = "开源项目浏览与下载",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxHelpButton(
                ToolHelp(
                    title = "GitHub 商店",
                    sections = listOf(
                        helpText(
                            "只显示最新版本，点一条开始下载。",
                        ),
                    ),
                ),
            )
        },
    ) { padding ->
        BoxSwipeTabs(
            options = listOf("推荐", "星榜", "搜索"),
            selected = tab,
            onSelect = { tab = it },
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding()),
            pageModifier = Modifier.fillMaxSize(),
        ) { page ->
            LazyColumn(
                state = if (page == 2) listState else rememberLazyListState(),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 40.dp),
            ) {
                if (page == 0) {
                    item {
                        PrismSectionHeader(
                            title = "推荐",
                            caption = "上滑加载更多，点开看详情与下载",
                            first = true,
                        )
                    }
                    itemsIndexed(recommended, key = { _, repo -> repo.full }) { index, repo ->
                        RepoRow(
                            index = index + 1,
                            repo = repo,
                            showDivider = index != recommended.lastIndex,
                            onClick = { detailFull = repo.full },
                        )
                    }
                    item {
                        LaunchedEffect(recommendPage) { loadMoreRecommended() }
                        BoxLoadingHint("上滑加载更多推荐…", Modifier.fillMaxWidth())
                    }
                }
                if (page == 1) {
                    item {
                        PrismSectionHeader(
                            title = "星榜",
                            caption = "topic:android-app，按星标降序",
                            first = true,
                        )
                    }
                    itemsIndexed(rankItems, key = { _, repo -> repo.full }) { index, repo ->
                        RepoRow(
                            index = index + 1,
                            repo = repo,
                            showDivider = index != rankItems.lastIndex,
                            onClick = { detailFull = repo.full },
                        )
                    }
                    if (rankError != null) {
                        item { BoxEmptyState(title = "星榜加载失败", message = rankError ?: "稍后再试") }
                    }
                    item {
                        if (rankHasMore) {
                            LaunchedEffect(rankPage) { loadRank() }
                            BoxLoadingHint("加载更多星榜…", Modifier.fillMaxWidth())
                        } else if (rankItems.isNotEmpty()) {
                            PrismListFooter("已加载全部 ${rankItems.size} 个项目")
                        }
                    }
                }
                if (page == 2) {
                    item {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            PrismSearchField(
                                value = keyword,
                                onValueChange = { keyword = it },
                                placeholder = "搜项目名 / 作者，或粘贴 GitHub 链接（回车搜索）",
                                keyboardOptions = KeyboardOptions(
                                    imeAction = ImeAction.Search,
                                    autoCorrectEnabled = false,
                                ),
                                keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                            )
                        }
                    }

                    item {
                        FilterChips(
                            minStars = minStars,
                            onStars = { minStars = it },
                            language = language,
                            onLanguage = { language = it },
                            sort = sort,
                            onSort = { sort = it },
                        )
                    }

                    if (loading) {
                        item { BoxLoadingHint("正在搜索「$submittedKeyword」…", Modifier.fillMaxWidth()) }
                    } else if (error != null) {
                        item {
                            BoxEmptyState(
                                title = "搜索失败",
                                message = error ?: "稍后再试",
                                action = { PrismTonalButton(text = "重试", onClick = { searchStamp += 1 }) },
                            )
                        }
                    } else if (results.isNotEmpty()) {
                        item {
                            PrismSectionHeader(title = "结果", caption = "${results.size} 个仓库", first = true)
                        }
                        itemsIndexed(results, key = { _, repo -> repo.full }) { index, repo ->
                            RepoRow(
                                index = index + 1,
                                repo = repo,
                                showDivider = index != results.lastIndex,
                                onClick = { detailFull = repo.full },
                            )
                        }
                        item {
                            when {
                                loadingMore -> BoxLoadingHint("加载更多搜索结果…", Modifier.fillMaxWidth())
                                moreError != null -> BoxEmptyState(
                                    title = "加载更多失败",
                                    message = moreError ?: "稍后再试",
                                    action = { PrismTonalButton(text = "重试", onClick = { loadMoreSearch() }) },
                                )
                                searchHasMore -> {
                                    BoxLoadingHint("上滑加载更多搜索结果…", Modifier.fillMaxWidth())
                                }
                                else -> PrismListFooter("已加载全部 ${results.size} 个仓库")
                            }
                        }
                    } else if (searched) {
                        item {
                            BoxEmptyState(title = "没有搜到项目", message = "换个关键词或放宽筛选再试")
                        }
                    } else {
                        item {
                            BoxEmptyState(
                                title = "搜点什么",
                                message = "输入项目名、作者或仓库链接后回车",
                            )
                        }
                    }
                }
            }
        }
    }

}

/** 一行筛选条件：星标 / 语言 / 排序，横向滚动，选中态用强调色胶囊。 */
@Composable
private fun FilterChips(
    minStars: Int,
    onStars: (Int) -> Unit,
    language: String,
    onLanguage: (String) -> Unit,
    sort: String,
    onSort: (String) -> Unit,
) {
    val starOptions = listOf("不限" to 0, "100+" to 100, "1k+" to 1000, "10k+" to 10000, "50k+" to 50000)
    val langOptions = listOf("全部", "Java", "Kotlin", "Python", "JavaScript", "TypeScript", "C++", "Go", "Rust", "Dart")
    val sortOptions = listOf("最佳匹配" to "", "最多星标" to "stars", "最多 Fork" to "forks", "最近更新" to "updated")
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ChipLine("星标") {
            starOptions.forEach { (label, value) ->
                PrismChip(text = label, selected = minStars == value, onClick = { onStars(value) })
            }
        }
        ChipLine("语言") {
            langOptions.forEach { label ->
                val value = if (label == "全部") "" else label
                PrismChip(text = label, selected = language == value, onClick = { onLanguage(value) })
            }
        }
        ChipLine("排序") {
            sortOptions.forEach { (label, value) ->
                PrismChip(text = label, selected = sort == value, onClick = { onSort(value) })
            }
        }
    }
}

@Composable
private fun ChipLine(label: String, content: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text = label, style = PrismType.Footnote, color = LocalPrismColors.current.onSurfaceVariant)
        content()
    }
}

/** 列表里的一张仓库卡片：项目图标 + 路径 + 简介 + 星标。 */
@Composable
private fun RepoRow(
    index: Int,
    repo: GitHubStore.Repo,
    showDivider: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalPrismColors.current
    PrismListRow(
        title = repo.full,
        subtitle = buildString {
            if (repo.desc.isNotBlank()) append(repo.desc)
            if (repo.language.isNotBlank()) {
                if (isNotEmpty()) append(" · ")
                append(repo.language)
            }
            if (repo.pushedAt.isNotBlank()) {
                if (isNotEmpty()) append(" · ")
                append(repo.pushedAt)
            }
        }.ifBlank { repo.full },
        leading = { RepoIcon(repo.avatarUrl) },
        trailing = {
            if (repo.stars >= 0) {
                Text(
                    text = "★ ${compactStars(repo.stars)}",
                    style = PrismType.Footnote,
                    color = colors.primary,
                )
            }
        },
        showDivider = showDivider,
        onClick = onClick,
    )
}

/** 行首项目图标：GitHub 头像；拉不到时用中性代码图标占位，不回退到首字母。 */
@Composable
private fun RepoIcon(url: String) {
    val colors = LocalPrismColors.current
    val bitmap by produceState<Bitmap?>(null, url) {
        value = if (url.isBlank()) null else withContext(Dispatchers.IO) { loadRepoIcon(url) }
    }
    Box(
        Modifier
            .size(40.dp)
            .clip(squircle(10.dp))
            .background(colors.onSurface.copy(alpha = 0.08f)),
        contentAlignment = Alignment.Center,
    ) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(40.dp),
            )
        } else {
            MochiLucideIcon(
                name = "code",
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                size = 22.dp,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** 头像下载客户端：共享连接池，超时比接口短。 */
private val repoIconClient: OkHttpClient by lazy {
    BoxHttp.withTimeouts(connectMs = 10_000, readMs = 15_000)
}

/** 头像内存缓存，按字节计容量 8 MiB，滚动时避免反复下载。 */
private object RepoIconCache {
    private const val MAX_BYTES = 8 * 1024 * 1024
    private val cache = object : LruCache<String, Bitmap>(MAX_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = maxOf(1, value.byteCount)
    }
    fun get(url: String): Bitmap? = cache.get(url)
    fun put(url: String, bitmap: Bitmap) { cache.put(url, bitmap) }
}

private fun loadRepoIcon(url: String): Bitmap? {
    RepoIconCache.get(url)?.let { return it }
    val candidates = if (url.startsWith("https://github.com/") ||
        url.startsWith("https://avatars.githubusercontent.com/")
    ) {
        listOf(url, "${GitHub.MIRROR}/$url")
    } else {
        listOf(url)
    }
    for (candidate in candidates) {
        val bytes = runCatching {
            val request = Request.Builder()
                .url(candidate)
                .header("User-Agent", BoxAgents.CHROME_MOBILE)
                .build()
            repoIconClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) response.body?.bytes() else null
            }
        }.getOrNull() ?: continue
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / sample > 96 || bounds.outHeight / sample > 96) sample *= 2
        val bitmap = BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: continue
        RepoIconCache.put(url, bitmap)
        return bitmap
    }
    return null
}

private fun compactStars(stars: Long): String = when {
    stars >= 1000 -> String.format(java.util.Locale.US, "%.1fk", stars / 1000.0)
    else -> stars.toString()
}

/** 项目详情：仓库信息 + 最新版本下载 + README（自动翻译成中文）。 */
@Composable
private fun GitHubStoreDetailScreen(
    full: String,
    onBack: () -> Unit,
    onOpenDownloads: () -> Unit,
) {
    val context = LocalContext.current

    var detail by remember { mutableStateOf<GitHubStore.Detail?>(null) }
    var release by remember { mutableStateOf<GitHub.Release?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var readmeOpen by remember { mutableStateOf(true) }

    // 自动翻译状态：简介先翻并替换；README 逐行翻，增量刷新。
    var translating by remember { mutableStateOf(false) }
    var translatedDesc by remember { mutableStateOf<String?>(null) }
    var showOriginal by remember { mutableStateOf(false) }
    var readmeLines by remember { mutableStateOf<List<String>>(emptyList()) }
    var readmeTranslating by remember { mutableStateOf(false) }

    LaunchedEffect(full) {
        loading = true
        error = null
        translatedDesc = null
        showOriginal = false
        readmeLines = emptyList()
        readmeTranslating = false
        val d = runCatching { GitHubStore.detail(full) }
        detail = d.getOrNull()
        error = d.exceptionOrNull()?.message ?: detail?.error
        release = runCatching { GitHubStore.releases(full, 1, perPage = 1) }
            .getOrElse { emptyList() }
            .firstOrNull()
        loading = false
        val loaded = detail
        if (loaded != null && loaded.error == null) {
            translating = true
            if (loaded.desc.isNotBlank()) {
                val result = runCatching { GitHubStoreTranslate.translateText(loaded.desc) }.getOrNull()
                if (!result.isNullOrBlank()) translatedDesc = result
            }
            translating = false
            if (loaded.readme.isNotBlank()) {
                readmeTranslating = true
                val base = loaded.readme.lines()
                readmeLines = base
                val result = runCatching {
                    GitHubStoreTranslate.translateReadme(loaded.readme) { index, text ->
                        readmeLines = readmeLines.toMutableList().also { it[index] = text }
                    }
                }.getOrNull()
                if (result != null) readmeLines = result
                readmeTranslating = false
            }
        }
    }

    fun openInBrowser() {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/$full"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    val sourceReadme = detail?.readme.orEmpty()
    val readme = remember(readmeLines, showOriginal, sourceReadme) {
        if (!showOriginal && readmeLines.isNotEmpty()) readmeLines.joinToString("\n") else sourceReadme
    }

    PrismScaffold(
        title = full.substringAfter('/'),
        subtitle = full,
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            val d0 = detail
            val hasForeign = d0 != null && (
                (d0.desc.isNotBlank() && !GitHubStoreTranslate.isMostlyChinese(d0.desc)) ||
                    (d0.readme.isNotBlank() && !GitHubStoreTranslate.isMostlyChinese(d0.readme))
                )
            if (hasForeign) {
                PrismBarButton(onClick = { showOriginal = !showOriginal }) {
                    MochiLucideIcon(
                        name = "languages",
                        contentDescription = if (showOriginal) "看译文" else "看原文",
                        tint = if (showOriginal) LocalPrismColors.current.onSurface
                        else LocalPrismColors.current.primary,
                        size = 22.dp,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = 40.dp,
            ),
        ) {
            if (loading) {
                item { BoxLoadingHint("正在读取项目详情…", Modifier.fillMaxWidth()) }
            } else if (error != null && detail == null) {
                item { BoxEmptyState(title = "读取失败", message = error ?: "稍后再试") }
            } else {
                val d = detail
                if (d != null && d.error == null) {
                    item {
                        PrismSectionHeader(title = "项目", first = true)
                        PrismListGroup {
                            PrismListRow(
                                title = d.author,
                                subtitle = if (!showOriginal && translatedDesc != null) translatedDesc!!
                                else d.desc.ifBlank { "暂无简介" },
                                leading = { RepoIcon(d.avatar) },
                                trailing = {
                                    if (translating && !showOriginal) {
                                        Text("翻译中…", style = PrismType.Footnote, color = LocalPrismColors.current.onSurfaceVariant)
                                    } else if (!showOriginal && translatedDesc != null) {
                                        Text("中文", style = PrismType.Footnote, color = LocalPrismColors.current.primary)
                                    }
                                },
                                showDivider = true,
                                onClick = { openInBrowser() },
                            )
                            PrismValueRow(
                                title = "星标 / Fork / Issue",
                                value = "${compactStars(d.stars)} / ${compactStars(d.forks)} / ${compactStars(d.issues)}",
                            )
                            PrismValueRow(
                                title = "语言 / 许可证",
                                value = listOf(d.language, d.license).filter { it.isNotBlank() }
                                    .joinToString(" · ").ifBlank { "—" },
                            )
                            if (d.updated.isNotBlank()) {
                                PrismValueRow(title = "最近更新", value = d.updated)
                            }
                            if (d.topics.isNotEmpty()) {
                                PrismListRow(title = "标签", subtitle = d.topics.joinToString(" · "))
                            }
                            if (d.homepage.isNotBlank()) {
                                PrismListRow(
                                    title = "项目主页",
                                    subtitle = d.homepage,
                                    onClick = {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse(d.homepage))
                                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                            )
                                        }
                                    },
                                )
                            }
                            PrismListRow(
                                title = "在浏览器打开 GitHub",
                                subtitle = "https://github.com/$full",
                                onClick = { openInBrowser() },
                            )
                        }
                    }
                }

                item {
                    PrismSectionHeader(
                        title = "下载",
                        caption = release?.tag?.ifBlank { release?.name }.orEmpty().ifBlank { "最新版本" },
                        first = true,
                    )
                }
                if (release == null) {
                    item {
                        PrismListGroup {
                            PrismListRow(
                                title = "没有可下载的文件",
                                subtitle = "可打开仓库页手动下载源码",
                                onClick = { openInBrowser() },
                            )
                        }
                    }
                } else {
                    item {
                        PrismListGroup {
                            val assets = release!!.assets
                            assets.forEachIndexed { ai, asset ->
                                PrismListRow(
                                    title = asset.name,
                                    subtitle = buildString {
                                        append(if (asset.sizeBytes > 0) asset.sizeBytes.formatBytes() else "大小未知")
                                        if (asset.source) append(" · 源码包")
                                    },
                                    showDivider = ai != assets.lastIndex,
                                    onClick = {
                                        SystemDownload.file(
                                            context,
                                            GitHub.mirrored(asset.url, BoxPrefs(context).githubMirror),
                                            asset.name,
                                            SystemDownload.Sub.GITHUB,
                                        )
                                        onOpenDownloads()
                                    },
                                    trailing = {
                                        BoxCopyButton(
                                            GitHub.mirrored(asset.url, BoxPrefs(context).githubMirror),
                                            "复制",
                                        )
                                    },
                                )
                            }
                        }
                    }
                }

                if (sourceReadme.isNotBlank()) {
                    item {
                        PrismSectionHeader(
                            title = "README",
                            caption = buildString {
                                if (readmeTranslating && !showOriginal) append("翻译中，")
                                else if (!showOriginal && readmeLines.isNotEmpty() &&
                                    !GitHubStoreTranslate.isMostlyChinese(sourceReadme)
                                ) append("中文，")
                                append(if (readmeOpen) "收起" else "展开")
                            },
                        )
                        PrismPressSurface(
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            onClick = { readmeOpen = !readmeOpen },
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                if (readmeOpen) {
                                    ReadmeContent(readme, d?.full ?: full, d?.branch.orEmpty())
                                } else {
                                    Text(
                                        text = readme.lineSequence().first { it.isNotBlank() }.take(80),
                                        style = PrismType.Footnote,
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
        }
    }
}

private val README_IMAGE = Regex("!\\[([^]]*)]\\(([^)\\s]+)(?:\\s+\"[^\"]*\")?\\)")
private val README_HTML_IMG = Regex(
    "(?i)<img[^>]+src=[\"']([^\"']+)[\"'][^>]*>",
)
private val README_ALT = Regex("(?i)alt=[\"']([^\"']*)[\"']")
private val README_HEADING = Regex("(?i)<h([1-6])[^>]*>(.*?)</h\\1>")
private val README_LI = Regex("(?i)<li[^>]*>(.*?)</li>")

/** 极简 README 渲染：标题加粗、代码块等宽、列表加点，Markdown / HTML 图片直接加载。 */
@Composable
private fun ReadmeContent(readme: String, full: String, branch: String) {
    val colors = LocalPrismColors.current
    var code = false
    readme.lineSequence().take(300).forEach { raw ->
        val line = raw.trimEnd()
        val trimmed = line.trim()
        val htmlHeadingMatch = README_HEADING.find(trimmed)
        val htmlLiMatch = README_LI.find(trimmed)
        when {
            trimmed.startsWith("```") -> code = !code
            trimmed.isBlank() -> Spacer(Modifier.height(4.dp))
            code -> Text(
                text = line,
                style = PrismType.Footnote.copy(fontFamily = FontFamily.Monospace),
                color = colors.onSurfaceVariant,
            )
            htmlHeadingMatch != null -> {
                val text = GitHubStoreTranslate.plainText(htmlHeadingMatch.groupValues[2])
                if (text.isNotBlank()) {
                    Text(
                        text = text,
                        style = PrismType.SubheadlineEmphasized,
                        color = colors.onSurface,
                    )
                }
            }
            trimmed.startsWith("#") -> Text(
                text = trimmed.trimStart('#').trim(),
                style = PrismType.SubheadlineEmphasized,
                color = colors.onSurface,
            )
            trimmed.startsWith(">") -> Text(
                text = trimmed.trimStart('>').trim(),
                style = PrismType.Footnote,
                color = colors.onSurfaceVariant,
            )
            trimmed.startsWith("- ") || trimmed.startsWith("* ") -> Text(
                text = "• ${trimmed.substring(2)}",
                style = PrismType.Body,
                color = colors.onSurface,
            )
            htmlLiMatch != null -> {
                val text = GitHubStoreTranslate.plainText(htmlLiMatch.groupValues[1])
                if (text.isNotBlank()) {
                    Text(
                        text = "• $text",
                        style = PrismType.Body,
                        color = colors.onSurface,
                    )
                }
            }
            else -> ReadmeRichLine(line, full, branch)
        }
    }
}

@Composable
private fun ReadmeRichLine(line: String, full: String, branch: String) {
    val colors = LocalPrismColors.current
    val matches = (README_IMAGE.findAll(line) + README_HTML_IMG.findAll(line))
        .sortedBy { it.range.first }
        .toList()
    if (matches.isEmpty()) {
        val text = GitHubStoreTranslate.plainText(line)
        if (text.isNotBlank()) {
            Text(text = text, style = PrismType.Body, color = colors.onSurface)
        }
        return
    }
    var cursor = 0
    matches.forEach { match ->
        val before = line.substring(cursor, match.range.first)
        val beforeText = GitHubStoreTranslate.plainText(before)
        if (beforeText.isNotBlank()) {
            Text(text = beforeText, style = PrismType.Body, color = colors.onSurface)
        }
        val matched = match.value
        val alt: String
        val url: String
        if (matched.startsWith("![")) {
            alt = match.groupValues[1]
            url = match.groupValues[2]
        } else {
            alt = README_ALT.find(matched)?.groupValues?.get(1).orEmpty()
            url = match.groupValues[1]
        }
        val resolved = resolveReadmeImage(url, full, branch)
        if (resolved.isNotBlank()) {
            ReadmeImage(resolved, alt)
            Spacer(Modifier.height(6.dp))
        }
        cursor = match.range.last + 1
    }
    val after = line.substring(cursor)
    val afterText = GitHubStoreTranslate.plainText(after)
    if (afterText.isNotBlank()) {
        Text(text = afterText, style = PrismType.Body, color = colors.onSurface)
    }
}

/** 相对图片路径按 raw.githubusercontent.com 拼；GitHub blob/raw 链接转成真正的 raw 链接。 */
private fun resolveReadmeImage(url: String, full: String, branch: String): String {
    val src = url.trim().replace("&amp;", "&")
    if (src.isBlank() || src.startsWith("data:")) return ""
    val base = "https://raw.githubusercontent.com/$full/${branch.ifBlank { "HEAD" }}/"
    val normalized = when {
        src.startsWith("https://", true) || src.startsWith("http://", true) -> src
        src.startsWith("//") -> "https:$src"
        else -> base + src.removePrefix("/").removePrefix("./")
    }
    return normalized
        .replace("https://github.com/$full/raw/", "https://raw.githubusercontent.com/$full/")
        .replace("https://github.com/$full/blob/", "https://raw.githubusercontent.com/$full/")
        .replace(" ", "%20")
}

@Composable
private fun ReadmeImage(url: String, alt: String) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(null, url) {
        value = withContext(Dispatchers.IO) { loadReadmeImage(url) }
    }
    val image = bitmap
    if (image == null) {
        if (alt.isNotBlank()) {
            Text(
                text = alt,
                style = PrismType.Footnote,
                color = LocalPrismColors.current.onSurfaceVariant,
            )
        }
        return
    }
    Image(
        bitmap = image.asImageBitmap(),
        contentDescription = alt.ifBlank { "README 图片" },
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 320.dp)
            .clip(squircle(8.dp))
            .clickable {
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(url))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            },
    )
}

private val readmeImageClient: OkHttpClient by lazy {
    BoxHttp.withTimeouts(connectMs = 10_000, readMs = 25_000)
}

private object ReadmeImageCache {
    private const val MAX_BYTES = 32 * 1024 * 1024
    private val cache = object : LruCache<String, Bitmap>(MAX_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = maxOf(1, value.byteCount)
    }
    fun get(url: String): Bitmap? = cache.get(url)
    fun put(url: String, bitmap: Bitmap) { cache.put(url, bitmap) }
}

private fun loadReadmeImage(url: String): Bitmap? {
    ReadmeImageCache.get(url)?.let { return it }
    val candidates = if (url.startsWith("https://raw.githubusercontent.com/")) {
        listOf(url, "${GitHub.MIRROR}/$url")
    } else {
        listOf(url)
    }
    for (candidate in candidates) {
        val bytes = runCatching {
            val request = Request.Builder()
                .url(candidate)
                .header("User-Agent", BoxAgents.CHROME_MOBILE)
                .build()
            readmeImageClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) response.body?.bytes() else null
            }
        }.getOrNull() ?: continue
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / sample > 1080 || bounds.outHeight / sample > 1080) sample *= 2
        val bitmap = BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: continue
        ReadmeImageCache.put(url, bitmap)
        return bitmap
    }
    return null
}
