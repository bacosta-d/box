package com.bacosta.d.box

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.PrismEasing
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismType

/**
 * 本机页的小部件卡片。用户可以按需显示 / 隐藏（标题栏「管理卡片」→ 编辑模式），
 * 顺序即展示顺序。
 *
 * [id] 是持久化标识，**不要改**，改了老用户的隐藏记录会失效。
 */
enum class DashboardWidget(
    val id: String,
    val title: String,
    val summary: String,
    val icon: ImageVector,
    /** 是否显示移除角标；现在所有卡片都可移除。 */
    val removable: Boolean = true,
) {
    STATUS(
        id = "status",
        title = "状态",
        summary = "机型、系统版本、处理器与刷新",
        icon = Icons.Rounded.Devices,
    ),
    CPU(
        id = "cpu",
        title = "实时负载",
        summary = "各核心实时频率与频谱",
        icon = Icons.AutoMirrored.Rounded.TrendingUp,
    ),
    PARSE(
        id = "parse",
        title = "万能解析",
        summary = "粘贴 GitHub、网盘或视频链接直接下载",
        icon = Icons.Rounded.AutoAwesome,
    ),
    FAVORITES(
        id = "favorites",
        title = "工具收藏",
        summary = "常用工具一键直达",
        icon = Icons.Rounded.Star,
    ),
    BING(
        id = "bing",
        title = "每日必应",
        summary = "今天的必应壁纸，可看大图或设为桌面",
        icon = Icons.Rounded.Image,
    ),
    MUSIC(
        id = "music",
        title = "音乐",
        summary = "在面板页直接控制播放，点击进入音乐工具",
        icon = Icons.Rounded.MusicNote,
    ),
    DOWNLOADS(
        id = "downloads",
        title = "下载任务",
        summary = "活跃下载进度，支持暂停与继续",
        icon = Icons.Rounded.Download,
    ),
    RSS(
        id = "rss",
        title = "RSS 未读",
        summary = "未读数量与最新文章",
        icon = Icons.Rounded.RssFeed,
    ),
    NOTES(
        id = "notes",
        title = "置顶笔记",
        summary = "最近更新或置顶的 Markdown 笔记",
        icon = Icons.Rounded.Description,
    ),
    CLIP(
        id = "clip",
        title = "剪贴板",
        summary = "最近复制的内容，点一下再次复制",
        icon = Icons.Rounded.ContentPaste,
    ),
    RECENT(
        id = "recent",
        title = "最近使用",
        summary = "自动记录打开过的工具",
        icon = Icons.Rounded.History,
    ),
    BATTERY(
        id = "battery",
        title = "电池",
        summary = "电量、温度、充电功率与健康度",
        icon = Icons.Rounded.BatteryChargingFull,
    ),
    PRIVACY(
        id = "privacy",
        title = "隐私体检",
        summary = "敏感权限授权情况与高风险应用",
        icon = Icons.Rounded.Security,
    ),
    AUTOMATION(
        id = "automation",
        title = "自动化",
        summary = "规则开关与最近一次触发结果",
        icon = Icons.Rounded.AutoMode,
    );

    companion object {
        fun fromId(id: String): DashboardWidget? = entries.firstOrNull { it.id == id }

        /**
         * 当前要显示的卡片。
         *
         * [hidden] 存的是用户隐藏掉的 id；[order] 是用户排好的 id 顺序，
         * 不在 [order] 里的（如新增卡片）按枚举默认顺序排在后面。
         */
        fun shown(hidden: Set<String>, order: List<String> = emptyList()): List<DashboardWidget> {
            val visible = entries.filter { it.id !in hidden }
            if (order.isEmpty()) return visible
            val positions = HashMap<String, Int>(order.size)
            order.forEachIndexed { index, id -> positions.putIfAbsent(id, index) }
            return visible.sortedBy { widget -> positions[widget.id] ?: Int.MAX_VALUE }
        }

        /** 尚未显示、可以添加的卡片。 */
        fun addable(hidden: Set<String>): List<DashboardWidget> =
            entries.filter { it.id in hidden }
    }
}

