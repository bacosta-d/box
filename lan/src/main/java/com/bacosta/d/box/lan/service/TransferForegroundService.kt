package com.bacosta.d.box.lan.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.bacosta.d.box.lan.R
import com.bacosta.d.box.lan.network.DiscoveryService
import com.bacosta.d.box.lan.transfer.TransferEngine
import com.bacosta.d.box.lan.transfer.TransferStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * 前台常驻服务：保证退到后台/锁屏时仍能持续发现设备并接收文件。
 *
 * 关于前台服务类型（这是曾经导致进程被系统杀掉的原因）：
 * - 旧实现用 dataSync。Android 15（API 35）起 dataSync 在滚动 24 小时内只有
 *   6 小时运行配额，超时后系统回调 Service.onTimeout()，若服务不在时限内退出前台，
 *   系统直接抛 RemoteServiceException$ForegroundServiceDidNotStopInTimeException 杀进程。
 *   本服务是"常驻待命"，必然会撞上该限制。
 * - 现在改用 connectedDevice：语义是"与应用外部设备（这里指局域网对端）保持连接"，
 *   系统不限时，符合本服务的实际用途；onTimeout 仍保留兜底，万一 OEM 额外设限也不会崩。
 */
class TransferForegroundService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var notificationManager: NotificationManager? = null
    private var observeJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 先确保进入前台；失败就不要继续，否则会触发
        // "Context.startForegroundService() did not then call Service.startForeground()" 崩溃
        if (!enterForeground(WAITING_TEXT)) {
            return START_NOT_STICKY
        }
        runCatching { DiscoveryService.get(this).start() }
            .onFailure { Log.e("Mosend", "discovery start failed", it) }
        runCatching { TransferEngine.get().start() }
            .onFailure { Log.e("Mosend", "transfer engine start failed", it) }
        observeTransfers()
        // 生命周期由 LanPage 持有：离开页面即 stopService，不需要系统重启
        return START_NOT_STICKY
    }

    /**
     * 以 connectedDevice 类型进入前台；个别 ROM 若拒绝该类型，退化为按清单声明类型进入前台。
     */
    private fun enterForeground(text: String): Boolean {
        val notification = buildNotification(text)
        val typed = runCatching {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        }
        if (typed.isSuccess) return true
        Log.e("Mosend", "startForeground(connectedDevice) failed, retry without type", typed.exceptionOrNull())

        val legacy = runCatching { startForeground(NOTIFICATION_ID, notification) }
        if (legacy.isSuccess) return true
        Log.e("Mosend", "startForeground failed, stop self", legacy.exceptionOrNull())
        stopSelf()
        return false
    }

    private fun observeTransfers() {
        val store = runCatching { TransferStore.get() }.getOrNull() ?: return
        // onStartCommand 可能被多次调用，先取消旧收集，避免重复 launch
        observeJob?.cancel()
        observeJob = scope.launch {
            store.transfers.collectLatest { list ->
                val active = list.filter { it.isActive }
                val text = if (active.isEmpty()) {
                    WAITING_TEXT
                } else {
                    val total = active.sumOf { it.progress.toDouble() } / active.size
                    "正在传输 ${active.size} 个文件 · ${(total * 100).toInt()}%"
                }
                notificationManager?.notify(NOTIFICATION_ID, buildNotification(text))
            }
        }
    }

    /**
     * Android 15+ 前台服务超时回调。系统回调后必须在数秒内退出前台，
     * 否则抛 ForegroundServiceDidNotStopInTimeException 杀进程。
     * 这里做友好停止，并提示用户重新打开以恢复接收。
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        super.onTimeout(startId, fgsType)
        Log.w("Mosend", "foreground service timeout, fgsType=$fgsType, stopping gracefully")
        runCatching { DiscoveryService.get(this).stop() }
        runCatching { TransferEngine.get().stop() }

        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
        postTimeoutNotice()
    }

    private fun postTimeoutNotice() {
        runCatching {
            val notice = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_notification)
                .setContentTitle("局域网会话已暂停后台接收")
                .setContentText("系统限制了后台运行时长，点按重新打开即可恢复接收")
                .setContentIntent(mainActivityIntent())
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
            notificationManager?.notify(TIMEOUT_NOTIFICATION_ID, notice)
        }.onFailure { Log.e("Mosend", "post timeout notice failed", it) }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "局域网传输服务",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "保持文件传输与设备发现在后台运行"
                setShowBadge(false)
            }
            notificationManager?.createNotificationChannel(channel)
        }
    }

    /** 通知点按回到宿主应用（box）的入口。 */
    private fun mainActivityIntent(): PendingIntent {
        val launch = packageManager.getLaunchIntentForPackage(packageName)
            ?: Intent(Intent.ACTION_MAIN).setPackage(packageName)
        return PendingIntent.getActivity(
            this, 0,
            launch.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun buildNotification(statusText: String?): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_notification)
            .setContentTitle("局域网会话")
            .setContentText(statusText ?: WAITING_TEXT)
            .setContentIntent(mainActivityIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    override fun onDestroy() {
        observeJob?.cancel()
        scope.cancel()
        // 服务退出 = 本次会话结束：发现、接收端口一并关闭
        runCatching { DiscoveryService.get(this).stop() }
        runCatching { TransferEngine.get().stop() }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "ft_foreground"
        private const val NOTIFICATION_ID = 1001
        private const val TIMEOUT_NOTIFICATION_ID = 1002
        private const val WAITING_TEXT = "正在局域网待命，可接收文件"
    }
}
