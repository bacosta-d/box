package com.bacosta.d.box

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.prism.ui.ListInset
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.LocalPrismSurface
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismGlyphs
import io.github.prism.ui.PrismHairline
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismMetrics
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * 应用商店：搜应用宝 / 应用汇 / 7723 / 好游快爆，
 * 点一下把直链交给系统下载，应用自己不下、不装。
 */
@Composable
fun AppStorePage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    val prefs = remember { BoxPrefs(context) }

    var source by remember { mutableStateOf(AppSource.fromId(prefs.appStoreSource)) }
    var keyword by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<AppStore.App>>(emptyList()) }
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
            runCatching { AppStore.search(source, word) }
                .onSuccess {
                    results = it
                    if (it.isEmpty()) toast(context, "这个来源没搜到应用")
                }
                .onFailure { toast(context, it.message ?: it.toString()) }
            loading = false
        }
    }

    PrismScaffold(
        title = "应用商店",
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
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Selector(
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

            if (results.isNotEmpty()) {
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
                                            openDownloadWithSystem(context, url)
                                            toast(context, "已交给系统下载：${app.name}")
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (pickerOpen) {
        PickerSheet(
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

/** 来源下拉：固定宽度的小圆角条，文字与箭头作为一个整体居中。 */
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
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = value,
                    style = PrismType.SubheadlineEmphasized,
                    color = colors.onSurface,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.width(4.dp))
                PrismGlyphs.Chevron(
                    color = colors.onSurfaceVariant,
                    size = 12.dp,
                    modifier = Modifier.rotate(90f),
                )
            }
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
                    PrismPressSurface(
                        shape = RectangleShape,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            onPick(value)
                            onDismiss()
                        },
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(
                                    start = ListInset.leading(),
                                    end = ListInset.trailing(),
                                    top = 14.dp,
                                    bottom = 14.dp,
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = label,
                                style = PrismType.Body,
                                color = colors.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            if (value == selected) {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = colors.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                    if (index != options.lastIndex) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = ListInset.leading(), end = ListInset.trailing()),
                        ) {
                            PrismHairline()
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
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

private object IconCache {
    private val cache = object : LruCache<String, Bitmap>(64) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    fun get(url: String): Bitmap? = cache.get(url)
    fun put(url: String, bitmap: Bitmap) {
        cache.put(url, bitmap)
    }
}

private fun loadIcon(url: String): Bitmap? {
    IconCache.get(url)?.let { return it }
    val bytes = runCatching {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", "Mozilla/5.0")
        }
        try {
            connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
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
private fun openDownloadWithSystem(context: Context, url: String) {
    val view = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(Uri.parse(url), "application/octet-stream")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val chooser = Intent.createChooser(view, "选择下载方式").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (runCatching { context.startActivity(chooser) }.isSuccess) return

    val share = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, url)
    }
    runCatching {
        context.startActivity(
            Intent.createChooser(share, "用哪个应用下载").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }.onFailure {
        copyText(context, url, "直链")
        toast(context, "没有应用能处理这个链接，链接已复制")
    }
}
