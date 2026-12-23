package com.bacosta.d.box.ui

import androidx.activity.OnBackPressedDispatcher
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
 * 全局左边缘右滑返回。
 *
 * 从屏幕左侧 24dp 内起手、水平向右拖过 touchSlop 才接管手势；竖向滚动或
 * 向左滑不抢事件，普通点击也不消费，所以不会影响列表滚动与按钮点击。
 * 松手超过 64dp 触发 [OnBackPressedDispatcher]；它优先分发给页面内部后注册的
 * [androidx.activity.compose.BackHandler]（例如音乐播放器 → 发现页、小说阅读器 →
 * 详情页），没有页面级回调时才由路由层的 BackHandler 退回工具箱。
 *
 * 当前页面没有启用的返回回调时不接管（首页各 tab 根页），避免误触退出 App。
 */
@Composable
fun SwipeBackContainer(
    dispatcher: OnBackPressedDispatcher?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val offsetX = remember { Animatable(0f) }
    val density = LocalDensity.current
    val edgePx = with(density) { 24.dp.toPx() }
    val thresholdPx = with(density) { 64.dp.toPx() }
    val scope = rememberCoroutineScope()

    Box(
        modifier
            .fillMaxSize()
            .pointerInput(dispatcher, enabled, edgePx, thresholdPx) {
                if (!enabled || dispatcher == null) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(
                        requireUnconsumed = false,
                        pass = PointerEventPass.Initial,
                    )
                    // 只从左侧边缘起手，且当前确实有可返回的页面
                    if (down.position.x > edgePx || !dispatcher.hasEnabledCallbacks()) {
                        return@awaitEachGesture
                    }
                    val pointerId = down.id
                    val slop = viewConfiguration.touchSlop
                    var dragging = false
                    var passedThreshold = false
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                        val totalX = change.position.x - down.position.x
                        val totalY = change.position.y - down.position.y
                        if (!dragging) {
                            if (abs(totalX) > slop || abs(totalY) > slop) {
                                if (totalX > slop && totalX > abs(totalY)) {
                                    dragging = true
                                } else {
                                    // 竖向滚动 / 向左滑：放弃，让原控件继续处理
                                    break
                                }
                            }
                        }
                        if (dragging) {
                            change.consume()
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                offsetX.snapTo(totalX.coerceAtLeast(0f))
                            }
                        }
                        if (!change.pressed) {
                            passedThreshold = dragging && totalX >= thresholdPx
                            break
                        }
                    }
                    if (dragging) {
                        if (passedThreshold) dispatcher.onBackPressed()
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            offsetX.animateTo(
                                targetValue = 0f,
                                animationSpec = spring(
                                    stiffness = Spring.StiffnessMediumLow,
                                    dampingRatio = 1f,
                                ),
                            )
                        }
                    } else {
                        scope.launch(start = CoroutineStart.UNDISPATCHED) { offsetX.snapTo(0f) }
                    }
                }
            },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { translationX = offsetX.value },
        ) {
            content()
        }
    }
}
