package com.bacosta.d.box.novel

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import com.bacosta.d.box.MainActivity
import java.util.Locale

/**
 * 小说朗读的后台服务。
 *
 * 在线引擎先把音频合成到 cacheDir，服务用 MediaPlayer 播放，支持倍速与进度；
 * 系统 TTS 直接朗读文本。通知栏提供播放 / 暂停 / 停止，退出阅读页也继续播。
 */
class NovelReadService : Service() {

    companion object {
        const val ACTION_PLAY = "com.bacosta.d.box.novel.action.PLAY"
        const val ACTION_TOGGLE = "com.bacosta.d.box.novel.action.TOGGLE"
        const val ACTION_STOP = "com.bacosta.d.box.novel.action.STOP"
        const val ACTION_SPEED = "com.bacosta.d.box.novel.action.SPEED"
        const val EXTRA_PATH = "path"
        const val EXTRA_TEXT = "text"
        const val EXTRA_TITLE = "title"
        const val EXTRA_BOOK = "book"
        const val EXTRA_SPEED = "speed"
        private const val CHANNEL_ID = "box_novel_read"
        private const val NOTIFICATION_ID = 9201
    }

    private var player: MediaPlayer? = null
    private var tts: TextToSpeech? = null
    private var ttsText = ""
    private var readText = ""
    /** 按段落朗读（Legado 的做法）：每段一条 utterance，位置写进 id，回调即整段高亮。 */
    private var ttsParagraphs: List<Pair<Int, String>> = emptyList()
    private var ttsIndex = 0
    /** 暂停 / 变速时主动 stop() 也会回调 onDone，这里屏蔽掉，避免服务被自己停掉。 */
    private var suppressDone = false
    private var speed = 1f
    /** TTS 引擎代际：重建引擎后忽略旧引擎的异步回调，避免旧 onDone 把服务停掉。 */
    private var ttsGeneration = 0
    private val handler = Handler(Looper.getMainLooper())
    private var ticking = false
    private val tick = object : Runnable {
        override fun run() {
            player?.let { mp ->
                val pos = mp.currentPosition.toLong()
                val duration = mp.duration.toLong()
                NovelReadPlayer.setProgress(pos, duration)
                if (duration > 0 && readText.isNotBlank()) {
                    val at = ((pos.toFloat() / duration) * readText.length).toInt()
                    val (start, end) = paragraphRange(at)
                    NovelReadPlayer.setHighlight(start, end)
                }
            }
            if (ticking) handler.postDelayed(this, 500)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> {
                speed = intent.getFloatExtra(EXTRA_SPEED, 1f)
                readText = intent.getStringExtra(EXTRA_TEXT).orEmpty()
                runCatching { com.bacosta.d.box.AppPlayer.deactivate() }
                stopCurrent()
                NovelReadPlayer.setSpeedInternal(speed)
                NovelReadPlayer.setPlaying(true)
                NovelReadPlayer.setProgress(0L, 0L)
                val path = intent.getStringExtra(EXTRA_PATH)
                if (!path.isNullOrBlank()) startFile(path) else startTts(intent.getStringExtra(EXTRA_TEXT).orEmpty())
                startForeground(NOTIFICATION_ID, notification())
            }

            ACTION_TOGGLE -> {
                val playing = when {
                    player?.isPlaying == true -> { player?.pause(); false }
                    tts != null -> {
                        suppressDone = true
                        tts?.stop()
                        handler.postDelayed({ suppressDone = false }, 300)
                        false
                    }
                    else -> {
                        when {
                            player != null -> player?.start()
                            tts != null && ttsParagraphs.isNotEmpty() -> speakParagraph(ttsIndex, true)
                            else -> return@onStartCommand START_NOT_STICKY
                        }
                        true
                    }
                }
                NovelReadPlayer.setPlaying(playing)
                startForeground(NOTIFICATION_ID, notification())
            }

            ACTION_SPEED -> {
                speed = intent.getFloatExtra(EXTRA_SPEED, 1f)
                // 系统 TTS 的语速只对下一次 speak 生效，变速时重新朗读当前文本
                if (tts != null && ttsText.isNotBlank()) {
                    restartTtsWithSpeed()
                } else {
                    applySpeed()
                    handler.postDelayed({ applySpeed() }, 120)
                }
                NovelReadPlayer.setSpeedInternal(speed)
                startForeground(NOTIFICATION_ID, notification())
            }

            ACTION_STOP -> {
                stopCurrent()
                NovelReadPlayer.onStopped()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startFile(path: String) {
        player = MediaPlayer().apply {
            setDataSource(path)
            setOnPreparedListener { applySpeed(); start(); startTicker() }
            setOnCompletionListener { NovelReadPlayer.onEnded() }
            prepareAsync()
        }
    }

    private fun startTts(text: String) {
        ttsText = text
        var cursor = 0
        ttsParagraphs = text.split('\n').mapNotNull { line ->
            val start = cursor
            cursor += line.length + 1
            if (line.isBlank()) null else start to line
        }
        if (ttsParagraphs.isEmpty()) {
            NovelReadPlayer.onEnded()
            return
        }
        ttsIndex = 0
        newTtsEngine(0)
    }

    private fun newTtsEngine(startIndex: Int) {
        val generation = ++ttsGeneration
        tts = TextToSpeech(this) { status ->
            // 旧引擎的初始化回调直接丢弃，不让它重新 speak
            if (generation != ttsGeneration) {
                runCatching { tts?.shutdown() }
                return@TextToSpeech
            }
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.CHINA
                // 与 Legado 一致：语速在 speak 前设置
                tts?.setSpeechRate(speed)
                installTtsListener(generation)
                speakParagraph(startIndex, true)
            } else {
                NovelReadPlayer.onEnded()
            }
        }
    }

    private fun installTtsListener(generation: Int) {
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                if (generation != ttsGeneration || utteranceId == null) return
                val (from, to) = paragraphRange(utteranceAt(utteranceId))
                NovelReadPlayer.setHighlight(from, to)
            }
            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                if (generation != ttsGeneration || utteranceId == null) return
                // Legado 的做法：把当前朗读位置归到所在段落，整段变色
                val (from, to) = paragraphRange(utteranceAt(utteranceId) + start)
                NovelReadPlayer.setHighlight(from, to)
            }
            override fun onDone(utteranceId: String?) {
                if (generation != ttsGeneration || suppressDone) return
                val index = utteranceIndex(utteranceId.orEmpty())
                if (index + 1 < ttsParagraphs.size) {
                    handler.post { speakParagraph(index + 1, false) }
                } else {
                    NovelReadPlayer.onEnded()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
            override fun onError(utteranceId: String?) {
                if (generation != ttsGeneration || suppressDone) return
                NovelReadPlayer.onEnded()
            }
        })
    }

