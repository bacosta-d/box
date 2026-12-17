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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bacosta.d.box.index.IndexCategory
import com.bacosta.d.box.index.IndexEntry
import com.bacosta.d.box.index.ResourceIndex
import com.bacosta.d.box.core.BoxAgents
import com.bacosta.d.box.core.BoxHttp
import com.bacosta.d.box.novel.NovelApi
import com.bacosta.d.box.novel.NovelImportResult
import com.bacosta.d.box.novel.NovelStore
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSheetHeader
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import io.github.prism.ui.squircle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.IOException
import java.util.Locale

/**
 * 网络资源索引：第一批分类是「阅读书源」，数据来自 liufuyou/read 的公开索引。
 *
 * 书源合集可以直接下载并合并进 box 的小说书源；站点和工具只打开/复制链接。
 * 书源不是纯文本，可能执行 JS；页面明确提示只导入可信来源，且不在索引里内置书源内容。
 */
@Composable
fun ResourceIndexPage(onBack: () -> Unit, onOpenNovel: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<IndexEntry?>(null) }
    var pendingImport by remember { mutableStateOf<IndexEntry?>(null) }
    var importing by remember { mutableStateOf<IndexEntry?>(null) }

    val all = ResourceIndex.entries
    val counts = remember(all) { all.groupingBy { it.category }.eachCount() }
    val categoryChips = remember(counts) {
        listOf("all" to all.size) + ResourceIndex.categories.map { it.key to (counts[it] ?: 0) }
    }
    val shown = remember(all, query, category) {
        val word = query.trim().lowercase(Locale.getDefault())
        all.filter { entry ->
            (category == null || entry.category.key == category) &&
                (word.isEmpty() ||
                    entry.title.lowercase(Locale.getDefault()).contains(word) ||
                    entry.summary.lowercase(Locale.getDefault()).contains(word) ||
                    entry.category.label.lowercase(Locale.getDefault()).contains(word) ||
                    entry.url.lowercase(Locale.getDefault()).contains(word))
        }
    }

    fun startImport(entry: IndexEntry) {
        if (importing != null) return
        importing = entry
        scope.launch {
            val outcome = runCatching {
                withContext(Dispatchers.IO) { importBookSources(context, entry) }
            }
            importing = null
            outcome.onSuccess { result ->
                selected = null
                toast(context, "导入完成：新增 ${result.added}，更新 ${result.updated}")
                onOpenNovel()
            }.onFailure {
                toast(context, "导入失败：${it.message ?: "网络不可用"}")
            }
        }
    }

    PrismScaffold(
        title = "资源索引",
        subtitle = "外部资源导航",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            PrismBarButton(onClick = onOpenNovel) {
                Icon(
                    Icons.Rounded.Book,
                    contentDescription = "打开小说",
                    tint = colors.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = 48.dp,
            ),
        ) {
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    PrismSearchField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = "搜书源、站点或工具",
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        categoryChips.forEach { (key, count) ->
                            val label = if (key == "all") "全部" else {
                                IndexCategory.entries.first { it.key == key }.label
                            }
                            PrismChip(
                                text = "$label $count",
                                selected = (category ?: "all") == key,
                                onClick = { category = key.takeUnless { it == "all" } },
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "外部资源可能执行脚本或请求第三方接口，只使用可信来源；本工具只做索引与转交。",
                        style = PrismType.Caption1,
                        color = colors.onSurfaceVariant,
                    )
                }
            }

            item {
                PrismListFooter(
                    if (shown.size == all.size) {
                        "${all.size} 条资源 · 数据来自 liufuyou/read"
                    } else {
                        "筛选出 ${shown.size} / ${all.size} 条资源"
                    },
                )
            }

            if (shown.isEmpty()) {
                item {
                    BoxEmptyState(
                        title = "没有匹配的资源",
                        message = "换个关键词，或切换到其他分类。",
                    )
                }
            } else {
                items(shown, key = { it.id }) { entry ->
                    ResourceIndexCard(entry = entry, onClick = { selected = entry })
                }
            }

            item {
                Spacer(Modifier.height(22.dp))
                PrismSectionHeader("本机")
                PrismListGroup {
                    PrismListRow(
                        title = "小说书源管理",
                        subtitle = "查看已导入书源、搜索与阅读",
                        leading = { BoxLeadingGlyph(Icons.Rounded.Book) },
                        onClick = onOpenNovel,
                    )
                }
                PrismSectionHeader("数据来源")
                PrismListGroup {
                    ResourceIndex.sources.forEachIndexed { index, (name, url) ->
                        PrismListRow(
                            title = name,
                            subtitle = "资源索引来源",
                            leading = { BoxLeadingGlyph(Icons.Rounded.FolderOpen) },
                            trailing = {
                                BoxCopyButton(url, "链接")
                            },
                            showDivider = index != ResourceIndex.sources.lastIndex,
                            onClick = { openIndexUrl(context, url) },
                        )
                    }
                }
                PrismListFooter(
                    "各资源版权归原作者；书源、GKD 规则和洛雪音源可能执行脚本或请求第三方接口，" +
                        "免费额度与可用性也会变化。索引不内置内容，只提供入口与复制。",
                )
                Spacer(Modifier.height(36.dp))
            }
        }
    }

    selected?.let { entry ->
        ResourceIndexDetail(
            entry = entry,
            onDismiss = { selected = null },
            onImport = { pendingImport = entry },
        )
    }

    pendingImport?.let { entry ->
        PrismAlert(
            title = "导入 ${entry.count ?: "这份"}书源？",
            message = "会下载书源 JSON 并合并进 box 的小说书源。书源可以执行 JS，" +
                "请确认来源可信；已存在的书源会更新规则，不会重复添加。",
            confirmText = "导入",
            onDismiss = { pendingImport = null },
            onConfirm = {
                pendingImport = null
                startImport(entry)
            },
        )
    }

    importing?.let { entry ->
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
            ),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 48.dp),
                contentAlignment = Alignment.Center,
            ) {
                PrismCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            color = colors.primary,
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "正在下载并导入书源…",
                                style = PrismType.Headline,
                                color = colors.onSurface,
                            )
                            Text(
                                text = entry.title,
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
    }
}

