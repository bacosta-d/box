package io.github.prism.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.unit.dp

/**
 * prism's glass parameters. Visual styling follows mochi-compose's iOS 26
 * `MochiGlassStyle.Regular` fallback look — a tinted translucent capsule with a rim
 * highlight and soft shadow — but without any backdrop blur: the dock draws a clean
 * solid-ish glass surface over whatever scrolls behind it.
 */
object PrismGlassStyle {
    /** 标准玻璃的模糊参考值（8 pt）；Dock 已关闭背景模糊，保留常量供其它玻璃材质引用。 */
    const val blur = 8f

    /** 选中指示块（玻璃栏）：浅色黑 10%、深色黑 30%（mochi 自适应指示色）。 */
    fun indicatorOf(colors: PrismColors): Color =
        if (colors.dark) Color.Black.copy(alpha = 0.30f) else Color.Black.copy(alpha = 0.10f)

    /** 不支持背景采样的玻璃面（朗读条等）沿用的 mochi fallback 色（无模糊时的玻璃观感）。 */
    fun tintOf(colors: PrismColors): Color = fallbackOf(colors)

    /** mochi 的 fallback：Regular 深色 #E62C2C2E / 浅色 #EBF5F5F7，Thick 再浓一档。 */
    fun fallbackOf(colors: PrismColors, thick: Boolean = false): Color =
        if (colors.dark) {
            Color(if (thick) 0xF02C2C2E else 0xE62C2C2E)
        } else {
            Color(if (thick) 0xF2F5F5F7 else 0xEBF5F5F7)
        }
}

/**
 * iOS 玻璃胶囊外观（无背景模糊时的清晰近似）：中等通透的 mochi 底色 +
 * **双层锐利胶囊轮廓**（外圈发丝线勾勒边界 + 内圈亮高光），叠在彩色卡片上能透出底图，
 * 但轮廓始终清楚，不会糊成一片。
 *
 * [tint] 只取色调做低透明度染色，**不改变明暗**：浅色模式始终是浅色玻璃、深色模式
 * 始终是深色玻璃，不会把按钮染反。文字一律用 [PrismColors.onSurface] 保证对比度。
 * [alpha] 用于禁用态压暗。
 */
@Composable
fun Modifier.prismGlassCapsule(
    shape: Shape = CircleShape,
    tint: Color? = null,
    alpha: Float = 1f,
): Modifier {
    val colors = LocalPrismColors.current
    val glass = PrismGlassStyle.fallbackOf(colors).copy(alpha = if (colors.dark) 0.52f else 0.56f)
    val base = if (tint != null) {
        val tintAlpha = if (colors.dark) 0.18f else 0.14f
        tint.copy(alpha = tintAlpha).compositeOver(glass)
    } else {
        glass
    }
    val sheen = Color.White.copy(alpha = if (colors.dark) 0.12f else 0.34f)
    // 浅色底上白色描边会消失，需要一圈暗发丝线把胶囊边界勾出来；深色底反过来用亮边。
    val outerRim = if (colors.dark) Color.White.copy(alpha = 0.26f) else Color.Black.copy(alpha = 0.14f)
    val innerRim = Color.White.copy(alpha = if (colors.dark) 0.30f else 0.78f)
    return this
        .clip(shape)
        .background(if (alpha == 1f) base else base.copy(alpha = alpha))
        .background(Brush.verticalGradient(listOf(sheen, Color.Transparent)))
        .drawWithContent {
            drawContent()
            drawOutline(
                shape.createOutline(size, layoutDirection, this),
                outerRim,
                style = Stroke(width = 1.5.dp.toPx()),
            )
            if (shape == CircleShape) {
                val inset = 2.dp.toPx()
                val inner = Size(size.width - inset * 2, size.height - inset * 2)
                drawRoundRect(
                    color = innerRim,
                    topLeft = Offset(inset, inset),
                    size = inner,
                    cornerRadius = CornerRadius(inner.height / 2f),
                    style = Stroke(width = 1.dp.toPx()),
                )
            }
        }
}

/**
 * A glass surface without backdrop sampling: mochi's fallback tint plus a 1 dp rim.
 * Use it where the backdrop is not something the host can hand over as a layer (a
 * dialog), or on surfaces that should stay crisp and unblurred.
 */
@Composable
fun PrismGlassSurface(
    shape: Shape,
    modifier: Modifier = Modifier,
    colors: PrismColors = LocalPrismColors.current,
    content: @Composable () -> Unit,
) {
    val rimColor = Color.White.copy(alpha = if (colors.dark) 0.18f else 0.45f)
    Box(
        modifier
            .clip(shape)
            .background(PrismGlassStyle.tintOf(colors))
            .background(
                Brush.verticalGradient(
                    listOf(rimColor.copy(alpha = rimColor.alpha * 0.7f), Color.Transparent),
                ),
            ),
    ) {
        content()
    }
}

/**
 * A page with the floating glass [dock] over it. The dock uses the tinted glass fallback
 * surface (no backdrop blur — content scrolling behind it is not blurred), with the same
 * mochi iOS dock layout and indicator styling as the plain dock.
 */
@Composable
fun PrismGlassDockHost(
    items: List<PrismDockItem>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    /** 透镜位置（以「第几页」为单位）；用 lambda 传入，把读取分页偏移的重组限制在 Dock 自己。 */
    lensProgress: (() -> Float)? = null,
    /** 手指是否正拖在分页上，透传给 [PrismDock]。 */
    dragging: Boolean = false,
    content: @Composable () -> Unit,
) {
    Box(modifier.fillMaxSize()) {
        content()
        PrismDock(
            items = items,
            selected = selected,
            onSelect = onSelect,
            glass = true,
            transparent = false,
            lensProgress = lensProgress,
            dragging = dragging,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars),
        )
    }
}
