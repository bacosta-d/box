package com.bacosta.d.box.lan.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DevicesOther
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Tablet
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.lan.model.DeviceType
import io.github.prism.ui.ListInset
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.LocalPrismSurface
import io.github.prism.ui.PrismHairline
import io.github.prism.ui.PrismMetrics
import io.github.prism.ui.PrismPressable
import io.github.prism.ui.PrismType
import io.github.prism.ui.squircle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 一行列表内容，度量照 prism 的 list row：左右 16（宽屏 20）、单行 53、双行 62、
 * leading 24 槽 + 16 间距、发丝线从标题起点画到右内边距。
 *
 * 与 PrismListRow 的差别只有两个：支持 [footer]（行内进度条）与长按。
 */
@Composable
fun MxRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    showDivider: Boolean = false,
    subtitleColor: Color? = null,
    titleColor: Color? = null,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
) {
    val colors = LocalPrismColors.current
    val leadingInset = ListInset.leading()
    val trailingInset = ListInset.trailing()
    val textStart = if (leading == null) {
        leadingInset
    } else {
        leadingInset + PrismMetrics.listLeadingSlot + PrismMetrics.listTitleGap
    }
    val vertical = if (subtitle == null) PrismMetrics.listRowPadding else PrismMetrics.listTwoLinePadding

    val body: @Composable ColumnScope.() -> Unit = {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = PrismMetrics.listRowMinHeight)
                .padding(
                    start = leadingInset,
                    end = trailingInset,
                    top = vertical,
                    bottom = vertical,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                Box(Modifier.width(PrismMetrics.listLeadingSlot), contentAlignment = Alignment.CenterStart) {
                    leading()
                }
                Spacer(Modifier.width(PrismMetrics.listTitleGap))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MxType.Primary,
                    color = titleColor ?: colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MxType.Secondary,
                        color = subtitleColor ?: colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(8.dp))
                trailing()
            }
        }
        if (footer != null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(start = textStart, end = trailingInset, top = 2.dp, bottom = 8.dp),
            ) { footer() }
        }
        if (showDivider) {
            Box(Modifier.fillMaxWidth().padding(start = textStart, end = trailingInset)) { PrismHairline() }
        }
    }

    if (onClick == null && onLongClick == null) {
        Column(modifier.fillMaxWidth(), content = body)
    } else {
        PrismPressable(
            shape = RectangleShape,
            modifier = modifier.fillMaxWidth(),
            delay = true,
            onClick = { onClick?.invoke() },
            onLongClick = onLongClick,
        ) {
            Column(Modifier.fillMaxWidth(), content = body)
        }
    }
}

/** 行内进度条：3 dp，圆角，主色填充在 onSurface 12% 的轨道上。 */
@Composable
fun MxProgress(
    progress: Float,
    modifier: Modifier = Modifier,
    color: Color? = null,
    track: Color? = null,
) {
    val colors = LocalPrismColors.current
    Box(
        modifier
            .fillMaxWidth()
            .height(3.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(track ?: colors.onSurface.copy(alpha = 0.12f)),
    ) {
        Box(
            Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .fillMaxHeight()
                .background(color ?: colors.primary),
        )
    }
}

/** 一个圆点：8 dp，用于「在线」这类状态，不用文字徽章。 */
@Composable
fun MxDot(color: Color, size: Dp = 8.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(color))
}

/** 行尾的短动作文字（取消 / 打开 / 重发）。 */
@Composable
fun MxAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color? = null,
    enabled: Boolean = true,
) {
    val colors = LocalPrismColors.current
    val ink = color ?: colors.primary
    PrismPressable(
        shape = CircleShape,
        modifier = modifier,
        enabled = enabled,
        delay = false,
        onClick = onClick,
    ) {
        Text(
            text = text,
            style = MxType.SecondaryEmphasized,
            color = if (enabled) ink else ink.copy(alpha = 0.38f),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

/**
 * prism 里没有文本输入组件：一个圆角填充块（比所在层高一级）+ 17/22 正文 +
 * 主色光标，空值时在正文位置放占位字。
 */
@Composable
fun MxTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    enabled: Boolean = true,
    singleLine: Boolean = true,
    minHeight: Dp = 44.dp,
) {
    val colors = LocalPrismColors.current
    val fill = LocalPrismSurface.current.next.colorOf(colors)
    Box(
        modifier
            .clip(squircle(12.dp))
            .background(fill)
            .heightIn(min = minHeight)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = singleLine,
            maxLines = if (singleLine) 1 else 4,
            textStyle = PrismType.Body.copy(color = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.5f)),
            cursorBrush = SolidColor(colors.primary),
            modifier = Modifier.fillMaxWidth(),
            decorationBox = { inner ->
                Box {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = PrismType.Body,
                            color = colors.onSurfaceVariant.copy(alpha = 0.7f),
                            maxLines = 1,
                        )
                    }
                    inner()
                }
            },
        )
    }
}

/** 一个列表的底部留白：让最后一行能滚出浮动 Dock 的遮挡。 */
@Composable
fun dockBottomPadding(): Dp =
    PrismMetrics.dockHeight + PrismMetrics.dockEdgeMargin + 16.dp +
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

// ---------------------------------------------------------------- 图标与文案

fun deviceIcon(type: DeviceType): ImageVector = when (type) {
    DeviceType.PHONE -> Icons.Outlined.PhoneAndroid
    DeviceType.TABLET -> Icons.Outlined.Tablet
    DeviceType.DESKTOP -> Icons.Outlined.Computer
    DeviceType.LAPTOP -> Icons.Outlined.Laptop
    DeviceType.UNKNOWN -> Icons.Outlined.DevicesOther
}

fun deviceTypeLabel(type: DeviceType): String = when (type) {
    DeviceType.PHONE -> "手机"
    DeviceType.TABLET -> "平板"
    DeviceType.DESKTOP -> "台式机"
    DeviceType.LAPTOP -> "笔记本"
    DeviceType.UNKNOWN -> "未知设备"
}

fun fileIcon(mimeType: String?): ImageVector = when {
    mimeType == null -> Icons.Outlined.InsertDriveFile
    mimeType.startsWith("image/") -> Icons.Outlined.Image
    mimeType.startsWith("video/") -> Icons.Outlined.VideoFile
    mimeType.startsWith("audio/") -> Icons.Outlined.AudioFile
    mimeType.startsWith("text/") -> Icons.Outlined.Description
    else -> Icons.Outlined.InsertDriveFile
}

/**
 * 行首的设备字形：24 dp，`onSurfaceVariant` 中性灰，无底块。
 * 图标是次要信息，不跟主色抢注意力 —— 主色留给选中态和唯一动作。
 */
@Composable
fun DeviceGlyph(type: DeviceType, modifier: Modifier = Modifier) {
    val colors = LocalPrismColors.current
    Icon(
        imageVector = deviceIcon(type),
        contentDescription = null,
        tint = colors.onSurfaceVariant,
        modifier = modifier.size(24.dp),
    )
}

// ---------------------------------------------------------------- 时间与大小

private val stampFormat = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())

fun formatTimestamp(ts: Long): String = stampFormat.format(Date(ts))

fun formatRelative(ts: Long): String {
    val diff = System.currentTimeMillis() - ts
    return when {
        diff < 60_000 -> "刚刚"
        diff < 3_600_000 -> "${diff / 60_000} 分钟前"
        diff < 86_400_000 -> "${diff / 3_600_000} 小时前"
        else -> stampFormat.format(Date(ts))
    }
}

fun formatSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024))
    else -> String.format(Locale.US, "%.1f GB", bytes / (1024.0 * 1024 * 1024))
}
