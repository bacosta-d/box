package com.bacosta.d.box

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread

/**
 * 开机重放联网控制：iptables 规则重启就清空了，这里按保存的配置重新挂一遍。
 *
 * 等 15 秒再跑：数据口与 WLAN 要有地址之后才出现在 `ip link` 里，
 * 太早挂的话 `-o wlan0` 的那条规则根本建不起来。
 */
class NetControlBootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_LOCKED_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return
        val app = context.applicationContext
        val thread = HandlerThread("box-net-control-boot").also { it.start() }
        Handler(thread.looper).postDelayed({
            runCatching {
                val rules = NetControl.readSaved(app)
                if (rules.isNotEmpty()) {
                    rules.values.forEach { rule ->
                        runCatching {
                            NetControl.apply(app, rule.uid, rule.pkg, rule.wifi, rule.mobile)
                        }
                    }
                }
            }
            thread.quitSafely()
        }, 15_000L)
    }
}
