package com.bacosta.d.box

import android.content.Context
import android.content.Intent

/**
 * 长按快捷开关时打开的系统设置落点。
 *
 * 目前只给「开发者选项」挂了落点：打开开发者选项页。
 */
sealed interface QuickToggleTarget {

    /** 这台机器上可以试的 Intent，按顺序试到第一个打开成功为止。 */
    fun candidates(context: Context): List<Intent>

    /**
     * 系统的设置页：公开 action，直接开。
     *
     * @param actions 同一页面的多个 action（如 MIUI 与 AOSP 命名不同），按顺序试。
     */
    data class Actions(val actions: List<String>) : QuickToggleTarget {
        override fun candidates(context: Context): List<Intent> = actions.map {
            Intent(it).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}

/**
 * 打开快捷开关对应的系统设置页。
 *
 * 依次试落点给出的候选 Intent，第一个打开成功的算数。
 *
 * @return false 表示这台机器打不开（没有该页面或系统拒了），调用方负责提示。
 */
fun openQuickToggleTarget(context: Context, target: QuickToggleTarget): Boolean {
    for (intent in target.candidates(context)) {
        val ok = runCatching { context.startActivity(intent) }.isSuccess
        if (ok) return true
    }
    return false
}
