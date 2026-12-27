package com.bacosta.d.box

import ui.feice.mochi.icons.MochiLucideIcon

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import ui.feice.mochi.basic.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.LocalPrismSurface
import io.github.prism.ui.ListInset
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismPressable
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismType
import io.github.prism.ui.squircle

/**
 * 工具条目。
 *
 * [target] 是工具的稳定标识（也是收藏与搜索用的键），
 * [onClick] 是打开该工具的回调。
 */
data class ToolItem(
    val title: String,
    val subtitle: String,
    val category: String,
    val icon: String,
    val onClick: () -> Unit,
)

/**
 * 工具表里与「打开哪个页面」无关的那部分：标题、说明、分类、图标。
 *
 * ★ 这份表是**编译期常量**：不依赖任何回调，所以整张工具表只需要构建一次，
 *   不必像之前那样把 50 多个回调全列进 `remember` 的 key 里。
 *   之前每次回调身份变化都要重建 50 多个 ToolItem，并让整张网格重新参与重组。
 *
 * 回调统一由 [ToolTarget] → 路由表的映射注入（见 [buildTools]）。
 */
private data class ToolSpec(
    val target: ToolTarget,
    val title: String,
    val subtitle: String,
    val category: String,
    val icon: String,
)

/**
 * 工具的目标页面标识。
 *
 * 每个工具只对应一个目标；宿主把 [ToolTarget] 映射到实际的导航动作。
 */
enum class ToolTarget {
    DEFAULT_APPS,
    CRASH_LOGS,
    TERMINAL,
    APP_MANAGER,
    STORAGE,
    APP_BACKUP,
    HOSTS,
    BATTERY,
    PRIVACY,
    AUTOMATION,
    CPU_SCHEDULE,
    ACTIVITY_PROCESS,
    FLASH,
    PROCESS_TEXT_MANAGER,
    GHOST_MODE,
    SIM_COUNTRY,
    TEMP_MAIL,
    MUSIC,
    PODCAST,
    RADIO,
    ZHUIJU,
    RSS,
    NOVEL,
    LIVE_TV,
    HOT_BOARD,
    WHITE_NOISE,
    MANGA,
    GITHUB,
    GITHUB_STORE,
    RESOURCE_INDEX,
    CLOUD_PARSE,
    VIDEO_PARSE,
    SPEED,
    NETWORK_DIAG,
    APP_STORE,
    THEME,
    LAN,
    CLIP_TEXT,
    SHARE_SAVE,
    GLASS_DOCK,
    WALLPAPER,
    WALLPAPER_GALLERY,
    BOOT_ANIM,
    SCREENSHOT_FRAME,
    RINGTONE,
    DISPLAY_TWEAKS,
    STATUS_BAR,
    PALETTE,
    PASSWORD,
    NOTES,
    LOGCAT,
    QUICK_TOGGLES,
    PERF_MONITOR,
    APP_COMPONENTS,
    FILE_MANAGER,
    TEXT_EDITOR,
    WEB_DAV,
    TLS_CERT,
    SUBSCRIPTION_MERGE,
    LOCAL_MUSIC,
    IMAGE_BATCH,
    DEVICE_REPORT,
}

