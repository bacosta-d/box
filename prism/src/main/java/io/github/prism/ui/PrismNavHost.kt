// 基于 mochi-compose 的 IosPush 页面转场与返回栈架构（Apache-2.0）适配到 prism：
// 双页同时组合、旧页保持已测量不重建；转场进度只在 graphicsLayer / draw 阶段读取，
// 底层页自身不逐帧重绘（压暗由独立 scrim 兄弟层承担），并用真 G2 连续曲率圆角裁剪。
package io.github.prism.ui

import android.os.Build
import android.view.RoundedCorner
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.SpringSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import kotlin.reflect.KProperty

/** 侧推退让比例（屏宽）：mochi IosPush 的 `SlideUnderShift`。 */
private const val NAV_UNDER_SHIFT = 0.3f

/** 屏幕没有物理圆角时侧推转场用的回退圆角（mochi `SlideFallbackCorner`）。 */
private val NAV_FALLBACK_CORNER = 28.dp

private const val NAV_SETTLE_MIN_FRAMES = 2
private const val NAV_SETTLE_MAX_NANOS = 160_000_000L

/** mochi `MochiMotionTokens.Page`：0.42s 临界阻尼弹簧。 */
private val NavPushSpec: SpringSpec<Float> =
    prismSpring(420, visibilityThreshold = 0.0005f)

@Stable
class PrismNavEntry<T : Any> internal constructor(
    val id: Int,
    val route: T,
    initialProgress: Float,
    started: Boolean,
) {
    val progress = Animatable(initialProgress)

    var closing by mutableStateOf(false)

    var started: Boolean = started
}

/**
 * 页面返回栈（mochi `MochiNavigator` 精简版，仅 IosPush）：
 * 路由相同的目标若在栈内则直接回退到该页（中间页无动画收掉），否则推入新页；
 * 正在退出的页再次成为目标时从当前位置连续折返重开。
 */
@Stable
class PrismNavState<T : Any> internal constructor(root: T) {
    internal val entries: SnapshotStateList<PrismNavEntry<T>> = mutableStateListOf(
        PrismNavEntry(id = 0, route = root, initialProgress = 1f, started = true),
    )

    private var nextId = 1

    internal var reduceMotion: Boolean = false

    /** 栈顶未在退出的页面。 */
    val current: T
        get() = entries.lastOrNull { !it.closing }?.route ?: entries.last().route

    fun navigate(target: T) {
        val top = entries.lastOrNull()
        if (top != null && top.closing) {
            if (top.route == target) {
                // 退场途中再次进入同一页：原地掉头，位置与速度连续
                top.closing = false
                return
            }
            // 退场途中去了别处：先收掉半退的页，避免两层转场叠加
            while (entries.lastOrNull()?.closing == true) {
                entries.removeAt(entries.lastIndex)
            }
        }
        if (entries.lastOrNull()?.route == target) return
        val existing = entries.indexOfLast { !it.closing && it.route == target }
        if (existing >= 0) {
            popTo(existing)
        } else {
            val initial = if (reduceMotion) 1f else 0f
            entries += PrismNavEntry(
                id = nextId++,
                route = target,
                initialProgress = initial,
                started = reduceMotion,
            )
        }
    }

    private fun popTo(index: Int) {
        if (index >= entries.lastIndex) return
        // 目标页与当前顶页之间若还有别的页，直接移除（被顶页遮住，无需逐个动效）
        while (entries.size - 1 > index + 1) {
            entries.removeAt(entries.size - 2)
        }
        entries.last().closing = true
    }

    operator fun getValue(thisRef: Any?, property: KProperty<*>): T = current

    operator fun setValue(thisRef: Any?, property: KProperty<*>, value: T) = navigate(value)
}

@Composable
fun <T : Any> rememberPrismNavigator(root: T): PrismNavState<T> =
    remember(root) { PrismNavState(root) }

@Stable
internal data class PrismScreenCorners(
    val topLeft: Float,
    val topRight: Float,
    val bottomRight: Float,
    val bottomLeft: Float,
) {
    companion object {
        val None = PrismScreenCorners(0f, 0f, 0f, 0f)
    }
}

