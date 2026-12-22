package com.bacosta.d.box

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.bacosta.d.box.core.BoxFormat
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

/**
 * 密码管理：交互与条目模型参考 GTDaven/MyPassword（Apache-2.0）。
 *
 * 打开页面先调用系统锁屏验证（指纹 / 面容 / PIN / 图案 / 密码），验证通过后
 * 再用 Android Keystore 里的主密钥解密本地密码库；数据库字段用 AES-256-GCM
 * 加密，只保存在本机。备份格式改为通用的 CSV。
 */
@Composable
fun PasswordPage(onBack: () -> Unit) {
    var unlockedKey by remember { mutableStateOf<SecretKey?>(null) }
    // 保险库层的系统返回先回到解锁页，再退出工具。
    BackHandler(enabled = unlockedKey != null) { unlockedKey = null }
    val activeKey = unlockedKey
    if (activeKey == null) {
        PasswordLockScreen(
            onBack = onBack,
            onUnlocked = { unlockedKey = it },
        )
    } else {
        PasswordVaultScreen(
            key = activeKey,
            onBack = onBack,
            onLock = { unlockedKey = null },
            onReset = { unlockedKey = null },
        )
    }
}

@Composable
private fun PasswordLockScreen(
    onBack: () -> Unit,
    onUnlocked: (SecretKey) -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val activity = remember(context) { context.findFragmentActivity() }
    val latestOnUnlocked by rememberUpdatedState(onUnlocked)
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var authenticated by remember { mutableStateOf(false) }
    var useKeyguard by remember { mutableStateOf(false) }
    var fallbackPending by remember { mutableStateOf(false) }

    val keyguardLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            error = null
            authenticated = true
        } else {
            error = "已取消系统解锁"
        }
    }

    LaunchedEffect(authenticated) {
        if (!authenticated) return@LaunchedEffect
        authenticated = false
        busy = true
        val result = runCatching {
            withContext(Dispatchers.IO) { PasswordCrypto.ensureKey(context) }
        }
        busy = false
        result.onSuccess { key -> latestOnUnlocked(key) }
            .onFailure { error = "初始化密钥失败：${it.message ?: "未知错误"}" }
    }

    @Suppress("DEPRECATION")
    fun launchKeyguard() {
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (keyguard == null || !keyguard.isDeviceSecure) {
            error = "请先在系统设置里设置锁屏密码、图案或指纹"
            return
        }
        val intent = keyguard.createConfirmDeviceCredentialIntent(
            "解锁密码库",
            "验证系统锁屏以查看保存的密码",
        )
        if (intent == null) {
            error = "当前系统不支持锁屏验证"
        } else {
            error = null
            runCatching { keyguardLauncher.launch(intent) }
                .onFailure { error = "无法打开系统解锁：${it.message ?: "未知错误"}" }
        }
    }

    val canUseBiometric = remember(context) {
        BiometricManager.from(context).canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL,
        ) == BiometricManager.BIOMETRIC_SUCCESS
    }

    val prompt = remember(activity) {
        val host = activity
        if (host == null) {
            null
        } else {
            BiometricPrompt(
                host,
                ContextCompat.getMainExecutor(context),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        error = null
                        authenticated = true
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        val canceled = errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                            errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                            errorCode == BiometricPrompt.ERROR_CANCELED
                        error = if (canceled) "已取消系统解锁" else errString.toString()
                        if (!canceled) {
                            useKeyguard = true
                            fallbackPending = true
                        }
                    }

                    override fun onAuthenticationFailed() {
                        // 单次识别失败时系统对话框仍会留在屏幕上等待重试。
                    }
                },
            )
        }
    }

    val promptInfo = remember {
        BiometricPrompt.PromptInfo.Builder()
            .setTitle("解锁密码库")
            .setSubtitle("使用系统锁屏验证身份")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL,
            )
            .build()
    }

    LaunchedEffect(fallbackPending) {
        if (fallbackPending) {
            fallbackPending = false
            launchKeyguard()
        }
    }

    fun requestSystemUnlock() {
        if (busy) return
        error = null
        if (useKeyguard || !canUseBiometric || prompt == null) {
            launchKeyguard()
        } else {
            runCatching { prompt.authenticate(promptInfo) }
                .onFailure {
                    useKeyguard = true
                    launchKeyguard()
                }
        }
    }

    LaunchedEffect(Unit) {
        requestSystemUnlock()
    }

    PrismScaffold(
        title = "密码管理",
        subtitle = "系统解锁",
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
            Spacer(Modifier.height(28.dp))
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
                text = "验证系统锁屏",
                style = PrismType.Title3,
                color = colors.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "验证通过后打开密码库；数据由 Android Keystore 密钥加密，只保存在本机。",
                style = PrismType.Footnote,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 32.dp),
            )
            Spacer(Modifier.height(32.dp))
            PrismButton(
                text = if (busy) "解锁中…" else "系统解锁",
                enabled = !busy,
                onClick = { requestSystemUnlock() },
                modifier = Modifier
                    .padding(horizontal = 48.dp)
                    .fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            BoxInlineAction("改用锁屏密码验证") { launchKeyguard() }
            if (error != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = error.orEmpty(),
                    style = PrismType.Footnote,
                    color = colors.error,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp),
                )
            }
            Spacer(Modifier.height(28.dp))
            Text(
                text = "系统验证由 Android 提供，密码库内容不会上传。",
                style = PrismType.Caption1,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 32.dp),
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun Context.findFragmentActivity(): FragmentActivity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is FragmentActivity) return current
        current = current.baseContext
    }
    return null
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
                    val stamp = BoxFormat.timestamp()
                    val file = File(dir, "passwords-$stamp.csv")
                    val exported = store.exportCsv(key)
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
                    PasswordCrypto.deleteKey()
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
                        store.importCsv(key, text)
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
                        message = "点右上角 + 添加第一条，或从菜单导入 CSV 备份",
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
                        PrismListFooter("本地 AES-256-GCM 加密 · 密钥保存在 Android Keystore")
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
                PrismTonalButton(
                    text = "删除",
                    tint = colors.error,
                    contentColor = colors.onError,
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
                )
            },
            dismissButton = {
                PrismTonalButton(text = "取消", onClick = { deleteTarget = null })
            },
        )
    }

    if (exportConfirm) {
        AlertDialog(
            onDismissRequest = { exportConfirm = false },
            title = { Text("导出明文 CSV？") },
            text = {
                Text(
                    "CSV 是明文文件，拿到文件的人可以直接看到所有密码。\n\n" +
                        "保存到：${BoxPaths.sub(context, "password")}",
                )
            },
            confirmButton = {
                PrismTonalButton(
                    text = "仍然导出",
                    onClick = {
                        exportConfirm = false
                        doExport()
                    },
                )
            },
            dismissButton = {
                PrismTonalButton(text = "取消", onClick = { exportConfirm = false })
            },
        )
    }

    if (resetConfirm) {
        AlertDialog(
            onDismissRequest = { resetConfirm = false },
            title = { Text("重置密码库？") },
            text = {
                Text(
                    "将删除解锁密钥和全部 ${entries.size} 条密码，无法恢复。建议先导出备份。",
                )
            },
            confirmButton = {
                PrismTonalButton(
                    text = "清空全部",
                    tint = colors.error,
                    contentColor = colors.onError,
                    onClick = {
                        resetConfirm = false
                        resetVault()
                    },
                )
            },
            dismissButton = {
                PrismTonalButton(text = "取消", onClick = { resetConfirm = false })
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
            PrismSheetHeader(title = "密码库", subtitle = "$count 条记录 · 系统解锁保护")
            PrismListGroup {
                PrismListRow(
                    title = "导出 CSV",
                    subtitle = "导出到输出目录的 password/（明文，导出前会提醒）",
                    enabled = count > 0,
                    showDivider = true,
                    onClick = if (count > 0) onExport else null,
                )
                PrismListRow(
                    title = "导入 CSV",
                    subtitle = "支持本工具导出的文件及常见表头（标题 / 用户名 / 密码 / 备注）",
                    showDivider = true,
                    onClick = onImport,
                )
                PrismListRow(
                    title = "锁定",
                    subtitle = "清掉内存里的密钥，回到系统解锁",
                    showDivider = true,
                    onClick = onLock,
                )
                PrismListRow(
                    title = "重置密码库",
                    subtitle = "删除密钥和全部密码，不可恢复",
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
                subtitle = "使用 Android Keystore 密钥加密保存",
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

private val PASSWORD_DATE = ThreadLocal.withInitial { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()) }
private val PASSWORD_DATE_TIME = ThreadLocal.withInitial { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }

private fun formatDate(ms: Long): String = PASSWORD_DATE.get()!!.format(Date(ms))

private fun formatDateTime(ms: Long): String = PASSWORD_DATE_TIME.get()!!.format(Date(ms))
