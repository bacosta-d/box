package com.bacosta.d.box.password

import java.text.SimpleDateFormat
import java.util.Locale

/**
 * 密码库的 CSV 编解码（RFC 4180 风格：逗号分隔、双引号包裹、引号内双写转义）。
 *
 * 导出表头固定为 title,username,password,note,isTop,createDate；导入时
 * 除了这套表头，也识别常见的别名（name / login / notes 等）以及中文表头，
 * 没有表头时按同样的列顺序读取。日期写了毫秒时间戳，也接受常见的日期格式。
 */
object PasswordCsv {
    private val HEADER = listOf("title", "username", "password", "note", "isTop", "createDate")

    data class Parsed(val entries: List<PasswordEntry>, val invalid: Int)

    private val titleKeys = setOf("title", "name", "标题", "名称")
    private val userKeys = setOf("username", "user", "userid", "login", "email", "账号", "帐号", "用户名", "登录名")
    private val passKeys = setOf("password", "pass", "passwd", "pwd", "密码")
    private val noteKeys = setOf("note", "notes", "comment", "备注", "说明")
    private val topKeys = setOf("istop", "top", "pinned", "pin", "置顶")
    private val dateKeys = setOf("createdate", "created", "createdat", "date", "创建时间", "时间")

    fun encode(entries: List<PasswordEntry>): String = buildString {
        append(HEADER.joinToString(",")).append('\n')
        for (entry in entries) {
            val fields = listOf(
                entry.title,
                entry.userName,
                entry.password,
                entry.note,
                if (entry.isTop) "1" else "0",
                entry.createDate.toString(),
            )
            append(fields.joinToString(",") { escape(it) }).append('\n')
        }
    }

    fun parse(text: String): Parsed {
        val rows = parseRows(text.removePrefix("\uFEFF"))
            .filter { row -> row.any { it.isNotBlank() } }
        if (rows.isEmpty()) return Parsed(emptyList(), 0)

        val firstNormalized = rows.first().map(::normalizeHeader)
        val hasHeader = firstNormalized.any {
            it in titleKeys || it in userKeys || it in passKeys || it in noteKeys ||
                it in topKeys || it in dateKeys
        }

        val titleIdx: Int
        val userIdx: Int
        val passIdx: Int
        val noteIdx: Int
        val topIdx: Int
        val dateIdx: Int
        val dataRows: List<List<String>>
        if (hasHeader) {
            titleIdx = firstNormalized.indexOfFirst { it in titleKeys }
            userIdx = firstNormalized.indexOfFirst { it in userKeys }
            passIdx = firstNormalized.indexOfFirst { it in passKeys }
            noteIdx = firstNormalized.indexOfFirst { it in noteKeys }
            topIdx = firstNormalized.indexOfFirst { it in topKeys }
            dateIdx = firstNormalized.indexOfFirst { it in dateKeys }
            dataRows = rows.drop(1)
        } else {
            titleIdx = 0
            userIdx = 1
            passIdx = 2
            noteIdx = 3
            topIdx = 4
            dateIdx = 5
            dataRows = rows
        }

        val entries = ArrayList<PasswordEntry>()
        var invalid = 0
        for (row in dataRows) {
            val title = cell(row, titleIdx).trim()
            val userName = cell(row, userIdx).trim()
            val password = cell(row, passIdx)
            val note = cell(row, noteIdx).trim()
            val topRaw = cell(row, topIdx)
            val dateRaw = cell(row, dateIdx)
            if (title.isBlank() && userName.isBlank() && password.isBlank() &&
                note.isBlank() && topRaw.isBlank() && dateRaw.isBlank()
            ) {
                continue
            }
            if (row.size < 2 && title.isBlank()) {
                invalid++
                continue
            }
            entries.add(
                PasswordEntry(
                    createDate = parseDate(dateRaw) ?: System.currentTimeMillis(),
                    title = title.ifBlank { "未命名" },
                    userName = userName,
                    password = password,
                    note = note,
                    isTop = parseBool(topRaw),
                ),
            )
        }
        return Parsed(entries, invalid)
    }

    private fun escape(value: String): String {
        val needsQuote = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' } ||
            value.startsWith(' ') || value.endsWith(' ')
        return if (needsQuote) {
            "\"" + value.replace("\"", "\"\"") + "\""
        } else {
            value
        }
    }

    private fun parseRows(text: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        field.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(c)
                }
            } else {
                when (c) {
                    '"' -> if (field.isEmpty()) inQuotes = true else field.append(c)
                    ',' -> {
                        row.add(field.toString())
                        field.clear()
                    }
                    '\r' -> {
                        if (i + 1 < text.length && text[i + 1] == '\n') i++
                        row.add(field.toString())
                        field.clear()
                        rows.add(row)
                        row = ArrayList()
                    }
                    '\n' -> {
                        row.add(field.toString())
                        field.clear()
                        rows.add(row)
                        row = ArrayList()
                    }
                    else -> field.append(c)
                }
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row.add(field.toString())
            rows.add(row)
        }
        return rows
    }

    private fun cell(row: List<String>, index: Int): String =
        if (index >= 0 && index < row.size) row[index] else ""

    private fun normalizeHeader(value: String): String =
        value.trim().lowercase(Locale.ROOT)
            .replace("_", "")
            .replace("-", "")
            .replace(" ", "")

    private fun parseBool(value: String): Boolean {
        val v = value.trim().lowercase(Locale.ROOT)
        return v in setOf("1", "true", "yes", "y", "是", "置顶", "top", "pinned")
    }

    private fun parseDate(value: String): Long? {
        val v = value.trim()
        if (v.isEmpty()) return null
        val numeric = v.toLongOrNull()
        if (numeric != null) {
            if (numeric <= 0) return null
            return if (numeric < 100_000_000_000L) numeric * 1000 else numeric
        }
        val patterns = listOf(
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd HH:mm",
            "yyyy-MM-dd",
            "yyyy/MM/dd HH:mm:ss",
            "yyyy/MM/dd",
        )
        for (pattern in patterns) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }.parse(v)?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return runCatching { java.time.Instant.parse(v).toEpochMilli() }.getOrNull()
    }
}
