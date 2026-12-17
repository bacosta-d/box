/*
 * box 解析层 —— 登录用的 WebView。
 *
 * 移植自 YunX（云析）https://github.com/CYQawa/YunX
 * Copyright (C) 2026 CYQawa
 *
 * 本程序是自由软件：你可以按 GNU Affero 通用公共许可证第 3 版重新分发和/或修改它。
 *
 * 与 YunX 的 ui/login/VideoLoginScreen.kt + DiagnosticWebViewClient.kt 同源，
 * 去掉了 Room 账号表与诊断日志，落库改由调用方回调。
 */
package com.bacosta.d.box.parse.login

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.bacosta.d.box.core.BoxAgents

/**
 * 登录用的 WebView 配置。
 *
 * 平台差异只有两处：**打开哪个网址** 与 **从哪个域读 Cookie**。
 */
data class LoginTarget(
    /** 平台展示名。 */
    val displayName: String,
    /** 登录页地址。 */
    val loginUrl: String,
    /** 读 WebView 登录态用的完整 URL（CookieManager.getCookie 要 scheme）。 */
    val cookieUrl: String,
    /**
     * 登录页要**强制覆盖成的 viewport 桌面宽度**（CSS px）；null = 不动页面自己的 viewport。
     *
     * ★ 小红书必须设它（实测 2026-10）：它的登录页是固定 440px 宽容器的布局，且自带
     *   `maximum-scale=1, user-scalable=no`，而 `html`/`body` 是 `overflow-x: hidden`。
     *   手机 WebView 的布局宽度通常只有 360~412px，于是右侧那个「继续」（确认）按钮被直接裁掉，
     *   而且缩不了也滚不到 —— 表现就是用户报的「有二维码和手机号，但手机号根本用不了」。
     *   覆盖成桌面宽度后页面会切到**桌面双栏登录页**，用户可以双指放大、左右拖动。
     */
    val viewportWidth: Int? = null,
    /**
     * 用手机版页面自己的 viewport（`width=device-width`）并允许双指缩放。
     *
     * 139 的移动版登录页是给手机浏览器写的，套 1280 的桌面 viewport 会排版异常；
     * 保留页面自己的 viewport，只把缩放上限放宽。
     */
    val mobileViewport: Boolean = false,
    /** 登录页 WebView 用的 UA；null = 用 WebView 默认 UA（手机版页面）。 */
    val userAgent: String? = DESKTOP_UA,
    /** 除 [cookieUrl] 外还要一起读的 Cookie 域（例如 139 的 yun.139.com 备份域）。 */
    val extraCookieUrls: List<String> = emptyList(),
) {
    companion object {
        /** 桌面 Chrome UA：小红书 / B 站的桌面登录页在手机 WebView 里才是可用那一版。 */
        const val DESKTOP_UA =
            BoxAgents.CHROME_DESKTOP
    }
}

/**
 * 读取网页 localStorage 里某个键的值的 JS。
 *
 * 用 [encodeURIComponent] 包一层：token 里的引号、反斜杠、换行会把 `evaluateJavascript`
 * 的 JSON 回参弄坏，先百分号编码就只剩 `[A-Za-z0-9%]`，再怎么解都不会错位。
 *
 * @param key localStorage 的键名。
 * @param script 额外的取值逻辑（放在 default 之前）。
 */
fun readLocalStorageJs(key: String, script: String = ""): String =
    "(function(){try{$script" +
        "var v=localStorage.getItem('" + key + "');" +
        "return v===null?'':encodeURIComponent(v)}catch(e){return ''}})()"

/**
 * 建一个用于登录的 WebView。
 *
 * ★ 关键处理（都是从 YunX 移植过来的，每一条都有实测依据）：
 * - **允许第三方 Cookie**：登录页里嵌的 reCAPTCHA / SSO 都是第三方 iframe，
 *   WebView 默认拦掉它们的 Cookie 会让验证码流程悄悄失败。
 * - **UA 用桌面 Chrome**，并把 Chrome 版本换成**内核真实版本**：
 *   各平台 UA 模板里 Chrome 版本写死（131），而设备内核可能已升到更高版本；
 *   服务端一探测就能看出「UA 说 131、内核却是 155」的伪装指纹，登录页风控会因此降分。
 * - **客户端提示跟着 UA 一起改**：只改 UA 不改 `Sec-CH-UA`，服务端拿到的就是
 *   「UA=Chrome、client hints=Android WebView」这种自相矛盾的指纹，登录页风控直接拒绝。
 */
