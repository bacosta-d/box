package com.bacosta.d.box

import android.webkit.CookieManager
import android.webkit.WebView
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.bacosta.d.box.parse.cloud.Pan123Constants
import com.bacosta.d.box.parse.login.CredentialSource
import com.bacosta.d.box.parse.login.LoginEntry
import com.bacosta.d.box.parse.login.LoginRegistry
import com.bacosta.d.box.parse.login.createLoginWebView
import com.bacosta.d.box.parse.login.readLocalStorageJs
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSpinner
import io.github.prism.ui.PrismType
import io.github.prism.ui.PrismTonalButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 解析工具的登录页：WebView 打开平台官网，登录完成后自动提取 Cookie 并保存。
 *
 * 顶部有「粘贴 Cookie」按钮作为手动兜底（自动检测没触发时也能用）。
 */
@Composable
fun ParseLoginScreen(
    entry: LoginEntry,
    /** 读取已保存的 Cookie。 */
    readCookie: () -> String,
    /** 保存 Cookie。 */
    writeCookie: (String) -> Unit,
    onBack: () -> Unit,
    onSaved: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var isSaving by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var showCookieSheet by remember { mutableStateOf(false) }
    var cookieInput by remember { mutableStateOf("") }

    /**
     * 「游客基线」Cookie：页面刚打开时服务端会先种一批**游客**凭证
     * （小红书会自己种下游客态 `web_session`），它们只说明「有过会话」。
     *
     * ★ 自动保存必须等到 Cookie **相比基线发生了变化**才去校验：否则登录页刚打开就被判成
     *   已登录、自动保存并关闭，用户根本没机会登录。
     */
    var guestCookie by remember { mutableStateOf<String?>(null) }
    var baselineCaptured by remember { mutableStateOf(false) }

    val webView = remember(entry.id) {
        createLoginWebView(
            context = context,
            target = entry.target,
            onPageStarted = { isLoading = true; loadError = null },
            onPageFinished = { url ->
                isLoading = false
                // 首次加载完成后再等一会儿取「游客基线」Cookie：游客凭证常由页面 JS 种下，
                // 加载完成的瞬间可能还没写完
                if (!baselineCaptured) {
                    baselineCaptured = true
                    scope.launch {
                        delay(2_500L)
                        guestCookie = CookieManager.getInstance()
                            .getCookie(entry.target.cookieUrl).orEmpty()
                    }
                }
            },
            onMainFrameError = { message ->
                isLoading = false
                loadError = message
            },
        )
    }

    // 页面销毁时释放 WebView
    DisposableEffect(entry.id) {
        onDispose { runCatching { webView.destroy() } }
    }

    /**
     * 读登录凭证。
     *
     * 123 云盘与迅雷把登录态写在网页 **localStorage**（不是 Cookie），
     * 所以这两个平台走 JS 读；其它平台读 CookieManager。
     */
    suspend fun sampleCredential(): String = when (entry.credentialIn) {
        CredentialSource.COOKIE ->
            CookieManager.getInstance().getCookie(entry.target.cookieUrl).orEmpty()

        CredentialSource.LOCAL_STORAGE -> {
            val script = when (entry.id) {
                "PAN123" -> readLocalStorageJs(Pan123Constants.LOCAL_STORAGE_TOKEN_KEY)
                else -> readLocalStorageJs("credentials_Xqp0kJBXWhwaTpB6")
            }
            webView.evaluateJsEncoded(script)
        }
    }

    /**
     * 自动登录检测：轮询读 Cookie，一旦「形态可疑」且不同于基线，就校验并保存。
     *
     * ★ 校验失败视为登录中间态，继续轮询等待真正的登录态。
     */
    LaunchedEffect(entry.id) {
        while (true) {
            delay(1_500L)
            if (isSaving || showCookieSheet) continue
            val credential = sampleCredential()
            if (credential.isBlank()) continue
            val baseline = guestCookie
            if (baseline != null && credential == baseline) continue
            if (entry.credentialIn == CredentialSource.COOKIE &&
                !LoginRegistry.looksLoggedIn(entry, credential)
            ) {
                continue
            }
            isSaving = true
            val nickname = runCatching { entry.validator(credential) }.getOrNull()
            isSaving = false
            if (nickname != null) {
                writeCookie(credential)
                onSaved()
                return@LaunchedEffect
            }
        }
    }


    fun saveManual() {
        val cookie = cookieInput.trim()
        if (cookie.isBlank()) {
            toast(context, "先粘贴 Cookie")
            return
        }
        scope.launch {
            isSaving = true
            val nickname = runCatching { entry.validator(cookie) }.getOrNull()
            isSaving = false
            if (nickname != null) {
                writeCookie(cookie)
                showCookieSheet = false
                onSaved()
            } else {
                toast(context, "登录态无效，没有取到昵称")
            }
        }
    }

    BackHandler(enabled = !isSaving) { onBack() }

    PrismScaffold(
        title = "登录 ${entry.displayName}",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            PrismBarButton(
                onClick = {
                    if (isSaving) return@PrismBarButton
                    cookieInput = readCookie()
                    showCookieSheet = true
                },
            ) {
                Icon(
                    Icons.Rounded.ContentPaste,
                    contentDescription = "粘贴 Cookie",
                    tint = colors.onSurface,
                    modifier = Modifier.size(22.dp),
                )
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

    if (showCookieSheet) {
        PrismModalSheet(
            onDismissRequest = { if (!isSaving) showCookieSheet = false },
            skipPartiallyExpanded = true,
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp)) {
                Text(
                    text = "粘贴 ${entry.displayName} Cookie",
                    style = PrismType.PageTitle,
                    color = colors.onSurface,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "在浏览器登录后复制整条 Cookie 粘进来（形如 key=value; key=value）",
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                PrismSearchField(
                    value = cookieInput,
                    onValueChange = { cookieInput = it },
                    placeholder = "粘贴 Cookie",
                    height = 46.dp,
                )
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth()) {
                    PrismTonalButton(
                        text = "取消",
                        onClick = { showCookieSheet = false },
                        enabled = !isSaving,
                    )
                    Spacer(Modifier.width(10.dp))
                    PrismButton(
                        text = if (isSaving) "校验中…" else "保存",
                        modifier = Modifier.weight(1f),
                        onClick = { saveManual() },
                        enabled = !isSaving,
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

/**
 * 在 WebView 里执行一段 JS 并取回字符串结果。
 *
 * 脚本自己 `return encodeURIComponent(需要的字符串)`，拿不到时返回空串。
 */
private suspend fun WebView.evaluateJsEncoded(script: String): String =
    withTimeoutOrNull(2_000L) {
        suspendCancellableCoroutine { cont ->
            try {
                evaluateJavascript(script) { result ->
                    if (cont.isActive) cont.resume(decodeJsCallback(result))
                }
            } catch (e: Exception) {
                if (cont.isActive) cont.resume("")
            }
        }
    } ?: ""

/** 解析 `evaluateJavascript` 的回调文本：去掉 JSON 引号后做百分号解码。 */
private fun decodeJsCallback(result: String?): String {
    val raw = result?.trim().orEmpty()
    if (raw.isEmpty() || raw == "\"\"" || raw == "null" || raw == "undefined") return ""
    val unquoted = if (raw.length >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) {
        raw.substring(1, raw.length - 1)
    } else {
        raw
    }
    if (unquoted.isBlank()) return ""
    return runCatching { java.net.URLDecoder.decode(unquoted, "UTF-8") }.getOrDefault("")
}
