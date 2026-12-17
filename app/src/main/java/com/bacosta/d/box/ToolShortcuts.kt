package com.bacosta.d.box

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon

/**
 * 单个工具的桌面快捷方式。
 *
 * 快捷方式 Intent 不直接携带路由对象，而是带工具标题；MainActivity 启动后
 * 交给 BoxApp 消费，复用工具箱现有的「打开某个工具」通路。
 */
object ToolShortcuts {
    const val ACTION_OPEN_TOOL = "com.bacosta.d.box.action.OPEN_TOOL"
    const val EXTRA_TOOL = "com.bacosta.d.box.extra.TOOL"

    enum class PinResult { REQUESTED, DYNAMIC_ONLY, FAILED }

    fun intentFor(context: Context, tool: String): Intent =
        Intent(context, MainActivity::class.java)
            .setAction(ACTION_OPEN_TOOL)
            .putExtra(EXTRA_TOOL, tool)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    fun pin(context: Context, tool: String): PinResult {
        val manager = runCatching {
            context.getSystemService(ShortcutManager::class.java)
        }.getOrNull() ?: return PinResult.FAILED
        val id = shortcutId(tool)
        val info = runCatching {
            ShortcutInfo.Builder(context, id)
                .setShortLabel(tool)
                .setLongLabel(tool)
                .setIcon(Icon.createWithResource(context, R.mipmap.ic_launcher))
                .setIntent(intentFor(context, tool))
                .build()
        }.getOrNull() ?: return PinResult.FAILED

        if (manager.isRequestPinShortcutSupported) {
            val requested = runCatching { manager.requestPinShortcut(info, null) }
                .getOrDefault(false)
            if (requested) return PinResult.REQUESTED
        }

        // 有些桌面不支持 requestPinShortcut，退成动态快捷方式：
        // 长按应用图标仍能进入，不会让用户觉得「点了没反应」。
        val added = runCatching {
            if (manager.dynamicShortcuts.any { it.id == id }) {
                manager.updateShortcuts(listOf(info))
            } else {
                manager.addDynamicShortcuts(listOf(info))
            }
            true
        }.getOrDefault(false)
        return if (added) PinResult.DYNAMIC_ONLY else PinResult.FAILED
    }

    private fun shortcutId(tool: String): String =
        "tool-" + tool.hashCode().toUInt().toString(16)
}