@Composable
private fun rememberPrismScreenCorners(): PrismScreenCorners {
    val view = LocalView.current
    val orientation = LocalConfiguration.current.orientation
    var corners by remember(view, orientation) {
        mutableStateOf(view.readPrismScreenCorners() ?: PrismScreenCorners.None)
    }
    LaunchedEffect(view, orientation) {
        repeat(10) {
            val c = view.readPrismScreenCorners()
            if (c != null) {
                if (c != corners) corners = c
                return@LaunchedEffect
            }
            withFrameNanos { }
        }
    }
    return corners
}

private fun View.readPrismScreenCorners(): PrismScreenCorners? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return PrismScreenCorners.None
    val insets = rootWindowInsets ?: return null
    fun radius(position: Int): Float =
        insets.getRoundedCorner(position)?.radius?.toFloat() ?: 0f
    return PrismScreenCorners(
        topLeft = radius(RoundedCorner.POSITION_TOP_LEFT),
        topRight = radius(RoundedCorner.POSITION_TOP_RIGHT),
        bottomRight = radius(RoundedCorner.POSITION_BOTTOM_RIGHT),
        bottomLeft = radius(RoundedCorner.POSITION_BOTTOM_LEFT),
    )
}

/** 当前屏幕一帧时长（纳秒），拿不到刷新率时按 60Hz（mochi `rememberFramePeriodNanos`）。 */
@Composable
private fun rememberNavFramePeriodNanos(): Long {
    val view = LocalView.current
    return remember(view) {
        val hz = view.display?.refreshRate?.takeIf { it > 0f } ?: 60f
        (1_000_000_000.0 / hz.coerceIn(30f, 240f)).toLong()
    }
}

/**
 * 新页首帧先完成组合、排版、绘制并等帧间隔回稳再启动推入弹簧（mochi `awaitNavFrameSettle`）：
 * 至少 2 帧，之后某帧间隔 ≤ 1.5 个刷新周期即开始；最多等 160ms。
 */
private suspend fun awaitNavFrameSettle(framePeriodNanos: Long) {
    val steady = framePeriodNanos * 3 / 2
    val start = withFrameNanos { it }
    var last = start
    var frames = 0
    while (true) {
        val t = withFrameNanos { it }
        frames++
        val dt = t - last
        last = t
        if (frames >= NAV_SETTLE_MIN_FRAMES && (dt <= steady || t - start >= NAV_SETTLE_MAX_NANOS)) return
    }
}

/**
 * mochi IosPush 等价页面容器：
 * - 新页 `tx = width * (1 - p)`，底层页 `tx = -0.3 * width * cover`，均不缩放、不逐帧重组；
 * - 转场中两页都裁成屏幕物理圆角形状（无物理圆角用 28dp），转场结束恢复直角；
 * - 底层页上方用独立 scrim 兄弟层压暗（浅色 0.18 / 深色 0.4），底层页面自身 0 次重绘；
 * - 底层页保持组合与测量，返回时边界已稳定；退场页滑出后从栈中回收。
 */
