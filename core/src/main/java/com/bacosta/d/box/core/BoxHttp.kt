package com.bacosta.d.box.core

import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 全 App 唯一的 OkHttp 客户端。
 *
 * 之前 `:app` 的 Net、`:app` 的临时邮箱 API、`:parse` 的 ParseHttp
 * 各建了一套 OkHttpClient，三套连接池、三套线程池、三个 DNS 缓存。
 * 同一台设备上开着的应用还各连各的，白白多出握手与 TLS 开销。
 *
 * 收成一处后：
 * - 连接池共享，同一域名连续请求复用同一条 TCP 连接；
 * - 空闲连接与线程数有上限，不会因为多套客户端而翻倍；
 * - 超时基线只有一份，需要特殊超时时用 [withTimeouts] 派生（仍共享连接池）。
 */
object BoxHttp {

    /** 默认超时：连接 15s、读 25s、写 25s。 */
    const val CONNECT_TIMEOUT_MS = 15_000L
    const val READ_TIMEOUT_MS = 25_000L
    const val WRITE_TIMEOUT_MS = 25_000L

    /**
     * 共享客户端。
     *
     * 连接池留 8 条空闲连接（默认 5 条偏紧，壁纸图库一次要拉十几次），
     * 存活 5 分钟。
     */
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .writeTimeout(WRITE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
            .retryOnConnectionFailure(true)
            .build()
    }

    /**
     * 派生一个带自定义超时的客户端。
     *
     * `newBuilder()` 会共享连接池与线程池，只是换掉超时值，
     * 不会因为「派生」而多开一套资源。
     *
     * ★ 派生结果按超时三元组缓存：每次请求都新建一个 OkHttpClient 虽然不占
     *   额外连接池，但每次都要走一遍 Builder 与 `newBuilder()` 的内部拷贝，
     *   高频请求（下载分片、壁纸缩略图）时这笔开销是白花的。
     *   缓存后同一组超时只建一次，之后直接复用。
     */
    private val derived = ConcurrentHashMap<Timeouts, OkHttpClient>()

    /** 超时三元组：作为派生客户端的缓存键。 */
    private data class Timeouts(val connect: Long, val read: Long, val write: Long)

    fun withTimeouts(
        connectMs: Long = CONNECT_TIMEOUT_MS,
        readMs: Long = READ_TIMEOUT_MS,
        writeMs: Long = WRITE_TIMEOUT_MS,
    ): OkHttpClient {
        val key = Timeouts(connectMs, readMs, writeMs)
        derived[key]?.let { return it }
        // 用 computeIfAbsent 而不是 getOrPut：前者在 ConcurrentHashMap 上是原子的，
        // 两个线程同时请求同一组超时时只会建一个客户端。
        return derived.computeIfAbsent(key) { k ->
            client.newBuilder()
                .connectTimeout(k.connect, TimeUnit.MILLISECONDS)
                .readTimeout(k.read, TimeUnit.MILLISECONDS)
                .writeTimeout(k.write, TimeUnit.MILLISECONDS)
                .build()
        }
    }
}
