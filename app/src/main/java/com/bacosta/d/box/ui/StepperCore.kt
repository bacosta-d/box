package com.bacosta.d.box.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.PrismType
import io.github.prism.ui.tabular
import io.github.prism.ui.prismGlassCapsule
import kotlin.math.max
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 步进器的共享实现（mochi 的 MochiStepper 布局）：值（[PrismType.Body] 表格数字）
 * + 可选后缀 + 12 dp 间距 + 两枚 46 × 34 的 Tonal 胶囊按钮（彼此挨着，间距 2）。
 *
 * [onBump] 传入正负号，返回值表示值是否真的变了：没变（到边界）就停住。
 */
@Composable
internal fun StepperCore(
    valueText: String,
    canDecrement: Boolean,
    canIncrement: Boolean,
    onBump: (Int) -> Boolean,
    modifier: Modifier = Modifier,
    suffix: String = "",
) {
    val colors = LocalPrismColors.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = valueText,
            style = PrismType.Body.tabular(),
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            softWrap = false,
        )
        if (suffix.isNotEmpty()) {
            Spacer(Modifier.width(4.dp))
            Text(text = suffix, style = PrismType.Footnote, color = colors.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            StepperHalf(enabled = canDecrement, plus = false, bump = { onBump(-1) })
            StepperHalf(enabled = canIncrement, plus = true, bump = { onBump(1) })
        }
    }
}

/** 步进器的一枚 − / + 胶囊按钮：按住连发，到边界变灰并停止。 */
@Composable
private fun StepperHalf(
    enabled: Boolean,
    plus: Boolean,
    bump: () -> Boolean,
) {
    val colors = LocalPrismColors.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val currentBump by rememberUpdatedState(bump)
    val currentHaptics by rememberUpdatedState(haptics)
    // 按住连发时，松手那一下的 onClick 不再多加一次。
    val held = remember { booleanArrayOf(false) }
    // 只旁观、不消费：按钮自己的按压、放大照常；外层列表接管滚动时停止连发。
    val repeatModifier = if (enabled) {
        Modifier.pointerInput(Unit) {
            val slop = viewConfiguration.touchSlop
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                held[0] = false
                val job = scope.launch {
                    delay(RepeatDelay)
                    held[0] = true
                    var interval = RepeatStart
                    while (true) {
                        if (!currentBump()) break
                        currentHaptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        delay(interval.toLong())
                        interval = max(RepeatMin, interval * 0.86f)
                    }
                }
                try {
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        if ((ch.position - down.position).getDistance() > slop) break
                        val final = awaitPointerEvent(PointerEventPass.Final)
                        val finalChange = final.changes.firstOrNull { it.id == down.id } ?: break
                        if (!finalChange.pressed || finalChange.isConsumed) break
                    }
                } finally {
                    // 到达边界变灰会重启 pointerInput，不能把连发留在后台。
                    job.cancel()
                }
            }
        }
    } else {
        Modifier
    }

    PrismPressSurface(
        shape = CircleShape,
        modifier = Modifier
            .size(width = StepperButtonWidth, height = StepperButtonHeight)
            .prismGlassCapsule(alpha = if (enabled) 1f else 0.5f)
            .then(repeatModifier),
        enabled = enabled,
        delay = false,
        pressScale = 1.06f,
        onClick = {
            if (!held[0] && currentBump()) {
                currentHaptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            }
        },
    ) {
        val tint = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.38f)
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val r = 6.5.dp.toPx()
                    val w = 1.8.dp.toPx()
                    drawLine(tint, c - Offset(r, 0f), c + Offset(r, 0f), w, StrokeCap.Round)
                    if (plus) drawLine(tint, c - Offset(0f, r), c + Offset(0f, r), w, StrokeCap.Round)
                },
        )
    }
}

/** 一枚步进按钮的尺寸（mochi 的 MochiStepper：46 × 34）。 */
private val StepperButtonWidth = 46.dp
private val StepperButtonHeight = 34.dp

/** 按住多久开始连发（ms） */
private const val RepeatDelay = 500L

/** 连发的起始间隔和最短间隔（ms），每一下间隔 × 0.86 */
private const val RepeatStart = 180f
private const val RepeatMin = 40f
