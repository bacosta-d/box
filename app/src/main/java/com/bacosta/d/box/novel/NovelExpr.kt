package com.bacosta.d.box.novel

import com.jayway.jsonpath.JsonPath
import java.util.ArrayDeque

/**
 * 书源里的 `{{...}}` / `@js:` 小段表达式求值。
 *
 * 阅读（Legado）用 Rhino 跑任意 JS；这里只实现一个安全的小子集：变量、JSONPath、
 * 字符串字面量、四则运算和几个常见的 result.replace / trim 变换。脚本书源和
 * java.ajax 之类的桥不执行——解析不出来时保留原结果而不是把整章弄丢。
 */
object NovelExpr {

    fun eval(
        expression: String,
        variables: Map<String, String>,
        jsonRoot: Any? = null,
    ): String {
        var expr = expression.trim()
        if (expr.isEmpty()) return ""

        // java.getString('$.xxx') / getString("$.xxx")
        val getString = Regex("""java\.getString\(\s*(['"])(.*?)\1\s*\)""").find(expr)
        if (getString != null) return jsonRead(getString.groupValues[2], jsonRoot)

        if (expr.startsWith("$.") || expr.startsWith("$[")) return jsonRead(expr, jsonRoot)

        // 变量优先，允许 {{key}} / {{page}} / {{@get:x}}
        variables[expr]?.let { return it }

        // 字符串字面量
        if (expr.length >= 2) {
            val first = expr.first()
            if ((first == '\'' || first == '"' || first == '`') && expr.last() == first) {
                return expr.substring(1, expr.length - 1)
                    .replace("\\n", "\n").replace("\\t", "\t").replace("\\'", "'")
            }
        }

        // result.replace(/regex/flags, "repl") 这类对已取到的结果再加工
        val replaceCall = Regex("""replace\(\s*(/.*?/[gimsuy]*|['"]).*""", RegexOption.DOT_MATCHES_ALL).find(expr)
        if (replaceCall != null && expr.startsWith("result.")) {
            return applyJs(expr, variables["result"].orEmpty(), jsonRoot)
        }

        val number = expr.toDoubleOrNull()
        if (number != null) return if (number % 1.0 == 0.0) number.toLong().toString() else number.toString()

        // 四则运算：支持括号、变量与字符串字面量
        return evalArithmetic(expr, variables, jsonRoot) ?: ""
    }

    /** 对规则结果执行受限的 JS 变换；认不出来就原样返回。 */
    fun applyJs(js: String, result: String, jsonRoot: Any? = null): String {
        var code = js.trim()
        if (code.startsWith("@js:", true)) code = code.substring(4).trim()
        if (code.startsWith("<js>") && code.endsWith("</js>")) {
            code = code.removePrefix("<js>").removeSuffix("</js>").trim()
        }
        if (code.isEmpty()) return result
        // `result = xxx;` 这种赋值形式
        val assign = Regex("""^result\s*=\s*([\s\S]+?);?$""").find(code)
        if (assign != null) {
            val rhs = assign.groupValues[1].trim().trimEnd(';')
            val computed = eval(rhs, mapOf("result" to result), jsonRoot)
            if (computed.isNotBlank()) return computed
        }
        var value = result
        var guard = 0
        while (guard++ < 8) {
            val before = value
            // result.replace(/regex/flags, 'repl')
            val regexReplace = Regex(
                """replace\(\s*/(.*?)/([gimsuy]*)\s*,\s*(['"])(.*?)\3\s*\)""",
                RegexOption.DOT_MATCHES_ALL,
            ).find(code)
            if (regexReplace != null) {
                val flags = regexReplace.groupValues[2]
                val re = if (flags.contains('i')) {
                    Regex(regexReplace.groupValues[1], RegexOption.IGNORE_CASE)
                } else {
                    Regex(regexReplace.groupValues[1])
                }
                val replacement = regexReplace.groupValues[4].replace("\\$", "$")
                value = if (flags.contains('g')) re.replace(value, replacement) else re.replaceFirst(value, replacement)
                code = code.replaceRange(regexReplace.range, "")
                continue
            }
            // result.replace('old', 'new')
            val plainReplace = Regex("""replace\(\s*(['"])(.*?)\1\s*,\s*(['"])(.*?)\3\s*\)""").find(code)
            if (plainReplace != null) {
                value = value.replace(plainReplace.groupValues[2], plainReplace.groupValues[4])
                code = code.replaceRange(plainReplace.range, "")
                continue
            }
            if (code.contains("trim()")) {
                value = value.trim()
                code = code.replace("trim()", "")
                continue
            }
            val substring = Regex("""substring\(\s*(-?\d+)\s*(?:,\s*(-?\d+)\s*)?\)""").find(code)
            if (substring != null) {
                val from = substring.groupValues[1].toIntOrNull() ?: 0
                val to = substring.groupValues[2].toIntOrNull()
                val start = if (from < 0) (value.length + from).coerceAtLeast(0) else from.coerceAtMost(value.length)
                val end = to?.let { if (it < 0) (value.length + it).coerceAtLeast(start) else it.coerceAtMost(value.length) }
                    ?: value.length
                value = if (end >= start) value.substring(start, end) else ""
                code = code.replaceRange(substring.range, "")
                continue
            }
            if (value == before) break
        }
        // 简单的表达式，例如 `"https://host/book/" + result`
        if (code.isNotBlank()) {
            val computed = eval(code, mapOf("result" to value), jsonRoot)
            if (computed.isNotBlank() && computed != value) return computed
        }
        return value
    }

