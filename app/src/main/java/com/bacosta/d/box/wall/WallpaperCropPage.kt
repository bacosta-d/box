package com.bacosta.d.box.wall

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.BoxBackGlyph
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismButtonRow
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismType
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 裁剪页：调整主图在壁纸里的缩放与位置。
 *
 * 交互是氢气的做法——拖动图来平移、双击复位——但按 box 的方式重写：
 * 参数用数值直输，不靠循环切换；预览区不挂黑幕布，直接显示壁纸成品。
 */
@Composable
fun WallpaperCropPage(
    source: Bitmap,
    base: Bitmap?,
    canvasWidth: Int,
    canvasHeight: Int,
    initial: WallpaperGeometry,
    onBack: () -> Unit,
    onApply: (WallpaperGeometry) -> Unit,
) {
    val colors = LocalPrismColors.current
    val density = LocalDensity.current

    var geo by remember { mutableStateOf(initial) }

    // 预览：宽度铺满，高度按壁纸比例
    val previewW = 360
    val previewH = (previewW.toFloat() * canvasHeight / canvasWidth).roundToInt().coerceAtLeast(1)

    val composed = remember(source, base, geo, previewW, previewH) {
        composeThumb(source, base, previewW, previewH, geo)
    }

    PrismScaffold(
        title = "裁剪主图",
        subtitle = "拖动调整位置",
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
                // 预览按壁纸比例显示，高度封顶 45% 屏高，参数区要露在下面
                val density = LocalDensity.current
                val contentW = with(density) {
                    (androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp() - 32.dp)
                }
                val screenH = with(density) {
                    androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp()
                } * 0.45f
                val ratio = canvasWidth.toFloat() / canvasHeight.toFloat().coerceAtLeast(1f)
                val boxH = (contentW / ratio).coerceAtMost(screenH)
                val boxW = boxH * ratio
                Box(
                    Modifier
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .fillMaxWidth()
                        .height(boxH),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        bitmap = composed.asImageBitmap(),
                        contentDescription = "裁剪预览",
                        modifier = Modifier
                            .width(boxW)
                            .fillMaxHeight()
                            .pointerInput(geo) {
                                detectTapGestures(
                                    onDoubleTap = { geo = geo.reset() },
                                )
                            }
                            .pointerInput(geo) {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    // 拖动像素换算回成品像素
                                    val scale = canvasWidth.toFloat() / size.width
                                    geo = geo.copy(
                                        offsetX = geo.offsetX + (dragAmount.x * scale).roundToInt(),
                                        offsetY = geo.offsetY + (dragAmount.y * scale).roundToInt(),
                                    )
                                }
                            },
                        contentScale = ContentScale.FillBounds,
                    )
                    // 主图边框：告诉用户图落在哪
                    Canvas(Modifier.size(boxW, boxH)) {
                        val rect = geo.mainRect(canvasWidth, canvasHeight)
                        val sx = size.width / canvasWidth.toFloat()
                        val sy = size.height / canvasHeight.toFloat()
                        drawRect(
                            color = ComposeColor.White.copy(alpha = 0.9f),
                            topLeft = Offset(rect.left * sx, rect.top * sy),
                            size = Size(rect.width() * sx, rect.height() * sy),
                            style = Stroke(width = 2.dp.toPx()),
                        )
                    }
                }
            }

            item {
                PrismButtonRow {
                    PrismButton(
                        text = "重置",
                        onClick = { geo = geo.reset() },
                        modifier = Modifier.weight(1f),
                    )
                    PrismButton(
                        text = "应用",
                        onClick = { onApply(geo) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            item {
                PrismSectionHeader(title = "主图", first = true)
                PrismListGroup {
                    WallpaperUi.NumberRow(
                        title = "缩放",
                        value = geo.scalePercent,
                        suffix = "%",
                        step = 5,
                        minValue = 10,
                        maxValue = 300,
                        showDivider = true,
                        onChange = { geo = geo.copy(scalePercent = it) },
                    )
                    WallpaperUi.NumberRow(
                        title = "水平偏移",
                        value = geo.offsetX,
                        suffix = "px",
                        step = 8,
                        minValue = -2000,
                        maxValue = 2000,
                        showDivider = true,
                        onChange = { geo = geo.copy(offsetX = it) },
                    )
                    WallpaperUi.NumberRow(
                        title = "垂直偏移",
                        value = geo.offsetY,
                        suffix = "px",
                        step = 8,
                        minValue = -2000,
                        maxValue = 2000,
                        showDivider = true,
                        onChange = { geo = geo.copy(offsetY = it) },
                    )
                    WallpaperUi.NumberRow(
                        title = "圆角",
                        value = geo.cornerRadius,
                        suffix = "px",
                        step = 8,
                        minValue = 0,
                        maxValue = 200,
                        onChange = { geo = geo.copy(cornerRadius = it) },
                    )
                }
            }

            item {
                PrismListGroup {
                    PrismListRow(
                        title = "重置",
                        subtitle = "回到居中、默认大小",
                        onClick = { geo = geo.reset() },
                    )
                }
            }
        }
    }
}

/**
 * 主图几何参数：相对默认尺寸的缩放倍数 + 居中基准上的偏移 + 圆角。
 *
 * 用「缩放 + 偏移」而不是绝对宽高，好处是换屏幕尺寸时构图比例不变。
 */
data class WallpaperGeometry(
    /** 缩放百分比，10–300。 */
    val scalePercent: Int,
    /** 水平偏移像素，相对居中位置。 */
    val offsetX: Int,
    /** 垂直偏移像素，相对默认顶部位置。 */
    val offsetY: Int,
    /** 圆角像素。 */
    val cornerRadius: Int,
) {
    val scale: Float get() = scalePercent / 100f

    fun reset() = WallpaperGeometry(
        scalePercent = DEFAULT_SCALE_PERCENT,
        offsetX = 0,
        offsetY = 0,
        cornerRadius = DEFAULT_CORNER_RADIUS,
    )

    /** 主图在成品里的落点（成品像素坐标）。 */
    fun mainRect(canvasWidth: Int, canvasHeight: Int): RectF {
        val baseW = canvasWidth * 67 / 72
        val baseH = canvasHeight / 3
        val w = (baseW * scale).roundToInt().coerceAtLeast(1)
        val h = (baseH * scale).roundToInt().coerceAtLeast(1)
        val left = (canvasWidth - w) / 2f + offsetX
        val top = canvasHeight / 8f + offsetY
        return RectF(left, top, left + w, top + h)
    }

    companion object {
        const val DEFAULT_SCALE_PERCENT = 100
        const val DEFAULT_CORNER_RADIUS = 32
    }
}

/** 缩略合成：底图 + 主图（按几何参数摆）+ 压暗条。 */
internal fun composeThumb(
    main: Bitmap,
    base: Bitmap?,
    width: Int,
    height: Int,
    geo: WallpaperGeometry,
): Bitmap {
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val layer = base ?: main
    if (layer != null) {
        canvas.drawBitmap(
            layer,
            Rect(0, 0, layer.width, layer.height),
            Rect(0, 0, width, height),
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
        )
    } else {
        canvas.drawColor(Color.DKGRAY)
    }
    // 主图：按几何参数摆
    val canvasW = 1200
    val canvasH = (width.toFloat() / height * canvasW).roundToInt().coerceAtLeast(1)
    val rect = geo.mainRect(canvasW, canvasH)
    val sx = width.toFloat() / canvasW
    val sy = height.toFloat() / canvasH
    val dst = RectF(rect.left * sx, rect.top * sy, rect.right * sx, rect.bottom * sy)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    if (geo.cornerRadius > 0) {
        val clip = android.graphics.Path().apply {
            addRoundRect(dst, geo.cornerRadius * sx, geo.cornerRadius * sx, android.graphics.Path.Direction.CW)
        }
        canvas.clipPath(clip)
    }
    canvas.drawBitmap(main, null, dst, paint)
    return out
}
