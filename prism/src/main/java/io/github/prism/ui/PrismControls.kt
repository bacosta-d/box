package io.github.prism.ui

import androidx.compose.animation.animateColor
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/**
 * The one action a screen is for: a pill 48 dp tall (mochi 的 Height), 17/22 medium,
 * 24 dp of side padding (16/24 with an icon), the icon 18 and 8 off the text. Pressed
 * it grows to 1.08 like mochi's buttons; disabled takes `onSurface` at 12% fill and 38%
 * ink.
 *
 * 启用态直接铺 `primary` 纯色 + `onPrimary` 文字（和选中 Chip 一致），不再把 primary 染进
 * 半透明玻璃里——染色玻璃会被背景洗淡，浅色主题下文字对比度不够。
 */
@Composable
fun PrismButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
) {
    val colors = LocalPrismColors.current
    val base = if (enabled) {
        modifier.heightIn(min = PrismMetrics.button).clip(CircleShape).background(colors.primary)
    } else {
        modifier
            .heightIn(min = PrismMetrics.button)
            .prismGlassCapsule(alpha = 0.55f)
    }
    PrismPressSurface(
        shape = CircleShape,
        modifier = base,
        enabled = enabled,
        delay = false,
        pressScale = 1.08f,
        onClick = onClick,
    ) {
        Row(
            Modifier
                .heightIn(min = PrismMetrics.button)
                .padding(
                    start = if (leading == null) 24.dp else 16.dp,
                    end = 24.dp,
                    top = 12.dp,
                    bottom = 12.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                Box(Modifier.size(PrismMetrics.buttonGlyph), contentAlignment = Alignment.Center) {
                    leading()
                }
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = PrismType.BodyEmphasized,
                color = if (enabled) colors.onPrimary else colors.onSurface.copy(alpha = 0.38f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                softWrap = false,
            )
        }
    }
}

/**
 * A secondary action: the same 48 dp glass pill as [PrismButton], tinted with
 * `secondaryContainer` and no accent — a filled button is the screen's one action, so
 * the rest stay quiet (mochi 的 Tonal：secondaryContainer / onSecondaryContainer).
 * 与 [PrismButton] 同高同字阶，同一行并排不会出现两种尺寸。
 */
@Composable
fun PrismTonalButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    /** 玻璃色调；默认 secondaryContainer，破坏性动作可传 error。 */
    tint: Color? = null,
    contentColor: Color? = null,
) {
    val colors = LocalPrismColors.current
    val glassTint = tint ?: colors.secondaryContainer
    PrismPressSurface(
        shape = CircleShape,
        modifier = modifier
            .heightIn(min = PrismMetrics.button)
            .prismGlassCapsule(
                tint = if (enabled) glassTint else null,
                alpha = if (enabled) 1f else 0.55f,
            ),
        enabled = enabled,
        delay = false,
        pressScale = 1.08f,
        onClick = onClick,
    ) {
        Row(
            Modifier
                .heightIn(min = PrismMetrics.button)
                .padding(
                    start = if (leading == null) 24.dp else 16.dp,
                    end = 24.dp,
                    top = 12.dp,
                    bottom = 12.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                Box(Modifier.size(PrismMetrics.buttonGlyph), contentAlignment = Alignment.Center) { leading() }
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = PrismType.BodyEmphasized,
                color = if (enabled) contentColor ?: colors.onSurface else colors.onSurface.copy(alpha = 0.38f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                softWrap = false,
            )
        }
    }
}

/**
 * A chip: 36 dp pill, 15/20 medium, a 16 dp trailing glyph 6 from the text. A chosen
 * chip fills `primary` — one of the few places colour fills a whole control — with
 * `onPrimary` ink on top.
 */
@Composable
fun PrismChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = LocalPrismColors.current
    val ink = if (selected) colors.onPrimary else colors.onSurface
    // 选中态直接铺 primary 纯色（而不是把 primary 染进半透明玻璃）：主题色在浅色/深色下
    // 都保证和 onPrimary 有足够对比度，玻璃染色会把底色洗淡导致白字看不清。
    val base = if (selected) {
        modifier.heightIn(min = PrismMetrics.buttonSection).clip(CircleShape).background(colors.primary)
    } else {
        modifier.heightIn(min = PrismMetrics.buttonSection).prismGlassCapsule()
    }
    PrismPressSurface(
        shape = CircleShape,
        modifier = base,
        delay = false,
        pressScale = 1.08f,
        onClick = onClick,
    ) {
        Row(
            Modifier
                .heightIn(min = PrismMetrics.buttonSection)
                .padding(
                    start = 16.dp,
                    end = if (trailing == null) 16.dp else 12.dp,
                    top = 8.dp,
                    bottom = 8.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = text,
                style = PrismType.SubheadlineEmphasized,
                color = ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                softWrap = false,
            )
            if (trailing != null) {
                Spacer(Modifier.width(6.dp))
                Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) { trailing() }
            }
        }
    }
}

