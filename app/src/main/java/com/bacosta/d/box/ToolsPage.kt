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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.AppShortcut
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Inventory
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MailOutline
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Public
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
import io.github.prism.ui.PrismSectionHeader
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
        "电池健康" -> greenTeal
        "权限与 AppOps" -> redPink
        "自动化规则" -> purpleIndigo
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
        "截图套壳" -> cyanIndigo
        "铃声工坊" -> skyCyan
        "显示微调" -> orangeAmber
        "状态栏美化" -> violetIndigo
        "配色取色" -> pinkPurple
        "密码管理" -> redPink
        "Markdown 笔记" -> greenCyan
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

/** 工具箱按分类分组展示，不显示「全部」。 */
private val toolCategories = listOf("系统", "网络", "美化", "娱乐", "其他")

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
    listState: LazyListState = rememberLazyListState(),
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
    onOpenNotes: () -> Unit,
    onOpenSimCountry: () -> Unit,
    onOpenBattery: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenAutomation: () -> Unit,
    onOpenScreenshotFrame: () -> Unit,
    onOpenRingtone: () -> Unit,
    onOpenDisplayTweaks: () -> Unit,
    onOpenStatusBar: () -> Unit,
    onOpenPalette: () -> Unit,
) {
    val colors = LocalPrismColors.current
    val context = LocalContext.current
    var keyword by remember { mutableStateOf("") }

    // 工具表只在回调变化时重建一次；原先每次重组都会重新分配 18 个 ToolItem，
    // 切页与滑动期间这些新对象会让整张网格参与重组。
    val tools = remember(onOpenDefaultApps, onOpenCrashLogs, onOpenGlassDock, onOpenTerminal, onOpenAppManager, onOpenGithub, onOpenGithubStore, onOpenSpeed, onOpenStorage, onOpenClipText, onOpenNetworkDiag, onOpenActivityProcess, onOpenFlash, onOpenTheme, onOpenAppStore, onOpenLan, onOpenBootAnim, onOpenProcessTextManager, onOpenCloudParse, onOpenVideoParse, onOpenWallpaper, onOpenWallpaperGallery, onOpenGhostMode, onOpenTempMail, onOpenMusic, onOpenPodcast, onOpenRadio, onOpenRss, onOpenNovel, onOpenShareSave, onOpenZhuiju, onOpenResourceIndex, onOpenPassword, onOpenAppBackup, onOpenHosts, onOpenCpuSchedule, onOpenNotes, onOpenSimCountry, onOpenBattery, onOpenPrivacy, onOpenAutomation, onOpenScreenshotFrame, onOpenRingtone, onOpenDisplayTweaks, onOpenStatusBar, onOpenPalette) {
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
                subtitle = "APK 与应用数据，单个或批量备份恢复",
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
                title = "电池健康",
                subtitle = "电量、温度、充电功率与循环次数",
                category = "系统",
                icon = Icons.Rounded.BatteryChargingFull,
                onClick = onOpenBattery,
            ),
            ToolItem(
                title = "权限与 AppOps",
                subtitle = "敏感权限体检、撤销授权与高风险 AppOps",
                category = "系统",
                icon = Icons.Rounded.Security,
                onClick = onOpenPrivacy,
            ),
            ToolItem(
                title = "自动化规则",
                subtitle = "按电量、充电、开机或定时执行 root 命令",
                category = "系统",
                icon = Icons.Rounded.AutoMode,
                onClick = onOpenAutomation,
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
                title = "SIM 国家码",
                subtitle = "双卡国家码临时改写、查看与还原",
                category = "网络",
                icon = Icons.Rounded.Public,
                onClick = onOpenSimCountry,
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
                title = "截图套壳",
                subtitle = "模糊 / 纯色 / 渐变背景、手机边框与水印",
                category = "美化",
                icon = Icons.Rounded.AddPhotoAlternate,
                onClick = onOpenScreenshotFrame,
            ),
            ToolItem(
                title = "铃声工坊",
                subtitle = "截取音频，设为来电 / 通知 / 闹钟铃声",
                category = "美化",
                icon = Icons.Rounded.Audiotrack,
                onClick = onOpenRingtone,
            ),
            ToolItem(
                title = "显示微调",
                subtitle = "DPI 密度、显示尺寸与动画缩放",
                category = "美化",
                icon = Icons.Rounded.Tune,
                onClick = onOpenDisplayTweaks,
            ),
            ToolItem(
                title = "状态栏美化",
                subtitle = "秒数、网速、电量百分比与隐藏图标",
                category = "美化",
                icon = Icons.Rounded.AutoAwesome,
                onClick = onOpenStatusBar,
            ),
            ToolItem(
                title = "配色取色",
                subtitle = "图片主色卡、点击取色与渐变壁纸",
                category = "美化",
                icon = Icons.Rounded.Palette,
                onClick = onOpenPalette,
            ),
            ToolItem(
                title = "密码管理",
                subtitle = "图案解锁，AES 加密保存账号密码",
                category = "其他",
                icon = Icons.Rounded.Lock,
                onClick = onOpenPassword,
            ),
            ToolItem(
                title = "Markdown 笔记",
                subtitle = "两列卡片笔记，markdown 编辑与预览",
                category = "其他",
                icon = Icons.Rounded.Description,
                onClick = onOpenNotes,
            ),
        )
    }

    // 使用频率只在进入页面时读一次 SharedPreferences；不放在重组路径里反复解析字符串
    val prefs = remember { BoxPrefs(context) }
    // 收藏：长按工具卡片切换
    var favorites by remember { mutableStateOf(prefs.favoriteTools) }
    // 搜索框有关键词时跨分类过滤标题与副标题；空关键词回到分类视图
    val keyword0 = keyword.trim()
    val shown = remember(keyword0, tools) {
        if (keyword0.isEmpty()) {
            tools
        } else {
            tools.filter {
                it.title.contains(keyword0, ignoreCase = true) ||
                    it.subtitle.contains(keyword0, ignoreCase = true)
            }
        }
    }
    // 收藏卡片排最上面，只收当前搜索结果里已收藏的工具
    val favoriteGroup = remember(shown, favorites) {
        if (favorites.isEmpty()) null
        else {
            val items = shown.filter { it.title in favorites }
            if (items.isEmpty()) null else "收藏" to items
        }
    }
    // 每个分类的卡片：收藏优先，其余保留原始顺序
    val groups = remember(shown, favorites) {
        toolCategories.mapNotNull { name ->
            val items = shown.filter { it.category == name }
            if (items.isEmpty()) null
            else name to if (favorites.isEmpty()) items else items.sortedByDescending { it.title in favorites }
        }
    }

    // 本机页的收藏卡要和工具箱用同一份列表，交给宿主按当前回调构建
    remember(tools) { ToolsRegistry.tools = tools }

    // 本机页的收藏卡直接点名要开某个工具：找到就执行，然后清掉这条请求
    LaunchedEffect(openTool, tools) {
        val wanted = openTool ?: return@LaunchedEffect
        val tool = tools.firstOrNull { it.title == wanted }
        onOpenToolConsumed()
        tool?.let {
            prefs.recordToolOpen(it.title)
            it.onClick.invoke()
        }
    }

    PrismScaffold(title = "工具箱", subtitle = "${tools.size} 个工具") { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding()),
        ) {
            // 搜索框与标题栏一起悬浮，不随列表滚动
            PrismSearchField(
                value = keyword,
                onValueChange = { keyword = it },
                placeholder = "搜工具名或功能",
                modifier = Modifier
                    .padding(horizontal = ListInset.margin(), vertical = 6.dp),
            )
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = ListInset.margin(),
                    end = ListInset.margin(),
                    top = 6.dp,
                    bottom = 108.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
            if (groups.isEmpty()) {
                item(key = "empty") {
                    Text(
                        text = if (keyword0.isEmpty()) "没有工具" else "没有匹配“$keyword0”的工具",
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                }
            }
            // 收藏卡片排最上面
            favoriteGroup?.let { (name, items) ->
                item(key = "group-favorite") {
                    PrismSectionHeader(name, first = true)
                    ToolGroupCard(
                        name = name,
                        items = items,
                        favorites = favorites,
                        accent = true,
                        onToggleFavorite = { tool ->
                            val added = prefs.toggleFavoriteTool(tool.title)
                            favorites = prefs.favoriteTools
                            toast(context, if (added) "已收藏「${tool.title}」" else "已取消收藏")
                        },
                        onOpenTool = { tool ->
                            prefs.recordToolOpen(tool.title)
                            tool.onClick()
                        },
                    )
                }
            }
            groups.forEach { (name, items) ->
                item(key = "group-$name") {
                    // 标题在卡片外，与设置页一致；卡片内为 4 列工具网格
                    PrismSectionHeader(name)
                    ToolGroupCard(
                        name = name,
                        items = items,
                        favorites = favorites,
                        onToggleFavorite = { tool ->
                            val added = prefs.toggleFavoriteTool(tool.title)
                            favorites = prefs.favoriteTools
                            toast(context, if (added) "已收藏「${tool.title}」" else "已取消收藏")
                        },
                        onOpenTool = { tool ->
                            prefs.recordToolOpen(tool.title)
                            tool.onClick()
                        },
                    )
                }
            }
            item(key = "bottom-space") { Spacer(Modifier.height(20.dp)) }
            }
        }
    }
}

@Composable
private fun ToolGroupCard(
    name: String,
    items: List<ToolItem>,
    favorites: Set<String>,
    accent: Boolean = false,
    onToggleFavorite: (ToolItem) -> Unit,
    onOpenTool: (ToolItem) -> Unit,
) {
    val colors = LocalPrismColors.current
    val bg = if (accent) colors.primary.copy(alpha = 0.14f) else LocalPrismSurface.current.next.colorOf(colors)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(squircle(PrismCorners.card))
            .background(bg)
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        items.chunked(4).forEach { rowTools ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowTools.forEach { tool ->
                    ToolCard(
                        favorite = tool.title in favorites,
                        onLongClick = { onToggleFavorite(tool) },
                        tool = tool,
                        onClick = { onOpenTool(tool) },
                        modifier = Modifier.weight(1f),
                    )
                }
                // 补齐末行空位，避免最后一行卡片被拉宽
                repeat(4 - rowTools.size) {
                    Spacer(Modifier.weight(1f))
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
