package io.github.prism.ui

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.abs

/**
 * A card: the next surface level up from what it sits on, 26 dp continuous corners
 * (mochi 的卡片 / 列表分组), no border and no shadow — 正文卡片不投影，按压时整体缩到
 * 0.97。Selecting one is a mark on it, never a filled background; pressing one shows
 * ink, not a ripple.
 */
@Composable
fun PrismCard(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    radius: Dp = PrismCorners.card,
    /** 显式卡片底色；为空时仍按当前 surface 层级自动推导。 */
    fill: Color? = null,
    /** 渐变卡片底色；设置后优先于 [fill]。 */
    brush: Brush? = null,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalPrismColors.current
    val level = LocalPrismSurface.current.next
    val shape = squircle(radius)
    PrismPressSurface(
        shape = shape,
        modifier = modifier.fillMaxWidth(),
        fill = fill ?: level.colorOf(colors),
        brush = brush,
        delay = false,
        pressScale = 0.97f,
        onClick = onClick,
        onLongClick = onLongClick,
    ) {
        Column(Modifier.fillMaxWidth().padding(padding)) {
            CompositionLocalProvider(LocalPrismSurface provides level) { content() }
        }
    }
}

/** One dock destination: a 22 dp glyph and a 13 sp label that shows for the selected item. */
class PrismDockItem(
    val label: String,
    val icon: @Composable (selected: Boolean) -> Unit,
)

/**
 * The floating dock, mochi-compose 的 iOS 26 液态玻璃标签栏（`iconOnlyBehavior(selectedLabelOnly = true)`）：
 * - 胶囊 52 dp 高，每项 60 dp，图标 22 dp；选中块与底栏边缘留 4 dp（[PrismMetrics.dockInset]）；
 * - 未选中只显示图标、居中；选中项在图标右侧横排展开 13/16 SemiBold 标签，图标与标签用选中色；
 *   选中色在玻璃底栏是 `primary`，纯色底栏是 `onSecondaryContainer`；
 * - 选中块是半透明灰胶囊（玻璃：黑 10% 浅 / 30% 深；纯色：`secondaryContainer`）；
 * - 按压缩放 1.12（mochi `pressScale`），选中块滑过滑块位置时带果冻拖尾与按压光晕；
 * - 透镜按 mochi TabBarState 编排（见 [DockLensState]）：拖动分页时紧弹簧贴住进度，
 *   松手接末速度进果冻弹簧落点；[lensProgress] 为 null 时在项之间弹。
 *
 * 玻璃底栏本体由 [PrismGlassDockHost] 绘制（8 pt 模糊 + mochi Regular 面色矩阵），
 * 这里只画前景胶囊的选中块与内容。
 */
