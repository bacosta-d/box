package com.bacosta.d.box

import android.content.Intent
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.interaction.DragInteraction
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Handyman
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismSurface
import io.github.prism.ui.PrismDock
import io.github.prism.ui.PrismDockItem
import io.github.prism.ui.PrismGlassDockHost
import io.github.prism.ui.PrismMotion
import io.github.prism.ui.prismHorizontalPushClip
import io.github.prism.ui.prismHorizontalPushScrim
import io.github.prism.ui.PrismEasing
import io.github.prism.ui.PrismColorStyle
import io.github.prism.ui.PrismPalettes
import io.github.prism.ui.PrismType
import io.github.prism.ui.PrismTheme
import io.github.prism.ui.isSystemInDarkThemeCompat
import io.github.prism.ui.prismReduceMotion
import com.bacosta.d.box.ui.SwipeBackContainer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import com.bacosta.d.box.novel.NovelReadPlayer

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 启动窗口跟随应用内主题模式，浅色模式下不会先闪一块深色
        val prefs = BoxPrefs(this)
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val dark = when (prefs.themeMode) {
            ThemeMode.System -> night
            ThemeMode.Light -> false
            ThemeMode.Dark -> true
        }
        window.setBackgroundDrawable(
            ColorDrawable(if (dark) 0xFF111114.toInt() else 0xFFF6F6F8.toInt()),
        )
        enableEdgeToEdge()
        setContent { BoxApp() }
        // 引擎任务库初始化必须早于任何 enqueue：外部链接（VIEW/SEND）冷启动时
        // BoxApp 轮询会立刻把 pendingEditorUrl 交给下载中心建任务，
        // 漏掉这行会 lateinit appContext 崩溃（ADM 原版在 MainActivity 里 init）。
        com.bacosta.d.box.dl.DownloadStore.init(this)
        // 默认下载器拦截（ADM 方式）：VIEW http(s) / SEND 分享的链接先进编辑面板
        handleDownloadIntent(intent)
        handleMusicIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDownloadIntent(intent)
        handleMusicIntent(intent)
        // recreate() 会重放同一个 launch intent；先清掉
        setIntent(Intent(android.content.Intent.ACTION_MAIN))
    }

    /**
     * 媒体通知栏点回来。音乐与播客共用同一个 MediaSessionService 和同一条通知
     * （action 都是 [ACTION_OPEN_MUSIC]），具体进哪个工具页由 BoxApp 消费时
     * 按 [com.bacosta.d.box.podcast.PodcastPlayer.ownsPlayback] 决定。
     *
     * MainActivity 是 singleTask，所以已在前台时走 onNewIntent，
     * 冷启动走 onCreate；两处都要认，统一交给 BoxApp 轮询消费
     * （与 pendingEditorUrl 同一套做法）。
     */
    private fun handleMusicIntent(intent: Intent?) {
        if (intent?.action == ACTION_OPEN_MUSIC) pendingOpenMusic = true
        handleWidgetIntent(intent)
    }

    /** 桌面小部件点击：记录要直达的工具名，交给 BoxApp 轮询消费。 */
    private fun handleWidgetIntent(intent: Intent?) {
        if (intent == null) return
        val tool = intent.getStringExtra(com.bacosta.d.box.widget.HomeWidgetProvider.EXTRA_OPEN_TOOL)
        if (tool != null) {
            pendingOpenTool = tool
            pendingOpenParse = intent.getBooleanExtra(
                com.bacosta.d.box.widget.HomeWidgetProvider.EXTRA_OPEN_PARSE,
                false,
            )
        }
    }

    /**
     * ADM 式链接拦截：从 VIEW uri（以及显式 SEND）里提取第一个 URL，
     * 交给下载中心的编辑面板（用户确认后再建任务）。
     *
     * 系统分享面板里的文件 / 文本由 ShareSaveActivity 接住；在那里点
     * 「交给下载中心」时，也是先把 URL 放进 [pendingEditorUrl]，再回到这里消费。
     */
    private fun handleDownloadIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_VIEW, Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE -> {}
            else -> return
        }
        val url = DownloadIntents.extractUrl(intent) ?: run {
            if (intent.action != Intent.ACTION_VIEW ||
                !DownloadIntents.isSupported(intent.data?.scheme?.plus("://") ?: "")
            ) {
                toast(this, "没有找到链接")
            }
            return
        }
        // content:// 的读授权只在 intent 里给一次，转成字符串后服务拿不到；
        // 这里拿住持久授权，才能在编辑面板确认后由下载服务复制本地文件。
        intent.data?.takeIf { it.scheme == "content" }?.let { uri ->
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }
        pendingEditorUrl = url
    }

    companion object {
        /** 冷启动 / onNewIntent 提取到的待编辑链接，由 BoxApp 消费。 */
        var pendingEditorUrl: String? = null

        /** 媒体通知栏点回来的请求，由 BoxApp 消费后打开音乐/播客播放器页。 */
        var pendingOpenMusic: Boolean = false

        /** 桌面小部件点击要打开的工具标题（空串表示打开面板页 / 解析卡）。 */
        var pendingOpenTool: String? = null
        var pendingOpenParse: Boolean = false

        /** 音乐与播客共用通知栏用的动作；点通知时带上它，MainActivity 据此直达播放器。 */
        const val ACTION_OPEN_MUSIC = "com.bacosta.d.box.action.OPEN_MUSIC"
    }
}

