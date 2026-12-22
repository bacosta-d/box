package com.bacosta.d.box.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * 浮点版加减控件（玻璃 Dock 的参数是小数）。
 *
 * 外观与 [NumberStepper] 一致：值 + 一对 − / + 胶囊按钮，长按连发。
 */
@Composable
fun NumberStepperFloat(
    value: Float,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    step: Float = 1f,
    minValue: Float = 0f,
    maxValue: Float = Float.MAX_VALUE,
    decimals: Int = 0,
    suffix: String = "",
    /** 保留参数：步进器不再有中间的输入框，宽度由值本身决定。 */
    @Suppress("UNUSED_PARAMETER") width: Dp = 72.dp,
) {
    fun format(v: Float): String = when (decimals) {
        0 -> v.roundToInt().toString()
        1 -> String.format(java.util.Locale.US, "%.1f", v)
        else -> String.format(java.util.Locale.US, "%.2f", v)
    }

    StepperCore(
        valueText = format(value),
        canDecrement = value > minValue,
        canIncrement = value < maxValue,
        modifier = modifier,
        suffix = suffix,
        onBump = { sign ->
            val next = (value + sign * step).coerceIn(minValue, maxValue)
            if (next != value) {
                onChange(next)
                true
            } else {
                false
            }
        },
    )
}
