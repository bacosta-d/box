package com.bacosta.d.box.core

/**
 * 版本号比较。
 *
 * 按 `.` 拆数字段比较，`1.10 > 1.9`；比较不了的段按 0 处理，
 * 避免字符串比较产生不符合直觉的新旧关系。
 */
object BoxVersion {
    private val CORE = Regex("[0-9]+")

    fun compare(a: String, b: String): Int {
        val left = parts(a)
        val right = parts(b)
        for (index in 0 until maxOf(left.size, right.size)) {
            val l = left.getOrElse(index) { 0 }
            val r = right.getOrElse(index) { 0 }
            if (l != r) return l - r
        }
        return 0
    }

    private fun parts(version: String): List<Int> =
        CORE.findAll(version.trim().removePrefix("v").substringBefore('-').substringBefore('+'))
            .map { it.value.toIntOrNull() ?: 0 }
            .toList()
}