sealed interface Route {
    data object Tabs : Route
    data object DefaultApps : Route
    data object CrashLogs : Route
    data class CrashDetail(val entry: CrashLogs.Entry) : Route
    data object GlassDock : Route
    data object Terminal : Route
    data object AppManager : Route
    data object Storage : Route
    data object AppCaches : Route
    data object ClipText : Route
    data object NetworkDiag : Route
    data object Github : Route
    data object GithubStore : Route
    data object Speed : Route
    data object ActivityProcess : Route
    data object Flash : Route
    data object Theme : Route
    data object AppStore : Route
    data object Lan : Route
    data object BootAnim : Route
    data object Sources : Route
    data object ProcessTextManager : Route
    data object CloudParse : Route
    data object VideoParse : Route
    data object Downloads : Route
    data object Wallpaper : Route
    data object WallpaperGallery : Route
    data object GhostMode : Route
    data object TempMail : Route
    data object Music : Route
    data object Podcast : Route
    data object Radio : Route
    data object Rss : Route
    data object Novel : Route
    data object ShareSave : Route
    data object Zhuiju : Route
    data object ResourceIndex : Route
    data object Password : Route
    data object AppBackup : Route
    data object Hosts : Route
    data object CpuSchedule : Route
    data object Notes : Route
    data object SimCountry : Route
    data object Battery : Route
    data object Privacy : Route
    data object Automation : Route
    data object Widgets : Route
}

