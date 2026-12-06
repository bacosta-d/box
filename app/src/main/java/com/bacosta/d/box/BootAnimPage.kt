package com.bacosta.d.box

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismGlyphs
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismToggleRow
import io.github.prism.ui.PrismType
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.squircle
import io.github.prism.ui.PrismValueRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * 开机动画（bootanim-maker 的 Android 端移植），分成两页：
 *
 *  - 生成动画：视频 / GIF / 图片序列 → bootanimation.zip，只负责出文件并导出到
 *    设置里「输出路径」下的 bootanim 子目录（默认 /sdcard/Download/box/bootanim）。
 *  - 写入模块：随便挑一个本地 bootanimation.zip（包括上一页刚生成的），校验结构后包成
 *    Magisk / KernelSU 模块，可以直接写进 /data/adb/modules/<id>。
 */
@Composable
fun BootAnimPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    val prefs = remember { BoxPrefs(context) }
    val exportDir = remember { BootAnimMaker.exportDir(prefs.outputDir) }
    val metrics = context.resources.displayMetrics
    val nativeW = metrics.widthPixels.coerceIn(320, 4320)
    val nativeH = metrics.heightPixels.coerceIn(320, 4320)

    var page by remember { mutableIntStateOf(0) }

    // ---------------- 生成页
    var outW by remember { mutableIntStateOf(nativeW) }
    var outH by remember { mutableIntStateOf(nativeH) }
    var fps by remember { mutableIntStateOf(10) }
    var fit by remember { mutableStateOf(BootAnimMaker.Fit.COVER) }
    var scalePercent by remember { mutableIntStateOf(100) }
    var offsetX by remember { mutableIntStateOf(0) }
    var offsetY by remember { mutableIntStateOf(0) }
    var partType by remember { mutableStateOf("p") }
    var loopCount by remember { mutableIntStateOf(0) }
    var pause by remember { mutableIntStateOf(0) }
    var showProgress by remember { mutableStateOf(false) }
    var jpeg by remember { mutableStateOf(false) }
    var quality by remember { mutableIntStateOf(92) }

    var kind by remember { mutableStateOf(BootAnimMaker.Kind.VIDEO) }
    var uris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var probe by remember { mutableStateOf<BootAnimMaker.Probe?>(null) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var probeError by remember { mutableStateOf<String?>(null) }
    var probeLoading by remember { mutableStateOf(false) }

    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var stage by remember { mutableStateOf("") }
    var built by remember { mutableStateOf<BootAnimMaker.Built?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    // ---------------- 两页共享
    var lastBootPath by remember { mutableStateOf<String?>(null) }

    var modId by remember { mutableStateOf("box_bootanim") }
    var modName by remember { mutableStateOf("Box 开机动画") }
    var modVersion by remember { mutableStateOf("1.0") }
    var modVersionCode by remember { mutableIntStateOf(1) }
    var modAuthor by remember { mutableStateOf("") }
    var modDesc by remember { mutableStateOf("") }

    var mountKey by remember { mutableStateOf("product") }
    var detected by remember { mutableStateOf<Set<String>>(emptySet()) }

    // ---------------- 写入模块页
    var importedPath by remember { mutableStateOf<String?>(null) }
    var importedName by remember { mutableStateOf<String?>(null) }
    var importInfo by remember { mutableStateOf<BootAnimMaker.BootInfo?>(null) }
    var importing by remember { mutableStateOf(false) }
    var importError by remember { mutableStateOf<String?>(null) }

    var packing by remember { mutableStateOf(false) }
    var packed by remember { mutableStateOf<BootAnimMaker.Packed?>(null) }
    var packError by remember { mutableStateOf<String?>(null) }
    var installing by remember { mutableStateOf(false) }
    var installNote by remember { mutableStateOf<String?>(null) }

    var writeTarget by remember { mutableStateOf("module") }
    var themeTarget by remember { mutableStateOf<String?>(null) }

    var picker by remember { mutableStateOf<String?>(null) }

    val spec = BootAnimMaker.Spec(
        width = outW,
        height = outH,
        fps = fps,
        jpeg = jpeg,
        quality = quality,
        fit = fit,
        scalePercent = scalePercent,
        offsetX = offsetX,
        offsetY = offsetY,
        partType = partType,
        loopCount = loopCount,
        pause = pause,
        showProgress = showProgress,
    )
    val mount = BootAnimMaker.mounts.firstOrNull { it.key == mountKey } ?: BootAnimMaker.mounts[0]
    val estimated = probe?.let { BootAnimMaker.plannedFrames(it, spec, kind) } ?: 0
    val module = BootAnimMaker.Module(
        id = modId.trim(),
        name = modName.trim(),
        version = modVersion.trim(),
        versionCode = modVersionCode,
        author = modAuthor.trim(),
        description = modDesc.trim(),
    )

    fun selectMaterial(nextKind: BootAnimMaker.Kind, nextUris: List<Uri>) {
        kind = nextKind
        uris = nextUris
        probe = null
        probeError = null
        preview = null
        built = null
        error = null
        if (nextUris.isEmpty()) return
        nextUris.forEach { uri ->
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }
        scope.launch {
            probeLoading = true
            runCatching {
                withContext(Dispatchers.IO) {
                    BootAnimMaker.probe(context, BootAnimMaker.Source(nextKind, nextUris))
                }
            }.onSuccess { probe = it }
                .onFailure { probeError = it.message ?: it.toString() }
            probeLoading = false
        }
    }

    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) selectMaterial(BootAnimMaker.Kind.VIDEO, listOf(uri))
    }
    val gifPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) selectMaterial(BootAnimMaker.Kind.GIF, listOf(uri))
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { list ->
        if (list.isNotEmpty()) selectMaterial(BootAnimMaker.Kind.IMAGES, list)
    }
    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            importing = true
            importError = null
            importInfo = null
            packed = null
            packError = null
            installNote = null
            val outcome = runCatching {
                withContext(Dispatchers.IO) {
                    val label = BootAnimMaker.displayName(context, uri)
                    val dest = File(context.cacheDir, "imported-bootanimation.zip")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(dest).use { output -> input.copyTo(output, 1 shl 16) }
                    } ?: throw IOException("读不到这个文件：$label")
                    Triple(dest, BootAnimMaker.inspectBoot(dest), label)
                }
            }
            importing = false
            outcome.onSuccess { (file, info, label) ->
                importedPath = file.absolutePath
                importedName = label
                importInfo = info
            }.onFailure { importError = it.message ?: it.toString() }
        }
    }

    fun useLocalBoot(path: String, label: String) {
        scope.launch {
            importing = true
            importError = null
            importInfo = null
            packed = null
            packError = null
            installNote = null
            val outcome = runCatching {
                withContext(Dispatchers.IO) {
                    val file = File(path)
                    Triple(file, BootAnimMaker.inspectBoot(file), label)
                }
            }
            importing = false
            outcome.onSuccess { (file, info, name) ->
                importedPath = file.absolutePath
                importedName = name
                importInfo = info
            }.onFailure { importError = it.message ?: it.toString() }
        }
    }

    LaunchedEffect(Unit) {
        val keys = withContext(Dispatchers.IO) {
            runCatching { BootAnimMaker.detectMountKeys() }.getOrDefault(emptySet())
        }
        detected = keys
        if (keys.isNotEmpty() && !keys.contains(mountKey)) mountKey = keys.first()
    }

    // 首帧预览：素材或画面参数一变就重画一张成品首帧
    val previewKey = "${kind.name}|${uris.joinToString("|") { it.toString() }}|$outW|$outH|$fit|$scalePercent|$offsetX|$offsetY"
    LaunchedEffect(previewKey) {
        val list = uris
        if (list.isEmpty()) {
            preview = null
            return@LaunchedEffect
        }
        preview = runCatching {
            withContext(Dispatchers.IO) {
                BootAnimMaker.previewFrame(context, BootAnimMaker.Source(kind, list), spec)
            }
        }.getOrNull()
    }

    fun buildNow() {
        if (busy || uris.isEmpty()) return
        val source = BootAnimMaker.Source(kind, uris)
        val snapshot = spec
        scope.launch {
            busy = true
            error = null
            built = null
            progress = 0f
            stage = "准备中…"
            val outcome = runCatching {
                withContext(Dispatchers.IO) {
                    val result = BootAnimMaker.buildBoot(context, source, snapshot) { p, s ->
                        progress = p
                        stage = s
                    }
                    BootAnimMaker.publish(listOf(result.bootFile), exportDir)
                    result
                }
            }
            busy = false
            outcome.onSuccess {
                built = it
                progress = 1f
                stage = "完成"
                lastBootPath = exportDir + "/" + it.bootFile.name
            }.onFailure {
                error = it.message ?: it.toString()
                progress = 0f
                stage = ""
            }
        }
    }

    fun packNow() {
        val path = importedPath
        if (path == null || packing) return
        scope.launch {
            packing = true
            packError = null
            packed = null
            installNote = null
            val outcome = runCatching {
                withContext(Dispatchers.IO) {
                    val result = BootAnimMaker.packModule(context, File(path), module, mount)
                    BootAnimMaker.publish(listOf(result.moduleFile), exportDir)
                    result
                }
            }
            packing = false
            outcome.onSuccess { packed = it }.onFailure { packError = it.message ?: it.toString() }
        }
    }

    fun writeTheme() {
        val path = importedPath ?: return
        if (packing) return
        scope.launch {
            packing = true
            packError = null
            themeTarget = null
            val outcome = runCatching {
                withContext(Dispatchers.IO) { BootAnimMaker.installThemeAnimation(File(path)) }
            }
            packing = false
            outcome.onSuccess { themeTarget = it }.onFailure { packError = it.message ?: it.toString() }
        }
    }

    fun installNow() {
        val result = packed ?: return
        if (installing) return
        scope.launch {
            installing = true
            installNote = null
            val outcome = runCatching {
                withContext(Dispatchers.IO) {
                    BootAnimMaker.installModule(context, result.moduleFile, modId.trim())
                }
            }
            installing = false
            outcome.onSuccess { installNote = "已写入 $it，重启后生效" }
                .onFailure { installNote = it.message ?: it.toString() }
        }
    }

    PrismScaffold(
        title = "开机动画",
        subtitle = if (page == 0) "视频 / GIF / 图片序列 → bootanimation.zip" else "任意本地动画 → Magisk / KernelSU 模块",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding()),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 8.dp),
            ) {
                PrismSegmentedControl(
                    options = listOf("生成动画", "写入模块"),
                    selected = page,
                    onSelect = { page = it },
                    height = 38.dp,
                )
            }

            if (page == 0) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 108.dp),
                ) {
                    item {
                        PrismSectionHeader(title = "素材", first = true)
                        PrismListGroup {
                            PrismListRow(
                                title = "视频",
                                subtitle = if (kind == BootAnimMaker.Kind.VIDEO) probe?.label else null,
                                showDivider = true,
                                onClick = { videoPicker.launch(arrayOf("video/*")) },
                                trailing = if (kind == BootAnimMaker.Kind.VIDEO && uris.isNotEmpty()) {
                                    { Mark(colors.primary) }
                                } else {
                                    null
                                },
                            )
                            PrismListRow(
                                title = "GIF 动图",
                                subtitle = if (kind == BootAnimMaker.Kind.GIF) probe?.label else null,
                                showDivider = true,
                                onClick = { gifPicker.launch(arrayOf("image/gif")) },
                                trailing = if (kind == BootAnimMaker.Kind.GIF && uris.isNotEmpty()) {
                                    { Mark(colors.primary) }
                                } else {
                                    null
                                },
                            )
                            PrismListRow(
                                title = "图片序列",
                                subtitle = if (kind == BootAnimMaker.Kind.IMAGES) probe?.label else null,
                                onClick = { imagePicker.launch(arrayOf("image/*")) },
                                trailing = if (kind == BootAnimMaker.Kind.IMAGES && uris.isNotEmpty()) {
                                    { Mark(colors.primary) }
                                } else {
                                    null
                                },
                            )
                        }
                        if (probeLoading) PrismListFooter("正在读取…")
                        probeError?.let { PrismListFooter(it) }
                        probe?.let { info ->
                            Spacer(Modifier.height(12.dp))
                            PrismListGroup {
                                PrismListRow(
                                    title = "素材信息",
                                    subtitle = buildString {
                                        if (info.durationMs > 0) {
                                            append("时长 ").append("%.1f".format(info.durationMs / 1000.0)).append(" 秒 · ")
                                        }
                                        if (info.width > 0 && info.height > 0) {
                                            append("原始 ").append(info.width).append("×").append(info.height).append(" · ")
                                        }
                                        if (info.count > 0) append(info.count).append(" 张 · ")
                                        append("按 $fps fps 约 $estimated 帧")
                                    },
                                )
                            }
                        }
                        val bitmap = preview
                        if (bitmap != null) {
                            Spacer(Modifier.height(12.dp))
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 22.dp)
                                    .height(220.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color.Black),
                                contentAlignment = Alignment.Center,
                            ) {
                                Image(
                                    bitmap = bitmap.asImageBitmap(),
                                    contentDescription = "首帧预览",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }

                    item {
                        Spacer(Modifier.height(8.dp))
                        PrismSectionHeader("画面")
                        PrismListGroup {
                            PrismListRow(
                                title = "本机分辨率",
                                subtitle = "$nativeW × $nativeH",
                                showDivider = true,
                                trailing = {
                                    // 行内文字动作：不用整块按钮，保持行的克制。
                                    BoxInlineAction("用本机") {
                                        outW = nativeW
                                        outH = nativeH
                                    }
                                },
                            )
                            NumberRow(
                                title = "宽度",
                                value = outW,
                                range = 16..4320,
                                subtitle = "本机 $nativeW",
                                showDivider = true,
                            ) { outW = it }
                            NumberRow("高度", outH, 16..4320, 1, showDivider = true) { outH = it }
                            NumberRow(
                                title = "帧率",
                                value = fps,
                                range = 1..30,
                                step = 1,
                                suffix = " fps",
                                showDivider = true,
                            ) { fps = it }
                            PrismValueRow(
                                title = "画面适配",
                                value = fit.label,
                                onClick = { picker = "fit" },
                            )
                        }
                        if (fit == BootAnimMaker.Fit.NATIVE) {
                            Spacer(Modifier.height(12.dp))
                            PrismListGroup {
                                NumberRow(
                                    title = "缩放",
                                    value = scalePercent,
                                    range = 5..400,
                                    step = 5,
                                    suffix = " %",
                                    showDivider = true,
                                ) { scalePercent = it }
                                NumberRow(
                                    title = "水平偏移",
                                    value = offsetX,
                                    range = -4000..4000,
                                    step = 10,
                                    showDivider = true,
                                ) { offsetX = it }
                                NumberRow(
                                    title = "垂直偏移",
                                    value = offsetY,
                                    range = -4000..4000,
                                    step = 10,
                                ) { offsetY = it }
                            }
                        }
                    }

                    item {
                        Spacer(Modifier.height(8.dp))
                        PrismSectionHeader("播放行为")
                        PrismListGroup {
                            PrismValueRow(
                                title = "段类型",
                                value = if (partType == "p") "p · 开机完成即结束" else "c · 强制播完",
                                showDivider = true,
                                onClick = { picker = "part" },
                            )
                            NumberRow(
                                title = "播放遍数",
                                value = loopCount,
                                range = 0..9999,
                                step = 1,
                                showDivider = true,
                            ) { loopCount = it }
                            NumberRow(
                                title = "循环停顿",
                                value = pause,
                                range = 0..999,
                                step = 1,
                                showDivider = true,
                            ) { pause = it }
                            PrismToggleRow(
                                title = "系统进度显示",
                                checked = showProgress,
                                onCheckedChange = { showProgress = it },
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Box(Modifier.fillMaxWidth().padding(horizontal = 22.dp)) {
                            Text(
                                text = BootAnimMaker.desc(spec).replace("\r\n", "\n").trimEnd(),
                                style = PrismType.Footnote,
                                fontFamily = FontFamily.Monospace,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }

                    item {
                        Spacer(Modifier.height(8.dp))
                        PrismSectionHeader("输出")
                        PrismListGroup {
                            PrismValueRow(
                                title = "帧格式",
                                value = if (jpeg) "JPEG · 体积小" else "PNG · 兼容性好",
                                showDivider = jpeg,
                                onClick = { picker = "format" },
                            )
                            if (jpeg) {
                                NumberRow(
                                    title = "JPEG 质量",
                                    value = quality,
                                    range = 30..100,
                                    step = 2,
                                    suffix = " %",
                                ) { quality = it }
                            }
                        }
                        if (probe != null) PrismListFooter("预计 $estimated 帧")
                        Spacer(Modifier.height(14.dp))
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 22.dp),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            PrismButton(
                                text = if (busy) "生成中…" else "生成开机动画",
                                enabled = !busy && uris.isNotEmpty(),
                                onClick = { buildNow() },
                            )
                        }
                        if (busy) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 12.dp)) {
                                Meter(progress)
                                Spacer(Modifier.height(8.dp))
                                Text(text = stage, style = PrismType.Footnote, color = colors.onSurfaceVariant)
                            }
                        }
                        error?.let { message ->
                            Spacer(Modifier.height(12.dp))
                            PrismListGroup {
                                PrismListRow(title = "生成失败", subtitle = message)
                            }
                        }
                    }

                    val result = built
                    if (result != null) {
                        item {
                            Spacer(Modifier.height(8.dp))
                            PrismSectionHeader("产物")
                            PrismListGroup {
                                PrismListRow(
                                    title = "bootanimation.zip",
                                    subtitle = "${result.frames} 帧 · ${BootAnimMaker.humanSize(result.size)}",
                                    showDivider = true,
                                )
                                PrismListRow(title = "结构自检", subtitle = result.verify, showDivider = true)
                                PrismListRow(
                                    title = "已导出",
                                    subtitle = exportDir + "/bootanimation.zip",
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 22.dp),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                PrismTonalButton(
                                    text = "去写入模块",
                                    onClick = {
                                        page = 1
                                        lastBootPath?.let { useLocalBoot(it, "bootanimation.zip") }
                                    },
                                )
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 108.dp),
                ) {
                    item {
                        PrismSectionHeader(title = "动画文件", first = true)
                        PrismListGroup {
                            PrismListRow(
                                title = "选择本地文件",
                                subtitle = importedName,
                                showDivider = lastBootPath != null,
                                onClick = { zipPicker.launch(arrayOf("*/*")) },
                                trailing = if (importedPath != null) {
                                    { Mark(colors.primary) }
                                } else {
                                    null
                                },
                            )
                            val recent = lastBootPath
                            if (recent != null) {
                                PrismListRow(
                                    title = "使用上次生成的动画",
                                    subtitle = recent,
                                    onClick = { useLocalBoot(recent, "bootanimation.zip") },
                                )
                            }
                        }
                        if (importing) PrismListFooter("正在读取文件…")
                        importError?.let { PrismListFooter(it) }
                        importInfo?.let { info ->
                            Spacer(Modifier.height(12.dp))
                            PrismListGroup {
                                PrismListRow(
                                    title = "分辨率与帧率",
                                    subtitle = "${info.width} × ${info.height} · ${info.fps} fps",
                                    showDivider = true,
                                )
                                PrismListRow(title = "帧数", subtitle = "${info.frames} 帧", showDivider = true)
                                PrismListRow(
                                    title = "播放段",
                                    subtitle = info.playLine,
                                    showDivider = true,
                                )
                                PrismListRow(
                                    title = "存储方式",
                                    subtitle = if (info.allStored) {
                                        "全部 STORE，开机动画能直接读"
                                    } else {
                                        "含压缩条目，开机时可能读不出来"
                                    },
                                )
                            }
                            if (!info.allStored) {
                                PrismListFooter("帧被压缩过，开机可能读不出来。")
                            }
                        }
                    }

                    item {
                        Spacer(Modifier.height(8.dp))
                        PrismSectionHeader("写入位置")
                        PrismListGroup {
                            PrismValueRow(
                                title = "方式",
                                value = if (writeTarget == "theme") {
                                    "HyperOS 主题动画"
                                } else {
                                    "Magisk / KernelSU 模块"
                                },
                                onClick = { picker = "target" },
                            )
                        }
                    }

                    if (writeTarget == "theme") {
                        item {
                            Spacer(Modifier.height(8.dp))
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 22.dp),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                PrismButton(
                                    text = if (packing) "写入中…" else "写入主题动画",
                                    enabled = !packing && importedPath != null,
                                    onClick = { writeTheme() },
                                )
                            }
                            themeTarget?.let { PrismListFooter("已写入 $it，重启生效") }
                            packError?.let { message ->
                                Spacer(Modifier.height(12.dp))
                                PrismListGroup {
                                    PrismListRow(title = "写入失败", subtitle = message)
                                }
                            }
                        }
                    } else {
                    item {
                        Spacer(Modifier.height(8.dp))
                        PrismSectionHeader("模块")
                        PrismListGroup {
                            TextRow(
                                title = "模块 ID",
                                value = modId,
                                showDivider = true,
                            ) { modId = it }
                            TextRow("显示名称", modName, showDivider = true) { modName = it }
                            TextRow("版本", modVersion, showDivider = true) { modVersion = it }
                            NumberRow("versionCode", modVersionCode, 1..2147483647, 1, showDivider = true) {
                                modVersionCode = it
                            }
                            TextRow("作者", modAuthor, showDivider = true) { modAuthor = it }
                            TextRow(title = "描述", value = modDesc) { modDesc = it }
                            PrismValueRow(
                                title = "挂载路径",
                                value = mount.label,
                                subtitle = mount.realPath,
                                onClick = { picker = "mount" },
                            )
                        }
                        if (detected.isNotEmpty()) {
                            PrismListFooter(
                                "本机存在：${BootAnimMaker.mounts.filter { detected.contains(it.key) }.joinToString("、") { it.realPath }}",
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 22.dp),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            PrismButton(
                                text = if (packing) "打包中…" else "打包成模块 zip",
                                enabled = !packing && importedPath != null,
                                onClick = { packNow() },
                            )
                        }
                        packError?.let { message ->
                            Spacer(Modifier.height(12.dp))
                            PrismListGroup {
                                PrismListRow(title = "打包失败", subtitle = message)
                            }
                        }
                    }

                    val result = packed
                    if (result != null) {
                        item {
                            Spacer(Modifier.height(8.dp))
                            PrismSectionHeader("模块产物")
                            PrismListGroup {
                                PrismListRow(
                                    title = result.moduleFile.name,
                                    subtitle = BootAnimMaker.humanSize(result.size),
                                    showDivider = true,
                                )
                                PrismListRow(title = "模块自检", subtitle = result.verify, showDivider = true)
                                PrismListRow(title = "覆盖路径", subtitle = result.mount.dir, showDivider = true)
                                PrismListRow(title = "已导出", subtitle = exportDir + "/" + result.moduleFile.name)
                            }
                            Spacer(Modifier.height(12.dp))
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 22.dp),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                PrismTonalButton(
                                    text = if (installing) "安装中…" else "写入 Magisk / KernelSU 模块",
                                    enabled = !installing,
                                    onClick = { installNow() },
                                )
                            }
                            installNote?.let { PrismListFooter(it) }
                        }
                    }
                    }

                    item {
                        Spacer(Modifier.height(40.dp))
                    }
                }
            }
        }

        when (picker) {
            "fit" -> BootPickerSheet(
                title = "画面适配",
                options = BootAnimMaker.Fit.values().map { it.name to it.label },
                selected = fit.name,
                onPick = { fit = BootAnimMaker.Fit.valueOf(it) },
                onDismiss = { picker = null },
            )
            "part" -> BootPickerSheet(
                title = "段类型",
                options = listOf(
                    "p" to "p · 收到启动完成信号就结束",
                    "c" to "c · 忽略信号，强制播完",
                ),
                selected = partType,
                onPick = { partType = it },
                onDismiss = { picker = null },
            )
            "format" -> BootPickerSheet(
                title = "帧格式",
                options = listOf(
                    "png" to "PNG · 兼容性好，体积大",
                    "jpeg" to "JPEG · 体积小，兼容性略差",
                ),
                selected = if (jpeg) "jpeg" else "png",
                onPick = { jpeg = it == "jpeg" },
                onDismiss = { picker = null },
            )
            "target" -> BootPickerSheet(
                title = "写入位置",
                options = listOf(
                    "module" to "Magisk / KernelSU 模块",
                    "theme" to "HyperOS 主题动画",
                ),
                selected = writeTarget,
                onPick = { writeTarget = it },
                onDismiss = { picker = null },
            )
            "mount" -> BootPickerSheet(
                title = "挂载路径",
                options = BootAnimMaker.mounts.map { option ->
                    option.key to option.label + if (detected.contains(option.key)) " · 本机存在" else ""
                },
                selected = mountKey,
                onPick = { mountKey = it },
                onDismiss = { picker = null },
            )
        }
    }
}