@Composable
fun PrismDock(
    items: List<PrismDockItem>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    glass: Boolean = false,
    /** True when something behind already drew the glass (the liquid-glass host). */
    transparent: Boolean = false,
    /**
     * 选中透镜的位置（以「第几页」为单位，可带小数）。
     * 分页容器拖动时传 `currentPage + currentPageOffsetFraction`，透镜就跟着手指走；
     * 不传则只按 [selected] 弹。
     */
    lensProgress: (() -> Float)? = null,
    /** 手指是否正拖在分页上：true 时透镜用紧弹簧贴住 [lensProgress]，松手接速度。 */
    dragging: Boolean = false,
    /** 胶囊本体（不含外层留白）的布局位置回调，供液体玻璃宿主对齐模糊区域。 */
    onDockBounds: ((androidx.compose.ui.layout.LayoutCoordinates) -> Unit)? = null,
) {
    val colors = LocalPrismColors.current
    val fill = when {
        transparent -> Color.Transparent
        glass -> PrismGlassStyle.tintOf(colors)
        // mochi 的 TabBar 底色：浅色 surfaceContainerLowest / 深色 surfaceContainerHigh。
        else -> if (colors.dark) colors.surfaceContainerHigh else colors.surfaceContainerLowest
    }
    // 玻璃底栏的选中块是半透明灰胶囊（黑 10%/30%），文字用 onSurface 才有稳定对比度；
    // 之前用 primary，浅色主题浅灰底上的浅强调色看不清。纯色底栏保持 onSecondaryContainer。
    val selectedInk = if (glass) colors.onSurface else colors.onSecondaryContainer
    val contentInk = if (glass) colors.onSurface else colors.onSurfaceVariant
    val reduceMotion = prismReduceMotion()
    val glassState = remember { PrismLiquidGlassState() }
    val lens = remember { DockLensState(selected.toFloat()) }
    val progress = lensProgress?.invoke()
    lens.feed(
        raw = progress ?: selected.toFloat(),
        target = selected.toFloat(),
        tracking = dragging && progress != null,
        reduceMotion = reduceMotion,
    )
    LaunchedEffect(lens) { lens.run() }
    val labelStyle = PrismType.custom(
        size = PrismMetrics.dockLabelSize.toInt(),
        leading = PrismMetrics.dockLabelLeading.toInt(),
        weight = FontWeight.SemiBold,
    )
    // 标签文字宽度逐项量出来：取最长的一枚来定每格固定宽度，
    // 这样切换选中项时整条宽度与各格宽度都不变，只有指示块移动，其它按钮不会被挤得晃动。
    val measurer = rememberTextMeasurer()
    val labelWidths = remember(items, labelStyle, measurer) {
        items.map { measurer.measure(it.label, labelStyle, maxLines = 1, softWrap = false).size.width }
    }
    val density = LocalDensity.current
    val labelGapPx = with(density) { 6.dp.toPx() }
    val iconPx = with(density) { PrismMetrics.dockIcon.toPx() }
    val insetPx = with(density) { PrismMetrics.dockInset.toPx() }
    val maxLabelPx = labelWidths.maxOrNull() ?: 0
    val minCellPx = with(density) { PrismMetrics.dockItemWidth.toPx() }
    // 每格固定宽度：至少 60dp，并保证最长的「图标 + 间距 + 标签」放得下。
    val cellPx = maxOf(minCellPx, iconPx + labelGapPx + maxLabelPx + with(density) { 8.dp.toPx() })
    val barWidthPx = (cellPx * items.size + insetPx * 2f)
        .coerceAtMost(with(density) { 440.dp.toPx() })
    Box(
        modifier
            .padding(
                start = PrismMetrics.dockEdgeMargin,
                end = PrismMetrics.dockEdgeMargin,
                top = 8.dp,
                bottom = PrismMetrics.dockEdgeMargin,
            )
            .fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
    BoxWithConstraints(
        Modifier
            .then(
                if (onDockBounds != null) {
                    Modifier.onGloballyPositioned(onDockBounds)
                } else {
                    Modifier
                },
            )
            .width(width = with(density) { barWidthPx.toDp() })
            .height(PrismMetrics.dockHeight)
            .then(
                if (glass) {
                    // 玻璃 Dock 本体：mochi Regular 液态玻璃（8 pt 模糊 / 折射 / 渗色 / 高光 / 投影）。
                    val backdrop = LocalPrismBackdrop.current
                    if (prismLiquidGlassSupported && backdrop != null) {
                        Modifier.prismLiquidGlass(
                            state = glassState,
                            style = PrismGlassStyle.Regular,
                            darkAmount = { if (colors.dark) 1f else 0f },
                            tint = { null },
                            alpha = { 1f },
                            shape = CircleShape,
                            source = backdrop,
                            fallback = { PrismGlassStyle.tintOf(colors) },
                        )
                    } else {
                        Modifier
                            .clip(CircleShape)
                            .background(PrismGlassStyle.tintOf(colors))
                    }
                } else {
                    Modifier
                        .clip(CircleShape)
                        .background(fill)
                },
            ),
    ) {
        val n = items.size
        val cellWidthDp = with(density) { cellPx.toDp() }
        // 选中块胶囊：固定宽度的等宽格，只有位置随透镜平移（不改变任何格的布局）。
        // 读 lens.pos 放在 graphicsLayer 里（延迟读取），避免每帧触发重组。
        Box(
            Modifier
                .offset(x = with(density) { insetPx.toDp() })
                .width(cellWidthDp)
                .fillMaxHeight()
                // mochi 的选中块：上下各留 BarInset，左右铺满整格。
                .padding(vertical = PrismMetrics.dockInset)
                .graphicsLayer { translationX = lens.pos.coerceIn(0f, (n - 1).coerceAtLeast(0).toFloat()) * cellPx }
                .clip(CircleShape)
                .background(
                    if (glass) {
                        // mochi 玻璃栏选中指示：自适应黑 10%（浅）/ 30%（深）。
                        PrismGlassStyle.indicatorOf(colors)
                    } else {
                        // mochi 的选中指示器：secondaryContainer 胶囊。
                        colors.secondaryContainer
                    },
                ),
        )
        Row(
            Modifier.fillMaxSize().padding(horizontal = PrismMetrics.dockInset),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEachIndexed { index, item ->
                val on = index == selected
                // 标签展开进度：临界阻尼弹簧，没有透镜果冻的过冲。
                // 之前用 lens.pos 的选中程度来驱动态文本宽度/间距，弹簧过冲会让图标来回缩，表现为晃动。
                val labelProgress by animateFloatAsState(
                    targetValue = if (on) 1f else 0f,
                    animationSpec = if (reduceMotion) snap() else PrismMotionTokens.Page,
                    label = "dockLabel",
                )
                PrismPressSurface(
                    shape = CircleShape,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    delay = false,
                    // Dock 图标不随按压缩放：1.12 倍缩放会让点按瞬间图标放大再回弹，看起来像晃动。
                    pressScale = 1f,
                    onClick = { onSelect(index) },
                ) {
                    // 选中项：图标 + 右侧标签横排；未选中：图标居中（mochi InlineTabCell）。
                    Row(
                        Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(PrismMetrics.dockIcon), contentAlignment = Alignment.Center) {
                            CompositionLocalProvider(
                                LocalPrismColors provides colors,
                                androidx.compose.material3.LocalContentColor provides if (on) selectedInk else contentInk,
                            ) {
                                item.icon(on)
                            }
                        }
                        // 标签占位宽度也随进度连续展开（mochi 的 extra × selectedness）：
                        // 之前到进度 > 0 就按整段标签宽度占位，图标会先跳一下再回正，看起来像晃动。
                        val labelAlpha = smoothstep(0.55f, 1f, labelProgress)
                        val labelWidthPx = labelWidths.getOrElse(index) { 0 }
                        if (labelWidthPx > 0) {
                            Spacer(Modifier.width(6.dp * labelProgress))
                            Text(
                                text = item.label,
                                style = labelStyle,
                                color = selectedInk,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier
                                    .width(with(density) { (labelWidthPx * labelProgress).toDp() })
                                    .graphicsLayer {
                                        alpha = labelAlpha
                                        clip = true
                                    },
                            )
                        }
                    }
                }
            }
        }
    }
    }
}