/**
 * A segmented control on a fill track; only one segment can be chosen.
 *
 * 交互与动效按 mochi-compose 的 MochiSegmentedControl 重构，视觉对齐 mochi iOS：
 * - 默认高 36，轨道是填充色（浅色 `onSurface` 12% / 深色 24%），选中块是一枚
 *   跟手滑动的浅色胶囊（浅色 `surfaceContainerLowest` / 深色 `surfaceBright`）；
 * - 文案 13/18，选中加粗（iOS：13pt，选中 Semibold），选中与未选中同用主文字色；
 * - 点选时滑向目标，后沿慢半拍形成单胶囊拖尾；按住选中块可横向拖选，
 *   经过每一段轻震，拖出两端被橡皮筋拉住，轨道也被带着微移；
 * - 按住时选中块放大并胀出轨道，松手回弹；按别的段会先压暗文字，松手再滑过去；
 * - 减弱动态效果时全部直接到位。
 */
@Composable
fun PrismSegmentedControl(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = PrismMetrics.segmentedHeight,
) {
    val n = options.size
    if (n == 0) return
    val colors = LocalPrismColors.current
    val trackColor = colors.onSurface.copy(alpha = if (colors.dark) 0.24f else 0.12f)
    val thumbColor = if (colors.dark) colors.surfaceBright else colors.surfaceContainerLowest
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val reduceMotion = prismReduceMotion()
    val haptics = rememberPrismHaptics()
    val scope = rememberCoroutineScope()
    val clamped = selected.coerceIn(0, n - 1)
    val current by rememberUpdatedState(clamped)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val state = remember { SegmentedState(clamped.toFloat()) }
    state.reduceMotion = reduceMotion
    val lift = remember { Animatable(1f) }
    val dims = remember { SegmentDims() }
    val padPx = with(density) { SegmentPad.toPx() }
    val hPx = with(density) { height.toPx() }
    val currentPadPx by rememberUpdatedState(padPx)
    val pressScale = 1.14f
    val maxShift = with(density) { Offset(4.dp.toPx(), 2.dp.toPx()) }
    val transitioning by remember(state) {
        derivedStateOf {
            state.held || abs(state.pos - current) > 0.001f || abs(state.vel) > 0.01f
        }
    }
    val style = PrismType.Footnote
    // iOS 的分段：13pt，选中 Semibold，选中与未选中同用主文字色。
    val selectedStyle = PrismType.Footnote.copy(fontWeight = FontWeight.SemiBold)

    LaunchedEffect(state, current) { state.wake() }
    LaunchedEffect(state, n, hPx, haptics) {
        state.run(
            n = n,
            selected = { current },
            haptics = haptics,
            size = { Size(dims.width, hPx) },
            maxShift = maxShift,
        )
    }

    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .onSizeChanged {
                dims.width = it.width.toFloat()
                dims.seg = ((it.width - padPx * 2f) / n).coerceAtLeast(0f)
            }
            .pointerInput(n, rtl) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (dims.seg <= 0f) return@awaitEachGesture
                    fun indexAt(x: Float): Float {
                        val localX = if (rtl) dims.width - x else x
                        return (localX - currentPadPx - dims.seg / 2f) / dims.seg
                    }
                    val at = indexAt(down.position.x)
                    val startPos = state.pos
                    // 按在选中块上：拿起来拖；按在别的段上：松手才滑过去。
                    val onThumb = abs(at - startPos) < 0.5f
                    if (onThumb) down.consume()
                    if (onThumb) {
                        state.finger = startPos
                        state.drag = Offset.Zero
                        state.held = true
                        scope.launch {
                            if (reduceMotion) {
                                lift.snapTo(pressScale)
                            } else {
                                lift.animateTo(pressScale, PrismMotionTokens.PressDown)
                            }
                        }
                    } else {
                        dims.pressed = at.roundToInt().coerceIn(0, n - 1)
                    }
                    var released = false
                    var draggedThumb = false
                    var cancelledByScroll = false
                    var last = down.position
                    val slop = viewConfiguration.touchSlop
                    try {
                        while (true) {
                            val e = awaitPointerEvent()
                            val ch = e.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) {
                                released = true
                                ch.consume()
                                break
                            }
                            last = ch.position
                            if (onThumb) {
                                val dx = ch.position.x - down.position.x
                                val dy = ch.position.y - down.position.y
                                if (!draggedThumb && abs(dx) > slop) draggedThumb = true
                                state.finger = startPos + (indexAt(ch.position.x) - at)
                                state.drag = Offset(dx, dy)
                                ch.consume()
                            } else {
                                val dx = ch.position.x - down.position.x
                                val dy = ch.position.y - down.position.y
                                if (ch.isConsumed || (abs(dy) > slop && abs(dy) > abs(dx))) {
                                    // 按在别的段上纵向滚页面时放手，不卡住外层滚动。
                                    cancelledByScroll = true
                                    break
                                }
                            }
                        }
                    } finally {
                        dims.pressed = -1
                        if (onThumb) {
                            val target = if (draggedThumb) {
                                state.finger.roundToInt().coerceIn(0, n - 1)
                            } else {
                                current
                            }
                            state.release(if (released) target else null)
                            scope.launch {
                                if (reduceMotion) {
                                    lift.snapTo(1f)
                                } else {
                                    lift.animateTo(1f, PrismMotionTokens.PressRelease)
                                }
                            }
                            if (released && target != current) currentOnSelect(target)
                        }
                    }
                    if (!onThumb && released && !cancelledByScroll) {
                        val inside = last.y in -hPx * 0.5f..hPx * 1.5f && last.x in 0f..dims.width
                        val target = indexAt(last.x).roundToInt().coerceIn(0, n - 1)
                        if (inside && target != current) {
                            haptics.tick()
                            currentOnSelect(target)
                        }
                    }
                }
            }
            .drawBehind {
                val width = size.width
                val h = size.height
                val seg = ((width - padPx * 2f) / n).coerceAtLeast(0f)
                if (seg <= 0f) return@drawBehind
                val isRtl = layoutDirection == LayoutDirection.Rtl
                fun slot(x: Float): Rect {
                    val left = if (isRtl) width - padPx - (x + 1f) * seg else padPx + x * seg
                    return Rect(left, padPx, left + seg, h - padPx)
                }

                val lv = lift.value
                val sy = 1f + (lv - 1f) * 0.6f
                // 拖尾：前沿跟着选中块走，后沿落在慢半拍的残影上，整块拉长成一条胶囊；
                // 拉得越长越薄一点，保持单一轮廓而不会在中间鼓起。
                val back = mixFloat(state.pos, state.tail, SegmentTrail)
                val head = slot(state.pos)
                val tail = slot(back)
                val span = abs(state.pos - back)
                val thin = 1f - 0.16f * smoothstep(0f, 1.2f, span)
                val ind = Rect(
                    min(head.left, tail.left),
                    head.top,
                    max(head.right, tail.right),
                    head.bottom,
                )
                    .scaleAround(lv, thin.coerceIn(0.7f, 1f) * sy)
                    .translate(state.offset)
                // 横向始终包住选中块（拖出两端时轨道跟着拉长），纵向不变。
                val base = Rect(0f, 0f, width, h).translate(state.offset)
                val track = Rect(
                    min(base.left, ind.left - padPx),
                    base.top,
                    max(base.right, ind.right + padPx),
                    base.bottom,
                )
                drawRoundRect(
                    color = trackColor,
                    topLeft = track.topLeft,
                    size = track.size,
                    cornerRadius = CornerRadius(track.height / 2f, track.height / 2f),
                )
                drawRoundRect(
                    color = thumbColor,
                    topLeft = ind.topLeft,
                    size = ind.size,
                    cornerRadius = CornerRadius(ind.height / 2f, ind.height / 2f),
                )
            },
    ) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = SegmentPad)
                .graphicsLayer {
                    translationX = state.offset.x
                    translationY = state.offset.y
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            options.forEachIndexed { index, option ->
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .semantics(mergeDescendants = true) {
                            role = Role.Tab
                            this.selected = index == clamped
                            onClick(label = option) {
                                if (index != current) {
                                    haptics.tick()
                                    currentOnSelect(index)
                                }
                                true
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (!transitioning) {
                        val isSelected = index == current
                        Text(
                            text = option,
                            style = if (isSelected) selectedStyle else style,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            softWrap = false,
                        )
                    } else {
                        // 普通 / 选中两层文字叠放，粗细与颜色跟着选中块的位置连续交叉过渡。
                        Text(
                            text = option,
                            style = style,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            softWrap = false,
                            modifier = Modifier.graphicsLayer {
                                val cross = (1f - abs(state.pos - index)).coerceIn(0f, 1f)
                                val dim = if (dims.pressed == index && index != current) 0.55f else 1f
                                alpha = cross * dim
                            },
                        )
                        Text(
                            text = option,
                            style = selectedStyle,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            softWrap = false,
                            modifier = Modifier.graphicsLayer {
                                alpha = (1f - abs(state.pos - index)).coerceIn(0f, 1f)
                            },
                        )
                    }
                }
            }
        }
    }
}

