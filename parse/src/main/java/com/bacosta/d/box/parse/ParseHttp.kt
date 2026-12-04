/*
 * box 解析层 —— 共用 HTTP 小工具。
 *
 * 移植自 YunX（云析）https://github.com/CYQawa/YunX
 * Copyright (C) 2026 CYQawa
 *
 * 本程序是自由软件：你可以按 GNU Affero 通用公共许可证第 3 版重新分发和/或修改它。
 *
 * 与 YunX 的 data/network/video/VideoHttp.kt 同源，剥离了 R.string / AppStrings 依赖。
 */
package com.bacosta.d.box.parse

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject

/**
 * 解析各平台共用的 HTTP 小工具。
 *
 * 把三件容易写错、又每个平台都要做的事收在一处：
 * 1. 统一走 [client]，不要在解析器里 new client；
 * 2. 把 HTTP 状态码翻译成 [ParseException]：403/418/429 是各平台风控的常态，
 *    必须变成「请稍后重试」而不是裸异常或静默失败；
 * 3. 短链展开：抖音/小红书/快手/微博/B站都有 `v.douyin.com` 这类短链。
 */
object ParseHttp {

    /** 桌面 Chrome UA：多数站点的分享页用桌面 UA 返回完整 SSR。 */
    const val UA_CHROME =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/131.0.0.0 Safari/537.36"

    /** iPhone UA：抖音/快手分享页走 iOS UA 返回的 SSR 结构最稳。 */
    const val UA_IPHONE =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 " +
            "(KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1"

    /** 全局 OkHttp 客户端：共享连接池，避免每个解析器各建一套。 */
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(25, java.util.concurrent.TimeUnit.SECONDS)
            .writeTimeout(25, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }

    /** 一次请求的原始响应（需要读 Location / Set-Cookie 时用）。 */
    data class RawResponse(
        val status: Int,
        val body: String,
        val headers: Map<String, String>,
        val finalUrl: String,
    )

    /** 发一次请求。 */
    suspend fun request(
        url: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        body: RequestBody? = null,
        followRedirects: Boolean = true,
    ): RawResponse = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(url).headers(buildHeaders(headers))
        when (method.uppercase()) {
            "GET" -> builder.get()
            "POST" -> builder.post(body ?: FormBody.Builder().build())
            "HEAD" -> builder.head()
            else -> builder.method(method.uppercase(), body)
        }
        val client = client.newBuilder().followRedirects(followRedirects).build()
        val response: Response = try {
            client.newCall(builder.build()).execute()
        } catch (e: IOException) {
            throw ParseException(ParseErrorKind.NETWORK, "请求失败：$url", e)
        }
        response.use {
            RawResponse(
                status = it.code,
                body = runCatching { it.body?.string().orEmpty() }.getOrDefault(""),
                headers = buildMap {
                    it.headers.names().forEach { name -> put(name, it.header(name).orEmpty()) }
                },
                finalUrl = it.request.url.toString(),
            )
        }
    }

    /** 把 Map 转成 OkHttp 的 Headers。 */
    private fun buildHeaders(headers: Map<String, String>): okhttp3.Headers =
        okhttp3.Headers.Builder().apply { headers.forEach { (k, v) -> add(k, v) } }.build()

    /** 断言请求成功；失败按状态码分类抛 [ParseException]。 */
    fun requireSuccess(response: RawResponse, what: String) {
        if (response.status in 200..299) return
        throw when (response.status) {
            // 各平台风控：微博/小红书/抖音都会用这几个码挡匿名请求
            403, 418, 429 -> ParseException(
                ParseErrorKind.BLOCKED,
                "$what 被平台拦截（HTTP ${response.status}），请稍后重试",
            )

            404, 410 -> ParseException(
                ParseErrorKind.NOT_FOUND,
                "$what 不存在或已删除（HTTP ${response.status}）",
            )

            else -> ParseException(
                ParseErrorKind.UNKNOWN,
                "$what 请求失败（HTTP ${response.status}）",
            )
        }
    }

    /** GET 并断言成功，返回响应体文本。 */
    suspend fun getText(
        url: String,
        headers: Map<String, String> = emptyMap(),
        what: String = "请求",
    ): String {
        val response = request(url, headers = headers)
        requireSuccess(response, what)
        return response.body
    }

    /** GET 并断言成功，解析为 JSON 对象。 */
    suspend fun getJson(
        url: String,
        headers: Map<String, String> = emptyMap(),
        what: String = "请求",
    ): JSONObject {
        val text = getText(url, headers, what)
        return runCatching { JSONObject(text) }.getOrElse {
            throw ParseException(ParseErrorKind.UNKNOWN, "$what 返回的不是 JSON", it)
        }
    }

    /** POST 表单并断言成功。 */
    suspend fun postForm(
        url: String,
        form: Map<String, String>,
        headers: Map<String, String> = emptyMap(),
        what: String = "请求",
    ): String {
        val formBody = FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
        val response = request(url, method = "POST", headers = headers, body = formBody)
        requireSuccess(response, what)
        return response.body
    }

    /** POST JSON 并断言成功，返回响应体文本。 */
    suspend fun postJson(
        url: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
        what: String = "请求",
    ): String {
        val mediaType = "application/json; charset=utf-8".toMediaType()
        val response = request(url, method = "POST", headers = headers, body = body.toRequestBody(mediaType))
        requireSuccess(response, what)
        return response.body
    }

    /** 展开短链：只知道一次重定向。拿不到 Location 时返回 null。 */
    suspend fun expandRedirect(
        url: String,
        headers: Map<String, String> = emptyMap(),
    ): String? {
        val response = request(url, headers = headers, followRedirects = false)
        if (response.status in 300..399) {
            return response.headers.entries
                .firstOrNull { it.key.equals("Location", ignoreCase = true) }?.value
        }
        return if (response.finalUrl != url) response.finalUrl else null
    }

    /**
     * 从 HTML 里抠出形如 `window.XXX = {...}</script>` 的内嵌 JSON 文本。
     *
     * 抖音/小红书/快手/AcFun 都是这个套路，差异只在变量名与引号转义。
     */
    fun extractInlineJson(html: String, key: String, stopAt: String = "</script>"): String? {
        val pattern = Regex(
            Regex.escape(key) + """\s*=\s*(.*?)""" + Regex.escape(stopAt),
            RegexOption.DOT_MATCHES_ALL,
        )
        return pattern.find(html)?.groupValues?.getOrNull(1)?.trim()
    }

    /** 把 `\"` 还原成 `"`（AcFun 的内嵌 JSON 会被转义一层）。 */
    fun unescapeQuotes(text: String): String =
        text.replace("\\\"", "\"").replace("\\\\/", "/")

    /**
     * 把解析出的直链归一化成 https —— **必须做，否则明文链会被系统拦下**。
     *
     * 小红书 SSR 里的图片直链是明文 http，box 的 manifest 允许明文但 CDN 同域都有 https，
     * 所以直接升级到 https；协议相对地址（`//host/...`）也一并按 https 补全。
     */
    fun secureUrl(url: String): String = when {
        url.startsWith("//") -> "https:$url"
        url.startsWith("http://") -> "https://" + url.removePrefix("http://")
        else -> url
    }
}
