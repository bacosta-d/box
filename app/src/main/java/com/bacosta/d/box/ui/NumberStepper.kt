package com.bacosta.d.box.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * 数值加减控件（iOS 的 UIStepper，mochi 的 MochiStepper）：左边是当前值，
 * 右边一对挨着的 − / + 胶囊按钮。
 *
 * 氢壁纸与玻璃 Dock 共用这一个控件：
 * - 点一下加减 [step]，每一下轻震；
 * - 按住不放：0.5 秒后开始连续加减，越按越快（和 iOS 一样）；
 * - 到了边界对应的按钮变灰、停止连发并释放按压形变。
 */
@Composable
fun NumberStepper(
    value: Int,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    step: Int = 1,
    minValue: Int = 0,
    maxValue: Int = Int.MAX_VALUE,
    suffix: String = "",
) {
    StepperCore(
        valueText = value.toString(),
        canDecrement = value > minValue,
        canIncrement = value < maxValue,
        modifier = modifier,
        suffix = suffix,
        onBump = { sign ->
            val next = (value.toLong() + sign.toLong() * step)
                .coerceIn(minValue.toLong(), maxValue.toLong()).toInt()
            if (next != value) {
                onChange(next)
                true
            } else {
                false
            }
        },
    )
}