/** 轨道里的内边距（选中块离轨道边的距离）。 */
private val SegmentPad = 3.dp

/** 选中块移动时后沿滞后比例（0..1），与 mochi 分段选择器默认值一致。 */
private const val SegmentTrail = 0.55f

private fun mixFloat(a: Float, b: Float, t: Float): Float = a + (b - a) * t

@Stable
private class SegmentDims {
    var width: Float = 0f
    var seg: Float = 0f

    /** 按住、还没松手的那一段（不是选中块），-1 = 没有。 */
    var pressed by mutableIntStateOf(-1)
}

/**
 * 分段选择器的选中块状态（适配 mochi TabBarState）：位置、拖尾、果冻速度与底轨微移，
 * 拖动时紧弹簧贴手，松手后带末速度进果冻弹簧，落定后挂起不空转。
 */
@Stable
private class SegmentedState(initial: Float) {
    private val wakeChannel = Channel<Unit>(Channel.CONFLATED)
    private val heldState = mutableStateOf(false)

    var pos by mutableFloatStateOf(initial)
        private set

    /** 每秒移动几段（给果冻用）。 */
    var vel by mutableFloatStateOf(0f)
        private set

    /** 拖在选中块后面的残影位置（以「第几段」为单位）。 */
    var tail by mutableFloatStateOf(initial)
        private set

