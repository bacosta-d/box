package com.bacosta.d.box

import android.app.WallpaperManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Crop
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
import kotlin.math.min

/**
 * 氢壁纸：主图 + 底图合成一张壁纸。
 *
 * 交互沿用「氢气」(com.forhklx.hydrogen) 的思路——
 * 选主图、选底图、调主图大小与位置、设成壁纸或导出 PNG——
 * 但实现按 box 的风格重写：Compose + prism 组件，参数用步进器直输，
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
    var showAdvanced by remember { mutableStateOf(false) }
    var cropping by remember { mutableStateOf(false) }

    // 参数
    var geometry by remember { mutableStateOf(prefs.geometry) }
    var shadeHeight by remember { mutableStateOf(prefs.shadeHeight) }
    var shadeAlpha by remember { mutableStateOf(prefs.shadeAlpha) }
    var mainAlpha by remember { mutableStateOf(prefs.mainAlpha) }
    var blurRadius by remember { mutableStateOf(prefs.blurRadius) }
    var mainAsBase by remember { mutableStateOf(prefs.mainAsBase) }

    val screen = remember {
        val metrics = context.resources.displayMetrics
        metrics.widthPixels to metrics.heightPixels
    }
    val canvasW = prefs.canvasWidth.takeIf { it > 0 } ?: screen.first
    val canvasH = prefs.canvasHeight.takeIf { it > 0 } ?: screen.second

    // 主图 / 底图任一变化就重算预览
    LaunchedEffect(
        mainImage, baseImage, geometry, shadeHeight, shadeAlpha, mainAlpha,
        blurRadius, mainAsBase, canvasW, canvasH,
    ) {
        val main = mainImage
        val base = baseImage
        if (main == null && base == null) {
            preview = null
            return@LaunchedEffect
        }
        preview = withContext(Dispatchers.Default) {
            buildPreview(
                main, base, canvasW, canvasH, geometry,
                shadeHeight, shadeAlpha, mainAlpha, blurRadius, mainAsBase,
            )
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
        prefs.shadeHeight = shadeHeight
        prefs.shadeAlpha = shadeAlpha
        prefs.mainAlpha = mainAlpha
        prefs.blurRadius = blurRadius
        prefs.mainAsBase = mainAsBase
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
                base = baseImage,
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
        subtitle = "主图 + 底图合成壁纸",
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
                // 有图时按壁纸比例显示，没图时不占位
                val shot = preview
                if (shot != null) {
                    val ratio = canvasW.toFloat() / canvasH.toFloat().coerceAtLeast(1f)
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    val boxW = with(density) {
                        (androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp() - 32.dp)
                    }
                    Box(
                        Modifier
                            .padding(horizontal = 16.dp)
                            .fillMaxWidth()
                            .height(with(density) { (boxW / ratio).coerceAtMost(420.dp) }),
                    ) {
                        Image(
                            bitmap = shot.asImageBitmap(),
                            contentDescription = "壁纸预览",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit,
                        )
                    }
                } else {
                    // 空态：没有图时不画黑幕布，只放一段紧凑的提示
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
                // 按钮排布与玻璃 Dock 一致：12dp 间隔的紧凑行，主次按钮配对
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
                // 不是页面上第一个分组，要带 35dp 的组间距
                PrismSectionHeader(title = "合成")
                PrismListGroup {
                    PrismToggleRow(
                        title = "主图作底图",
                        subtitle = "把主图降采样铺满整屏当背景",
                        checked = mainAsBase,
                        onCheckedChange = {
                            mainAsBase = it
                            persist()
                        },
                        showDivider = true,
                    )
                    PrismListRow(
                        title = "裁剪主图",
                        subtitle = "缩放与位置",
                        showDivider = true,
                        enabled = mainImage != null,
                        onClick = { cropping = true },
                    )
                    WallpaperUi.NumberRow(
                        title = "缩放",
                        value = geometry.scalePercent,
                        suffix = "%",
                        step = 5,
                        minValue = 10,
                        maxValue = 300,
                        showDivider = true,
                        onChange = {
                            geometry = geometry.copy(scalePercent = it)
                            persist()
                        },
                    )
                    WallpaperUi.NumberRow(
                        title = "上下位置",
                        value = geometry.offsetY,
                        suffix = "px",
                        step = 16,
                        minValue = -2000,
                        maxValue = 2000,
                        showDivider = true,
                        onChange = {
                            geometry = geometry.copy(offsetY = it)
                            persist()
                        },
                    )
                    WallpaperUi.NumberRow(
                        title = "圆角",
                        value = geometry.cornerRadius,
                        suffix = "px",
                        step = 8,
                        minValue = 0,
                        maxValue = 200,
                        showDivider = true,
                        onChange = {
                            geometry = geometry.copy(cornerRadius = it)
                            persist()
                        },
                    )
                    PrismListRow(
                        title = "高级参数",
                        subtitle = "模糊、压暗条、透明度",
                        onClick = { showAdvanced = !showAdvanced },
                    )
                }
            }

            if (showAdvanced) {
                item {
                    Spacer(Modifier.height(PrismMetrics.listSectionGap))
                    PrismListGroup {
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
                            title = "主图底部压暗高度",
                            value = shadeHeight,
                            suffix = "px",
                            step = 16,
                            minValue = 0,
                            maxValue = 300,
                            showDivider = true,
                            onChange = {
                                shadeHeight = it
                                persist()
                            },
                        )
                        WallpaperUi.NumberRow(
                            title = "主图底部压暗浓度",
                            value = shadeAlpha,
                            step = 16,
                            minValue = 0,
                            maxValue = 255,
                            showDivider = true,
                            onChange = {
                                shadeAlpha = it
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
            }

            item {
                // 与上一张卡片之间留组间距；这张卡片放信息与恢复默认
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
                        subtitle = "缩放、圆角、模糊、压暗条回到默认值",
                        onClick = {
                            geometry = WallpaperGeometry(
                                scalePercent = WallpaperGeometry.DEFAULT_SCALE_PERCENT,
                                offsetX = 0,
                                offsetY = 0,
                                cornerRadius = WallpaperGeometry.DEFAULT_CORNER_RADIUS,
                            )
                            shadeHeight = 0
                            shadeAlpha = 120
                            mainAlpha = 255
                            blurRadius = 24
                            persist()
                            notice = "已恢复默认参数"
                        },
                    )
                }
            }
        }
    }
}

/**
 * 合成预览：底图（可选，或由主图降采样） + 主图 + 压暗条。
 */
