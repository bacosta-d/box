package com.bacosta.d.box

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    /** 当前展示图的 URL，用来判断后台刷新拿到的还是不是同一张。 */
    @Volatile var imageUrl: String? = null
    /** 已刷新到的日期（yyyy-MM-dd）：同一天内不再请求网络。 */
    @Volatile var day: String? = null
    /** 展示用文案：从磁盘恢复时没有完整 Wallpaper 对象，单独记一份。 */
    @Volatile var title: String? = null
    @Volatile var subtitle: String? = null
    @Volatile var loading: Boolean = false
}

/**
 * 每日必应卡片的磁盘持久缓存。
 *
 * 放在 `filesDir/bing-card`，**不在 cacheDir**：一键清理会清 cacheDir，
 * 图库图片缓存（[WallpaperImageLoader]）也在 cacheDir，清完就没图了。
 * 这里单独留一份「上次显示的那张」，清理后仍然能先显示，再后台换新图。
 */
private object BingCardStore {
    private fun dir(context: android.content.Context): File =
        File(context.applicationContext.filesDir, "bing-card").apply { mkdirs() }

    private fun imageFile(context: android.content.Context) = File(dir(context), "last.jpg")
    private fun metaFile(context: android.content.Context) = File(dir(context), "meta.json")

    data class Meta(
        val title: String,
        val subcategory: String,
        val imageUrl: String,
        val day: String,
    )

    fun load(context: android.content.Context): Pair<Bitmap?, Meta?> {
        val image = runCatching {
            val file = imageFile(context)
            if (file.isFile) BitmapFactory.decodeFile(file.absolutePath) else null
        }.getOrNull()
        val meta = runCatching {
            val file = metaFile(context)
            if (!file.isFile) return@runCatching null
            val json = JSONObject(file.readText())
            Meta(
                title = json.optString("title"),
                subcategory = json.optString("subcategory"),
                imageUrl = json.optString("imageUrl"),
                day = json.optString("day"),
            )
        }.getOrNull()
        return image to meta
    }

    fun save(
        context: android.content.Context,
        bitmap: Bitmap?,
        title: String,
        subcategory: String,
        imageUrl: String,
        day: String,
    ) {
        runCatching {
            if (bitmap != null) {
                // 先写临时文件再改名，避免解码时读到写了一半的图
                val tmp = File(dir(context), "last.jpg.tmp")
                FileOutputStream(tmp).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
                }
                if (tmp.length() > 0) {
                    val dest = imageFile(context)
                    if (!tmp.renameTo(dest)) {
                        tmp.copyTo(dest, overwrite = true)
                        tmp.delete()
                    }
                } else {
                    tmp.delete()
                }
            }
            metaFile(context).writeText(
                JSONObject()
                    .put("title", title)
                    .put("subcategory", subcategory)
                    .put("imageUrl", imageUrl)
                    .put("day", day)
                    .toString(),
            )
        }
    }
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
    var labelTitle by remember { mutableStateOf(BingCardCache.title ?: BingCardCache.wallpaper?.title) }
    var labelSub by remember { mutableStateOf(BingCardCache.subtitle ?: BingCardCache.wallpaper?.subcategory) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        // 进程内已缓存且今天已刷新过：直接用，不重新加载
        if (BingCardCache.loaded && BingCardCache.day == today) {
            bing = BingCardCache.wallpaper
            bitmap = BingCardCache.bitmap
            labelTitle = BingCardCache.title ?: BingCardCache.wallpaper?.title
            labelSub = BingCardCache.subtitle ?: BingCardCache.wallpaper?.subcategory
            return@LaunchedEffect
        }
        // 另一处正在加载，等它写入单例即可
        if (BingCardCache.loading) return@LaunchedEffect

        BingCardCache.loading = true
        error = null

        // 1) 先显示上次那张（磁盘持久缓存，清理缓存也能命中），首帧就有图
        if (bitmap == null) {
            val (diskImage, meta) = withContext(Dispatchers.IO) { BingCardStore.load(context) }
            if (diskImage != null) {
                bitmap = diskImage
                labelTitle = meta?.title
                labelSub = meta?.subcategory
                // 记住上次那张的 URL：后台刷新拿到同一张时不必再下载/解码
                BingCardCache.imageUrl = meta?.imageUrl
                BingCardCache.day = meta?.day
                BingCardCache.title = meta?.title
                BingCardCache.subtitle = meta?.subcategory
            }
        }
        // 上次刷新就是今天：不再请求网络，当天只刷新一次
        if (bitmap != null && BingCardCache.day == today) {
            BingCardCache.loaded = true
            BingCardCache.bitmap = bitmap
            BingCardCache.loading = false
            return@LaunchedEffect
        }
        // 只有真的没有旧图时才显示「正在读取」
        loading = bitmap == null

        // 2) 后台刷新最新一张，拿到了再替换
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
                if (item != null) {
                    val url = WallpaperRepository.imageUrl(item, WallpaperRepository.Kind.PREVIEW)
                    // 与当前展示的是同一张就不重复解码；没有图时必须解码
                    if (bitmap == null || url != BingCardCache.imageUrl) {
                        val image = runCatching {
                            WallpaperImageLoader.thumbnail(listOf(url), maxSide = 1080)
                        }.getOrNull()
                        if (image != null) {
                            bitmap = image
                            bing = item
                            labelTitle = item.title
                            labelSub = item.subcategory
                            BingCardCache.title = item.title
                            BingCardCache.subtitle = item.subcategory
                            withContext(Dispatchers.IO) {
                                BingCardStore.save(context, image, item.title, item.subcategory, url, today)
                            }
                        } else if (bitmap == null) {
                            bing = item
                            labelTitle = item.title
                            labelSub = item.subcategory
                            BingCardCache.title = item.title
                            BingCardCache.subtitle = item.subcategory
                        }
                    } else if (bitmap != null) {
                        bing = item
                    }
                    BingCardCache.imageUrl = url
                    BingCardCache.day = today
                }
                // 写入单例：之后切多少次 tab 都不再加载
                BingCardCache.wallpaper = item
                BingCardCache.bitmap = bitmap
                BingCardCache.loaded = true
            }
            .onFailure { if (bitmap == null) error = it.message ?: "读取必应壁纸失败" }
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
        fullBleed = true,
    ) {
        val image = bitmap
        // 整张图可点：进入壁纸图库。
        // fullBleed 下卡片内边距为 0，图片直接贴到卡片边缘，圆角由 PrismCard 自身裁出。
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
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
                            text = labelTitle?.ifBlank { "今日必应壁纸" } ?: "今日必应壁纸",
                            style = PrismType.Headline,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val sub = labelSub
                        if (!sub.isNullOrBlank()) {
                            Text(
                                text = sub,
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