    /** Legado 的做法：设新语速 → 停掉旧朗读 → 重建引擎 → 从头 speak。 */
    private fun restartTtsWithSpeed() {
        val text = ttsText
        if (text.isBlank()) return
        suppressDone = true
        runCatching { tts?.setOnUtteranceProgressListener(null) }
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
        ttsGeneration++
        handler.postDelayed({
            // 变速后从当前段落继续，不从头重读
            newTtsEngine(ttsIndex)
            suppressDone = false
        }, 150)
    }

    private fun utteranceId(index: Int): String =
        "novel|$ttsGeneration|$index|${ttsParagraphs.getOrNull(index)?.first ?: 0}"

    private fun utteranceIndex(id: String): Int =
        id.split('|').getOrNull(2)?.toIntOrNull() ?: 0

    private fun utteranceAt(id: String): Int =
        id.split('|').getOrNull(3)?.toIntOrNull() ?: 0

    private fun speakParagraph(index: Int, flush: Boolean) {
        val (_, line) = ttsParagraphs.getOrNull(index) ?: return
        ttsIndex = index
        val mode = if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        tts?.speak(line, mode, null, utteranceId(index))
    }

    private fun applySpeed() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching {
                player?.playbackParams = PlaybackParams().setSpeed(speed).setPitch(1f)
            }
        }
        tts?.setSpeechRate(speed)
    }

    /** 把字符位置映射到它所在段落的起止位置（按换行分段）。 */
    private fun paragraphRange(at: Int): Pair<Int, Int> {
        if (readText.isBlank()) return at to at
        var cursor = 0
        readText.split('\n').forEach { line ->
            val end = cursor + line.length
            if (at in cursor..end) return cursor to end
            cursor = end + 1
        }
        val last = readText.length
        return last.coerceAtMost(at) to last
    }

    private fun startTicker() {
        if (ticking) return
        ticking = true
        handler.postDelayed(tick, 500)
    }

    private fun stopCurrent() {
        ticking = false
        handler.removeCallbacks(tick)
        ttsGeneration++
        NovelReadPlayer.setHighlight(-1, -1)
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "小说朗读", NotificationManager.IMPORTANCE_LOW).apply {
                description = "小说章节后台朗读控制"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        fun action(icon: Int, label: String, act: String): NotificationCompat.Action =
            NotificationCompat.Action.Builder(
                icon,
                label,
                PendingIntent.getService(
                    this, act.hashCode(), Intent(this, NovelReadService::class.java).setAction(act),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            ).build()
        val state = NovelReadPlayer.state.value
        val content = if (state.book.isNotBlank()) "${state.book} · ${state.title}" else state.title.ifBlank { "小说朗读" }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_headset)
            .setContentTitle(if (state.playing) "朗读中" else "已暂停")
            .setContentText(content)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(action(android.R.drawable.ic_media_pause, if (state.playing) "暂停" else "播放", ACTION_TOGGLE))
            .addAction(action(android.R.drawable.ic_delete, "停止", ACTION_STOP))
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopCurrent()
        super.onDestroy()
    }
}