@SuppressLint("SetJavaScriptEnabled")
fun createLoginWebView(
    context: Context,
    target: LoginTarget,
    onPageStarted: (String?) -> Unit = {},
    onPageFinished: (String?) -> Unit = {},
    onMainFrameError: (String) -> Unit = {},
): WebView = WebView(context).apply {
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true

    settings.setSupportZoom(true)
    settings.builtInZoomControls = true
    settings.displayZoomControls = false

    settings.useWideViewPort = true
    settings.loadWithOverviewMode = true

    // 允许第三方 Cookie：登录页里嵌的 reCAPTCHA / SSO 都是第三方 iframe
    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

    target.userAgent?.let { template ->
        val ua = engineChromeMajor(context)?.let { template.withEngineChromeVersion(it) } ?: template
        settings.userAgentString = ua
        // 客户端提示必须跟着这条 UA 一起改
        settings.alignClientHintsWith(ua)
    }
    settings.suppressRequestedWithHeader()

    webViewClient = object : WebViewClient() {
        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            onPageStarted(url)
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            onPageFinished(url)
            when {
                // 139 移动版：保留设备宽度，只放宽缩放；桌面宽度反而会把页面排坏。
                target.mobileViewport -> view?.evaluateJavascript(mobileViewportScript(), null)
                // 小红书这类「窄屏会把登录表单裁掉」的平台：把 viewport 覆盖成桌面宽度，
                // 让整页（含确认按钮）都渲染出来，再交给用户双指缩放 / 左右拖动。
                target.viewportWidth != null -> view?.evaluateJavascript(
                    desktopViewportScript(target.viewportWidth),
                    null,
                )
            }
        }

        /**
         * 主文档加载失败要说出来。
         *
         * ★ 只认主文档：子资源（CDN 图、验证码 iframe）失败不该弹错误卡片 ——
         *   登录页普遍会加载第三方脚本，用子资源失败做判断会误报。
         */
        override fun onReceivedError(
            view: WebView?,
            request: WebResourceRequest?,
            error: WebResourceError?,
        ) {
            if (request?.isForMainFrame != true) return
            onMainFrameError(
                when (error?.errorCode) {
                    WebViewClient.ERROR_HOST_LOOKUP -> "域名解析失败，检查网络或代理设置"
                    WebViewClient.ERROR_CONNECT, WebViewClient.ERROR_TIMEOUT -> "连接失败，检查网络或代理设置"
                    else -> error?.description?.toString().orEmpty().ifBlank { "页面加载失败" }
                },
            )
        }
    }
    webChromeClient = WebChromeClient()
    loadUrl(target.loginUrl)
}

/**
 * 读一个平台的登录 Cookie；配置了多个域时按 Cookie 名合并（主域优先）。
 *
 * 139 的登录态分散在 mail.10086.cn（Os_SSo_Sid / RMKEY）和 yun.139.com
 * （authorization / ud_id）两个域，只读其中一个会漏掉登录凭证。
 */
fun readLoginCookie(target: LoginTarget): String {
    val manager = CookieManager.getInstance()
    val urls = listOf(target.cookieUrl) + target.extraCookieUrls
    if (urls.size == 1) return manager.getCookie(target.cookieUrl).orEmpty()
    val seen = HashSet<String>()
    val out = StringBuilder()
    for (url in urls) {
        val raw = manager.getCookie(url).orEmpty()
        for (part in raw.split(";")) {
            val kv = part.trim()
            val eq = kv.indexOf('=')
            if (eq <= 0) continue
            val name = kv.substring(0, eq)
            if (!seen.add(name)) continue
            if (out.isNotEmpty()) out.append("; ")
            out.append(kv)
        }
    }
    return out.toString()
}

/**
 * 取 WebView 内核**真实**的 Chrome 大版本号（如 `155`；拿不到返回 null）。
 *
 * ★ 登录页要把 UA 伪装成 Chrome，但版本号是写死在平台 UA 模板里的（131），
 *   而设备内核可能早已升到 155 —— 服务端只要做一次能力探测就能看出这是伪装指纹。
 */
