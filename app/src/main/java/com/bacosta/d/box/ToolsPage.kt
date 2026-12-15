package com.bacosta.d.box

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material3.Icon
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.AppShortcut
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Inventory
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MailOutline
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.AutoDelete
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Hardware
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.SettingsEthernet
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismType

data class ToolItem(
    val title: String,
    val subtitle: String,
    val category: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

private val categories = listOf("全部", "系统", "网络", "美化", "娱乐", "其他")

/**
 * 工具箱最近一次构建出来的工具列表（含各工具的 onClick）。
 *
 * 本机页的「工具收藏」卡要能直接打开工具，而工具的回调是在 ToolPage 里拼起来的，
 * 所以由工具箱把这份列表交给进程内的一个简单容器，宿主直接从 [ToolsRegistry.tools] 取。
 */
object ToolsRegistry {
    /** Compose 可观察：工具箱重建列表时本机页的收藏卡也随之更新。 */
    var tools: List<ToolItem>
        get() = toolsSnapshot.value
        set(value) {
            toolsSnapshot.value = value
        }
}

private val toolsSnapshot = androidx.compose.runtime.mutableStateOf<List<ToolItem>>(emptyList())

@Composable
fun ToolsPage(
    listState: LazyGridState = rememberLazyGridState(),
    /** 从本机页收藏卡点过来的工具标题：命中即执行它的 onClick。 */
    openTool: String? = null,
    onOpenToolConsumed: () -> Unit = {},
    onOpenDefaultApps: () -> Unit,
    onOpenCrashLogs: () -> Unit,
    onOpenGlassDock: () -> Unit,
    onOpenTerminal: () -> Unit,
    onOpenAppManager: () -> Unit,
    onOpenGithub: () -> Unit,
    onOpenSpeed: () -> Unit,
    onOpenStorage: () -> Unit,
    onOpenAppCaches: () -> Unit,
    onOpenNetworkDiag: () -> Unit,
    onOpenProps: () -> Unit,
    onOpenBattery: () -> Unit,
    onOpenHardware: () -> Unit,
    onOpenMedia: () -> Unit,
    onOpenClipText: () -> Unit,
    onOpenActivityProcess: () -> Unit,
    onOpenFlash: () -> Unit,
    onOpenTheme: () -> Unit,
    onOpenAppStore: () -> Unit,
    onOpenLan: () -> Unit,
    onOpenBootAnim: () -> Unit,
    onOpenProcessTextManager: () -> Unit,
    onOpenCloudParse: () -> Unit,
    onOpenVideoParse: () -> Unit,
    onOpenWallpaper: () -> Unit,
    onOpenWallpaperGallery: () -> Unit,
    onOpenGhostMode: () -> Unit,
    onOpenTempMail: () -> Unit,
    onOpenMusic: () -> Unit,
    onOpenPodcast: () -> Unit,
    onOpenRadio: () -> Unit,
    onOpenRss: () -> Unit,
    onOpenNovel: () -> Unit,
) {
    val colors = LocalPrismColors.current
    val context = LocalContext.current
    var category by remember { mutableIntStateOf(0) }
    var keyword by remember { mutableStateOf("") }

    // 工具表只在回调变化时重建一次；原先每次重组都会重新分配 18 个 ToolItem，
    // 切页与滑动期间这些新对象会让整张网格参与重组。
    val tools = remember(onOpenDefaultApps, onOpenCrashLogs, onOpenGlassDock, onOpenTerminal, onOpenAppManager, onOpenGithub, onOpenSpeed, onOpenStorage, onOpenAppCaches, onOpenProps, onOpenBattery, onOpenHardware, onOpenMedia, onOpenClipText, onOpenNetworkDiag, onOpenActivityProcess, onOpenFlash, onOpenTheme, onOpenAppStore, onOpenLan, onOpenBootAnim, onOpenProcessTextManager, onOpenCloudParse, onOpenVideoParse, onOpenWallpaper, onOpenWallpaperGallery, onOpenGhostMode, onOpenTempMail, onOpenMusic, onOpenPodcast, onOpenRadio, onOpenRss, onOpenNovel) {
        listOf(
            ToolItem(
                title = "默认应用",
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
                subtitle = "卸载、禁用、冻结、导出安装包与签名检查",
                category = "系统",
                icon = Icons.Rounded.Inventory,
                onClick = onOpenAppManager,
            ),
            ToolItem(
                title = "存储分析",
                subtitle = "大文件、失效目录与应用缓存清理",
                category = "系统",
                icon = Icons.Rounded.Storage,
                onClick = onOpenStorage,
            ),
            ToolItem(
                title = "系统属性",
                subtitle = "build.prop / getprop，resetprop 写入",
                category = "系统",
                icon = Icons.Rounded.Tune,
                onClick = onOpenProps,
            ),
            ToolItem(
                title = "电池与唤醒",
                subtitle = "耗电估算与唤醒锁，只读分析",
                category = "系统",
                icon = Icons.Rounded.BatterySaver,
                onClick = onOpenBattery,
            ),
            ToolItem(
                title = "硬件自检",
                subtitle = "屏幕纯色、触摸画板与传感器实时值",
                category = "系统",
                icon = Icons.Rounded.Hardware,
                onClick = onOpenHardware,
            ),
            ToolItem(
                title = "应用缓存",
                subtitle = "按应用清理缓存，聊天记录不动",
                category = "系统",
                icon = Icons.Rounded.AutoDelete,
                onClick = onOpenAppCaches,
            ),
            ToolItem(
                title = "Activity 和进程",
                subtitle = "直接打开 Activity，管理运行中的进程",
                category = "系统",
                icon = Icons.Rounded.AppShortcut,
                onClick = onOpenActivityProcess,
            ),
            ToolItem(
                title = "分区刷写",
                subtitle = "把 img 写入块设备分区",
                category = "系统",
                icon = Icons.Rounded.Memory,
                onClick = onOpenFlash,
            ),
            ToolItem(
                title = "文本选中选项",
                subtitle = "删除或恢复菜单里各 App 加的选项",
                category = "系统",
                icon = Icons.Rounded.SelectAll,
                onClick = onOpenProcessTextManager,
            ),
            ToolItem(
                title = "幽灵模式",
                subtitle = "来电不可达，移动数据继续可用",
                category = "系统",
                icon = Icons.Rounded.VisibilityOff,
                onClick = onOpenGhostMode,
            ),
            ToolItem(
                title = "临时邮箱",
                subtitle = "一次性邮箱，接收验证码",
                category = "网络",
                icon = Icons.Rounded.MailOutline,
                onClick = onOpenTempMail,
            ),
            ToolItem(
                title = "音乐",
                subtitle = "网易云、QQ、酷我、JOOX 搜索播放与下载",
                category = "娱乐",
                icon = Icons.Rounded.LibraryMusic,
                onClick = onOpenMusic,
            ),
            ToolItem(
                title = "播客",
                subtitle = "RSS 订阅、Apple 发现、单集播放与下载",
                category = "娱乐",
                icon = Icons.Rounded.Podcasts,
                onClick = onOpenPodcast,
            ),
            ToolItem(
                title = "电台",
                subtitle = "国内在线电台，按标签与关键词收听",
                category = "娱乐",
                icon = Icons.Rounded.Radio,
                onClick = onOpenRadio,
            ),
            ToolItem(
                title = "rss订阅",
                subtitle = "RSS / Atom 订阅与文章阅读",
                category = "娱乐",
                icon = Icons.Rounded.RssFeed,
                onClick = onOpenRss,
            ),
            ToolItem(
                title = "小说",
                subtitle = "书源搜索、书架与章节阅读",
                category = "娱乐",
                icon = Icons.Rounded.Book,
                onClick = onOpenNovel,
            ),
            ToolItem(
                title = "GitHub 解析",
                subtitle = "解析 release 资产与镜像地址",
                category = "网络",
                icon = Icons.Rounded.CloudDownload,
                onClick = onOpenGithub,
            ),
            ToolItem(
                title = "云盘解析",
                subtitle = "夸克、UC、蓝奏云直链解析",
                category = "网络",
                icon = Icons.Rounded.FolderOpen,
                onClick = onOpenCloudParse,
            ),
            ToolItem(
                title = "视频解析",
                subtitle = "抖音、快手、微博、B 站直链解析",
                category = "网络",
                icon = Icons.Rounded.Movie,
                onClick = onOpenVideoParse,
            ),
            ToolItem(
                title = "Cloudflare 测速",
                subtitle = "延迟、下行与上行的实测带宽",
                category = "网络",
                icon = Icons.Rounded.Speed,
                onClick = onOpenSpeed,
            ),
            ToolItem(
                title = "网络诊断",
                subtitle = "DNS 查询、局域网扫描与端口探测",
                category = "网络",
                icon = Icons.Rounded.SettingsEthernet,
                onClick = onOpenNetworkDiag,
            ),
            ToolItem(
                title = "应用商店",
                subtitle = "搜应用宝直链，点了交给系统下载",
                category = "网络",
                icon = Icons.Rounded.Storefront,
                onClick = onOpenAppStore,
            ),
            ToolItem(
                title = "小米主题",
                subtitle = "搜索主题与字体，直链交给系统下载",
                category = "美化",
                icon = Icons.Rounded.Palette,
                onClick = onOpenTheme,
            ),
            ToolItem(
                title = "局域网会话",
                subtitle = "同一 Wi-Fi 下聊天和传文件",
                category = "网络",
                icon = Icons.Rounded.WifiTethering,
                onClick = onOpenLan,
            ),
            ToolItem(
                title = "媒体处理",
                subtitle = "图片压缩、视频截帧、提取音频",
                category = "其他",
                icon = Icons.Rounded.PermMedia,
                onClick = onOpenMedia,
            ),
            ToolItem(
                title = "剪贴板与文本",
                subtitle = "剪贴板历史、JSON / Base64 / URL 处理",
                category = "其他",
                icon = Icons.Rounded.ContentPaste,
                onClick = onOpenClipText,
            ),
            ToolItem(
                title = "玻璃 Dock",
                subtitle = "给壁纸加一条毛玻璃栏",
                category = "美化",
                icon = Icons.Rounded.Layers,
                onClick = onOpenGlassDock,
            ),
            ToolItem(
                title = "氢壁纸",
                subtitle = "主图加底图，合成一张壁纸",
                category = "美化",
                icon = Icons.Rounded.Wallpaper,
                onClick = onOpenWallpaper,
            ),
            ToolItem(
                title = "壁纸图库",
                subtitle = "4K 高清壁纸，下载或直接设为壁纸",
                category = "美化",
                icon = Icons.Rounded.PhotoLibrary,
                onClick = onOpenWallpaperGallery,
            ),
            ToolItem(
                title = "开机动画",
                subtitle = "视频 / GIF / 图片序列生成 bootanimation.zip 与模块",
                category = "美化",
                icon = Icons.Rounded.Animation,
                onClick = onOpenBootAnim,
            ),
        )
    }

    // 使用频率只在进入页面时读一次 SharedPreferences；不放在重组路径里反复解析字符串
    val prefs = remember { BoxPrefs(context) }
    val opens = remember { runCatching { prefs.toolOpens() }.getOrDefault(emptyMap()) }
    // 收藏：长按工具卡片切换
    var favorites by remember { mutableStateOf(prefs.favoriteTools) }
    val byCategory = remember(category, opens, favorites) {
        if (category == 0) {
            // 「全部」排序：收藏最前，其次按点开次数，从没用过的保持原顺序垫在后面
            val original = tools.withIndex().associate { it.value.title to it.index }
            tools.sortedWith(
                compareByDescending<ToolItem> { it.title in favorites }
                    .thenByDescending { opens[it.title] ?: 0 }
                    .thenBy { original[it.title] ?: Int.MAX_VALUE },
            )
        } else {
            tools.filter { it.category == categories[category] }
        }
    }
    // 搜索框有关键词时跨分类过滤标题与副标题；空关键词回到分类视图
    val keyword0 = keyword.trim()
    val shown = remember(byCategory, keyword0, tools) {
        if (keyword0.isEmpty()) {
            byCategory
        } else {
            tools.filter {
                it.title.contains(keyword0, ignoreCase = true) ||
                    it.subtitle.contains(keyword0, ignoreCase = true)
            }
        }
    }

    // 本机页的收藏卡要和工具箱用同一份列表，交给宿主按当前回调构建
    remember(tools) { ToolsRegistry.tools = tools }

    // 本机页的收藏卡直接点名要开某个工具：找到就执行，然后清掉这条请求
    LaunchedEffect(openTool, tools) {
        val wanted = openTool ?: return@LaunchedEffect
        val tool = tools.firstOrNull { it.title == wanted }
        onOpenToolConsumed()
        tool?.onClick?.invoke()
    }

    PrismScaffold(title = "工具箱", subtitle = "${tools.size} 个工具") { padding ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = withDockBottom(padding),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    Modifier
                        .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 6.dp)
                        .horizontalScroll(rememberScrollState()),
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
            item(span = { GridItemSpan(maxLineSpan) }) {
                PrismSearchField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    placeholder = "搜工具名或功能",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            if (shown.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        text = if (keyword0.isEmpty()) "这个分类还没有工具" else "没有匹配“$keyword0”的工具",
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp),
                    )
                }
            }
            // 工具标题唯一且稳定，做 key：重组时 Compose 能对号入座，
            // 不会因为列表顺序变化而把每个卡片的局部状态串位。
            itemsIndexed(shown, key = { _, tool -> tool.title }) { index, tool ->
                ToolCard(
                    favorite = tool.title in favorites,
                    onLongClick = {
                        val added = prefs.toggleFavoriteTool(tool.title)
                        favorites = prefs.favoriteTools
                        toast(context, if (added) "已收藏「${tool.title}」" else "已取消收藏")
                    },
                    tool = tool,
                    modifier = Modifier.padding(
                        start = if (index % 4 == 0) 16.dp else 0.dp,
                        end = if (index % 4 == 3) 16.dp else 0.dp,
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
fun ToolCard(
    tool: ToolItem,
    modifier: Modifier = Modifier,
    favorite: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val colors = LocalPrismColors.current
    val context = LocalContext.current
    // 与面板页「工具收藏」卡同一套样式：小方块里图标在上、名称在下，去掉副标题与分类。
    PrismPressSurface(
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.height(72.dp),
        delay = false,
        onClick = {
            // 记一次使用，下次进工具箱就按真实使用频率排
            runCatching { BoxPrefs(context).recordToolOpen(tool.title) }
            onClick()
        },
        onLongClick = onLongClick,
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 4.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                tool.icon,
                contentDescription = null,
                // 收藏不再用强调色，统一用图标色，靠下方名称的字重区分
                tint = colors.onSurface,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = tool.title,
                style = PrismType.Footnote,
                color = colors.onSurface,
                // 收藏的工具加粗，普通工具保持常规字重
                fontWeight = if (favorite) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
