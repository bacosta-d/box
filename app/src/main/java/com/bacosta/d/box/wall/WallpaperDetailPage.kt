package com.bacosta.d.box.wall

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.BoxLoadingHint
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismButtonRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismType
import io.github.prism.ui.squircle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 壁纸详情：整屏大图 + 底部操作，图上悬浮一条透明的规格说明。
 *
 * 规格（分辨率 / 格式 / 大小）不放成列表：壁纸工具里用户要的是「先看清楚这张图」，
 * 一堆分组会把预览挤小；压在图片底部既不挡视线，也能顺手看到关键信息。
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
        value = WallpaperImageLoader.full(previewUrls, maxSide = 2048)
    }

    // 分辨率 · 格式 · 大小，缺哪项就少哪项。
    val spec = remember(wallpaper) { specLine(wallpaper) }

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
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            // 预览区吃掉除按钮外的所有高度。
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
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

                if (spec.isNotBlank()) {
                    // 悬浮在图片底部：半透明黑 + 白字，任何底图上都看得清。
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                            .padding(horizontal = 6.dp)
                            .background(
                                Color.Black.copy(alpha = 0.45f),
                                squircle(12.dp),
                            )
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = spec,
                            style = PrismType.Caption1,
                            color = Color.White,
                        )
                    }
                }
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 18.dp),
            ) {
                PrismButtonRow {
                    if (wallpaper.isVideo) {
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
                                    }.onFailure { e ->
                                        if (e is CancellationException) return@launch
                                        status = e.message ?: "下载失败"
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
                                    }.onFailure { e ->
                                        if (e is CancellationException) return@launch
                                        status = e.message ?: "设壁纸失败"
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
                                    }.onFailure { e ->
                                        if (e is CancellationException) return@launch
                                        status = e.message ?: "下载失败"
                                    }
                                    progress = null
                                    working = false
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                val hint = progress?.let { (written, total) ->
                    if (total > 0) {
                        "下载中 ${formatSize(written)} / ${formatSize(total)}"
                    } else {
                        "下载中 ${formatSize(written)}"
                    }
                } ?: status
                if (hint != null) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = hint,
                            style = PrismType.Footnote,
                            color = if (hint.startsWith("已")) colors.success else colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** 图片底部那条规格：`1080×1920 · WEBP · 1.8 MB`。 */
private fun specLine(wallpaper: Wallpaper): String {
    val parts = mutableListOf<String>()
    val resolution = when {
        wallpaper.resolution.width > 0 && wallpaper.resolution.height > 0 ->
            "${wallpaper.resolution.width}×${wallpaper.resolution.height}"
        wallpaper.resolution.label.isNotBlank() -> wallpaper.resolution.label
        else -> ""
    }
    if (resolution.isNotBlank()) parts += resolution
    if (wallpaper.format.isNotBlank()) parts += wallpaper.format
    if (wallpaper.sizeBytes > 0) parts += formatSize(wallpaper.sizeBytes)
    return parts.joinToString(" · ")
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