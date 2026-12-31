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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import ui.feice.mochi.basic.MochiCarousel
import ui.feice.mochi.basic.MochiCarouselDefaults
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
import io.github.prism.ui.PrismPressable
import io.github.prism.ui.PrismSpinner
import io.github.prism.ui.PrismType
import io.github.prism.ui.squircle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 轮播格子之间的间距。 */
private val TOGGLE_GAP = 8.dp

/**
 * 一行固定放三个开关。
 *
 * 三列是「USB 调试通知」这类最长名称不被截断的下限；格子按卡宽等分，两行一页（共 6 项）。
 */
private const val TOGGLE_COLUMNS = 3

/** 页内上下留白：图标块加文字之外，给连续圆角和按压一点余量。 */
private val TOGGLE_VERTICAL_PADDING = 6.dp

/** 轮播卡片（一页）的高度：上下留白 12 + 图标 46 + 间距 6 + 一行文字。 */
private val TOGGLE_HEIGHT = 92.dp

/**
 * 面板快捷开关卡：用 mochi 的卡片轮播（`MochiCarousel`，App Store「Today」那种）排开关。
 *
 * 开关项与读写逻辑来自 [QuickToggles]，与「快捷开关」工具页是同一份定义。
 * 点图标直接拨，不必进二级页。
 *
 * 一行固定三个图标；横向滑动翻页，左右露出相邻页的一截，
 * 离中点越远越小越淡，松手吸附到整页；不出页点，靠露出的相邻页提示还有内容。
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

    // 一行固定三个开关，页数向上取整；最后一页不满时格子保持同样的宽度、靠左排。
    val pages = remember(specs) { (specs.size + TOGGLE_COLUMNS - 1) / TOGGLE_COLUMNS }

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

    // 无标题栏、无说明：一张卡片就是一块 mochi 轮播。
    // MochiCarousel 自己带左右 Peek 和页间距，所以这里内容区不吃左右内边距（padding 只给上下）。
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

        // mochi 的卡片轮播（MochiCarousel）：App Store「Today」那种——
        // 一页一张卡片居中，左右露出相邻卡片的一截，离中点越远越小越淡，松手吸附到整页。
        // 每页固定三个开关，所以一页正好排满，不会切半格。
        val pagerState = rememberPagerState(pageCount = { pages })
        // 还能往左 / 往右翻页时，在卡片左右侧各出一枚方向箭头。
        // 用当前页判断而不是 canScroll 的状态：翻到头时箭头淡出，不占位。
        val canPageLeft by remember(pagerState, pages) {
            derivedStateOf {
                pages > 1 && (pagerState.currentPage > 0 || pagerState.currentPageOffsetFraction > 0.001f)
            }
        }
        val canPageRight by remember(pagerState, pages) {
            derivedStateOf {
                pages > 1 && (pagerState.currentPage < pages - 1 || pagerState.currentPageOffsetFraction < -0.001f)
            }
        }
        Box(Modifier.fillMaxWidth()) {
            MochiCarousel(
                pageCount = pages,
                state = pagerState,
                height = TOGGLE_HEIGHT,
                modifier = Modifier.fillMaxWidth(),
                peek = MochiCarouselDefaults.Peek,
                spacing = MochiCarouselDefaults.Spacing,
                cornerRadius = PrismCorners.md,
                // 不出页点：左右露出的相邻页已经说明了还有内容，滑动本身就能翻。
                showPageControl = false,
            ) { page ->
                Row(
                    Modifier
                        .fillMaxSize()
                        .padding(vertical = TOGGLE_VERTICAL_PADDING),
                    horizontalArrangement = Arrangement.spacedBy(TOGGLE_GAP),
                ) {
                    specs.drop(page * TOGGLE_COLUMNS).take(TOGGLE_COLUMNS).forEach { spec ->
                        ToggleItem(
                            spec = spec,
                            on = states[spec.key] == true,
                            enabled = loaded && busyKey == null,
                            busy = busyKey == spec.key,
                            onToggle = { next -> toggle(spec, next) },
                            // 只有挂了落点的开关（目前只有开发者选项）才有长按跳转。
                            onLongPress = spec.target?.let { target -> { openTarget(spec, target) } },
                            // 每格等宽：最后一页不满时也占据同样的宽度，格子不会突然变胖。
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            CarouselDirectionIndicator(
                visible = canPageLeft,
                icon = "chevron-left",
                description = "上一页",
                modifier = Modifier.align(Alignment.CenterStart),
            )
            CarouselDirectionIndicator(
                visible = canPageRight,
                icon = "chevron-right",
                description = "下一页",
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }
    }
}

/**
 * 轮播左右侧的滑动方向指示器：一枚半透明圆底上的箭头，还能往那边翻时才出现。
 *
 * 只做提示，不拦截手势：点按也不翻页（翻页靠滑动露出相邻页），所以不挂点击。
 */
@Composable
private fun CarouselDirectionIndicator(
    visible: Boolean,
    icon: String,
    description: String,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPrismColors.current
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        label = "carouselArrow",
    )
    Box(
        modifier
            .padding(horizontal = 2.dp)
            .size(22.dp)
            .graphicsLayer { this.alpha = alpha }
            .clip(CircleShape)
            .background(colors.surfaceContainerHighest.copy(alpha = 0.85f)),
        contentAlignment = Alignment.Center,
    ) {
        MochiLucideIcon(
            name = icon,
            contentDescription = description,
            tint = colors.onSurfaceVariant,
            size = 14.dp,
            modifier = Modifier.size(14.dp),
        )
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
