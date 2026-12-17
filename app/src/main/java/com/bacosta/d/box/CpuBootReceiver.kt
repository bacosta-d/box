package com.bacosta.d.box

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread

/**
 * 开机重放 CPU 调度：BOOT_COMPLETED 后等 20 秒（sysfs 与 vendor 服务就绪）再写一次，
 * 如果用户开了守护就把前台服务也拉起来。
 *
 * 和开机脚本二选一即可：装了 Magisk service.d 脚本的机器脚本会先跑，
 * 这里只是没有脚本时的兜底。
 */
class CpuBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_LOCKED_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return
        val app = context.applicationContext
        if (!CpuSchedule.hasProfile(app)) return
        val thread = HandlerThread("box-cpu-boot").also { it.start() }
        Handler(thread.looper).postDelayed({
            runCatching { CpuSchedule.enforce(app) }
            if (CpuSchedule.prefs(app).getBoolean(CpuSchedule.K_GUARD, false)) {
                CpuGuardService.start(app)
            }
            thread.quitSafely()
        }, 20_000L)
    }
}
