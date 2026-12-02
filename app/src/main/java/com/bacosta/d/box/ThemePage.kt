package com.bacosta.d.box

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.LocalPrismSurface
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismGlyphs
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismMetrics
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import kotlinx.coroutines.launch

private const val PAGE_STEP = 12

@Composable
fun ThemePage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var keyword by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(ThemeMarket.KIND_THEME) }
    var os by remember { mutableStateOf("V180") }
    var region by remember { mutableStateOf(ThemeMarket.REGION_CN) }

    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var items by remember { mutableStateOf<List<ThemeMarket.Item>>(emptyList()) }
    var page by remember { mutableIntStateOf(0) }

    var picker by remember { mutableStateOf<String?>(null) }

    var sheetItem by remember { mutableStateOf<ThemeMarket.Item?>(null) }
    var detail by remember { mutableStateOf<ThemeMarket.Detail?>(null) }
    var detailError by remember { mutableStateOf<String?>(null) }
    var detailLoading by remember { mutableStateOf(false) }
    var asset by remember { mutableStateOf<ThemeMarket.Asset?>(null) }
    var resolving by remember { mutableStateOf(false) }

    fun runSearch(next: Int) {
        val word = keyword.trim()
        if (word.isEmpty()) {
            error = "先输入关键词"
            return
        }
        scope.launch {
            loading = true
            error = null
            runCatching { ThemeMarket.search(word, kind, os, region, next) }
                .onSuccess { found ->
                    items = if (next == 0) found else items + found
                    page = next
                    if (found.isEmpty() && next == 0) error = "没有结果"
                }
                .onFailure { error = it.message ?: it.toString() }
            loading = false
        }
    }

    fun openSheet(item: ThemeMarket.Item) {
        sheetItem = item
        detail = null
        detailError = null
        asset = null
        scope.launch {
            detailLoading = true
            runCatching { ThemeMarket.detail(item.uuid, item.os, item.region) }
                .onSuccess { detail = it }
                .onFailure { detailError = it.message ?: it.toString() }
            detailLoading = false
        }
    }

    fun resolveAsset(item: ThemeMarket.Item, then: (ThemeMarket.Asset) -> Unit) {
        scope.launch {
            resolving = true
            runCatching { ThemeMarket.resolve(item.uuid, item.kind, item.os, item.region) }
                .onSuccess { asset = it; then(it) }
                .onFailure { detailError = it.message ?: it.toString() }
            resolving = false
        }
    }

    PrismScaffold(
        title = "小米主题",
        subtitle = "搜索 · 直链 · 交给系统下载",
        leading = { PrismGlyphs.Chevron(color = colors.onSurface, pointingRight = false) },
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
                Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    // 搜索框 + 右侧搜索按钮
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PrismSearchField(
                            value = keyword,
                            onValueChange = { keyword = it },
                            modifier = Modifier.weight(1f),
                            placeholder = if (kind == ThemeMarket.KIND_THEME) "主题关键词 / 分享链接" else "字体关键词 / 分享链接",
                        )
                        Spacer(Modifier.size(8.dp))
                        PrismButton(
                            text = if (loading) "…" else "搜索",
                            enabled = !loading,
                            onClick = { runSearch(0) },
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    // 三个下拉选框：类型 / 区服 / 版本
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Selector(
                            value = if (kind == ThemeMarket.KIND_THEME) "主题" else "字体",
                            onClick = { picker = "kind" },
                            modifier = Modifier.weight(1f),
                        )
                        Selector(
                            value = if (region == ThemeMarket.REGION_CN) "国区" else "国际",
                            onClick = { picker = "region" },
                            modifier = Modifier.weight(1f),
                        )
                        Selector(
                            value = ThemeMarket.versionLabel(os),
                            onClick = { picker = "os" },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    PrismTonalButton(
                        text = "分享串直达",
                        onClick = {
                            val uuid = ThemeMarket.parseShare(keyword)
                            if (uuid == null) {
                                error = "没从文本里找到 uuid 或 packId"
                            } else {
                                keyword = uuid
                                openSheet(
                                    ThemeMarket.Item(
                                        uuid = uuid,
                                        name = uuid.take(8),
                                        author = null,
                                        kind = kind,
                                        region = region,
                                        os = os,
                                    ),
                                )
                            }
                        },
                    )
                }
            }

            if (error != null) {
                item {
                    PrismSectionHeader("提示", first = true)
                    PrismListGroup {
                        PrismListRow(title = error!!, subtitle = "接口偶尔会 5xx，重试或换区服试试")
                    }
                }
            }

            if (items.isNotEmpty()) {
                item {
                    PrismSectionHeader(
                        title = "结果",
                        caption = "${items.size} 个 · ${ThemeMarket.versionLabel(os)} · ${if (region == ThemeMarket.REGION_CN) "国区" else "国际"}",
                        first = error == null,
                    )
                    PrismListGroup {
                        items.forEachIndexed { index, item ->
                            PrismListRow(
                                title = item.name,
                                subtitle = buildString {
                                    append(item.author ?: "—")
                                    append(" · ")
                                    append(item.uuid.take(8))
                                },
                                showDivider = index != items.lastIndex,
                                onClick = { openSheet(item) },
                                trailing = {
                                    Icon(
                                        Icons.Rounded.Download,
                                        contentDescription = null,
                                        tint = colors.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                            )
                        }
                    }
                    if (items.size >= PAGE_STEP) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            PrismButton(
                                text = if (loading) "加载中…" else "加载更多",
                                enabled = !loading,
                                onClick = { runSearch(page + PAGE_STEP) },
                            )
                        }
                    }
                }
            }
        }
    }

    // 下拉选框
    when (picker) {
        "kind" -> PickerSheet(
            title = "资源类型",
            options = listOf(ThemeMarket.KIND_THEME to "主题", ThemeMarket.KIND_FONT to "字体"),
            selected = kind,
            onPick = { kind = it },
            onDismiss = { picker = null },
        )
        "region" -> PickerSheet(
            title = "区服",
            options = listOf(ThemeMarket.REGION_CN to "国区", ThemeMarket.REGION_GLOBAL to "国际"),
            selected = region,
            onPick = { region = it },
            onDismiss = { picker = null },
        )
        "os" -> PickerSheet(
            title = "系统版本",
            options = ThemeMarket.versions.map { it.first to it.second },
            selected = os,
            onPick = { os = it },
            onDismiss = { picker = null },
        )
    }

    val sheet = sheetItem
    if (sheet != null) {
        PrismModalSheet(
            onDismissRequest = { sheetItem = null },
            skipPartiallyExpanded = true,
        ) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 22.dp, end = 18.dp, top = 4.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = detail?.name?.ifBlank { sheet.name } ?: sheet.name,
                            style = PrismType.PageTitle,
                            color = colors.onSurface,
                        )
                        Text(
                            text = "${if (sheet.kind == ThemeMarket.KIND_FONT) "字体" else "主题"} · ${ThemeMarket.versionLabel(sheet.os)} · ${if (sheet.region == ThemeMarket.REGION_CN) "国区" else "国际"}",
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                Column(Modifier.padding(horizontal = 16.dp)) {
                    if (detailLoading) {
                        Text(
                            "读取详情…",
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(6.dp),
                        )
                    }
                    if (detailError != null) {
                        Text(
                            detailError!!,
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(6.dp),
                        )
                    }
                    PrismListGroup {
                        PrismListRow(title = "uuid", subtitle = sheet.uuid)
                        PrismListRow(
                            title = "大小",
                            subtitle = detail?.fileSize?.takeIf { it > 0 }?.formatBytes()
                                ?: (if (detailLoading) "—" else "未知"),
                            showDivider = true,
                        )
                        PrismListRow(title = "商店版本", subtitle = detail?.version ?: "—", showDivider = true)
                        PrismListRow(
                            title = "直链",
                            subtitle = asset?.url ?: (detail?.downloadUrl ?: "点「解析直链」"),
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PrismButton(
                            text = if (resolving) "解析中…" else "交给系统下载",
                            enabled = !resolving,
                            onClick = {
                                resolveAsset(sheet) { openWithSystem(context, it.url) }
                            },
                        )
                        PrismButton(
                            text = "复制直链",
                            enabled = !resolving,
                            onClick = {
                                resolveAsset(sheet) { copyText(context, it.url, "直链") }
                            },
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PrismButton(text = "复制 uuid", onClick = { copyText(context, sheet.uuid, "uuid") })
                        PrismButton(
                            text = "商店页",
                            onClick = {
                                val uri = "https://zhuti.xiaomi.com/detail/${sheet.uuid}"
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(uri))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }.onFailure { toast(context, "没有浏览器能打开") }
                            },
                        )
                    }
                    if (asset != null) {
                        Spacer(Modifier.height(14.dp))
                        PrismListGroup {
                            PrismListRow(title = "fileHash", subtitle = asset?.fileHash ?: "—", showDivider = true)
                            PrismListRow(
                                title = "fileSize",
                                subtitle = asset?.sizeBytes?.takeIf { it > 0 }?.formatBytes() ?: "—",
                            )
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
    }
}

/** 下拉选框：36 dp 圆角条，当前值靠右，后面跟一个朝下的箭头。 */
@Composable
private fun Selector(value: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalPrismColors.current
    val fill = LocalPrismSurface.current.next.colorOf(colors)
    PrismPressSurface(
        shape = CircleShape,
        modifier = modifier.height(PrismMetrics.buttonSection),
        fill = fill,
        delay = false,
        onClick = onClick,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = value,
                style = PrismType.SubheadlineEmphasized,
                color = colors.onSurface,
                maxLines = 1,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            PrismGlyphs.Chevron(
                color = colors.onSurfaceVariant,
                size = 12.dp,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .rotate(90f),
            )
        }
    }
}

/** 从底部弹出的单选列表。 */
@Composable
private fun PickerSheet(
    title: String,
    options: List<Pair<String, String>>,
    selected: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalPrismColors.current
    PrismModalSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        Column(Modifier.fillMaxWidth()) {
            Text(
                text = title,
                style = PrismType.PageTitle,
                color = colors.onSurface,
                modifier = Modifier.padding(start = 22.dp, top = 4.dp, bottom = 12.dp),
            )
            PrismListGroup {
                options.forEachIndexed { index, (value, label) ->
                    PrismListRow(
                        title = label,
                        showDivider = index != options.lastIndex,
                        onClick = {
                            onPick(value)
                            onDismiss()
                        },
                        trailing = if (value == selected) {
                            {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = colors.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        } else {
                            null
                        },
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

/**
 * 把直链交给系统：显式声明 octet-stream，避免 mtz/apk 之类被安装器抢走，
 * 再用 chooser 让浏览器 / ADM 等下载器接手。
 */
private fun openWithSystem(context: Context, url: String) {
    val view = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(Uri.parse(url), "application/octet-stream")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val chooser = Intent.createChooser(view, "选择下载方式")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (runCatching { context.startActivity(chooser) }.isSuccess) return

    val share = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, url)
    }
    runCatching {
        context.startActivity(
            Intent.createChooser(share, "用哪个应用下载")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }.onFailure { toast(context, "没有应用能处理这个链接") }
}
