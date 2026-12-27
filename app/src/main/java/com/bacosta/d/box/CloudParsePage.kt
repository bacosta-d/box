package com.bacosta.d.box

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import ui.feice.mochi.basic.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxFormat
import com.bacosta.d.box.parse.CloudPlatform
import com.bacosta.d.box.parse.ParseException
import com.bacosta.d.box.parse.ParsedShare
import com.bacosta.d.box.parse.ShareFile
import com.bacosta.d.box.parse.cloud.CloudResolver
import com.bacosta.d.box.parse.login.LoginEntry
import com.bacosta.d.box.parse.login.LoginRegistry
import com.bacosta.d.box.parse.userMessage
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismType
import kotlinx.coroutines.launch

/**
 * 云盘解析：两个标签页 —— **解析** 与 **登录**。
 *
 * 底层是 `:parse` 模块里的 YunX 移植版（夸克 / UC / 蓝奏云 / 蓝奏优享）。
 */
@Composable
fun CloudParsePage(onBack: () -> Unit, onOpenDownloads: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    val prefs = remember { BoxPrefs(context) }

    var tab by remember { mutableIntStateOf(0) }

    var input by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var share by remember { mutableStateOf<ParsedShare?>(null) }
    var title by remember { mutableStateOf("") }
    var files by remember { mutableStateOf<List<ShareFile>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    // 正在处理的文件 id（取链或下载中）
    var busy by remember { mutableStateOf<String?>(null) }
    var progressText by remember { mutableStateOf("") }
    // 正在登录的平台（null = 不显示登录页）
    var loginEntry by remember { mutableStateOf<LoginEntry?>(null) }
    // 当前所在目录：栈顶是当前目录，栈底是分享根目录（根目录用 null 表示）
    var dirStack by remember { mutableStateOf<List<ShareFile?>>(listOf(null)) }

    fun run() {
        val text = input.trim()
        if (text.isEmpty()) {
            toast(context, "先粘贴分享链接")
            return
        }
        // 把已保存的账号登录态交给解析层：登录后取链不受游客态的大小上限
        listOf(
            CloudPlatform.QUARK,
            CloudPlatform.UC,
            CloudPlatform.PAN115,
            CloudPlatform.C139,
            CloudPlatform.BAIDU,
        ).forEach { platform ->
            CloudResolver.setAccountCookie(platform, prefs.parseCookie(platform.name))
        }
        CloudResolver.setPan123Token(prefs.parseCookie(CloudPlatform.PAN123.name))
        CloudResolver.setPan123DeviceId(prefs.pan123DeviceId)
        CloudResolver.setXunleiAccount(
            prefs.parseCookie(CloudPlatform.XUNLEI.name),
            prefs.xunleiDeviceId,
        )
        val parsed = CloudResolver.detect(text)
        if (parsed == null) {
            error = "没识别出网盘链接，支持夸克、UC、蓝奏云、蓝奏优享"
            files = emptyList()
            return
        }
        scope.launch {
            loading = true
            error = null
            files = emptyList()
            share = null
            dirStack = listOf(null)
            val result = runCatching { CloudResolver.resolve(parsed) }
            .onSuccess {
                share = parsed
                title = it.title
                files = it.files
                if (it.needsPassword) {
                    error = "这个分享需要提取码，把提取码填在链接后面再解析一次"
                } else if (it.files.isEmpty()) {
                    error = "分享里没有可下载的文件"
                }
            }
            .onFailure { error = it.parseMessage() }
            loading = false
        }
    }

    /**
     * 进入子目录。
     *
     * ★ 分享里绝大多数是文件夹（夸克尤其如此），只列顶层的话用户根本点不到文件。
     */
    fun openFolder(dir: ShareFile) {
        val current = share ?: return
        scope.launch {
            loading = true
            error = null
            runCatching { CloudResolver.listDir(current, dir) }
            .onSuccess {
                dirStack = dirStack + dir
                files = it
                if (it.isEmpty()) error = "这个文件夹是空的"
            }
            .onFailure { error = it.parseMessage() }
            loading = false
        }
    }

    /** 回到上一级。 */
    fun goUp() {
        if (dirStack.size <= 1) return
        val current = share ?: return
        val stack = dirStack.dropLast(1)
        val parent = stack.last()
        scope.launch {
            loading = true
            error = null
            runCatching {
                if (parent == null) {
                    CloudResolver.resolve(current)
                } else {
                    com.bacosta.d.box.parse.cloud.CloudResult(
                        platform = current.platform,
                        title = title,
                        files = CloudResolver.listDir(current, parent),
                    )
                }
            }
            .onSuccess {
                dirStack = stack
                files = it.files
                error = null
            }
            .onFailure { error = it.parseMessage() }
            loading = false
        }
    }

    // 目录逐级返回：系统返回键先退目录，登录页那层由登录页自己处理。
    BackHandler(enabled = dirStack.size > 1 && loginEntry == null) { goUp() }

    fun download(file: ShareFile) {
        val current = share ?: return
        scope.launch {
            busy = file.fid
            progressText = "取直链…"
            runCatching {
                val link = CloudResolver.download(current, file)
                SystemDownload.cloud(context, link)
            }.onSuccess {
                progressText = ""
                // 已入队，直接带用户去下载中心看任务
                onOpenDownloads()
            }.onFailure {
                progressText = ""
                toast(context, it.parseMessage())
            }
            busy = null
        }
    }

    PrismScaffold(
        title = "云盘解析",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxHelpButton(
                ToolHelp(
                    title = "云盘解析",
                    sections = listOf(
                        helpText(
                            "蓝奏云、蓝奏优享、光鸭云盘完全匿名；夸克、UC、123、115、139、百度、迅雷" +
                                "取直链需要登录，在「登录」标签页里登录。" +
                                "下载由内置下载器完成（多线程续传），任务在「下载中心」查看。",
                        ),
                        helpText(
                            "登录后夸克 / UC 可取不限大小的直链，其余平台才能取到直链；" +
                                "蓝奏云、蓝奏优享、光鸭云盘完全匿名，不需要登录。",
                        ),
                    ),
                ),
            )
        },
    ) { padding ->
        BoxSwipeTabs(
            options = listOf("解析", "登录"),
            selected = tab,
            onSelect = { tab = it },
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding()),
            pageModifier = Modifier.fillMaxSize(),
        ) { page ->
            if (page == 0) {
                CloudParseTab(
                    input = input,
                    onInput = { input = it },
                    loading = loading,
                    title = title,
                    files = files,
                    error = error,
                    busy = busy,
                    progressText = progressText,
                    onParse = { run() },
                    onDownload = { download(it) },
                    canGoUp = dirStack.size > 1,
                    pathNames = dirStack.filterNotNull().map { it.fname },
                    onOpenFolder = { openFolder(it) },
                    onGoUp = { goUp() },
                )
            } else {
                CloudLoginTab(
                    prefs = prefs,
                    onLogin = { loginEntry = it },
                )
            }
        }
    }

    // 登录页：整页覆盖在工具页之上
    val entry = loginEntry
    if (entry != null) {
        // ★ 迅雷走自己的网页登录页（YunX 的 XunleiWebLoginScreen）：
        //   它的登录态在 localStorage，需要桌面 UA + client hints + 渲染修补，
        //   通用登录页只读 Cookie，对迅雷不适用。
        if (entry.id == CloudPlatform.XUNLEI.name) {
            XunleiLoginScreen(
                readCredential = { prefs.parseCookie(entry.id) },
                writeCredential = { prefs.setParseCookie(entry.id, it) },
                onBack = { loginEntry = null },
                onSaved = {
                    CloudResolver.setXunleiAccount(
                        prefs.parseCookie(entry.id),
                        prefs.xunleiDeviceId,
                    )
                    loginEntry = null
                    toast(context, "迅雷网盘登录成功")
                },
            )
        } else {
            ParseLoginScreen(
                entry = entry,
                readCookie = { prefs.parseCookie(entry.id) },
                writeCookie = { prefs.setParseCookie(entry.id, it) },
                onBack = { loginEntry = null },
                onSaved = {
                    // 登录态可能刚写进存储，重新喂给解析层
                    CloudResolver.setAccountCookie(
                        CloudPlatform.valueOf(entry.id),
                        prefs.parseCookie(entry.id),
                    )
                    if (entry.id == CloudPlatform.PAN123.name) {
                        CloudResolver.setPan123Token(prefs.parseCookie(entry.id))
                        CloudResolver.setPan123DeviceId(prefs.pan123DeviceId)
                    }
                    loginEntry = null
                    toast(context, "${entry.displayName} 登录成功")
                },
            )
        }
    }
}