@Composable
fun BoxApp() {
    val context = LocalContext.current
    val prefs = remember { BoxPrefs(context) }

    var tab by rememberSaveable { mutableIntStateOf(0) }
    // 各 tab 的滚动位置放在页面外：切回来时列表仍是滚到原处、已测量过的状态，
    // 不必从第 0 项重新组合布局（首帧掉帧的主因之一）。
    // 本机页收藏卡点工具：记下要打开的工具标题，切到工具箱后由 ToolsPage 消费
    val mainScrollWanted = remember { mutableStateOf<String?>(null) }
    val dashboardScroll = remember { LazyListState() }
    val toolsScroll = remember { LazyListState() }
    val downloadsScroll = remember { LazyListState() }
    val settingsScroll = remember { LazyListState() }
    var route by remember { mutableStateOf<Route>(Route.Tabs) }
    // 滑返回：页面已经跟手滑出屏幕，路由层不再播推入 / 退出动画
    var swipeReturn by remember { mutableStateOf(false) }
    var audioBarExpanded by remember { mutableStateOf(true) }
    val audioState by NovelReadPlayer.state.collectAsStateWithLifecycle()
    // 启动检查更新：发现新版本时弹层；用户点「以后」记入 prefs，之后不再提示
    var bootUpdate by remember { mutableStateOf<AppUpdate.Result.Available?>(null) }
    // 默认下载器拦截：外部 http(s) / 分享链接先进编辑面板
    var editorPrefill by remember { mutableStateOf<String?>(null) }
    /** 更新弹窗点「下载」：跳到下载中心的编辑器，预填 APK 链接。 */
    fun openUpdateDownload(url: String) {
        editorPrefill = url
        tab = 2
        route = Route.Tabs
    }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(Unit) {
        // 冷启动与 onNewIntent 递来的链接。
        // 用 withFrameNanos 之外的低频轮询，且只在界面可见时跑：
        // 退到后台 / 切走时不再每 300ms 唤醒主线程。
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                MainActivity.pendingEditorUrl?.let {
                    editorPrefill = it
                    MainActivity.pendingEditorUrl = null
                    tab = 2
                    route = Route.Tabs
                }
                MainActivity.pendingOpenTool?.let { wanted ->
                    MainActivity.pendingOpenTool = null
                    val parse = MainActivity.pendingOpenParse
                    MainActivity.pendingOpenParse = false
                    if (wanted.isNotBlank()) {
                        // 从工具箱路由打开对应工具
                        tab = 1
                        route = Route.Tabs
                        mainScrollWanted.value = wanted
                    } else if (parse) {
                        // 万能解析卡：切到下载中心，并把剪贴板里的链接预填进编辑器
                        val clip = runCatching {
                            val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                            cm?.primaryClip?.takeIf { it.itemCount > 0 }
                                ?.getItemAt(0)?.coerceToText(context)?.toString()
                        }.getOrNull()?.trim().orEmpty()
                        if (clip.startsWith("http://") || clip.startsWith("https://")) {
                            editorPrefill = clip
                        }
                        tab = 2
                        route = Route.Tabs
                    } else {
                        tab = 0
                        route = Route.Tabs
                    }
                }
                if (MainActivity.pendingOpenMusic) {
                    MainActivity.pendingOpenMusic = false
                    // 共用通知：当前是谁在播就进谁的页面
                    route = when {
                        com.bacosta.d.box.radio.RadioPlayer.ownsPlayback -> Route.Radio
                        com.bacosta.d.box.podcast.PodcastPlayer.ownsPlayback -> Route.Podcast
                        else -> {
                            // 音乐工具默认落在发现页；通知栏点回来的语义是「回到播放器」，
                            // 这里置一次性标记，让 MusicPage 进页直接切到播放器。
                            com.bacosta.d.box.music.MusicPlayer.requestOpenPlayer()
                            Route.Music
                        }
                    }
                }
                kotlinx.coroutines.delay(300)
            }
        }
    }

    var themeMode by remember { mutableStateOf(prefs.themeMode) }
    var outputDir by remember { mutableStateOf(prefs.outputDir) }
    // 下载器参数要进 state：直读 prefs 的话改完设置项界面不会刷新
    var downloadThreads by remember { mutableIntStateOf(prefs.downloadThreads) }
    var downloadChunkBytes by remember { mutableStateOf(prefs.downloadChunkBytes) }
    var paletteIndex by remember { mutableIntStateOf(prefs.paletteIndex.coerceIn(0, PrismPalettes.all.lastIndex)) }
    var colorStyle by remember { mutableIntStateOf(prefs.colorStyle) }
    var customSeed by remember { mutableIntStateOf(prefs.customSeed) }
    var pureBlack by remember { mutableStateOf(prefs.pureBlack) }
    var glassDock by remember { mutableStateOf(prefs.glassDock) }

    val systemDark = isSystemInDarkThemeCompat()
    val dark = when (themeMode) {
        ThemeMode.System -> systemDark
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }

    PrismTheme(
        palette = PrismPalettes.all[paletteIndex],
        dark = dark,
        pureBlack = pureBlack,
        seed = customSeed.takeIf { it != 0 }?.let { Color(it) },
        style = PrismColorStyle.entries[colorStyle.coerceIn(0, PrismColorStyle.entries.lastIndex)],
    ) {
        // 冷启动时先铺一层应用内 splash，与系统启动画面同色衔接。
        // 用 AnimatedVisibility 而不是「alpha 淡出」：淡出会让这层一直留在组合里
        // （只是 alpha=0），还会挡住下层的点击；AnimatedVisibility 退出后移除内容。
        var showSplash by rememberSaveable { mutableStateOf(true) }
        LaunchedEffect(Unit) {
            delay(620)
            showSplash = false
        }

        // 启动时检查更新（静默）：6 小时内不重复请求；发现新版本且未被用户忽略才提示。
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(1200)  // 让首屏先起来，不与启动动画抢主线程
            val now = System.currentTimeMillis()
            if (now - prefs.lastUpdateCheckMs < 6L * 60 * 60 * 1000) return@LaunchedEffect
            when (val result = AppUpdate.check(context)) {
                is AppUpdate.Result.Available -> {
                    prefs.lastUpdateCheckMs = now
                    if (result.versionName != prefs.ignoredUpdateVersion) {
                        bootUpdate = result
                    }
                }
                is AppUpdate.Result.UpToDate -> prefs.lastUpdateCheckMs = now
                is AppUpdate.Result.Failed -> { // 失败不记时间，下次启动再试
                }
            }
        }

        // 四个 tab 用分页容器：左右滑动切页，Dock 的透镜跟着手指走（mochi 式
        // 跟手紧弹簧 + 松手果冻落点，见 PrismDock）；工具页之间用同一条
        // 推入 / 返回动效（mochi IosCover：400ms 临界阻尼弹簧）。
        val pagerState = rememberPagerState(initialPage = tab) { TAB_COUNT }
        // 手指是否正拖在分页上：Dock 的透镜据此切换跟手 / 果冻两档弹簧
        var dockDragging by remember { mutableStateOf(false) }
        LaunchedEffect(pagerState) {
            pagerState.interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is DragInteraction.Start -> dockDragging = true
                    is DragInteraction.Stop, is DragInteraction.Cancel -> dockDragging = false
                }
            }
        }
        // 减弱动态效果（系统动画缩放为 0）时页面推入直接到位
        val reduceMotion = prismReduceMotion()
        // 程序化切页（点 Dock / 外部链接）直达目标页：Pager 的跨页动画会逐页滑
        // 过或先 snap 到中间页（面板→设置先到下载），用户只想进设置页，等不起。
        // 按 mochi 的分工，页面直接到位，动效由 Dock 透镜的果冻弹簧承载；
        // 期间暂停 settledPage 回写，防止中途页抢改 tab（否则会表现为点一次没反应）。
        var switchingTab by remember { mutableIntStateOf(0) }
        LaunchedEffect(tab) {
            val target = tab
            if (pagerState.currentPage == target && !pagerState.isScrollInProgress) {
                return@LaunchedEffect
            }
            switchingTab++
            try {
                pagerState.scrollToPage(target)
            } finally {
                switchingTab--
            }
        }
        // 手指滑完一页后回写 tab；程序化切页期间不回写，避免中途页抢走选中态
        LaunchedEffect(pagerState) {
            snapshotFlow { pagerState.settledPage }.collectLatest { settled ->
                if (switchingTab == 0 && tab != settled) tab = settled
                // 回到面板页 / 切 tab 时顺手刷新桌面小部件，让状态与卡片数据保持同步
                com.bacosta.d.box.widget.HomeWidgetStore.refreshAll(context)
            }
        }
        // 从工具页返回面板页时也刷新一次
        LaunchedEffect(route) {
            if (route == Route.Tabs) {
                com.bacosta.d.box.widget.HomeWidgetStore.refreshAll(context)
            }
        }

        SwipeBackContainer(
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher,
            enabled = route != Route.Tabs,
            reduceMotion = reduceMotion,
            onSwipedBack = { swipeReturn = true },
        ) {
        Box(Modifier.fillMaxSize()) {
            // 启动检查到的新版本提示（覆盖在页面上）
            bootUpdate?.let { update ->
                UpdateSheet(
                    update = update,
                    current = prefs.let {
                        runCatching {
                            context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
                        }.getOrDefault("")
                    },
                    onLater = {
                        prefs.ignoredUpdateVersion = update.versionName
                        bootUpdate = null
                    },
                    onDownload = { openUpdateDownload(update.apkUrl) },
                    onDismiss = { bootUpdate = null },
                )
            }
            AnimatedContent(
                targetState = route,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = {
                    if (swipeReturn) {
                        // 滑返回时页面已被手势滑出，下面直接是新页面，不再播推入
                        swipeReturn = false
                        with(PrismMotion) {
                            prismHorizontalPush(
                                forward = false,
                                reduceMotion = true,
                            )
                        }
                    } else {
                        with(PrismMotion) {
                            prismHorizontalPush(
                                forward = depthOf(targetState) >= depthOf(initialState),
                                reduceMotion = reduceMotion,
                            )
                        }
                    }
                },
                label = "route",
            ) { r ->
            val scope = this
            Box(Modifier.fillMaxSize().prismHorizontalPushScrim(scope)) {
            Box(Modifier.fillMaxSize().prismHorizontalPushClip(scope)) {
            when (r) {
                Route.Tabs -> {
                    val tabsContent: @Composable () -> Unit = {
                        TabsPagerBody(
                            pagerState = pagerState,
                            tab = tab,
                            onTab = { tab = it },
                            dashboardScroll = dashboardScroll,
                            toolsScroll = toolsScroll,
                            downloadsScroll = downloadsScroll,
                            settingsScroll = settingsScroll,
                            mainScrollWanted = mainScrollWanted,
                            editorPrefill = editorPrefill,
                            onEditorConsumed = { editorPrefill = null },
                            onRoute = { route = it },
                            prefs = prefs,
                            themeMode = themeMode,
                            onThemeMode = { themeMode = it },
                            paletteIndex = paletteIndex,
                            onPalette = { paletteIndex = it },
                            colorStyle = colorStyle,
                            onColorStyle = { colorStyle = it },
                            customSeed = customSeed,
                            onCustomSeed = { customSeed = it },
                            pureBlack = pureBlack,
                            onPureBlack = { pureBlack = it },
                            glassDock = glassDock,
                            onGlassDock = { glassDock = it },
                            outputDir = outputDir,
                            onOutputDir = { outputDir = it },
                            downloadThreads = downloadThreads,
                            onDownloadThreads = { downloadThreads = it },
                            downloadChunkBytes = downloadChunkBytes,
                            onDownloadChunk = { downloadChunkBytes = it },
                            onOpenUpdateDownload = { openUpdateDownload(it) },
                            onOpenWidgets = { route = Route.Widgets },
                        )
                    }
                    if (glassDock) {
                        // 玻璃 Dock：用「玻璃 Dock」工具的默认参数（模糊 / 饱和 / 明暗 /
                        // 白色蒙版 / 内描边 / 顶部高光）对底栏背后的内容做液体玻璃处理。
                        PrismGlassDockHost(
                            items = dockItems,
                            selected = tab,
                            onSelect = { tab = it },
                            modifier = Modifier.fillMaxSize(),
                            lensProgress = {
                                pagerState.currentPage + pagerState.currentPageOffsetFraction
                            },
                            dragging = dockDragging,
                        ) {
                            tabsContent()
                        }
                    } else {
                        Box(Modifier.fillMaxSize()) {
                            tabsContent()
                            TabsDock(
                                pagerState = pagerState,
                                selected = tab,
                                onSelect = { tab = it },
                                dragging = dockDragging,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .windowInsetsPadding(WindowInsets.navigationBars),
                            )
                        }
                    }
                }

                Route.Widgets -> {
                    BackHandler { route = Route.Tabs }
                    WidgetPage(onBack = { route = Route.Tabs })
                }

                Route.DefaultApps -> {
                    BackHandler { route = Route.Tabs }
                    DefaultAppsPage(onBack = { route = Route.Tabs })
                }

                Route.CrashLogs -> {
                    BackHandler { route = Route.Tabs }
                    CrashLogsPage(
                        onBack = { route = Route.Tabs },
                        onOpen = { route = Route.CrashDetail(it) },
                        showSystemLogs = true,
                    )
                }

                is Route.CrashDetail -> {
                    BackHandler { route = Route.CrashLogs }
                    CrashDetailPage(entry = r.entry, onBack = { route = Route.CrashLogs })
                }

                Route.GlassDock -> {
                    BackHandler { route = Route.Tabs }
                    GlassDockPage(onBack = { route = Route.Tabs })
                }

                Route.Terminal -> {
                    BackHandler { route = Route.Tabs }
                    TerminalPage(onBack = { route = Route.Tabs })
                }

                Route.AppManager -> {
                    BackHandler { route = Route.Tabs }
                    AppManagerPage(onBack = { route = Route.Tabs })
                }

                Route.Storage -> {
                    BackHandler { route = Route.Tabs }
                    StoragePage(
                        onBack = { route = Route.Tabs },
                        onOpenAppCaches = { route = Route.AppCaches },
                    )
                }

                Route.AppCaches -> {
                    BackHandler { route = Route.Storage }
                    AppCachePage(onBack = { route = Route.Storage })
                }

                Route.AppBackup -> {
                    BackHandler { route = Route.Tabs }
                    AppBackupPage(onBack = { route = Route.Tabs })
                }

                Route.Hosts -> {
                    BackHandler { route = Route.Tabs }
                    HostsPage(onBack = { route = Route.Tabs })
                }

                Route.CpuSchedule -> {
                    BackHandler { route = Route.Tabs }
                    CpuSchedulePage(onBack = { route = Route.Tabs })
                }

                Route.Notes -> {
                    BackHandler { route = Route.Tabs }
                    NotesPage(onBack = { route = Route.Tabs })
                }

                Route.SimCountry -> {
                    BackHandler { route = Route.Tabs }
                    SimCountryPage(onBack = { route = Route.Tabs })
                }

                Route.Battery -> {
                    BackHandler { route = Route.Tabs }
                    BatteryPage(onBack = { route = Route.Tabs })
                }

                Route.Privacy -> {
                    BackHandler { route = Route.Tabs }
                    PermissionAuditPage(onBack = { route = Route.Tabs })
                }

                Route.Automation -> {
                    BackHandler { route = Route.Tabs }
                    AutomationPage(onBack = { route = Route.Tabs })
                }

                Route.ClipText -> {
                    BackHandler { route = Route.Tabs }
                    ClipTextPage(onBack = { route = Route.Tabs })
                }

                Route.NetworkDiag -> {
                    BackHandler { route = Route.Tabs }
                    NetworkDiagPage(onBack = { route = Route.Tabs })
                }

                Route.Github -> {
                    BackHandler { route = Route.Tabs }
                    GitHubPage(onBack = { route = Route.Tabs }, onOpenDownloads = { route = Route.Downloads })
                }

                Route.GithubStore -> {
                    BackHandler { route = Route.Tabs }
                    GitHubStorePage(
                        onBack = { route = Route.Tabs },
                        onOpenDownloads = { route = Route.Downloads },
                    )
                }

                Route.Speed -> {
                    BackHandler { route = Route.Tabs }
                    SpeedPage(onBack = { route = Route.Tabs })
                }

                Route.ActivityProcess -> {
                    BackHandler { route = Route.Tabs }
                    ActivityProcessPage(onBack = { route = Route.Tabs })
                }

                Route.Flash -> {
                    BackHandler { route = Route.Tabs }
                    FlashPage(onBack = { route = Route.Tabs })
                }

                Route.Theme -> {
                    BackHandler { route = Route.Tabs }
                    ThemePage(onBack = { route = Route.Tabs }, onOpenDownloads = { route = Route.Downloads })
                }

                Route.AppStore -> {
                    BackHandler { route = Route.Tabs }
                    AppStorePage(onBack = { route = Route.Tabs }, onOpenDownloads = { route = Route.Downloads })
                }

                Route.Lan -> {
                    BackHandler { route = Route.Tabs }
                    LanPage(onBack = { route = Route.Tabs })
                }

                Route.BootAnim -> {
                    BackHandler { route = Route.Tabs }
                    BootAnimPage(onBack = { route = Route.Tabs })
                }

                Route.Sources -> {
                    BackHandler { route = Route.Tabs }
                    SourcesPage(onBack = { route = Route.Tabs })
                }

                Route.ProcessTextManager -> {
                    BackHandler { route = Route.Tabs }
                    ProcessTextManagerPage(onBack = { route = Route.Tabs })
                }

                Route.CloudParse -> {
                    BackHandler { route = Route.Tabs }
                    CloudParsePage(onBack = { route = Route.Tabs }, onOpenDownloads = { route = Route.Downloads })
                }

                Route.VideoParse -> {
                    BackHandler { route = Route.Tabs }
                    VideoParsePage(onBack = { route = Route.Tabs }, onOpenDownloads = { route = Route.Downloads })
                }

                Route.Downloads -> {
                    BackHandler { route = Route.Tabs }
                    DownloadsPage(
                        onBack = { route = Route.Tabs },
                        prefill = editorPrefill,
                        onEditorConsumed = { editorPrefill = null },
                    )
                }

                Route.Wallpaper -> {
                    BackHandler { route = Route.Tabs }
                    WallpaperPage(onBack = { route = Route.Tabs })
                }

                Route.WallpaperGallery -> {
                    BackHandler { route = Route.Tabs }
                    com.bacosta.d.box.wall.WallpaperGalleryPage(onBack = { route = Route.Tabs })
                }
                Route.GhostMode -> {
                    BackHandler { route = Route.Tabs }
                    GhostModePage(onBack = { route = Route.Tabs })
                }
                Route.TempMail -> {
                    BackHandler { route = Route.Tabs }
                    TempMailPage(onBack = { route = Route.Tabs })
                }
                Route.Password -> {
                    BackHandler { route = Route.Tabs }
                    PasswordPage(onBack = { route = Route.Tabs })
                }
                Route.Music -> {
                    BackHandler { route = Route.Tabs }
                    MusicPage(onBack = { route = Route.Tabs })
                }
                Route.Podcast -> {
                    BackHandler { route = Route.Tabs }
                    PodcastPage(onBack = { route = Route.Tabs })
                }
                Route.Radio -> {
                    BackHandler { route = Route.Tabs }
                    RadioPage(onBack = { route = Route.Tabs })
                }
                Route.Rss -> {
                    BackHandler { route = Route.Tabs }
                    RssPage(onBack = { route = Route.Tabs })
                }
                Route.Novel -> {
                    BackHandler { route = Route.Tabs }
                    NovelPage(onBack = { route = Route.Tabs })
                }
                Route.ShareSave -> {
                    BackHandler { route = Route.Tabs }
                    ShareSavePage(
                        onBack = { route = Route.Tabs },
                        onOpenSettings = {
                            tab = 3
                            route = Route.Tabs
                        },
                    )
                }
                Route.Zhuiju -> {
                    BackHandler { route = Route.Tabs }
                    ZhuijuPage(onBack = { route = Route.Tabs })
                }
                Route.ResourceIndex -> {
                    BackHandler { route = Route.Tabs }
                    ResourceIndexPage(
                        onBack = { route = Route.Tabs },
                        onOpenNovel = { route = Route.Novel },
                    )
                }
            }
            }
            }
            }

            // 朗读悬浮条在 App 层：切到工具箱 / 设置 / 下载页也保留，可收起
            if (audioState.audioActive) {
                FloatingReadBar(
                    modifier = Modifier.align(Alignment.BottomCenter),
                    state = audioState,
                    expanded = audioBarExpanded,
                    onToggleExpanded = {
                        if (audioBarExpanded) {
                            audioBarExpanded = false
                        } else {
                            audioBarExpanded = true
                            route = Route.Novel
                        }
                    },
                    onToggle = { NovelReadPlayer.toggle(context) },
                    onPrev = {
                        NovelReadPlayer.requestChapterStep(-1)
                        route = Route.Novel
                    },
                    onNext = {
                        NovelReadPlayer.requestChapterStep(1)
                        route = Route.Novel
                    },
                    onSlower = {
                        NovelReadPlayer.setSpeed(context, ((audioState.speed - 0.1f) * 10).toInt().coerceIn(5, 30) / 10f)
                    },
                    onFaster = {
                        NovelReadPlayer.setSpeed(context, ((audioState.speed + 0.1f) * 10).toInt().coerceIn(5, 30) / 10f)
                    },
                    onClose = { NovelReadPlayer.stop(context) },
                )
            }

            // AnimatedVisibility：淡出结束后移除这一层，
            // 不会留下一个 alpha=0 但仍挡触摸的全屏层。
            // 进场不淡入：splash 原本就是瞬时出现（冷启动时先盖住底下的内容），
            // 加 fadeIn 会先露出 App 内容再淡入，多一次闪烁。
            AnimatedVisibility(
                visible = showSplash,
                enter = EnterTransition.None,
                exit = fadeOut(tween(durationMillis = 220, easing = PrismEasing.Out)),
            ) {
                SplashLayer()
            }
        }
        }
    }
}


