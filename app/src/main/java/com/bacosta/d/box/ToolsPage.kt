package com.bacosta.d.box

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.AppShortcut
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Inventory
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismType

private data class ToolItem(
    val title: String,
    val subtitle: String,
    val category: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

private val categories = listOf("全部", "系统", "其他", "网络")

@Composable
fun ToolsPage(
    onOpenDefaultApps: () -> Unit,
    onOpenCrashLogs: () -> Unit,
    onOpenGlassDock: () -> Unit,
    onOpenTerminal: () -> Unit,
    onOpenAppManager: () -> Unit,
    onOpenGithub: () -> Unit,
    onOpenShortcut: () -> Unit,
    onOpenFlash: () -> Unit,
) {
    val colors = LocalPrismColors.current
    var category by remember { mutableIntStateOf(0) }

    val tools = listOf(
        ToolItem(
            title = "默认应用管理",
            subtitle = "安装器、下载器与各种打开方式",
            category = "系统",
            icon = Icons.Rounded.Apps,
            onClick = onOpenDefaultApps,
        ),
        ToolItem(
            title = "系统异常日志",
            subtitle = "dropbox、tombstone 与崩溃缓冲区",
            category = "系统",
            icon = Icons.Rounded.BugReport,
            onClick = onOpenCrashLogs,
        ),
        ToolItem(
            title = "终端",
            subtitle = "root shell，直接执行系统命令",
            category = "系统",
            icon = Icons.Rounded.Terminal,
            onClick = onOpenTerminal,
        ),
        ToolItem(
            title = "应用管理",
            subtitle = "卸载、禁用与恢复系统应用",
            category = "系统",
            icon = Icons.Rounded.Inventory,
            onClick = onOpenAppManager,
        ),
        ToolItem(
            title = "GitHub 解析",
            subtitle = "解析 release 资产与镜像地址",
            category = "网络",
            icon = Icons.Rounded.CloudDownload,
            onClick = onOpenGithub,
        ),
        ToolItem(
            title = "快捷方式",
            subtitle = "直接打开已导出的 Activity",
            category = "系统",
            icon = Icons.Rounded.AppShortcut,
            onClick = onOpenShortcut,
        ),
        ToolItem(
            title = "分区刷写",
            subtitle = "把 img 写入块设备分区",
            category = "系统",
            icon = Icons.Rounded.Memory,
            onClick = onOpenFlash,
        ),
        ToolItem(
            title = "玻璃 Dock",
            subtitle = "给壁纸加一条毛玻璃栏",
            category = "其他",
            icon = Icons.Rounded.Layers,
            onClick = onOpenGlassDock,
        ),
    )
    val shown = if (category == 0) tools else tools.filter { it.category == categories[category] }

    PrismScaffold(title = "工具箱", subtitle = "${tools.size} 个工具") { padding ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxSize(),
            contentPadding = withDockBottom(padding),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    categories.forEachIndexed { index, name ->
                        PrismChip(
                            text = name,
                            selected = category == index,
                            onClick = { category = index },
                        )
                    }
                }
            }
            itemsIndexed(shown) { index, tool ->
                ToolCard(
                    tool = tool,
                    modifier = Modifier.padding(
                        start = if (index % 2 == 0) 16.dp else 0.dp,
                        end = if (index % 2 == 0) 0.dp else 16.dp,
                    ),
                    onClick = tool.onClick,
                )
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}

@Composable
private fun ToolCard(tool: ToolItem, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = LocalPrismColors.current
    PrismCard(
        modifier = modifier,
        padding = PaddingValues(18.dp),
        radius = PrismCorners.xl,
        onClick = onClick,
    ) {
        Text(
            text = tool.title,
            style = PrismType.Headline,
            color = colors.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(38.dp))
        Text(
            text = tool.category,
            style = PrismType.Footnote,
            color = colors.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Icon(
            imageVector = tool.icon,
            contentDescription = null,
            tint = colors.primary,
            modifier = Modifier.size(22.dp),
        )
    }
}