    /** 轨道被手指带着的位移（px）。 */
    var offset by mutableStateOf(Offset.Zero)
        private set

    var held: Boolean
        get() = heldState.value
        set(value) {
            if (heldState.value != value) {
                heldState.value = value
                wake()
            }
        }

    /** 手指位置（以「第几段」为单位，未截断）。 */
    var finger by mutableFloatStateOf(initial)

    /** 手指相对按下点的位移（px）。 */
    var drag: Offset = Offset.Zero

    var reduceMotion: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            wake()
        }

    private var settle: Int? = null
    private var settleFrames = 0

    fun wake() {
        wakeChannel.trySend(Unit)
    }

    fun release(target: Int?) {
        heldState.value = false
        drag = Offset.Zero
        settle = target
        settleFrames = 6
        wake()
    }

    private fun target(n: Int, selected: Int): Float {
        if (held) {
            val c = finger.coerceIn(0f, n - 1f)
            return c + rubberBand(finger - c, 1f, 0.35f)
        }
        val s = settle
        if (s != null) {
            when {
                s == selected -> settle = null
                settleFrames-- <= 0 -> settle = null
                else -> return s.toFloat()
            }
        }
        return selected.toFloat()
    }

    private fun atRest(t: Float, a: PrismFollowSpring, b: PrismFollowSpring, o: PrismFollowSpring): Boolean =
        !held &&
            settle == null &&
            abs(pos - t) < 0.001f &&
            abs(a.velocity.x) < 0.01f &&
            abs(tail - t) < 0.001f &&
            abs(b.velocity.x) < 0.01f &&
            o.value.getDistance() < 0.1f &&
            o.velocity.getDistance() < 1f

    suspend fun run(
        n: Int,
        selected: () -> Int,
        haptics: PrismHaptics,
        size: () -> Size,
        maxShift: Offset,
    ) {
        val spring = PrismFollowSpring(0.42f, 0.72f)
        val tailSpring = PrismFollowSpring(0.24f, 0.9f)
        val shift = PrismFollowSpring(0.3f, 0.62f)
        spring.snapTo(Offset(pos, 0f))
        tailSpring.snapTo(Offset(tail, 0f))
        shift.snapTo(offset)
        var nearest = selected()
        while (true) {
            val t = target(n, selected())
            if (reduceMotion) {
                pos = t
                tail = t
                vel = 0f
                offset = Offset.Zero
                spring.snapTo(Offset(t, 0f))
                tailSpring.snapTo(Offset(t, 0f))
                shift.snapTo(Offset.Zero)
                val k = pos.roundToInt().coerceIn(0, (n - 1).coerceAtLeast(0))
                if (held && k != nearest) haptics.tick()
                nearest = k
                if (!held && settle == null) {
                    wakeChannel.receive()
                } else {
                    spring.awaitFrameDelta()
                }
                continue
            }
            if (atRest(t, spring, tailSpring, shift)) {
                pos = t
                tail = t
                vel = 0f
                offset = Offset.Zero
                spring.snapTo(Offset(t, 0f))
                tailSpring.snapTo(Offset(t, 0f))
                shift.snapTo(Offset.Zero)
                wakeChannel.receive()
                continue
            }
            val dt = spring.awaitFrameDelta()
            // 挂起等帧期间可能发生了按下、移动或释放，唤醒后立即重读最新目标。
            val liveTarget = target(n, selected())
            val follow = held
            spring.response = if (follow) 0.22f else 0.42f
            spring.dampingRatio = if (follow) 0.86f else 0.72f
            pos = spring.step(Offset(liveTarget, 0f), dt).x
            vel = spring.velocity.x
            tailSpring.response = if (follow) 0.16f else 0.24f
            tail = tailSpring.step(Offset(pos, 0f), dt).x
            val d = drag
            val bar = size()
            val shiftTarget = if (held) {
                Offset(
                    rubberBand(d.x, bar.width.coerceAtLeast(1f), maxShift.x),
                    rubberBand(d.y, (bar.height * 4f).coerceAtLeast(1f), maxShift.y),
                )
            } else {
                Offset.Zero
            }
            offset = shift.step(shiftTarget, dt)
            val k = pos.roundToInt().coerceIn(0, n - 1)
            if (held && k != nearest) haptics.tick()
            nearest = k
        }
    }
}

