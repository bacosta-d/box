package io.github.prism.ui

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.MochiPageControl
import ui.feice.mochi.basic.MochiPageControlColors

/** 页面指示器的颜色。 */
@Immutable
data class PrismPageControlColors(
    val active: Color,
    val inactive: Color,
    /** 按住拖动时出现的底衬。 */
    val track: Color,
)

/** 页面指示器的默认值，对齐 mochi 的 MochiPageControlDefaults。 */
object PrismPageControlDefaults {
    /** 点的直径。 */
    val DotSize: Dp = 8.dp

    /** 当前页拉长后的宽度。 */
    val ActiveWidth: Dp = 20.dp

    /** 相邻两点中心的距离。 */
    val Pitch: Dp = 18.dp

    /** 整条的高度（也是按住拖动的热区高度）。 */
    val Height: Dp = 28.dp

    /** 最多露出几个点。 */
    const val MaxVisible: Int = 7

    @Composable
    fun colors(
        active: Color = LocalPrismColors.current.onSurface,
        inactive: Color = LocalPrismColors.current.onSurface.copy(alpha = 0.25f),
        track: Color = LocalPrismColors.current.onSurface.copy(alpha = 0.08f),
    ): PrismPageControlColors = remember(active, inactive, track) {
        PrismPageControlColors(active, inactive, track)
    }
}

/**
 * 页面指示器（iOS 的 UIPageControl）：委托 mochi-compose 的 [MochiPageControl]——
 * 当前页的点拉长成胶囊、翻页时长度在相邻两点之间连续转移；点按左右半区翻页；
 * 按住后左右拖动快速翻页；页数超过 [maxVisible] 时只露出一段、两端的点缩小。
 *
 * @param position 带小数的当前页（比如 PagerState 的 currentPage + currentPageOffsetFraction）
 */
@Composable
fun PrismPageControl(
    pageCount: Int,
    position: () -> Float,
    onPageSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    maxVisible: Int = PrismPageControlDefaults.MaxVisible,
    colors: PrismPageControlColors = PrismPageControlDefaults.colors(),
) {
    MochiPageControl(
        pageCount = pageCount,
        position = position,
        onPageSelect = onPageSelect,
        modifier = modifier,
        maxVisible = maxVisible,
        colors = colors.toMochi(),
    )
}

/** 直接接 [PagerState]：点按 / 拖动选页时让 pager 翻过去（点按用动画，拖动时直接跳）。 */
@Composable
fun PrismPageControl(
    state: PagerState,
    modifier: Modifier = Modifier,
    maxVisible: Int = PrismPageControlDefaults.MaxVisible,
    colors: PrismPageControlColors = PrismPageControlDefaults.colors(),
) {
    MochiPageControl(
        state = state,
        modifier = modifier,
        maxVisible = maxVisible,
        colors = colors.toMochi(),
    )
}

private fun PrismPageControlColors.toMochi(): MochiPageControlColors =
    MochiPageControlColors(active = active, inactive = inactive, track = track)
