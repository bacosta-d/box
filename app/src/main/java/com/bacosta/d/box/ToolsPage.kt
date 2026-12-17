package com.bacosta.d.box

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Book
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
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.SettingsEthernet
import androidx.compose.material.icons.rounded.SaveAlt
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.LocalPrismSurface
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSheetHeader
import io.github.prism.ui.PrismType
import com.bacosta.d.box.widget.PanelWidgets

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
    onOpenNetworkDiag: () -> Unit,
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
    onOpenShareSave: () -> Unit,
    onOpenZhuiju: () -> Unit,
    onOpenResourceIndex: () -> Unit,
) {
    val colors = LocalPrismColors.current
    val context = LocalContext.current
    var category by remember { mutableIntStateOf(0) }
    var keyword by remember { mutableStateOf("") }
    var actionTool by remember { mutableStateOf<ToolItem?>(null) }

    // 工具表只在回调变化时重建一次；原先每次重组都会重新分配 18 个 ToolItem，
    // 切页与滑动期间这些新对象会让整张网格参与重组。
    val tools = remember(onOpenDefaultApps, onOpenCrashLogs, onOpenGlassDock, onOpenTerminal, onOpenAppManager, onOpenGithub, onOpenSpeed, onOpenStorage, onOpenClipText, onOpenNetworkDiag, onOpenActivityProcess, onOpenFlash, onOpenTheme, onOpenAppStore, onOpenLan, onOpenBootAnim, onOpenProcessTextManager, onOpenCloudParse, onOpenVideoParse, onOpenWallpaper, onOpenWallpaperGallery, onOpenGhostMode, onOpenTempMail, onOpenMusic, onOpenPodcast, onOpenRadio, onOpenRss, onOpenNovel, onOpenShareSave, onOpenZhuiju, onOpenResourceIndex) {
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
                title = "影视资源",
                subtitle = "在线影视、APP、TVBox 接口与字幕导航",
                category = "娱乐",
                icon = Icons.Rounded.LiveTv,
                onClick = onOpenZhuiju,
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
                title = "资源索引",
                subtitle = "书源、订阅、音源与 Token 导航",
                category = "网络",
                icon = Icons.Rounded.Link,
                onClick = onOpenResourceIndex,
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
                title = "剪贴板与文本",
                subtitle = "剪贴板历史、JSON / Base64 / URL 处理",
                category = "系统",
                icon = Icons.Rounded.ContentPaste,
                onClick = onOpenClipText,
            ),
            ToolItem(
                title = "分享保存",
                subtitle = "分享菜单里一键存到指定目录",
                category = "系统",
                icon = Icons.Rounded.SaveAlt,
                onClick = onOpenShareSave,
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
    // 收藏：长按工具卡片切换
    var favorites by remember { mutableStateOf(prefs.favoriteTools) }
    val byCategory = remember(category, favorites) {
        if (category == 0) {
            // 「全部」只把收藏提到最前，其余保持工具箱里的原始顺序，不按使用频率排
            if (favorites.isEmpty()) tools else tools.sortedByDescending { it.title in favorites }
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
            // 左右留白交给网格本身：如果按「第几列」给每张卡加 padding，
            // 首尾两列的卡片会比中间两列窄一截，同一行的色块宽度就不一致了。
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding(),
                bottom = 108.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    Modifier
                        .padding(top = 4.dp, bottom = 6.dp)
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
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            }
            if (shown.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        text = if (keyword0.isEmpty()) "这个分类还没有工具" else "没有匹配“$keyword0”的工具",
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                }
            }
            // 工具标题唯一且稳定，做 key：重组时 Compose 能对号入座，
            // 不会因为列表顺序变化而把每个卡片的局部状态串位。
            itemsIndexed(shown, key = { _, tool -> tool.title }) { _, tool ->
                ToolCard(
                    favorite = tool.title in favorites,
                    onLongClick = { actionTool = tool },
                    tool = tool,
                    onClick = tool.onClick,
                )
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = "长按工具卡片可收藏或创建桌面快捷方式",
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(top = 14.dp),
                )
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Spacer(Modifier.height(32.dp))
            }
        }
    }

    actionTool?.let { tool ->
        PrismModalSheet(
            onDismissRequest = { actionTool = null },
        ) {
            Column(Modifier.fillMaxWidth()) {
                PrismSheetHeader(title = tool.title, subtitle = tool.subtitle)
                PrismListGroup {
                    PrismListRow(
                        title = "打开工具",
                        subtitle = "直接进入「${tool.title}」",
                        showDivider = true,
                        onClick = {
                            actionTool = null
                            tool.onClick()
                        },
                    )
                    PrismListRow(
                        title = if (tool.title in favorites) "取消收藏" else "收藏到面板",
                        subtitle = if (tool.title in favorites) {
                            "从面板的工具收藏卡中移除"
                        } else {
                            "在面板的工具收藏卡中显示"
                        },
                        showDivider = true,
                        onClick = {
                            val added = prefs.toggleFavoriteTool(tool.title)
                            favorites = prefs.favoriteTools
                            PanelWidgets.refreshAll(context)
                            actionTool = null
                            toast(context, if (added) "已收藏「${tool.title}」" else "已取消收藏")
                        },
                    )
                    PrismListRow(
                        title = "创建桌面快捷方式",
                        subtitle = "添加到系统桌面；桌面不支持时会加入应用长按菜单",
                        onClick = {
                            actionTool = null
                            when (ToolShortcuts.pin(context, tool.title)) {
                                ToolShortcuts.PinResult.REQUESTED ->
                                    toast(context, "请在系统弹窗中确认快捷方式")
                                ToolShortcuts.PinResult.LEGACY ->
                                    toast(context, "已发送快捷方式请求，请查看桌面；若未出现可改用系统小部件")
                                ToolShortcuts.PinResult.DYNAMIC_ONLY ->
                                    toast(context, "桌面不支持固定快捷方式，已加入应用长按菜单")
                                ToolShortcuts.PinResult.FAILED ->
                                    toast(context, "无法创建快捷方式")
                            }
                        },
                    )
                }
                Spacer(Modifier.height(12.dp))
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
    val accent = remember(tool.title, colors.dark) { toolAccent(tool.title, colors.dark) }
    val shape = RoundedCornerShape(16.dp)
    // 卡片取「页面上一层」的填充（浅色下是近白），不然在灰底上只剩一颗悬空的图标。
    val fill = LocalPrismSurface.current.next.colorOf(colors)
    val shadowColor = Color.Black.copy(alpha = if (colors.dark) 0.34f else 0.07f)
    val haptics = LocalHapticFeedback.current
    // 系统默认 500ms 就判长按，网格卡片在滑动时很容易被按住误收藏；
    // 这里把长按阈值拉到 800ms，并在真正触发时给一次震动反馈。
    val longPress: (() -> Unit)? = onLongClick?.let { callback ->
        {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            callback()
        }
    }
    val baseConfig = LocalViewConfiguration.current
    CompositionLocalProvider(
        LocalViewConfiguration provides object : ViewConfiguration by baseConfig {
            override val longPressTimeoutMillis: Long = 800L
        },
    ) {
        PrismPressSurface(
            shape = shape,
            modifier = modifier
                .fillMaxWidth()
                .height(92.dp)
                .shadow(4.dp, shape, ambientColor = shadowColor, spotColor = shadowColor),
            fill = fill,
            pressScale = 0.96f,
            delay = false,
            onClick = onClick,
            onLongClick = longPress,
        ) {
            Box(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 4.dp, vertical = 9.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    ToolIcon(tool = tool, size = 26.dp, tint = accent)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = tool.title,
                        style = PrismType.Caption1,
                        color = colors.onSurface,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        lineHeight = 15.sp,
                    )
                }
                // 收藏：卡片右上角折一个角，跟图标同色
                if (favorite) {
                    Canvas(Modifier.align(Alignment.TopEnd).size(18.dp)) {
                        val edge = this.size.minDimension
                        val fold = Path().apply {
                            moveTo(0f, 0f)
                            lineTo(edge, 0f)
                            lineTo(edge, edge)
                            close()
                        }
                        drawPath(fold, accent)
                    }
                }
            }
        }
    }
}