/**
 * A sheet's surface: page level (so a section looks the same in a sheet as on a page),
 * top corners at 32 (mochi 的 sheet fallback), and a 28 × 4 grab handle 6 dp down.
 */
@Composable
fun PrismSheetSurface(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalPrismColors.current
    Column(
        modifier
            .fillMaxWidth()
            // iOS / mochi sheet 顶角 32dp（上限 48）。
            .clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
            // iOS sheet 底色：浅色 surfaceContainer、深色 surfaceContainerLow（mochi sheetBackground）。
            .background(if (colors.dark) colors.surfaceContainerLow else colors.surfaceContainer)
            // 抓条浮在顶部中间、不占布局高度，头部按钮才能与圆角同心（mochi MochiSheet）。
            .drawWithContent {
                drawContent()
                val w = 36.dp.toPx()
                val h = 5.dp.toPx()
                drawRoundRect(
                    color = colors.onSurfaceVariant.copy(alpha = 0.35f),
                    topLeft = Offset((size.width - w) / 2f, 6.dp.toPx()),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(h / 2f),
                )
            }
            .padding(top = 12.dp, bottom = 16.dp),
    ) {
        CompositionLocalProvider(LocalPrismSurface provides PrismSurface.Page) { content() }
    }
}

/**
 * A modal sheet: iOS / mochi bottom sheet — 32dp top corners, floating grabber,
 * centered navigation title, grouped background and a dim-only scrim (30% light / 50% dark).
 * 进出场走 mochi `MochiBottomPush`：整幅自底边上推，400ms 临界阻尼弹簧；
 * 面板位移与遮罩透明度共用同一个进度值，下拉跟手，回收时同帧退去、零延迟。
 */
