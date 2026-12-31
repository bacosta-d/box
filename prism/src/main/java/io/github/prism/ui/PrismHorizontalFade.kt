package io.github.prism.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import ui.feice.mochi.effect.mask.MochiFadeAmount
import ui.feice.mochi.effect.mask.MochiFadeEdge
import ui.feice.mochi.effect.mask.MochiFadeEdges
import ui.feice.mochi.effect.mask.mochiFadeMask

/**
 * 卡片里的横向轮播：把 [content] 的左右两边按 mochi 的渐变遮罩（`mochiFadeMask`）渐隐成透明。
 *
 * 是**透明度渐隐**，不是盖一层和卡片同色的渐变：所以放在任何卡片底色（纯色、图片、毛玻璃）上都对，
 * 卡片圆角也不受影响；曲线也走 mochi 的 S 形色标，没有线性渐变那条看得见的「起点线」。
 *
 * 深浅跟着 [canScrollLeft] / [canScrollRight] 走（绘制阶段读，每帧变也不触发重组）：
 * 还能往那边滚就遮满，滚到头那一边就是实的，不会一直灰着一条边。
 *
 * 遮罩长度默认 [PrismMetrics.horizontalFadeExtent]：左右各 [extent]，滚到两端时
 * 首尾格子正好落在透明区里，不会贴着卡片圆角被切掉。
 */
@Composable
fun PrismHorizontalFade(
    canScrollLeft: Boolean,
    canScrollRight: Boolean,
    modifier: Modifier = Modifier,
    extent: Dp = PrismMetrics.horizontalFadeExtent,
    content: @Composable () -> Unit,
) {
    // 每次重组只记下两个方向要不要遮；真正的取值在绘制阶段读，不过重建画刷。
    val amount = remember {
        HorizontalFadeAmount().apply {
            left = if (canScrollLeft) 1f else 0f
            right = if (canScrollRight) 1f else 0f
        }
    }
    amount.left = if (canScrollLeft) 1f else 0f
    amount.right = if (canScrollRight) 1f else 0f
    Box(modifier.mochiFadeMask(edges = MochiFadeEdges.horizontal(extent), amount = amount)) {
        content()
    }
}

/** 左右两边的遮罩强度：0 = 照样显示，1 = 完全渐隐到透明。 */
private class HorizontalFadeAmount : MochiFadeAmount {
    var left = 0f
    var right = 0f

    override fun amount(edge: MochiFadeEdge): Float = when (edge) {
        MochiFadeEdge.Start -> left
        MochiFadeEdge.End -> right
        MochiFadeEdge.Top, MochiFadeEdge.Bottom -> 0f
    }
}
