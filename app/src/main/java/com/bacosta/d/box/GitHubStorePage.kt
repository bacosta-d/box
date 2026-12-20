package com.bacosta.d.box

import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.prism.ui.ListInset
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismType
import io.github.prism.ui.PrismValueRow
import kotlinx.coroutines.launch

/**
 * GitHub 商店（代码货架）：推荐 / 星榜 / 搜索 + 项目详情与多版本下载。
 * 数据层 [GitHubStore] 与下载通道 [GitHub] 都来自已有实现，本页只负责组织界面。
 */
@Composable
fun GitHubStorePage(onBack: () -> Unit, onOpenDownloads: () -> Unit) {
    val scope = rememberCoroutineScope()

    var tab by remember { mutableIntStateOf(0) }
    var keyword by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<GitHubStore.Repo>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var searched by remember { mutableStateOf(false) }

    var minStars by remember { mutableIntStateOf(0) }
    var language by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf("") }

    var recommended by remember { mutableStateOf<List<GitHubStore.Repo>>(emptyList()) }
    LaunchedEffect(Unit) { recommended = GitHubStore.recommended() }

    /** 点开的项目：非空时整个页面切到详情。 */
    var detailFull by remember { mutableStateOf<String?>(null) }

    fun runSearch() {
        val word = keyword.trim()
        if (word.isEmpty()) return
        // 与 ghstore 一致：粘贴 GitHub 链接 / owner/repo 时直接进详情，不走搜索。
        val link = GitHubStore.parseLink(word)
        if (link != null) {
            detailFull = link
            return
        }
        scope.launch {
            loading = true
            searched = true
            error = null
            results = emptyList()
            runCatching {
                GitHubStore.search(word, sort = sort, language = language, minStars = minStars)
            }.onSuccess { results = it }
                .onFailure { error = it.message ?: it.toString() }
            loading = false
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
            PrismPressSurface(
                shape = RoundedCornerShape(50),
                onClick = { tab = 0; recommended = GitHubStore.recommended() },
            ) {
                Icon(
                    Icons.Rounded.Refresh,
                    contentDescription = "换一批",
                    tint = LocalPrismColors.current.onSurface,
                    modifier = Modifier
                        .padding(8.dp)
                        .size(20.dp),
                )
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
            item {
                PrismSegmentedControl(
                    options = listOf("推荐", "星榜", "搜索"),
                    selected = tab,
                    onSelect = { tab = it },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }

            when (tab) {
                0 -> {
                    item {
                        PrismSectionHeader(
                            title = "推荐",
                            caption = "每次换一批 · 点开看详情与下载",
                            first = true,
                        )
                        PrismListGroup {
                            recommended.forEachIndexed { index, repo ->
                                RepoRow(
                                    repo = repo,
                                    showDivider = index != recommended.lastIndex,
                                    onClick = { detailFull = repo.full },
                                )
                            }
                        }
                        PrismListFooter("仓库池来自 ghstore 的推荐清单，星标数为快照，实时数据请点开查看。")
                    }
                }

                1 -> {
                    item {
                        PrismSectionHeader(title = "星榜", caption = "按推荐池记录的星标排序", first = true)
                        PrismListGroup {
                            GitHubStore.starRanking.forEachIndexed { index, repo ->
                                RepoRow(
                                    repo = repo,
                                    showDivider = index != GitHubStore.starRanking.lastIndex,
                                    onClick = { detailFull = repo.full },
                                )
                            }
                        }
                    }
                }

                else -> {
                    item {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                            PrismSearchField(
                                value = keyword,
                                onValueChange = { keyword = it },
                                placeholder = "搜项目名 / 作者，或粘贴 GitHub 链接",
                                keyboardOptions = KeyboardOptions(
                                    imeAction = ImeAction.Search,
                                    autoCorrectEnabled = false,
                                ),
                                keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                PrismButton(
                                    text = if (loading) "搜索中…" else "搜索",
                                    onClick = { runSearch() },
                                    enabled = keyword.isNotBlank() && !loading,
                                )
                            }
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
                        item { BoxLoadingHint("正在搜索「${keyword.trim()}」…", Modifier.fillMaxWidth()) }
                    } else if (error != null) {
                        item { BoxEmptyState(title = "搜索失败", message = error ?: "稍后再试") }
                    } else if (results.isNotEmpty()) {
                        item {
                            PrismSectionHeader(title = "结果", caption = "${results.size} 个仓库", first = true)
                            PrismListGroup {
                                results.forEachIndexed { index, repo ->
                                    RepoRow(
                                        repo = repo,
                                        showDivider = index != results.lastIndex,
                                        onClick = { detailFull = repo.full },
                                    )
                                }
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
                                message = "输入项目名、作者，或直接粘贴 GitHub 仓库链接",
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
    Column(Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) {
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

/** 列表里的一张仓库卡片：首字头像 + 路径 + 简介 + 星标 / 语言。 */
@Composable
private fun RepoRow(
    repo: GitHubStore.Repo,
    showDivider: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalPrismColors.current
    Column {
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
            leading = { RepoAvatar(repo.name) },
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
}

@Composable
private fun RepoAvatar(name: String) {
    val colors = LocalPrismColors.current
    Box(
        Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.primary.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = name.take(1).uppercase(),
            style = PrismType.SubheadlineEmphasized,
            color = colors.primary,
        )
    }
}

private fun compactStars(stars: Long): String = when {
    stars >= 1000 -> String.format(java.util.Locale.US, "%.1fk", stars / 1000.0)
    else -> stars.toString()
}

/** 项目详情：仓库信息 + Release 资产下载 + README。 */
@Composable
private fun GitHubStoreDetailScreen(
    full: String,
    onBack: () -> Unit,
    onOpenDownloads: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var detail by remember { mutableStateOf<GitHubStore.Detail?>(null) }
    var releases by remember { mutableStateOf<List<GitHub.Release>>(emptyList()) }
    var selected by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var readmeOpen by remember { mutableStateOf(true) }

    LaunchedEffect(full) {
        loading = true
        error = null
        val d = runCatching { GitHubStore.detail(full) }
        detail = d.getOrNull()
        error = d.exceptionOrNull()?.message ?: detail?.error
        val ref = GitHub.parse("https://github.com/$full")
        releases = if (ref == null) {
            emptyList()
        } else {
            runCatching { GitHub.resolve(ref) }.getOrElse { emptyList() }
        }
        selected = 0
        loading = false
    }

    fun openInBrowser() {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/$full"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    PrismScaffold(
        title = full.substringAfter('/'),
        subtitle = full,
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
                                subtitle = d.desc.ifBlank { "暂无简介" },
                                leading = { RepoAvatar(d.full.substringAfter('/')) },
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
                                PrismListRow(
                                    title = "标签",
                                    subtitle = d.topics.joinToString(" · "),
                                )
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

                val release = releases.getOrNull(selected)
                item {
                    PrismSectionHeader(
                        title = "下载",
                        caption = release?.let { "${it.assets.size} 个文件" } ?: "暂无 Release",
                    )
                    PrismListGroup {
                        if (releases.isEmpty()) {
                            PrismListRow(
                                title = "没有可下载的文件",
                                subtitle = "可打开仓库页手动下载源码",
                                onClick = { openInBrowser() },
                            )
                        } else {
                            BoxDropdownRow(
                                title = "版本",
                                value = release?.tag?.ifBlank { release.name }.orEmpty().ifBlank { "—" },
                                options = releases.mapIndexed { index, item ->
                                    index.toString() to item.tag.ifBlank { item.name }.ifBlank { "—" }
                                },
                                selected = selected.toString(),
                                onPick = { selected = it.toInt() },
                                showDivider = true,
                            )
                            release?.assets?.forEachIndexed { index, asset ->
                                PrismListRow(
                                    title = asset.name,
                                    subtitle = buildString {
                                        append(if (asset.sizeBytes > 0) asset.sizeBytes.formatBytes() else "大小未知")
                                        if (asset.source) append(" · 源码包")
                                    },
                                    showDivider = index != release.assets.lastIndex,
                                    onClick = {
                                        SystemDownload.file(
                                            context,
                                            GitHub.mirrored(asset.url),
                                            asset.name,
                                            SystemDownload.Sub.GITHUB,
                                        )
                                        onOpenDownloads()
                                    },
                                    trailing = { BoxCopyButton(GitHub.mirrored(asset.url), "复制") },
                                )
                            }
                        }
                    }
                    PrismListFooter("点一条开始下载（内置下载器，自动走加速镜像）；右侧只复制地址。")
                }

                val readme = detail?.readme.orEmpty()
                if (readme.isNotBlank()) {
                    item {
                        PrismSectionHeader(
                            title = "README",
                            caption = if (readmeOpen) "收起" else "展开",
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
                                    ReadmeContent(readme)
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

/** 极简 README 渲染：标题加粗、代码块等宽、列表加点，链接保留文字。 */
@Composable
private fun ReadmeContent(readme: String) {
    val colors = LocalPrismColors.current
    var code = false
    readme.lineSequence().take(220).forEach { raw ->
        val line = raw.trimEnd()
        when {
            line.startsWith("```") -> code = !code
            line.isBlank() -> Spacer(Modifier.height(4.dp))
            code -> Text(
                text = line,
                style = PrismType.Footnote.copy(fontFamily = FontFamily.Monospace),
                color = colors.onSurfaceVariant,
            )
            line.startsWith("#") -> Text(
                text = line.trimStart('#').trim(),
                style = PrismType.SubheadlineEmphasized,
                color = colors.onSurface,
            )
            line.startsWith(">") -> Text(
                text = line.trimStart('>').trim(),
                style = PrismType.Footnote,
                color = colors.onSurfaceVariant,
            )
            line.startsWith("- ") || line.startsWith("* ") -> Text(
                text = "• ${line.substring(2)}",
                style = PrismType.Body,
                color = colors.onSurface,
            )
            else -> Text(
                text = line
                    .replace(Regex("!\\[([^]]*)]\\([^)]*\\)"), "$1")
                    .replace(Regex("\\[([^]]*)]\\([^)]*\\)"), "$1")
                    .replace("**", "").replace("`", ""),
                style = PrismType.Body,
                color = colors.onSurface,
            )
        }
    }
}