private fun buildPreview(
    main: Bitmap?,
    base: Bitmap?,
    canvasW: Int,
    canvasH: Int,
    geometry: WallpaperGeometry,
    shadeHeight: Int,
    shadeAlpha: Int,
    mainAlpha: Int,
    blurRadius: Int,
    mainAsBase: Boolean,
): Bitmap {
    val baseLayer: Bitmap? = when {
        base != null -> WallpaperRender.cropTo(base, canvasW, canvasH)
        mainAsBase && main != null -> {
            val scaled = WallpaperRender.cropTo(main, canvasW, canvasH)
            if (scaled != null && blurRadius > 0) {
                val blurred = blurBitmap(scaled, blurRadius)
                if (blurred !== scaled) scaled.recycle()
                blurred
            } else {
                scaled
            }
        }
        else -> null
    }
    val result = WallpaperRender.compose(
        canvasWidth = canvasW,
        canvasHeight = canvasH,
        base = baseLayer,
        main = main,
        baseColor = 0xFF101014.toInt(),
        geometry = geometry,
        topShadeHeight = shadeHeight,
        topShadeAlpha = shadeAlpha,
        mainAlpha = mainAlpha,
    )
    if (baseLayer != null && baseLayer !== main) baseLayer.recycle()
    return result.bitmap
}

/**
 * 简单的高斯模糊近似（RenderScript 已不可用，这里用两遍盒式滤波）。
 */
private fun blurBitmap(src: Bitmap, radius: Int): Bitmap {
    if (radius <= 0) return src
    val w = src.width
    val h = src.height
    val pixels = IntArray(w * h)
    src.getPixels(pixels, 0, w, 0, 0, w, h)
    val tmp = IntArray(pixels.size)
    boxBlur(pixels, tmp, w, h, radius)
    boxBlur(tmp, pixels, w, h, radius)
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    out.setPixels(pixels, 0, w, 0, 0, w, h)
    return out
}

private fun boxBlur(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
    val window = radius * 2 + 1
    for (y in 0 until h) {
        val row = y * w
        var a = 0
        var r = 0
        var g = 0
        var b = 0
        for (i in -radius..radius) {
            val c = src[row + i.coerceIn(0, w - 1)]
            a += (c ushr 24) and 0xFF
            r += (c shr 16) and 0xFF
            g += (c shr 8) and 0xFF
            b += c and 0xFF
        }
        for (x in 0 until w) {
            dst[row + x] = ((a / window) shl 24) or
                ((r / window) shl 16) or ((g / window) shl 8) or (b / window)
            val outC = src[row + (x - radius).coerceIn(0, w - 1)]
            val inC = src[row + (x + radius + 1).coerceIn(0, w - 1)]
            a += ((inC ushr 24) and 0xFF) - ((outC ushr 24) and 0xFF)
            r += ((inC shr 16) and 0xFF) - ((outC shr 16) and 0xFF)
            g += ((inC shr 8) and 0xFF) - ((outC shr 8) and 0xFF)
            b += (inC and 0xFF) - (outC and 0xFF)
        }
    }
    for (x in 0 until w) {
        var a = 0
        var r = 0
        var g = 0
        var b = 0
        for (i in -radius..radius) {
            val c = src[i.coerceIn(0, h - 1) * w + x]
            a += (c ushr 24) and 0xFF
            r += (c shr 16) and 0xFF
            g += (c shr 8) and 0xFF
            b += c and 0xFF
        }
        for (y in 0 until h) {
            dst[y * w + x] = ((a / window) shl 24) or
                ((r / window) shl 16) or ((g / window) shl 8) or (b / window)
            val outC = src[(y - radius).coerceIn(0, h - 1) * w + x]
            val inC = src[(y + radius + 1).coerceIn(0, h - 1) * w + x]
            a += ((inC ushr 24) and 0xFF) - ((outC ushr 24) and 0xFF)
            r += ((inC shr 16) and 0xFF) - ((outC shr 16) and 0xFF)
            g += ((inC shr 8) and 0xFF) - ((outC shr 8) and 0xFF)
            b += (inC and 0xFF) - (outC and 0xFF)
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
