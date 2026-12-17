package com.bacosta.d.box

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxPaths
import com.bacosta.d.box.password.PasswordCrypto
import com.bacosta.d.box.password.PasswordEntry
import com.bacosta.d.box.password.PasswordGenerator
import com.bacosta.d.box.password.PasswordStore
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSheetHeader
import io.github.prism.ui.PrismToggleRow
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.crypto.SecretKey
import kotlin.math.abs

/**
 * 密码管理：交互与数据格式参考 GTDaven/MyPassword（Apache-2.0）。
 *
 * 保留原版的九宫格图案解锁、密码条目（标题 / 用户名 / 密码 / 备注 / 置顶）
 * 与 .mp 导入导出；落盘改为图案派生密钥的 AES-256-GCM 加密，图案本身不存库。
 * 页面退出即丢弃内存中的密钥，下次进来重新画图案。
 */
@Composable
fun PasswordPage(onBack: () -> Unit) {
    val context = LocalContext.current
    var configured by remember { mutableStateOf(PasswordCrypto.isConfigured(context)) }
    var unlockedKey by remember { mutableStateOf<SecretKey?>(null) }
    val activeKey = unlockedKey
    if (activeKey == null) {
        key(configured) {
            PasswordLockScreen(
                configured = configured,
                onBack = onBack,
                onUnlocked = { key ->
                    configured = true
                    unlockedKey = key
                },
                onReset = {
                    configured = false
                    unlockedKey = null
                },
            )
        }
    } else {
        PasswordVaultScreen(
            key = activeKey,
            onBack = onBack,
            onLock = { unlockedKey = null },
            onReset = {
                unlockedKey = null
                configured = false
            },
        )
    }
}