/**
 * 编辑模式下的卡片外壳：进入编辑时做一次 180ms 的轻微收放（ease-out，
 * 不从 scale(0) 出现），然后保持静止，右上角排列上移 / 下移 / 移除角标。
 *
 * 不再做持续摆动：编辑态是低频操作，持续动画只会分散注意力、增加耗电。
 */
@Composable
fun EditableCard(
    widget: DashboardWidget,
    editing: Boolean,
    onRemove: () -> Unit,
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
    onMoveUp: () -> Unit = {},
    onMoveDown: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    if (!editing) {
        content()
        return
    }
    val colors = LocalPrismColors.current
    // 进入编辑态时卡片从 0.98 回正到 1，只做一次；用主题化的强 ease-out。
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val editScale by animateFloatAsState(
        targetValue = if (entered) 1f else 0.98f,
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = 180,
            easing = PrismEasing.Out,
        ),
        label = "editScale",
    )

    // 角标压在卡片**内部**的右上角：卡片自带 16dp 外边距，再往里收一点就不会盖住标题，
    // 也不会像之前那样伸到卡片外面、和 Dock 叠在一起。
    // 右上角一排：上移 / 下移 / 移除（排序用小箭头，移除用红色 ✕）
    Box {
        Box(
            Modifier.graphicsLayer {
                scaleX = editScale
                scaleY = editScale
                transformOrigin = TransformOrigin.Center
            },
        ) { content() }
        Box(
            Modifier
                .matchParentSize()
                .padding(horizontal = 16.dp)
                .padding(top = 6.dp, end = 6.dp),
            contentAlignment = Alignment.TopEnd,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (canMoveUp) {
                    EditIconButton(
                        icon = Icons.Rounded.KeyboardArrowUp,
                        desc = "上移${widget.title}",
                        fill = colors.surfaceContainerHigh,
                        tint = colors.onSurface,
                        onClick = onMoveUp,
                    )
                    Spacer(Modifier.width(4.dp))
                }
                if (canMoveDown) {
                    EditIconButton(
                        icon = Icons.Rounded.KeyboardArrowDown,
                        desc = "下移${widget.title}",
                        fill = colors.surfaceContainerHigh,
                        tint = colors.onSurface,
                        onClick = onMoveDown,
                    )
                    Spacer(Modifier.width(4.dp))
                }
                EditIconButton(
                    icon = Icons.Rounded.Close,
                    desc = "移除${widget.title}",
                    fill = colors.error,
                    tint = colors.onError,
                    onClick = onRemove,
                )
            }
        }
    }
}

@Composable
private fun EditIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String,
    fill: androidx.compose.ui.graphics.Color,
    tint: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
) {
    PrismPressSurface(
        shape = CircleShape,
        modifier = Modifier.size(26.dp),
        fill = fill,
        delay = false,
        pressScale = 0.88f,
        onClick = onClick,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = desc, tint = tint, modifier = Modifier.size(15.dp))
        }
    }
}


/** 编辑模式下的可添加卡片行：左侧加号 + 图标 + 标题与说明。 */
@Composable
fun AddableCardRow(widget: DashboardWidget, onAdd: () -> Unit) {
    val colors = LocalPrismColors.current
    PrismCard(
        modifier = Modifier.padding(horizontal = 16.dp),
        padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        radius = PrismCorners.md,
        onClick = onAdd,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PrismPressSurface(
                shape = CircleShape,
                modifier = Modifier.size(34.dp),
                fill = colors.primary,
                delay = false,
                onClick = onAdd,
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Rounded.Add,
                        contentDescription = "添加${widget.title}",
                        tint = colors.onPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                Icon(
                    widget.icon,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = widget.title,
                    style = PrismType.Headline,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = widget.summary,
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 编辑模式下的「可添加」分组：空时给出说明。 */
@Composable
fun AddableCardsSection(hidden: Set<String>, onAdd: (DashboardWidget) -> Unit) {
    val addable = DashboardWidget.addable(hidden)
    Spacer(Modifier.height(18.dp))
    PrismSectionHeader("可添加的卡片")
    if (addable.isEmpty()) {
        PrismListGroup {
            PrismListRow(
                title = "所有卡片都在页面上了",
                subtitle = "移除的卡片会出现在这里",
            )
        }
    } else {
        Column {
            addable.forEach { widget ->
                AddableCardRow(widget) { onAdd(widget) }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}
