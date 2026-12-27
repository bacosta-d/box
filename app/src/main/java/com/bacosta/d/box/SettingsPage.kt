package com.bacosta.d.box

import ui.feice.mochi.icons.MochiLucideIcon

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Color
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import ui.feice.mochi.basic.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import com.bacosta.d.box.core.BoxFormat
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.ListInset
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismPalettes
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSeeds
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismSwitch
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import io.github.prism.ui.PrismSheetHeader
import io.github.prism.ui.PrismToggleRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val paletteNames = listOf("蓝", "洋红", "玫红", "红", "橙", "黄", "绿", "灰")

/** 与 PrismColorStyle 的顺序一一对应。 */
private val styleNames = listOf("鲜明", "淡彩", "柔和", "单色")

@Composable
fun SettingsPage(
    listState: LazyListState = rememberLazyListState(),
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
    onOpenSources: () -> Unit,
    onOpenDownloadCenter: (AppUpdate.Result.Available) -> Unit,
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
    var showThemeSheet by remember { mutableStateOf(false) }
    var versionName by remember { mutableStateOf("1.0") }
    var showOutputSheet by remember { mutableStateOf(false) }
    var outputInput by remember { mutableStateOf(outputDir) }
    var checking by remember { mutableStateOf(false) }
    var updateNotice by remember { mutableStateOf<Pair<String, String>?>(null) }
    var pendingUpdate by remember { mutableStateOf<AppUpdate.Result.Available?>(null) }
    var cacheBytes by remember { mutableStateOf(0L) }
    var confirmClearCache by remember { mutableStateOf(false) }
    var exportingDiagnostics by remember { mutableStateOf(false) }
    var backupMessage by remember { mutableStateOf<String?>(null) }
    val backupExporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(BoxPrefs(context).exportBackup().toByteArray(Charsets.UTF_8))
                    } ?: error("无法写入文件")
                }
            }.onSuccess { toast(context, "设置备份已导出") }
                .onFailure { toast(context, "导出失败：${it.message ?: "未知错误"}") }
        }
    }
    val backupImporter = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)
                        ?.use { it.readText() } ?: error("无法读取文件")
                    BoxPrefs(context).importBackup(raw)
                }
            }.onSuccess { count ->
                if (count < 0) {
                    backupMessage = "备份文件格式不支持或版本不兼容"
                } else {
                    backupMessage = "已恢复 $count 项设置，重启应用后全部生效"
                }
            }.onFailure { toast(context, "导入失败：${it.message ?: "未知错误"}") }
        }
    }

    LaunchedEffect(Unit) {
        versionName = withContext(Dispatchers.IO) {
            runCatching {
                context.packageManager.getPackageInfo(context.packageName, 0).versionName
            }.getOrNull() ?: "1.0"
        }
    }

    LaunchedEffect(Unit) {
        cacheBytes = withContext(Dispatchers.IO) { BoxCacheManager.totalBytes(context) }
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
            state = listState,
            contentPadding = withDockBottom(padding),
        ) {
            item {
                PrismSectionHeader("外观", first = true)
                PrismListGroup {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BoxLeadingGlyph("sun-moon")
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
                        leading = { BoxLeadingGlyph("palette") },
                        showDivider = true,
                        onClick = { showThemeSheet = true },
                        trailing = {
                            Box(
                                Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (customSeed != 0) Color(customSeed)
                                        else PrismPalettes.all[paletteIndex].seed,
                                    ),
                            )
                        },
                    )
                    PrismToggleRow(
                        title = "纯黑背景",
                        leading = { BoxLeadingGlyph("moon") },
                        checked = pureBlack,
                        onCheckedChange = onPureBlack,
                        showDivider = true,
                    )
                    PrismToggleRow(
                        title = "玻璃 Dock",
                        leading = { BoxLeadingGlyph("layers") },
                        checked = glassDock,
                        onCheckedChange = onGlassDock,
                        showDivider = true,
                    )
                }
            }

            item {
                PrismSectionHeader("存储")
                PrismListGroup {
                    PrismListRow(
                        title = "输出路径",
                        leading = { BoxLeadingGlyph("folder") },
                        showDivider = true,
                        onClick = {
                            outputInput = outputDir
                            showOutputSheet = true
                        },
                    )
                    PrismListRow(
                        title = "恢复默认",
                        leading = { BoxLeadingGlyph("rotate-ccw-clock") },
                        onClick = { onOutputDir(BoxPrefs.DEFAULT_OUTPUT_DIR) },
                    )
                    PrismListRow(
                        title = "清理应用缓存",
                        subtitle = if (cacheBytes > 0L) BoxFormat.bytes(cacheBytes) else "暂无缓存",
                        leading = { BoxLeadingGlyph("trash-2") },
                        showDivider = true,
                        onClick = { confirmClearCache = true },
                    )
                    PrismListRow(
                        title = "导出设置备份",
                        subtitle = "只含外观、工具收藏与下载器设置",
                        leading = { BoxLeadingGlyph("download") },
                        showDivider = true,
                        onClick = { backupExporter.launch("box-settings-backup.json") },
                    )
                    PrismListRow(
                        title = "导入设置备份",
                        subtitle = "校验 schema 后只恢复允许的非敏感设置",
                        leading = { BoxLeadingGlyph("upload") },
                        onClick = { backupImporter.launch(arrayOf("application/json", "text/plain")) },
                    )
                }
            }

            item {
                PrismSectionHeader("下载器")
                PrismListGroup {
                    BoxDropdownRow(
                        title = "下载线程数",
                        subtitle = "每任务并发连接，8–128（步进 8）",
                        leading = { BoxLeadingGlyph("split") },
                        showDivider = true,
                        value = "$downloadThreads",
                        options = (8..128 step 8).map { it.toString() to "${it} 条连接" },
                        selected = downloadThreads.toString(),
                        onPick = { onDownloadThreads(it.toInt()) },
                    )
                    BoxDropdownRow(
                        title = "分片大小",
                        subtitle = "每个分片多大，支持 Range 才生效",
                        leading = { BoxLeadingGlyph("square-check-big") },
                        value = "${downloadChunkBytes / 1024 / 1024} MiB",
                        options = (1..64).map { it.toString() to "$it MiB" },
                        selected = (downloadChunkBytes / 1024 / 1024).toString(),
                        onPick = { onDownloadChunk(it.toLong() * 1024 * 1024) },
                    )
                }
            }

            item {
                PrismSectionHeader("关于")
                PrismListGroup {
                    PrismListRow(
                        title = "自用工具箱",
                        leading = { BoxLeadingGlyph("wrench") },
                        showDivider = true,
                    )
                    PrismListRow(
                        title = if (checking) "检查更新…" else "检查更新",
                        leading = { BoxLeadingGlyph("download") },
                        subtitle = "当前版本 $versionName",
                        showDivider = true,
                        enabled = !checking,
                        onClick = { checkUpdate() },
                    )
                    PrismListRow(
                        title = "官方主页",
                        leading = { BoxLeadingGlyph("globe") },
                        showDivider = true,
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse("https://bacosta-d.github.io/box/"),
                                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        },
                    )
                    PrismListRow(
                        title = "开源许可",
                        leading = { BoxLeadingGlyph("newspaper") },
                        onClick = onOpenSources,
                    )
                    PrismListRow(
                        title = if (exportingDiagnostics) "生成诊断包…" else "导出脱敏诊断包",
                        subtitle = "版本、设备、Root、下载与崩溃状态；不含登录与数据源配置",
                        leading = { BoxLeadingGlyph("file-text") },
                        enabled = !exportingDiagnostics,
                        onClick = {
                            if (exportingDiagnostics) return@PrismListRow
                            exportingDiagnostics = true
                            scope.launch {
                                runCatching {
                                    val file = Diagnostics.create(context)
                                    Diagnostics.share(context, file)
                                }.onFailure { toast(context, "诊断包生成失败：${it.message ?: "未知错误"}") }
                                exportingDiagnostics = false
                            }
                        },
                    )
                }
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
        UpdateSheet(
            update = update,
            current = versionName,
            onLater = { pendingUpdate = null },
            onDownload = {
                onOpenDownloadCenter(update)
                pendingUpdate = null
            },
            onDismiss = { pendingUpdate = null },
        )
    }

    if (confirmClearCache) {
        PrismAlert(
            title = "清理应用缓存？",
            message = "将删除约 ${BoxFormat.bytes(cacheBytes)} 的应用缓存。笔记、密码、登录状态、数据源配置和下载续传不会删除。",
            confirmText = "清理",
            destructive = true,
            onConfirm = {
                confirmClearCache = false
                scope.launch {
                    val before = withContext(Dispatchers.IO) { BoxCacheManager.clear(context) }
                    cacheBytes = withContext(Dispatchers.IO) { BoxCacheManager.totalBytes(context) }
                    toast(context, "已清理 ${BoxFormat.bytes(before)} 缓存")
                }
            },
            onDismiss = { confirmClearCache = false },
        )
    }

    backupMessage?.let { message ->
        PrismAlert(
            title = "设置备份",
            message = message,
            confirmText = "好",
            dismissText = null,
            onConfirm = { backupMessage = null },
            onDismiss = { backupMessage = null },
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


    if (showThemeSheet) {
        PrismModalSheet(
            onDismissRequest = { showThemeSheet = false },
            skipPartiallyExpanded = true,
        ) {
            Column(Modifier.fillMaxWidth()) {
                PrismSheetHeader(title = "主题色")
                PrismSectionHeader("预设", first = true)
                SwatchGrid(
                    colors = PrismPalettes.all.map { it.seed },
                    selected = if (customSeed == 0) {
                        PrismPalettes.all[paletteIndex.coerceIn(0, PrismPalettes.all.lastIndex)].seed
                    } else {
                        null
                    },
                    onPick = { colour ->
                        val index = PrismPalettes.all.indexOfFirst {
                            it.seed.toArgb() == colour.toArgb()
                        }
                        if (index >= 0) {
                            onPalette(index)
                            onCustomSeed(0)
                        }
                        showThemeSheet = false
                    },
                )
                PrismSectionHeader("自定义")
                SwatchGrid(
                    colors = remember { PrismSeeds.swatches() },
                    selected = customSeed.takeIf { it != 0 }?.let { Color(it) },
                    onPick = { colour ->
                        onCustomSeed(colour.toArgb())
                        showThemeSheet = false
                    },
                )
                PrismSectionHeader("色彩样式")
                PrismListGroup {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        PrismSegmentedControl(
                            options = styleNames,
                            selected = colorStyle.coerceIn(0, styleNames.lastIndex),
                            onSelect = { onColorStyle(it) },
                            height = 38.dp,
                        )
                    }
                }
                Spacer(Modifier.height(28.dp))
            }
        }
    }
}