/**
 * A switch the way iOS draws one: a 51 × 31 capsule and a 27 dp knob that slides,
 * not Material's 52 × 32 with a ring. Off is `onSurface` at 16%, on is the theme's
 * accent (`colors.primary`), following the current color style.
 *
 * 交互按 mochi-compose 的 MochiSwitch 重构：
 * - 点一下：旋钮带初速度滑向对侧，沿运动方向果冻拉伸，轨道颜色随位置连续插值；
 * - 按住：旋钮放大胀出轨道；左右拖动跟手，拖出两端被橡皮筋拉住，过中线轻震；
 * - 松手按位置决定开关，改变时触发确认触感；减弱动态效果时直接到位。
 */
@Composable
fun PrismSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = LocalPrismColors.current
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val reduceMotion = prismReduceMotion()
    val haptics = rememberPrismHaptics()
    val scope = rememberCoroutineScope()
    val currentChecked by rememberUpdatedState(checked)
    val currentOnChange by rememberUpdatedState(onCheckedChange)
    val state = remember { SwitchState(if (checked) 1f else 0f, checked, haptics) }

    SideEffect {
        state.syncChecked(checked)
        state.reduceMotion = reduceMotion
        state.haptics = haptics
        val target = state.restTarget()
        if ((state.pos != target || state.hasPending) && !state.isRunning) {
            state.ensureRunning(scope)
        }
    }

    val insetPx = with(density) { SwitchInset.toPx() }
    val thumbWPx = with(density) { SwitchThumbWidth.toPx() }
    val thumbHPx = with(density) { SwitchThumbHeight.toPx() }
    val travelPx = with(density) { SwitchTravel.toPx() }
    // 关轨道：mochi 的 fill 色（浅色 onSurface 12% / 深色 24%）。
    val uncheckedTrack = colors.onSurface.copy(alpha = if (colors.dark) 0.24f else 0.12f)
    // 开关的 on 轨道用主题强调色（跟随当前强调色预设，浅色/深色各自适配）。
    val checkedTrack = colors.primary

    Box(
        modifier
            .width(SwitchWidth)
            .height(SwitchHeight)
            .then(
                if (!enabled) {
                    Modifier.graphicsLayer {
                        alpha = 0.45f
                        compositingStrategy = CompositingStrategy.Offscreen
                    }
                } else {
                    Modifier
                },
            )
            .semantics {
                role = Role.Switch
                toggleableState = ToggleableState(checked)
                if (!enabled) {
                    disabled()
                } else {
                    onClick {
                        val next = !state.effectiveChecked(currentChecked)
                        state.lastDragSide = next
                        state.settle(next)
                        state.ensureRunning(scope)
                        haptics.confirm()
                        currentOnChange(next)
                        true
                    }
                }
            }
            .then(
                if (!enabled) {
                    Modifier
                } else {
                    Modifier.pointerInput(rtl) {
                        val dirSign = if (rtl) -1f else 1f
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (down.isConsumed) return@awaitEachGesture
                            state.held = true
                            state.dragStart = state.pos
                            state.lastDragSide = state.effectiveChecked(currentChecked)
                            state.drag = null
                            state.ensureRunning(scope)
                            val slop = viewConfiguration.touchSlop
                            var dx = 0f
                            var dy = 0f
                            var released = false
                            var dragged = false
                            var cancelled = false
                            try {
                                while (true) {
                                    val e = awaitPointerEvent()
                                    val c = e.changes.firstOrNull { it.id == down.id } ?: break
                                    if (c.isConsumed) {
                                        cancelled = true
                                        break
                                    }
                                    val delta = c.positionChange()
                                    dx += delta.x * dirSign
                                    dy += delta.y
                                    if (state.drag == null) {
                                        if (abs(dy) > slop && abs(dy) > abs(dx)) {
                                            // 纵向滚列表时交给外层，不卡住滚动。
                                            cancelled = true
                                            break
                                        }
                                        if (abs(dx) > slop) {
                                            dx -= sign(dx) * slop
                                            state.drag = 0f
                                            dragged = true
                                        }
                                    }
                                    if (state.drag != null) {
                                        state.drag = dx / travelPx
                                        c.consume()
                                    }
                                    if (!c.pressed) {
                                        val inX = c.position.x in (-slop)..(size.width + slop)
                                        val inY = c.position.y in (-slop)..(size.height + slop)
                                        if (dragged || (inX && inY)) {
                                            c.consume()
                                            released = true
                                        } else {
                                            cancelled = true
                                        }
                                        break
                                    }
                                    if (state.drag == null) {
                                        // 还没拖动时让父级（列表、整行点击）有机会接管。
                                        val finalEvent = awaitPointerEvent(PointerEventPass.Final)
                                        val finalChange = finalEvent.changes.firstOrNull { it.id == down.id }
                                        if (finalChange == null || finalChange.isConsumed) {
                                            cancelled = true
                                            break
                                        }
                                    }
                                }
                            } finally {
                                state.held = false
                                state.drag = null
                            }
                            if (released && !cancelled) {
                                val activeChecked = state.effectiveChecked(currentChecked)
                                val target = if (dragged) {
                                    (state.dragStart + dx / travelPx) > 0.5f
                                } else {
                                    !activeChecked
                                }
                                state.settle(target)
                                state.ensureRunning(scope)
                                if (!dragged) {
                                    state.lastDragSide = target
                                    if (target != activeChecked) haptics.confirm()
                                } else if (state.lastDragSide != target) {
                                    state.lastDragSide = target
                                    haptics.confirm()
                                }
                                if (target != activeChecked) {
                                    currentOnChange(target)
                                }
                            }
                        }
                    }
                },
            )
            .drawBehind {
                val p = state.pos
                val pc = p.coerceIn(0f, 1f)
                val track = lerpColor(uncheckedTrack, checkedTrack, pc)
                drawRoundRect(
                    color = track,
                    topLeft = Offset.Zero,
                    size = size,
                    cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                )
                val k = state.press
                // 速度换算成「每秒移动自身宽度」的倍数，沿运动方向拉长、横向收窄。
                val s = jellyStretch(state.vel * travelPx / thumbWPx) * SwitchGel
                val w = thumbWPx * mixFloat(1f, 1.22f, k) * (1f + abs(s))
                val h = thumbHPx * mixFloat(1f, 1.34f, k) * jellyCrossScale(abs(s))
                val cx = if (layoutDirection == LayoutDirection.Rtl) {
                    size.width - insetPx - thumbWPx / 2f - p * travelPx
                } else {
                    insetPx + thumbWPx / 2f + p * travelPx
                }
                val cy = size.height / 2f
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(cx - w / 2f, cy - h / 2f),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(h / 2f, h / 2f),
                )
            },
    ) {}
}