@Composable
private fun ResourceIndexCard(entry: IndexEntry, onClick: () -> Unit) {
    val colors = LocalPrismColors.current
    PrismCard(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp),
        padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        onClick = onClick,
    ) {
        Row(verticalAlignment = Alignment.Top) {
            IndexGlyph(entry.category)
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = entry.title,
                        style = PrismType.Headline,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (entry.badge != null) {
                        Spacer(Modifier.width(8.dp))
                        BoxTagChip(entry.badge)
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = entry.summary,
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(7.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BoxTagChip(entry.category.label)
                    entry.count?.let {
                        Spacer(Modifier.width(6.dp))
                        BoxTagChip(it)
                    }
                    entry.size?.let {
                        Spacer(Modifier.width(6.dp))
                        BoxTagChip(it)
                    }
                    Spacer(Modifier.weight(1f))
                    if (entry.isImportable) {
                        Text(
                            text = "可导入",
                            style = PrismType.Caption1Emphasized,
                            color = colors.primary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ResourceIndexDetail(
    entry: IndexEntry,
    onDismiss: () -> Unit,
    onImport: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val linkUrls = entry.importUrls.ifEmpty { entry.mirrorUrls }

    PrismModalSheet(
        onDismissRequest = onDismiss,
        skipPartiallyExpanded = true,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            PrismSheetHeader(
                title = entry.title,
                subtitle = listOfNotNull(entry.category.label, entry.count, entry.size)
                    .joinToString(" · "),
                leadingSlot = { IndexGlyph(entry.category, size = 42.dp) },
            )
            Column(Modifier.padding(horizontal = 22.dp)) {
                Text(
                    text = entry.summary,
                    style = PrismType.Body,
                    color = colors.onSurface,
                )
                entry.warning?.let { warning ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "注意：$warning",
                        style = PrismType.Footnote,
                        color = colors.error,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "链接：${entry.openUrl}",
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                )
            }

            if (linkUrls.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                PrismSectionHeader(
                    when {
                        entry.isImportable -> "网络导入地址"
                        entry.category == IndexCategory.GKD_SUBSCRIPTION -> "订阅地址"
                        else -> "地址"
                    },
                )
                PrismListGroup {
                    linkUrls.forEachIndexed { index, url ->
                        PrismListRow(
                            title = if (index == 0) "首选" else "镜像 $index",
                            subtitle = url,
                            trailing = { BoxCopyButton(url, "地址") },
                            showDivider = index != linkUrls.lastIndex,
                        )
                    }
                }
                PrismListFooter(
                    when {
                        entry.isImportable -> "导入时从首选开始，失败会自动尝试下一个镜像。"
                        entry.category == IndexCategory.GKD_SUBSCRIPTION ->
                            "复制任一地址，到 GKD 订阅界面的右下角 + 号粘贴导入。"
                        entry.category == IndexCategory.LX_SOURCES && entry.download ->
                            "复制地址到浏览器下载；解压后把 .js 文件导入 LX Music 的本地音源。"
                        else -> "复制地址后到对应应用里导入。"
                    },
                )
            }

            Spacer(Modifier.height(14.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (entry.isImportable) {
                    PrismTonalButton(
                        text = "打开导入页",
                        modifier = Modifier.weight(1f),
                        onClick = { openIndexUrl(context, entry.openUrl) },
                    )
                    PrismButton(
                        text = "导入到小说",
                        modifier = Modifier.weight(1f),
                        onClick = onImport,
                    )
                } else if (entry.copyPrimary) {
                    PrismTonalButton(
                        text = openLabel(entry),
                        modifier = Modifier.weight(1f),
                        onClick = { openIndexUrl(context, entry.openUrl) },
                    )
                    PrismButton(
                        text = copyLabel(entry),
                        modifier = Modifier.weight(1f),
                        onClick = { copyText(context, entry.url, copyLabel(entry)) },
                    )
                } else {
                    PrismTonalButton(
                        text = copyLabel(entry),
                        modifier = Modifier.weight(1f),
                        onClick = { copyText(context, entry.url, copyLabel(entry)) },
                    )
                    PrismButton(
                        text = openLabel(entry),
                        modifier = Modifier.weight(1f),
                        onClick = { openIndexUrl(context, entry.openUrl) },
                    )
                }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun IndexGlyph(category: IndexCategory, size: androidx.compose.ui.unit.Dp = 38.dp) {
    val colors = LocalPrismColors.current
    Box(
        Modifier
            .size(size)
            .clip(squircle(12.dp))
            .background(colors.primary.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = indexIcon(category),
            contentDescription = null,
            tint = colors.primary,
            modifier = Modifier.size(size * 0.56f),
        )
    }
}

private fun indexIcon(category: IndexCategory): ImageVector = when (category) {
    IndexCategory.READ_SOURCES -> Icons.Rounded.Book
    IndexCategory.GKD_SUBSCRIPTION -> Icons.Rounded.Tune
    IndexCategory.LX_SOURCES -> Icons.Rounded.LibraryMusic
    IndexCategory.FREE_TOKEN -> Icons.Rounded.Key
    IndexCategory.SOURCE_SITES -> Icons.Rounded.FolderOpen
    IndexCategory.CLEAN_RULES -> Icons.Rounded.Tune
    IndexCategory.TOOLS -> Icons.Rounded.Settings
}

private fun copyLabel(entry: IndexEntry): String = when {
    entry.category == IndexCategory.GKD_SUBSCRIPTION && entry.copyPrimary -> "复制订阅地址"
    entry.category == IndexCategory.LX_SOURCES && entry.copyPrimary -> "复制音源地址"
    entry.category == IndexCategory.LX_SOURCES && entry.download -> "复制下载地址"
    else -> "复制地址"
}

private fun openLabel(entry: IndexEntry): String = when {
    entry.category == IndexCategory.GKD_SUBSCRIPTION && entry.copyPrimary -> "打开 GKD 官网"
    entry.category == IndexCategory.LX_SOURCES && entry.copyPrimary -> "打开来源页"
    entry.category == IndexCategory.LX_SOURCES && entry.download -> "下载音源包"
    else -> "打开链接"
}

private fun importBookSources(context: android.content.Context, entry: IndexEntry): NovelImportResult {
    val store = NovelStore(context)
    var lastMessage: String? = null
    for (url in entry.importUrls) {
        val parsed = runCatching {
            NovelApi.parseSources(fetchSourceText(url))
        }
            .getOrElse {
                lastMessage = it.message ?: "网络不可用"
                continue
            }
        if (parsed.sources.isEmpty()) {
            lastMessage = parsed.message.ifBlank { "地址没有返回有效书源" }
            continue
        }
        return store.importSources(parsed.sources)
    }
    throw IOException(lastMessage ?: "所有导入地址都失败了")
}

/** 书源包可能 3 MB，普通书源请求的 25s 读超时不够用。 */
private fun fetchSourceText(url: String): String {
    val request = Request.Builder()
        .url(url)
        .header("User-Agent", BoxAgents.CHROME_MOBILE)
        .build()
    BoxHttp.withTimeouts(
        connectMs = 20_000,
        readMs = 120_000,
        writeMs = 20_000,
    ).newCall(request).execute().use { response ->
        if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
        return response.body?.string().orEmpty()
    }
}

private fun openIndexUrl(context: android.content.Context, url: String) {
    if (!url.startsWith("http")) {
        copyText(context, url, "地址")
        return
    }
    val opened = runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    }.getOrDefault(false)
    if (!opened) copyText(context, url, "地址")
}