@Composable
fun PrismModalSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    /** 保留参数兼容；iOS 面板始终按内容高度展开，不停在半屏档。 */
    skipPartiallyExpanded: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalPrismColors.current
    val reduceMotion = prismReduceMotion()
    val dismissed by rememberUpdatedState(onDismissRequest)
    Dialog(
        onDismissRequest = { /* 由 dismiss() 播完退场后回调 dismissed */ },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
    ) {
        // FloatingDialogWindowTheme 默认 backgroundDimEnabled=true，窗口自带一层
        // 不受 Compose 进度控制的系统压暗，要等 Dialog 销毁才消失，表现为「遮罩滞留」。
        // 关掉它，只保留下面由 progress 驱动的 scrim。
        val view = LocalView.current
        DisposableEffect(view) {
            var parent: android.view.ViewParent? = view.parent
            while (parent != null) {
                if (parent is DialogWindowProvider) {
                    parent.window.setDimAmount(0f)
                    parent.window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                    break
                }
                parent = parent.parent
            }
            onDispose { }
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val scope = rememberCoroutineScope()
            // 0 = 完全展开，1 = 完全收回；面板 translationY 与遮罩 alpha 都由它驱动。
            val progress = remember { Animatable(1f) }
            var closing by remember { mutableStateOf(false) }
            val fullHeight = constraints.maxHeight.toFloat().coerceAtLeast(1f)
            LaunchedEffect(Unit) {
                if (reduceMotion) progress.snapTo(0f)
                else progress.animateTo(0f, prismSpring(400))
            }
            val dismiss = {
                if (!closing) {
                    closing = true
                    scope.launch {
                        if (reduceMotion) progress.snapTo(1f)
                        else progress.animateTo(1f, prismSpring(400))
                        dismissed()
                    }
                }
            }
            BackHandler(enabled = !closing, onBack = dismiss)

            Box(
                Modifier
                    .fillMaxSize()
                    // graphicsLayer 必须包在 background 外层：写在 background 之后只会
                    // 作用于内部内容，遮罩底色不会跟着进度变淡，回收时就会一直黑到窗口销毁。
                    .graphicsLayer {
                        // 平方曲线让遮罩在下滑前半段就明显退去，但仍与面板同一进度、零延迟。
                        val shown = (1f - progress.value).coerceIn(0f, 1f)
                        alpha = shown * shown
                    }
                    .background(colors.scrim)
                    .clickable(interactionSource = null, indication = null, onClick = dismiss),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding(),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Column(
                    modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                        .graphicsLayer { translationY = progress.value * fullHeight }
                        .prismSheetDragDismiss(
                            progress = progress,
                            fullHeight = fullHeight,
                            enabled = !closing,
                            scope = scope,
                            onDismiss = dismiss,
                        ),
                ) {
                    PrismSheetSurface { content() }
                }
            }
        }
    }
}

/** 只在顶部抓条区域跟手下拉，不干扰面板内部的列表滚动。 */
@Composable
private fun Modifier.prismSheetDragDismiss(
    progress: Animatable<Float, AnimationVector1D>,
    fullHeight: Float,
    enabled: Boolean,
    scope: CoroutineScope,
    onDismiss: () -> Unit,
): Modifier {
    val density = LocalDensity.current
    val handleHeight = with(density) { 28.dp.toPx() }
    val dismissDistance = with(density) { 96.dp.toPx() }
    return this.pointerInput(progress, fullHeight, handleHeight, dismissDistance, enabled, onDismiss) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (down.position.y > handleHeight) return@awaitEachGesture
            verticalDrag(down.id) { change ->
                val dy = (change.position.y - down.position.y).coerceAtLeast(0f)
                change.consume()
                scope.launch { progress.snapTo((dy / fullHeight).coerceIn(0f, 1f)) }
            }
            if (progress.value * fullHeight > dismissDistance) onDismiss()
            else scope.launch { progress.animateTo(0f, prismSpring(400)) }
        }
    }
}

/**
 * iOS / mochi 锚定选择列表：32 dp 圆角半透明玻璃面板、10 dp 内缩、42 dp 行高、
 * 左侧固定对勾槽位、圆角按压高亮，无 Android 式分隔线（mochi `LiquidMenu`）。
 * 文字一律跟随主题正文色，选中项只由左侧强调色对勾标出。
 */
