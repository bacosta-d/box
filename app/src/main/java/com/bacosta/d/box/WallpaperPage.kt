package com.bacosta.d.box

import android.app.WallpaperManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.wall.WallpaperOutput
import com.bacosta.d.box.wall.WallpaperRender
import com.bacosta.d.box.wall.WallpaperSettings
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismButtonRow
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismScaffold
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
 * 选主图、选底图、调主图显示宽高与留白、设成壁纸或导出 PNG——
 * 但实现按 box 的风格重写：Compose + prism 组件，产物按 box 的统一输出路径落盘。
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

    // 参数直接读偏好，改了就存
    var mainWidth by remember { mutableStateOf(prefs.mainWidth) }
    var mainHeight by remember { mutableStateOf(prefs.mainHeight) }
    var mainTop by remember { mutableStateOf(prefs.mainTop) }
    var cornerRadius by remember { mutableStateOf(prefs.cornerRadius) }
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
    // 预览最多占 42% 屏高，下面的控件要露得出来
    val screenHeightDp = remember {
        val metrics = context.resources.displayMetrics
        metrics.heightPixels / metrics.density
    }
    val screenWidthDp = remember {
        val metrics = context.resources.displayMetrics
        metrics.widthPixels / metrics.density
    }

    // 主图 / 底图任一变化就重算预览
    LaunchedEffect(
        mainImage, baseImage, mainWidth, mainHeight, mainTop,
        cornerRadius, shadeHeight, shadeAlpha, mainAlpha, blurRadius, mainAsBase,
        canvasW, canvasH,
    ) {
        val main = mainImage
        val base = baseImage
        if (main == null && base == null) {
            preview = null
            return@LaunchedEffect
        }
        preview = withContext(Dispatchers.Default) {
            buildPreview(
                main, base, canvasW, canvasH, mainWidth, mainHeight, mainTop,
                cornerRadius, shadeHeight, shadeAlpha, mainAlpha, blurRadius, mainAsBase,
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
        prefs.mainWidth = mainWidth
        prefs.mainHeight = mainHeight
        prefs.mainTop = mainTop
        prefs.cornerRadius = cornerRadius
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

    PrismScaffold(
        title = "氢壁纸",
        subtitle = "主图 + 底图合成壁纸",
        leading = { BoxBackGlyph() },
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
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(ComposeColor(0xFF17171C)),
                    contentAlignment = Alignment.Center,
                ) {
                    // 预览按壁纸原始比例显示：宽度占满（去掉内边距），高度封顶 42% 屏高
                    val ratio = canvasW.toFloat() / canvasH.toFloat().coerceAtLeast(1f)
                    val maxH = screenHeightDp * 0.42f
                    val boxW = screenWidthDp - 32f
                    val boxH = min(boxW / ratio, maxH)
                    Image(
                        bitmap = (preview ?: blankBitmap(canvasW, canvasH)).asImageBitmap(),
                        contentDescription = "壁纸预览",
                        modifier = Modifier
                            .width(boxW.dp)
                            .height(boxH.dp),
                        contentScale = ContentScale.Fit,
                    )
                    if (preview == null) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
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
            }

            item {
                PrismButtonRow {
                    PrismButton(
                        text = "选主图",
                        onClick = { pickMain.launch("image/*") },
                        modifier = Modifier.weight(1f),
                    )
                    PrismButton(
                        text = "选底图",
                        onClick = { pickBase.launch("image/*") },
                        modifier = Modifier.weight(1f),
                        enabled = mainImage != null,
                    )
                }
            }

            item {
                PrismButtonRow {
                    PrismButton(
                        text = if (working) "处理中…" else "设为壁纸",
                        onClick = { setWallpaper() },
                        modifier = Modifier.weight(1f),
                        enabled = preview != null && !working,
                    )
                    PrismButton(
                        text = "导出 PNG",
                        onClick = { export() },
                        modifier = Modifier.weight(1f),
                        enabled = preview != null && !working,
                    )
                }
            }

            if (notice != null) {
                item {
                    Text(
                        text = notice.orEmpty(),
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
            }

            item {
                PrismSectionHeader(title = "合成", first = true)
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
                        title = "主图宽",
                        subtitle = "$mainWidth px",
                        showDivider = true,
                        onClick = {
                            mainWidth = if (mainWidth <= 0) canvasW * 2 / 3 else 0
                            persist()
                        },
                    )
                    PrismListRow(
                        title = "主图高",
                        subtitle = "$mainHeight px",
                        showDivider = true,
                        onClick = {
                            mainHeight = if (mainHeight <= 0) canvasH / 3 else 0
                            persist()
                        },
                    )
                    PrismListRow(
                        title = "主图顶部留白",
                        subtitle = "$mainTop px",
                        showDivider = true,
                        onClick = {
                            mainTop = if (mainTop <= 0) canvasH / 8 else 0
                            persist()
                        },
                    )
                    PrismListRow(
                        title = "圆角",
                        subtitle = "$cornerRadius px",
                        showDivider = true,
                        onClick = {
                            cornerRadius = if (cornerRadius <= 0) 32 else 0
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
                    PrismListGroup {
                        PrismListRow(
                            title = "底图模糊半径",
                            subtitle = "$blurRadius",
                            showDivider = true,
                            onClick = {
                                blurRadius = (blurRadius + 8) % 56
                                persist()
                            },
                        )
                        PrismListRow(
                            title = "压暗条高度",
                            subtitle = "$shadeHeight px",
                            showDivider = true,
                            onClick = {
                                shadeHeight = (shadeHeight + 32) % 160
                                persist()
                            },
                        )
                        PrismListRow(
                            title = "压暗条浓度",
                            subtitle = "$shadeAlpha / 255",
                            showDivider = true,
                            onClick = {
                                shadeAlpha = (shadeAlpha + 32) % 256
                                persist()
                            },
                        )
                        PrismListRow(
                            title = "主图不透明度",
                            subtitle = "$mainAlpha / 255",
                            onClick = {
                                mainAlpha = (mainAlpha + 32) % 256
                                persist()
                            },
                        )
                    }
                }
            }

            item {
                PrismListGroup {
                    PrismListRow(
                        title = "画布尺寸",
                        subtitle = "${canvasW} × ${canvasH}",
                        showDivider = true,
                    )
                    PrismListRow(
                        title = "产物目录",
                        subtitle = WallpaperOutput.dir(context),
                    )
                }
            }
        }
    }
}

/**
 * 空预览用的占位图（纯色）。
 */
private fun blankBitmap(width: Int, height: Int): Bitmap {
    val w = if (width > 0) width else 1080
    val h = if (height > 0) height else 2400
    return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
        eraseColor(0xFF17171C.toInt())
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
    mainWidth: Int,
    mainHeight: Int,
    mainTop: Int,
    cornerRadius: Int,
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
    val mw = if (mainWidth > 0) mainWidth else canvasW * 67 / 72
    val mh = if (mainHeight > 0) mainHeight else canvasH / 3
    val top = if (mainTop > 0) mainTop else canvasH / 8
    val result = WallpaperRender.compose(
        canvasWidth = canvasW,
        canvasHeight = canvasH,
        base = baseLayer,
        main = main,
        baseColor = 0xFF101014.toInt(),
        mainWidth = mw,
        mainHeight = mh,
        mainTop = top,
        cornerRadius = cornerRadius.toFloat(),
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
