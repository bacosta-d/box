package com.bacosta.d.box

import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Handyman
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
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
import io.github.prism.ui.PrismPalettes
import io.github.prism.ui.PrismType
import io.github.prism.ui.PrismTheme
import io.github.prism.ui.isSystemInDarkThemeCompat
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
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
    data object Github : Route
    data object Speed : Route
    data object Shortcut : Route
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
}

@Composable
fun BoxApp() {
    val context = LocalContext.current
    val prefs = remember { BoxPrefs(context) }

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var route by remember { mutableStateOf<Route>(Route.Tabs) }

    var themeMode by remember { mutableStateOf(prefs.themeMode) }
    var outputDir by remember { mutableStateOf(prefs.outputDir) }
    var paletteIndex by remember { mutableIntStateOf(prefs.paletteIndex.coerceIn(0, PrismPalettes.all.lastIndex)) }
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
    ) {
        // 冷启动时先铺一层应用内 splash，与系统启动画面同色衔接
        var showSplash by rememberSaveable { mutableStateOf(true) }
        val splashAlpha by animateFloatAsState(
            targetValue = if (showSplash) 1f else 0f,
            animationSpec = tween(durationMillis = 260),
            label = "splash",
        )
        LaunchedEffect(Unit) {
            delay(620)
            showSplash = false
        }

        Box(Modifier.fillMaxSize()) {
            when (val r = route) {
                Route.Tabs -> {
                    Box(Modifier.fillMaxSize()) {
                        when (tab) {
                            0 -> DashboardPage()
                            1 -> ToolsPage(
                                onOpenDefaultApps = { route = Route.DefaultApps },
                                onOpenCrashLogs = { route = Route.CrashLogs },
                                onOpenGlassDock = { route = Route.GlassDock },
                                onOpenTerminal = { route = Route.Terminal },
                                onOpenAppManager = { route = Route.AppManager },
                                onOpenGithub = { route = Route.Github },
                                onOpenSpeed = { route = Route.Speed },
                                onOpenShortcut = { route = Route.Shortcut },
                                onOpenFlash = { route = Route.Flash },
                                onOpenTheme = { route = Route.Theme },
                                onOpenAppStore = { route = Route.AppStore },
                                onOpenLan = { route = Route.Lan },
                                onOpenBootAnim = { route = Route.BootAnim },
                                onOpenProcessTextManager = { route = Route.ProcessTextManager },
                                onOpenCloudParse = { route = Route.CloudParse },
                                onOpenVideoParse = { route = Route.VideoParse },
                                onOpenDownloads = { route = Route.Downloads },
                            )
                            else -> SettingsPage(
                                themeMode = themeMode,
                                onThemeMode = { themeMode = it; prefs.themeMode = it },
                                paletteIndex = paletteIndex,
                                onPalette = { paletteIndex = it; prefs.paletteIndex = it },
                                pureBlack = pureBlack,
                                onPureBlack = { pureBlack = it; prefs.pureBlack = it },
                                glassDock = glassDock,
                                onGlassDock = { glassDock = it; prefs.glassDock = it },
                                onOpenSources = { route = Route.Sources },
                                outputDir = outputDir,
                                onOutputDir = { outputDir = it; prefs.outputDir = it },
                            )
                        }
                        PrismDock(
                            items = dockItems,
                            selected = tab,
                            onSelect = { tab = it },
                            glass = glassDock,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .windowInsetsPadding(WindowInsets.navigationBars),
                        )
                    }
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

                Route.Github -> {
                    BackHandler { route = Route.Tabs }
                    GitHubPage(onBack = { route = Route.Tabs })
                }

                Route.Speed -> {
                    BackHandler { route = Route.Tabs }
                    SpeedPage(onBack = { route = Route.Tabs })
                }

                Route.Shortcut -> {
                    BackHandler { route = Route.Tabs }
                    ShortcutPage(onBack = { route = Route.Tabs })
                }

                Route.Flash -> {
                    BackHandler { route = Route.Tabs }
                    FlashPage(onBack = { route = Route.Tabs })
                }

                Route.Theme -> {
                    BackHandler { route = Route.Tabs }
                    ThemePage(onBack = { route = Route.Tabs })
                }

                Route.AppStore -> {
                    BackHandler { route = Route.Tabs }
                    AppStorePage(onBack = { route = Route.Tabs })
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
                    CloudParsePage(onBack = { route = Route.Tabs })
                }

                Route.VideoParse -> {
                    BackHandler { route = Route.Tabs }
                    VideoParsePage(onBack = { route = Route.Tabs })
                }

                Route.Downloads -> {
                    BackHandler { route = Route.Tabs }
                    DownloadsPage(onBack = { route = Route.Tabs })
                }
            }

            if (splashAlpha > 0.01f) {
                Box(Modifier.fillMaxSize().alpha(splashAlpha)) {
                    SplashLayer()
                }
            }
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

private val dockItems: List<PrismDockItem>
    @Composable get() = listOf(
        PrismDockItem("本机") { on -> DockGlyph(Icons.Rounded.PhoneAndroid, on) },
        PrismDockItem("工具箱") { on -> DockGlyph(Icons.Rounded.Handyman, on) },
        PrismDockItem("设置") { on -> DockGlyph(Icons.Rounded.Settings, on) },
    )

@Composable
private fun DockGlyph(icon: ImageVector, on: Boolean) {
    val colors = LocalPrismColors.current
    Icon(
        imageVector = icon,
        contentDescription = null,
        tint = if (on) colors.onSurface else colors.onSurfaceVariant,
        modifier = Modifier.size(26.dp),
    )
}
