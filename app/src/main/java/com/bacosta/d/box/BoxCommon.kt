package com.bacosta.d.box

import android.content.Context
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.PrismSheetHeader
import io.github.prism.ui.LocalPrismSurface
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismEmptyState
import io.github.prism.ui.PrismGlyphs
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismMetrics
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.PrismScaffold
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
                    .rotate(angle),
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

/**
 * 从底部弹出的单选列表。
 *
 * 之前 ThemePage / AppStorePage / DefaultAppsPage 各有一份，
 * 其中 AppStorePage 那份是手写的行和分隔线。这里统一走 PrismListRow，
 * 选中态用主色勾号（prism 规范：选择态是标记，不是整块容器色）。
 */
@Composable
fun BoxPickerSheet(
    title: String,
    options: List<Pair<String, String>>,
    selected: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
    footer: @Composable (() -> Unit)? = null,
) {
    val colors = LocalPrismColors.current
    PrismModalSheet(
        onDismissRequest = onDismiss,
        skipPartiallyExpanded = true,
    ) {
        Column(Modifier.fillMaxWidth()) {
            PrismSheetHeader(title = title)
            // 选项可能很多（线程数 16 项、分片 64 项）：整组放进可滚动的 LazyColumn，
            // 并限制最大高度，否则超出 sheet 高度的行既滑不动也点不到。
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
            ) {
                item {
                    PrismListGroup {
                        options.forEachIndexed { index, (value, label) ->
                            PrismListRow(
                                title = label,
                                showDivider = index != options.lastIndex,
                                onClick = {
                                    onPick(value)
                                    onDismiss()
                                },
                                trailing = if (value == selected) {
                                    {
                                        Icon(
                                            Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = colors.primary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                } else {
                                    null
                                },
                            )
                        }
                    }
                }
            }
            footer?.let {
                Spacer(Modifier.height(14.dp))
                it()
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
