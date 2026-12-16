package com.bacosta.d.box.clip

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.bacosta.d.box.BoxPrefs
import com.bacosta.d.box.MainActivity

/**
 * 后台剪贴板采集。
 *
 * Android 10+ 只允许持有输入焦点的应用读剪贴板，所以要真正「采集手机复制记录」，
 * 必须同时满足两条：
 * 1. 前台服务常驻（系统不会回收进程，粘贴监听持续有效）；
 * 2. root 把 `READ_CLIPBOARD` appop 设成 allow（否则后台读到 null）。
 *
 * 两条都满足时，别的应用复制文字也会进历史。没有 root 时只在前台页面里采集。
 * 关闭服务时页面会把 appop 改回 default，不长期占着权限。
 */
class ClipWatchService : Service() {

    companion object {
        private const val CHANNEL_ID = "clip_watch"
        private const val NOTIFICATION_ID = 0x0B0C

        const val ACTION_START = "com.bacosta.d.box.clip.START"
        const val ACTION_STOP = "com.bacosta.d.box.clip.STOP"

        /** 进程内状态：页面用来看开关是否真的在跑。 */
        @Volatile
        var running: Boolean = false
            private set

        fun start(context: Context) {
            val intent = Intent(context, ClipWatchService::class.java).setAction(ACTION_START)
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, ClipWatchService::class.java).setAction(ACTION_STOP)
            runCatching { context.startService(intent) }
        }
    }

    private var clipboard: ClipboardManager? = null
    private val handler = Handler(Looper.getMainLooper())
    /** 有些 ROM 后台不投递剪贴板变更，补一层 2 秒轮询兜底。 */
    private val poll = object : Runnable {
        override fun run() {
            record()
            handler.postDelayed(this, 2_000)
        }
    }

    private val listener = ClipboardManager.OnPrimaryClipChangedListener {
        record()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            shutdown()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, notification())
        register()
        handler.removeCallbacks(poll)
        handler.postDelayed(poll, 2_000)
        running = true
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacks(poll)
        clipboard?.removePrimaryClipChangedListener(listener)
        super.onDestroy()
    }

    private fun register() {
        val manager = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard = manager
        runCatching { manager.removePrimaryClipChangedListener(listener) }
        manager.addPrimaryClipChangedListener(listener)
    }

    private fun record() {
        val text = runCatching {
            val clip = clipboard?.primaryClip ?: return@runCatching null
            if (clip.itemCount == 0) return@runCatching null
            clip.getItemAt(0).coerceToText(this)?.toString()
        }.getOrNull()
        if (text.isNullOrBlank()) return
        val prefs = BoxPrefs(this)
        val history = prefs.clipHistory
        if (history.firstOrNull() == text) return
        prefs.clipHistory = (listOf(text) + history.filter { it != text }).take(50)
    }

    private fun shutdown() {
        running = false
        handler.removeCallbacks(poll)
        runCatching { clipboard?.removePrimaryClipChangedListener(listener) }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "剪贴板采集",
                NotificationManager.IMPORTANCE_MIN,
            ).apply {
                description = "记录复制过的文字，只保存在本机"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, ClipWatchService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_edit)
            .setContentTitle("剪贴板采集运行中")
            .setContentText("复制文字会记进「剪贴板与文本」，只存本机")
            .setContentIntent(open)
            .addAction(0, "停止", stop)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }
}