/** 根页四个 tab 的分页内容（面板 / 工具箱 / 下载 / 设置）。 */
@Composable
private fun TabsPagerBody(
    pagerState: androidx.compose.foundation.pager.PagerState,
    tab: Int,
    onTab: (Int) -> Unit,
    dashboardScroll: LazyListState,
    toolsScroll: LazyListState,
    downloadsScroll: LazyListState,
    settingsScroll: LazyListState,
    mainScrollWanted: androidx.compose.runtime.MutableState<String?>,
    editorPrefill: String?,
    onEditorConsumed: () -> Unit,
    onRoute: (Route) -> Unit,
    prefs: BoxPrefs,
    themeMode: ThemeMode,
    onThemeMode: (ThemeMode) -> Unit,
    paletteIndex: Int,
    onPalette: (Int) -> Unit,
    colorStyle: Int,
    onColorStyle: (Int) -> Unit,
    customSeed: Int,
    onCustomSeed: (Int) -> Unit,
    pureBlack: Boolean,
    onPureBlack: (Boolean) -> Unit,
    glassDock: Boolean,
    onGlassDock: (Boolean) -> Unit,
    outputDir: String,
    onOutputDir: (String) -> Unit,
    downloadThreads: Int,
    onDownloadThreads: (Int) -> Unit,
    downloadChunkBytes: Long,
    onDownloadChunk: (Long) -> Unit,
    onOpenUpdateDownload: (String) -> Unit,
    onOpenWidgets: () -> Unit,
) {
    HorizontalPager(
        state = pagerState,
        modifier = Modifier.fillMaxSize(),
        beyondViewportPageCount = 1,
    ) { page ->

                when (page) {
                    0 -> DashboardPage(
                        isCurrent = pagerState.settledPage == 0,
                        listState = dashboardScroll,
                        onOpenDownloads = { onRoute(Route.Downloads) },
                        onOpenWallpaperGallery = { onRoute(Route.WallpaperGallery) },
                        onOpenTool = { title ->
                            // 收藏卡点了具体工具就直达；null 只是切到工具箱
                            if (title == null) onTab(1) else mainScrollWanted.value = title
                        },
                        tools = ToolsRegistry.tools,
                        onOpenMusic = {
                            // 面板音乐卡片点进来直接落在播放器页
                            com.bacosta.d.box.music.MusicPlayer.requestOpenPlayer()
                            onRoute(Route.Music)
                        },
                        onOpenPodcast = { onRoute(Route.Podcast) },
                        onOpenRadio = { onRoute(Route.Radio) },
                        onOpenRss = { onRoute(Route.Rss) },
                        onOpenNotes = { onRoute(Route.Notes) },
                        onOpenClipText = { onRoute(Route.ClipText) },
                        onOpenPrivacy = { onRoute(Route.Privacy) },
                        onOpenAutomation = { onRoute(Route.Automation) },
                    )
                    1 -> ToolsPage(
                        listState = toolsScroll,
                        openTool = mainScrollWanted.value,
                        onOpenToolConsumed = { mainScrollWanted.value = null },
                        onOpenDefaultApps = { onRoute(Route.DefaultApps) },
                        onOpenCrashLogs = { onRoute(Route.CrashLogs) },
                        onOpenGlassDock = { onRoute(Route.GlassDock) },
                        onOpenTerminal = { onRoute(Route.Terminal) },
                        onOpenAppManager = { onRoute(Route.AppManager) },
                        onOpenStorage = { onRoute(Route.Storage) },
                        onOpenClipText = { onRoute(Route.ClipText) },
                        onOpenNetworkDiag = { onRoute(Route.NetworkDiag) },
                        onOpenGithub = { onRoute(Route.Github) },
                        onOpenGithubStore = { onRoute(Route.GithubStore) },
                        onOpenSpeed = { onRoute(Route.Speed) },
                        onOpenActivityProcess = { onRoute(Route.ActivityProcess) },
                        onOpenFlash = { onRoute(Route.Flash) },
                        onOpenTheme = { onRoute(Route.Theme) },
                        onOpenAppStore = { onRoute(Route.AppStore) },
                        onOpenLan = { onRoute(Route.Lan) },
                        onOpenBootAnim = { onRoute(Route.BootAnim) },
                        onOpenProcessTextManager = { onRoute(Route.ProcessTextManager) },
                        onOpenCloudParse = { onRoute(Route.CloudParse) },
                        onOpenVideoParse = { onRoute(Route.VideoParse) },
                        onOpenWallpaper = { onRoute(Route.Wallpaper) },
                        onOpenWallpaperGallery = { onRoute(Route.WallpaperGallery) },
                        onOpenGhostMode = { onRoute(Route.GhostMode) },
                        onOpenTempMail = { onRoute(Route.TempMail) },
                        onOpenMusic = { onRoute(Route.Music) },
                        onOpenPodcast = { onRoute(Route.Podcast) },
                        onOpenRadio = { onRoute(Route.Radio) },
                        onOpenRss = { onRoute(Route.Rss) },
                        onOpenNovel = { onRoute(Route.Novel) },
                        onOpenShareSave = { onRoute(Route.ShareSave) },
                        onOpenZhuiju = { onRoute(Route.Zhuiju) },
                        onOpenResourceIndex = { onRoute(Route.ResourceIndex) },
                        onOpenPassword = { onRoute(Route.Password) },
                        onOpenAppBackup = { onRoute(Route.AppBackup) },
                        onOpenHosts = { onRoute(Route.Hosts) },
                        onOpenCpuSchedule = { onRoute(Route.CpuSchedule) },
                        onOpenNotes = { onRoute(Route.Notes) },
                        onOpenSimCountry = { onRoute(Route.SimCountry) },
                        onOpenBattery = { onRoute(Route.Battery) },
                        onOpenPrivacy = { onRoute(Route.Privacy) },
                        onOpenAutomation = { onRoute(Route.Automation) },
                        onOpenWidgets = onOpenWidgets,
                    )
                    2 -> DownloadsPage(
                        listState = downloadsScroll,
                        onBack = { onTab(1) },
                        prefill = editorPrefill,
                        onEditorConsumed = onEditorConsumed,
                    )
                    else -> SettingsPage(
                        listState = settingsScroll,
                        themeMode = themeMode,
                        onThemeMode = { onThemeMode(it); prefs.themeMode = it },
                        paletteIndex = paletteIndex,
                        onPalette = { onPalette(it); prefs.paletteIndex = it },
                        colorStyle = colorStyle,
                        onColorStyle = { onColorStyle(it); prefs.colorStyle = it },
                        customSeed = customSeed,
                        onCustomSeed = { onCustomSeed(it); prefs.customSeed = it },
                        pureBlack = pureBlack,
                        onPureBlack = { onPureBlack(it); prefs.pureBlack = it },
                        glassDock = glassDock,
                        onGlassDock = { onGlassDock(it); prefs.glassDock = it },
                        onOpenSources = { onRoute(Route.Sources) },
                        onOpenDownloadCenter = { onOpenUpdateDownload(it) },
                        outputDir = outputDir,
                        onOutputDir = { onOutputDir(it); prefs.outputDir = it },
                        downloadThreads = downloadThreads,
                        onDownloadThreads = { onDownloadThreads(it); prefs.downloadThreads = it },
                        downloadChunkBytes = downloadChunkBytes,
                        onDownloadChunk = { onDownloadChunk(it); prefs.downloadChunkBytes = it },
                    )
                }
    }
}

