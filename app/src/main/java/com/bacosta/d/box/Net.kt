package com.bacosta.d.box

import com.bacosta.d.box.core.BoxAgents
import com.bacosta.d.box.core.BoxHttp
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException

/**
 * 统一的 HTTP 客户端。
 *
 * 之前 GitHub / Theme / AppStore / AppUpdate 各写了一份 HttpURLConnection 封装，
 * 超时、UA、错误文案、disconnect 兜底全都各说各话。这里收成一处，
 * 只保留「读文本」和「读 JSON」两种常用形态。
 *
 * 底层用 OkHttp 而不是 HttpURLConnection：前者有连接池与 Keep-Alive，
 * 同一域名连续请求（壁纸图库的分类 → 条目 → 缩略图）能复用同一条 TCP 连接，
 * 省掉每次的握手与 TLS 开销；后者每次都要重建连接。
 *
 * 需要流式读写或自定义连接的（Speed.kt 的测速、AppStore 的图标下载、
 * 下载引擎的分片请求）仍自己拿连接，不走这里。
 */
object Net {

    const val USER_AGENT = BoxAgents.BOX

    /**
     * 表单请求体的 Content-Type。
     *
     * 值与原来 HttpURLConnection 版一致（不带 charset）：
     * 原实现先设调用方给的 Content-Type、再被这里的通用值覆盖，
     * 所以发出去的一直是 `application/x-www-form-urlencoded`。
     * OkHttp 会用 RequestBody 自带的 contentType 覆盖同名请求头，
     * 这里保持同样的最终结果。
     */
    private val FORM_MEDIA_TYPE = "application/x-www-form-urlencoded".toMediaType()

    /**
     * 打开连接并设置通用参数；调用方负责 disconnect。
     *
     * 保留给需要自己读写流的地方（测速、图标下载）。
     */
    fun open(
        url: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 25_000,
        body: String? = null,
        userAgent: String = USER_AGENT,
    ): java.net.HttpURLConnection {
        val connection = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            instanceFollowRedirects = true
            requestMethod = method
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Accept-Encoding", "identity")
            headers.forEach { (key, value) -> setRequestProperty(key, value) }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            }
        }
        if (body != null) {
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        return connection
    }

    /** GET 并返回正文；非 2xx 抛 IOException。 */
    fun getText(
        url: String,
        headers: Map<String, String> = emptyMap(),
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 25_000,
        userAgent: String = USER_AGENT,
    ): String = requestText(
        url = url,
        method = "GET",
        headers = headers,
        connectTimeoutMs = connectTimeoutMs,
        readTimeoutMs = readTimeoutMs,
        userAgent = userAgent,
    )

    /**
     * 任意方法并返回正文；非 2xx 抛 IOException。
     *
     * 请求体按表单编码发出。
     */
    fun requestText(
        url: String,
        method: String = "GET",
        body: String? = null,
        headers: Map<String, String> = emptyMap(),
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 25_000,
        userAgent: String = USER_AGENT,
    ): String {
        val requestBody = body?.toRequestBody(FORM_MEDIA_TYPE)
        return execute(
            url = url,
            method = method,
            body = requestBody,
            headers = headers,
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs,
            userAgent = userAgent,
        )
    }

    /** GET 并把正文当 JSON 解析。 */
    fun getJson(
        url: String,
        headers: Map<String, String> = emptyMap(),
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 25_000,
    ): JSONObject {
        val text = getText(url, headers, connectTimeoutMs, readTimeoutMs)
        return runCatching { JSONObject(text) }.getOrElse { throw IOException("响应不是 JSON") }
    }

    /**
     * 发一次请求并读回正文。
     *
     * 超时按调用点给的值走（不同站点差别很大：壁纸图库要 40 秒，
     * GitHub API 20 秒就够），所以这里不用全局 client 的默认超时，
     * 而是按需派生一个带自定义超时的 client。派生会共享连接池。
     */
    private fun execute(
        url: String,
        method: String,
        body: okhttp3.RequestBody?,
        headers: Map<String, String>,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        userAgent: String,
    ): String {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept-Encoding", "identity")
        headers.forEach { (key, value) -> builder.header(key, value) }
        when (method.uppercase()) {
            "GET" -> builder.get()
            "POST" -> builder.post(body ?: FormBody.Builder().build())
            "HEAD" -> builder.head()
            else -> builder.method(method.uppercase(), body)
        }
        val timed = BoxHttp.withTimeouts(
            connectMs = connectTimeoutMs.toLong(),
            readMs = readTimeoutMs.toLong(),
        )
        return try {
            timed.newCall(builder.build()).execute().use { response ->
                val text = runCatching { response.body?.string().orEmpty() }.getOrDefault("")
                if (!response.isSuccessful) {
                    throw IOException(errorMessage(response.code, text))
                }
                text
            }
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException(e.message ?: e.javaClass.simpleName, e)
        }
    }

    /**
     * 统一的错误文案：优先取 JSON 里的 message 字段，其次取正文开头。
     *
     * 只有正文看着像 JSON 时才去解析：很多接口的错误页是 HTML，
     * 对着几百 KB 的 HTML 跑一次 JSONObject 纯属浪费。
     */
    fun errorMessage(code: Int, body: String): String {
        if (body.isBlank()) return "HTTP $code"
        val trimmed = body.trimStart()
        if (trimmed.startsWith("{")) {
            val message = runCatching { JSONObject(trimmed).optString("message") }.getOrNull().orEmpty()
            if (message.isNotBlank()) return "HTTP $code · $message"
        }
        return "HTTP $code · ${body.take(120)}"
    }
}