private val SwitchWidth = 51.dp
private val SwitchHeight = 31.dp
private val SwitchInset = 2.dp
private val SwitchThumbWidth = 27.dp
private val SwitchThumbHeight = 27.dp
private val SwitchTravel = 20.dp
private const val SwitchGel = 0.6f

/**
 * 开关位置（0 = 关，1 = 开，拖出两端可略超出）与按压程度；静止时零常驻协程。
 * 适配 mochi MochiSwitch 的 SwitchState：松手后先朝目标弹，等外部 checked 追上来。
 */
@Stable
private class SwitchState(initial: Float, var checked: Boolean, var haptics: PrismHaptics) {
    var pos by mutableFloatStateOf(initial)
        private set

    var vel by mutableFloatStateOf(0f)
        private set

    var press by mutableFloatStateOf(0f)
        private set

    var held = false
    var reduceMotion = false

    /** 拖动量（以拇指行程为单位）；null = 没在拖。 */
    var drag: Float? = null
    var dragStart = 0f
    var lastDragSide: Boolean = checked

    private var pending: Boolean? = null
    private var pendingFrames = 0
    private var loop: Job? = null

    val hasPending: Boolean get() = pending != null
    val isRunning: Boolean get() = loop?.isActive == true

    fun effectiveChecked(fallback: Boolean): Boolean = pending ?: fallback

