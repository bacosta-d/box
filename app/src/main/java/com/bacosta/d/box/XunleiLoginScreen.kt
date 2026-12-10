/*
 * box —— 迅雷网盘网页登录页。
 *
 * 移植自 YunX（云析）https://github.com/CYQawa/YunX
 * Copyright (C) 2026 CYQawa
 *
 * 本程序是自由软件：你可以按 GNU Affero 通用公共许可证第 3 版重新分发和/或修改它。
 *
 * 与 YunX 的 ui/login/XunleiWebLoginScreen.kt 同源，
 * 去掉了 Room 账号表、诊断日志与 Material3 Scaffold，改用 box 自己的 prism 组件。
 *
 * 为什么值得单独做一条网页登录：迅雷对「App 通道的账号密码/短信登录」风控很严
 * （新设备必触发 review_panel），而网页版登录走的是另一套接口，不受这套风控影响，
 * 是收不到短信/密码被拦时最稳的一条路。
 */
package com.bacosta.d.box

import android.graphics.Bitmap
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.bacosta.d.box.parse.cloud.XunleiWebCredential
import com.bacosta.d.box.parse.cloud.XunleiWebTokens
import com.bacosta.d.box.parse.login.suppressRequestedWithHeader
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSpinner
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 迅雷网页登录页。
 *
 * 在应用内打开 pan.xunlei.com，由官网页面完成登录（扫码 / 账号密码 / 验证码都由它自己处理）。
 *
 * 登录完成后网页把登录态写进当前域 localStorage（`credentials_<clientId>`），
 * 本页轮询读取该对象、过一次真实接口校验后落库，用户不需要做任何额外操作；
 * 读取失败时还能手动粘贴兜底。
 *
 * @param readCredential 读取已保存的凭据（用于「粘贴」按钮的初值）。
 * @param writeCredential 保存凭据。
 * @param onSaved 登录成功（已落库）。
 */