fun engineChromeMajor(context: Context): String? = runCatching {
    CHROME_MAJOR.find(WebSettings.getDefaultUserAgent(context))?.groupValues?.get(1)
}.getOrNull()

/** 把 UA 里的 Chrome 版本改写成 `[major].0.0.0`（真实 Chrome UA 就是这个形态）。 */
fun String.withEngineChromeVersion(major: String): String =
    replace(CHROME_VERSION, "Chrome/$major.0.0.0")

/** UA 里的 Chrome 大版本号。 */
private val CHROME_MAJOR = Regex("Chrome/(\\d+)")

/** UA 里的 Chrome 完整版本号。 */
private val CHROME_VERSION = Regex("Chrome/\\d+(?:\\.\\d+)*")

/**
 * 把 WebView 的**客户端提示**对齐到刚设置的那条 UA。
 *
 * ★ 品牌顺序与版本号取自 UA 里的 Chrome 大版本：client hints 与 UA 的版本不允许冲突。
 */
internal fun WebSettings.alignClientHintsWith(userAgent: String) {
    if (!WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) return
    val major = Regex("Chrome/(\\d+)").find(userAgent)?.groupValues?.get(1) ?: "131"
    val full = "$major.0.0.0"
    val brandVersions = listOf(
        Triple("Google Chrome", major, full),
        Triple("Chromium", major, full),
        Triple("Not_A Brand", "24", "24.0.0.0"),
    ).map { (brand, brandMajor, brandFull) ->
        androidx.webkit.UserAgentMetadata.BrandVersion.Builder()
            .setBrand(brand)
            .setMajorVersion(brandMajor)
            .setFullVersion(brandFull)
            .build()
    }
    val isAndroid = userAgent.contains("Android")
    val isIos = userAgent.contains("iPhone") || userAgent.contains("iPad")
    val metadata = androidx.webkit.UserAgentMetadata.Builder()
        .setBrandVersionList(brandVersions)
        .setFullVersion(full)
        .setPlatform(if (isAndroid) "Android" else if (isIos) "iOS" else "Windows")
        .setPlatformVersion(if (isAndroid) "14.0.0" else if (isIos) "17.0.0" else "10.0.0")
        .setArchitecture(if (isAndroid || isIos) "" else "x86")
        .setModel(if (isAndroid) "Pixel 8" else "")
        .setMobile(isAndroid || isIos || userAgent.contains("Mobile"))
        .setWow64(false)
        .build()
    WebSettingsCompat.setUserAgentMetadata(this, metadata)
}

/**
 * 去掉 `X-Requested-With` 头。
 *
 * ★ allowlist API 已被废弃，该头重新默认发给所有请求且无法通过公开 API 关闭。
 *   保留调用只是「不支持的版本上静默跳过、支持的版本上尽力而为」。
 */
fun WebSettings.suppressRequestedWithHeader() {
    if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
        WebSettingsCompat.setRequestedWithHeaderOriginAllowList(this, emptySet())
    }
}

/**
 * 把页面 viewport 覆盖成桌面宽度。
 *
 * 末尾手动派发一次 `resize`：这类页面（Vue SPA）是按**布局宽度**选变体的，
 * 改了 viewport 要让它的监听器重算一遍，否则会停在窄屏变体上。
 */
internal fun desktopViewportScript(width: Int): String =
    "(function(){var c='width=$width,minimum-scale=0.2,maximum-scale=5.0,user-scalable=yes';" +
        "var m=document.querySelector('meta[name=\"viewport\"]');" +
        "if(m){m.setAttribute('content',c);}else{var n=document.createElement('meta');" +
        "n.name='viewport';n.content=c;document.head.appendChild(n);}" +
        "window.dispatchEvent(new Event('resize'));})()"

/** 手机版页面：设备宽度布局 + 允许双指放大，不改页面自身的桌面/移动变体。 */
internal fun mobileViewportScript(): String =
    "(function(){var c='width=device-width,initial-scale=1.0,maximum-scale=5.0,user-scalable=yes';" +
        "var m=document.querySelector('meta[name=\"viewport\"]');" +
        "if(m){m.setAttribute('content',c);}else{var n=document.createElement('meta');" +
        "n.name='viewport';n.content=c;document.head.appendChild(n);}" +
        "window.dispatchEvent(new Event('resize'));})()"
