package com.bacosta.d.box

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismDock
import io.github.prism.ui.PrismDockItem
import io.github.prism.ui.PrismPalettes
import io.github.prism.ui.PrismTheme
import io.github.prism.ui.isSystemInDarkThemeCompat

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
    data object Shortcut : Route
    data object Flash : Route
}

@Composable
fun BoxApp() {
    val context = LocalContext.current
    val prefs = remember { BoxPrefs(context) }

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var route by remember { mutableStateOf<Route>(Route.Tabs) }

    var themeMode by remember { mutableStateOf(prefs.themeMode) }
    var paletteIndex by remember { mutableIntStateOf(prefs.paletteIndex.coerceIn(0, PrismPalettes.all.lastIndex)) }
    var pureBlack by remember { mutableStateOf(prefs.pureBlack) }
    var glassDock by remember { mutableStateOf(prefs.glassDock) }
    var showSystemLogs by remember { mutableStateOf(prefs.showSystemLogs) }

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
                                onOpenShortcut = { route = Route.Shortcut },
                                onOpenFlash = { route = Route.Flash },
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
                                showSystemLogs = showSystemLogs,
                                onShowSystemLogs = { showSystemLogs = it; prefs.showSystemLogs = it },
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
                        showSystemLogs = showSystemLogs,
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

                Route.Shortcut -> {
                    BackHandler { route = Route.Tabs }
                    ShortcutPage(onBack = { route = Route.Tabs })
                }

                Route.Flash -> {
                    BackHandler { route = Route.Tabs }
                    FlashPage(onBack = { route = Route.Tabs })
                }
            }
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
