package com.bacosta.d.box

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import io.github.prism.ui.PrismHorizontalFade
import io.github.prism.ui.PrismPressable
import io.github.prism.ui.PrismSpinner
import io.github.prism.ui.PrismType
import io.github.prism.ui.squircle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 轮播格子的宽度。 */
private val TOGGLE_WIDTH = 68.dp

/** 轮播格子之间的间距。 */
private val TOGGLE_GAP = 8.dp

/**
 * 面板快捷开关卡：单行左右轮播，每个格子就是一个开关，点一下直接拨。
 *
 * 开关项与读写逻辑来自 [QuickToggles]，与「快捷开关」工具页是同一份定义。
 * 开关本身就在这一行里，不必进二级页。
 *
 * 轮播两侧用 mochi 的渐变遮罩渐隐（见 [PrismHorizontalFade]）：
 * 还能往那边滚时那一边渐隐，滚到头就变实，提示还有内容的暗示但不出现生硬的裁切线。
 *
 * 目前只有「开发者选项」支持长按跳转到系统的开发者选项页，
 * 其余开关长按无动作。
 */
@Composable
fun QuickTogglesDashboardCard(active: Boolean) {
    val context = LocalContext.current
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

    // 无标题栏、无说明：整张卡片就是一行开关。用 PrismCard 的满宽内容区，
    // 左右渐隐由 PrismHorizontalFade 按滚动位置画在内容上，所以左右内边距为 0。
    PrismCard(
        modifier = Modifier.padding(horizontal = 16.dp),
        padding = PaddingValues(vertical = 10.dp),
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

        // 轮播：甩动或拖拽后停在整格上，格子不会停在半截。
        val listState = rememberLazyListState()
        // 两端都滚到头时对应的遮罩就是实的，中间一直有。
        val canScrollLeft by remember { derivedStateOf { listState.canScrollBackward } }
        val canScrollRight by remember { derivedStateOf { listState.canScrollForward } }
        PrismHorizontalFade(
            canScrollLeft = canScrollLeft,
            canScrollRight = canScrollRight,
        ) {
            LazyRow(
                state = listState,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(TOGGLE_GAP),
                flingBehavior = rememberSnapFlingBehavior(lazyListState = listState),
            ) {
                items(specs, key = { it.key }) { spec ->
                    ToggleItem(
                        spec = spec,
                        on = states[spec.key] == true,
                        enabled = loaded && busyKey == null,
                        busy = busyKey == spec.key,
                        onToggle = { next -> toggle(spec, next) },
                        // 只有挂了落点的开关（目前只有开发者选项）才有长按跳转。
                        onLongPress = spec.target?.let { target -> { openTarget(spec, target) } },
                    )
                }
            }
        }
    }
}

/**
 * 轮播里的一个开关：图标块 + 名称。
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
    onToggle: (Boolean) -> Unit,
    onLongPress: (() -> Unit)?,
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
        modifier = Modifier.width(TOGGLE_WIDTH),
        enabled = enabled,
        // 卡片在滚动列表里：按下反馈延迟 90ms，开始滚动立即收回。
        delay = true,
        pressScale = 0.94f,
        onClick = { onToggle(!on) },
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