/**
 * 主题色色板网格：一行 [columns] 枚，圆点直径按可用宽度均分，铺满整行。
 *
 * 固定 40dp 的写法在 8 枚色板时只占半屏、右侧留一大块空白；这里改成按宽度算格宽，
 * 左右内缩取列表内缩（16dp，与分组标题、下面的色彩样式卡对齐）。
 */
@Composable
private fun SwatchGrid(
    colors: List<Color>,
    selected: Color?,
    columns: Int = 8,
    gap: Dp = 8.dp,
    onPick: (Color) -> Unit,
) {
    val chosen = selected?.toArgb()
    val inset = ListInset.leading()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cell = (maxWidth - inset * 2 - gap * (columns - 1)) / columns
        Column(
            Modifier.fillMaxWidth().padding(horizontal = inset),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            colors.chunked(columns).forEach { row ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                ) {
                    row.forEach { colour ->
                        val isSelected = chosen != null && chosen == colour.toArgb()
                        PrismPressSurface(
                            shape = CircleShape,
                            modifier = Modifier.size(cell),
                            fill = colour,
                            delay = false,
                            pressScale = 0.9f,
                            onClick = { onPick(colour) },
                        ) {
                            if (isSelected) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    MochiLucideIcon(
                                        name = "check",
                                        size = 22.dp,
                                        contentDescription = null,
                                        // 白 / 淡色色板上白勾看不见，按亮度换深色
                                        tint = if (colour.luminance() > 0.6f) Color.Black else Color.White,
                                        modifier = Modifier.size(cell * 0.5f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
