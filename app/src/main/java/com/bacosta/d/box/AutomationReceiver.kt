package com.bacosta.d.box

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 自动化规则的系统事件入口：开机、插拔电源和安装更新后补启服务。
 * 真正的命令执行放到后台线程，避免在广播主线程里等 root 命令导致 ANR。
 */
class AutomationReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        if (!AutomationEngine.isMasterEnabled(app)) return
        val action = intent.action ?: return
        val pending = goAsync()
        Thread {
            try {
                when (action) {
                    Intent.ACTION_BOOT_COMPLETED,
                    Intent.ACTION_LOCKED_BOOT_COMPLETED -> {
                        AutomationEngine.onBoot(app)
                        AutomationService.start(app)
                    }
                    Intent.ACTION_POWER_CONNECTED -> {
                        AutomationEngine.onPowerEvent(app, true)
                        AutomationService.start(app)
                    }
                    Intent.ACTION_POWER_DISCONNECTED -> {
                        AutomationEngine.onPowerEvent(app, false)
                        AutomationService.start(app)
                    }
                    Intent.ACTION_MY_PACKAGE_REPLACED -> AutomationService.start(app)
                }
            } catch (_: Throwable) {
                // 广播入口只负责触发，失败不影响系统
            } finally {
                runCatching { pending.finish() }
            }
        }.start()
    }
}
