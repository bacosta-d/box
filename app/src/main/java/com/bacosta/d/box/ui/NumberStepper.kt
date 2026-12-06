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
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.LocalPrismSurface
import io.github.prism.ui.PrismType
import io.github.prism.ui.squircle

/**
 * 数值加减控件：减号 / 可键入的数值 / 加号。
 *
 * 氢壁纸与玻璃 Dock 共用这一个控件：比滑动条更适合精调数值，
 * 也能直接键入精确值。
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
    width: androidx.compose.ui.unit.Dp = 72.dp,
) {
    val colors = LocalPrismColors.current
    val level = LocalPrismSurface.current.next

    fun bump(delta: Int) {
        onChange((value + delta).coerceIn(minValue, maxValue))
    }

    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        StepperButton(
            glyph = { Icon(Icons.Rounded.Remove, null, Modifier.size(18.dp)) },
            enabled = value > minValue,
            onClick = { bump(-step) },
        )
        // 数值可直接键入
        var text by remember(value) { mutableStateOf(value.toString()) }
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
                    val digits = raw.filter { it.isDigit() || it == '-' }
                    text = digits
                    digits.toIntOrNull()?.let {
                        onChange(it.coerceIn(minValue, maxValue))
                    }
                },
                singleLine = true,
                textStyle = PrismType.Body.copy(color = colors.onSurface, textAlign = TextAlign.Center),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        StepperButton(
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

/** 步进器两侧的小圆按钮。 */
@Composable
private fun StepperButton(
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
