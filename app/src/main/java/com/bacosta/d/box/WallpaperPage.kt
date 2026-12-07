package com.bacosta.d.box

import android.app.WallpaperManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.wall.WallpaperCropPage
import com.bacosta.d.box.wall.WallpaperColorPage
import com.bacosta.d.box.wall.WallpaperGeometry
import com.bacosta.d.box.wall.WallpaperOutput
import com.bacosta.d.box.wall.WallpaperRender
import com.bacosta.d.box.wall.WallpaperSettings
import com.bacosta.d.box.wall.WallpaperUi
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismMetrics
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismToggleRow
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 氢壁纸：主图卡片 + 模糊底图合成一张壁纸。
 *
 * 视觉对齐原版：主图是带投影的圆角卡片，浮在模糊底图上。
 * 参数沿用原版模型——顶部间距 / 圆角 / 主图宽 / 主图高 / 阴影不透明度；
 * 产物按 box 的统一输出路径落盘。
 */
@Composable
fun WallpaperPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    val prefs = remember { WallpaperSettings(context) }

    var mainImage by remember { mutableStateOf<Bitmap?>(null) }
    var baseImage by remember { mutableStateOf<Bitmap?>(null) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var working by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var cropping by remember { mutableStateOf(false) }

    // 参数
    var geometry by remember { mutableStateOf(prefs.geometry) }
    var shadowAlpha by remember { mutableStateOf(prefs.shadowAlphaPercent) }
    var statusShadeAlpha by remember { mutableStateOf(prefs.statusShadeAlphaPercent) }
    var statusShadeStyle by remember { mutableStateOf(prefs.statusShadeStyle) }
    var mainShadeStyle by remember { mutableStateOf(prefs.mainShadeStyle) }
    var mainAlpha by remember { mutableStateOf(prefs.mainAlpha) }
    var blurRadius by remember { mutableStateOf(prefs.blurRadius) }
    var mainAsBase by remember { mutableStateOf(prefs.mainAsBase) }
    var baseColor by remember { mutableStateOf(prefs.baseColor) }
    var pickingColor by remember { mutableStateOf(false) }

    val screen = remember {
        val metrics = context.resources.displayMetrics
        metrics.widthPixels to metrics.heightPixels
    }
    // 老版本遗留的参数值归位到原版默认（只做一次）
    LaunchedEffect(Unit) {
        prefs.migrateIfNeeded(screen.first, screen.second)
    }
    val canvasW = prefs.canvasWidth.takeIf { it > 0 } ?: screen.first
    val canvasH = prefs.canvasHeight.takeIf { it > 0 } ?: screen.second

    LaunchedEffect(
        mainImage, baseImage, geometry, shadowAlpha, statusShadeAlpha, statusShadeStyle,
        mainShadeStyle, mainAlpha, blurRadius, mainAsBase, baseColor, canvasW, canvasH,
    ) {
        val main = mainImage
        if (main == null && baseImage == null) {
            preview = null
            return@LaunchedEffect
        }
        preview = withContext(Dispatchers.Default) {
            WallpaperRender.compose(
                context = context,
                canvasWidth = canvasW,
                canvasHeight = canvasH,
                main = main,
                base = baseImage,
                geometry = geometry,
                options = prefs.options(),
            ).bitmap
        }
    }

    val pickMain = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val bmp = withContext(Dispatchers.IO) { decodeScaled(context, uri, canvasW * 2) }
            if (bmp == null) notice = "读取图片失败" else {
                mainImage = bmp
                notice = null
            }
        }
    }

    val pickBase = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val bmp = withContext(Dispatchers.IO) { decodeScaled(context, uri, canvasW * 2) }
            if (bmp == null) notice = "读取图片失败" else {
                baseImage = bmp
                notice = null
            }
        }
    }

    fun persist() {
        prefs.geometry = geometry
        prefs.shadowAlphaPercent = shadowAlpha
        prefs.statusShadeAlphaPercent = statusShadeAlpha
        prefs.statusShadeStyle = statusShadeStyle
        prefs.mainShadeStyle = mainShadeStyle
        prefs.mainAlpha = mainAlpha
        prefs.blurRadius = blurRadius
        prefs.mainAsBase = mainAsBase
        prefs.baseColor = baseColor
    }

    fun resetAll() {
        geometry = WallpaperGeometry.DEFAULT
        shadowAlpha = 100
        statusShadeAlpha = 100
        statusShadeStyle = 1
        mainShadeStyle = 1
        mainAlpha = 255
        blurRadius = 24
        mainAsBase = false
        baseColor = 0xFFEDEDED.toInt()
        persist()
        notice = "已恢复默认参数"
    }

    // 裁剪页 / 取色页是整屏子页面，系统返回键要退回主页面，而不是退出工具。
    BackHandler(enabled = pickingColor || cropping) {
        when {
            pickingColor -> pickingColor = false
            else -> cropping = false
        }
    }

    if (pickingColor) {
        WallpaperColorPage(
            initialColor = baseColor,
            onBack = { pickingColor = false },
            onApply = {
                baseColor = it
                persist()
                pickingColor = false
            },
        )
        return
    }

    fun setWallpaper() {
        val shot = preview
        if (shot == null) {
            notice = "先选一张主图"
            return
        }
        working = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { WallpaperManager.getInstance(context).setBitmap(shot) }.isSuccess
            }
            working = false
            notice = if (ok) "已设为壁纸" else "设壁纸失败（系统拒绝了）"
        }
    }

    fun export() {
        val shot = preview
        if (shot == null) {
            notice = "先选一张主图"
            return
        }
        working = true
        scope.launch {
            val path = withContext(Dispatchers.IO) {
                runCatching {
                    val file = File(WallpaperOutput.dir(context), WallpaperOutput.newFileName())
                    file.outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    // 公共目录直接写绕过了 MediaStore，扫描一下让相册立刻看到
                    com.bacosta.d.box.ui.MediaIndexer.scanImage(context, file.absolutePath)
                    file.absolutePath
                }.getOrNull()
            }
            working = false
            notice = if (path != null) "已保存：$path" else "保存失败"
        }
    }

    if (cropping) {
        val main = mainImage
        if (main != null) {
            WallpaperCropPage(
                source = main,
                canvasWidth = canvasW,
                canvasHeight = canvasH,
                initial = geometry,
                onBack = { cropping = false },
                onApply = {
                    geometry = it
                    persist()
                    cropping = false
                },
            )
            return
        }
        cropping = false
    }

    PrismScaffold(
        title = "氢壁纸",
        subtitle = "主图卡片 + 模糊底图",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + PrismMetrics.appBarContentGap,
                bottom = 40.dp,
            ),
        ) {
            item {
                val shot = preview
                if (shot != null) {
                    val ratio = canvasW.toFloat() / canvasH.toFloat().coerceAtLeast(1f)
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    val containerW = with(density) {
                        androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp()
                    }
                    val containerH = with(density) {
                        androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp()
                    }
                    // 预览框完整容纳壁纸：宽度 = 栏宽-32，高度按比例，
                    // 高度超过 62% 屏高时以高度为准缩宽，保证整幅可见
                    val maxW = containerW - 32.dp
                    val maxH = containerH * 0.62f
                    val boxH = (maxW / ratio).coerceAtMost(maxH)
                    val boxW = boxH * ratio
                    Box(
                        Modifier
                            .padding(horizontal = 16.dp)
                            .fillMaxWidth()
                            .height(boxH),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            bitmap = shot.asImageBitmap(),
                            contentDescription = "壁纸预览",
                            modifier = Modifier.width(boxW).fillMaxHeight(),
                            contentScale = ContentScale.FillBounds,
                        )
                    }
                } else {
                    Column(
                        Modifier
                            .padding(horizontal = 16.dp)
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            Icons.Rounded.Image,
                            contentDescription = null,
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(36.dp),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "选一张主图开始",
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }

            item {
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PrismButton(
                        text = "选主图",
                        onClick = { pickMain.launch("image/*") },
                        modifier = Modifier.weight(1f),
                    )
                    PrismTonalButton(
                        text = "选底图",
                        onClick = { pickBase.launch("image/*") },
                        modifier = Modifier.weight(1f),
                        enabled = mainImage != null,
                    )
                }
            }

            item {
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PrismButton(
                        text = if (working) "处理中…" else "设为壁纸",
                        onClick = { setWallpaper() },
                        modifier = Modifier.weight(1f),
                        enabled = preview != null && !working,
                    )
                    PrismTonalButton(
                        text = "导出 PNG",
                        onClick = { export() },
                        modifier = Modifier.weight(1f),
                        enabled = preview != null && !working,
                    )
                }
            }

            if (notice != null) {
                item {
                    Spacer(Modifier.height(PrismMetrics.listHeaderGap))
                    Text(
                        text = notice.orEmpty(),
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }

            item {
                PrismSectionHeader(title = "参数")
                PrismListGroup {
                    PrismToggleRow(
                        title = "主图作底图",
                        subtitle = "关掉时铺「自定义底色」的纯色（原版默认）",
                        checked = mainAsBase,
                        onCheckedChange = {
                            mainAsBase = it
                            persist()
                        },
                        showDivider = true,
                    )
                    PrismListRow(
                        title = "自定义底色",
                        subtitle = "#%06X".format(baseColor and 0xFFFFFF),
                        showDivider = true,
                        onClick = { pickingColor = true },
                    )
                    PrismListRow(
                        title = "取色焦点",
                        subtitle = "裁切保留哪一部分（进裁剪页调整）",
                        showDivider = true,
                        enabled = mainImage != null,
                        onClick = { cropping = true },
                    )
                    WallpaperUi.NumberRow(
                        title = "顶部间距",
                        value = geometry.topGap,
                        suffix = "px",
                        step = 16,
                        minValue = 0,
                        maxValue = canvasH,
                        showDivider = true,
                        onChange = {
                            geometry = geometry.copy(topGap = it)
                            persist()
                        },
                    )
                    WallpaperUi.NumberRow(
                        title = "圆角",
                        value = geometry.cornerRadius,
                        suffix = "px",
                        step = 6,
                        minValue = 0,
                        maxValue = 200,
                        showDivider = true,
                        onChange = {
                            geometry = geometry.copy(cornerRadius = it)
                            persist()
                        },
                    )
                    WallpaperUi.NumberRow(
                        title = "主图宽",
                        value = geometry.mainWidth,
                        suffix = "px",
                        step = 24,
                        minValue = 0,
                        maxValue = canvasW,
                        showDivider = true,
                        onChange = {
                            geometry = geometry.copy(mainWidth = it)
                            persist()
                        },
                    )
                    WallpaperUi.NumberRow(
                        title = "主图高",
                        value = geometry.mainHeight,
                        suffix = "px",
                        step = 24,
                        minValue = 0,
                        maxValue = canvasH,
                        showDivider = true,
                        onChange = {
                            geometry = geometry.copy(mainHeight = it)
                            persist()
                        },
                    )
                    WallpaperUi.NumberRow(
                        title = "主图阴影不透明度",
                        value = shadowAlpha,
                        step = 10,
                        minValue = 0,
                        maxValue = 100,
                        showDivider = true,
                        onChange = {
                            shadowAlpha = it
                            persist()
                        },
                    )
                    WallpaperUi.NumberRow(
                        title = "状态栏阴影不透明度",
                        value = statusShadeAlpha,
                        step = 10,
                        minValue = 0,
                        maxValue = 100,
                        showDivider = true,
                        onChange = {
                            statusShadeAlpha = it
                            persist()
                        },
                    )
                    PrismListRow(
                        title = "状态栏阴影样式",
                        subtitle = if (statusShadeStyle == 0) "关闭" else "样式 $statusShadeStyle / ${com.bacosta.d.box.wall.ShadeTextures.STYLE_COUNT}",
                        showDivider = true,
                        onClick = {
                            // 0（关）→ 1..11 循环
                            statusShadeStyle = (statusShadeStyle + 1) % (com.bacosta.d.box.wall.ShadeTextures.STYLE_COUNT + 1)
                            persist()
                        },
                    )
                    PrismListRow(
                        title = "主图阴影样式",
                        subtitle = if (mainShadeStyle == 0) "关闭" else "样式 $mainShadeStyle / ${com.bacosta.d.box.wall.ShadeTextures.STYLE_COUNT}",
                        showDivider = true,
                        onClick = {
                            mainShadeStyle = (mainShadeStyle + 1) % (com.bacosta.d.box.wall.ShadeTextures.STYLE_COUNT + 1)
                            persist()
                        },
                    )
                    WallpaperUi.NumberRow(
                        title = "底图模糊半径",
                        value = blurRadius,
                        step = 4,
                        minValue = 0,
                        maxValue = 50,
                        showDivider = true,
                        onChange = {
                            blurRadius = it
                            persist()
                        },
                    )
                    WallpaperUi.NumberRow(
                        title = "主图不透明度",
                        value = mainAlpha,
                        step = 16,
                        minValue = 0,
                        maxValue = 255,
                        onChange = {
                            mainAlpha = it
                            persist()
                        },
                    )
                }
            }

            item {
                Spacer(Modifier.height(PrismMetrics.listSectionGap))
                PrismListGroup {
                    PrismListRow(
                        title = "画布尺寸",
                        subtitle = "${canvasW} × ${canvasH}",
                        showDivider = true,
                    )
                    PrismListRow(
                        title = "产物目录",
                        subtitle = WallpaperOutput.dir(context),
                        showDivider = true,
                    )
                    PrismListRow(
                        title = "恢复默认参数",
                        subtitle = "全部参数回到默认值",
                        onClick = { resetAll() },
                    )
                }
            }
        }
    }
}

