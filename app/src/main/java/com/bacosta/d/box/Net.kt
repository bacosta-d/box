package com.bacosta.d.box

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * 统一的 HTTP 客户端。
 *
 * 之前 GitHub / Theme / AppStore / AppUpdate 各写了一份 HttpURLConnection 封装，
 * 超时、UA、错误文案、disconnect 兜底全都各说各话。这里收成一处，
 * 只保留「读文本」和「读 JSON」两种常用形态。
 *
 * 需要流式读写或自定义连接的（Speed.kt 的测速、AppStore 的图标下载）
 * 仍用 [open] 自己拿连接，不走这里。
 */
object Net {

    const val USER_AGENT = com.bacosta.d.box.core.BoxAgents.BOX

    /** 打开连接并设置通用参数；调用方负责 disconnect。 */
    fun open(
        url: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 25_000,
        body: String? = null,
        userAgent: String = USER_AGENT,
    ): HttpURLConnection {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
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
    ): String {
        val connection = open(
            url,
            headers = headers,
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs,
            userAgent = userAgent,
        )
        return try {
            val code = connection.responseCode
            val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw IOException(errorMessage(code, body))
            }
            body
        } finally {
            connection.disconnect()
        }
    }

    /**
     * 任意方法并返回正文；非 2xx 抛 IOException。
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
        val connection = open(
            url,
            method = method,
            headers = headers,
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs,
            body = body,
            userAgent = userAgent,
        )
        return try {
            val code = connection.responseCode
            val text = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw IOException(errorMessage(code, text))
            }
            text
        } finally {
            connection.disconnect()
        }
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
     * 统一的错误文案：优先取 JSON 里的 message 字段，其次取正文开头。
     */
    fun errorMessage(code: Int, body: String): String {
        if (body.isBlank()) return "HTTP $code"
        val message = runCatching { JSONObject(body).optString("message") }.getOrNull().orEmpty()
        if (message.isNotBlank()) return "HTTP $code · $message"
        return "HTTP $code · ${body.take(120)}"
    }
}
