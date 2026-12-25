package com.bacosta.d.box

import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismType
import kotlinx.coroutines.delay
import java.util.Random
import kotlin.math.PI
import kotlin.math.sin

enum class NoiseKind(val key: String, val label: String, val desc: String) {
    White("white", "白噪音", "均匀全频，盖住环境杂声"),
    Pink("pink", "粉红噪音", "低频更柔和，适合专注"),
    Brown("brown", "棕噪音", "低沉厚实，像远处瀑布"),
    Rain("rain", "雨声", "细雨落窗，助眠放松"),
    Ocean("ocean", "海浪", "缓慢起伏的潮汐声"),
    Fan("fan", "风扇", "空调风扇的低频嗡鸣"),
    Fire("fire", "篝火", "木柴燃烧与轻脆爆裂"),
}

/**
 * 离线白噪音合成与播放。
 * 不依赖任何音频文件：按预设用噪声滤波实时生成 8 秒循环 PCM，AudioTrack 流式循环播放。
 */
object NoisePlayer {
    private const val SAMPLE_RATE = 44100
    private const val LOOP_SECONDS = 8

    var playing by mutableStateOf(false)
        private set
    var current by mutableStateOf<NoiseKind?>(null)
        private set
    var volume by mutableStateOf(0.7f)
        private set
    var timerMinutes by mutableStateOf(0)
        private set
    var remainingSeconds by mutableStateOf(0)
        private set

    @Volatile private var track: AudioTrack? = null
    @Volatile private var running = false
    private var worker: Thread? = null
    private val main = Handler(Looper.getMainLooper())

    fun play(kind: NoiseKind) {
        stopInternal()
        current = kind
        val pcm = buildPcm(kind)
        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(pcm.size * 2)
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build(),
            )
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track = t
        runCatching { t.setVolume(volume) }
        running = true
        val thread = Thread({
            runCatching {
                t.play()
                while (running) {
                    val written = t.write(pcm, 0, pcm.size, AudioTrack.WRITE_BLOCKING)
                    if (written < 0) break
                }
            }
        }, "box-noise-player").apply { isDaemon = true }
        worker = thread
        thread.start()
        playing = true
    }

    fun toggle(kind: NoiseKind) {
        if (playing && current == kind) pause() else play(kind)
    }

    fun pause() {
        running = false
        val t = track
        track = null
        worker = null
        main.post {
            playing = false
            runCatching { t?.pause() }
            runCatching { t?.flush() }
            runCatching { t?.release() }
        }
    }

    private fun stopInternal() {
        running = false
        val t = track
        track = null
        worker = null
        runCatching { t?.stop() }
        runCatching { t?.release() }
        playing = false
    }

    fun stop() {
        stopInternal()
        current = null
        remainingSeconds = 0
        timerMinutes = 0
    }

    fun setVolumeLevel(v: Float) {
        volume = v.coerceIn(0f, 1f)
        runCatching { track?.setVolume(volume) }
    }

    /** 设置定时关闭（分钟，0 = 不定时）；实际倒计时由页面每秒推进。 */
    fun setTimer(minutes: Int) {
        timerMinutes = minutes
        remainingSeconds = minutes * 60
    }

    fun tickSecond() {
        if (remainingSeconds > 0) {
            remainingSeconds -= 1
            if (remainingSeconds == 0) {
                timerMinutes = 0
                stop()
            }
        }
    }

    private fun buildPcm(kind: NoiseKind): ShortArray {
        val n = SAMPLE_RATE * LOOP_SECONDS
        val out = ShortArray(n)
        val rnd = Random(20261225L + kind.key.hashCode())
        var pink0 = 0.0
        var pink1 = 0.0
        var pink2 = 0.0
        var brown = 0.0
        var low = 0.0
        var drop = 0.0
        var crackle = 0.0
        val twoPi = PI * 2
        for (i in 0 until n) {
            val white = rnd.nextDouble() * 2.0 - 1.0
            pink0 = 0.99765 * pink0 + white * 0.0990460
            pink1 = 0.96300 * pink1 + white * 0.2965164
            pink2 = 0.57000 * pink2 + white * 1.0526913
            val pink = (pink0 + pink1 + pink2 + white * 0.1848) * 0.18
            brown = (brown + 0.02 * white) / 1.02
            val brownNorm = (brown * 3.5).coerceIn(-1.0, 1.0)
            val t = i.toDouble() / SAMPLE_RATE
            var v = when (kind) {
                NoiseKind.White -> white * 0.42
                NoiseKind.Pink -> pink * 0.9
                NoiseKind.Brown -> brownNorm * 0.72
                NoiseKind.Rain -> {
                    low = low * 0.72 + white * 0.28
                    if (rnd.nextDouble() < 0.0009) drop = 0.25 + rnd.nextDouble() * 0.35
                    drop *= 0.996
                    val drizzle = (white - low) * 0.22 + low * 0.42
                    drizzle + drop * sin(twoPi * 1800.0 * t)
                }
                NoiseKind.Ocean -> {
                    val swell = 0.35 + 0.65 * (0.5 + 0.5 * sin(twoPi * t / 8.0 - PI / 2)).let { it * it }
                    brownNorm * 0.8 * swell + pink * 0.12 * swell
                }
                NoiseKind.Fan -> {
                    low = low * 0.90 + white * 0.10
                    low * 0.55 + brownNorm * 0.35 +
                        0.08 * sin(twoPi * 118.0 * t) + 0.04 * sin(twoPi * 59.0 * t)
                }
                NoiseKind.Fire -> {
                    if (rnd.nextDouble() < 0.00035) crackle = 0.5 + rnd.nextDouble() * 0.8
                    crackle *= 0.993
                    brownNorm * 0.28 + pink * 0.22 + crackle * white * 0.5
                }
            }
            // 首尾 80ms 淡入淡出，循环接缝不咔哒
            val fade = (SAMPLE_RATE * 0.08).toInt()
            if (i < fade) v *= i.toDouble() / fade
            if (i >= n - fade) v *= (n - 1 - i).toDouble() / fade
            out[i] = (v.coerceIn(-1.0, 1.0) * 26000.0).toInt().toShort()
        }
        return out
    }
}

