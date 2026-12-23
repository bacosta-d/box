package com.bacosta.d.box

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import android.appwidget.AppWidgetManager
import com.bacosta.d.box.widget.HomeWidgetConfig
import com.bacosta.d.box.widget.HomeWidgetProvider
import com.bacosta.d.box.widget.HomeWidgetStore
import com.bacosta.d.box.widget.WidgetCardContent
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismColorStyle
import io.github.prism.ui.PrismPalettes
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismSwitch
import io.github.prism.ui.PrismTheme
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import io.github.prism.ui.isSystemInDarkThemeCompat

/**
 * 添加 / 编辑桌面小部件的配置页。
 *
 * 从启动器「添加小部件」进入时带 `EXTRA_APPWIDGET_ID`，点「完成」才真正落配置；
 * 从小部件右上角编辑按钮进入时不带 id，按默认值新建一个。
 */
class HomeWidgetConfigActivity : FragmentActivity() {

    companion object {
        /** 工具页「新建」时保存的预设配置，启动器绑定新 id 后自动套用。 */
        const val PRESET_ID = -1

        /** 工具页「添加小部件」进入时置 true：每次都从默认配置开始。 */
        const val EXTRA_NEW = "new_widget"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 配置页没确认就退出时必须回 RESULT_CANCELED，否则启动器会一直等结果
        setResult(Activity.RESULT_CANCELED)
        enableEdgeToEdge()
        val initialId = intent?.getIntExtra(
            android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID,
            android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID
        runCatching {
            setContent {
                val prefs = remember { BoxPrefs(applicationContext) }
                val dark = when (prefs.themeMode) {
                    ThemeMode.System -> isSystemInDarkThemeCompat()
                    ThemeMode.Light -> false
                    ThemeMode.Dark -> true
                }
                PrismTheme(
                    palette = PrismPalettes.all[prefs.paletteIndex.coerceIn(0, PrismPalettes.all.lastIndex)],
                    dark = dark,
                    pureBlack = prefs.pureBlack,
                    seed = prefs.customSeed.takeIf { it != 0 }?.let { androidx.compose.ui.graphics.Color(it) },
                    style = PrismColorStyle.entries[prefs.colorStyle.coerceIn(0, PrismColorStyle.entries.lastIndex)],
                ) {
                    HomeWidgetConfigScreen(
                        initialId = initialId,
                        onDone = { config, id ->
                            finishWithConfig(config, id)
                        },
                        onCancel = { finish() },
                    )
                }
            }
        }.onFailure { e ->
            android.util.Log.e("HomeWidget", "config screen failed", e)
            toast(this, "配置页加载失败：${e.message ?: e.javaClass.simpleName}")
            finish()
        }
    }

    private fun finishWithConfig(config: HomeWidgetConfig, id: Int) {
        val manager = android.appwidget.AppWidgetManager.getInstance(this)
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) {
            // 从工具页「新建」进入：没有启动器分配的 id。
            // 保存预设并走系统标准的置顶请求，启动器弹确认框后新 id 会回调 onEnabled/onUpdate。
            HomeWidgetStore.save(this, PRESET_ID, config)
            val pinned = HomeWidgetStore.requestPin(this, config)
            if (!pinned) {
                toast(this, "当前桌面不支持直接添加，请在桌面长按空白处 → 小部件 里添加「面板卡片」")
            }
            setResult(Activity.RESULT_CANCELED)
            finish()
            return
        }
        if (id == 0) {
            finish()
            return
        }
        // 启动器「添加小部件」进入：已经分配了 id，直接保存并渲染，再返回 RESULT_OK。
        HomeWidgetStore.save(this, id, config)
        com.bacosta.d.box.widget.HomeWidgetRenderer.render(this, manager, id)
        val result = Intent().putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        setResult(Activity.RESULT_OK, result)
        finish()
    }
}