    private fun jsonRead(path: String, root: Any?): String {
        if (root == null || path.isBlank()) return ""
        return runCatching {
            when (val v = JsonPath.read<Any?>(root, path)) {
                null -> ""
                is Iterable<*> -> v.joinToString(" ") { flatten(it) }
                is Map<*, *> -> v.values.joinToString(" ") { flatten(it) }
                else -> flatten(v)
            }
        }.getOrDefault("")
    }

    private fun flatten(value: Any?): String = when (value) {
        null -> ""
        is Iterable<*> -> value.joinToString(" ") { flatten(it) }
        is Map<*, *> -> value.values.joinToString(" ") { flatten(it) }
        else -> value.toString()
    }

    /** 极简 shunting-yard：只处理 + - * / % 与括号，数字来自变量或字面量。 */
    private fun evalArithmetic(
        expr: String,
        variables: Map<String, String>,
        jsonRoot: Any?,
    ): String? {
        if (!expr.matches(Regex("""[0-9+\-*/().\s'"\p{L}_$]+"""))) return null
        val output = ArrayDeque<String>()
        val ops = ArrayDeque<String>()
        var i = 0
        var lastWasValue = false
        fun priority(op: String) = when (op) { "+", "-" -> 1; "*", "/", "%" -> 2; else -> 0 }
        fun reduce() {
            if (output.size < 2 || ops.isEmpty()) return
            val op = ops.removeLast()
            val b = output.removeLast()
            val a = output.removeLast()
            output.addLast(applyBinary(a, b, op) ?: return)
        }
        while (i < expr.length) {
            val c = expr[i]
            when {
                c.isWhitespace() -> i++
                c == '(' -> { ops.addLast("("); i++; lastWasValue = false }
                c == ')' -> {
                    while (ops.isNotEmpty() && ops.last() != "(") reduce()
                    if (ops.isEmpty()) return null
                    ops.removeLast(); i++; lastWasValue = true
                }
                c in "+-*/%" -> {
                    while (ops.isNotEmpty() && ops.last() != "(" && priority(ops.last()) >= priority(c.toString())) reduce()
                    ops.addLast(c.toString()); i++; lastWasValue = false
                }
                else -> {
                    val stringLit = if (c == '\'' || c == '"' || c == '`') {
                        val end = expr.indexOf(c, i + 1)
                        if (end < 0) return null
                        val raw = expr.substring(i + 1, end)
                        i = end + 1
                        raw
                    } else {
                        val start = i
                        while (i < expr.length && !expr[i].isWhitespace() && expr[i] !in "+-*/%()") i++
                        if (i == start) return null
                        expr.substring(start, i)
                    }
                    val resolved = when {
                        stringLit.matches(Regex("-?\\d+(\\.\\d+)?")) -> stringLit
                        stringLit.startsWith("$.") || stringLit.startsWith("$[") -> jsonRead(stringLit, jsonRoot)
                        variables.containsKey(stringLit) -> variables.getValue(stringLit)
                        else -> return null
                    }
                    output.addLast(resolved)
                    lastWasValue = true
                }
            }
        }
        if (!lastWasValue) return null
        while (ops.isNotEmpty()) {
            if (ops.last() == "(") return null
            reduce()
        }
        return output.singleOrNull()
    }

    private fun applyBinary(a: String, b: String, op: String): String? {
        if (op == "+") {
            val an = a.toDoubleOrNull()
            val bn = b.toDoubleOrNull()
            if (an != null && bn != null) {
                val n = an + bn
                return if (n % 1.0 == 0.0) n.toLong().toString() else n.toString()
            }
            return a + b
        }
        val an = a.toDoubleOrNull() ?: return null
        val bn = b.toDoubleOrNull() ?: return null
        return when (op) {
            "-" -> an - bn
            "*" -> an * bn
            "/" -> if (bn == 0.0) return null else an / bn
            "%" -> if (bn == 0.0) return null else an % bn
            else -> return null
        }.let { n -> if (n % 1.0 == 0.0) n.toLong().toString() else n.toString() }
    }
}
