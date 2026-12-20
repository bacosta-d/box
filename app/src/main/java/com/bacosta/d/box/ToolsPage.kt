package com.bacosta.d.box

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.style.TextAlign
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
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Inventory
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MailOutline
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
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
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.LocalPrismSurface
import io.github.prism.ui.ListInset
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismPressable
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismType
import io.github.prism.ui.squircle

data class ToolItem(
    val title: String,
    val subtitle: String,
    val category: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

/**
 * vivo 工具箱式工具图标：圆角方块 + 左上到右下的渐变色底 + 白色图形。
 * 渐变取 vivo 工具箱首页/工具页的色对，按工具名固定分配，不随主题或启动变化。
 */
private object ToolTint {
    private val blueIndigo = Color(0xFF4A6CFF) to Color(0xFF7B8CFF)
    private val cyanBlue = Color(0xFF22D3EE) to Color(0xFF3B82F6)
    private val purpleMagenta = Color(0xFF9B5CFF) to Color(0xFFD946EF)
    private val greenTeal = Color(0xFF2ED08A) to Color(0xFF10B981)
    private val orangeAmber = Color(0xFFFFB020) to Color(0xFFF97316)
    private val redPink = Color(0xFFFF5C6C) to Color(0xFFEC4899)
    private val cyanIndigo = Color(0xFF06B6D4) to Color(0xFF6366F1)
    private val violetIndigo = Color(0xFF8B5CF6) to Color(0xFF4A6CFF)
    private val purpleIndigo = Color(0xFFA78BFA) to Color(0xFF6366F1)
    private val greenCyan = Color(0xFF2ED08A) to Color(0xFF0EA5E9)
    private val skyCyan = Color(0xFF38BDF8) to Color(0xFF22D3EE)
    private val purpleCyan = Color(0xFFA855F7) to Color(0xFF22D3EE)
    private val pinkPurple = Color(0xFFF472B6) to Color(0xFFA78BFA)
    private val amberRed = Color(0xFFF59E0B) to Color(0xFFEF4444)
    private val emerald = Color(0xFF10B981) to Color(0xFF059669)

    private val fallback = listOf(
        blueIndigo, cyanBlue, purpleMagenta, greenTeal, orangeAmber, redPink,
        cyanIndigo, violetIndigo, purpleIndigo, greenCyan, skyCyan, purpleCyan,
        pinkPurple, amberRed, emerald,
    )

    fun of(title: String): Pair<Color, Color> = when (title) {
        "默认应用" -> blueIndigo
        "系统异常日志" -> redPink
        "终端" -> redPink
        "应用管理" -> purpleMagenta
        "存储分析" -> greenTeal
        "应用备份" -> purpleIndigo
        "hosts 去广告" -> emerald
        "CPU 调度" -> orangeAmber
        "Activity 和进程" -> cyanIndigo
        "分区刷写" -> amberRed
        "文本选中选项" -> purpleMagenta
        "幽灵模式" -> violetIndigo
        "临时邮箱" -> cyanBlue
        "音乐" -> skyCyan
        "播客" -> purpleCyan
        "电台" -> pinkPurple
        "影视资源" -> pinkPurple
        "rss订阅" -> amberRed
        "小说" -> greenCyan
        "GitHub 解析" -> violetIndigo
        "GitHub 商店" -> cyanIndigo
        "资源索引" -> greenCyan
        "云盘解析" -> cyanBlue
        "视频解析" -> purpleMagenta
        "Cloudflare 测速" -> cyanBlue
        "网络诊断" -> cyanIndigo
        "应用商店" -> orangeAmber
        "小米主题" -> pinkPurple
        "局域网会话" -> cyanIndigo
        "剪贴板与文本" -> blueIndigo
        "分享保存" -> greenCyan
        "玻璃 Dock" -> violetIndigo
        "氢壁纸" -> greenTeal
        "壁纸图库" -> pinkPurple
        "开机动画" -> amberRed
        "密码管理" -> redPink
        else -> fallback[(title.hashCode() and 0x7fffffff) % fallback.size]
    }
}

/** 工具图标底板：48 dp 渐变圆角方块 + 白色中心图形，对应 vivo 工具箱的 iconTile。 */
@Composable
fun ToolIconTile(
    tool: ToolItem,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
) {
    val (start, end) = remember(tool.title) { ToolTint.of(tool.title) }
    Box(
        modifier = modifier
            .size(size)
            .clip(squircle(size * 0.32f))
            .background(
                Brush.linearGradient(
                    colors = listOf(start, end),
                    start = Offset.Zero,
                    end = Offset.Infinite,
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = tool.icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(size * 0.44f),
        )
    }
}

private val categories = listOf("全部", "系统", "网络", "美化", "娱乐", "其他")

/** 左侧分类栏的图标：与分类一一对应，不显示文字。 */
private val categoryIcons = listOf(
    Icons.Rounded.Apps,
    Icons.Rounded.Tune,
    Icons.Rounded.SettingsEthernet,
    Icons.Rounded.Palette,
    Icons.Rounded.LiveTv,
    Icons.Rounded.Layers,
)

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
    onOpenGithubStore: () -> Unit,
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
    onOpenPassword: () -> Unit,
    onOpenAppBackup: () -> Unit,
    onOpenHosts: () -> Unit,
    onOpenCpuSchedule: () -> Unit,
) {
    val colors = LocalPrismColors.current
    val context = LocalContext.current
    var category by remember { mutableIntStateOf(0) }
    var keyword by remember { mutableStateOf("") }

    // 工具表只在回调变化时重建一次；原先每次重组都会重新分配 18 个 ToolItem，
    // 切页与滑动期间这些新对象会让整张网格参与重组。
    val tools = remember(onOpenDefaultApps, onOpenCrashLogs, onOpenGlassDock, onOpenTerminal, onOpenAppManager, onOpenGithub, onOpenGithubStore, onOpenSpeed, onOpenStorage, onOpenClipText, onOpenNetworkDiag, onOpenActivityProcess, onOpenFlash, onOpenTheme, onOpenAppStore, onOpenLan, onOpenBootAnim, onOpenProcessTextManager, onOpenCloudParse, onOpenVideoParse, onOpenWallpaper, onOpenWallpaperGallery, onOpenGhostMode, onOpenTempMail, onOpenMusic, onOpenPodcast, onOpenRadio, onOpenRss, onOpenNovel, onOpenShareSave, onOpenZhuiju, onOpenResourceIndex, onOpenPassword, onOpenAppBackup, onOpenHosts, onOpenCpuSchedule) {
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
                subtitle = "分类清理、空目录、大文件与应用缓存",
                category = "系统",
                icon = Icons.Rounded.Storage,
                onClick = onOpenStorage,
            ),
            ToolItem(
                title = "应用备份",
                subtitle = "打包 /data/data、恢复与导出 boot",
                category = "系统",
                icon = Icons.Rounded.Backup,
                onClick = onOpenAppBackup,
            ),
            ToolItem(
                title = "hosts 去广告",
                subtitle = "在线规则订阅、备份还原与 systemless 模块",
                category = "系统",
                icon = Icons.Rounded.Block,
                onClick = onOpenHosts,
            ),
            ToolItem(
                title = "CPU 调度",
                subtitle = "调速器、频率与四档预设",
                category = "系统",
                icon = Icons.Rounded.Tune,
                onClick = onOpenCpuSchedule,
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
                title = "GitHub 商店",
                subtitle = "推荐、星榜、搜索项目与多版本下载",
                category = "网络",
                icon = Icons.Rounded.Storefront,
                onClick = onOpenGithubStore,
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
            ToolItem(
                title = "密码管理",
                subtitle = "图案解锁，AES 加密保存账号密码",
                category = "其他",
                icon = Icons.Rounded.Lock,
                onClick = onOpenPassword,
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
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding()),
        ) {
            // 搜索栏在分类与网格上方，横跨整行
            PrismSearchField(
                value = keyword,
                onValueChange = { keyword = it },
                placeholder = "搜工具名或功能",
                modifier = Modifier
                    .padding(horizontal = ListInset.margin(), vertical = 6.dp),
            )
            Row(
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                // 左侧分类栏：图标按钮，选中项右缘与网格卡片同色相接
                val cardColor = LocalPrismSurface.current.next.colorOf(colors)
                Column(
                    Modifier
                        .width(52.dp)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 0.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    categories.forEachIndexed { index, name ->
                        val selected = category == index
                        PrismPressSurface(
                            // 右侧直角，与网格卡片左缘连成一体
                            shape = if (selected) {
                                RoundedCornerShape(
                                    topStart = PrismCorners.md,
                                    topEnd = 0.dp,
                                    bottomStart = PrismCorners.md,
                                    bottomEnd = 0.dp,
                                )
                            } else {
                                squircle(PrismCorners.md)
                            },
                            modifier = Modifier.fillMaxWidth().height(44.dp),
                            fill = if (selected) cardColor else null,
                            delay = false,
                            onClick = { category = index },
                        ) {
                            Box(
                                Modifier.fillMaxSize().padding(start = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = categoryIcons.getOrElse(index) { Icons.Rounded.Apps },
                                    contentDescription = name,
                                    tint = if (selected) colors.primary else colors.onSurfaceVariant,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                }

                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(end = ListInset.margin(), bottom = 108.dp)
                        // 左侧直角，与选中的分类按钮连通
                        .clip(
                            RoundedCornerShape(
                                topStart = 0.dp,
                                topEnd = PrismCorners.lg,
                                bottomStart = 0.dp,
                                bottomEnd = PrismCorners.lg,
                            ),
                        )
                        .background(cardColor),
                ) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 12.dp,
                            end = 12.dp,
                            top = 8.dp,
                            bottom = 8.dp,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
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
                            onLongClick = {
                                val added = prefs.toggleFavoriteTool(tool.title)
                                favorites = prefs.favoriteTools
                                toast(context, if (added) "已收藏「${tool.title}」" else "已取消收藏")
                            },
                            tool = tool,
                            onClick = tool.onClick,
                        )
                    }
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Spacer(Modifier.height(32.dp))
                    }
                    }
                }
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
    val haptics = LocalHapticFeedback.current
    // 系统默认 500ms 就判长按，网格在滑动时很容易被按住误收藏；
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
        // 网格单元本身无底色，底色由外层整块卡片提供。
        PrismPressable(
            shape = squircle(PrismCorners.md),
            modifier = modifier.fillMaxWidth(),
            delay = false,
            pressScale = 0.94f,
            onClick = onClick,
            onLongClick = longPress,
        ) {
            Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box {
                        ToolIconTile(tool = tool, size = 48.dp)
                        // 收藏：图标右上角折一个角，跟图标同色
                        if (favorite) {
                            val foldColor = remember(tool.title) { ToolTint.of(tool.title).second }
                            Canvas(Modifier.align(Alignment.TopEnd).size(15.dp)) {
                                val edge = this.size.minDimension
                                val fold = Path().apply {
                                    moveTo(0f, 0f)
                                    lineTo(edge, 0f)
                                    lineTo(edge, edge)
                                    close()
                                }
                                drawPath(fold, foldColor)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = tool.title,
                        style = PrismType.Footnote,
                        color = colors.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}
