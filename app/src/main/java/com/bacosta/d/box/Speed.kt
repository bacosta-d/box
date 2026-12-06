package com.bacosta.d.box

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs

/**
 * Cloudflare 官方测速端点（speed.cloudflare.com）。
 *
 * - `__down?bytes=N`  下行，N 字节；`bytes=0` 只做一次往返。
 * - `__up`            上行，POST 数据写多少收多少。
 * - `cdn-cgi/trace`   当前接入点（colo / ip / loc）。
 *
 * 全部走系统网络，开了代理时测到的是代理链路。
 */
object CloudflareSpeed {

    private const val BASE = "https://speed.cloudflare.com"
    private const val UA = com.bacosta.d.box.core.BoxAgents.BOX

    /** 单次请求 25 MB：官方端点对更大的 bytes 会直接 403，够用就分块继续。 */
    private const val CHUNK_BYTES = 25_000_000L
    private const val TICK_MS = 150L

    data class Server(
        val colo: String,
        val ip: String,
        val loc: String,
        val http: String,
        val tls: String,
    )

    data class Latency(val minMs: Double, val jitterMs: Double)

    data class Throughput(val mbps: Double, val bytes: Long, val ms: Long)

    private fun open(
        path: String,
        connectMs: Int = 8000,
        readMs: Int = 12000,
    ): HttpURLConnection =
        (URL(BASE + path).openConnection() as HttpURLConnection).apply {
            connectTimeout = connectMs
            readTimeout = readMs
            useCaches = false
            setRequestProperty("User-Agent", UA)
            setRequestProperty("Cache-Control", "no-store")
        }

    private fun mbps(bytes: Long, ms: Long): Double =
        if (ms <= 0L) 0.0 else bytes * 8.0 / (ms / 1000.0) / 1_000_000.0

    /** HttpURLConnection 在 4xx 时只把 URL 当异常消息，换成人话。 */
    private fun reason(label: String, e: IOException, conn: HttpURLConnection?): String {
        val code = conn?.let { runCatching { it.responseCode }.getOrNull() } ?: 0
        if (code >= 400) return "${label}被拒绝（HTTP $code）"
        val message = e.message.orEmpty()
        if (message.startsWith("http://") || message.startsWith("https://")) {
            return "${label}连接中断，换个时间再试"
        }
        return "${label}失败：${message.ifBlank { e.javaClass.simpleName }}"
    }

    /** 接入点信息；拿不到（网络不通或代理拦截）返回 null，测速仍继续。 */
    suspend fun locate(): Server? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = open("/cdn-cgi/trace")
            val text = try {
                conn.inputStream.bufferedReader().use { it.readText() }
            } finally {
                runCatching { conn.disconnect() }
            }
            val fields = text.lines().mapNotNull { line ->
                val at = line.indexOf('=')
                if (at <= 0) null else line.substring(0, at) to line.substring(at + 1)
            }.toMap()
            Server(
                colo = fields["colo"].orEmpty().ifBlank { "—" },
                ip = fields["ip"].orEmpty().ifBlank { "—" },
                loc = fields["loc"].orEmpty().ifBlank { "—" },
                http = fields["http"].orEmpty().ifBlank { "—" },
                tls = fields["tls"].orEmpty().ifBlank { "—" },
            )
        }.getOrNull()
    }

    /** 空 body 往返；第一次含 DNS 与 TLS 握手，丢弃。 */
    suspend fun latency(samples: Int = 5): Latency = withContext(Dispatchers.IO) {
        val rounds = ArrayList<Double>(samples)
        repeat(samples) {
            val conn = open("/__down?bytes=0", connectMs = 3000, readMs = 3000)
            val start = System.nanoTime()
            var ok = true
            try {
                conn.inputStream.use { stream ->
                    val buffer = ByteArray(512)
                    while (stream.read(buffer) >= 0) Unit
                }
            } catch (e: IOException) {
                ok = false
            } finally {
                runCatching { conn.disconnect() }
            }
            if (ok) rounds += (System.nanoTime() - start) / 1_000_000.0
        }
        if (rounds.isEmpty()) throw IOException("延迟测试全部超时，检查网络后重试")
        val kept = rounds.drop(1).ifEmpty { rounds }
        Latency(
            minMs = kept.minOrNull() ?: 0.0,
            jitterMs = if (kept.size < 2) 0.0 else kept.zipWithNext { a, b -> abs(b - a) }.average(),
        )
    }

    suspend fun download(maxMs: Long = 6000, onTick: (Throughput) -> Unit = {}): Throughput =
        withContext(Dispatchers.IO) {
            val buffer = ByteArray(128 * 1024)
            var total = 0L
            var lastTick = Long.MIN_VALUE
            var conn: HttpURLConnection? = null
            val start = System.currentTimeMillis()
            try {
                while (System.currentTimeMillis() - start < maxMs) {
                    val current = open("/__down?bytes=$CHUNK_BYTES")
                    conn = current
                    var windowClosed = false
                    try {
                        current.connect()
                        current.inputStream.use { stream ->
                            while (true) {
                                val read = stream.read(buffer)
                                if (read <= 0) break
                                total += read
                                val now = System.currentTimeMillis()
                                val elapsed = now - start
                                if (lastTick == Long.MIN_VALUE || now - lastTick >= TICK_MS) {
                                    lastTick = now
                                    onTick(Throughput(mbps(total, elapsed), total, elapsed))
                                }
                                if (elapsed >= maxMs) {
                                    windowClosed = true
                                    break
                                }
                            }
                        }
                    } finally {
                        runCatching { current.disconnect() }
                    }
                    if (windowClosed) break
                }
                val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                Throughput(mbps(total, elapsed), total, elapsed)
            } catch (e: IOException) {
                throw IOException(reason("下行", e, conn), e)
            }
        }

    suspend fun upload(maxMs: Long = 6000, onTick: (Throughput) -> Unit = {}): Throughput =
        withContext(Dispatchers.IO) {
            val conn = open("/__up")
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setChunkedStreamingMode(0)
            conn.setRequestProperty("Content-Type", "application/octet-stream")
            val chunk = ByteArray(128 * 1024) { 0x2A.toByte() }
            var sent = 0L
            var lastTick = Long.MIN_VALUE
            try {
                conn.connect()
                val start = System.currentTimeMillis()
                try {
                    conn.outputStream.use { out ->
                        while (true) {
                            out.write(chunk)
                            sent += chunk.size
                            val now = System.currentTimeMillis()
                            val elapsed = now - start
                            if (lastTick == Long.MIN_VALUE || now - lastTick >= TICK_MS) {
                                lastTick = now
                                onTick(Throughput(mbps(sent, elapsed), sent, elapsed))
                            }
                            if (elapsed >= maxMs) break
                        }
                        out.flush()
                    }
                } catch (e: IOException) {
                    // 写满时间窗后主动断开，chunked 流收尾会抛异常，已发字节仍然有效
                    if (sent == 0L) throw e
                }
                val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                if (sent == 0L) throw IOException("上行没有发出数据")
                Throughput(mbps(sent, elapsed), sent, elapsed)
            } catch (e: IOException) {
                throw IOException(reason("上行", e, conn), e)
            } finally {
                runCatching { conn.disconnect() }
            }
        }
}
