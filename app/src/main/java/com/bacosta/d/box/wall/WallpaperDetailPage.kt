package com.bacosta.d.box.wall

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Wallpaper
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.BoxLoadingHint
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismButtonRow
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismType
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 壁纸详情：大图预览 + 下载原图 + 设为壁纸。
 */
@Composable
fun WallpaperDetailPage(
    wallpaper: Wallpaper,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var working by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf<Pair<Long, Long>?>(null) }

    val previewUrls = remember(wallpaper) {
        listOf(
            WallpaperRepository.imageUrl(wallpaper, WallpaperRepository.Kind.PREVIEW),
        ) + WallpaperRepository.fallbackUrls(wallpaper, WallpaperRepository.Kind.PREVIEW)
    }
    val bitmap by produceState<android.graphics.Bitmap?>(null, wallpaper.id) {
        value = WallpaperImageLoader.full(previewUrls, maxSide = 1600)
    }

    PrismScaffold(
        title = wallpaper.displayName,
        subtitle = wallpaper.category,
        leading = {
            Icon(
                Icons.Rounded.ArrowBack,
                contentDescription = "返回",
                tint = colors.onSurface,
                modifier = Modifier.size(22.dp),
            )
        },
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
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(wallpaper.aspectRatio.coerceAtLeast(0.5f))
                        .background(colors.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) {
                    val loaded = bitmap
                    if (loaded != null) {
                        Image(
                            bitmap = loaded.asImageBitmap(),
                            contentDescription = wallpaper.displayName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        BoxLoadingHint("加载预览…")
                    }
                }
            }

            item {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Spacer(Modifier.height(12.dp))
                    PrismButtonRow {
                        if (wallpaper.isVideo) {
                            // 视频壁纸只能下载，系统壁纸接口不接受视频文件。
                            PrismButton(
                                text = "下载视频",
                                enabled = !working,
                                onClick = {
                                    working = true
                                    status = null
                                    progress = null
                                    scope.launch {
                                        runCatching {
                                            WallpaperActions.downloadOriginal(context, wallpaper) { written, total ->
                                                progress = written to total
                                            }
                                        }.onSuccess {
                                            status = "已保存：${it.substringAfterLast('/')}"
                                        }.onFailure {
                                            status = it.message ?: "下载失败"
                                        }
                                        progress = null
                                        working = false
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            PrismButton(
                                text = "设为壁纸",
                                enabled = !working,
                                onClick = {
                                    working = true
                                    status = null
                                    progress = null
                                    scope.launch {
                                        runCatching {
                                            WallpaperActions.applyAsWallpaper(context, wallpaper) { written, total ->
                                                progress = written to total
                                            }
                                        }.onSuccess {
                                            status = it
                                        }.onFailure {
                                            status = it.message ?: "设壁纸失败"
                                        }
                                        progress = null
                                        working = false
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                            PrismButton(
                                text = "下载原图",
                                enabled = !working,
                                onClick = {
                                    working = true
                                    status = null
                                    progress = null
                                    scope.launch {
                                        runCatching {
                                            WallpaperActions.downloadOriginal(context, wallpaper) { written, total ->
                                                progress = written to total
                                            }
                                        }.onSuccess {
                                            status = "已保存：${it.substringAfterLast('/')}"
                                        }.onFailure {
                                            status = it.message ?: "下载失败"
                                        }
                                        progress = null
                                        working = false
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    status?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = it,
                            style = PrismType.Footnote,
                            color = if (it.startsWith("已")) colors.success else colors.error,
                        )
                    }
                    progress?.let { (written, total) ->
                        Spacer(Modifier.height(6.dp))
                        val text = if (total > 0) {
                            "下载中 ${formatSize(written)} / ${formatSize(total)}"
                        } else {
                            "下载中 ${formatSize(written)}"
                        }
                        Text(text = text, style = PrismType.Caption2, color = colors.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }

            item {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    PrismSectionHeader(title = "信息", first = true)
                    PrismListGroup {
                        PrismListRow(
                            title = "分辨率",
                            subtitle = wallpaper.resolution.label.ifBlank { "未知" },
                        )
                        PrismListRow(
                            title = "格式",
                            subtitle = wallpaper.format.ifBlank { "未知" },
                        )
                        if (wallpaper.sizeBytes > 0) {
                            PrismListRow(title = "原图大小", subtitle = formatSize(wallpaper.sizeBytes))
                        }
                        if (wallpaper.subcategory.isNotBlank()) {
                            PrismListRow(title = "子分类", subtitle = wallpaper.subcategory)
                        }
                        if (wallpaper.description.isNotBlank()) {
                            PrismListRow(title = "描述", subtitle = wallpaper.description)
                        }
                    }
                    if (wallpaper.tags.isNotEmpty()) {
                        Spacer(Modifier.height(16.dp))
                        PrismSectionHeader(title = "标签")
                        PrismListGroup {
                            wallpaper.tags.take(20).forEachIndexed { index, tag ->
                                PrismListRow(title = tag, showDivider = index != wallpaper.tags.take(20).lastIndex)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 字节数转可读文案。 */
private fun formatSize(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB")
    var value = bytes.toDouble()
    var index = 0
    while (value >= 1024 && index < units.lastIndex) {
        value /= 1024
        index++
    }
    return String.format(Locale.US, "%.1f %s", value, units[index])
}
