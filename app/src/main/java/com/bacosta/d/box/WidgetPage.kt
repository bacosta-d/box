package com.bacosta.d.box

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.widget.HomeWidgetConfig
import com.bacosta.d.box.widget.HomeWidgetStore
import com.bacosta.d.box.widget.HomeWidgetProvider
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType

/**
 * 工具箱里的「桌面小部件」工具页：查看已放置的小部件、直接编辑配置，
 * 或进入配置页新建一张。
 */
@Composable
fun WidgetPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    var ids by remember { mutableStateOf(HomeWidgetStore.ids(context)) }
    var editingId by remember { mutableStateOf<Int?>(null) }
    var deletingId by remember { mutableStateOf<Int?>(null) }
    var tick by remember { mutableIntStateOf(0) }

    // 回到本页、或从桌面确认添加后，重新读取已放置的小部件列表
    androidx.compose.runtime.LaunchedEffect(tick) {
        ids = HomeWidgetStore.ids(context)
    }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) tick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (deletingId != null) {
        val id = deletingId!!
        io.github.prism.ui.PrismAlert(
            title = "移除此小部件？",
            message = "会从桌面移除这个 ${HomeWidgetStore.load(context, id).card.title} 小部件。",
            onDismiss = { deletingId = null },
            confirmText = "移除",
            destructive = true,
            onConfirm = {
                HomeWidgetStore.remove(context, id)
                deletingId = null
                ids = HomeWidgetStore.ids(context)
            },
        )
    }

    if (editingId != null) {
        HomeWidgetConfigDialog(
            id = editingId!!,
            onDismiss = { editingId = null },
            onSaved = {
                editingId = null
                ids = HomeWidgetStore.ids(context)
            },
        )
    }

    PrismScaffold(
        title = "桌面小部件",
        subtitle = "液态玻璃 · 自定义尺寸与内容",
        actions = {
            io.github.prism.ui.PrismBarButton(onClick = {
                val intent = android.content.Intent(context, HomeWidgetConfigActivity::class.java).apply {
                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    // 每次「新建」都从默认配置开始，不带上一次的预设
                    putExtra(HomeWidgetConfigActivity.EXTRA_NEW, true)
                }
                context.startActivity(intent)
            }) {
                androidx.compose.material3.Icon(
                    androidx.compose.material.icons.Icons.Rounded.Add,
                    contentDescription = "新建小部件",
                    tint = LocalPrismColors.current.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
        },
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                top = padding.calculateTopPadding(),
                bottom = 40.dp,
            ),
        ) {
            item(key = "intro") {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text(
                        text = "把面板页卡片放到系统桌面，支持自定义长宽（如 4×2）与卡片内容，液态玻璃样式会跟随当前主题明暗。",
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    PrismTonalButton(
                        text = "添加小部件",
                        onClick = {
                            val intent = android.content.Intent(context, HomeWidgetConfigActivity::class.java).apply {
                                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                putExtra(HomeWidgetConfigActivity.EXTRA_NEW, true)
                            }
                            context.startActivity(intent)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    PrismTonalButton(
                        text = "刷新全部",
                        onClick = {
                            HomeWidgetStore.refreshAll(context)
                            toast(context, "已刷新全部小部件")
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            if (ids.isNotEmpty()) {
                item(key = "placed-header") {
                    PrismSectionHeader(title = "已放置（${ids.size}）")
                }
                item(key = "placed") {
                    PrismListGroup {
                        ids.forEachIndexed { index, id ->
                            val cfg = remember(id, ids) { HomeWidgetStore.load(context, id) }
                            val span = remember(id, ids) { HomeWidgetStore.spanOf(context, id) }
                            val cols = span?.first ?: cfg.cols
                            val rows = span?.second ?: cfg.rows
                            PrismListRow(
                                title = cfg.card.title,
                                subtitle = "${cols}×${rows} · ${if (cfg.glass) "液态玻璃" else "标准"} · 圆角 ${cfg.radiusDp}dp",
                                showDivider = index < ids.lastIndex,
                                trailing = {
                                    io.github.prism.ui.PrismBarButton(onClick = { deletingId = id }) {
                                        androidx.compose.material3.Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = "移除小部件",
                                            tint = colors.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                },
                                onClick = { editingId = id },
                            )
                        }
                    }
                }
                item(key = "placed-footer") {
                    PrismListFooter("点一行可修改内容 / 尺寸 / 样式，右侧按钮可移除；在桌面长按小部件也能调整大小或移除。")
                }
            } else {
                item(key = "empty") {
                    PrismSectionHeader(title = "还没有放置小部件")
                }
                item(key = "empty-footer") {
                    PrismListFooter("点上方「添加小部件」选好卡片和尺寸后确认，桌面会弹出添加框；确认后这里会显示已添加的小部件。也可以从桌面长按空白处 → 小部件 → 自用工具箱里添加「面板卡片」。")
                }
            }

            item(key = "tips") {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                    PrismSectionHeader(title = "支持的内容")
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = DashboardWidget.entries.joinToString("、") { it.title },
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** 从工具页直接编辑某个已放置小部件的配置（与配置页同一套控件）。 */
@Composable
private fun HomeWidgetConfigDialog(id: Int, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    val existing = remember(id) { HomeWidgetStore.load(context, id) }
    var card by remember { mutableStateOf(existing.card) }
    var cols by remember { mutableStateOf(existing.cols) }
    var rows by remember { mutableStateOf(existing.rows) }
    var glass by remember { mutableStateOf(existing.glass) }
    var radius by remember { mutableStateOf(existing.radiusDp) }

    io.github.prism.ui.PrismModalSheet(onDismissRequest = onDismiss) {
        io.github.prism.ui.PrismSheetHeader(
            title = "编辑小部件",
            subtitle = "自定义内容、尺寸与样式",
        )
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(8.dp))
            Text("卡片内容", style = PrismType.FootnoteEmphasized)
            Spacer(Modifier.height(6.dp))
            DashboardWidget.entries.chunked(3).forEach { rowItems ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowItems.forEach { w ->
                        io.github.prism.ui.PrismChip(
                            text = w.title,
                            selected = w == card,
                            onClick = { card = w },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("宽度：${cols} 列", style = PrismType.FootnoteEmphasized)
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (HomeWidgetStore.MIN_SPAN..HomeWidgetStore.MAX_SPAN).forEach { v ->
                    io.github.prism.ui.PrismChip(
                        text = v.toString(),
                        selected = v == cols,
                        onClick = { cols = v },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("高度：${rows} 行", style = PrismType.FootnoteEmphasized)
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (HomeWidgetStore.MIN_SPAN..HomeWidgetStore.MAX_SPAN).forEach { v ->
                    io.github.prism.ui.PrismChip(
                        text = v.toString(),
                        selected = v == rows,
                        onClick = { rows = v },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("液态玻璃", style = PrismType.Body, modifier = Modifier.weight(1f))
                io.github.prism.ui.PrismSwitch(checked = glass, onCheckedChange = { glass = it })
            }
            Spacer(Modifier.height(8.dp))
            Text("圆角：${radius} dp", style = PrismType.FootnoteEmphasized)
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(8, 16, 24, 32, 40).forEach { v ->
                    io.github.prism.ui.PrismChip(
                        text = v.toString(),
                        selected = v == radius,
                        onClick = { radius = v },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrismTonalButton(text = "取消", onClick = onDismiss, modifier = Modifier.weight(1f))
                PrismButton(
                    text = "保存",
                    onClick = {
                        HomeWidgetStore.save(context, id, HomeWidgetConfig(card, cols, rows, glass, radius))
                        HomeWidgetStore.refresh(context, id)
                        onSaved()
                    },
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