@Composable
fun XunleiLoginScreen(
    readCredential: () -> String,
    writeCredential: (String) -> Unit,
    onBack: () -> Unit,
    onSaved: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var isSaving by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }

    // 手动粘贴凭据弹层
    var showPasteSheet by remember { mutableStateOf(false) }
    var pasteInput by remember { mutableStateOf("") }

    // 登录说明弹层：进入页面即展示一次
    var showTutorial by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { showTutorial = true }

    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true // 登录态存在 localStorage，必须开启
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            // ★ 不要用 NARROW_COLUMNS：那是给移动版单列排版用的，会把桌面版 SPA 的布局压坏
            //   （实测整页空白）。桌面版页面走默认算法 + useWideViewPort/loadWithOverviewMode 自动缩放适配即可。
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            // 桌面 UA：网页版登录态（credentials_* 键）只在桌面版页面写入，移动版页面是另一套
            // ★ 光改 UA 不够：必须同步 client hints（Sec-CH-UA 系），否则服务端按移动端判定，
            //   页面会退化成「迅雷云盘 / 打开APP」落地页
            settings.userAgentString = XunleiWebCredential.DESKTOP_UA
            XunleiWebCredential.applyDesktopClientHints(settings)
            settings.suppressRequestedWithHeader()
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    isLoading = true
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    isLoading = false
                    // 修桌面版登录页的渲染（布局视口 + CSS 高度）
                    view?.evaluateJavascript(XunleiWebCredential.DESKTOP_RENDER_FIX_JS, null)
                }

                override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                    // 登录流程会跳 i.xunlei.com / xluser-ssl.xunlei.com，统一放行 *.xunlei.com；
                    // 出了这个域（含 http 明文页）直接拦掉，不给钓鱼页任何机会
                    return !XunleiWebCredential.isTrustedUrl(url)
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: android.webkit.WebResourceRequest?,
                    error: android.webkit.WebResourceError?,
                ) {
                    // ★ 只认主文档：子资源（CDN 图、验证码 iframe）失败不该弹错误卡片
                    if (request?.isForMainFrame != true) return
                    isLoading = false
                    loadError = when (error?.errorCode) {
                        WebViewClient.ERROR_HOST_LOOKUP -> "域名解析失败，检查网络或代理设置"
                        WebViewClient.ERROR_CONNECT, WebViewClient.ERROR_TIMEOUT ->
                            "连接失败，检查网络或代理设置"
                        else -> error?.description?.toString().orEmpty().ifBlank { "页面加载失败" }
                    }
                }
            }
            webChromeClient = WebChromeClient()
            loadUrl(XunleiWebCredential.LOGIN_URL)
        }
    }

    DisposableEffect(Unit) { onDispose { runCatching { webView.destroy() } } }

    BackHandler(enabled = !isSaving) { onBack() }

    /**
     * 读网页里的登录凭据（encodeURIComponent 过的 JSON，空串 = 还没登录）。
     */
    suspend fun sampleCredential(): String = webView.evaluateJsEncoded(XunleiWebCredential.READ_SCRIPT)

    /**
     * 校验并落库。
     *
     * ★ 必须打一次真实接口（/drive/v1/about）再决定要不要存：
     *   只看 localStorage 里有没有 token 判断不了，页面在登录过程中会写中间态。
     */
    suspend fun saveCredential(raw: String): Boolean {
        val tokens = XunleiWebCredential.parse(raw) ?: return false
        // 网页凭据不带设备指纹，取不到时用本机指纹兜底（云盘接口需要一个 X-Device-Id）
        val deviceId = tokens.deviceId.ifBlank { BoxPrefs(context).xunleiDeviceId }
        val ok = XunleiVerifier.verify(tokens, deviceId)
        if (!ok) return false
        writeCredential(raw)
        return true
    }

    /**
     * 自动登录检测：轮询读凭据，一旦「形态可疑」就校验并保存。
     *
     * ★ 校验失败视为登录中间态（页面在登录过程中会写中间态进去），继续轮询等待真正的登录态。
     */
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_500L)
            if (isSaving || showPasteSheet) continue
            val credential = sampleCredential()
            if (credential.isBlank()) continue
            // 廉价预检：凭据形态必须像真的（避免把中间态拿去打接口）
            if (XunleiWebCredential.parse(credential) == null) continue
            isSaving = true
            val ok: Boolean = runCatching { saveCredential(credential) }.getOrDefault(false)
            isSaving = false
            if (ok) {
                onSaved()
                return@LaunchedEffect
            }
        }
    }

    PrismScaffold(
        title = "迅雷网页登录",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            PrismBarButton(
                onClick = {
                    if (isSaving) return@PrismBarButton
                    pasteInput = readCredential()
                    showPasteSheet = true
                },
            ) {
                Icon(
                    Icons.Rounded.ContentPaste,
                    contentDescription = "手动粘贴登录凭据",
                    tint = colors.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
            PrismBarButton(
                onClick = {
                    if (isSaving) return@PrismBarButton
                    scope.launch {
                        isSaving = true
                        try {
                            val raw = sampleCredential()
                            val saved = raw.isNotBlank() && saveCredential(raw)
                            if (saved) {
                                onSaved()
                            } else {
                                toast(context, "未检测到登录态，请先在网页中完成登录")
                            }
                        } finally {
                            // 必须 finally：抛异常时「保存」按钮要能恢复可点，否则这个页面就废了
                            isSaving = false
                        }
                    }
                },
            ) {
                if (isSaving) {
                    PrismSpinner(diameter = 18.dp)
                } else {
                    Text("保存", style = PrismType.Body, color = colors.onSurface)
                }
            }
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding()),
        ) {
            AndroidView(
                factory = { webView },
                modifier = Modifier.fillMaxSize(),
            )
            if (isLoading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    PrismSpinner(diameter = 28.dp)
                }
            }
            if (loadError != null) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    PrismListGroup {
                        PrismListRow(title = "页面加载失败", subtitle = loadError!!)
                    }
                }
            }
        }
    }

    if (showTutorial) {
        PrismModalSheet(
            onDismissRequest = { showTutorial = false },
            skipPartiallyExpanded = true,
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.Info,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "网页登录说明",
                        style = PrismType.PageTitle,
                        color = colors.onSurface,
                    )
                }
                Spacer(Modifier.height(10.dp))
                listOf(
                    "1. 在下方网页中登录迅雷账号（手机号验证码 / 扫码 / 密码都行）",
                    "2. 登录完成后会自动识别并登录，通常无需手动操作",
                    "3. 若没自动登录，可点右上角「保存」手动提取一次",
                    "4. 仍不行就点「粘贴」图标，把网页登录后的凭据 JSON 贴进来",
                    "5. 网页登录的令牌可自动续期；失效后需重新登录",
                ).forEach { line ->
                    Text(
                        text = line,
                        style = PrismType.Body,
                        color = colors.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                }
                Spacer(Modifier.height(10.dp))
                PrismButton(
                    text = "知道了",
                    onClick = { showTutorial = false },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (showPasteSheet) {
        PrismModalSheet(
            onDismissRequest = { if (!isSaving) showPasteSheet = false },
            skipPartiallyExpanded = true,
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp)) {
                Text(
                    text = "手动粘贴登录凭据",
                    style = PrismType.PageTitle,
                    color = colors.onSurface,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "在电脑浏览器登录 pan.xunlei.com 后，从开发者工具复制 localStorage 中 " +
                        "${XunleiWebCredential.STORAGE_KEY} 的值（整段 JSON 即可）",
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                PrismSearchField(
                    value = pasteInput,
                    onValueChange = { pasteInput = it },
                    placeholder = "粘贴凭据 JSON…",
                    height = 46.dp,
                )
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth()) {
                    PrismTonalButton(
                        text = "取消",
                        onClick = { showPasteSheet = false },
                        enabled = !isSaving,
                    )
                    Spacer(Modifier.width(10.dp))
                    PrismButton(
                        text = if (isSaving) "校验中…" else "保存",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            scope.launch {
                                isSaving = true
                                val ok = runCatching {
                                    saveCredential(pasteInput.trim())
                                }.getOrDefault(false)
                                isSaving = false
                                if (ok) {
                                    showPasteSheet = false
                                    onSaved()
                                } else {
                                    toast(context, "凭据无效或已过期，请确认复制的是完整内容")
                                }
                            }
                        },
                        enabled = pasteInput.isNotBlank() && !isSaving,
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

/**
 * 校验迅雷网页凭据（打一次真实接口）。
 */
private object XunleiVerifier {
    suspend fun verify(tokens: XunleiWebTokens, deviceId: String): Boolean =
        com.bacosta.d.box.parse.cloud.XunleiCloud().verifyAccessToken(
            accessToken = tokens.accessToken,
            deviceId = deviceId,
            captchaToken = tokens.captchaToken,
        )
}
