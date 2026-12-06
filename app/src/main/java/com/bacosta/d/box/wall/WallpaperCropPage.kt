package com.bacosta.d.box.wall

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismTonalButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import kotlin.math.roundToInt

/**
 * 取色页：拖动预览选择主图的裁切焦点，微调卡片参数。
 *
 * 拖动 = 移动取色焦点（原图哪一部分显示在卡片里）；
 * 双击 = 焦点回正中。卡片宽高、圆角在主页调，这里也可微调。
 */
@Composable
fun WallpaperCropPage(
    source: Bitmap,
    canvasWidth: Int,
    canvasHeight: Int,
    initial: WallpaperGeometry,
    onBack: () -> Unit,
    onApply: (WallpaperGeometry) -> Unit,
) {
    val density = LocalDensity.current
    val context = LocalContext.current
    var geo by remember { mutableStateOf(initial) }

    // 预览：宽 360 的缩略成品
    val thumbW = 360
    val thumbH = (thumbW.toFloat() * canvasHeight / canvasWidth).roundToInt().coerceAtLeast(1)
    val blurScale = thumbW.toFloat() / canvasWidth

    val composed = remember(source, geo, thumbW, thumbH) {
        WallpaperRender.compose(
            context = context,
            canvasWidth = thumbW,
            canvasHeight = thumbH,
            main = source,
            base = null,
            geometry = geo,
            options = WallpaperRender.Options(
                shadowAlphaPercent = 100,
                statusShadeAlphaPercent = 0,
            ),
            blurScale = blurScale,
        )
    }

    PrismScaffold(
        title = "取色与微调",
        subtitle = "拖动移动焦点 · 双击回正中",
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
                // 预览按壁纸比例，高度封顶 45% 屏高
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
                        bitmap = composed.bitmap.asImageBitmap(),
                        contentDescription = "取色预览",
                        modifier = Modifier
                            .width(boxW)
                            .fillMaxHeight()
                            .pointerInput(geo) {
                                detectTapGestures(
                                    onDoubleTap = { geo = geo.copy(focusX = 0.5f, focusY = 0.5f) },
                                )
                            }
                            .pointerInput(geo) {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    // 拖动 → 焦点反向移动（图往左拖 = 看右边的内容）
                                    val dx = dragAmount.x / size.width
                                    val dy = dragAmount.y / size.height
                                    geo = geo.copy(
                                        focusX = (geo.focusX - dx * 2f).coerceIn(0f, 1f),
                                        focusY = (geo.focusY - dy * 2f).coerceIn(0f, 1f),
                                    )
                                }
                            },
                        contentScale = ContentScale.FillBounds,
                    )
                    // 主图卡片边框
                    Canvas(Modifier.fillMaxSize()) {
                        val rect = geo.mainRect(canvasWidth, canvasHeight)
                        val sx = size.width / canvasWidth
                        val sy = size.height / canvasHeight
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
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PrismTonalButton(
                        text = "重置焦点",
                        onClick = { geo = geo.copy(focusX = 0.5f, focusY = 0.5f) },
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
                PrismSectionHeader(title = "焦点")
                PrismListGroup {
                    WallpaperUi.NumberRow(
                        title = "水平焦点",
                        value = (geo.focusX * 100).roundToInt(),
                        suffix = "%",
                        step = 5,
                        minValue = 0,
                        maxValue = 100,
                        showDivider = true,
                        onChange = { geo = geo.copy(focusX = it / 100f) },
                    )
                    WallpaperUi.NumberRow(
                        title = "垂直焦点",
                        value = (geo.focusY * 100).roundToInt(),
                        suffix = "%",
                        step = 5,
                        minValue = 0,
                        maxValue = 100,
                        onChange = { geo = geo.copy(focusY = it / 100f) },
                    )
                }
            }

            item {
                PrismSectionHeader(title = "卡片")
                PrismListGroup {
                    WallpaperUi.NumberRow(
                        title = "顶部间距",
                        value = geo.topGap,
                        suffix = "px",
                        step = 16,
                        minValue = 0,
                        maxValue = canvasHeight,
                        showDivider = true,
                        onChange = { geo = geo.copy(topGap = it) },
                    )
                    WallpaperUi.NumberRow(
                        title = "主图宽",
                        value = geo.mainWidth,
                        suffix = "px",
                        step = 24,
                        minValue = 0,
                        maxValue = canvasWidth,
                        showDivider = true,
                        onChange = { geo = geo.copy(mainWidth = it) },
                    )
                    WallpaperUi.NumberRow(
                        title = "主图高",
                        value = geo.mainHeight,
                        suffix = "px",
                        step = 24,
                        minValue = 0,
                        maxValue = canvasHeight,
                        showDivider = true,
                        onChange = { geo = geo.copy(mainHeight = it) },
                    )
                    WallpaperUi.NumberRow(
                        title = "圆角",
                        value = geo.cornerRadius,
                        suffix = "px",
                        step = 6,
                        minValue = 0,
                        maxValue = 200,
                        onChange = { geo = geo.copy(cornerRadius = it) },
                    )
                }
            }

            item {
                PrismSectionHeader(title = "其他")
                PrismListGroup {
                    PrismListRow(
                        title = "全部重置",
                        subtitle = "回到默认构图",
                        onClick = { geo = WallpaperGeometry.DEFAULT },
                    )
                }
            }
        }
    }
}
