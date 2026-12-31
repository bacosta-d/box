package com.bacosta.d.box

import android.content.ComponentName
import android.content.Context
import android.content.Intent

/**
 * 长按快捷开关时打开的系统设置落点。
 *
 * 系统里有些页面没有公开 action（如「无线调试」），只能带 fragment 参数打开二级页；
 * 而 fragment 名与页面在各 ROM 上并不统一，所以落点都备了兜底页：
 * 目标打不开就退到兜底页，不让长按变成没反应。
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

    /**
     * 设置里的二级页：显式打开设置应用的 SubSettings，带上目标 fragment。
     *
     * @param fragment 目标 fragment 的全限定名。
     * @param fallback 二级页不存在时改开的保底页。
     */
    data class SubPage(
        val fragment: String,
        val fallback: QuickToggleTarget,
    ) : QuickToggleTarget {
        override fun candidates(context: Context): List<Intent> {
            val page = if (SettingsFragments.exists(context, fragment)) {
                listOf(
                    Intent()
                        .setComponent(SettingsFragments.subSettingsComponent())
                        .putExtra(SettingsFragments.SHOW_FRAGMENT, fragment)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            } else {
                emptyList()
            }
            return page + fallback.candidates(context)
        }
    }
}

/**
 * 系统设置应用（com.android.settings）里打开二级页要用的常量与探测。
 *
 * 这里的 fragment 名来自 AOSP 的设置应用，HyperOS / MIUI 沿用了同一套命名；
 * 各 ROM 上可能没有，所以每次都先探测再用。
 */
private object SettingsFragments {

    /** 设置应用包名。 */
    private const val SETTINGS_PACKAGE = "com.android.settings"

    /** 设置应用里承载二级页的 Activity。 */
    private const val SUB_SETTINGS_CLASS = "com.android.settings.SubSettings"

    /** 二级页参数名：目标 fragment 的全限定名。 */
    const val SHOW_FRAGMENT = ":settings:show_fragment"

    /** SubSettings 的组件。 */
    fun subSettingsComponent(): ComponentName =
        ComponentName(SETTINGS_PACKAGE, SUB_SETTINGS_CLASS)

    /**
     * 目标 fragment 在这台机器上是否存在。
     *
     * 用设置应用自己的 classloader 找类（只加载不初始化），
     * 找不到就说明这个 ROM 没有这一页，调用方该退回保底页。
     */
    fun exists(context: Context, fragment: String): Boolean = runCatching {
        val settings = context.createPackageContext(
            SETTINGS_PACKAGE,
            Context.CONTEXT_IGNORE_SECURITY,
        )
        Class.forName(fragment, false, settings.classLoader)
        true
    }.getOrDefault(false)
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