@Composable
private fun HomeWidgetConfigScreen(
    initialId: Int,
    onDone: (HomeWidgetConfig, Int) -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember { BoxPrefs(context) }
    val existing = remember {
        when {
            initialId != android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID ->
                HomeWidgetStore.load(context, initialId)
            else -> HomeWidgetConfig()
        }
    }
    var card by remember { mutableStateOf(existing.card) }
    var cols by remember { mutableIntStateOf(existing.cols) }
    var rows by remember { mutableIntStateOf(existing.rows) }
    var glass by remember { mutableStateOf(existing.glass) }
    var radius by remember { mutableIntStateOf(existing.radiusDp) }

    PrismScaffold(
        title = "桌面小部件",
        subtitle = "液态玻璃 · 自定义尺寸与卡片内容",
        leading = { BoxBackGlyph() },
        leadingOnClick = onCancel,
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = padding.calculateTopPadding())
                .padding(horizontal = 16.dp),
        ) {
            // 实时预览：按实际小部件比例（cols*70dp × rows*56dp）缩放铺满宽度
            val density = context.resources.displayMetrics.density
            val widgetW = cols * 70 * density
            val widgetH = rows * 56 * density
            BoxWithConstraints(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
            ) {
                val previewHeight = (maxWidth.value * widgetH / widgetW).dp.coerceIn(96.dp, 300.dp)
                Box(Modifier.fillMaxWidth().height(previewHeight)) {
                    WidgetCardContent(
                        config = HomeWidgetConfig(card, cols, rows, glass, radius),
                        widthPx = widgetW.toInt(),
                        heightPx = widgetH.toInt(),
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            PrismSectionHeader(title = "卡片内容", first = true)
            Spacer(Modifier.height(8.dp))
            CardPicker(selected = card, onSelect = { card = it })

            Spacer(Modifier.height(20.dp))
            PrismSectionHeader(title = "尺寸")
            Spacer(Modifier.height(8.dp))
            SpanPicker(label = "宽度（列）", value = cols, range = HomeWidgetStore.MIN_SPAN..HomeWidgetStore.MAX_SPAN, onPick = { cols = it })
            Spacer(Modifier.height(10.dp))
            SpanPicker(label = "高度（行）", value = rows, range = HomeWidgetStore.MIN_SPAN..HomeWidgetStore.MAX_SPAN, onPick = { rows = it })

            Spacer(Modifier.height(20.dp))
            PrismSectionHeader(title = "外观")
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("液态玻璃", style = PrismType.Body)
                    Text(
                        "半透明玻璃底、高光与亮边",
                        style = PrismType.Caption1,
                        color = LocalPrismColors.current.onSurfaceVariant,
                    )
                }
                PrismSwitch(checked = glass, onCheckedChange = { glass = it })
            }
            SpanPicker(
                label = "圆角（dp）",
                value = radius,
                range = 8..40,
                step = 4,
                onPick = { radius = it },
            )

            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxWidth()) {
                PrismTonalButton(
                    text = "取消",
                    onClick = onCancel,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                PrismButton(
                    text = "完成",
                    onClick = { onDone(HomeWidgetConfig(card, cols, rows, glass, radius), initialId) },
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun CardPicker(selected: DashboardWidget, onSelect: (DashboardWidget) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        DashboardWidget.entries.chunked(3).forEach { rowItems ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
            ) {
                rowItems.forEach { widget ->
                    PrismChip(
                        text = widget.title,
                        selected = widget == selected,
                        onClick = { onSelect(widget) },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun SpanPicker(
    label: String,
    value: Int,
    range: IntRange,
    step: Int = 1,
    onPick: (Int) -> Unit,
) {
    val colors = LocalPrismColors.current
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(
            text = "$label：$value",
            style = PrismType.FootnoteEmphasized,
            color = colors.onSurface,
        )
        Spacer(Modifier.height(6.dp))
        val values = range.step(step).toList()
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
        ) {
            values.forEach { v ->
                PrismChip(
                    text = v.toString(),
                    selected = v == value,
                    onClick = { onPick(v) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

private fun IntRange.step(step: Int): List<Int> {
    val out = mutableListOf<Int>()
    var v = first
    while (v <= last) {
        out += v
        v += step
    }
    return out
}
