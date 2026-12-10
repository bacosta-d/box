package com.bacosta.d.box

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.LocalPrismSurface
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismEmptyState
import io.github.prism.ui.PrismGlyphs
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismMetrics
import io.github.prism.ui.PrismDropdownList
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismType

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
        Icon(
            Icons.Rounded.Refresh,
            contentDescription = "刷新",
            tint = colors.onSurface,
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
    // 无限循环的旋转：indeterminate 时一直转，到位后由调用方移除本组件
    val transition = rememberInfiniteTransition(label = "loading")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "loading-angle",
    )
    Box(
        modifier
            .fillMaxWidth()
            .padding(vertical = 40.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(
                modifier = Modifier
                    .size(22.dp)
                    // 旋转角在绘制阶段读：只转这一个指示器，不重组整棵树。
                    // 用 .rotate(angle) 会在组合阶段读 angle，动画期间每帧重跑一次组合。
                    .graphicsLayer { rotationZ = angle },
                color = colors.onSurfaceVariant,
                strokeWidth = 2.dp,
                strokeCap = StrokeCap.Round,
            )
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

/** 行内右侧的「复制」按钮。SourcesPage 和 GitHubPage 各写了一遍。 */
@Composable
fun BoxCopyButton(text: String, label: String = "复制") {
    val colors = LocalPrismColors.current
    val context = LocalContext.current
    PrismPressSurface(
        shape = CircleShape,
        delay = false,
        onClick = { copyText(context, text, label) },
    ) {
        Text(
            text = label,
            style = PrismType.Caption2,
            color = colors.primary,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

/**
 * 行内右侧的文字动作。
 *
 * prism 规范里行内不该塞整块按钮，简单的动作就用主色文字，
 * 保持行的克制。BootAnimPage 的「用本机」用的是这个。
 */
@Composable
fun BoxInlineAction(text: String, onClick: () -> Unit) {
    val colors = LocalPrismColors.current
    PrismPressSurface(
        shape = CircleShape,
        delay = false,
        onClick = onClick,
    ) {
        Text(
            text = text,
            style = PrismType.Caption2,
            color = colors.primary,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

/** 行首图标槽：20dp、次要前景色、无彩色底块。 */
@Composable
fun BoxLeadingGlyph(icon: ImageVector) {
    val colors = LocalPrismColors.current
    Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.onSurfaceVariant,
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
        modifier = modifier
            .clip(CircleShape)
            .background(colors.onSurface.copy(alpha = 0.08f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

/**
 * 下拉选框：36 dp 圆角条，当前值靠右，后面跟一个朝下的箭头。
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
        modifier = modifier.height(PrismMetrics.buttonSection),
        fill = fill,
        delay = false,
        onClick = onClick,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = value,
                style = PrismType.SubheadlineEmphasized,
                color = colors.onSurface,
                maxLines = 1,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            PrismGlyphs.Chevron(
                color = colors.onSurfaceVariant,
                size = 12.dp,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .rotate(90f),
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
    val modifier = Modifier.onGloballyPositioned { width = with(density) { it.size.width.toDp() } }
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
