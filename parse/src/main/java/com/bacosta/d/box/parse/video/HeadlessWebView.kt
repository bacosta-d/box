/*
 * box 解析层 —— 「隐藏 WebView」解析通道。
 *
 * 移植自 YunX（云析）https://github.com/CYQawa/YunX
 * Copyright (C) 2026 CYQawa
 *
 * 本程序是自由软件：你可以按 GNU Affero 通用公共许可证第 3 版重新分发和/或修改它。
 *
 * 与 YunX 的 data/network/video/HeadlessWebView.kt 同源。
 */
package com.bacosta.d.box.parse.video

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.ValueCallback
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.lang.ref.WeakReference
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * 「隐藏 WebView」解析通道：**让 JS 跑起来**，再把结果取回来。
 *
 * ★ 为什么需要它：抖音把数据放在了纯 HTTP 拿不到的地方 ——
 *   1) 页面先给一张 `byted_acrawler` 的 JS 挑战页，要算出 `__ac_signature` 写回 Cookie 再 reload；
 *   2) 真正的页面里数据也**不在任何 SSR 全局变量里**，而是**渲染进 DOM** 的。
 *
 * ★ 工作方式：把 WebView **挂到当前 Activity 的窗口上**（1×1、全透明，肉眼不可见），
 *   然后轮询 [readyCheckJs]，直到它返回 `true` 或超时，再执行 [extractJs] 取结果，最后销毁。
 *   **必须挂上窗口**：不挂的话 `requestAnimationFrame` 之类不会触发、页面初始化脚本可能就此卡住。
 */
object HeadlessWebView {

    /** 当前处于前前的 Activity（挂 WebView 用）；只在进程内保存弱引用，不泄漏。 */
    @Volatile
    private var resumedActivity: WeakReference<Activity>? = null

    /** 在 Application.onCreate 里调一次，之后 [loadAndExtract] 才能拿到 Activity。 */
    fun install(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                resumedActivity = WeakReference(activity)
            }

            override fun onActivityPaused(activity: Activity) {
                if (resumedActivity?.get() === activity) resumedActivity = null
            }

            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) {
                if (resumedActivity?.get() === activity) resumedActivity = null
            }
        })
    }

    /**
     * 打开 [url] 并按 [readyCheckJs] 轮询，就绪后执行 [extractJs]。
     *
     * @return 就绪并取到的 JSON 文本；超时、页面报错或拿不到 Activity 时返回 null。
     */
    @SuppressLint("SetJavaScriptEnabled")
    suspend fun loadAndExtract(
        url: String,
        userAgent: String,
        readyCheckJs: String,
        extractJs: String,
        timeoutMs: Long = 25_000L,
        pollIntervalMs: Long = 350L,
        /** 调用方提供的「文档开始前」脚本，按顺序注入（如把页面自己的取数响应存下来的钩子） */
        extraDocumentStartJs: List<String> = emptyList(),
    ): String? = withContext(Dispatchers.Main.immediate) {
        val activity = resumedActivity?.get() ?: return@withContext null
        val started = System.currentTimeMillis()
        val webView = WebView(activity)
        activity.addContentView(webView, ViewGroup.LayoutParams(1, 1))
        // 1×1 + 全透明：既满足「必须挂上窗口」，又完全不占视觉
        webView.alpha = 0f
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.databaseEnabled = true
        webView.settings.userAgentString = userAgent
        // ★ 客户端提示必须跟着 UA 一起改：只改 UA 不改 `Sec-CH-UA`，
        //   服务端看到的是「UA 说 Windows Chrome、client hints 却说 Android WebView」这种自相矛盾的指纹。
        webView.settings.alignClientHintsWith(userAgent)
        // ★ `navigator.platform` 也必须与 UA 一致。Android WebView 的 `navigator.platform` 恒为
        //   `"Linux armv8l"`，而我们对外声称是 Windows Chrome —— 页面自己会把这个不一致序列化进请求参数，
        //   风控据此判定「环境被伪装」。
        val platformName = when {
            userAgent.contains("Windows") -> "Win32"
            userAgent.contains("Mac OS X") -> "MacIntel"
            else -> null
        }
        if (platformName != null &&
            WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        ) {
            val platformJs = "(function(){try{Object.defineProperty(navigator,'platform'," +
                "{get:function(){return '$platformName';},configurable:true});}catch(e){}})()"
            WebViewCompat.addDocumentStartJavaScript(webView, platformJs, setOf("*"))
        }
        // 调用方脚本同样必须在页面自身脚本之前跑（否则钩子挂不上已经发生过的请求）
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            extraDocumentStartJs.forEach { script ->
                WebViewCompat.addDocumentStartJavaScript(webView, script, setOf("*"))
            }
        }
        webView.webViewClient = object : WebViewClient() {
            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?,
            ) {
                // 主框架的错误不致命（页面可能自己会重定向），忽略
            }
        }
        try {
            webView.loadUrl(url)
            val deadline = started + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                delay(pollIntervalMs)
                if (webView.evaluate(readyCheckJs) == "true") {
                    return@withContext webView.evaluate(extractJs)
                }
            }
            null
        } finally {
            runCatching { webView.stopLoading() }
            runCatching { (webView.parent as? ViewGroup)?.removeView(webView) }
            runCatching { webView.destroy() }
        }
    }

    /**
     * 把 WebView 的**客户端提示**（`Sec-CH-UA` / `Sec-CH-UA-Mobile` / `Sec-CH-UA-Platform`）
     * 对齐到刚设置的那条 UA。
     *
     * ★ 为什么必须做：Android WebView 默认发出的 client hints 里带着 `"Android WebView"` 品牌、
     *   平台写死 Android。只要用 `WebSettings.userAgentString` 把 UA 改成桌面 Chrome，
     *   服务端就会看到一份**自相矛盾的指纹**，据此判定「不是浏览器环境」。
     * ★ 品牌顺序与版本号取自 UA 里的 Chrome 大版本：client hints 与 UA 的版本不允许冲突。
     */
    private fun WebSettings.alignClientHintsWith(userAgent: String) {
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
     * 执行一段 JS 并等它回调，返回**解码后的**值。
     *
     * ★ 必须带超时：页面若正好在导航，`evaluateJavascript` 的回调可能永远不来。
     * ★ 回调里先判 `isActive`：超时那一轮之后回调才到的话，直接 resume 已取消的续体会抛异常。
     */
    private suspend fun WebView.evaluate(script: String): String? =
        withTimeoutOrNull(3_000L) {
            suspendCancellableCoroutine { cont ->
                evaluateJavascript(script, ValueCallback { value ->
                    if (cont.isActive) cont.resume(value)
                })
            }
        }?.let(::decodeJsonValue)

    /**
     * `evaluateJavascript` 回传的是 **JSON 文本**，不是原始值：JS 返回字符串 `'true'` 时，
     * 回调拿到的是**带引号的 `"true"`**。
     */
    private fun decodeJsonValue(raw: String): String? {
        if (raw == "null") return null
        return runCatching {
            when (val value = org.json.JSONTokener(raw).nextValue()) {
                is String -> value
                JSONObject.NULL -> null
                else -> raw
            }
        }.getOrDefault(raw)
    }
}