    fun restTarget(): Float = if (pending ?: checked) 1f else 0f

    fun syncChecked(newChecked: Boolean) {
        if (checked != newChecked) {
            checked = newChecked
            if (!held) lastDragSide = newChecked
            if (pending == newChecked) {
                pending = null
                pendingFrames = 0
            }
        }
    }

    fun settle(target: Boolean) {
        pending = target
        pendingFrames = 8
    }

    fun ensureRunning(scope: CoroutineScope) {
        if (loop?.isActive == true) return
        loop = scope.launch { runLoop() }
    }

    private fun target(): Float {
        val d = drag
        if (held && d != null) {
            val raw = dragStart + d
            val c = raw.coerceIn(0f, 1f)
            // 拖出两端：被橡皮筋拉住。
            return c + rubberBand(raw - c, 1f, 0.12f)
        }
        if (held) return pos
        val p = pending
        if (p != null) {
            if (p == checked || pendingFrames-- <= 0) pending = null else return if (p) 1f else 0f
        }
        return if (checked) 1f else 0f
    }

    private suspend fun runLoop() {
        val spring = PrismFollowSpring(0.36f, 0.68f)
        val pressSpring = PrismFollowSpring(0.24f, 0.7f)
        spring.snapTo(Offset(pos, 0f))
        pressSpring.snapTo(Offset(press, 0f))
        var side = pos > 0.5f
        var wasDragging = false
        while (true) {
            val isDragging = held && drag != null
            if (isDragging && !wasDragging) side = lastDragSide
            wasDragging = isDragging
            val t = target()
            if (reduceMotion) {
                pos = t
                vel = 0f
                press = if (held) 1f else 0f
                spring.snapTo(Offset(t, 0f))
                pressSpring.snapTo(Offset(press, 0f))
                val now = pos > 0.5f
                if (isDragging && now != side) {
                    lastDragSide = now
                    haptics.tick()
                }
                side = now
                if (!held && pending == null) break
                spring.awaitFrameDelta()
                continue
            }
            if (!held && pending == null &&
                abs(pos - t) < 0.0005f && abs(spring.velocity.x) < 0.005f &&
                press < 0.001f && abs(pressSpring.velocity.x) < 0.01f
            ) {
                pos = t
                vel = 0f
                press = 0f
                break
            }
            val dt = spring.awaitFrameDelta()
            // 拖动时跟得紧；松手后带速度滑过去、有一点回弹。
            spring.response = if (isDragging) 0.12f else 0.36f
            spring.dampingRatio = if (isDragging) 1f else 0.68f
            pos = spring.step(Offset(t, 0f), dt).x
            vel = spring.velocity.x
            press = pressSpring.step(Offset(if (held) 1f else 0f, 0f), dt).x.coerceAtLeast(0f)
            val now = pos > 0.5f
            if (isDragging && now != side) {
                lastDragSide = now
                haptics.tick()
            }
            side = now
        }
    }
}

