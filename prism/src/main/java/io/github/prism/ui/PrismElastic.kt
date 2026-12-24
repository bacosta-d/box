package io.github.prism.ui

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sign

/**
 * 跟手物理工具，全部委托 mochi-compose（Apache-2.0）的 elastic 模块：
 * - [rubberBand]：iOS UIScrollView 的越界阻尼公式（mochi `rubberBand`）；
 * - [PrismFollowSpring]：逐帧积分的跟手弹簧（mochi `MochiFollowSpring`）；
 * - [jellyStretch] / [jellyCrossScale]：按速度沿运动方向拉长、另一轴略收窄的果冻形变（mochi 同值）；
 * - [PrismHaptics]：分段滑选 / 开关切换的轻触与确认反馈（mochi `MochiHaptics`）。
 */

/**
 * iOS UIScrollView 的橡皮筋公式：f(x) = (1 − 1 / (x·c / d + 1))·d，c = 0.55，d 取元素尺寸。
 * 刚拉出去时几乎 1:1 跟手，越远越拉不动；再用 max 做软上限，永远到不了 max。
 *
 * @param overshoot 超出边界的距离（带符号）
 */
internal fun rubberBand(overshoot: Float, dimension: Float, max: Float): Float =
    ui.feice.mochi.effect.elastic.rubberBand(overshoot, dimension, max)

/**
 * 二维跟手弹簧，按实际帧间隔做 240Hz 子步长积分，目标可以每帧变化且速度连续。
 * 直接复用 mochi 的 [ui.feice.mochi.effect.elastic.MochiFollowSpring]。
 *
 * @param response 响应时间（秒），越小越快
 * @param dampingRatio 阻尼比，1 = 不回弹，< 1 有过冲
 */
@Stable
internal class PrismFollowSpring(
    response: Float,
    dampingRatio: Float,
) {
    private val delegate = ui.feice.mochi.effect.elastic.MochiFollowSpring(response, dampingRatio)

    var response: Float
        get() = delegate.response
        set(value) { delegate.response = value }

    var dampingRatio: Float
        get() = delegate.dampingRatio
        set(value) { delegate.dampingRatio = value }

    val value: Offset get() = delegate.value
    val velocity: Offset get() = delegate.velocity

    /** 直接跳到 [target] 并清零速度；下一帧重新计时。 */
    fun snapTo(target: Offset) {
        delegate.snapTo(target)
    }

    /** 往 [target] 积分 [dt] 秒。 */
    fun step(target: Offset, dt: Float): Offset = delegate.step(target, dt)

    /** 等下一帧，返回距上一帧的秒数（第一帧按 120Hz，最长按 20Hz 截断）。 */
    suspend fun awaitFrameDelta(): Float = delegate.awaitFrameDelta()
}

/** 按速度（每秒移动「自身尺寸」的倍数）算果冻拉伸量：正 = 拉长，负 = 压扁，已限幅。 */
internal fun jellyStretch(velocity: Float): Float =
    ui.feice.mochi.effect.elastic.jellyStretch(velocity)

/** 沿运动方向拉长 [stretch] 时，另一轴的缩放（体积近似守恒）。 */
internal fun jellyCrossScale(stretch: Float): Float =
    ui.feice.mochi.effect.elastic.jellyCrossScale(stretch)

/** 以矩形中心为轴缩放。 */
internal fun Rect.scaleAround(sx: Float, sy: Float): Rect {
    val c = center
    val hw = width * sx / 2f
    val hh = height * sy / 2f
    return Rect(c.x - hw, c.y - hh, c.x + hw, c.y + hh)
}

/** 平滑阶跃，用于越界/拖尾位移的连续插值。 */
internal fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    if (edge0 == edge1) return if (x < edge0) 0f else 1f
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** 轻触与确认触感，间隔 24ms 节流（与 mochi MochiHaptics 同值）。 */
@Stable
internal class PrismHaptics(private val feedback: HapticFeedback?) {
    private var lastTickAt = 0L

    /** 滑过刻度 / 点选分段时的轻反馈。 */
    fun tick() {
        val now = SystemClock.uptimeMillis()
        if (now - lastTickAt < TickGapMillis) return
        lastTickAt = now
        feedback?.performHapticFeedback(HapticFeedbackType.SegmentTick)
    }

    /** 开关状态切换、拖动越过中线时的确认反馈。 */
    fun confirm() {
        feedback?.performHapticFeedback(HapticFeedbackType.Confirm)
    }

    private companion object {
        const val TickGapMillis = 24L
    }
}

@Composable
internal fun rememberPrismHaptics(): PrismHaptics {
    val feedback = LocalHapticFeedback.current
    return remember(feedback) { PrismHaptics(feedback) }
}
