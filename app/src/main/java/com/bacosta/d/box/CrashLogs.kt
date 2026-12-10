package com.bacosta.d.box

import java.util.Locale
import com.bacosta.d.box.core.BoxShell

/**
 * 系统异常 / 崩溃日志的只读采集。
 *
 * 数据源：
 *  - /data/system/dropbox  系统与应用崩溃、ANR、watchdog、wtf 记录（文本）
 *  - /data/tombstones      原生崩溃（tombstone，text 格式）
 *  - logcat -b crash       环形缓冲区里最近一次的 Java 崩溃
 *
 * 只读取，不删除也不改写任何系统文件。
 */
object CrashLogs {

    private const val DROPBOX = "/data/system/dropbox"
    private const val TOMBSTONES = "/data/tombstones"
    const val LOGCAT_ID = "logcat:crash"

    enum class Source(val label: String) {
        Dropbox("dropbox"),
        Tombstone("tombstone"),
        Logcat("logcat"),
    }

    data class Entry(
        val id: String,
        val title: String,
        val rawName: String,
        val timeMs: Long,
        val sizeBytes: Long,
        val source: Source,
    )

    private val INTERESTING = Regex(
        "(crash|anr|wtf|watchdog|tombstone|native_crash|lowmem|strictmode)",
        RegexOption.IGNORE_CASE,
    )

    fun list(): List<Entry> {
        val entries = ArrayList<Entry>(96)
        val cmd = "stat -c '%n|%s|%Y' $DROPBOX/* $TOMBSTONES/* 2>/dev/null"
        val out = Root.exec(cmd, timeoutMs = 15000)
        for (line in out.lineSequence()) {
            val p = line.trim()
            if (p.isEmpty()) continue
            val parts = p.split('|')
            if (parts.size < 3) continue
            val path = parts[0]
            val size = parts[1].toLongOrNull() ?: 0L
            val mtimeSec = parts[2].toLongOrNull() ?: 0L
            val name = path.substringAfterLast('/')
            if (!INTERESTING.containsMatchIn(name)) continue

            val source = if (path.startsWith(TOMBSTONES)) Source.Tombstone else Source.Dropbox
            val fileTime = parseNameTime(name) ?: (mtimeSec * 1000L)
            entries += Entry(
                id = path,
                title = titleOf(name),
                rawName = name,
                timeMs = fileTime,
                sizeBytes = size,
                source = source,
            )
        }

        val logcatSize = Root.exec("logcat -b crash -d 2>/dev/null | wc -c", timeoutMs = 8000)
            .trim().toLongOrNull() ?: 0L
        if (logcatSize > 0) {
            entries += Entry(
                id = LOGCAT_ID,
                title = "崩溃缓冲区",
                rawName = "logcat -b crash",
                timeMs = 0L,
                sizeBytes = logcatSize,
                source = Source.Logcat,
            )
        }
        return entries.sortedWith(
            compareByDescending<Entry> { it.timeMs == 0L }
                .thenByDescending { it.timeMs },
        )
    }

    fun read(entry: Entry, limit: Int = 160_000): String {
        val path = shQuote(entry.id)
        val cmd = when {
            entry.source == Source.Logcat ->
                "logcat -b crash -d -v threadtime 2>/dev/null | head -c $limit"
            // HyperOS 会把旧 dropbox 记录压成 .gz，直接 head 只能拿到二进制。
            entry.id.endsWith(".gz") ->
                "gzip -dc $path 2>/dev/null | head -c $limit"
            else -> "head -c $limit $path 2>/dev/null"
        }
        val text = Root.exec(cmd, timeoutMs = 25000)
        if (text.isBlank()) {
            return if (entry.source == Source.Logcat) {
                "崩溃缓冲区是空的。"
            } else {
                "读不到内容（文件可能已被系统轮转掉，或 root 未授权）。"
            }
        }
        val truncated = text.length >= limit - 16
        return if (truncated) {
            "$text\n\n… 只显示前 ${limit / 1024} KB，完整文件：${entry.id}"
        } else {
            text
        }
    }

    /** dropbox 文件名形如 data_app_crash@1764500000123.txt。 */
    private fun parseNameTime(name: String): Long? {
        val at = name.substringAfterLast('@', "").substringBefore('.')
        if (at.length !in 10..14) return null
        val raw = at.toLongOrNull() ?: return null
        return when {
            at.length >= 13 -> raw
            at.length == 10 -> raw * 1000L
            else -> raw
        }
    }

    private fun titleOf(name: String): String {
        val base = name.substringBefore('@').substringBefore('.').lowercase(Locale.US)
        return when {
            base.contains("watchdog") -> "看门狗超时"
            base.contains("system_server_crash") -> "系统服务崩溃"
            base.contains("system_server_anr") -> "系统服务无响应"
            base.contains("system_server_native_crash") -> "系统服务原生崩溃"
            base.contains("system_app_crash") -> "系统应用崩溃"
            base.contains("system_app_anr") -> "系统应用无响应"
            base.contains("system_app_native_crash") -> "系统应用原生崩溃"
            base.contains("data_app_crash") -> "应用崩溃"
            base.contains("data_app_anr") -> "应用无响应"
            base.contains("data_app_native_crash") -> "应用原生崩溃"
            base.startsWith("tombstone") || base.contains("tombstone") -> "原生崩溃 (tombstone)"
            base.contains("wtf") -> "WTF 记录"
            base.contains("strictmode") -> "StrictMode 违规"
            base.contains("lowmem") -> "低内存记录"
            base.contains("anr") -> "无响应"
            base.contains("crash") -> "崩溃"
            else -> base
        }
    }

    private fun shQuote(s: String): String = BoxShell.quote(s)
}