/** A checkbox the way the design draws a mark: a ring that fills `primary` and takes a check. */
@Composable
fun PrismCheckbox(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = LocalPrismColors.current
    // 填充色与对勾扫掠同源（checked），用 updateTransition 一起推进。
    val transition = updateTransition(targetState = checked, label = "checkbox")
    val fill by transition.animateColor(label = "checkFill") { checked ->
        if (checked) colors.primary else Color.Transparent
    }
    val sweep by transition.animateFloat(
        // 对勾扫掠是落定类变化：Settle 档（280ms 临界阻尼），与填充色同源同步。
        transitionSpec = { PrismMotionTokens.Settle },
        label = "checkSweep",
    ) { checked ->
        if (checked) 1f else 0f
    }
    PrismPressSurface(
        shape = CircleShape,
        modifier = modifier
            .size(24.dp)
            .then(
                if (checked) {
                    Modifier
                } else {
                    Modifier.border(
                        width = 1.5.dp,
                        // mochi 的未选中勾选圈：次要文字色 45%。
                        color = colors.onSurfaceVariant.copy(alpha = if (enabled) 0.45f else 0.25f),
                        shape = CircleShape,
                    )
                },
            ),
        fill = fill,
        enabled = enabled,
        delay = false,
        onClick = { onCheckedChange(!checked) },
    ) {
        if (sweep > 0.1f) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                PrismGlyphs.Check(color = colors.onPrimary.copy(alpha = sweep), size = 16.dp)
            }
        }
    }
}

/** A run of chips, inset like a list. */
@Composable
fun PrismChipRow(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = ListInset.margin()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}
