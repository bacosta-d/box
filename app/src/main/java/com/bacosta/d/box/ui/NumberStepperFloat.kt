package com.bacosta.d.box.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.LocalPrismSurface
import io.github.prism.ui.PrismType
import io.github.prism.ui.squircle
import kotlin.math.roundToInt

/**
 * 浮点版加减控件（玻璃 Dock 的参数是小数）。
 *
 * 外观与 [NumberStepper] 一致：减号 / 可键入的数值 / 加号。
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
    width: Dp = 72.dp,
) {
    val colors = LocalPrismColors.current
    val level = LocalPrismSurface.current.next

    fun bump(delta: Float) {
        onChange((value + delta).coerceIn(minValue, maxValue))
    }

    fun format(v: Float): String = when (decimals) {
        0 -> v.roundToInt().toString()
        1 -> String.format(java.util.Locale.US, "%.1f", v)
        else -> String.format(java.util.Locale.US, "%.2f", v)
    }

    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        StepperButtonFloat(
            glyph = { Icon(Icons.Rounded.Remove, null, Modifier.size(18.dp)) },
            enabled = value > minValue,
            onClick = { bump(-step) },
        )
        var text by remember(value, decimals) { mutableStateOf(format(value)) }
        Box(
            Modifier
                .width(width)
                .height(34.dp)
                .clip(squircle(8.dp))
                .background(level.colorOf(colors)),
            contentAlignment = Alignment.Center,
        ) {
            BasicTextField(
                value = text,
                onValueChange = { raw ->
                    val cleaned = raw.filter { it.isDigit() || it == '.' || it == '-' }
                    text = cleaned
                    cleaned.toFloatOrNull()?.let {
                        onChange(it.coerceIn(minValue, maxValue))
                    }
                },
                singleLine = true,
                textStyle = PrismType.Body.copy(color = colors.onSurface, textAlign = TextAlign.Center),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Done,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        StepperButtonFloat(
            glyph = { Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)) },
            enabled = value < maxValue,
            onClick = { bump(step) },
        )
        if (suffix.isNotEmpty()) {
            androidx.compose.material3.Text(
                text = suffix,
                style = PrismType.Footnote,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StepperButtonFloat(
    glyph: @Composable () -> Unit,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalPrismColors.current
    PrismPressSurface(
        shape = squircle(PrismCorners.sm),
        modifier = Modifier.size(34.dp),
        fill = if (enabled) colors.onSurface.copy(alpha = 0.08f)
        else colors.onSurface.copy(alpha = 0.04f),
        enabled = enabled,
        delay = false,
        pressScale = 0.9f,
        onClick = onClick,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides
                if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.38f),
        ) {
            glyph()
        }
        }
    }
}
