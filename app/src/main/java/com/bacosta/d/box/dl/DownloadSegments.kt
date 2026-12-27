package com.bacosta.d.box.dl

import kotlin.math.min

/**
 * 下载分片长度与结束位置。
 *
 * 抽成纯函数，避免下载线程逻辑难以在 JVM 单测里覆盖。
 */
object DownloadSegments {
    fun length(index: Int, total: Long, chunkBytes: Long): Long {
        if (total <= 0L || chunkBytes <= 0L) return -1L
        val start = index.toLong() * chunkBytes
        return min(chunkBytes, total - start)
    }

    fun end(index: Int, total: Long, chunkBytes: Long): Long {
        if (total <= 0L) return -1L
        return min(total - 1L, (index + 1).toLong() * chunkBytes - 1L)
    }
}
