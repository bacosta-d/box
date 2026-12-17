package com.bacosta.d.box

import android.content.Context
import android.content.Intent
import android.content.ComponentName
import android.app.PendingIntent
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

    enum class PinResult { REQUESTED, LEGACY, DYNAMIC_ONLY, FAILED }

    fun intentFor(context: Context, tool: String): Intent =
        Intent(context, MainActivity::class.java)
            .setAction(ACTION_OPEN_TOOL)
            .putExtra(EXTRA_TOOL, tool)

    /** 小部件/PendingIntent 用：需要 NEW_TASK 才能从桌面直接拉起。 */
    fun launchIntentFor(context: Context, tool: String): Intent =
        intentFor(context, tool)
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
                .setActivity(ComponentName(context, MainActivity::class.java))
                .setIcon(Icon.createWithResource(context, R.mipmap.ic_launcher))
                .setIntent(intentFor(context, tool))
                .build()
        }.getOrNull() ?: return PinResult.FAILED

        // 先把快捷方式发布成动态快捷方式：部分桌面在 requestPinShortcut 前
        // 要求这个 id 已存在，否则直接返回 false。
        runCatching {
            if (manager.dynamicShortcuts.none { it.id == id }) {
                manager.addDynamicShortcuts(listOf(info))
            }
        }

        if (manager.isRequestPinShortcutSupported) {
            // 少数 OEM 不接受 null 回调；给一个无接收者的同包广播 PendingIntent。
            val callback = PendingIntent.getBroadcast(
                context,
                0,
                Intent("com.bacosta.d.box.SHORTCUT_PINNED").setPackage(context.packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val requested = runCatching { manager.requestPinShortcut(info, callback.intentSender) }
                .getOrDefault(false)
            if (requested) return PinResult.REQUESTED
        }

        // 一些国产桌面不支持 requestPinShortcut，但仍接受旧的 INSTALL_SHORTCUT
        // 广播；先试这条，用户要的是桌面快捷方式，不是应用长按菜单。
        if (legacyPin(context, tool)) return PinResult.LEGACY

        // 有些桌面不支持 requestPinShortcut，退成动态快捷方式：
        // 长按应用图标仍能进入，不会让用户觉得「点了没反应」。
        val added = runCatching {
            if (manager.dynamicShortcuts.size >= manager.maxShortcutCountPerActivity) {
                val stale = manager.dynamicShortcuts
                    .filter { it.id.startsWith("tool-") && it.id != id }
                if (stale.isNotEmpty()) manager.removeDynamicShortcuts(stale.map { it.id })
            }
            if (manager.dynamicShortcuts.any { it.id == id }) {
                manager.updateShortcuts(listOf(info))
            } else {
                manager.addDynamicShortcuts(listOf(info))
            }
            true
        }.getOrDefault(false)
        return if (added) PinResult.DYNAMIC_ONLY else PinResult.FAILED
    }

    @Suppress("DEPRECATION")
    private fun legacyPin(context: Context, tool: String): Boolean = runCatching {
        val shortcutIntent = intentFor(context, tool)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val add = Intent("com.android.launcher.action.INSTALL_SHORTCUT")
            .putExtra(Intent.EXTRA_SHORTCUT_INTENT, shortcutIntent)
            .putExtra(Intent.EXTRA_SHORTCUT_NAME, tool)
            .putExtra(
                Intent.EXTRA_SHORTCUT_ICON_RESOURCE,
                Intent.ShortcutIconResource.fromContext(context, R.mipmap.ic_launcher),
            )
            .putExtra("duplicate", false)
        context.sendBroadcast(add)
        true
    }.getOrDefault(false)

    private fun shortcutId(tool: String): String =
        "tool-" + tool.hashCode().toUInt().toString(16)
}
