package com.bacosta.d.box.dl

import java.io.FileNotFoundException
import java.io.IOException
import kotlin.math.min

/**
 * 下载重试策略（纯函数，便于 JVM 单测）。
 *
 * 网络抖动、CDN 限速、代理超时在移动网络下很常见；原先单个分片一次异常就
 * 取消整个 coroutineScope，表现为「速度掉到 0 / 直接失败」。现在按退避重试，
 * 每次都从 `.partN` 已落盘字节继续，并且可在镜像与源站之间切换地址。
 */
object DownloadRetry {
    /** 单个分片最多尝试几次（含首次）。 */
    const val MAX_CHUNK_ATTEMPTS = 5

    /** 首次探测直链最多尝试几次。 */
    const val MAX_PROBE_ATTEMPTS = 3

    /** 同一地址连续失败几次后切换候选地址（镜像 ↔ 源站 / 刷新过期签名）。 */
    const val FAILURES_BEFORE_SWITCH = 2

    /** 单个任务最多切换几次地址，避免死循环。 */
    const val MAX_URL_SWITCHES = 4

    /** 第 [attempt] 次失败后的等待毫秒数：500 / 1000 / 2000 / 4000 / 6000。 */
    fun backoffMs(attempt: Int): Long =
        min(6_000L, 500L shl (attempt - 1).coerceIn(0, 4))

    /** 哪些 HTTP 状态码值得原址重试。 */
    fun retryableStatus(code: Int): Boolean =
        code == 408 || code == 425 || code == 429 || code in 500..599

    /** 哪些状态码说明签名直链已过期，需要重新解析/换地址。 */
    fun expiredStatus(code: Int): Boolean = code == 403 || code == 410

    /** 网络层的瞬时异常才重试；本地文件错误不重试。 */
    fun isTransient(error: Throwable): Boolean =
        error is IOException && error !is FileNotFoundException
}
