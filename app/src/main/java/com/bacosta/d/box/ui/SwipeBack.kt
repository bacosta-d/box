package com.bacosta.d.box.ui

import androidx.activity.OnBackPressedDispatcher
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * iOS 风格右滑返回（从左向右滑）。
 *
 * 从屏幕左缘 28dp 内起手、水平向右拖动时，当前页面整体跟手向右移出（露出
 * 下层页面），滑过 62% 屏宽的 50% 或快速向右甩出即返回，否则弹簧回弹。
 * 左缘起手是为了不和根页横向分页（左右滑动切 tab）以及页面内的横滑控件
 * 抢手势；页面内部的 BackHandler 会按后进先出优先处理，没有返回回调时不接管。
 */
@Stable
class SwipeBackState internal constructor() {
    internal val offsetX = Animatable(0f)

    /** 当前是否由手势占用了屏幕（父层据此绘制底层页面状态）。 */
    var active by mutableStateOf(false)
        internal set

    /** 拖动进度 0..1（由容器每帧同步，父层可拿它绘制底层页面视差 / 压暗）。 */
    var progress by mutableFloatStateOf(0f)
        internal set

    internal var widthPx by mutableFloatStateOf(0f)
}

@Composable
fun rememberSwipeBackState(): SwipeBackState = remember { SwipeBackState() }

/**
 * 路由外壳：SwipeBackContainer 的便捷入口。页面拖出时下面显示路由层提供
 * 的 [underlay]，松手后当前页继续完成退出并触发返回。
 */
@Composable
fun SwipeBackContainer(
    dispatcher: OnBackPressedDispatcher?,
    state: SwipeBackState = rememberSwipeBackState(),
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    reduceMotion: Boolean = false,
    /** 滑过阈值、松手触发返回前调用（路由层据此跳过推入动画）。 */
    onSwipedBack: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val offsetX = state.offsetX
    val scope = rememberCoroutineScope()
    val edgePx = with(androidx.compose.ui.platform.LocalDensity.current) { 28.dp.toPx() }

    LaunchedEffect(state) {
        snapshotFlow { offsetX.value.coerceAtLeast(0f) }.collect { d ->
            // 用最近一次测量的宽度换算屏幕比例；拖动中由下方事件直接更新，
            // 松手后的完成 / 回弹动画也继续驱动底层页面的视差与压暗。
            val width = state.widthPx
            if (width > 0f) state.progress = (d / (width * 0.62f)).coerceIn(0f, 1f)
        }
    }

    Box(
        modifier
            .fillMaxSize()
            .pointerInput(dispatcher, enabled, reduceMotion, edgePx) {
                if (!enabled || dispatcher == null) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(
                        requireUnconsumed = false,
                        pass = PointerEventPass.Initial,
                    )
                    // 只从左缘起手：根页横向分页、页面内横滑控件都从中间起手，不冲突
                    if (down.position.x > edgePx || !dispatcher.hasEnabledCallbacks()) {
                        return@awaitEachGesture
                    }
                    state.widthPx = size.width.toFloat().coerceAtLeast(1f)
                    val pointerId = down.id
                    val slop = viewConfiguration.touchSlop
                    var dragging = false
                    var velocityX = 0f
                    var lastX = down.position.x
                    var lastTime = down.uptimeMillis
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                        val totalX = change.position.x - down.position.x
                        val totalY = change.position.y - down.position.y
                        if (!dragging) {
                            if (abs(totalX) > slop || abs(totalY) > slop) {
                                // 左缘起手后水平向右拖才是返回；竖向滚动 / 向左滑交回页面。
                                if (totalX > slop && abs(totalX) > abs(totalY)) {
                                    dragging = true
                                } else {
                                    break
                                }
                            }
                        }
                        if (dragging) {
                            state.active = true
                            val now = change.uptimeMillis
                            val dt = (now - lastTime).coerceAtLeast(1L)
                            velocityX = (change.position.x - lastX) / dt * 1000f
                            lastX = change.position.x
                            lastTime = now
                            change.consume()
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                offsetX.snapTo(totalX.coerceAtLeast(0f))
                            }
                        }
                        if (!change.pressed) break
                    }
                    if (dragging) {
                        val width = size.width.toFloat().coerceAtLeast(1f)
                        val distance = offsetX.value.coerceAtLeast(0f)
                        val progress = distance / (width * 0.62f)
                        val fling = width * 0.35f
                        val commit = progress >= 0.5f ||
                            (velocityX > fling * 1.2f && progress > 0.08f)
                        if (commit) {
                            onSwipedBack?.invoke()
                            if (!reduceMotion) {
                                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                    offsetX.animateTo(
                                        targetValue = width,
                                        animationSpec = spring(
                                            stiffness = Spring.StiffnessMediumLow,
                                            dampingRatio = 1f,
                                        ),
                                    )
                                }
                            }
                            dispatcher.onBackPressed()
                        } else {
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                offsetX.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(
                                        stiffness = Spring.StiffnessMediumLow,
                                        dampingRatio = 1f,
                                    ),
                                )
                            }
                        }
                    }
                    state.active = false
                    state.progress = 0f
                }
            },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = offsetX.value
                    if (offsetX.value > 1f) {
                        shape = RoundedCornerShape(18.dp.toPx())
                        clip = true
                    }
                },
        ) {
            content()
        }
    }
}
