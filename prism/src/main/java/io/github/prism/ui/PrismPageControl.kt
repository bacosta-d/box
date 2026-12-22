package io.github.prism.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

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
 * 页面指示器（iOS 的 UIPageControl，mochi 的 MochiPageControl）：
 * - 当前页的点拉长成胶囊，翻页时长度在相邻两点之间连续转移（跟着 [position] 走，不跳）；
 * - 点左半边 / 右半边 = 上一页 / 下一页；
 * - 按住后左右拖动快速翻页（底衬出现、整条轻微放大），每换一页轻震一下；
 * - 页数超过 [maxVisible] 时只露出一段，两端的点缩小。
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
    PageControlImpl(
        pageCount = pageCount,
        position = position,
        onTapSelect = onPageSelect,
        onScrubSelect = onPageSelect,
        modifier = modifier,
        maxVisible = maxVisible,
        colors = colors,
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
    val scope = rememberCoroutineScope()
    val scrollJob = remember { arrayOfNulls<Job>(1) }
    PageControlImpl(
        pageCount = state.pageCount,
        position = { state.currentPage + state.currentPageOffsetFraction },
        onTapSelect = { page ->
            scrollJob[0]?.cancel()
            scrollJob[0] = scope.launch { state.animateScrollToPage(page) }
        },
        onScrubSelect = { page ->
            scrollJob[0]?.cancel()
            scrollJob[0] = scope.launch { state.scrollToPage(page) }
        },
        modifier = modifier,
        maxVisible = maxVisible,
        colors = colors,
    )
}

@Composable
private fun PageControlImpl(
    pageCount: Int,
    position: () -> Float,
    onTapSelect: (Int) -> Unit,
    onScrubSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    maxVisible: Int = PrismPageControlDefaults.MaxVisible,
    colors: PrismPageControlColors = PrismPageControlDefaults.colors(),
) {
    if (pageCount <= 0) return
    val safeMaxVisible = maxVisible.coerceAtLeast(1)
    val haptics = rememberPrismHaptics()
    val currentHaptics by rememberUpdatedState(haptics)
    val tapSelect by rememberUpdatedState(onTapSelect)
    val scrubSelect by rememberUpdatedState(onScrubSelect)
    val scrub = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val selectedPage by remember(position, pageCount) {
        derivedStateOf { position().takeUnless(Float::isNaN)?.roundToInt()?.coerceIn(0, pageCount - 1) ?: 0 }
    }
    val visible = minOf(pageCount, safeMaxVisible)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val width = PrismPageControlDefaults.Pitch * visible + 16.dp
    Canvas(
        modifier
            .width(width)
            .height(PrismPageControlDefaults.Height)
            .semantics { contentDescription = "第 ${selectedPage + 1} 页，共 $pageCount 页" }
            .graphicsLayer {
                val s = 1f + 0.08f * scrub.value
                scaleX = s
                scaleY = s
            }
            .pointerInput(pageCount, safeMaxVisible, rtl) {
                val pitch = PrismPageControlDefaults.Pitch.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    // 按住 300ms 不动进入拖动选页；先松手就是点按。
                    var up: Boolean? = null
                    withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis.coerceAtMost(300L)) {
                        while (up == null) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                            if (c == null || !c.pressed) {
                                up = true
                            } else if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                up = false
                            }
                        }
                    }
                    if (up == true) {
                        val cur = position().takeUnless(Float::isNaN)?.roundToInt()?.coerceIn(0, pageCount - 1) ?: 0
                        val forward = if (rtl) down.position.x < size.width / 2f else down.position.x >= size.width / 2f
                        val next = if (forward) cur + 1 else cur - 1
                        if (next in 0 until pageCount) {
                            currentHaptics.tick()
                            tapSelect(next)
                        }
                        return@awaitEachGesture
                    }
                    if (up == false) return@awaitEachGesture
                    scope.launch { scrub.animateTo(1f, PrismMotionTokens.PressDown) }
                    var last = position().takeUnless(Float::isNaN)?.roundToInt()?.coerceIn(0, pageCount - 1) ?: 0
                    try {
                        while (true) {
                            val e = awaitPointerEvent()
                            val c = e.changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) break
                            c.consume()
                            val dx = if (rtl) size.width / 2f - c.position.x else c.position.x - size.width / 2f
                            val curPos = position().takeUnless(Float::isNaN) ?: 0f
                            val i = PageControlGeometry.indexAt(dx, curPos, pageCount, safeMaxVisible, pitch)
                            if (i != last) {
                                last = i
                                currentHaptics.tick()
                                scrubSelect(i)
                            }
                        }
                    } finally {
                        scope.launch { scrub.animateTo(0f, PrismMotionTokens.Settle) }
                    }
                }
            },
    ) {
        val rawPos = position().takeUnless(Float::isNaN) ?: 0f
        val pos = rawPos.coerceIn(0f, (pageCount - 1).coerceAtLeast(0).toFloat())
        val dot = PrismPageControlDefaults.DotSize.toPx()
        val active = PrismPageControlDefaults.ActiveWidth.toPx()
        val pitch = PrismPageControlDefaults.Pitch.toPx()
        val sc = scrub.value
        if (sc > 0f) {
            drawRoundRect(
                color = colors.track,
                topLeft = Offset.Zero,
                size = Size(size.width, size.height),
                cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                alpha = sc.coerceIn(0f, 1f),
            )
        }
        val start = PageControlGeometry.windowStart(pos, pageCount, safeMaxVisible)
        val cx = size.width / 2f
        val cy = size.height / 2f
        val first = (start - 1f).toInt().coerceAtLeast(0)
        val last = (start + visible + 1f).toInt().coerceAtMost(pageCount - 1)
        val isRtl = layoutDirection == LayoutDirection.Rtl
        for (i in first..last) {
            val s = PageControlGeometry.dotScale(i, pos, pageCount, safeMaxVisible)
            if (s <= 0f) continue
            val w = PageControlGeometry.dotWidth(i, pos, dot, active) * s
            val h = dot * s
            val dx = (i - start - (visible - 1) / 2f) * pitch
            val x = if (isRtl) cx - dx else cx + dx
            val t = (1f - abs(i - pos)).coerceIn(0f, 1f)
            val color = lerpColor(colors.inactive, colors.active, t)
            if (abs(w - h) < 0.25f) {
                drawCircle(color, radius = h / 2f, center = Offset(x, cy))
            } else {
                val r = h / 2f
                drawRoundRect(
                    color = color,
                    topLeft = Offset(x - w / 2f, cy - r),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(r, r),
                )
            }
        }
    }
}

