package io.github.prism.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sqrt
import kotlinx.coroutines.channels.Channel

/**
 * Dock 透镜的跟手弹簧（取值与编排按 mochi-compose 的 TabBarState 适配）：
 * - 手指拖分页时透镜用紧弹簧（220 ms / 0.86）贴住原始进度，几乎不滞后；
 * - 松手时把拖动的末速度交给落点弹簧（420 ms / 0.72），带一点果冻过冲滑到落点；
 * - 点 Dock 或外部切 tab 时同一根弹簧从当前位置出发，中途改目标只换目标不改速度；
 * - 减弱动态效果时直接到位；落定后挂起等下一次输入，不空转。
 */
internal class DockLensState(initial: Float) {
    private val wake = Channel<Unit>(Channel.CONFLATED)

    /** 透镜位置（以「第几项」为单位，可带小数）。画 offset 的地方读它。 */
    var pos by mutableFloatStateOf(initial)
        private set

    // feed 喂进来的输入
    private var raw = initial
    private var target = initial
    private var tracking = false
    private var reduce = false

    // 拖动速度：跟手进线的差分做指数平滑，松手时交给落点弹簧
    private var lastRaw = initial
    private var lastRawNanos = 0L
    private var rawVel = 0f

    // 弹簧的位置与速度（项 / 秒）
    private var springPos = initial
    private var springVel = 0f

    /**
     * 每次重组喂入最新输入。tracking 变化时交接弹簧状态：
     * 接手时贴向手指、松手时带末速度进果冻。
     */
    fun feed(raw: Float, target: Float, tracking: Boolean, reduceMotion: Boolean) {
        val now = System.nanoTime()
        if (tracking) {
            if (!this.tracking) {
                springPos = pos
                springVel = 0f
            }
            if (lastRawNanos != 0L) {
                val dt = ((now - lastRawNanos) / 1e9f).coerceAtLeast(1e-3f)
                val v = if (raw != lastRaw) (raw - lastRaw) / dt else 0f
                rawVel = rawVel * 0.6f + v * 0.4f
            }
            lastRaw = raw
            lastRawNanos = now
        } else if (this.tracking) {
            // 松手：带进末速度，从当前位置弹向落点
            springPos = pos
            springVel = rawVel.coerceIn(-MaxReleaseVelocity, MaxReleaseVelocity)
            rawVel = 0f
            lastRawNanos = 0L
        }
        val changed = raw != this.raw || target != this.target ||
            tracking != this.tracking || reduceMotion != this.reduce
        this.raw = raw
        this.target = target
        this.tracking = tracking
        this.reduce = reduceMotion
        if (changed) wake.trySend(Unit)
    }

    /** 逐帧推进透镜；落定后挂起等下一次输入。放在 LaunchedEffect 里跑。 */
    suspend fun run() {
        while (true) {
            wake.receive()
            var last = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                val dt = ((now - last) / 1e9f).coerceIn(0f, 1f / 30f)
                last = now
                if (!advance(dt)) break
            }
        }
    }

    /** 推进一帧；返回 false 表示已落定，外层回到等待。 */
    private fun advance(dt: Float): Boolean {
        if (reduce) {
            pos = target
            springPos = target
            springVel = 0f
            return false
        }
        val atRest: Boolean
        if (tracking) {
            integrate(dt, target = raw, response = FollowResponse, damping = FollowDamping)
            atRest = abs(springPos - raw) < RestEpsilon && abs(springVel) < RestVelocity
        } else {
            integrate(dt, target = target, response = JellyResponse, damping = JellyDamping)
            atRest = abs(springPos - target) < RestEpsilon && abs(springVel) < RestVelocity
        }
        pos = springPos
        return !atRest
    }

    /** 半隐式欧拉积分，480 Hz 子步长，掉帧的大 dt 也稳定。 */
    private fun integrate(dt: Float, target: Float, response: Float, damping: Float) {
        val k = (2.0 * PI / response).let { it * it }.toFloat()
        val c = 2f * damping * sqrt(k)
        val steps = ceil(dt * 480f).toInt().coerceAtLeast(1)
        val h = dt / steps
        repeat(steps) {
            springVel += (-(k * (springPos - target)) - c * springVel) * h
            springPos += springVel * h
        }
    }

    private companion object {
        const val FollowResponse = 0.22f
        const val FollowDamping = 0.86f
        const val JellyResponse = 0.42f
        const val JellyDamping = 0.72f
        const val RestEpsilon = 0.001f
        const val RestVelocity = 0.02f

        /** 限制高速横扫的初速度，落点弹簧追得上。 */
        const val MaxReleaseVelocity = 3.8f
    }
}
