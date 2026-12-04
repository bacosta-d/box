package com.bacosta.d.box

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.parse.Media
import com.bacosta.d.box.parse.MediaKind
import com.bacosta.d.box.parse.VideoResult
import com.bacosta.d.box.parse.login.LoginEntry
import com.bacosta.d.box.parse.login.LoginRegistry
import com.bacosta.d.box.parse.video.VideoLinkParser
import com.bacosta.d.box.parse.video.VideoPlatform
import com.bacosta.d.box.parse.video.VideoResolver
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismType
import kotlinx.coroutines.launch

/**
 * 视频解析：两个标签页 —— **解析** 与 **登录**。
 *
 * 底层是 `:parse` 模块里的 YunX 移植版（抖音 / 快手 / 微博 / AcFun / B 站 / 小红书）。
 */
@Composable
fun VideoParsePage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    val prefs = remember { BoxPrefs(context) }

    var tab by remember { mutableIntStateOf(0) }

    var input by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<VideoResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var progressText by remember { mutableStateOf("") }
    // 正在登录的平台（null = 不显示登录页）
    var loginEntry by remember { mutableStateOf<LoginEntry?>(null) }

    fun run() {
        val text = input.trim()
        if (text.isEmpty()) {
            toast(context, "先粘贴分享链接")
            return
        }
        val link = VideoLinkParser.parse(text)
        if (link == null) {
            error = "没识别出视频链接，支持抖音、快手、微博、AcFun、B 站、小红书"
            result = null
            return
        }
        scope.launch {
            loading = true
            error = null
            result = null
            runCatching {
                VideoResolver.parse(link, prefs.parseCookie(link.platform.name))
            }
                .onSuccess { result = it }
                .onFailure { error = it.parseMessage() }
            loading = false
        }
    }

    fun download(media: Media) {
        scope.launch {
            busy = media.url
            progressText = "下载中…"
            runCatching {
                val dest = prefs.outputSub("video")
                ParseDownload.downloadMedia(context, media, dest) { done, total ->
                    progressText = if (total > 0) {
                        "下载中 ${(done * 100 / total)}%"
                    } else {
                        "下载中 ${done / 1024} KB"
                    }
                }
            }.onSuccess {
                progressText = ""
                toast(context, "已保存到 ${prefs.outputSub("video")}")
            }.onFailure {
                progressText = ""
                toast(context, it.parseMessage())
            }
            busy = null
        }
    }

    PrismScaffold(
        title = "视频解析",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding()),
        ) {
            PrismSegmentedControl(
                options = listOf("解析", "登录"),
                selected = tab,
                onSelect = { tab = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
            when (tab) {
                0 -> VideoParseTab(
                    input = input,
                    onInput = { input = it },
                    loading = loading,
                    result = result,
                    error = error,
                    busy = busy,
                    progressText = progressText,
                    onParse = { run() },
                    onDownload = { download(it) },
                    outputDir = prefs.outputSub("video"),
                )

                else -> VideoLoginTab(
                    prefs = prefs,
                    onLogin = { loginEntry = it },
                )
            }
        }
    }

    // 登录页：整页覆盖在工具页之上
    val entry = loginEntry
    if (entry != null) {
        ParseLoginScreen(
            entry = entry,
            readCookie = { prefs.parseCookie(entry.id) },
            writeCookie = { prefs.setParseCookie(entry.id, it) },
            onBack = { loginEntry = null },
            onSaved = {
                loginEntry = null
                toast(context, "${entry.displayName} 登录成功")
            },
        )
    }
}

/** 「解析」标签页。 */
@Composable
private fun VideoParseTab(
    input: String,
    onInput: (String) -> Unit,
    loading: Boolean,
    result: VideoResult?,
    error: String?,
    busy: String?,
    progressText: String,
    onParse: () -> Unit,
    onDownload: (Media) -> Unit,
    outputDir: String,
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
                placeholder = "粘贴视频分享链接或分享文案",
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
                Spacer(Modifier.height(8.dp))
                Text(
                    text = progressText,
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }
        if (error != null) {
            item {
                Spacer(Modifier.height(10.dp))
                BoxErrorGroup(title = "解析失败", message = error)
            }
        }
        val data = result
        if (data != null) {
            item {
                Spacer(Modifier.height(16.dp))
                PrismSectionHeader(data.platform.displayName, first = true)
            }
            item {
                PrismListGroup {
                    PrismListRow(title = data.title.ifBlank { "未命名作品" }, subtitle = data.author)
                    if (data.text.isNotBlank() && data.text != data.title) {
                        PrismListRow(title = "文案", subtitle = data.text)
                    }
                    PrismListRow(
                        title = "媒体",
                        subtitle = buildString {
                            if (data.videoCount > 0) append("${data.videoCount} 个视频")
                            if (data.imageCount > 0) {
                                if (isNotEmpty()) append(" · ")
                                append("${data.imageCount} 张图片")
                            }
                        },
                    )
                }
            }
            if (data.notice.isNotBlank()) {
                item {
                    Spacer(Modifier.height(10.dp))
                    BoxErrorGroup(title = "提示", message = data.notice)
                }
            }
            if (data.medias.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(16.dp))
                    PrismSectionHeader("直链", first = true)
                }
                item {
                    PrismListGroup {
                        data.medias.forEachIndexed { index, media ->
                            PrismListRow(
                                title = media.fileName.ifBlank { "媒体 ${index + 1}" },
                                subtitle = buildString {
                                    append(if (media.kind == MediaKind.VIDEO) "视频" else "图片")
                                    if (media.quality.isNotBlank()) {
                                        append(" · ").append(media.quality)
                                    }
                                    if (media.size > 0) {
                                        append(" · ").append(formatSize(media.size))
                                    }
                                },
                                showDivider = index != data.medias.lastIndex,
                                trailing = {
                                    if (busy == media.url) {
                                        Text(
                                            text = "下载中",
                                            style = PrismType.Caption2,
                                            color = colors.onSurfaceVariant,
                                        )
                                    } else {
                                        BoxInlineAction("下载") { onDownload(media) }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
        item {
            PrismListFooter(
                "小红书与 B 站高清需要登录态，在「登录」标签页里登录；文件保存在「$outputDir」。",
            )
        }
    }
}

/**
 * 「登录」标签页：列出支持的平台与登录状态。
 *
 * 需要登录的平台给登录入口；不需要登录的说明它完全匿名。
 */
@Composable
private fun VideoLoginTab(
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
                VideoPlatform.entries.forEachIndexed { index, platform ->
                    val entry = LoginRegistry.video.firstOrNull { it.id == platform.name }
                    val logged = prefs.parseCookie(platform.name).isNotBlank()
                    PrismListRow(
                        title = platform.displayName,
                        subtitle = platform.capability,
                        showDivider = index != VideoPlatform.entries.lastIndex,
                        trailing = {
                            if (entry != null) {
                                BoxInlineAction(if (logged) "重新登录" else "登录") { onLogin(entry) }
                            } else {
                                Text(
                                    text = "无需登录",
                                    style = PrismType.Caption2,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        },
                    )
                }
            }
        }
        item {
            PrismListFooter(
                "小红书匿名访问会被登录墙拦下；B 站未登录只能拿到低清；" +
                    "抖音、快手、微博、AcFun 完全匿名可用。",
            )
        }
    }
}
