package com.bacosta.d.box

import ui.feice.mochi.icons.MochiLucideIcon

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.LocalPrismSurface
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismEmptyState
import io.github.prism.ui.PrismGlyphs
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismMetrics
import io.github.prism.ui.PrismDropdownList
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSpinner
import io.github.prism.ui.PrismType
import io.github.prism.ui.prismGlassCapsule

/**
 * box 页面共用的构件。
 *
 * 之前每个页面各写各的：返回箭头抄了 12 遍，空状态抄了 9 遍，
 * 「交给系统下载」抄了 4 遍（已收口到 [SystemDownload]），页面骨架抄了 10 遍，
 * 结果就是各页长得不一样。这里把统一的部分收到一处，页面只写自己的内容。
 */

/** 页面返回箭头。12 个页面各写一遍的那行，统一到这里。 */
@Composable
fun BoxBackGlyph() {
    val colors = LocalPrismColors.current
    PrismGlyphs.Chevron(color = colors.onSurface, pointingRight = false)
}

/** 刷新按钮。 */
@Composable
fun BoxRefreshButton(onClick: () -> Unit) {
    val colors = LocalPrismColors.current
    PrismBarButton(onClick = onClick) {
        MochiLucideIcon(
            name = "rotate-cw",
            contentDescription = "刷新",
            tint = colors.onSurface,
            size = 22.dp,
            modifier = Modifier.size(22.dp),
        )
    }
}

/** 空状态。用 prism 自带的插画，替代各页手写的「没有匹配…」行。 */
@Composable
fun BoxEmptyState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    action: @Composable (() -> Unit)? = null,
) {
    PrismEmptyState(
        title = title,
        message = message,
        modifier = modifier.padding(vertical = 24.dp),
        action = action,
    )
}

/**
 * 读取中的过渡占位：转动的指示环 + 一句说明。
 *
 * 三处各写一遍的「读取中…」统一到这里；需要联网的页面（应用商店、主题、
 * 壁纸图库、GitHub、云盘/视频解析）在请求返回前都走它，避免出现空白的等待感。
 */
@Composable
fun BoxLoadingHint(text: String = "读取中…", modifier: Modifier = Modifier) {
    val colors = LocalPrismColors.current
    Box(
        modifier
            .fillMaxWidth()
            .padding(vertical = 40.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // 统一走 prism 的加载弧：650ms 一圈，只用主题 primary 与圆头描边。
            PrismSpinner(diameter = 22.dp, stroke = 2.dp)
            Spacer(Modifier.height(10.dp))
            Text(text = text, style = PrismType.Footnote, color = colors.onSurfaceVariant)
        }
    }
}

/**
 * 读取失败的分组提示。三处同构写法统一成一种：组标题 + 一行说明。
 */
@Composable
fun BoxErrorGroup(
    title: String = "读取失败",
    message: String,
    hint: String? = null,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        PrismSectionHeader(title, first = true)
        PrismListGroup {
            PrismListRow(title = message, subtitle = hint)
        }
    }
}

/** 行内右侧的「复制」按钮：统一走 iOS 玻璃胶囊 chip。 */
@Composable
fun BoxCopyButton(text: String, label: String = "复制") {
    val context = LocalContext.current
    PrismChip(text = label, selected = false, onClick = { copyText(context, text, label) })
}

/** 行内右侧的文字动作：统一走 iOS 玻璃胶囊 chip，避免各页自造小胶囊。 */
@Composable
fun BoxInlineAction(text: String, onClick: () -> Unit) {
    PrismChip(text = text, selected = false, onClick = onClick)
}

