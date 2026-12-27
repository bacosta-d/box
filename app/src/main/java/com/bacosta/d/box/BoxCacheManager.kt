package com.bacosta.d.box

import android.content.Context
import com.bacosta.d.box.core.BoxFormat
import java.io.File

/**
 * 应用自身可清理缓存。
 *
 * 只扫描明确的缓存目录；`filesDir` 里的笔记、密码、下载续传、音乐数据库、
 * 登录状态和数据源配置都不在清理范围内。
 */
data class BoxCacheUsage(
    val name: String,
    val bytes: Long,
    val files: Int,
)

object BoxCacheManager {
    fun scan(context: Context): List<BoxCacheUsage> = targets(context).map { target ->
        val stats = stats(target.file)
        BoxCacheUsage(target.name, stats.first, stats.second)
    }

    fun totalBytes(context: Context): Long = scan(context).sumOf { it.bytes }

    fun clear(context: Context): Long {
        val before = totalBytes(context)
        targets(context).forEach { target -> clearChildren(target.file) }
        return before
    }

    private data class Target(val name: String, val file: File)

    private fun targets(context: Context): List<Target> {
        val app = context.applicationContext
        val candidates = linkedMapOf(
            "应用缓存" to app.cacheDir,
            "外部缓存" to app.externalCacheDir,
            "封面缓存" to File(app.cacheDir, "cover-cache"),
            "壁纸缓存" to File(app.cacheDir, "wallpaper-images"),
            "壁纸图库缓存" to File(app.filesDir, "wallpaper-gallery/cache"),
        )
        return candidates.mapNotNull { (name, file) ->
            file?.takeIf { it.isDirectory && it.canonicalPath != app.filesDir.canonicalPath }
                ?.let { Target(name, it) }
        }
    }

    private fun stats(file: File): Pair<Long, Int> {
        if (!file.exists()) return 0L to 0
        var bytes = 0L
        var count = 0
        file.walkTopDown().forEach { child ->
            if (child.isFile) {
                bytes += runCatching { child.length() }.getOrDefault(0L)
                count++
            }
        }
        return bytes to count
    }

    private fun clearChildren(file: File) {
        if (!file.exists() || !file.isDirectory) return
        file.listFiles()?.forEach { child ->
            runCatching { child.deleteRecursively() }
        }
    }

    fun summary(context: Context): String {
        val rows = scan(context)
        val total = rows.sumOf { it.bytes }
        return if (rows.isEmpty()) "没有缓存目录" else "${rows.size} 类，共 ${BoxFormat.bytes(total)}"
    }

}
