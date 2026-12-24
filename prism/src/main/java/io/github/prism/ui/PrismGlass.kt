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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.glass.MochiBackdrop
import ui.feice.mochi.effect.glass.MochiGlassSurface
import ui.feice.mochi.effect.glass.mochiBackdropSource
import ui.feice.mochi.effect.glass.rememberMochiBackdrop
import ui.feice.mochi.theme.MochiGlass
import ui.feice.mochi.theme.MochiGlassStyle as MochiGlassStyleOf

/**
 * prism 的玻璃材质档位，对应 mochi-compose 的 `MochiGlassStyle`：
 * - [Regular]：标准玻璃（栏、按钮、面板）——8 pt 模糊 + 折射 + 边缘渗色 + 高光描边 + 柔和投影；
 * - [Thick]：厚实玻璃（菜单、警告框）——12 pt 模糊，更不透明；
 * - [Frosted]：毛玻璃——22 + 8 pt 模糊，无折射，一条细描边。
 *
 * 实际渲染由 mochi-compose 的液态玻璃引擎（[MochiGlassSurface] / `MochiGlassCapsule` / `GlassBody`）完成。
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
            mochiGlass(if (thick) PrismGlassStyle.Thick else PrismGlassStyle.Regular).fallbackColor(colors.dark)

        /** 档位对应的 mochi 材质；菜单、警告框这类大块玻璃按 mochi 的做法关掉自适应翻明暗。 */
        fun mochiGlass(style: PrismGlassStyle, tint: Color? = null, adaptive: Boolean = true): MochiGlass =
            when (style) {
                PrismGlassStyle.Regular -> MochiGlass(MochiGlassStyleOf.Regular, tint = tint, adaptive = adaptive)
                PrismGlassStyle.Thick -> MochiGlass(MochiGlassStyleOf.Thick, tint = tint, adaptive = adaptive)
                PrismGlassStyle.Frosted -> MochiGlass(MochiGlassStyleOf.Frosted, tint = tint, adaptive = adaptive)
            }
    }
}

/**
 * 文字按钮 / 控件的 iOS 玻璃胶囊。
 *
 * mochi-compose 的液态玻璃是 Composable 容器（[MochiGlassSurface] / `MochiGlassCapsule`），
 * 没有公开的玻璃 Modifier；这里保留修饰符签名兼容旧调用，按当前主题与图形档位给出 mochi 的
 * fallback 纯色玻璃（Regular / Thick 的 fallback，按 [tint] 合成、按 [alpha] 压暗）。
 * 需要真实液态玻璃的按钮请改用 `MochiButton(style = MochiButtonStyle.Glass)` 或 [PrismGlassSurface]。
 */
@Composable
fun Modifier.prismGlassCapsule(
    shape: Shape = CircleShape,
    tint: Color? = null,
    alpha: Float = 1f,
    style: PrismGlassStyle = PrismGlassStyle.Regular,
): Modifier {
    val colors = LocalPrismColors.current
    val glass = PrismGlassStyle.fallbackOf(colors, thick = style == PrismGlassStyle.Thick)
    val base = if (tint != null) tint.copy(alpha = tint.alpha.coerceAtMost(1f)).compositeOver(glass) else glass
    val fallback = if (alpha == 1f) base else base.copy(alpha = base.alpha * alpha)
    return this.clip(shape).background(fallback)
}

/**
 * 一块液态玻璃表面（悬浮条、卡片、面板）：委托 mochi 的 [MochiGlassSurface]，背后是
 * [LocalMochiBackdrop]（或 [LocalPrismBackdrop] 包装的 mochi 背景）。没有来源时退回 mochi 的 fallback 色。
 *
 * mochi 的玻璃轮廓只支持胶囊（圆角矩形 null）或超圆矩形（[cornerRadius]）；这里从 [shape] 提取圆角，
 * 形状接近圆形 / 胶囊时用胶囊，否则按圆角半径用超圆矩形。
 */