@Composable
fun PrismDropdownList(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    yOffset: Dp = 44.dp,
    width: Dp? = null,
) {
    if (!expanded) return
    val colors = LocalPrismColors.current
    val offsetY = with(LocalDensity.current) { yOffset.roundToPx() }
    val hasSelection = selected.isNotEmpty()
    Popup(
        alignment = Alignment.TopStart,
        offset = IntOffset(0, offsetY),
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = true),
    ) {
        var shown by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { shown = true }
        // iOS 菜单从触发点弹出：150ms ease-out，0.95 缩放。
        AnimatedVisibility(
            visible = shown,
            enter = fadeIn(tween(150, easing = PrismEasing.Out)) + scaleIn(
                animationSpec = tween(150, easing = PrismEasing.Out),
                initialScale = 0.95f,
                transformOrigin = TransformOrigin(0f, 0f),
            ),
        ) {
            val menuShape = squircle(32.dp)
            // 菜单本体：mochi 的 Thick 液态玻璃（16 pt 模糊、更不透明）；没有页面来源时退回 fallback 色。
            val backdrop = LocalPrismBackdrop.current
            val glassModifier = if (prismLiquidGlassSupported && backdrop != null) {
                Modifier.prismLiquidGlass(
                    state = remember { PrismLiquidGlassState() },
                    style = PrismGlassStyle.Thick,
                    darkAmount = { if (colors.dark) 1f else 0f },
                    tint = { null },
                    alpha = { 1f },
                    shape = menuShape,
                    source = backdrop,
                    fallback = { PrismGlassStyle.fallbackOf(colors, thick = true) },
                )
            } else {
                Modifier
                    .clip(menuShape)
                    .background(PrismGlassStyle.fallbackOf(colors, thick = true))
            }
            Column(
                modifier
                    .then(if (width != null) Modifier.width(width) else Modifier.widthIn(min = 160.dp, max = 250.dp))
                    .heightIn(max = 360.dp)
                    .then(glassModifier)
                    .padding(10.dp),
            ) {
                LazyColumn {
                    itemsIndexed(options) { _, option ->
                        val (value, label) = option
                        val isSelected = value == selected
                        PrismPressSurface(
                            shape = squircle(22.dp),
                            modifier = Modifier.fillMaxWidth(),
                            delay = false,
                            onClick = {
                                onSelect(value)
                                onDismissRequest()
                            },
                        ) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .height(42.dp)
                                    .padding(start = if (hasSelection) 12.dp else 14.dp, end = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (hasSelection) {
                                    Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                                        if (isSelected) PrismGlyphs.Check(colors.primary, size = 18.dp)
                                    }
                                    Spacer(Modifier.width(10.dp))
                                }
                                Text(
                                    text = label,
                                    style = PrismType.Body,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * An alert: 34 dp corners (rounder than a sheet), a centred title and message, then a
 * hairline and the actions side by side. A destructive action takes `destructive` —
 * iOS 27's systemRed — not `error`.
 */
@Composable
fun PrismAlert(
    title: String,
    message: String? = null,
    onDismiss: () -> Unit,
    confirmText: String = "确定",
    onConfirm: (() -> Unit)? = null,
    dismissText: String? = "取消",
    destructive: Boolean = false,
) {
    val colors = LocalPrismColors.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxSize().padding(horizontal = 40.dp), contentAlignment = Alignment.Center) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(squircle(PrismCorners.alert))
                    .background(colors.floating),
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = title,
                        style = PrismType.Headline,
                        color = colors.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    if (message != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = message,
                            style = PrismType.Subheadline,
                            color = colors.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                PrismHairline()
                Row(Modifier.fillMaxWidth().height(44.dp)) {
                    if (dismissText != null) {
                        AlertAction(dismissText, colors.onSurface) { onDismiss() }
                        Box(
                            Modifier
                                .width(hairline())
                                .fillMaxHeight()
                                .background(colors.onSurface.copy(alpha = 0.14f)),
                        )
                    }
                    AlertAction(
                        text = confirmText,
                        color = if (destructive) colors.destructive else colors.primary,
                    ) {
                        onConfirm?.invoke()
                        onDismiss()
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.AlertAction(text: String, color: Color, onClick: () -> Unit) {
    PrismPressSurface(
        shape = RoundedCornerShape(0.dp),
        modifier = Modifier.weight(1f).fillMaxHeight(),
        delay = false,
        onClick = onClick,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = text,
                style = PrismType.Body,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                softWrap = false,
            )
        }
    }
}

/** A row of actions under a card, inset like a list. */
@Composable
fun PrismButtonRow(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = ListInset.margin()),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        // 按钮高度按各自规格（40 / 36）走，行里默认垂直居中，调用方不用再逐个 align
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}