@Composable
fun <T : Any> PrismNavHost(
    nav: PrismNavState<T>,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit,
) {
    val reduceMotion = prismReduceMotion()
    SideEffect { nav.reduceMotion = reduceMotion }
    val framePeriod = rememberNavFramePeriodNanos()
    val screenCorners = rememberPrismScreenCorners()
    val fallbackCornerPx = with(LocalDensity.current) { NAV_FALLBACK_CORNER.toPx() }
    val clipShape = remember(screenCorners, fallbackCornerPx) {
        fun resolve(raw: Float): Float = if (raw > 0.5f) raw else fallbackCornerPx
        PrismG2CornerShape(
            topLeft = resolve(screenCorners.topLeft),
            topRight = resolve(screenCorners.topRight),
            bottomRight = resolve(screenCorners.bottomRight),
            bottomLeft = resolve(screenCorners.bottomLeft),
        )
    }
    val colors = LocalPrismColors.current
    val backdrop = PrismSurface.Page.colorOf(colors)
    val scrimAlpha = if (colors.dark) 0.4f else 0.18f

    val entries = nav.entries
    val lastIndex = entries.lastIndex
    val topEntry = entries.lastOrNull()

    Box(
        modifier
            .fillMaxSize()
            .drawBehind { drawRect(backdrop) },
    ) {
        for (i in entries.indices) {
            val e = entries[i]
            val isTop = i == lastIndex
            val isUnder = i == lastIndex - 1
            val hidden = i < lastIndex - 1
            key(e.id) {
                LaunchedEffect(e, e.closing) {
                    if (e.closing) {
                        if (reduceMotion) {
                            e.progress.snapTo(0f)
                        } else {
                            e.progress.animateTo(
                                targetValue = 0f,
                                animationSpec = NavPushSpec,
                                initialVelocity = e.progress.velocity,
                            )
                        }
                        if (entries.contains(e)) entries.remove(e)
                        return@LaunchedEffect
                    }
                    if (e.started && e.progress.value == 1f) return@LaunchedEffect
                    if (!e.started) {
                        if (!reduceMotion) awaitNavFrameSettle(framePeriod)
                        e.started = true
                    }
                    if (reduceMotion) {
                        e.progress.snapTo(1f)
                    } else {
                        e.progress.animateTo(
                            targetValue = 1f,
                            animationSpec = NavPushSpec,
                            initialVelocity = e.progress.velocity,
                        )
                    }
                }

                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            if (hidden) {
                                alpha = 0f
                                clip = false
                                return@graphicsLayer
                            }
                            alpha = 1f
                            transformOrigin = TransformOrigin.Center
                            if (isTop) {
                                val p = e.progress.value.coerceIn(0f, 1f)
                                translationX = size.width * (1f - p)
                                if (p < 0.999f) {
                                    shape = clipShape
                                    clip = true
                                } else {
                                    clip = false
                                }
                            } else if (isUnder) {
                                val cover = topEntry?.progress?.value?.coerceIn(0f, 1f) ?: 0f
                                translationX = -NAV_UNDER_SHIFT * size.width * cover
                                if (cover > 0.001f && cover < 0.999f) {
                                    shape = clipShape
                                    clip = true
                                } else {
                                    clip = false
                                }
                            } else {
                                translationX = 0f
                                clip = false
                            }
                        }
                        .then(
                            if (hidden) {
                                Modifier.drawWithContent { /* 隐藏的栈内旧页不绘制 */ }
                            } else {
                                Modifier
                            },
                        )
                        .pointerInput(e.id) {
                            awaitPointerEventScope {
                                while (true) awaitPointerEvent()
                            }
                        },
                ) {
                    content(e.route)
                }

                if (isUnder && topEntry != null) {
                    // 独立压暗兄弟层：与底层页同平移、同 G2 轮廓，底层复杂页面本身不重绘
                    //
                    // ★ 这里不能提前判断「是否在转场」：progress 每帧都在变，
                    //   在组合期读它会让整个导航栈逐帧重组（每帧都重新组合所有页面）。
                    //   改成把这个判断挪进绘制阶段：层始终存在，
                    //   绘制时读 progress —— 与底层页自己的裁剪条件一致，
                    //   两边都只在真的推开 / 收回时才生效，顶页停稳时不留暗色。
                    Box(
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val cover = topEntry.progress.value.coerceIn(0f, 1f)
                                translationX = -NAV_UNDER_SHIFT * size.width * cover
                                if (cover > 0.001f && cover < 0.999f) {
                                    shape = clipShape
                                    clip = true
                                } else {
                                    clip = false
                                }
                            }
                            .drawBehind {
                                val cover = topEntry.progress.value.coerceIn(0f, 1f)
                                if (cover > 0.001f && cover < 0.999f) {
                                    drawRect(Color.Black, alpha = scrimAlpha * cover)
                                }
                            },
                    )
                }
            }
        }

        // 退场页滑出时盖住整屏，防止滑动途中误触底层页按钮
        if (topEntry?.closing == true) {
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                event.changes.forEach { it.consume() }
                            }
                        }
                    },
            )
        }
    }
}