@Composable
private fun Mark(color: Color) {
    Icon(
        imageVector = Icons.Rounded.Check,
        contentDescription = null,
        tint = color,
        modifier = Modifier.size(18.dp),
    )
}

@Composable
private fun StepButton(label: String, onClick: () -> Unit) {
    val colors = LocalPrismColors.current
    PrismPressSurface(
        shape = CircleShape,
        modifier = Modifier.size(32.dp),
        fill = colors.onSurface.copy(alpha = 0.08f),
        delay = false,
        pressScale = 0.9f,
        onClick = onClick,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(text = label, style = PrismType.SubheadlineEmphasized, color = colors.primary)
        }
    }
}

/** 数值行：点数字直接输入，两侧加减步进。 */
@Composable
private fun NumberRow(
    title: String,
    value: Int,
    range: IntRange,
    step: Int = 1,
    subtitle: String? = null,
    suffix: String = "",
    showDivider: Boolean = false,
    onChange: (Int) -> Unit,
) {
    val colors = LocalPrismColors.current
    var editing by remember { mutableStateOf(false) }
    PrismListRow(
        title = title,
        subtitle = subtitle,
        showDivider = showDivider,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StepButton("−") { onChange((value - step).coerceIn(range.first, range.last)) }
                PrismPressSurface(
                    shape = squircle(PrismCorners.sm),
                    modifier = Modifier.padding(horizontal = 2.dp),
                    delay = false,
                    onClick = { editing = true },
                ) {
                    Text(
                        text = "$value$suffix",
                        style = PrismType.BodyEmphasized,
                        color = colors.onSurface,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                StepButton("+") { onChange((value + step).coerceIn(range.first, range.last)) }
            }
        },
    )
    if (editing) {
        NumberSheet(
            title = title,
            value = value,
            range = range,
            suffix = suffix,
            onDismiss = { editing = false },
        ) { next ->
            onChange(next)
            editing = false
        }
    }
}