@Composable
private fun PasswordLockScreen(
    configured: Boolean,
    onBack: () -> Unit,
    onUnlocked: (SecretKey) -> Unit,
    onReset: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var firstPattern by remember { mutableStateOf<String?>(null) }
    var resetToken by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }

    fun handlePattern(cells: List<Int>) {
        if (busy) return
        val code = PasswordCrypto.patternCode(cells)
        if (!configured) {
            val first = firstPattern
            if (first == null) {
                firstPattern = code
                failed = false
                message = "请再画一次相同的图案"
                resetToken++
            } else if (first == code) {
                busy = true
                message = null
                scope.launch {
                    val result = runCatching {
                        withContext(Dispatchers.IO) { PasswordCrypto.createAuth(context, cells) }
                    }
                    busy = false
                    result.onSuccess { key -> onUnlocked(key) }
                        .onFailure {
                            firstPattern = null
                            failed = true
                            message = "创建失败，请重试"
                            resetToken++
                        }
                }
            } else {
                firstPattern = null
                failed = true
                message = "两次图案不一致，请重新设置"
                resetToken++
            }
        } else {
            busy = true
            message = null
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching { PasswordCrypto.unlock(context, cells) }.getOrNull()
                }
                busy = false
                if (result != null) {
                    onUnlocked(result)
                } else {
                    failed = true
                    message = "图案不正确，请重试"
                    resetToken++
                }
            }
        }
    }

    val title = when {
        !configured && firstPattern == null -> "设置解锁图案"
        !configured -> "再画一次"
        else -> "绘制图案解锁"
    }
    val subtitle = if (configured) {
        "画对图案才能解密密码库"
    } else {
        "图案会派生 AES-256 密钥，用来加密库里的所有密码"
    }

    PrismScaffold(
        title = "密码管理",
        subtitle = "图案解锁",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(colors.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(30.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = title,
                style = PrismType.Title3,
                color = colors.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = PrismType.Footnote,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 32.dp),
            )
            Spacer(Modifier.height(16.dp))
            PatternLock(
                enabled = !busy,
                resetToken = resetToken,
                onPattern = ::handlePattern,
                onTooShort = {
                    failed = true
                    message = "至少连接 4 个点"
                    resetToken++
                },
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = when {
                    busy -> "验证中…"
                    message != null -> message.orEmpty()
                    else -> "至少连接 4 个点"
                },
                style = PrismType.Footnote,
                color = if (failed) colors.error else colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .heightIn(min = 24.dp)
                    .padding(horizontal = 24.dp),
            )
            Spacer(Modifier.height(8.dp))
            if (configured) {
                BoxInlineAction("忘记图案？重置密码库") { confirmReset = true }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "图案不会上传也无法找回；重置会清空图案和全部密码。",
                    style = PrismType.Caption1,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp),
                )
            } else {
                Text(
                    text = "密码只保存在本机，图案和密钥不会上传。忘记图案无法找回，只能清空密码库。",
                    style = PrismType.Caption1,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp),
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("重置密码库？") },
            text = { Text("将删除解锁图案和全部密码，且无法恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmReset = false
                        if (busy) return@TextButton
                        busy = true
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                runCatching {
                                    PasswordStore(context).use { it.wipe() }
                                    PasswordCrypto.resetAuth(context)
                                }
                            }
                            busy = false
                            onReset()
                        }
                    },
                ) { Text("清空全部", color = colors.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun PatternLock(
    enabled: Boolean,
    resetToken: Int,
    onPattern: (List<Int>) -> Unit,
    onTooShort: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPrismColors.current
    var selected by remember { mutableStateOf<List<Int>>(emptyList()) }
    var pointer by remember { mutableStateOf<Offset?>(null) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnPattern by rememberUpdatedState(onPattern)
    val currentOnTooShort by rememberUpdatedState(onTooShort)

    LaunchedEffect(resetToken) {
        selected = emptyList()
        pointer = null
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .onSizeChanged { size = it }
            .semantics { contentDescription = "九宫格解锁图案" }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (!currentEnabled) {
                        down.consume()
                        return@awaitEachGesture
                    }
                    selected = emptyList()
                    pointer = null
                    val firstHit = hitCell(down.position, size)
                    if (firstHit >= 0) {
                        selected = listOf(firstHit)
                        pointer = down.position
                    }
                    down.consume()
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        pointer = change.position
                        val hit = hitCell(change.position, size)
                        if (hit >= 0 && hit !in selected) {
                            val next = selected.toMutableList()
                            val last = next.lastOrNull()
                            if (last != null) {
                                val mid = middleCell(last, hit)
                                if (mid != null && mid !in next) next.add(mid)
                            }
                            if (hit !in next) next.add(hit)
                            selected = next
                        }
                        change.consume()
                    }
                    val result = selected
                    pointer = null
                    if (result.isNotEmpty()) {
                        if (result.size >= 4) currentOnPattern(result) else currentOnTooShort()
                    }
                }
            },
    ) {
        val width = this.size.width
        val step = width / 3f
        val dots = (0..8).map { index ->
            Offset((index % 3 + 0.5f) * step, (index / 3 + 0.5f) * step)
        }
        val stroke = 4.dp.toPx()
        for (i in 0 until selected.size - 1) {
            drawLine(
                color = colors.primary,
                start = dots[selected[i]],
                end = dots[selected[i + 1]],
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
        val last = selected.lastOrNull()
        val current = pointer
        if (last != null && current != null) {
            drawLine(
                color = colors.primary.copy(alpha = 0.55f),
                start = dots[last],
                end = current,
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
        for (index in 0..8) {
            if (index in selected) {
                drawCircle(
                    color = colors.primary.copy(alpha = 0.16f),
                    radius = width * 0.075f,
                    center = dots[index],
                )
                drawCircle(
                    color = colors.primary,
                    radius = width * 0.03f,
                    center = dots[index],
                )
            } else {
                drawCircle(
                    color = colors.onSurfaceVariant.copy(alpha = 0.35f),
                    radius = width * 0.03f,
                    center = dots[index],
                )
            }
        }
    }
}

private fun hitCell(position: Offset, size: IntSize): Int {
    if (size.width <= 0 || size.height <= 0) return -1
    val step = size.width / 3f
    val radius = size.width * 0.13f
    for (index in 0..8) {
        val cx = (index % 3 + 0.5f) * step
        val cy = (index / 3 + 0.5f) * step
        val dx = position.x - cx
        val dy = position.y - cy
        if (dx * dx + dy * dy <= radius * radius) return index
    }
    return -1
}

/** 滑过中间点时补上被跨过的点（和 Android 图案锁的习惯一致）。 */
private fun middleCell(from: Int, to: Int): Int? {
    val fr = from / 3
    val fc = from % 3
    val tr = to / 3
    val tc = to % 3
    val dr = fr - tr
    val dc = fc - tc
    if (dr % 2 != 0 || dc % 2 != 0) return null
    if (abs(dr) != 2 && abs(dc) != 2) return null
    return ((fr + tr) / 2) * 3 + ((fc + tc) / 2)
}

@Composable
private fun PasswordVaultScreen(
    key: SecretKey,
    onBack: () -> Unit,
    onLock: () -> Unit,
    onReset: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    val store = remember { PasswordStore(context) }
    DisposableEffect(store) { onDispose { store.close() } }

    var entries by remember { mutableStateOf<List<PasswordEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var editorEntry by remember { mutableStateOf<PasswordEntry?>(null) }
    var editorOpen by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var detailId by remember { mutableStateOf<Long?>(null) }
    var deleteTarget by remember { mutableStateOf<PasswordEntry?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var exportConfirm by remember { mutableStateOf(false) }
    var resetConfirm by remember { mutableStateOf(false) }

    fun reload() {
        scope.launch {
            loading = true
            val result = runCatching {
                withContext(Dispatchers.IO) { store.list(key) }
            }
            result.onSuccess {
                entries = it
                loadError = null
            }.onFailure {
                loadError = it.message ?: "读取失败"
            }
            loading = false
        }
    }

    fun doExport() {
        if (working) return
        working = true
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val dir = BoxPaths.ensureDir(BoxPaths.sub(context, "password"))
                        ?: error("无法创建输出目录")
                    val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                    val file = File(dir, "mypassword-$stamp.mp")
                    val exported = store.export(key)
                    file.writeText(exported.text, Charsets.UTF_8)
                    file to exported.count
                }
            }
            working = false
            result.onSuccess { (file, count) ->
                toast(context, "已导出 $count 条到 ${file.absolutePath}")
            }.onFailure { toast(context, "导出失败：${it.message ?: "未知错误"}") }
        }
    }

    fun resetVault() {
        if (working) return
        working = true
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    store.wipe()
                    PasswordCrypto.resetAuth(context)
                }
            }
            working = false
            result.onSuccess {
                toast(context, "密码库已清空")
                onReset()
            }.onFailure { toast(context, "重置失败：${it.message ?: "未知错误"}") }
        }
    }

    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            working = true
            scope.launch {
                val result = runCatching {
                    withContext(Dispatchers.IO) {
                        val text = context.contentResolver.openInputStream(uri)
                            ?.bufferedReader(Charsets.UTF_8)
                            ?.use { it.readText() }
                            ?: error("读不到所选文件")
                        store.importText(key, text)
                    }
                }
                working = false
                result.onSuccess { report ->
                    val parts = ArrayList<String>()
                    parts.add("已导入 ${report.imported} 条")
                    if (report.duplicates > 0) parts.add("跳过重复 ${report.duplicates} 条")
                    if (report.invalid > 0) parts.add("无法解析 ${report.invalid} 行")
                    toast(context, parts.joinToString("，"))
                    reload()
                }.onFailure { toast(context, "导入失败：${it.message ?: "格式不对"}") }
            }
        }
    }

    LaunchedEffect(Unit) { reload() }

    val sorted = remember(entries) {
        entries.sortedWith(
            compareByDescending<PasswordEntry> { it.isTop }.thenByDescending { it.createDate },
        )
    }
    val filtered = remember(sorted, query) {
        val keyword = query.trim()
        if (keyword.isEmpty()) {
            sorted
        } else {
            sorted.filter { entry ->
                entry.title.contains(keyword, ignoreCase = true) ||
                    entry.userName.contains(keyword, ignoreCase = true) ||
                    entry.note.contains(keyword, ignoreCase = true)
            }
        }
    }
    val detailEntry = detailId?.let { id -> entries.firstOrNull { it.id == id } }

    PrismScaffold(
        title = "密码管理",
        subtitle = when {
            loading -> "读取中…"
            else -> "${entries.size} 条 · 已解锁"
        },
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            PrismBarButton(onClick = { menuOpen = true }) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "更多",
                    tint = colors.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
            PrismBarButton(onClick = onLock) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = "锁定",
                    tint = colors.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
            PrismBarButton(onClick = {
                editorEntry = null
                editorOpen = true
            }) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "添加密码",
                    tint = colors.onSurface,
                    modifier = Modifier.size(24.dp),
                )
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding(),
                bottom = 40.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            item(key = "search") {
                PrismSearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "搜索标题、用户名或备注",
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 10.dp),
                )
            }
            when {
                loading -> item(key = "loading") { BoxLoadingHint("读取中…") }
                loadError != null -> item(key = "error") {
                    BoxErrorGroup(
                        message = loadError.orEmpty(),
                        hint = "重新打开工具再试",
                    )
                }
                entries.isEmpty() -> item(key = "empty") {
                    BoxEmptyState(
                        title = "还没有密码",
                        message = "点右上角 + 添加第一条，或从菜单导入 MyPassword 的 .mp 备份",
                        action = {
                            PrismButton(
                                text = "添加密码",
                                onClick = {
                                    editorEntry = null
                                    editorOpen = true
                                },
                            )
                        },
                    )
                }
                filtered.isEmpty() -> item(key = "no-match") {
                    BoxEmptyState(
                        title = "没有匹配项",
                        message = "换个关键词试试",
                    )
                }
                else -> {
                    item(key = "header") {
                        PrismSectionHeader(
                            title = if (query.isBlank()) "全部 · ${filtered.size}" else "结果 · ${filtered.size}",
                            first = true,
                        )
                    }
                    item(key = "list") {
                        PrismListGroup {
                            filtered.forEachIndexed { index, entry ->
                                PrismListRow(
                                    title = entry.title.ifBlank { "未命名" },
                                    subtitle = buildString {
                                        if (entry.userName.isNotBlank()) {
                                            append(entry.userName)
                                            append(" · ")
                                        }
                                        append(formatDate(entry.createDate))
                                    },
                                    leading = { BoxLeadingGlyph(Icons.Rounded.Lock) },
                                    trailing = if (entry.isTop) {
                                        {
                                            Icon(
                                                imageVector = Icons.Rounded.PushPin,
                                                contentDescription = "已置顶",
                                                tint = colors.primary,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    } else null,
                                    showDivider = index != filtered.lastIndex,
                                    onClick = { detailId = entry.id },
                                )
                            }
                        }
                    }
                    item(key = "footer") {
                        PrismListFooter("本地 AES-256-GCM 加密 · 密钥由图案派生，不上传")
                    }
                }
            }
        }
    }

    if (menuOpen) {
        PasswordMenuSheet(
            count = entries.size,
            onDismiss = { menuOpen = false },
            onExport = {
                menuOpen = false
                exportConfirm = true
            },
            onImport = {
                menuOpen = false
                importPicker.launch(arrayOf("*/*"))
            },
            onLock = {
                menuOpen = false
                onLock()
            },
            onReset = {
                menuOpen = false
                resetConfirm = true
            },
        )
    }

    if (editorOpen) {
        PasswordEditorSheet(
            entry = editorEntry,
            saving = saving,
            onDismiss = { if (!saving) editorOpen = false },
            onSave = { draft ->
                if (saving) return@PasswordEditorSheet
                val isNew = draft.id == 0L
                saving = true
                scope.launch {
                    val result = runCatching {
                        withContext(Dispatchers.IO) {
                            if (isNew) {
                                val id = store.insert(key, draft)
                                draft.copy(id = id)
                            } else {
                                store.update(key, draft)
                                draft
                            } to store.list(key)
                        }
                    }
                    saving = false
                    result.onSuccess { (_, list) ->
                        entries = list
                        editorOpen = false
                        toast(context, if (isNew) "已保存" else "已更新")
                    }.onFailure { toast(context, "保存失败：${it.message ?: "未知错误"}") }
                }
            },
        )
    }

    detailEntry?.let { entry ->
        PasswordDetailSheet(
            entry = entry,
            onDismiss = { detailId = null },
            onEdit = {
                detailId = null
                editorEntry = entry
                editorOpen = true
            },
            onDelete = { deleteTarget = entry },
            onTogglePin = {
                scope.launch {
                    val result = runCatching {
                        withContext(Dispatchers.IO) {
                            store.setTop(key, entry.id, !entry.isTop)
                            store.list(key)
                        }
                    }
                    result.onSuccess { entries = it }
                        .onFailure { toast(context, "操作失败：${it.message ?: "未知错误"}") }
                }
            },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除这条密码？") },
            text = { Text("「${target.title.ifBlank { "未命名" }}」删除后无法恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteTarget = null
                        scope.launch {
                            val result = runCatching {
                                withContext(Dispatchers.IO) {
                                    store.delete(target.id)
                                    store.list(key)
                                }
                            }
                            result.onSuccess {
                                entries = it
                                if (detailId == target.id) detailId = null
                                toast(context, "已删除")
                            }.onFailure { toast(context, "删除失败：${it.message ?: "未知错误"}") }
                        }
                    },
                ) { Text("删除", color = colors.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消") }
            },
        )
    }

    if (exportConfirm) {
        AlertDialog(
            onDismissRequest = { exportConfirm = false },
            title = { Text("导出明文备份？") },
            text = {
                Text(
                    "MyPassword 的 .mp 格式是每行一条的明文 JSON，拿到文件的人可以直接看到所有密码。\n\n" +
                        "保存到：${BoxPaths.sub(context, "password")}",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        exportConfirm = false
                        doExport()
                    },
                ) { Text("仍然导出") }
            },
            dismissButton = {
                TextButton(onClick = { exportConfirm = false }) { Text("取消") }
            },
        )
    }

    if (resetConfirm) {
        AlertDialog(
            onDismissRequest = { resetConfirm = false },
            title = { Text("重置密码库？") },
            text = {
                Text(
                    "将删除解锁图案和全部 ${entries.size} 条密码，无法恢复。建议先导出备份。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        resetConfirm = false
                        resetVault()
                    },
                ) { Text("清空全部", color = colors.error) }
            },
            dismissButton = {
                TextButton(onClick = { resetConfirm = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun PasswordMenuSheet(
    count: Int,
    onDismiss: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onLock: () -> Unit,
    onReset: () -> Unit,
) {
    PrismModalSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
        ) {
            PrismSheetHeader(title = "密码库", subtitle = "$count 条记录 · 本地加密存储")
            PrismListGroup {
                PrismListRow(
                    title = "导出备份 (.mp)",
                    subtitle = "按 MyPassword 格式导出到输出目录的 password/（明文）",
                    enabled = count > 0,
                    showDivider = true,
                    onClick = if (count > 0) onExport else null,
                )
                PrismListRow(
                    title = "导入备份 (.mp)",
                    subtitle = "支持 MyPassword 导出的、每行一条 JSON 的文件",
                    showDivider = true,
                    onClick = onImport,
                )
                PrismListRow(
                    title = "锁定",
                    subtitle = "清掉内存里的密钥，回到图案解锁",
                    showDivider = true,
                    onClick = onLock,
                )
                PrismListRow(
                    title = "重置密码库",
                    subtitle = "删除图案和全部密码，不可恢复",
                    onClick = onReset,
                )
            }
            Spacer(Modifier.height(12.dp))
            PrismButton(
                text = "关闭",
                onClick = onDismiss,
                modifier = Modifier
                    .padding(horizontal = 20.dp)
                    .fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun PasswordDetailSheet(
    entry: PasswordEntry,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onTogglePin: () -> Unit,
) {
    val colors = LocalPrismColors.current
    var reveal by remember(entry.id) { mutableStateOf(false) }

    PrismModalSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            PrismSheetHeader(
                title = entry.title.ifBlank { "未命名" },
                subtitle = entry.userName.ifBlank { "未填写用户名" },
            )
            PrismListGroup {
                PrismListRow(
                    title = "用户名",
                    subtitle = entry.userName.ifBlank { "未填写" },
                    showDivider = true,
                    trailing = if (entry.userName.isNotBlank()) {
                        { BoxCopyButton(entry.userName, "复制") }
                    } else null,
                )
                PrismListRow(
                    title = "密码",
                    subtitle = if (reveal) {
                        entry.password.ifBlank { "未填写" }
                    } else {
                        maskPassword(entry.password)
                    },
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (entry.password.isNotEmpty()) {
                                BoxInlineAction(if (reveal) "隐藏" else "显示") { reveal = !reveal }
                                BoxCopyButton(entry.password, "复制")
                            }
                        }
                    },
                )
            }
            if (entry.note.isNotBlank()) {
                PrismSectionHeader("备注")
                PrismCard(Modifier.padding(horizontal = 16.dp)) {
                    Text(
                        text = entry.note,
                        style = PrismType.Body,
                        color = colors.onSurface,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            PrismListGroup {
                PrismToggleRow(
                    title = "置顶",
                    subtitle = "固定在列表最上方",
                    checked = entry.isTop,
                    onCheckedChange = { onTogglePin() },
                )
            }
            PrismListFooter("创建于 ${formatDateTime(entry.createDate)} · 本地 AES-GCM 加密")
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PrismTonalButton(
                    text = "编辑",
                    onClick = onEdit,
                    modifier = Modifier.weight(1f),
                )
                PrismTonalButton(
                    text = "删除",
                    onClick = onDelete,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun PasswordEditorSheet(
    entry: PasswordEntry?,
    saving: Boolean,
    onDismiss: () -> Unit,
    onSave: (PasswordEntry) -> Unit,
) {
    val colors = LocalPrismColors.current
    var title by remember(entry?.id) { mutableStateOf(entry?.title.orEmpty()) }
    var userName by remember(entry?.id) { mutableStateOf(entry?.userName.orEmpty()) }
    var password by remember(entry?.id) { mutableStateOf(entry?.password.orEmpty()) }
    var note by remember(entry?.id) { mutableStateOf(entry?.note.orEmpty()) }
    var isTop by remember(entry?.id) { mutableStateOf(entry?.isTop ?: false) }
    var showPassword by remember(entry?.id) { mutableStateOf(false) }

    PrismModalSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            PrismSheetHeader(
                title = if (entry == null) "添加密码" else "编辑密码",
                subtitle = "用图案派生的密钥加密保存",
            )
            Column(Modifier.padding(horizontal = 20.dp)) {
                FieldLabel("标题（必填）")
                PwInput(
                    value = title,
                    placeholder = "例如：支付宝",
                    onChange = { title = it },
                )
                Spacer(Modifier.height(14.dp))
                FieldLabel("用户名 / 账号")
                PwInput(
                    value = userName,
                    placeholder = "选填",
                    onChange = { userName = it },
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "密码",
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 4.dp, bottom = 2.dp),
                    )
                    BoxInlineAction(if (showPassword) "隐藏" else "显示") {
                        showPassword = !showPassword
                    }
                    BoxInlineAction("随机生成") {
                        password = PasswordGenerator.generate()
                        showPassword = true
                    }
                }
                PwInput(
                    value = password,
                    placeholder = "选填，可点上方随机生成",
                    onChange = { password = it },
                    keyboardType = KeyboardType.Password,
                    visualTransformation = if (showPassword) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                )
                Spacer(Modifier.height(14.dp))
                FieldLabel("备注")
                PwInput(
                    value = note,
                    placeholder = "选填",
                    onChange = { note = it },
                    singleLine = false,
                    keyboardType = KeyboardType.Text,
                )
            }
            Spacer(Modifier.height(14.dp))
            PrismListGroup {
                PrismToggleRow(
                    title = "置顶",
                    subtitle = "固定在列表最上方",
                    checked = isTop,
                    onCheckedChange = { isTop = it },
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PrismTonalButton(
                    text = "取消",
                    enabled = !saving,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                PrismButton(
                    text = if (saving) "保存中…" else "保存",
                    enabled = !saving && title.isNotBlank(),
                    onClick = {
                        onSave(
                            PasswordEntry(
                                id = entry?.id ?: 0L,
                                createDate = entry?.createDate ?: System.currentTimeMillis(),
                                title = title.trim(),
                                userName = userName.trim(),
                                password = password,
                                note = note.trim(),
                                isTop = isTop,
                            ),
                        )
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun FieldLabel(text: String) {
    val colors = LocalPrismColors.current
    Text(
        text = text,
        style = PrismType.Footnote,
        color = colors.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
    )
}

@Composable
private fun PwInput(
    value: String,
    placeholder: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    val colors = LocalPrismColors.current
    Box(
        modifier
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
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            singleLine = singleLine,
            maxLines = if (singleLine) 1 else 5,
            visualTransformation = visualTransformation,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun maskPassword(password: String): String =
    if (password.isEmpty()) "未填写" else "•".repeat(password.length.coerceIn(6, 16))

private fun formatDate(ms: Long): String =
    SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(ms))

private fun formatDateTime(ms: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ms))
