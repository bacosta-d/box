package com.bacosta.d.box.wall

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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.bacosta.d.box.BoxEmptyState
import com.bacosta.d.box.BoxLoadingHint
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.LocalPrismSurface
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismType
import io.github.prism.ui.squircle
import kotlinx.coroutines.launch

/**
 * 壁纸图库：浏览 wallpaper-gallery 的数据源，下载原图或直接设为壁纸。
 *
 * 结构：系列切换 → 分类选择 → 网格浏览 → 详情（下载 / 设壁纸）。
 */
@Composable
fun WallpaperGalleryPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current

    var series by remember { mutableStateOf(WallpaperRepository.Series.MOBILE) }
    var categories by remember { mutableStateOf<List<WallpaperCategory>>(emptyList()) }
    var selectedCategory by remember { mutableStateOf<WallpaperCategory?>(null) }
    var items by remember { mutableStateOf<List<Wallpaper>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var detail by remember { mutableStateOf<Wallpaper?>(null) }
    var localStatus by remember { mutableStateOf<String?>(null) }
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

    // 切系列时拉分类。
    LaunchedEffect(series) {
        loading = true
        error = null
        selectedCategory = null
        items = emptyList()
        runCatching { WallpaperRepository.categories(series) }
            .onSuccess {
                categories = it
                selectedCategory = it.firstOrNull()
            }
            .onFailure { error = it.message ?: "拉取分类失败" }
        loading = false
    }

    // 选好分类后拉条目。
    LaunchedEffect(selectedCategory, series) {
        val category = selectedCategory ?: return@LaunchedEffect
        if (category.file.isBlank()) return@LaunchedEffect
        loading = true
        error = null
        runCatching { WallpaperRepository.categoryItems(series, category.file) }
            .onSuccess { items = it }
            .onFailure { error = it.message ?: "拉取壁纸失败" }
        loading = false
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
        subtitle = "数据源 wallpaper-gallery",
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
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listItems(WallpaperRepository.Series.visible) { entry ->
                            PrismChip(
                                text = entry.label,
                                selected = entry == series,
                                onClick = { series = entry },
                            )
                        }
                    }
                    if (categories.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listItems(categories.toList()) { category ->
                                PrismChip(
                                    text = "${category.name} ${category.count}",
                                    selected = category == selectedCategory,
                                    onClick = { selectedCategory = category },
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = if (loading) "读取中…" else "${items.size} 张",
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
    val shape = squircle(PrismCorners.md)

    Column(
        Modifier
            .clip(shape)
            .background(LocalPrismSurface.current.next.colorOf(colors))
            .clickable(onClick = onClick),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(wallpaper.aspectRatio)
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
