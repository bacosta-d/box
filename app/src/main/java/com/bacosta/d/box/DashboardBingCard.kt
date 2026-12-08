package com.bacosta.d.box

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.wall.WallpaperCache
import com.bacosta.d.box.wall.WallpaperImageLoader
import com.bacosta.d.box.wall.WallpaperRepository
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 每日必应壁纸卡的进程级缓存。
 *
 * 卡片是可被 pager 销毁重建的 composable，状态放在 remember 里切两次 tab 就丢了，
 * 于是每次回来都重新解析 JSON、重新解码图片。这里把「今天这张」提到单例：
 * 一旦加载成功，之后任何一次进入都直接命中，不再走网络与磁盘。
 *
 * 底层的 [WallpaperCache]（文本）和 [WallpaperImageLoader]（图片）本来就与壁纸图库
 * 共用同一份磁盘缓存，所以图库里加载过的 Bing 壁纸，卡片这里也能直接复用。
 */
object BingCardCache {
    @Volatile var loaded: Boolean = false
    @Volatile var wallpaper: com.bacosta.d.box.wall.Wallpaper? = null
    @Volatile var bitmap: android.graphics.Bitmap? = null
    @Volatile var loading: Boolean = false
}

/**
 * 每日必应壁纸卡。
 *
 * 复用壁纸图库的 Bing 链路（[WallpaperRepository.bingYear] 取年度明文 JSON，
 * 最新一天就是今天这张），图片走图库同一套 [WallpaperImageLoader]，
 * 因此和「壁纸图库 → 每日 Bing」共用磁盘缓存，不会重复下载。
 *
 * 图片信息悬浮在图片底部；整张卡片点击进壁纸图库工具页。
 */
@Composable
fun BingCard(active: Boolean, onOpenGallery: () -> Unit) {
    val colors = LocalPrismColors.current
    val context = LocalContext.current

    // 初值直接取进程缓存：切 tab 重建时首帧就有图，不会闪一下「正在读取」
    var bing by remember { mutableStateOf(BingCardCache.wallpaper) }
    var bitmap by remember { mutableStateOf(BingCardCache.bitmap) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        // 已缓存：直接用，不重新加载
        if (BingCardCache.loaded) {
            bing = BingCardCache.wallpaper
            bitmap = BingCardCache.bitmap
            return@LaunchedEffect
        }
        // 另一处正在加载，等它写入单例即可
        if (BingCardCache.loading) return@LaunchedEffect

        BingCardCache.loading = true
        loading = true
        error = null
        runCatching {
            // 关键：图库的文本缓存必须先 init，否则 fileFor() 返回 null，
            // bingYear() 就会每次都走网络。init 后与图库共用同一份磁盘缓存。
            WallpaperCache.init(context)
            WallpaperImageLoader.init(context)
            val year = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR).toString()
            withContext(Dispatchers.IO) {
                WallpaperRepository.categoryItems(WallpaperRepository.Series.BING, year)
            }.firstOrNull()
        }
            .onSuccess { item ->
                val image = if (item != null) {
                    runCatching {
                        WallpaperImageLoader.thumbnail(
                            listOf(
                                WallpaperRepository.imageUrl(
                                    item,
                                    WallpaperRepository.Kind.PREVIEW,
                                ),
                            ),
                            maxSide = 1080,
                        )
                    }.getOrNull()
                } else {
                    null
                }
                bing = item
                bitmap = image
                // 写入单例：之后切多少次 tab 都不再加载
                BingCardCache.wallpaper = item
                BingCardCache.bitmap = image
                BingCardCache.loaded = true
            }
            .onFailure { error = it.message ?: "读取必应壁纸失败" }
        BingCardCache.loading = false
        loading = false
    }

    DashboardCard(
        title = "每日必应",
        icon = {
            Icon(
                Icons.Rounded.Image,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        },
        modifier = Modifier.padding(horizontal = 16.dp),
        padding = PaddingValues(18.dp),
    ) {
        val image = bitmap
        // 整张图可点：进入壁纸图库
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(14.dp))
                .background(colors.outlineVariant)
                .clickable { onOpenGallery() },
        ) {
            if (image != null) {
                Image(
                    bitmap = image.asImageBitmap(),
                    contentDescription = "今日必应壁纸",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
                // 信息悬浮在图片底部：黑色渐变蒙层 + 白色文字
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color(0xB3000000)),
                            ),
                        )
                        .padding(start = 14.dp, end = 14.dp, top = 28.dp, bottom = 12.dp),
                ) {
                    Column {
                        Text(
                            text = bing?.title?.ifBlank { "今日必应壁纸" } ?: "今日必应壁纸",
                            style = PrismType.Headline,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        bing?.let {
                            Text(
                                text = it.subcategory.ifBlank { it.createdAt },
                                style = PrismType.Footnote,
                                color = Color.White.copy(alpha = 0.85f),
                            )
                        }
                    }
                }
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = when {
                            error != null -> error!!
                            loading -> "正在读取今日壁纸…"
                            else -> "暂无壁纸"
                        },
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
