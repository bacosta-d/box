package io.github.prism.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalDensity

/**
 * A card: the next surface level up from what it sits on, 16 dp corners, no border,
 * with a soft elevation shadow for depth. Selecting one is a mark on it, never a filled
 * background; pressing one shows ink, not a ripple.
 */
@Composable
fun PrismCard(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    radius: Dp = PrismCorners.md,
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
    // 阴影画在裁剪之外：先 shadow 再交给 PrismPressSurface 去 clip/填色。
    val shadowColor = Color.Black.copy(alpha = if (colors.dark) 0.42f else 0.14f)
    PrismPressSurface(
        shape = shape,
        modifier = modifier
            .fillMaxWidth()
            .shadow(elevation = 8.dp, shape = shape, ambientColor = shadowColor, spotColor = shadowColor),
        fill = fill ?: level.colorOf(colors),
        brush = brush,
        delay = false,
        pressScale = 0.98f,
        onClick = onClick,
        onLongClick = onLongClick,
    ) {
        Column(Modifier.fillMaxWidth().padding(padding)) {
            CompositionLocalProvider(LocalPrismSurface provides level) { content() }
        }
    }
}

/** One dock destination: a 28 dp glyph and a 10 sp label that always shows. */
class PrismDockItem(
    val label: String,
    val icon: @Composable (selected: Boolean) -> Unit,
)

/**
 * The floating dock: a capsule 62 dp tall and 21 off the page's edges, floating at the
 * float level (so a shadow is allowed — it floats) with a lens of `onSurface` at 8%
 * sliding under the selected item on a spring.
 *
 * The lens runs the mochi TabBarState choreography (see [DockLensState]): while the
 * pager is dragged ([dragging]) a tight spring keeps it on the finger's progress; on
 * release the last drag velocity hands off to the jelly spring that overshoots a
 * touch on arrival. With [lensProgress] null it just springs between items.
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
        else -> colors.floating
    }
    // The bar is as wide as its destinations need (86 dp each plus 16) and never wider
    // than 440: an iOS 26 tab bar hugs its items rather than spanning the screen.
    val barWidth = minOf(86.dp * items.size + 16.dp, 440.dp)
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
            .widthIn(max = barWidth)
            .height(PrismMetrics.dockHeight)
            .clip(CircleShape)
            .background(fill)
            .then(
                if (glass && !transparent) {
                    Modifier
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = if (colors.dark) 0.10f else 0.28f),
                                    Color.Transparent,
                                ),
                            ),
                        )
                        .border(1.dp, Color.White.copy(alpha = if (colors.dark) 0.12f else 0.30f), CircleShape)
                } else {
                    Modifier
                },
            ),
    ) {
        val itemWidth: Dp = maxWidth / items.size
        // 透镜的跟手弹簧（mochi TabBarState 的编排）：拖动时紧弹簧贴住原始进度，
        // 松手带末速度进果冻弹簧落点；减弱动态效果时直接到位。
        val reduceMotion = prismReduceMotion()
        val lens = remember { DockLensState(selected.toFloat()) }
        val progress = lensProgress?.invoke()
        lens.feed(
            raw = progress ?: selected.toFloat(),
            target = selected.toFloat(),
            tracking = dragging && progress != null,
            reduceMotion = reduceMotion,
        )
        LaunchedEffect(lens) { lens.run() }
        val lensOffset = itemWidth * lens.pos
        Box(
            Modifier
                .offset(x = lensOffset)
                .width(itemWidth)
                .fillMaxHeight()
                .padding(horizontal = 4.dp, vertical = 4.dp)
                .clip(CircleShape)
                .background(
                    if (glass) {
                        colors.onSurface.copy(alpha = 0.14f)
                    } else {
                        colors.onSurface.copy(alpha = PrismMetrics.dockLensAlpha)
                    },
                ),
        )
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            items.forEachIndexed { index, item ->
                val on = index == selected
                PrismPressSurface(
                    shape = CircleShape,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    delay = false,
                    onClick = { onSelect(index) },
                ) {
                    Column(
                        Modifier.fillMaxHeight().fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(Modifier.size(PrismMetrics.dockIcon), contentAlignment = Alignment.Center) {
                            item.icon(on)
                        }
                        Text(
                            text = item.label,
                            style = PrismType.custom(
                                size = PrismMetrics.dockLabelSize.toInt(),
                                leading = PrismMetrics.dockLabelLeading.toInt(),
                                weight = FontWeight.Medium,
                            ),
                            color = if (on) colors.onSurface else colors.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
    }
}

/**
 * A sheet's surface: page level (so a section looks the same in a sheet as on a page),
 * top corners at 38 before the display's own corner clamps them, and a 28 × 4 grab
 * handle 6 dp down.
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
            .clip(
                RoundedCornerShape(
                    topStart = PrismCorners.sheet * 1.15f,
                    topEnd = PrismCorners.sheet * 1.15f,
                ),
            )
            .background(PrismSurface.Page.colorOf(colors))
            .padding(bottom = 16.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(width = 28.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(colors.onSurfaceVariant),
            )
        }
        CompositionLocalProvider(LocalPrismSurface provides PrismSurface.Page) { content() }
    }
}

/**
 * A modal sheet: prism's surface inside the platform's shell. The scrim only dims —
 * 20% in light and 48% in dark — and never blurs what it covers.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrismModalSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    /** 表单这类高内容直接整屏铺开，不要 Material 默认的「半展开」停靠点。 */
    skipPartiallyExpanded: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalPrismColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = skipPartiallyExpanded)
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        modifier = modifier,
        containerColor = Color.Transparent,
        scrimColor = colors.scrim,
        tonalElevation = 0.dp,
        dragHandle = null,
    ) {
        PrismSheetSurface { content() }
    }
}

/** A compact anchored option list; it does not open a modal bottom sheet. */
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
    Popup(
        alignment = Alignment.TopStart,
        offset = IntOffset(0, offsetY),
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = true),
    ) {
        var shown by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { shown = true }
        // Popover enters from its trigger edge, scale from 0.95 (not 0), 150ms ease-out.
        AnimatedVisibility(
            visible = shown,
            enter = fadeIn(tween(150, easing = PrismEasing.Out)) + scaleIn(
                animationSpec = tween(150, easing = PrismEasing.Out),
                initialScale = 0.95f,
                transformOrigin = TransformOrigin(0f, 0f),
            ),
        ) {
            Column(
                modifier
                    .then(if (width != null) Modifier.width(width) else Modifier.widthIn(min = 160.dp, max = 320.dp))
                    .heightIn(max = 360.dp)
                    .shadow(8.dp, squircle(PrismCorners.md))
                    .clip(squircle(PrismCorners.md))
                    .background(colors.floating),
            ) {
                LazyColumn {
                    itemsIndexed(options) { index, option ->
                        val (value, label) = option
                        PrismPressSurface(
                            shape = RoundedCornerShape(0.dp),
                            modifier = Modifier.fillMaxWidth(),
                            delay = false,
                            onClick = {
                                onSelect(value)
                                onDismissRequest()
                            },
                        ) {
                            Row(
                                Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = label,
                                    style = PrismType.Body,
                                    color = if (value == selected) colors.primary else colors.onSurface,
                                    maxLines = 1,
                                )
                            }
                        }
                        if (index != options.lastIndex) PrismHairline(Modifier.padding(horizontal = 12.dp))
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
            Text(text = text, style = PrismType.Body, color = color, maxLines = 1)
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
