package io.github.prism.ui

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import kotlin.math.PI

/**
 * 动效参数按 mochi-compose（github.com/feice11/mochi-compose，Apache-2.0）的
 * Motion Tokens 重构：用 SwiftUI 的「时长 + 回弹」写弹簧，刚度 k = (2π / duration)²、
 * 阻尼比 = 1 − bounce；同一次变化里的参与者从同一档里挑参数，才会同时起步、同时停。
 *
 * 位置 / 尺寸走弹簧档，透明度不跟弹簧：[PrismMotionTokens.Fade]（150ms 淡入）与
 * [PrismMotionTokens.FadeOut]（120ms 淡出）两个短时长缓动——东西看清了还在落位，
 * 不拖泥带水。页面推入沿用 mochi 的 IosCover 取值（400ms 临界阻尼），被覆盖的页面
 * 横向让位并更快淡出，避免两层文字叠在一起。
 */

/** 用「时长（毫秒）+ 回弹」写弹簧（SwiftUI 的 Spring(duration:bounce:)）。 */
fun <T> prismSpring(
    durationMillis: Int,
    bounce: Double = 0.0,
    visibilityThreshold: T? = null,
): SpringSpec<T> {
    val d = durationMillis / 1000.0
    val stiffness = (2.0 * PI / d).let { it * it }.toFloat()
    val damping = if (bounce >= 0) (1.0 - bounce).toFloat() else (1.0 / (1.0 + bounce)).toFloat()
    return spring(dampingRatio = damping, stiffness = stiffness, visibilityThreshold = visibilityThreshold)
}

/**
 * prism 的动效档位，取值对应 mochi 的 MochiMotionTokens：
 * 同一次变化里的参与者用同一档（页面推入全走 [Page]，按压全走 Press 两档）。
 */
object PrismMotionTokens {
    /** 页面级：推入、tab 切换、进度值。临界阻尼，400 ms（mochi 的 IosCover）。 */
    val Page: SpringSpec<Float> = prismSpring(400, visibilityThreshold = 0.0005f)

    /** 浮层出现：面板升起、弹层。420 ms，阻尼比 0.86（约 1% 的过冲）。 */
    val Present: SpringSpec<Float> = prismSpring(420, 0.14, visibilityThreshold = 0.0005f)

    /** 控件位移：开关滑块这类小位移。340 ms，阻尼比 0.86。 */
    val Control: SpringSpec<Float> = prismSpring(340, 0.14, visibilityThreshold = 0.0005f)

    /** 收起与落定：勾选扫掠这类状态变化。临界阻尼，280 ms。 */
    val Settle: SpringSpec<Float> = prismSpring(280, visibilityThreshold = 0.0005f)

    /** 快速收束：短距离退场。临界阻尼，160 ms。 */
    val QuickSettle: SpringSpec<Float> = prismSpring(160, visibilityThreshold = 0.0005f)

    /** 按下：稳稳压下去。220 ms，阻尼比 0.62。 */
    val PressDown: SpringSpec<Float> = prismSpring(220, 0.38, visibilityThreshold = 0.0005f)

    /** 松开：带回弹地回到原样。380 ms，阻尼比 0.62。 */
    val PressRelease: SpringSpec<Float> = prismSpring(380, 0.38, visibilityThreshold = 0.0005f)

    /** 透明度淡入：150 ms，不跟弹簧。 */
    val Fade: TweenSpec<Float> = tween(durationMillis = 150, easing = FastOutSlowInEasing)

    /** 透明度淡出：120 ms，比淡入短，旧内容先让开。 */
    val FadeOut: TweenSpec<Float> = tween(durationMillis = 120, easing = FastOutLinearInEasing)

    /** Dock 透镜落点的果冻弹簧：420 ms，阻尼比 0.72，到位带一点过冲。 */
    val dockJelly: SpringSpec<Float> = prismSpring(420, 0.28, visibilityThreshold = 0.0005f)

    /** Dock 透镜跟手的紧弹簧：220 ms，阻尼比 0.86，几乎不滞后。 */
    val dockFollow: SpringSpec<Float> = prismSpring(220, 0.14, visibilityThreshold = 0.0005f)
}

object PrismEasing {
    /** Strong ease-out for enters and press feedback: instant response, gentle settle. */
    val Out = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)

    /** Strong ease-in-out for on-screen movement. */
    val InOut = CubicBezierEasing(0.77f, 0f, 0.175f, 1f)

    /** iOS-like drawer curve. */
    val Drawer = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)
}

object PrismMotion {

    /** 页面推入 / 弹出的弹簧时间（mochi 的 IosCover：400 ms 临界阻尼）。 */
    const val pagePushMs = 400

    /** Tab 切换时长：页面弹簧一档，淡出更快。 */
    const val tabEnterMs = 400
    const val tabExitMs = 120
    const val tabFadeMs = 120

    /** 按压状态层的显形延迟：滚动容器里先等 60 ms，避免一滑动满屏泛白（PrismPress 同值）。 */
    const val pressRevealDelayMs = 60L

    /** 页面横向位移的弹簧：IosCover 一档，临界阻尼 400 ms。 */
    val pageSlide: FiniteAnimationSpec<IntOffset> = prismSpring(pagePushMs)

    /** 页面推入时的淡入；退出更快，避免两层文字叠在一起。 */
    val pageFadeIn: FiniteAnimationSpec<Float> = PrismMotionTokens.Fade
    val pageFadeOut: FiniteAnimationSpec<Float> = PrismMotionTokens.FadeOut

    /** Tab 切换 / 滚动定位：页面弹簧一档，临界阻尼。 */
    val tabScroll: FiniteAnimationSpec<Float> = PrismMotionTokens.Page

    /** 小控件状态切换的统一档位（开关滑块等）。 */
    val controlChange: FiniteAnimationSpec<Float> = PrismMotionTokens.Control

    /**
     * 一处壳子的一句话说明：这是页面推入，还是返回。
     *
     * 几何按 mochi 的 `IosPush`：新页从侧边 30% 屏宽处滑入覆盖（mochi 的
     * `SlideUnderShift = 0.3`），被覆盖的旧页同步向反方向退让 30% 屏宽并更快淡出，
     * 避免两层文字叠在一起。滑块用 IosCover 一档的 400ms 临界阻尼弹簧。
     * [reduceMotion] 为 true 时全部直接到位（跟随系统的「减弱动态效果」）。
     */
    fun <S> AnimatedContentTransitionScope<S>.prismPagePush(
        forward: Boolean,
        fraction: Float = 0.3f,
        reduceMotion: Boolean = false,
    ): ContentTransform {
        if (reduceMotion) {
            return fadeIn(tween(0)) togetherWith fadeOut(tween(0))
        }
        val enter = slideInHorizontally(pageSlide) { full ->
            ((full * fraction).toInt()) * if (forward) 1 else -1
        } + fadeIn(pageFadeIn)
        val exit = slideOutHorizontally(pageSlide) { full ->
            ((full * fraction).toInt()) * if (forward) -1 else 1
        } + fadeOut(pageFadeOut)
        return enter togetherWith exit
    }
}

/** 系统把动画缩放关成 0（开发者选项「减弱动态效果」）时，prism 的动效直接到位。 */
fun prismSystemMotionDisabled(context: Context): Boolean =
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    ) == 0f

/** 现在要不要减弱动态效果：实时跟随系统的动画缩放开关。 */
@Composable
fun prismReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember { prismSystemMotionDisabled(context) }
}
