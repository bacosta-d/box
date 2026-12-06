package com.bacosta.d.box.wall

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color as C
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.BoxBackGlyph
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismType
import io.github.prism.ui.squircle
import kotlin.math.roundToInt

/**
 * 自定义底色页：色相 / 饱和度 / 明度三条滑杆，对齐原版的「自定义颜色」弹窗。
 *
 * 原版默认底色是 #EDEDED（isOnlyColor 默认 true 时整幅铺纯色），
 * 这里提供同样的 HSV 三滑杆与一组柔和预设色。
 */
@Composable
fun WallpaperColorPage(
    initialColor: Int,
    onBack: () -> Unit,
    onApply: (Int) -> Unit,
) {
    val startHsv = FloatArray(3).also { android.graphics.Color.colorToHSV(initialColor, it) }

    var hue by remember { mutableFloatStateOf(startHsv[0]) }
    var saturation by remember { mutableFloatStateOf(startHsv[1]) }
    var value by remember { mutableFloatStateOf(startHsv[2]) }

    fun currentArgb(): Int = android.graphics.Color.HSVToColor(
        floatArrayOf(hue, saturation.coerceIn(0f, 1f), value.coerceIn(0f, 1f)),
    )

    var preview by remember { mutableIntStateOf(currentArgb()) }
    fun refresh() { preview = currentArgb() }

    val composeColor = C(preview)

    PrismScaffold(
        title = "自定义底色",
        subtitle = "色相 · 饱和度 · 明度",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                // 给悬浮的「确定」按钮留出位置
                bottom = 88.dp,
            ),
        ) {
            item {
                // 大色块预览
                Box(
                    Modifier
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .fillMaxWidth()
                        .height(120.dp)
                        .clip(squircle(PrismCorners.md))
                        .background(composeColor),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "#%06X".format(preview and 0xFFFFFF),
                        style = PrismType.Headline,
                        color = if (value > 0.6f) C.Black else C.White,
                    )
                }
            }

            item {
                PrismSectionHeader(title = "色相", first = true)
                HsvSlider(
                    value = hue / 360f,
                    stops = hueStops(),
                    onChange = { hue = it * 360f; refresh() },
                )
                PrismSectionHeader(title = "饱和度")
                HsvSlider(
                    value = saturation,
                    stops = listOf(
                        C(android.graphics.Color.HSVToColor(floatArrayOf(hue, 0f, value))),
                        C(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, value))),
                    ),
                    onChange = { saturation = it; refresh() },
                )
                PrismSectionHeader(title = "明度")
                HsvSlider(
                    value = value,
                    stops = listOf(
                        C.Black,
                        C(android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, 1f))),
                    ),
                    onChange = { value = it; refresh() },
                )
            }

            item {
                PrismSectionHeader(title = "常用色")
                PrismListGroup {
                    presetRows().forEach { (label, argb) ->
                        PrismListRow(
                            title = label,
                            showDivider = true,
                            trailing = {
                                Box(
                                    Modifier
                                        .height(28.dp)
                                        .width(56.dp)
                                        .clip(squircle(PrismCorners.sm))
                                        .background(C(argb)),
                                )
                            },
                            onClick = {
                                val hsv = FloatArray(3)
                                android.graphics.Color.colorToHSV(argb, hsv)
                                hue = hsv[0]; saturation = hsv[1]; value = hsv[2]
                                refresh()
                            },
                        )
                    }
                }
            }

        }

        // 「确定」悬浮在底部：内容再长也一直可点。
        // 底部一段由页面底色渐隐的上滑遮罩，列表内容从按钮下方淡出，
        // 不会硬生生穿出来（prism 的「栏下渐变遮罩」做法）。
        val pageColor = io.github.prism.ui.PrismSurface.Page.colorOf(LocalPrismColors.current)
        Box(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(96.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            listOf(
                                pageColor.copy(alpha = 0f),
                                pageColor.copy(alpha = 0.85f),
                                pageColor,
                            ),
                        ),
                    ),
            )
            PrismButton(
                text = "确定",
                onClick = { onApply(preview) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** 原版默认 + 一组柔和的常用底色。 */
private fun presetRows(): List<Pair<String, Int>> = listOf(
    "原版默认 #EDEDED" to 0xFFEDEDED.toInt(),
    "纯白" to 0xFFFFFFFF.toInt(),
    "暖灰" to 0xFFE8E2DC.toInt(),
    "雾蓝" to 0xFFDCE6EE.toInt(),
    "粉橘" to 0xFFDDA79A.toInt(),
    "米杏" to 0xFFF2E0C9.toInt(),
    "浅豆绿" to 0xFFD9E3D2.toInt(),
)

/** 色相条的 7 个停靠色。 */
private fun hueStops(): List<C> = listOf(0f, 1f / 6, 2f / 6, 0.5f, 4f / 6, 5f / 6, 1f).map { t ->
    C(android.graphics.Color.HSVToColor(floatArrayOf(t * 360f, 1f, 1f)))
}

/**
 * 单条 HSV 滑杆：渐变轨道 + 白圈指示，点选与拖动都可。
 */
@Composable
private fun HsvSlider(
    value: Float,
    stops: List<C>,
    onChange: (Float) -> Unit,
) {
    var widthPx by remember { mutableStateOf(1f) }
    Box(
        Modifier
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .fillMaxWidth()
            .height(40.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    onChange((offset.x / size.width).coerceIn(0f, 1f))
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    onChange((change.position.x / size.width).coerceIn(0f, 1f))
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        // 轨道
        Box(
            Modifier
                .fillMaxWidth()
                .height(28.dp)
                .clip(squircle(PrismCorners.full))
                .background(Brush.horizontalGradient(stops)),
        )
        // 指示圈：骑在轨道上
        val frac = value.coerceIn(0f, 1f)
        Canvas(Modifier.fillMaxWidth().height(28.dp)) {
            widthPx = size.width
            drawCircle(
                color = C.White,
                radius = 11.dp.toPx(),
                center = androidx.compose.ui.geometry.Offset(frac * size.width, size.height / 2),
                style = androidx.compose.ui.graphics.drawscope.Fill,
            )
            drawCircle(
                color = C.Black.copy(alpha = 0.25f),
                radius = 11.dp.toPx(),
                center = androidx.compose.ui.geometry.Offset(frac * size.width, size.height / 2),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()),
            )
        }
    }
}
