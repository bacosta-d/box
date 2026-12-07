package com.bacosta.d.box.wall

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items as listItems
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.WallpaperPreview
import com.bacosta.d.box.BoxEmptyState
import com.bacosta.d.box.BoxPickerSheet
import com.bacosta.d.box.BoxSelector
import com.bacosta.d.box.BoxLoadingHint
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.LocalPrismSurface
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.isActive
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** 进入列表时预热的缩略图数量（约两屏）。 */
private const val PREFETCH_COUNT = 12

/**
 * 壁纸图库：浏览 wallpaper-gallery 的数据源，下载原图或直接设为壁纸。
 *
 * 结构：系列切换 → 分类选择 → 网格浏览 → 详情（下载 / 设壁纸）。
 */
@Composable
fun WallpaperGalleryPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current

    // 默认进小米壁纸：它按分类给的是竖图，和手机壁纸的浏览手感一致，也最常用。
    var series by remember { mutableStateOf(WallpaperRepository.Series.MI) }
    var categories by remember { mutableStateOf<List<WallpaperCategory>>(emptyList()) }
    var selectedCategory by remember { mutableStateOf<WallpaperCategory?>(null) }
    var items by remember { mutableStateOf<List<Wallpaper>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var detail by remember { mutableStateOf<Wallpaper?>(null) }
    var localStatus by remember { mutableStateOf<String?>(null) }
    /** 当前列表是不是来自本地缓存，以及缓存多久了（界面提示用）。 */
    var cachedAgeText by remember { mutableStateOf<String?>(null) }
    /** 手动刷新计数：递增即触发重新加载。 */
    var refreshTick by remember { mutableIntStateOf(0) }
    /** 翻页计数：「换一批」= 下一页；只有分页来源用它。 */
    var batch by remember { mutableIntStateOf(0) }
    /** 来源选择弹窗。 */
    var sourcePickerOpen by remember { mutableStateOf(false) }
    /**
     * 本次加载是否绕过缓存。
     *
     * 两份独立的**一次性**标记：分类和条目各消费各的。
     * 不能直接用 refreshTick 判断——点过一次刷新后它一直大于 0，
     * 本次会话里缓存就永久失效了；也不宜共用一个标记，两个 effect
     * 谁先跑谁把它吃掉，另一个就漏了。
     */
    var forceCategories by remember { mutableStateOf(false) }
    var forceItems by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // 从相册选一张图直接设为壁纸：在线壁纸之外的补充入口。
    val pickLocal = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            localStatus = "正在设置…"
            localStatus = runCatching { WallpaperActions.applyLocalImage(context, uri) }
                .getOrElse { it.message ?: "设壁纸失败" }
        }
    }

    WallpaperImageLoader.init(context)
    WallpaperCache.init(context)

    // 切系列：先拿缓存把界面画出来，过期了再后台刷新。
    LaunchedEffect(series, refreshTick) {
        val force = forceCategories
        forceCategories = false
        error = null
        selectedCategory = null
        items = emptyList()
        cachedAgeText = null
        loading = true

        // 1) 缓存优先：有缓存立刻就显示，不转圈。
        val cached = WallpaperRepository.peekCategories(series)
        if (cached != null) {
            categories = cached
            selectedCategory = cached.firstOrNull()
            cachedAgeText = ageText(WallpaperRepository.categoriesAge(series))
            loading = false
            // 缓存还新鲜就不联网；随机/Bing 没有长期缓存，下面统一处理。
            if (!WallpaperRepository.categoriesStale(series) && !force) return@LaunchedEffect
        }

        // 2) 过期或没有缓存：拉一次（失败时仓库会退回旧缓存）。
        val outcome = runCatching { WallpaperRepository.categories(series, forceRefresh = force) }
        // 切来源太快时这一轮会被取消：取消不是错误，别写进界面。
        if (!isActive) return@LaunchedEffect
        outcome.onSuccess {
            categories = it
            if (selectedCategory == null) selectedCategory = it.firstOrNull()
            cachedAgeText = null
            error = null
        }.onFailure { e ->
            if (e is CancellationException) return@LaunchedEffect
            error = e.message ?: "拉取分类失败"
        }
        loading = false
    }

    // 选好分类后取条目，同样缓存优先。
    LaunchedEffect(selectedCategory, series, refreshTick, batch) {
        val category = selectedCategory ?: return@LaunchedEffect
        if (category.file.isBlank()) return@LaunchedEffect
        val force = forceItems
        forceItems = false
        error = null
        loading = true

        if (series.isPaged) {
            // 分页来源按「换一批」翻页，每次取一页，不读缓存的前置展示。
            items = emptyList()
            val outcome = runCatching {
                WallpaperRepository.categoryItems(series, category.file, page = batch + 1)
            }
            if (!isActive) return@LaunchedEffect
            outcome.onSuccess {
                items = it
                error = null
            }.onFailure { e ->
                if (e is CancellationException) return@LaunchedEffect
                error = e.message ?: "取图失败"
            }
            loading = false
            return@LaunchedEffect
        }

        val cached = WallpaperRepository.peekItems(series, category.file)
        if (cached != null) {
            items = cached
            loading = false
            if (!WallpaperRepository.itemsStale(series, category.file) && refreshTick == 0) {
                return@LaunchedEffect
            }
        }

        val outcome = runCatching {
            WallpaperRepository.categoryItems(
                series,
                category.file,
                forceRefresh = force,
            )
        }
        if (!isActive) return@LaunchedEffect
        outcome.onSuccess {
            items = it
            error = null
        }.onFailure { e ->
            if (e is CancellationException) return@LaunchedEffect
            error = e.message ?: "拉取壁纸失败"
        }
        loading = false
    }

    // 系统返回键逐层退：弹窗 → 详情 → （交给外层）退到工具箱。
    // 内层 BackHandler 比 MainActivity 里那个后注册，所以优先响应。
    BackHandler(enabled = sourcePickerOpen || detail != null) {
        when {
            sourcePickerOpen -> sourcePickerOpen = false
            else -> detail = null
        }
    }

    // 列表一出来就把首屏缩略图并发拉下来，滚动时不再一格一格等网络。
    LaunchedEffect(items) {
        if (items.isEmpty()) return@LaunchedEffect
        coroutineScope {
            items.take(PREFETCH_COUNT).forEach { wallpaper ->
                launch(Dispatchers.IO) {
                    runCatching {
                        WallpaperImageLoader.prefetch(
                            listOf(
                                WallpaperRepository.imageUrl(
                                    wallpaper,
                                    WallpaperRepository.Kind.THUMBNAIL,
                                ),
                            ) + WallpaperRepository.fallbackUrls(
                                wallpaper,
                                WallpaperRepository.Kind.THUMBNAIL,
                            ),
                        )
                    }
                }
            }
        }
    }

    if (sourcePickerOpen) {
        BoxPickerSheet(
            title = "壁纸来源",
            options = WallpaperRepository.Series.visible.map { it.id to it.label },
            selected = series.id,
            onPick = { picked ->
                series = WallpaperRepository.Series.fromId(picked)
                sourcePickerOpen = false
            },
            onDismiss = { sourcePickerOpen = false },
        )
    }

    if (detail != null) {
        WallpaperDetailPage(
            wallpaper = detail!!,
            onBack = { detail = null },
        )
        return
    }

    PrismScaffold(
        title = "壁纸图库",
        leading = {
            Icon(
                Icons.Rounded.ArrowBack,
                contentDescription = "返回",
                tint = colors.onSurface,
                modifier = Modifier.size(22.dp),
            )
        },
        leadingOnClick = onBack,
        actions = {
            PrismBarButton(onClick = {
                // 分页来源是「换一批 = 下一页」；其它系列是强制刷新缓存。
                if (series.isPaged) {
                    batch++
                } else {
                    forceCategories = true
                    forceItems = true
                    refreshTick++
                }
            }) {
                Icon(
                    Icons.Rounded.Refresh,
                    contentDescription = if (series.isPaged) "换一批" else "刷新",
                    tint = colors.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
            PrismBarButton(onClick = { pickLocal.launch("image/*") }) {
                Icon(
                    Icons.Rounded.PhotoLibrary,
                    contentDescription = "从相册设为壁纸",
                    tint = colors.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
        },
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = 40.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    // 来源多了以后一行放不下，用换行排版，避免后面的来源藏在横向滚动里。
                    // 来源改下拉：来源多了一行放不下，下拉也不用横向滑动去找。
                    BoxSelector(
                        value = series.label,
                        onClick = { sourcePickerOpen = true },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (categories.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listItems(categories.toList()) { category ->
                                PrismChip(
                                    text = category.name,
                                    selected = category == selectedCategory,
                                    onClick = { selectedCategory = category },
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = buildString {
                            append(if (loading) "读取中…" else "${items.size} 张")
                            if (!loading && cachedAgeText != null) {
                                append(" · 缓存 ")
                                append(cachedAgeText)
                            }
                        },
                        style = PrismType.Caption2,
                        color = colors.onSurfaceVariant,
                    )
                    error?.let {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = it,
                            style = PrismType.Footnote,
                            color = colors.error,
                        )
                    }
                    localStatus?.let {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = it,
                            style = PrismType.Footnote,
                            color = if (it.startsWith("已")) colors.success else colors.onSurfaceVariant,
                        )
                    }
                }
            }

            if (loading && items.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    BoxLoadingHint("正在拉取数据…")
                }
            } else if (!loading && items.isEmpty() && error == null) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    BoxEmptyState(
                        title = "这里还没有内容",
                        message = "换个分类看看",
                    )
                }
            }

            gridItems(items, key = { it.id + it.path }) { wallpaper ->
                WallpaperGridCell(
                    wallpaper = wallpaper,
                    onClick = { detail = wallpaper },
                )
            }
        }
    }
}