@Composable
fun WhiteNoisePage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current

    // 倒计时每 500ms 轮询，避免整页每秒重组两次
    LaunchedEffect(NoisePlayer.playing, NoisePlayer.remainingSeconds) {
        if (NoisePlayer.playing && NoisePlayer.remainingSeconds > 0) {
            delay(1000)
            NoisePlayer.tickSecond()
        }
    }

    PrismScaffold(
        title = "白噪音",
        subtitle = "离线合成 · 助眠 · 专注",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            if (NoisePlayer.playing || NoisePlayer.current != null) {
                PrismBarButton(onClick = { NoisePlayer.stop() }) {
                    MochiLucideIcon(
                        name = "x",
                        contentDescription = "停止",
                        tint = colors.onSurface,
                        size = 22.dp,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 6.dp,
                bottom = 40.dp,
            ),
        ) {
            item {
                val active = NoisePlayer.current
                PrismCard(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    padding = PaddingValues(16.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(colors.primary.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            MochiLucideIcon(
                                name = "waves-vertical",
                                contentDescription = null,
                                tint = colors.primary,
                                size = 28.dp,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = active?.label ?: "选一种声音开始",
                                style = PrismType.Headline,
                                color = colors.onSurface,
                            )
                            Text(
                                text = when {
                                    active == null -> "全部离线生成，无需联网"
                                    NoisePlayer.playing && NoisePlayer.remainingSeconds > 0 -> {
                                        val m = NoisePlayer.remainingSeconds / 60
                                        val s = NoisePlayer.remainingSeconds % 60
                                        "播放中 · 剩余 %02d:%02d".format(m, s)
                                    }
                                    NoisePlayer.playing -> "播放中 · ${active.desc}"
                                    else -> "已暂停"
                                },
                                style = PrismType.Footnote,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        if (active != null) {
                            PrismBarButton(onClick = { NoisePlayer.toggle(active) }) {
                                MochiLucideIcon(
                                    name = if (NoisePlayer.playing) "pause" else "play",
                                    contentDescription = if (NoisePlayer.playing) "暂停" else "播放",
                                    tint = colors.primary,
                                    size = 26.dp,
                                    modifier = Modifier.size(26.dp),
                                )
                            }
                        }
                    }
                    if (active != null) {
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "音量",
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(0.25f to "25", 0.5f to "50", 0.7f to "70", 0.85f to "85", 1f to "100")
                                .forEach { (v, label) ->
                                    PrismChip(
                                        text = label,
                                        selected = kotlin.math.abs(NoisePlayer.volume - v) < 0.05f,
                                        onClick = { NoisePlayer.setVolumeLevel(v) },
                                    )
                                }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "定时关闭",
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(0 to "关", 15 to "15分", 30 to "30分", 60 to "60分").forEach { (min, label) ->
                                PrismChip(
                                    text = label,
                                    selected = NoisePlayer.timerMinutes == min,
                                    onClick = { NoisePlayer.setTimer(min) },
                                )
                            }
                        }
                    }
                }
            }
            item {
                Text(
                    text = "声音列表",
                    style = PrismType.SectionTitle,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(start = 20.dp, top = 18.dp, bottom = 8.dp),
                )
            }
            val kinds = NoiseKind.entries
            for (row in kinds.chunked(2)) {
                item(key = "row_" + row.joinToString { it.key }) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        row.forEach { kind ->
                            val active = NoisePlayer.current == kind
                            PrismCard(
                                modifier = Modifier.weight(1f),
                                padding = PaddingValues(14.dp),
                                fill = if (active) colors.primary.copy(alpha = 0.14f) else null,
                                onClick = { NoisePlayer.toggle(kind) },
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = kind.label,
                                            style = PrismType.BodyEmphasized,
                                            color = if (active) colors.primary else colors.onSurface,
                                        )
                                        Spacer(Modifier.height(3.dp))
                                        Text(
                                            text = kind.desc,
                                            style = PrismType.Caption2,
                                            color = colors.onSurfaceVariant,
                                            maxLines = 2,
                                        )
                                    }
                                    if (active) {
                                        MochiLucideIcon(
                                            name = if (NoisePlayer.playing) "pause" else "play",
                                            contentDescription = null,
                                            tint = colors.primary,
                                            size = 20.dp,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            item {
                Text(
                    text = "所有声音都在本机实时合成，锁屏后继续播放；定时结束会自动停止。",
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp),
                )
            }
        }
    }
}