@Composable
fun PrismGlassSurface(
    shape: Shape,
    modifier: Modifier = Modifier,
    colors: PrismColors = LocalPrismColors.current,
    style: PrismGlassStyle = PrismGlassStyle.Regular,
    content: @Composable () -> Unit,
) {
    val material = remember(style) { PrismGlassStyle.mochiGlass(style, adaptive = false) }
    val corner = remember(shape) { shape.prismGlassCornerRadius() }
    val backdrop = LocalMochiBackdrop.current ?: LocalPrismBackdrop.current?.mochi
    MochiGlassSurface(
        modifier = modifier,
        material = material,
        backdrop = backdrop,
        cornerRadius = corner,
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/** 从 prism 传入的 [Shape] 推出 mochi 玻璃的圆角：圆形 / 胶囊返回 null（胶囊），其余取最小圆角。 */
private fun Shape.prismGlassCornerRadius(): Dp? {
    val outline = runCatching {
        createOutline(androidx.compose.ui.geometry.Size(100f, 100f), androidx.compose.ui.unit.LayoutDirection.Ltr, androidx.compose.ui.unit.Density(1f))
    }.getOrNull() ?: return null
    val rounded = outline as? androidx.compose.ui.graphics.Outline.Rounded ?: return null
    val r = rounded.roundRect
    val corners = listOf(
        r.topLeftCornerRadius.x,
        r.topRightCornerRadius.x,
        r.bottomLeftCornerRadius.x,
        r.bottomRightCornerRadius.x,
    )
    // 圆 / 胶囊：四角都圆到短边一半，交给 mochi 的 MochiCapsule。
    if (corners.all { it >= 49.5f }) return null
    // 单侧圆角（如朗读栏贴边）：取较大一侧，近似成超圆矩形。
    val radius = corners.maxOrNull() ?: 0f
    if (radius <= 0f) return 0.dp
    return radius.dp
}

/**
 * A page with the floating glass [dock] over it. 页面内容录进 mochi 的背景来源（[rememberMochiBackdrop] +
 * `Modifier.mochiBackdropSource`），底栏用 mochi 的 Regular 液态玻璃画在它上面。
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
    val mochiBackdrop = backdrop.mochi
    Box(modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().prismBackdropSource(backdrop)) {
            content()
        }
        CompositionLocalProvider(
            LocalPrismBackdrop provides backdrop,
            LocalMochiBackdrop provides mochiBackdrop,
        ) {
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
 * 给页面里的玻璃控件提供背景来源：`content` 整体录进 mochi 的背景来源并把同一个来源 provide 给
 * [LocalMochiBackdrop] 与 [LocalPrismBackdrop]。注意 `content` 里的玻璃会把自己也录进来源（自取样），
 * 所以真正悬在内容上面的玻璃应像 [PrismGlassDockHost] 那样放在来源之外。
 */
@Composable
fun PrismBackdropHost(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val backdrop = rememberPrismBackdrop()
    val mochiBackdrop = backdrop.mochi
    Box(modifier.fillMaxSize()) {
        CompositionLocalProvider(
            LocalPrismBackdrop provides backdrop,
            LocalMochiBackdrop provides mochiBackdrop,
        ) {
            Box(Modifier.fillMaxSize().prismBackdropSource(backdrop)) {
                content()
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 背景来源（mochi 的 MochiBackdrop 包装）
// ---------------------------------------------------------------------------

/**
 * 玻璃取样的背景来源：包装 mochi-compose 的 [MochiBackdrop]（由 [rememberMochiBackdrop] 创建）。
 *
 * 用法（和 mochi 的 MochiBackdrop 一样）：
 * ```
 * val backdrop = rememberPrismBackdrop()
 * Box {
 *     PageContent(Modifier.prismBackdropSource(backdrop))
 *     CompositionLocalProvider(LocalPrismBackdrop provides backdrop) {
 *         GlassButton(...)   // 玻璃是来源的兄弟，画在它上面
 *     }
 * }
 * ```
 *
 * 没有来源时玻璃退回 mochi 的 fallback 纯色。
 */
@Stable
class PrismBackdrop internal constructor(
    internal val mochi: MochiBackdrop,
)

/**
 * 页面背景来源。[background] 应等于页面底色（默认取当前主题的页面色），会垫在录制的来源下面。
 */
@Composable
fun rememberPrismBackdrop(background: Color? = null): PrismBackdrop {
    val colors = LocalPrismColors.current
    val bg = background ?: PrismSurface.Page.colorOf(colors)
    val mochi = rememberMochiBackdrop(bg)
    return remember(mochi) { PrismBackdrop(mochi) }
}

/** 玻璃背后的内容来源；没有提供时玻璃退回 mochi 的 fallback 纯色。 */
val LocalPrismBackdrop: androidx.compose.runtime.ProvidableCompositionLocal<PrismBackdrop?> =
    androidx.compose.runtime.staticCompositionLocalOf { null }

/** 把这块内容录进 [backdrop] 的图层，供玻璃取样；玻璃必须画在它外面（兄弟节点）。 */
fun Modifier.prismBackdropSource(backdrop: PrismBackdrop): Modifier =
    this.mochiBackdropSource(backdrop.mochi)
