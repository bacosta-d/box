package com.bacosta.d.box

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * CPU 调度守护：前台服务，每 60 秒把保存的调度配置重放一次。
 *
 * 系统自带的 perfd / power HAL 会在息屏、充电、切后台时把 governor 改回默认，
 * 只写一次必被覆盖；这里定时回写，和「开机脚本 + 锁定」一起用才稳。
 */
class CpuGuardService : Service() {

    companion object {
        private const val CH_ID = "box_cpu_guard"
        private const val NOTI_ID = 4102
        private const val INTERVAL_MS = 60_000L

        fun start(context: Context) {
            val intent = Intent(context, CpuGuardService::class.java)
            runCatching { ContextCompat.startForegroundService(context, intent) }
                .onFailure { toast(context, "守护服务启动失败：${it.message ?: it}") }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, CpuGuardService::class.java)) }
        }
    }

    private var thread: HandlerThread? = null
    private var worker: Handler? = null
    @Volatile private var running = false

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            runCatching { if (CpuSchedule.hasProfile(this@CpuGuardService)) CpuSchedule.enforce(this@CpuGuardService) }
            worker?.postDelayed(this, INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        thread = HandlerThread("box-cpu-guard").also { it.start() }
        worker = Handler(thread!!.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTI_ID, buildNotification())
        if (!running) {
            running = true
            worker?.post(tick)
        }
        return START_STICKY
    }

    private fun buildNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CH_ID) == null) {
            val channel = NotificationChannel(CH_ID, "CPU 调度守护", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CH_ID)
            .setContentTitle("CPU 调度守护中")
            .setContentText("每分钟校验一次调速器，被系统改回会自动恢复")
            .setSmallIcon(android.R.drawable.ic_menu_manage)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        running = false
        worker?.removeCallbacksAndMessages(null)
        thread?.quitSafely()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
