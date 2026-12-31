package io.github.prism.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Every dp the design measures with. The values follow mochi-compose's defaults
 * (`MochiDefaults`、`MochiButtonDefaults`、`MochiListDefaults`、`MochiTabBarDefaults`、
 * `MochiSearchBarDefaults`、`MochiTitleBarDefaults`): buttons 48, bar buttons 44,
 * segmented 36, search 36, rows 52 with 15 vertical padding, sections 28 apart,
 * the dock 64 tall with 92-wide items.
 */
object PrismMetrics {
    /** A page's bar, below the status bar (mochi TitleBar 的 50)。Content scrolls under it. */
    val pageToolbarHeight = 50.dp

    /** Inside a sheet the bar shrinks; the whole sheet header beside the handle is 68. */
    val sheetToolbarHeight = 48.dp
    val sheetAppBarHeight = 68.dp

    /** Where a page's content starts below its bar: 顶栏 50 后留 4，列表内容不再顶到栏底。 */
    val appBarContentGap = 4.dp

    /** Between one grouped section and the next (mochi 的 SectionSpacing 28). */
    val listSectionGap = 28.dp

    /**
     * 相邻两张独立列表卡之间的间距。
     *
     * 一个 LazyColumn 里每项各自是一张 [PrismListGroup] 卡（而不是同一组里的行）时，
     * 卡与卡之间必须有这个留白，否则会贴在一起。列表用
     * `verticalArrangement = Arrangement.spacedBy(PrismMetrics.listCardGap)` 即可，
     * 不必每个页面各写一个 magic number。
     */
    val listCardGap = 12.dp

    /** Below a section's header, above its first row (mochi 的 HeaderGap 10). */
    val listHeaderGap = 10.dp

    /** The least a row is tall, under any text size (mochi 的 RowMinHeight 52). */
    val listRowMinHeight = 52.dp

    /** One line pads 15 top and bottom (mochi 的 RowVerticalPadding), two lines 12. */
    val listRowPadding = 15.dp
    val listTwoLinePadding = 12.dp

    /** 双行列表行：标题与副标题之间 4dp（mochi 的 SupportingTextGap）。 */
    val listSupportingTextGap = 4.dp

    /** A row's leading glyph slot; the title starts one gap past it (mochi 28 + 15). */
    val listLeadingSlot = 28.dp
    val listTitleGap = 15.dp

    /** A trailing chevron sits 8 in from the row's own inset. */
    val chevronInset = 8.dp

    /** A bar button, and the glyph it draws. */
    val barButton = 44.dp
    val barGlyph = 24.dp

    /** Buttons: 48 tall in a page (mochi 的 Height), 44 in a bar, 36 in a section header. */
    val button = 48.dp
    val buttonBar = 44.dp
    val buttonSection = 36.dp
    val buttonGlyph = 18.dp

    /** A segmented control (mochi 的默认高度 36). */
    val segmentedHeight = 36.dp

    /**
     * The floating dock (an iOS 26 liquid-glass tab bar):
     * 图标栏：52 高、每项 60 宽、图标 22、选中项在图标右侧展开 13/16 半粗标签（mochi 的
     * `iconOnlyBehavior(selectedLabelOnly = true)`）。
     */
    val dockHeight = 52.dp
    val dockItemWidth = 60.dp
    val dockEdgeMargin = 21.dp
    val dockIcon = 22.dp
    const val dockLabelSize = 13f
    const val dockLabelLeading = 16f
    const val dockLensAlpha = 0.08f

    /** 选中块与底栏边缘的距离（mochi 的 BarInset 4）。 */
    val dockInset = 4.dp

    /** A search field: 36 (mochi 的 SearchBar 高度), docked to a page's bottom the same. */
    val searchField = 36.dp
    val searchFieldDocked = 36.dp

    /**
     * 卡片里横向轮播两侧的渐隐长度（mochi `MochiFadeMaskDefaults.Extent`）。
     * 左右各 24：正好等于卡片内边距，滚到两端时首尾格子落在透明区里，不会被圆角切掉。
     */
    val horizontalFadeExtent = 24.dp

    /** Empty states: 160 on a phone, 120 when the window is short. */
    val emptyIllustration = 160.dp
    val emptyIllustrationCompact = 120.dp
}

/** One hairline: a single device pixel, however dense the screen is. */
@Composable
fun hairline(): Dp = with(LocalDensity.current) { (1f / density).dp }

/**
 * The list inset follows the width of the view the list spans, not the list's own:
 * 16/16 on a phone, 20/16 from 400, 20/20 past 402.
 */
object ListInset {
    @Composable
    fun of(width: Dp): ListInsetValue = when {
        width > 402.dp -> ListInsetValue(20.dp, 20.dp)
        width >= 400.dp -> ListInsetValue(20.dp, 16.dp)
        else -> ListInsetValue(16.dp, 16.dp)
    }

    @Composable
    fun margin(): Dp = of(currentWidth()).margin

    @Composable
    fun leading(): Dp = of(currentWidth()).leading

    @Composable
    fun trailing(): Dp = of(currentWidth()).trailing

    @Composable
    private fun currentWidth(): Dp = with(LocalDensity.current) {
        androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp()
    }
}

data class ListInsetValue(val margin: Dp, val leading: Dp) {
    val trailing: Dp get() = margin
}
