package com.bacosta.d.box.core

/** 动态 Shell 参数的白名单校验。 */
object BoxArguments {
    private val PACKAGE = Regex("^[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+$")
    private val COMPONENT = Regex("^[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+/[A-Za-z0-9_$.]+$")
    private val ROLE = Regex("^android\\.app\\.role\\.[A-Z0-9_]+$")
    private val PID = Regex("^[0-9]+$")

    fun packageName(value: String): String? = value.takeIf(PACKAGE::matches)
    fun component(value: String): String? = value.takeIf(COMPONENT::matches)
    fun role(value: String): String? = value.takeIf(ROLE::matches)
    fun pid(value: Int): String? = value.toString().takeIf { value > 0 && PID.matches(it) }
    fun pid(value: Long): String? = value.toString().takeIf { value > 0 && PID.matches(it) }
}