/** 行首图标槽：20dp、次要前景色、无彩色底块。 */
@Composable
fun BoxLeadingGlyph(icon: String) {
    val colors = LocalPrismColors.current
    Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
        MochiLucideIcon(
            name = icon,
            contentDescription = null,
            tint = colors.onSurfaceVariant,
            size = 20.dp,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** 行尾的次要数值文字。 */
@Composable
fun BoxTrailingValue(text: String) {
    val colors = LocalPrismColors.current
    Text(
        text = text,
        style = PrismType.Footnote,
        color = colors.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        softWrap = false,
        modifier = Modifier.widthIn(max = 160.dp),
    )
}

/** 分组标题下方的一段说明文字。 */
@Composable
fun BoxGroupNote(text: String, modifier: Modifier = Modifier) {
    val colors = LocalPrismColors.current
    Text(
        text = text,
        style = PrismType.Footnote,
        color = colors.onSurfaceVariant,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
    )
}

/** 一行「标题 + 说明」的紧凑排版，用于卡片内的次要信息。 */
@Composable
fun BoxNoteRow(title: String, note: String, modifier: Modifier = Modifier) {
    val colors = LocalPrismColors.current
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = PrismType.Body,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = note,
            style = PrismType.Subheadline,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 半透明圆角底，用于行内的次要标签。 */
@Composable
fun BoxTagChip(text: String, modifier: Modifier = Modifier) {
    val colors = LocalPrismColors.current
    Text(
        text = text,
        style = PrismType.Caption1,
        color = colors.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clip(CircleShape)
            .background(colors.onSurface.copy(alpha = 0.08f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

/**
 * 下拉选框：与按钮同高 48 dp 的玻璃胶囊，当前值靠右，后面跟一个朝下的箭头。
 *
 * ThemePage 和 AppStorePage 各写了一份，箭头位置还不一样（一个行内居中、一个靠右），
 * 这里统一成靠右对齐。
 */
@Composable
fun BoxSelector(value: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalPrismColors.current
    val fill = LocalPrismSurface.current.next.colorOf(colors)
    PrismPressSurface(
        shape = CircleShape,
        modifier = modifier
            .height(PrismMetrics.button)
            .prismGlassCapsule(tint = fill),
        delay = false,
        onClick = onClick,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = value,
                style = PrismType.BodyEmphasized,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(4.dp))
            PrismGlyphs.Chevron(
                color = colors.onSurfaceVariant,
                size = 12.dp,
                modifier = Modifier.rotate(90f),
            )
        }
    }
}

/** 统一的简单下拉单选列表。 */
@Composable
fun BoxDropdownList(
    options: List<Pair<String, String>>,
    selected: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    yOffset: Dp = 44.dp,
) {
    PrismDropdownList(
        expanded = true,
        onDismissRequest = onDismiss,
        options = options,
        selected = selected,
        modifier = modifier,
        yOffset = yOffset,
        onSelect = onPick,
    )
}


@Composable
private fun rememberAnchorWidth(): Pair<Modifier, Dp?> {
    var width by remember { mutableStateOf<Dp?>(null) }
    val density = LocalDensity.current
    // 只在宽度真的变了才写回 state：
    // 之前是无条件赋值，每次布局都要触发一次重组（列表里一屏几十个下拉框就是几十次）。
    val modifier = Modifier.onGloballyPositioned { coords ->
        val next = with(density) { coords.size.width.toDp() }
        if (next != width) width = next
    }
    return modifier to width
}

/** Selector pill with its own anchored dropdown list. */
@Composable
fun BoxDropdownSelector(
    value: String,
    options: List<Pair<String, String>>,
    selected: String,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val (anchorModifier, anchorWidth) = rememberAnchorWidth()
    Box(modifier.then(anchorModifier)) {
        BoxSelector(
            value = value,
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth(),
        )
        PrismDropdownList(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            options = options,
            selected = selected,
            onSelect = { onPick(it); expanded = false },
            yOffset = 40.dp,
            width = anchorWidth?.coerceAtLeast(160.dp),
        )
    }
}

/** List row with its own anchored dropdown list, replacing a picker sheet. */
@Composable
fun BoxDropdownRow(
    title: String,
    value: String,
    options: List<Pair<String, String>>,
    selected: String,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    showDivider: Boolean = false,
) {
    var expanded by remember { mutableStateOf(false) }
    val colors = LocalPrismColors.current
    val (anchorModifier, anchorWidth) = rememberAnchorWidth()
    Box(modifier.fillMaxWidth().then(anchorModifier)) {
        PrismListRow(
            title = title,
            subtitle = subtitle,
            leading = leading,
            showDivider = showDivider,
            onClick = { expanded = true },
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BoxTrailingValue(value)
                    Spacer(Modifier.width(6.dp))
                    PrismGlyphs.Chevron(
                        color = colors.onSurfaceVariant,
                        size = 14.dp,
                        modifier = Modifier.rotate(90f),
                    )
                }
            },
        )
        PrismDropdownList(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            options = options,
            selected = selected,
            onSelect = { onPick(it); expanded = false },
            yOffset = if (subtitle == null) 56.dp else 64.dp,
            width = anchorWidth?.coerceAtLeast(160.dp),
        )
    }
}

/** Anchors a dropdown list to a custom trigger, e.g. a bar button. */
@Composable
fun BoxDropdownAnchor(
    options: List<Pair<String, String>>,
    selected: String,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
    yOffset: Dp = 48.dp,
    trigger: @Composable (onClick: () -> Unit) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val (anchorModifier, anchorWidth) = rememberAnchorWidth()
    Box(modifier.then(anchorModifier)) {
        trigger { expanded = true }
        PrismDropdownList(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            options = options,
            selected = selected,
            onSelect = { onPick(it); expanded = false },
            yOffset = yOffset,
            width = anchorWidth?.coerceAtLeast(160.dp),
        )
    }
}

/**
 * 分段控件 + 横向 Pager：点分段切换，左右滑动也能切到相邻分段。
 * 选中态由 pager 的 settledPage 回写，两个方向始终一致。
 */
@Composable
fun BoxSwipeTabs(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    pageModifier: Modifier = Modifier,
    content: @Composable (page: Int) -> Unit,
) {
    if (options.isEmpty()) return
    val pagerState = rememberPagerState(initialPage = selected.coerceIn(0, options.lastIndex)) {
        options.size
    }
    val currentSelected by rememberUpdatedState(selected)
    val currentOnSelect by rememberUpdatedState(onSelect)

    androidx.compose.runtime.LaunchedEffect(selected) {
        val target = selected.coerceIn(0, options.lastIndex)
        if (pagerState.currentPage != target) pagerState.animateScrollToPage(target)
    }
    androidx.compose.runtime.LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.distinctUntilChanged().collect { page ->
            if (page != currentSelected) currentOnSelect.invoke(page)
        }
    }

    Column(modifier) {
        io.github.prism.ui.PrismSegmentedControl(
            options = options,
            selected = selected.coerceIn(0, options.lastIndex),
            onSelect = { idx -> if (idx != currentSelected) currentOnSelect.invoke(idx) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
        )
        HorizontalPager(
            state = pagerState,
            modifier = pageModifier.fillMaxWidth(),
            beyondViewportPageCount = 1,
        ) { page ->
            content(page)
        }
    }
}
