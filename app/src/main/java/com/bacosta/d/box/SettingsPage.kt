package com.bacosta.d.box

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismPalettes
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismSwitch
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val paletteNames = listOf("蓝色", "紫色", "粉色", "绿色")

@Composable
fun SettingsPage(
    themeMode: ThemeMode,
    onThemeMode: (ThemeMode) -> Unit,
    paletteIndex: Int,
    onPalette: (Int) -> Unit,
    pureBlack: Boolean,
    onPureBlack: (Boolean) -> Unit,
    glassDock: Boolean,
    onGlassDock: (Boolean) -> Unit,
    showSystemLogs: Boolean,
    onShowSystemLogs: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    var showPaletteSheet by remember { mutableStateOf(false) }
    var rootOk by remember { mutableStateOf<Boolean?>(null) }
    var rootProbe by remember { mutableIntStateOf(0) }
    var versionName by remember { mutableStateOf("1.0") }

    LaunchedEffect(rootProbe) {
        rootOk = withContext(Dispatchers.IO) { Root.check() }
        versionName = withContext(Dispatchers.IO) {
            runCatching {
                context.packageManager.getPackageInfo(context.packageName, 0).versionName
            }.getOrNull() ?: "1.0"
        }
    }

    PrismScaffold(title = "设置", subtitle = "外观与关于") { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = withDockBottom(padding),
        ) {
            item {
                PrismSectionHeader("外观", first = true)
                PrismListGroup {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text("主题", style = PrismType.Body, color = colors.onSurface)
                        Spacer(Modifier.height(10.dp))
                        PrismSegmentedControl(
                            options = ThemeMode.entries.map { it.label },
                            selected = themeMode.ordinal,
                            onSelect = { onThemeMode(ThemeMode.entries[it]) },
                            height = 38.dp,
                        )
                    }
                    PrismListRow(
                        title = "主题色",
                        subtitle = paletteNames.getOrElse(paletteIndex) { "蓝色" },
                        showDivider = true,
                        onClick = { showPaletteSheet = true },
                        trailing = {
                            Box(
                                Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(PrismPalettes.all[paletteIndex].seed),
                            )
                        },
                    )
                    PrismListRow(
                        title = "纯黑背景",
                        subtitle = "深色下页面取纯黑",
                        showDivider = true,
                        trailing = {
                            PrismSwitch(checked = pureBlack, onCheckedChange = onPureBlack)
                        },
                    )
                    PrismListRow(
                        title = "玻璃 Dock",
                        subtitle = "液态玻璃底栏",
                        trailing = {
                            PrismSwitch(checked = glassDock, onCheckedChange = onGlassDock)
                        },
                    )
                }
                PrismListFooter("主题色与外观立即生效，改动会保存。")
            }

            item {
                PrismSectionHeader("工具")
                PrismListGroup {
                    PrismListRow(
                        title = "包含系统级日志",
                        subtitle = "显示 system_server / 系统应用的崩溃与 ANR",
                        trailing = {
                            PrismSwitch(
                                checked = showSystemLogs,
                                onCheckedChange = onShowSystemLogs,
                            )
                        },
                    )
                }
            }

            item {
                PrismSectionHeader("关于")
                PrismListGroup {
                    PrismListRow(title = "自用工具箱", subtitle = "root 级系统工具箱", showDivider = true)
                    PrismListRow(title = "版本", subtitle = versionName, showDivider = true)
                    PrismListRow(
                        title = "GitHub 仓库",
                        subtitle = "github.com/bacosta-d/box",
                        showDivider = true,
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse("https://github.com/bacosta-d/box"),
                                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        },
                    )
                    PrismListRow(
                        title = "包名",
                        subtitle = "com.bacosta.d.box",
                        showDivider = true,
                        onClick = { copyText(context, "com.bacosta.d.box", "包名") },
                    )
                    PrismListRow(
                        title = "Root 状态",
                        subtitle = when (rootOk) {
                            true -> "su 可用，uid=0"
                            false -> "未获得 root 授权"
                            null -> "检测中…"
                        },
                        onClick = {
                            rootOk = null
                            rootProbe++
                        },
                    )
                }
                PrismListFooter("所有系统操作都以 root 身份执行，写入前会读回校验。")
                Spacer(Modifier.height(40.dp))
            }
        }
    }

    if (showPaletteSheet) {
        PrismModalSheet(
            onDismissRequest = { showPaletteSheet = false },
            skipPartiallyExpanded = true,
        ) {
            Column(Modifier.padding(horizontal = 0.dp, vertical = 8.dp)) {
                Text(
                    text = "主题色",
                    style = PrismType.PageTitle,
                    color = colors.onSurface,
                    modifier = Modifier.padding(start = 22.dp, bottom = 14.dp),
                )
                PrismListGroup {
                    PrismPalettes.all.forEachIndexed { index, palette ->
                        PrismListRow(
                            title = paletteNames.getOrElse(index) { palette.name },
                            subtitle = palette.name,
                            showDivider = index != PrismPalettes.all.lastIndex,
                            onClick = {
                                onPalette(index)
                                showPaletteSheet = false
                            },
                            leading = {
                                Box(
                                    Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(palette.seed),
                                )
                            },
                            trailing = if (index == paletteIndex) {
                                {
                                    Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = colors.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            } else {
                                null
                            },
                        )
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
