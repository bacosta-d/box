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
import androidx.compose.material.icons.rounded.Ballot
import androidx.compose.material.icons.rounded.CallSplit
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Handyman
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Numbers
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismAlert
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
import kotlinx.coroutines.launch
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
    downloadThreads: Int,
    onDownloadThreads: (Int) -> Unit,
    downloadChunkBytes: Long,
    onDownloadChunk: (Long) -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    var showPaletteSheet by remember { mutableStateOf(false) }
    var versionName by remember { mutableStateOf("1.0") }
    var showOutputSheet by remember { mutableStateOf(false) }
    var outputInput by remember { mutableStateOf(outputDir) }
    var showThreadsSheet by remember { mutableStateOf(false) }
    var showChunkSheet by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var updateNotice by remember { mutableStateOf<Pair<String, String>?>(null) }
    var pendingUpdate by remember { mutableStateOf<AppUpdate.Result.Available?>(null) }

    LaunchedEffect(Unit) {
        versionName = withContext(Dispatchers.IO) {
            runCatching {
                context.packageManager.getPackageInfo(context.packageName, 0).versionName
            }.getOrNull() ?: "1.0"
        }
    }

    fun checkUpdate() {
        if (checking) return
        checking = true
        scope.launch {
            when (val result = AppUpdate.check(context)) {
                is AppUpdate.Result.UpToDate -> {
                    updateNotice = "已是最新" to "当前版本 ${result.current}，没有新版本。"
                }
                is AppUpdate.Result.Failed -> {
                    updateNotice = "检查失败" to result.reason
                }
                is AppUpdate.Result.Available -> {
                    pendingUpdate = result
                }
            }
            checking = false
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
                            BoxLeadingGlyph(Icons.Rounded.Brightness6)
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
                        leading = { BoxLeadingGlyph(Icons.Rounded.Palette) },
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
                        leading = { BoxLeadingGlyph(Icons.Rounded.DarkMode) },
                        showDivider = true,
                        trailing = {
                            PrismSwitch(checked = pureBlack, onCheckedChange = onPureBlack)
                        },
                    )
                    PrismListRow(
                        title = "玻璃 Dock",
                        leading = { BoxLeadingGlyph(Icons.Rounded.Layers) },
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
                        leading = { BoxLeadingGlyph(Icons.Rounded.Folder) },
                        showDivider = true,
                        onClick = {
                            outputInput = outputDir
                            showOutputSheet = true
                        },
                    )
                    PrismListRow(
                        title = "恢复默认",
                        leading = { BoxLeadingGlyph(Icons.Rounded.Restore) },
                        onClick = { onOutputDir(BoxPrefs.DEFAULT_OUTPUT_DIR) },
                    )
                }
            }

            item {
                PrismSectionHeader("下载器")
                PrismListGroup {
                    PrismListRow(
                        title = "下载线程数",
                        subtitle = "每任务并发连接，1–16",
                        leading = { BoxLeadingGlyph(Icons.Rounded.CallSplit) },
                        showDivider = true,
                        trailing = { BoxTrailingValue("$downloadThreads") },
                        onClick = { showThreadsSheet = true },
                    )
                    PrismListRow(
                        title = "分片大小",
                        subtitle = "每个分片多大，支持 Range 才生效",
                        leading = { BoxLeadingGlyph(Icons.Rounded.Ballot) },
                        trailing = { BoxTrailingValue("${downloadChunkBytes / 1024 / 1024} MiB") },
                        onClick = { showChunkSheet = true },
                    )
                }
            }

            item {
                PrismSectionHeader("关于")
                PrismListGroup {
                    PrismListRow(
                        title = "自用工具箱",
                        leading = { BoxLeadingGlyph(Icons.Rounded.Handyman) },
                        showDivider = true,
                    )
                    PrismListRow(
                        title = if (checking) "检查更新…" else "检查更新",
                        leading = { BoxLeadingGlyph(Icons.Rounded.SystemUpdate) },
                        subtitle = "当前版本 $versionName",
                        showDivider = true,
                        enabled = !checking,
                        onClick = { checkUpdate() },
                    )
                    PrismListRow(
                        title = "GitHub 仓库",
                        leading = { BoxLeadingGlyph(Icons.Rounded.Code) },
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
                        leading = { BoxLeadingGlyph(Icons.Rounded.Article) },
                        showDivider = true,
                        onClick = onOpenSources,
                    )
                    PrismListRow(
                        title = "包名",
                        leading = { BoxLeadingGlyph(Icons.Rounded.Android) },
                        onClick = { copyText(context, "com.bacosta.d.box", "包名") },
                        trailing = { BoxTrailingValue("com.bacosta.d.box") },
                    )
                }
                Spacer(Modifier.height(40.dp))
            }
        }
    }

    updateNotice?.let { (title, message) ->
        PrismAlert(
            title = title,
            message = message,
            confirmText = "好",
            dismissText = null,
            onDismiss = { updateNotice = null },
            onConfirm = { updateNotice = null },
        )
    }

    pendingUpdate?.let { update ->
        val sizeText = if (update.sizeBytes > 0) {
            "，约 ${update.sizeBytes.formatBytes()}"
        } else {
            ""
        }
        PrismAlert(
            title = "发现新版本 ${update.versionName}",
            message = buildString {
                append("当前 $versionName，新版本 ${update.versionName}$sizeText。")
                append("\n\n下载与安装交给系统完成，下载后需要你手动确认安装。")
                val notes = update.notes.trim()
                if (notes.isNotEmpty()) {
                    append("\n\n")
                    append(notes.take(400))
                }
            },
            confirmText = "下载",
            dismissText = "以后",
            onDismiss = { pendingUpdate = null },
            onConfirm = {
                pendingUpdate = null
                AppUpdate.openDownload(context, update.apkUrl)
            },
        )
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

    if (showThreadsSheet) {
        BoxPickerSheet(
            title = "下载线程数",
            options = (1..16).map { it.toString() to "${it} 条连接" },
            selected = downloadThreads.toString(),
            onPick = { onDownloadThreads(it.toInt()) },
            onDismiss = { showThreadsSheet = false },
        )
    }

    if (showChunkSheet) {
        BoxPickerSheet(
            title = "分片大小",
            options = (1..64).map { it.toString() to "$it MiB" },
            selected = (downloadChunkBytes / 1024 / 1024).toString(),
            onPick = { onDownloadChunk(it.toLong() * 1024 * 1024) },
            onDismiss = { showChunkSheet = false },
        )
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