/** 「解析」标签页。 */
@Composable
private fun CloudParseTab(
    input: String,
    onInput: (String) -> Unit,
    loading: Boolean,
    title: String,
    files: List<ShareFile>,
    error: String?,
    busy: String?,
    progressText: String,
    onParse: () -> Unit,
    onDownload: (ShareFile) -> Unit,
    /** 当前是否在子目录里（决定要不要显示「返回上级」）。 */
    canGoUp: Boolean,
    /** 当前路径上的目录名，用于面包屑。 */
    pathNames: List<String>,
    onOpenFolder: (ShareFile) -> Unit,
    onGoUp: () -> Unit,
) {
    val colors = LocalPrismColors.current
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 40.dp),
    ) {
        item {
            PrismSearchField(
                value = input,
                onValueChange = onInput,
                placeholder = "粘贴分享链接或分享文案",
                modifier = Modifier.padding(horizontal = 16.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onParse() }),
            )
        }
        item {
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PrismButton(
                    text = if (loading) "解析中…" else "解析",
                    onClick = onParse,
                    enabled = !loading,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (progressText.isNotBlank()) {
            item {
                BoxLoadingHint(progressText, modifier = Modifier.fillMaxWidth())
            }
        }
        if (error != null) {
            item {
                Spacer(Modifier.height(10.dp))
                BoxErrorGroup(title = "解析失败", message = error)
            }
        }
        if (files.isNotEmpty()) {
            item {
                Spacer(Modifier.height(16.dp))
                val path = pathNames.joinToString(" / ")
                PrismSectionHeader(
                    if (path.isBlank()) {
                        "${title.ifBlank { "分享内容" }}，${files.size} 个文件"
                    } else {
                        "$path，${files.size} 个文件"
                    },
                    first = true,
                )
            }
            item {
                PrismListGroup {
                    files.forEachIndexed { index, file ->
                        PrismListRow(
                            title = file.fname.ifBlank { file.fid },
                            subtitle = if (file.isdir) "文件夹" else formatSize(file.fsize),
                            showDivider = index != files.lastIndex,
                            trailing = {
                                if (busy == file.fid) {
                                    Text(
                                        text = "取直链…",
                                        style = PrismType.Caption2,
                                        color = colors.onSurfaceVariant,
                                    )
                                } else if (file.isdir) {
                                    BoxInlineAction("打开") { onOpenFolder(file) }
                                }
                            },
                            // 文件行点击即下载（文件夹是进目录）
                            onClick = if (file.isdir) {
                                { onOpenFolder(file) }
                            } else {
                                { onDownload(file) }
                            },
                        )
                    }
                }
            }
        }
        if (canGoUp) {
            item {
                Spacer(Modifier.height(10.dp))
                BoxInlineAction("返回上级", onGoUp)
            }
        }
    }
}

