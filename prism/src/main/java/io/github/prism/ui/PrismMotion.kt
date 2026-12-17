package io.github.prism.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.IntOffset

/**
 * `prism_ui/lib/motion.dart` + `page_transition.dart` 的 Compose 侧取值。
 *
 * 原始实现：页面推入是 300 ms 临界阻尼弹簧（初速 9 倍距离/秒），被覆盖的页面
 * 压暗 10~15%；Tab 切换是 220 ms `easeInOut` 淡入。这里保留同样的时间与曲线，
 * 位移量按手机屏宽收到 1/3，避免整屏硬滑。
 */
object PrismEasing {
    /** Strong ease-out for enters and press feedback: instant response, gentle settle. */
    val Out = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)

    /** Strong ease-in-out for on-screen movement. */
    val InOut = CubicBezierEasing(0.77f, 0f, 0.175f, 1f)

    /** iOS-like drawer curve. */
    val Drawer = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)
}

object PrismMotion {

    /** 页面推入 / 弹出的弹簧时间（临界阻尼，无回弹）。 */
    const val pagePushMs = 300

    /** Tab 切换时长：短于 300ms，退出比进入更快。 */
    const val tabFadeMs = 220
    const val tabEnterMs = 240
    const val tabExitMs = 160

    /** 按压状态层的显形延迟：滚动容器里先等 150 ms，避免一滑动满屏泛白。 */
    const val pressRevealDelayMs = 150L

    /** 页面横向位移的弹簧，临界阻尼，约 300 ms 收敛。 */
    val pageSlide: FiniteAnimationSpec<IntOffset> =
        spring(dampingRatio = 1f, stiffness = 380f)

    /** 页面推入时的淡入；退出更快，避免两层文字叠在一起。 */
    val pageFadeIn: FiniteAnimationSpec<Float> = tween(durationMillis = 200)
    val pageFadeOut: FiniteAnimationSpec<Float> = tween(durationMillis = 140)

    /** Tab 切换 / 滚动定位：用明确的 ease-out，不用带弹性的默认弹簧。 */
    val tabScroll: FiniteAnimationSpec<Float> =
        tween(durationMillis = tabEnterMs, easing = PrismEasing.Out)

    /** 小控件状态切换（chip 选中、开关轨道等）的统一时长曲线。 */
    val controlChange: FiniteAnimationSpec<Float> =
        tween(durationMillis = 160, easing = PrismEasing.Out)

    /** 一处壳子的一句话说明：这是页面推入，还是返回。 */
    fun <S> AnimatedContentTransitionScope<S>.prismPagePush(
        forward: Boolean,
        fraction: Float = 0.3f,
    ): ContentTransform {
        val enter = slideInHorizontally(pageSlide) { full ->
            ((full * fraction).toInt()) * if (forward) 1 else -1
        } + fadeIn(pageFadeIn)
        val exit = slideOutHorizontally(pageSlide) { full ->
            ((full * fraction * 0.5f).toInt()) * if (forward) -1 else 1
        } + fadeOut(pageFadeOut)
        return enter togetherWith exit
    }
}
