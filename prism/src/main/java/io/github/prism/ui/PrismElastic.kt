package io.github.prism.ui

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sign

/**
 * 跟手物理工具，取值与公式按 mochi-compose（Apache-2.0）的 elastic 模块适配：
 * - [rubberBand]：iOS UIScrollView 的越界阻尼公式，拖出边界越远越拉不动；
 * - [PrismFollowSpring]：逐帧积分的跟手弹簧，目标每帧变化也能连续跟手、不重启动画；
 * - [jellyStretch] / [jellyCrossScale]：按速度沿运动方向拉长、另一轴略收窄的果冻形变；
 * - [PrismHaptics]：分段滑选 / 开关切换的轻触与确认反馈。
 */

/**
 * iOS UIScrollView 的橡皮筋公式：f(x) = (1 − 1 / (x·c / d + 1))·d，c = 0.55，d 取元素尺寸。
 * 刚拉出去时几乎 1:1 跟手，越远越拉不动；再用 max 做软上限，永远到不了 max。
 *
 * @param overshoot 超出边界的距离（带符号）
 */
internal fun rubberBand(overshoot: Float, dimension: Float, max: Float): Float {
    if (max <= 0f || dimension <= 0f || overshoot == 0f) return 0f
    val f = (1f - 1f / (abs(overshoot) * 0.55f / dimension + 1f)) * dimension
    return sign(overshoot) * f / (1f + f / max)
}

/**
 * 二维跟手弹簧，按实际帧间隔做 240Hz 子步长积分，目标可以每帧变化且速度连续。
 *
 * @param response 响应时间（秒），越小越快
 * @param dampingRatio 阻尼比，1 = 不回弹，< 1 有过冲
 */
@Stable
internal class PrismFollowSpring(
    var response: Float,
    var dampingRatio: Float,
) {
    var value: Offset = Offset.Zero
        private set

    var velocity: Offset = Offset.Zero
        private set

    private var lastNanos = 0L

    /** 直接跳到 [target] 并清零速度；下一帧重新计时。 */
    fun snapTo(target: Offset) {
        value = target
        velocity = Offset.Zero
        lastNanos = 0L
    }

    /** 往 [target] 积分 [dt] 秒。 */
    fun step(target: Offset, dt: Float): Offset {
        val omega = (2f * PI.toFloat()) / response
        val zeta = dampingRatio
        var x = value
        var v = velocity
        val steps = (dt / (1f / 240f)).toInt().coerceAtLeast(1)
        val h = dt / steps
        repeat(steps) {
            val a = (target - x) * (omega * omega) - v * (2f * zeta * omega)
            v += a * h
            x += v * h
        }
        value = x
        velocity = v
        return x
    }

    /** 等下一帧，返回距上一帧的秒数（第一帧按 120Hz，最长按 20Hz 截断）。 */
    suspend fun awaitFrameDelta(): Float = withFrameNanos { now ->
        val dt = if (lastNanos == 0L) 1f / 120f else ((now - lastNanos) / 1e9f).coerceIn(0f, 1f / 20f)
        lastNanos = now
        dt
    }
}

/** 按速度（每秒移动「自身尺寸」的倍数）算果冻拉伸量：正 = 拉长，负 = 压扁，已限幅。 */
internal fun jellyStretch(velocity: Float): Float = (velocity * 0.045f).coerceIn(-0.10f, 0.16f)

/** 沿运动方向拉长 [stretch] 时，另一轴的缩放（体积近似守恒）。 */
internal fun jellyCrossScale(stretch: Float): Float = 1f / (1f + stretch * 0.6f)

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