/** 工具箱的静态工具表：顺序即工具箱里的展示顺序（收藏另算）。 */
private val toolSpecs: List<ToolSpec> = listOf(
    ToolSpec(ToolTarget.DEFAULT_APPS, "默认应用", "安装器、下载器与各种打开方式", "系统", "layout-grid"),
    ToolSpec(ToolTarget.CRASH_LOGS, "系统异常日志", "dropbox、tombstone 与崩溃缓冲区", "系统", "bug"),
    ToolSpec(ToolTarget.TERMINAL, "终端", "root shell，直接执行系统命令", "系统", "terminal"),
    ToolSpec(ToolTarget.APP_MANAGER, "应用管理", "卸载、禁用、冻结、导出安装包与签名检查", "系统", "package"),
    ToolSpec(ToolTarget.STORAGE, "存储分析", "分类清理、空目录、大文件与应用缓存", "系统", "hard-drive"),
    ToolSpec(ToolTarget.APP_BACKUP, "应用备份", "APK 与应用数据，单个或批量备份恢复", "系统", "cloud-upload"),
    ToolSpec(ToolTarget.HOSTS, "hosts 去广告", "在线规则订阅、备份还原与 systemless 模块", "系统", "ban"),
    ToolSpec(ToolTarget.BATTERY, "电池健康", "电量、温度、充电功率与循环次数", "系统", "battery-charging"),
    ToolSpec(ToolTarget.PRIVACY, "权限与 AppOps", "敏感权限体检、撤销授权与高风险 AppOps", "系统", "shield"),
    ToolSpec(ToolTarget.AUTOMATION, "自动化规则", "按电量、充电、开机或定时执行 root 命令", "系统", "sparkles"),
    ToolSpec(ToolTarget.CPU_SCHEDULE, "CPU 调度", "调速器、频率与四档预设", "系统", "sliders-horizontal"),
    ToolSpec(ToolTarget.ACTIVITY_PROCESS, "Activity 和进程", "直接打开 Activity，管理运行中的进程", "系统", "app-window"),
    ToolSpec(ToolTarget.FLASH, "分区刷写", "把 img 写入块设备分区", "系统", "cpu"),
    ToolSpec(ToolTarget.PROCESS_TEXT_MANAGER, "文本选中选项", "删除或恢复菜单里各 App 加的选项", "系统", "square-check-big"),
    ToolSpec(ToolTarget.GHOST_MODE, "幽灵模式", "来电不可达，移动数据继续可用", "系统", "eye-off"),
    ToolSpec(ToolTarget.SIM_COUNTRY, "SIM 国家码", "双卡国家码临时改写、查看与还原", "网络", "globe"),
    ToolSpec(ToolTarget.TEMP_MAIL, "临时邮箱", "一次性邮箱，接收验证码", "网络", "mail"),
    ToolSpec(ToolTarget.MUSIC, "音乐", "网易云、QQ、酷我、JOOX 搜索播放与下载", "娱乐", "library"),
    ToolSpec(ToolTarget.PODCAST, "播客", "RSS 订阅、Apple 发现、单集播放与下载", "娱乐", "mic-signal"),
    ToolSpec(ToolTarget.RADIO, "电台", "国内在线电台，按标签与关键词收听", "娱乐", "radio"),
    ToolSpec(ToolTarget.ZHUIJU, "影视资源", "在线影视、APP、TVBox 接口与字幕导航", "娱乐", "tv"),
    ToolSpec(ToolTarget.RSS, "rss订阅", "RSS / Atom 订阅与文章阅读", "娱乐", "rss"),
    ToolSpec(ToolTarget.NOVEL, "小说", "书源搜索、书架与章节阅读", "娱乐", "book"),
    ToolSpec(ToolTarget.LIVE_TV, "tv", "IPTV / M3U 订阅、分组筛选与播放", "娱乐", "tv"),
    ToolSpec(ToolTarget.HOT_BOARD, "摸鱼热榜", "微博、知乎、B站、抖音、百度与 GitHub 热点", "娱乐", "flame"),
    ToolSpec(ToolTarget.WHITE_NOISE, "白噪音", "离线合成的雨声、海浪、风扇与篝火", "娱乐", "waves-vertical"),
    ToolSpec(ToolTarget.MANGA, "漫画", "本地 CBZ / ZIP 与图片文件夹，自动记录进度", "娱乐", "book-open"),
    ToolSpec(ToolTarget.GITHUB, "GitHub 解析", "解析 release 资产与镜像地址", "网络", "cloud-download"),
    ToolSpec(ToolTarget.GITHUB_STORE, "GitHub 商店", "推荐、星榜、搜索项目与多版本下载", "网络", "store"),
    ToolSpec(ToolTarget.RESOURCE_INDEX, "资源索引", "书源、订阅、音源与 Token 导航", "网络", "link"),
    ToolSpec(ToolTarget.CLOUD_PARSE, "云盘解析", "夸克、UC、蓝奏云直链解析", "网络", "folder-open"),
    ToolSpec(ToolTarget.VIDEO_PARSE, "视频解析", "抖音、快手、微博、B 站直链解析", "网络", "clapperboard"),
    ToolSpec(ToolTarget.SPEED, "Cloudflare 测速", "延迟、下行与上行的实测带宽", "网络", "gauge"),
    ToolSpec(ToolTarget.NETWORK_DIAG, "网络诊断", "DNS 查询、局域网扫描与端口探测", "网络", "ethernet-port"),
    ToolSpec(ToolTarget.APP_STORE, "应用商店", "搜应用宝直链，点了交给系统下载", "网络", "store"),
    ToolSpec(ToolTarget.THEME, "小米主题", "搜索主题与字体，直链交给系统下载", "美化", "palette"),
    ToolSpec(ToolTarget.LAN, "局域网会话", "同一 Wi-Fi 下聊天和传文件", "网络", "wifi"),
    ToolSpec(ToolTarget.CLIP_TEXT, "剪贴板与文本", "剪贴板历史、JSON / Base64 / URL 处理", "系统", "clipboard-paste"),
    ToolSpec(ToolTarget.SHARE_SAVE, "分享保存", "分享菜单里一键存到指定目录", "系统", "download"),
    ToolSpec(ToolTarget.GLASS_DOCK, "玻璃 Dock", "给壁纸加一条毛玻璃栏", "美化", "layers"),
    ToolSpec(ToolTarget.WALLPAPER, "氢壁纸", "主图加底图，合成一张壁纸", "美化", "image"),
    ToolSpec(ToolTarget.WALLPAPER_GALLERY, "壁纸图库", "4K 高清壁纸，下载或直接设为壁纸", "美化", "images"),
    ToolSpec(ToolTarget.BOOT_ANIM, "开机动画", "视频 / GIF / 图片序列生成 bootanimation.zip 与模块", "美化", "circle-play"),
    ToolSpec(ToolTarget.SCREENSHOT_FRAME, "截图套壳", "模糊 / 纯色 / 渐变背景、手机边框与水印", "美化", "image-plus"),
    ToolSpec(ToolTarget.RINGTONE, "铃声工坊", "截取音频，设为来电 / 通知 / 闹钟铃声", "美化", "audio-lines"),
    ToolSpec(ToolTarget.DISPLAY_TWEAKS, "显示微调", "DPI 密度、显示尺寸与动画缩放", "美化", "sliders-horizontal"),
    ToolSpec(ToolTarget.STATUS_BAR, "状态栏美化", "秒数、网速、电量百分比与隐藏图标", "美化", "sparkles"),
    ToolSpec(ToolTarget.PALETTE, "配色取色", "图片主色卡、点击取色与渐变壁纸", "美化", "palette"),
    ToolSpec(ToolTarget.PASSWORD, "密码管理", "图案解锁，AES 加密保存账号密码", "其他", "lock"),
    ToolSpec(ToolTarget.NOTES, "Markdown 笔记", "两列卡片笔记，markdown 编辑与预览", "其他", "file-text"),
    ToolSpec(ToolTarget.LOGCAT, "Logcat 实时日志", "按级别与关键字过滤的实时日志", "系统", "scroll-text"),
    ToolSpec(ToolTarget.QUICK_TOGGLES, "快捷开关", "USB 调试、动画、飞行模式等系统开关", "系统", "toggle-left"),
    ToolSpec(ToolTarget.PERF_MONITOR, "性能监控", "CPU 频率、温度、内存与电池", "系统", "gauge"),
    ToolSpec(ToolTarget.APP_COMPONENTS, "应用组件", "导出组件与签名证书链速查", "系统", "package"),
    ToolSpec(ToolTarget.FILE_MANAGER, "文件管理", "root 浏览与编辑文件系统", "系统", "folder"),
    ToolSpec(ToolTarget.TEXT_EDITOR, "文本编辑器", "打开任意文本 / Markdown 文件", "其他", "square-pen"),
    ToolSpec(ToolTarget.WEB_DAV, "WebDAV 网盘", "连接 WebDAV 浏览与下载", "网络", "server"),
    ToolSpec(ToolTarget.TLS_CERT, "TLS 证书", "查看站点证书链与到期时间", "网络", "certificate"),
    ToolSpec(ToolTarget.SUBSCRIPTION_MERGE, "订阅合并", "合并多个 hosts 去广告订阅", "系统", "git-merge"),
    ToolSpec(ToolTarget.LOCAL_MUSIC, "本地音乐", "扫描本机音频，点开即播", "娱乐", "audio-lines"),
    ToolSpec(ToolTarget.IMAGE_BATCH, "图片批量处理", "多图压缩、改尺寸、转格式", "美化", "image-plus"),
    ToolSpec(ToolTarget.DEVICE_REPORT, "设备报告", "设备信息汇总导出 Markdown", "其他", "file-down"),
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
        "tv" -> cyanIndigo
        "摸鱼热榜" -> orangeAmber
        "白噪音" -> skyCyan
        "漫画" -> purpleCyan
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
        MochiLucideIcon(
            name = tool.icon,
            contentDescription = null,
            tint = Color.White,
            size = 22.dp,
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

/**
 * 把静态工具表与「打开哪个页面」的回调拼成一份可点的工具列表。
 *
 * 回调按 [ToolTarget] 分派，调用方只需要给出一张 `目标 → 动作` 的表。
 */
private fun buildTools(actions: Map<ToolTarget, () -> Unit>): List<ToolItem> =
    toolSpecs.map { spec ->
        ToolItem(
            title = spec.title,
            subtitle = spec.subtitle,
            category = spec.category,
            icon = spec.icon,
            onClick = actions[spec.target] ?: {},
        )
    }

@Composable
fun ToolsPage(
    listState: LazyListState = rememberLazyListState(),
    /** 从本机页收藏卡点过来的工具标题：命中即执行它的 onClick。 */
    openTool: String? = null,
    onOpenToolConsumed: () -> Unit = {},
    /** 每个工具对应的打开动作；键为 [ToolTarget]。 */
    actions: Map<ToolTarget, () -> Unit>,
) {
    val colors = LocalPrismColors.current
    val context = LocalContext.current
    var keyword by remember { mutableStateOf("") }

    // 工具表只在回调表变化时重建一次。回调表由 remember 稳定住，
    // 因此常态下这份列表是同一个实例，整张网格不会因为重组而重新分配。
    val tools = remember(actions) { buildTools(actions) }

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

    // 本机页的收藏卡要和工具箱用同一份列表，交给宿主按当前回调构建。
    // 用 SideEffect 而不是 remember：remember 的块里不该有副作用，
    // 在组合期写全局 state 会让所有观察者提前重组。
    SideEffect { ToolsRegistry.tools = tools }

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
    // 长按阈值只对这一块网格生效：用 CompositionLocal 覆盖 ViewConfiguration，
    // 不影响列表行（列表行的长按 500ms 是合适的）。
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
                        style = PrismType.Footnote.copy(textAlign = TextAlign.Center),
                        color = colors.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
