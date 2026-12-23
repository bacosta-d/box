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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * iOS 风格页面整体左滑返回。
 *
 * 从屏幕左缘 28dp 内起手，向左拖动时当前页面整体跟手向左移出；滑过 62%
 * 屏宽的 50%，或快速向左甩出，即返回，否则弹簧回弹。底层页面恢复与页面
 * 转场由路由层 Prism 横向侧推动画完成；页面内部的 BackHandler 会按后进先出
 * 优先处理。根页或没有启用的返回回调时不接管。
 */
@Composable
fun SwipeBackContainer(
    dispatcher: OnBackPressedDispatcher?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    reduceMotion: Boolean = false,
    content: @Composable () -> Unit,
) {
    val offsetX = remember { Animatable(0f) }
    val density = LocalDensity.current
    val edgePx = with(density) { 28.dp.toPx() }
    val scope = rememberCoroutineScope()

    Box(
        modifier
            .fillMaxSize()
            .pointerInput(dispatcher, enabled, edgePx, reduceMotion) {
                if (!enabled || dispatcher == null) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(
                        requireUnconsumed = false,
                        pass = PointerEventPass.Initial,
                    )
                    if (down.position.x > edgePx || !dispatcher.hasEnabledCallbacks()) {
                        return@awaitEachGesture
                    }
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
                                // 左缘起手后向左拖才是 iOS 返回；竖向滚动 / 右滑交回页面。
                                if (totalX < -slop && abs(totalX) > abs(totalY)) {
                                    dragging = true
                                } else {
                                    break
                                }
                            }
                        }
                        if (dragging) {
                            val now = change.uptimeMillis
                            val dt = (now - lastTime).coerceAtLeast(1L)
                            velocityX = (change.position.x - lastX) / dt * 1000f
                            lastX = change.position.x
                            lastTime = now
                            change.consume()
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                offsetX.snapTo(totalX.coerceAtMost(0f))
                            }
                        }
                        if (!change.pressed) break
                    }
                    if (dragging) {
                        val width = size.width.toFloat().coerceAtLeast(1f)
                        val distance = (-offsetX.value).coerceAtLeast(0f)
                        val progress = distance / (width * 0.62f)
                        val fling = width * 0.35f
                        val commit = progress >= 0.5f ||
                            (velocityX < -fling * 1.2f && progress > 0.08f)
                        if (commit) {
                            if (!reduceMotion) {
                                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                    offsetX.animateTo(
                                        targetValue = -width,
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
                }
            },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = offsetX.value
                    if (offsetX.value < -1f) {
                        shape = RoundedCornerShape(18.dp.toPx())
                        clip = true
                    }
                },
        ) {
            content()
        }
    }
}