/** 网格里的一张壁纸。 */
@Composable
private fun WallpaperGridCell(
    wallpaper: Wallpaper,
    onClick: () -> Unit,
) {
    val colors = LocalPrismColors.current
    // 圆角与玻璃 Dock、氢壁纸预览统一取自 WallpaperPreview，这里图形本身按列宽裁切
    val shape = WallpaperPreview.shape

    PrismPressSurface(
        shape = shape,
        modifier = Modifier.fillMaxWidth(),
        fill = LocalPrismSurface.current.next.colorOf(colors),
        onClick = onClick,
    ) {
    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(wallpaper.aspectRatio)
                .clip(shape)
                .background(colors.surfaceContainerHighest),
        ) {
            val urls = remember(wallpaper) {
                listOf(
                    WallpaperRepository.imageUrl(wallpaper, WallpaperRepository.Kind.THUMBNAIL),
                ) + WallpaperRepository.fallbackUrls(wallpaper, WallpaperRepository.Kind.THUMBNAIL)
            }
            val bitmap by produceState<android.graphics.Bitmap?>(null, wallpaper.id) {
                value = WallpaperImageLoader.thumbnail(urls)
            }
            val loaded = bitmap
            if (loaded != null) {
                Image(
                    bitmap = loaded.asImageBitmap(),
                    contentDescription = wallpaper.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = wallpaper.displayName,
                style = PrismType.Subheadline,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = buildString {
                if (wallpaper.resolution.label.isNotBlank()) {
                    append(wallpaper.resolution.label)
                    append(" · ")
                }
                if (wallpaper.subcategory.isNotBlank() && wallpaper.subcategory != wallpaper.category) {
                    append(wallpaper.subcategory)
                } else {
                    append(wallpaper.category)
                }
            }
            Text(
                text = meta,
                style = PrismType.Caption2,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    }
}

/** 把缓存年龄说成「刚刚 / x 分钟前 / x 小时前」。 */
private fun ageText(millis: Long): String? {
    if (millis < 0) return null
    val minutes = millis / 60_000
    return when {
        minutes < 1 -> "刚刚"
        minutes < 60 -> "${minutes} 分钟前"
        else -> "${minutes / 60} 小时前"
    }
}