/** 文本行：点开一个输入面板。 */
@Composable
private fun TextRow(
    title: String,
    value: String,
    subtitle: String? = null,
    showDivider: Boolean = false,
    onChange: (String) -> Unit,
) {
    val colors = LocalPrismColors.current
    var editing by remember { mutableStateOf(false) }
    PrismListRow(
        title = title,
        subtitle = subtitle,
        showDivider = showDivider,
        onClick = { editing = true },
        trailing = {
            Text(
                text = value.ifBlank { "未填" },
                style = PrismType.Body,
                color = if (value.isBlank()) colors.onSurfaceVariant.copy(alpha = 0.6f) else colors.onSurfaceVariant,
                maxLines = 1,
            )
        },
    )
    if (editing) {
        TextSheet(title = title, value = value, onDismiss = { editing = false }) { next ->
            onChange(next)
            editing = false
        }
    }
}

@Composable
private fun NumberSheet(
    title: String,
    value: Int,
    range: IntRange,
    suffix: String,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    var text by remember { mutableStateOf(value.toString()) }
    val colors = LocalPrismColors.current
    val parsed = text.trim().toIntOrNull()
    val valid = parsed != null && parsed in range
    PrismModalSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp)) {
            Text(text = title, style = PrismType.PageTitle, color = colors.onSurface)
            Text(
                text = "范围 ${range.first} – ${range.last}$suffix",
                style = PrismType.Footnote,
                color = colors.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            InputBox(
                value = text,
                placeholder = value.toString(),
                keyboard = KeyboardType.Number,
                onChange = { text = it.filter { c -> c.isDigit() || c == '-' } },
            )
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrismTonalButton(text = "取消", onClick = onDismiss)
                PrismButton(
                    text = "确定",
                    enabled = valid,
                    onClick = { if (valid) parsed?.let(onConfirm) },
                )
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun TextSheet(
    title: String,
    value: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(value) }
    val colors = LocalPrismColors.current
    PrismModalSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp)) {
            Text(text = title, style = PrismType.PageTitle, color = colors.onSurface)
            Spacer(Modifier.height(12.dp))
            InputBox(
                value = text,
                placeholder = "留空表示使用默认值",
                singleLine = false,
                onChange = { text = it },
            )
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrismTonalButton(text = "取消", onClick = onDismiss)
                PrismButton(text = "确定", onClick = { onConfirm(text.trim()) })
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun InputBox(
    value: String,
    placeholder: String,
    keyboard: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    onChange: (String) -> Unit,
) {
    val colors = LocalPrismColors.current
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.onSurface.copy(alpha = 0.06f))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        if (value.isEmpty()) {
            Text(
                text = placeholder,
                style = PrismType.Body,
                color = colors.onSurfaceVariant.copy(alpha = 0.55f),
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onChange,
            textStyle = PrismType.Body.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(keyboardType = keyboard),
            singleLine = singleLine,
            maxLines = if (singleLine) 1 else 4,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 底部弹出的单选列表。 */
@Composable
private fun BootPickerSheet(
    title: String,
    options: List<Pair<String, String>>,
    selected: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalPrismColors.current
    PrismModalSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        Column(Modifier.fillMaxWidth()) {
            Text(
                text = title,
                style = PrismType.PageTitle,
                color = colors.onSurface,
                modifier = Modifier.padding(start = 22.dp, top = 4.dp, bottom = 12.dp),
            )
            PrismListGroup {
                options.forEachIndexed { index, (value, label) ->
                    PrismListRow(
                        title = label,
                        showDivider = index != options.lastIndex,
                        onClick = {
                            onPick(value)
                            onDismiss()
                        },
                        trailing = if (value == selected) {
                            { Mark(colors.primary) }
                        } else {
                            null
                        },
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
