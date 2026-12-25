package com.bacosta.d.box

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread

/**
 * 开机 / 应用更新后重放状态栏外观覆盖（RRO fabricate）。
 * fabricate 出来的 overlay 通常会被系统保留，这里只是兜底重新 enable 一次。
 */
class StatusBarBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_LOCKED_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return
        val app = context.applicationContext
        if (!hasCustomStatusBarStyle(app)) return
        val thread = HandlerThread("box-statusbar-boot").also { it.start() }
        Handler(thread.looper).postDelayed({
            runCatching { replayStatusBarOverlays(app) }
            thread.quitSafely()
        }, 12_000L)
    }
}
