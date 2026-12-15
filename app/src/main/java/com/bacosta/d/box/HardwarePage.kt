package com.bacosta.d.box

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType

private data class SensorRow(val name: String, val vendor: String, val type: Int, val value: String)

private val screenColors = listOf(
    "白色" to Color.White,
    "红色" to Color(0xFFE53935),
    "绿色" to Color(0xFF43A047),
    "蓝色" to Color(0xFF1E88E5),
    "灰色" to Color(0xFF808080),
    "黑色" to Color.Black,
)

/** 传感器类型名。只翻常见的那几种，其余直接显示类型号。 */
private fun sensorTypeName(type: Int): String = when (type) {
    Sensor.TYPE_ACCELEROMETER -> "加速度"
    Sensor.TYPE_GRAVITY -> "重力"
    Sensor.TYPE_GYROSCOPE -> "陀螺仪"
    Sensor.TYPE_LIGHT -> "光线"
    Sensor.TYPE_MAGNETIC_FIELD -> "磁力"
    Sensor.TYPE_ORIENTATION -> "方向"
    Sensor.TYPE_PRESSURE -> "气压"
    Sensor.TYPE_PROXIMITY -> "距离"
    Sensor.TYPE_RELATIVE_HUMIDITY -> "湿度"
    Sensor.TYPE_AMBIENT_TEMPERATURE -> "环境温度"
    Sensor.TYPE_STEP_COUNTER -> "计步"
    Sensor.TYPE_ROTATION_VECTOR -> "旋转矢量"
    else -> "类型 $type"
}

/**
 * 硬件自检：屏幕纯色、触摸画板、传感器实时值。
 *
 * 维修向的只读检查：屏幕和触摸是全屏浮层，点一下换色 / 画一点，
 * 传感器用系统回调实时刷新，不写任何数据。
 */
@Composable
fun HardwarePage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current

    var screenTest by remember { mutableStateOf(false) }
    var touchTest by remember { mutableStateOf(false) }
    var sensorValues by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }

    val sensorManager = remember {
        context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    }
    val sensors = remember(sensorManager) {
        sensorManager?.getSensorList(Sensor.TYPE_ALL).orEmpty()
    }

    DisposableEffect(sensorManager) {
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val value = when (event.sensor.type) {
                    Sensor.TYPE_LIGHT, Sensor.TYPE_PROXIMITY, Sensor.TYPE_PRESSURE,
                    Sensor.TYPE_RELATIVE_HUMIDITY, Sensor.TYPE_AMBIENT_TEMPERATURE,
                    Sensor.TYPE_STEP_COUNTER,
                    -> "%.2f".format(event.values.firstOrNull() ?: 0f)
                    else -> event.values.take(3).joinToString(", ") { "%.2f".format(it) }
                }
                sensorValues = sensorValues + (event.sensor.type to value)
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        sensors.forEach { sensor ->
            runCatching {
                sensorManager?.registerListener(
                    listener,
                    sensor,
                    SensorManager.SENSOR_DELAY_UI,
                )
            }
        }
        onDispose {
            runCatching { sensorManager?.unregisterListener(listener) }
        }
    }

    PrismScaffold(
        title = "硬件自检",
        subtitle = "${sensors.size} 个传感器",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = 40.dp,
            ),
        ) {
            item { PrismSectionHeader("屏幕与触摸", first = true) }
            item {
                PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PrismTonalButton(
                            text = "纯色测试",
                            modifier = Modifier.weight(1f),
                            onClick = { screenTest = true },
                        )
                        PrismTonalButton(
                            text = "触摸画板",
                            modifier = Modifier.weight(1f),
                            onClick = { touchTest = true },
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "纯色页点一下换色，全屏检查坏点与漏光；触摸画板看有没有断触。",
                        style = PrismType.Caption2,
                        color = colors.onSurfaceVariant,
                    )
                }
            }

            item { PrismSectionHeader("传感器", caption = "实时值") }
            if (sensors.isEmpty()) {
                item { BoxEmptyState(title = "读不到传感器", message = "这台设备没有上报传感器列表") }
            } else {
                item {
                    PrismListGroup {
                        sensors.forEachIndexed { index, sensor ->
                            PrismListRow(
                                title = sensor.name,
                                subtitle = "${sensor.vendor} · ${sensorTypeName(sensor.type)}",
                                showDivider = index != sensors.lastIndex,
                                trailing = {
                                    Text(
                                        text = sensorValues[sensor.type] ?: "—",
                                        style = PrismType.Footnote,
                                        color = colors.onSurfaceVariant,
                                    )
                                },
                            )
                        }
                    }
                }
            }

            item {
                PrismListFooter("只读检查，不修改任何硬件设置；屏幕与触摸测试是全屏浮层，点左上角文字退出。")
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (screenTest) {
        var index by remember { mutableIntStateOf(0) }
        Dialog(
            onDismissRequest = { screenTest = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(screenColors[index].second)
                    .clickable { index = (index + 1) % screenColors.size },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "${screenColors[index].first} · 点一下换色\n（点左上角「退出」结束）",
                    style = PrismType.Footnote,
                    color = if (index == 0) Color.Black else Color.White,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = "退出",
                    style = PrismType.FootnoteEmphasized,
                    color = if (index == 0) Color.Black else Color.White,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(24.dp)
                        .clickable { screenTest = false },
                )
            }
        }
    }

    if (touchTest) {
        var points by remember { mutableStateOf<List<Offset>>(emptyList()) }
        Dialog(
            onDismissRequest = { touchTest = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(colors.onSurface.copy(alpha = 0.04f)),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "触摸测试 · ${points.size} 个点",
                        style = PrismType.Caption2,
                        color = colors.onSurface,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrismTonalButton(text = "清除", onClick = { points = emptyList() })
                        PrismButton(text = "退出", onClick = { touchTest = false })
                    }
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(colors.onSurface.copy(alpha = 0.03f))
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                points = points + down.position
                                down.consume()
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull() ?: break
                                    if (!change.pressed) break
                                    points = points + change.position
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        },
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        points.forEach { point ->
                            drawCircle(
                                color = Color(0xFF1E88E5),
                                radius = 12.dp.toPx(),
                                center = point,
                            )
                        }
                    }
                }
            }
        }
    }

}