@Composable
private fun SplashLayer() {
    val colors = LocalPrismColors.current
    val background = PrismSurface.Page.colorOf(colors)
    Box(
        Modifier
            .fillMaxSize()
            .background(background),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Image(
                painter = painterResource(R.mipmap.ic_splash),
                contentDescription = null,
                // ic_splash.png 本身就是圆角方形（带透明角），再裁一刀会变成八边形
                modifier = Modifier.size(96.dp),
            )
            Spacer(Modifier.size(18.dp))
            Text("自用工具箱", style = PrismType.Title2, color = colors.onSurface)
            Spacer(Modifier.size(6.dp))
            Text(
                "root 级系统工具箱",
                style = PrismType.Footnote,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

/** Dock 的四个 tab：面板 / 工具箱 / 下载 / 设置。 */
private const val TAB_COUNT = 4

/**
 * Dock 外壳：把分页偏移的读取收在独立作用域里。
 * 动画切页时只有 Dock 自己随帧重组，不会带着整个分页树（面板 / 工具箱 / 下载 / 设置）逐帧重组。
 */
@Composable
private fun TabsDock(
    pagerState: androidx.compose.foundation.pager.PagerState,
    selected: Int,
    onSelect: (Int) -> Unit,
    dragging: Boolean,
    modifier: Modifier = Modifier,
) {
    PrismDock(
        items = dockItems,
        selected = selected,
        onSelect = onSelect,
        glass = false,
        dragging = dragging,
        lensProgress = { pagerState.currentPage + pagerState.currentPageOffsetFraction },
        modifier = modifier,
    )
}

/**
 * 路由层级：只用来决定推入方向。
 * 0 = tab 主页，1 = 工具页，2 = 工具页里再进一层（崩溃详情）。
 */
private fun depthOf(route: Route): Int = when (route) {
    Route.Tabs -> 0
    is Route.CrashDetail -> 2
    else -> 1
}

private val dockItems: List<PrismDockItem>
    @Composable get() = listOf(
        PrismDockItem("面板") { on -> DockGlyph(Icons.Rounded.PhoneAndroid, on) },
        PrismDockItem("工具箱") { on -> DockGlyph(Icons.Rounded.Handyman, on) },
        PrismDockItem("下载") { on -> DockGlyph(Icons.Rounded.DownloadDone, on) },
        PrismDockItem("设置") { on -> DockGlyph(Icons.Rounded.Settings, on) },
    )

@Composable
private fun DockGlyph(icon: ImageVector, on: Boolean) {
    // 选中色由 PrismDock 的 LocalContentColor 给出（玻璃栏 primary / 纯色栏 onSecondaryContainer）。
    Icon(
        imageVector = icon,
        contentDescription = null,
        tint = androidx.compose.material3.LocalContentColor.current,
        modifier = Modifier.size(22.dp),
    )
}
