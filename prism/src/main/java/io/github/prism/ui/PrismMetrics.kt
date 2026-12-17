package io.github.prism.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Every dp the design measures with, from `prism_ui/lib/metrics.dart`,
 * `navigation_dock.dart`, `sheet_header.dart` and `list_row.dart`.
 */
object PrismMetrics {
    /** A page's bar, below the status bar. Content scrolls under it. */
    val pageToolbarHeight = 72.dp

    /** Inside a sheet the bar shrinks; the whole sheet header beside the handle is 68. */
    val sheetToolbarHeight = 48.dp
    val sheetAppBarHeight = 68.dp

    /** Where a page's content starts below its bar. */
    val appBarContentGap = 12.dp

    /** The fade under a bar, so scrolled content leaves instead of cutting. */
    val barFade = 16.dp

    /** Between one grouped section and the next. */
    val listSectionGap = 35.dp

    /**
     * 相邻两张独立列表卡之间的间距。
     *
     * 一个 LazyColumn 里每项各自是一张 [PrismListGroup] 卡（而不是同一组里的行）时，
     * 卡与卡之间必须有这个留白，否则会贴在一起。列表用
     * `verticalArrangement = Arrangement.spacedBy(PrismMetrics.listCardGap)` 即可，
     * 不必每个页面各写一个 magic number。
     */
    val listCardGap = 12.dp

    /** Below a section's header, above its first row. */
    val listHeaderGap = 6.dp

    /** The least a row is tall, under any text size. */
    val listRowMinHeight = 44.dp

    /** One line pads 15.5 top and bottom (53 dp), two lines 10 (62 dp). */
    val listRowPadding = 15.5.dp
    val listTwoLinePadding = 10.dp

    /** A row's leading glyph slot; the title starts one gap past it. */
    val listLeadingSlot = 24.dp
    val listTitleGap = 16.dp

    /** A trailing chevron sits 6 in from the row's own inset. */
    val chevronInset = 6.dp

    /** A bar button, and the glyph it draws. */
    val barButton = 44.dp
    val barGlyph = 24.dp

    /** Buttons: 40 tall in a page, 44 in a bar, 36 in a section header. */
    val button = 40.dp
    val buttonBar = 44.dp
    val buttonSection = 36.dp
    val buttonGlyph = 18.dp

    /** The floating dock (an iOS 26 tab bar). */
    val dockHeight = 62.dp
    val dockEdgeMargin = 21.dp
    val dockIcon = 28.dp
    const val dockLabelSize = 11f
    const val dockLabelLeading = 14f
    const val dockLensAlpha = 0.08f

    /** A search field: 44 in a bar, 48 docked to the bottom of a page. */
    val searchField = 44.dp
    val searchFieldDocked = 48.dp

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
