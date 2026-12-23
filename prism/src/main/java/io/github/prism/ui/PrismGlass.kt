package io.github.prism.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * prism 的玻璃材质档位，对应 mochi-compose 的 `MochiGlassStyle`：
 * - [Regular]：标准玻璃（栏、按钮、面板）——8 pt 模糊 + 折射 + 边缘渗色 + 高光描边 + 柔和投影；
 * - [Thick]：厚实玻璃（菜单、警告框）——16 pt 模糊，更不透明；
 * - [Frosted]：毛玻璃——22 + 8 pt 模糊，无折射，一条细描边。
 *
 * 实际渲染由 [PrismLiquidGlassBox]（mochi 的 LiquidRecipe + AGSL 着色器 + 13 点金字塔模糊）完成。
 * Android 13 以下没有 RuntimeShader，或没有背景来源时，退回 mochi 的 fallback 纯色。
 */
enum class PrismGlassStyle {
    Regular,
    Thick,
    Frosted;

    companion object {
        /** 标准玻璃的模糊参考值（8 pt）。 */
        const val blur = 8f

        /** 选中指示块（玻璃栏）：浅色黑 10%、深色黑 30%（mochi 自适应指示色）。 */
        fun indicatorOf(colors: PrismColors): Color =
            if (colors.dark) Color.Black.copy(alpha = 0.30f) else Color.Black.copy(alpha = 0.10f)

        /** 不支持着色器时（Android 12 及以下）的玻璃面：mochi fallback 色。 */
        fun tintOf(colors: PrismColors): Color = fallbackOf(colors)

        /** mochi 的 fallback：Regular 深色 #E62C2C2E / 浅色 #EBF5F5F7，Thick 再浓一档。 */
        fun fallbackOf(colors: PrismColors, thick: Boolean = false): Color =
            if (colors.dark) {
                Color(if (thick) 0xF02C2C2E else 0xE62C2C2E)
            } else {
                Color(if (thick) 0xF2F5F5F7 else 0xEBF5F5F7)
            }
    }
}

/**
 * 文字按钮 / 控件的 iOS 玻璃胶囊：mochi 的 Regular 液态玻璃（8 pt 背景模糊、超圆轮廓、面色矩阵、
 * 边缘高光与投影），按 [tint] 做 mochi 的 vibrantColorMatrix 染色（只取色调，不改明暗）。
 *
 * 玻璃的取样来源是 [LocalPrismBackdrop]：没有来源（例如 Dialog 里、或宿主没提供）时退回
 * mochi 的 fallback 纯色玻璃。纯图标按钮（[PrismBarButton]）不调用这个修饰符，只保留按压态。
 *
 * [alpha] 用于禁用态压暗。
 */
@Composable
fun Modifier.prismGlassCapsule(
    shape: Shape = CircleShape,
    tint: Color? = null,
    alpha: Float = 1f,
    style: PrismGlassStyle = PrismGlassStyle.Regular,
): Modifier {
    val colors = LocalPrismColors.current
    // 正文按钮不能用含自己的页面当背景（会自己模糊自己），和 mochi 一样用页面底色作纯色画布，
    // 仍然走完整的液态玻璃配方（面色矩阵、折射、高光描边、投影）。
    val backdrop = rememberPrismSolidBackdrop { colors.surface }
    val glass = PrismGlassStyle.fallbackOf(colors, thick = style == PrismGlassStyle.Thick)
    val base = if (tint != null) tint.copy(alpha = tint.alpha.coerceAtMost(1f)).compositeOver(glass) else glass
    val fallback = if (alpha == 1f) base else base.copy(alpha = base.alpha * alpha)
    if (!prismLiquidGlassSupported) {
        return this
            .clip(shape)
            .background(fallback)
    }
    val state = remember { PrismLiquidGlassState() }
    val themeDark = if (colors.dark) 1f else 0f
    return this.prismLiquidGlass(
        state = state,
        style = style,
        darkAmount = { themeDark },
        tint = { tint },
        alpha = { alpha },
        shape = shape,
        source = backdrop,
        fallback = { fallback },
    )
}

/**
 * 一块液态玻璃表面（悬浮条、卡片、面板）：mochi 的 Regular 玻璃，背后是 [LocalPrismBackdrop]
 * 提供的页面图层。没有来源时退回 mochi 的 fallback 色。
 */
@Composable
fun PrismGlassSurface(
    shape: Shape,
    modifier: Modifier = Modifier,
    colors: PrismColors = LocalPrismColors.current,
    style: PrismGlassStyle = PrismGlassStyle.Regular,
    content: @Composable () -> Unit,
) {
    PrismLiquidGlassBox(
        modifier = modifier,
        style = style,
        shape = shape,
        backdrop = LocalPrismBackdrop.current,
    ) {
        content()
    }
}

/**
 * A page with the floating glass [dock] over it. 页面内容录进 [backdrop] 图层作为玻璃取样来源，
 * 底栏用 mochi 的 Regular 液态玻璃（8 pt 模糊 + 折射 + 渗色 + 高光描边 + 投影）画在它上面。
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
    val backdrop = rememberPrismBackdrop()
    Box(modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().prismBackdropSource(backdrop)) {
            content()
        }
        CompositionLocalProvider(LocalPrismBackdrop provides backdrop) {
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
}

/**
 * 给页面里的玻璃控件提供背景来源：`content` 整体录进图层并把同一个来源 provide 给
 * [LocalPrismBackdrop]。注意 `content` 里的玻璃会把自己也录进来源（自取样），
 * 所以真正悬在内容上面的玻璃应像 [PrismGlassDockHost] 那样放在来源之外。
 */
@Composable
fun PrismBackdropHost(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val backdrop = rememberPrismBackdrop()
    Box(modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalPrismBackdrop provides backdrop) {
            Box(Modifier.fillMaxSize().prismBackdropSource(backdrop)) {
                content()
            }
        }
    }
}
