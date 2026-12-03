package com.bacosta.d.box

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Handyman
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Numbers
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismPalettes
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismSwitch
import io.github.prism.ui.PrismTonalButton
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
    onOpenSources: () -> Unit,
    outputDir: String,
    onOutputDir: (String) -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    var showPaletteSheet by remember { mutableStateOf(false) }
    var versionName by remember { mutableStateOf("1.0") }
    var showOutputSheet by remember { mutableStateOf(false) }
    var outputInput by remember { mutableStateOf(outputDir) }

    LaunchedEffect(Unit) {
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            LeadingGlyph(Icons.Rounded.Brightness6)
                            Spacer(Modifier.width(12.dp))
                            Text("主题", style = PrismType.Body, color = colors.onSurface)
                        }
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
                        leading = { LeadingGlyph(Icons.Rounded.Palette) },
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
                        leading = { LeadingGlyph(Icons.Rounded.DarkMode) },
                        showDivider = true,
                        trailing = {
                            PrismSwitch(checked = pureBlack, onCheckedChange = onPureBlack)
                        },
                    )
                    PrismListRow(
                        title = "玻璃 Dock",
                        leading = { LeadingGlyph(Icons.Rounded.Layers) },
                        trailing = {
                            PrismSwitch(checked = glassDock, onCheckedChange = onGlassDock)
                        },
                    )
                }
            }

            item {
                PrismSectionHeader("存储")
                PrismListGroup {
                    PrismListRow(
                        title = "输出路径",
                        leading = { LeadingGlyph(Icons.Rounded.Folder) },
                        showDivider = true,
                        onClick = {
                            outputInput = outputDir
                            showOutputSheet = true
                        },
                    )
                    PrismListRow(
                        title = "恢复默认",
                        leading = { LeadingGlyph(Icons.Rounded.Restore) },
                        onClick = { onOutputDir(BoxPrefs.DEFAULT_OUTPUT_DIR) },
                    )
                }
            }

            item {
                PrismSectionHeader("关于")
                PrismListGroup {
                    PrismListRow(
                        title = "自用工具箱",
                        leading = { LeadingGlyph(Icons.Rounded.Handyman) },
                        showDivider = true,
                    )
                    PrismListRow(
                        title = "版本",
                        leading = { LeadingGlyph(Icons.Rounded.Numbers) },
                        showDivider = true,
                        trailing = { TrailingValue(versionName) },
                    )
                    PrismListRow(
                        title = "GitHub 仓库",
                        leading = { LeadingGlyph(Icons.Rounded.Code) },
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
                        title = "代码来源",
                        leading = { LeadingGlyph(Icons.Rounded.Article) },
                        showDivider = true,
                        onClick = onOpenSources,
                    )
                    PrismListRow(
                        title = "包名",
                        leading = { LeadingGlyph(Icons.Rounded.Android) },
                        onClick = { copyText(context, "com.bacosta.d.box", "包名") },
                        trailing = { TrailingValue("com.bacosta.d.box") },
                    )
                }
                Spacer(Modifier.height(40.dp))
            }
        }
    }

    if (showOutputSheet) {
        PrismModalSheet(
            onDismissRequest = { showOutputSheet = false },
            skipPartiallyExpanded = true,
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp)) {
                Text("输出路径", style = PrismType.PageTitle, color = colors.onSurface)
                Spacer(Modifier.height(16.dp))
                PrismSearchField(
                    value = outputInput,
                    onValueChange = { outputInput = it },
                    placeholder = BoxPrefs.DEFAULT_OUTPUT_DIR,
                    height = 46.dp,
                )
                Spacer(Modifier.height(10.dp))
                PrismListGroup {
                    PrismListRow(
                        title = "下载目录（默认）",
                        showDivider = true,
                        onClick = { outputInput = BoxPrefs.DEFAULT_OUTPUT_DIR },
                    )
                    PrismListRow(
                        title = "存储根目录",
                        onClick = { outputInput = "/sdcard" },
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrismTonalButton(text = "取消", onClick = { showOutputSheet = false })
                    PrismButton(
                        text = "保存",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val dir = outputInput.trim().trimEnd('/')
                            if (!dir.startsWith("/") || dir.length < 2) {
                                toast(context, "路径要以 / 开头")
                            } else {
                                onOutputDir(dir)
                                showOutputSheet = false
                            }
                        },
                    )
                }
                Spacer(Modifier.height(20.dp))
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

/** 右侧的值文字：次要前景色、单行、过长省略。 */
@Composable
private fun TrailingValue(text: String) {
    val colors = LocalPrismColors.current
    Text(
        text = text,
        style = PrismType.Footnote,
        color = colors.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** 设置项行首的图标，统一 20 dp、次要前景色。 */
@Composable
private fun LeadingGlyph(icon: ImageVector) {
    val colors = LocalPrismColors.current
    Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}
