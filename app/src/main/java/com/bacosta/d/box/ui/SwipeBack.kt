package com.bacosta.d.box.ui

import androidx.activity.OnBackPressedDispatcher
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.Alignment
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * iOS 风格页面整体左滑返回。
 *
 * 屏幕任意位置水平向左拖动即可：当前页面整体跟手向左移出，底层页面的
 * 恢复与圆角 / 压暗由路由层页面转场完成。滑过 62% 屏宽的 50%，或快速向左
 * 甩出，即返回，否则弹簧回弹。与根页的横向分页一致，不再限制左缘起手；
 * 页面内部 BackHandler 会按后进先出优先处理，根页或没有返回回调时不接管。
 *
 * 横滑控件保护：页面里可横滑的控件（横向列表、小说翻页、裁剪取景等）用
 * [swipeBackExempt] 包一层；从这些区域起手时不接管返回手势，交给控件自己。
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

/** 当前手势是否从 [swipeBackExempt] 区域起手（由标记区域在事件里回写）。 */
private class SwipeBackGate {
    val count = mutableIntStateOf(0)
}

private val LocalSwipeBackBlocked = staticCompositionLocalOf { SwipeBackGate() }

/**
 * 页面内可横滑控件（横向滚动列表、翻页阅读器、图片裁剪等）包一层：
 * 从这块区域起手的水平左滑不再触发整页返回，交给控件自己。
 */
@Composable
fun swipeBackExempt(content: @Composable () -> Unit) {
    val blocked = LocalSwipeBackBlocked.current
    // 嵌套多个 swipeBackExempt 时用计数，避免内层松手把外层的标记清掉
    var held by remember { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(blocked) {
        onDispose { if (held) blocked.count.intValue = (blocked.count.intValue - 1).coerceAtLeast(0) }
    }
    Box(
        Modifier.pointerInput(blocked) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (!held) {
                    held = true
                    blocked.count.intValue++
                }
                try {
                    // 手势进行中一直保持标记；整手结束后清除
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val c = event.changes.firstOrNull { it.id == down.id }
                        if (c == null || !c.pressed) break
                    }
                } finally {
                    if (held) {
                        held = false
                        blocked.count.intValue = (blocked.count.intValue - 1).coerceAtLeast(0)
                    }
                }
            }
        },
    ) {
        content()
    }
}

/**
 * 可横滑的横向滚动容器：带内边距 / 对齐参数，起手拖它时不让整页返回手势抢走。
 * 等价于 `Box(modifier.horizontalScroll(state), ...)`，只是外面包了 [swipeBackExempt]。
 */
@Composable
fun SwipeExemptRow(
    modifier: Modifier = Modifier,
    state: ScrollState = rememberScrollState(),
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    verticalAlignment: Alignment.Vertical = Alignment.Top,
    content: @Composable RowScope.() -> Unit,
) {
    swipeBackExempt {
        Row(
            modifier = modifier.horizontalScroll(state),
            horizontalArrangement = horizontalArrangement,
            verticalAlignment = verticalAlignment,
            content = content,
        )
    }
}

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
    content: @Composable () -> Unit,
) {
    val offsetX = state.offsetX
    val scope = rememberCoroutineScope()
    // 当前手势是否落在可横滑控件上（由 swipeBackExempt 的标记位决定）
    val blocked = remember { SwipeBackGate() }

    LaunchedEffect(state) {
        snapshotFlow { (-offsetX.value).coerceAtLeast(0f) }.collect { d ->
            // 用最近一次测量的宽度换算屏幕比例；拖动中由下方事件直接更新，
            // 松手后的完成 / 回弹动画也继续驱动底层页面的视差与压暗。
            val width = state.widthPx
            if (width > 0f) state.progress = (d / (width * 0.62f)).coerceIn(0f, 1f)
        }
    }

    androidx.compose.runtime.CompositionLocalProvider(LocalSwipeBackBlocked provides blocked) {
        Box(
            modifier
                .fillMaxSize()
                .pointerInput(dispatcher, enabled, reduceMotion) {
                    if (!enabled || dispatcher == null) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(
                            requireUnconsumed = false,
                            pass = PointerEventPass.Initial,
                        )
                        if (!dispatcher.hasEnabledCallbacks()) {
                            return@awaitEachGesture
                        }
                        // 首帧 Initial 时横向控件标记已写入（swipeBackExempt 在 Initial 处理）
                        if (blocked.count.intValue > 0) {
                            // 从横向控件起手：不接管，等这一手结束
                            while (true) {
                                val e = awaitPointerEvent(PointerEventPass.Initial)
                                val c = e.changes.firstOrNull { it.id == down.id } ?: break
                                if (!c.pressed) break
                            }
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
                                    // 任意位置起手后水平向左拖才是返回；竖向滚动 / 右滑交回页面。
                                    if (totalX < -slop && abs(totalX) > abs(totalY)) {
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
}