/** mochi 的 PageControlGeometry：宽度连续转移、窗口滑动、边缘点缩小、拖动换算页码。 */
private object PageControlGeometry {
    fun dotWidth(i: Int, position: Float, dot: Float, activeWidth: Float): Float {
        val t = (1f - abs(i - position)).coerceIn(0f, 1f)
        return dot + (activeWidth - dot) * t
    }

    fun windowStart(position: Float, count: Int, maxVisible: Int): Float {
        if (count <= maxVisible) return 0f
        return (position - (maxVisible - 1) / 2f).coerceIn(0f, (count - maxVisible).toFloat())
    }

    fun dotScale(i: Int, position: Float, count: Int, maxVisible: Int): Float {
        if (count <= maxVisible) return 1f
        val start = windowStart(position, count, maxVisible)
        val rel = i - start
        val edge = minOf(rel, (maxVisible - 1) - rel)
        val atRealEnd = (i == 0 && rel <= 0.5f) || (i == count - 1 && (maxVisible - 1) - rel <= 0.5f)
        return when {
            edge >= 1f -> 1f
            edge >= 0f -> if (atRealEnd) 1f else EdgeScale + (1f - EdgeScale) * edge
            edge > -1f -> EdgeScale * (1f + edge)
            else -> 0f
        }
    }

    fun indexAt(xFromCenter: Float, position: Float, count: Int, maxVisible: Int, pitch: Float): Int {
        if (count <= 0 || pitch <= 0f) return 0
        val visible = minOf(count, maxVisible)
        val start = windowStart(position, count, maxVisible)
        val rel = xFromCenter / pitch + (visible - 1) / 2f
        return floor(start + rel + 0.5f).toInt().coerceIn(0, count - 1)
    }

    const val EdgeScale = 0.55f
}
