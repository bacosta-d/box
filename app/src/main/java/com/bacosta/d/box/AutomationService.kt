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
 * 自动化规则守护：前台服务，每分钟检查一次电池阈值、充放电状态与每日定时。
 * 没有启用任何规则时也可以关掉总开关停止服务。
 */
class AutomationService : Service() {

    companion object {
        private const val CH_ID = "box_automation"
        private const val NOTI_ID = 4103
        private const val INTERVAL_MS = 60_000L

        fun start(context: Context) {
            val intent = Intent(context, AutomationService::class.java)
            runCatching { ContextCompat.startForegroundService(context, intent) }
                .onFailure { toast(context, "自动化服务启动失败：${it.message ?: it}") }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, AutomationService::class.java)) }
        }
    }

    private var thread: HandlerThread? = null
    private var worker: Handler? = null
    @Volatile
    private var running = false

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            runCatching { AutomationEngine.tick(this@AutomationService) }
            worker?.postDelayed(this, INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        thread = HandlerThread("box-automation").also { it.start() }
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
            val channel = NotificationChannel(
                CH_ID,
                "自动化规则",
                NotificationManager.IMPORTANCE_LOW,
            ).apply { setShowBadge(false) }
            manager.createNotificationChannel(channel)
        }
        val count = AutomationEngine.list(this).count { it.enabled }
        val pi = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CH_ID)
            .setContentTitle("自动化规则运行中")
            .setContentText("$count 条规则启用 · 每分钟检查电量与定时")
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
