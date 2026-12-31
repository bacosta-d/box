package com.bacosta.d.box

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.LocalPrismSurface
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismPressable
import io.github.prism.ui.PrismSpinner
import io.github.prism.ui.PrismType
import io.github.prism.ui.squircle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 网格格子之间的间距。 */
private val TOGGLE_GAP = 8.dp

/** 网格每行固定放四个开关。 */
private const val TOGGLE_COLUMNS = 4

/**
 * 面板快捷开关卡：图标网格，每行四个图标，每个图标就是一个开关，点一下直接拨。
 *
 * 开关项与读写逻辑来自 [QuickToggles]，与「快捷开关」工具页是同一份定义。
 * 开关本身就在网格里，不必进二级页；两行放得下全部开关，不用滑动。
 *
 * 目前只有「开发者选项」支持长按跳转到系统的开发者选项页，
 * 其余开关长按无动作。
 */
@Composable
fun QuickTogglesDashboardCard(active: Boolean) {    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current

    var states by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var loaded by remember { mutableStateOf(false) }
    var readError by remember { mutableStateOf<String?>(null) }
    var busyKey by remember { mutableStateOf<String?>(null) }

    // 面板不是当前页时不读：root 调用要弹授权窗，后台轮询只会打扰用户。
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        val result = withContext(Dispatchers.IO) { QuickToggles.read() }
        states = result.states
        readError = result.error
        loaded = true
    }

    fun toggle(spec: QuickToggleSpec, next: Boolean) {
        if (busyKey != null) return
        busyKey = spec.key
        scope.launch {
            val error = withContext(Dispatchers.IO) { QuickToggles.writeOne(spec, next) }
            if (error == null) {
                // 写成功：直接按预期更新，不回读，省一次 root 调用。
                states = states + (spec.key to next)
            } else {
                // 写失败：回读真实状态，不让卡片显示「以为成功」的样子。
                toast(context, "${spec.title}：$error")
                val result = withContext(Dispatchers.IO) { QuickToggles.read() }
                states = result.states
                readError = result.error
            }
            busyKey = null
        }
    }

    val specs = QuickToggles.specs

    /**
     * 长按开关：跳到对应的系统设置页。
     *
     * 这一步不改开关状态，只带用户去系统里看那个开关的正规位置。
     */
    fun openTarget(spec: QuickToggleSpec, target: QuickToggleTarget) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        if (!openQuickToggleTarget(context, target)) {
            toast(context, "${spec.title}：打不开系统设置页")
        }
    }

    // 无标题栏、无说明：整张卡片就是图标网格，点图标直接拨开关。
    PrismCard(
        modifier = Modifier.padding(horizontal = 16.dp),
        padding = PaddingValues(vertical = 8.dp),
        radius = PrismCorners.card,
    ) {
        // 读不到状态：只说发生了什么，不摆一排假开关。
        val failure = readError
        if (failure != null) {
            Box(Modifier.padding(horizontal = 16.dp)) {
                RichHint(text = failure, icon = "triangle-alert")
            }
            return@PrismCard
        }
        // 图标网格：每行四个，一屏放得下全部开关，不用滑动。
        specs.chunked(TOGGLE_COLUMNS).forEachIndexed { rowIndex, rowSpecs ->
            if (rowIndex > 0) Spacer(Modifier.height(8.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(TOGGLE_GAP),
            ) {
                rowSpecs.forEach { spec ->
                    val target = spec.target
                    ToggleItem(
                        spec = spec,
                        on = states[spec.key] == true,
                        enabled = if (spec.entryOnly) true else loaded && busyKey == null,
                        busy = busyKey == spec.key,
                        onClick = {
                            if (spec.entryOnly && target != null) {
                                openTarget(spec, target)
                            } else {
                                toggle(spec, !(states[spec.key] == true))
                            }
                        },
                        // 只有挂了落点的开关（开发者选项、无障碍）才有长按跳转。
                        onLongPress = target?.let { t -> { openTarget(spec, t) } },
                        modifier = Modifier.weight(1f),
                    )
                }
                // 末行不满时补等宽空位，保持网格对齐。
                repeat(TOGGLE_COLUMNS - rowSpecs.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * 网格里的一个开关：图标块 + 名称。
 *
 * 开启时图标块填主题强调色 `primary`、图标用 `onPrimary`，
 * 关闭时是普通内容块底色：两种状态一眼分得开，不引入额外颜色。名称单行省略。
 *
 * 长按走 [onLongPress]：跳到该开关对应的系统设置页。
 */
@Composable
private fun ToggleItem(
    spec: QuickToggleSpec,
    on: Boolean,
    enabled: Boolean,
    busy: Boolean,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPrismColors.current
    val offFill = LocalPrismSurface.current.next.colorOf(colors)
    // 开启时用主题强调色实心块 + 对应前景色；关闭时是内容块底色。
    // 颜色跟着开关状态过渡，不硬切。
    val fill by animateColorAsState(
        targetValue = if (on) colors.primary else offFill,
        label = "toggleFill",
    )
    val iconTint by animateColorAsState(
        targetValue = if (on) colors.onPrimary else colors.onSurfaceVariant,
        label = "toggleIcon",
    )
    // 开启时图标块轻微放大，状态变化有视觉反馈。
    val scale by animateFloatAsState(
        targetValue = if (on) 1f else 0.94f,
        label = "toggleScale",
    )

    PrismPressable(
        shape = squircle(PrismCorners.md),
        // 格子铺满分到的宽度（一页里等分），而不是固定 68：最后一页也保持同样的格子大小。
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        // 卡片在滚动列表里：按下反馈延迟 90ms，开始滚动立即收回。
        delay = true,
        pressScale = 0.94f,
        onClick = onClick,
        onLongClick = onLongPress,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .size(46.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin.Center
                    }
                    .clip(squircle(PrismCorners.md))
                    .background(fill),
                contentAlignment = Alignment.Center,
            ) {
                MochiLucideIcon(
                    name = spec.icon,
                    contentDescription = spec.title,
                    tint = iconTint,
                    size = 22.dp,
                    modifier = Modifier.size(22.dp),
                )
                // 正在写：叠一层压暗 + 转圈，避免用户以为没生效。
                if (busy) {
                    Box(
                        Modifier
                            .size(46.dp)
                            .clip(squircle(PrismCorners.md))
                            .background(colors.surface.copy(alpha = 0.6f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        PrismSpinner(
                            modifier = Modifier.size(20.dp),
                            diameter = 20.dp,
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = spec.title,
                style = PrismType.Caption1,
                color = if (on) colors.onSurface else colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