/**
 * 读图并按最大边降采样，避免大图直接进内存。
 */
private fun decodeScaled(context: android.content.Context, uri: Uri, maxSide: Int): Bitmap? =
    runCatching {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val w = bounds.outWidth.coerceAtLeast(1)
        val h = bounds.outHeight.coerceAtLeast(1)
        var sample = 1
        while (w / sample > maxSide || h / sample > maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: return@runCatching null
        val orientation = runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                android.media.ExifInterface(stream).getAttributeInt(
                    android.media.ExifInterface.TAG_ORIENTATION,
                    android.media.ExifInterface.ORIENTATION_NORMAL,
                )
            }
        }.getOrNull() ?: android.media.ExifInterface.ORIENTATION_NORMAL
        when (orientation) {
            android.media.ExifInterface.ORIENTATION_ROTATE_90 ->
                rotateBitmap(bitmap, 90f)
            android.media.ExifInterface.ORIENTATION_ROTATE_180 ->
                rotateBitmap(bitmap, 180f)
            android.media.ExifInterface.ORIENTATION_ROTATE_270 ->
                rotateBitmap(bitmap, 270f)
            else -> bitmap
        }
    }.getOrNull()

private fun rotateBitmap(src: Bitmap, degrees: Float): Bitmap {
    val matrix = android.graphics.Matrix().apply { postRotate(degrees) }
    return Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
}