/**
 * 「登录」标签页：列出支持的平台与登录状态。
 *
 * 需要登录的平台给登录入口；不需要登录的（蓝奏云 / 蓝奏优享）说明它完全匿名。
 */
@Composable
private fun CloudLoginTab(
    prefs: BoxPrefs,
    onLogin: (LoginEntry) -> Unit,
) {
    val colors = LocalPrismColors.current
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 40.dp),
    ) {
        item {
            PrismSectionHeader("支持的平台", first = true)
        }
        item {
            PrismListGroup {
                CloudPlatform.entries.forEachIndexed { index, platform ->
                    val entry = LoginRegistry.cloud.firstOrNull { it.id == platform.name }
                    val logged = prefs.parseCookie(platform.name).isNotBlank()
                    PrismListRow(
                        title = platform.displayName,
                        subtitle = platform.capability,
                        showDivider = index != CloudPlatform.entries.lastIndex,
                        trailing = {
                            if (entry != null) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (logged) {
                                        Text(
                                            text = "已登录",
                                            style = PrismType.Caption2,
                                            color = colors.success,
                                        )
                                        Spacer(Modifier.width(6.dp))
                                    }
                                    BoxInlineAction(if (logged) "重新登录" else "登录") { onLogin(entry) }
                                }
                            } else {
                                Text(
                                    text = "无需登录",
                                    style = PrismType.Caption2,
                                    color = LocalPrismColors.current.onSurfaceVariant,
                                )
                            }
                        },
                    )
                }
            }
        }
    }
}

/** 解析异常转成人话。 */
internal fun Throwable.parseMessage(): String =
    (this as? ParseException)?.userMessage()
        ?: message?.takeIf { it.isNotBlank() }
        ?: "操作失败"

/** 字节数格式化：大小缺失时显示「大小未知」。 */
internal fun formatSize(size: Long): String = BoxFormat.bytesOrUnknown(size)
