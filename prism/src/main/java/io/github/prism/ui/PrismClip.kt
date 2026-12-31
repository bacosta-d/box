package io.github.prism.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.clipPath

/**
 * Clips drawing to [shape] without constraining hit testing.
 *
 * `Modifier.clip(shape)`（以及 `graphicsLayer(clip = true)`）会把形状写进 layer，
 * 命中测试时用 `ShapeContainingUtil.isInOutline` 判断落点是否在形状内。对
 * [Outline.Generic]（`squircle` 这类连续圆角 G2 路径）它用 `Path.op(点周围 ±0.005 的小矩形,
 * 形状路径, INTERSECT)`，而 Skia 的 path ops 在 8192 px 之外会失败（返回空路径）。
 * 所以一个包住长列表的 `PrismListGroup` 里，内容坐标超过 8192 px 的行整段都点不到。
 *
 * 这里改成只在绘制阶段用 `clipPath` 裁剪：外观与圆角完全一样，但不会影响指针命中，
 * 列表再长也能点。解析形状（矩形 / 圆角矩形）仍可走普通裁剪。
 */
fun Modifier.prismClip(shape: Shape): Modifier = drawWithCache {
    val path = when (val outline = shape.createOutline(size, layoutDirection, this)) {
        is Outline.Generic -> outline.path
        is Outline.Rounded -> Path().apply { addRoundRect(outline.roundRect) }
        is Outline.Rectangle -> Path().apply { addRect(outline.rect) }
    }
    onDrawWithContent {
        clipPath(path, ClipOp.Intersect) { this@onDrawWithContent.drawContent() }
    }
}