package com.bacosta.d.box

import android.content.ContentValues
import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.RingtoneManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import com.bacosta.d.box.core.BoxFiles
import com.bacosta.d.box.core.BoxPaths
import com.bacosta.d.box.core.BoxShell
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

internal data class AudioInfo(
    val durationMs: Long,
    val sampleRate: Int,
    val channels: Int,
    val mime: String,
    val bitRate: Int,
)

internal enum class RingKind(val label: String, val settingKey: String, val ringtoneType: Int) {
    Call("来电", "ringtone", RingtoneManager.TYPE_RINGTONE),
    Notification("通知", "notification_sound", RingtoneManager.TYPE_NOTIFICATION),
    Alarm("闹钟", "alarm_alert", RingtoneManager.TYPE_ALARM),
}

internal data class SavedAudio(val displayPath: String, val contentUri: String?)

internal const val SOUND_MODULE_DIR = "/data/adb/modules/box_sound"

/**
 * 铃声工坊的音频处理：读元数据、裁剪（M4A/AAC 转码）、落盘、设为系统铃声与充电音效模块。
 *
 * 裁剪走 MediaCodec 解码到 16-bit PCM 再编码 AAC，兼容 MP3 / FLAC / OGG / M4A 等输入；
 * 未裁剪时直接原样复制源文件。
 */
internal object SoundWorkshop {

    fun inspect(file: File): AudioInfo? = runCatching {
        var duration = 0L
        val mmr = android.media.MediaMetadataRetriever()
        try {
            mmr.setDataSource(file.absolutePath)
            duration = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
        } finally {
            runCatching { mmr.release() }
        }
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            val index = (0 until extractor.trackCount).firstOrNull { i ->
                extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            val fmt = extractor.getTrackFormat(index)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: "audio/*"
            AudioInfo(
                durationMs = duration,
                sampleRate = fmt.intOr(MediaFormat.KEY_SAMPLE_RATE, 44100),
                channels = fmt.intOr(MediaFormat.KEY_CHANNEL_COUNT, 2),
                mime = mime,
                bitRate = fmt.intOr(MediaFormat.KEY_BIT_RATE, 0),
            )
        } finally {
            runCatching { extractor.release() }
        }
    }.getOrNull()

    /** 生成待导出的缓存文件：整段未裁剪就复制原文件，裁剪则转成 m4a。 */
    fun prepareClip(source: File, baseName: String, startMs: Long, endMs: Long, cacheDir: File): File {
        cacheDir.mkdirs()
        val info = inspect(source)
        val duration = info?.durationMs ?: 0L
        val full = startMs <= 0L && (duration <= 0L || endMs >= duration - 30L)
        val safeBase = BoxFiles.sanitizeName(baseName, fallback = "ringtone").substringBeforeLast('.')
            .ifBlank { "ringtone" }
        if (full) {
            val ext = source.extension.lowercase().ifBlank { "m4a" }
            val dst = File(cacheDir, "$safeBase.$ext")
            dst.outputStream().use { out -> source.inputStream().use { it.copyTo(out) } }
            return dst
        }
        val dst = File(
            cacheDir,
            "${safeBase}_${startMs / 1000}-${(endMs / 1000).coerceAtLeast(startMs / 1000 + 1)}.m4a",
        )
        transcodeToM4a(source, startMs, endMs, dst)
        return dst
    }

    /** 用 root 写到统一输出目录并登记媒体库；root 不可用时退回 Music/自用工具箱。 */
    fun saveToOutput(context: Context, clip: File, destDir: String, fileName: String): SavedAudio {
        val safeName = BoxFiles.sanitizeName(fileName, fallback = "ringtone.m4a")
        val mime = BoxFiles.mimeOf(safeName)
        val dir = destDir.trim().trimEnd('/').ifBlank { BoxPaths.sub(context, "ringtones") }
        val target = "$dir/$safeName"
        val out = Root.exec(
            "mkdir -p ${BoxShell.quote(dir)} && cp -f ${BoxShell.quote(clip.absolutePath)} " +
                "${BoxShell.quote(target)} && chown 1023:1023 ${BoxShell.quote(target)} && " +
                "chmod 644 ${BoxShell.quote(target)} && echo OK",
            30_000,
        )
        if (out.lineSequence().any { it.trim() == "OK" }) {
            val uri = scanAudio(context, target, mime)
            return SavedAudio(BoxPaths.displayPath(target), uri?.toString())
        }
        return saveViaMediaStore(context, clip, safeName, mime)
    }

    private fun scanAudio(context: Context, path: String, mime: String): Uri? {
        val latch = CountDownLatch(1)
        val ref = AtomicReference<Uri?>()
        MediaScannerConnection.scanFile(context, arrayOf(path), arrayOf(mime)) { _, uri ->
            ref.set(uri)
            latch.countDown()
        }
        latch.await(6, TimeUnit.SECONDS)
        ref.get()?.let { return it }
        // 扫描回调没给 uri 时，按路径查 MediaStore
        return runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Audio.Media._ID),
                "${MediaStore.Audio.Media.DATA} = ?",
                arrayOf(path),
                null,
            )?.use { c ->
                if (c.moveToFirst()) {
                    android.content.ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        c.getLong(0),
                    )
                } else null
            }
        }.getOrNull()
    }

    private fun saveViaMediaStore(context: Context, clip: File, name: String, mime: String): SavedAudio {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, name)
                put(MediaStore.Audio.Media.MIME_TYPE, mime)
                put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/自用工具箱")
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("系统拒绝创建媒体条目")
            context.contentResolver.openOutputStream(uri)?.use { out ->
                clip.inputStream().use { it.copyTo(out) }
            } ?: error("无法写入媒体库")
            return SavedAudio("Music/自用工具箱/$name", uri.toString())
        }
        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
            "自用工具箱",
        )
        dir.mkdirs()
        val file = File(dir, name)
        file.outputStream().use { out -> clip.inputStream().use { it.copyTo(out) } }
        val uri = scanAudio(context, file.absolutePath, mime)
        return SavedAudio(BoxPaths.displayPath(file.absolutePath), uri?.toString())
    }

    /** 把已落盘的音频设为系统默认铃声；优先 root 写 Settings.System，退路是 RingtoneManager。 */
    fun setAsDefault(context: Context, saved: SavedAudio, kind: RingKind): String {
        val uri = saved.contentUri ?: return "音频还没登记进媒体库，无法设为${kind.label}铃声"
        val out = Root.exec(
            "settings put system ${kind.settingKey} ${BoxShell.quote(uri)}; " +
                "settings get system ${kind.settingKey}",
            15_000,
        )
        val lines = out.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.lastOrNull() == uri || lines.any { it == uri }) {
            return "已设为${kind.label}铃声（${saved.displayPath}）"
        }
        // root 不可用或写入被拒时，若系统授予了修改设置权限，走官方 API
        val canWrite = runCatching { android.provider.Settings.System.canWrite(context) }.getOrDefault(false)
        if (canWrite) {
            val ok = runCatching {
                RingtoneManager.setActualDefaultRingtoneUri(context, kind.ringtoneType, Uri.parse(uri))
            }.isSuccess
            if (ok) return "已设为${kind.label}铃声（${saved.displayPath}）"
        }
        return "设置失败：${out.trim().take(100).ifBlank { "系统拒绝了写入（需要 root 或修改系统设置权限）" }}"
    }

    fun chargingModuleInstalled(): Boolean =
        Root.exec("[ -f $SOUND_MODULE_DIR/module.prop ] && echo 1 || echo 0", 10_000)
            .lineSequence().any { it.trim() == "1" }

    /** 把音频写入 systemless 模块，替换系统充电提示音（重启后生效）。 */
    fun installChargingSound(clip: File): String {
        val cmd = "mkdir -p $SOUND_MODULE_DIR/system/media/audio/ui && " +
            "cp -f ${BoxShell.quote(clip.absolutePath)} " +
            "$SOUND_MODULE_DIR/system/media/audio/ui/ChargingStarted.ogg && " +
            "chmod 755 $SOUND_MODULE_DIR $SOUND_MODULE_DIR/system " +
            "$SOUND_MODULE_DIR/system/media $SOUND_MODULE_DIR/system/media/audio " +
            "$SOUND_MODULE_DIR/system/media/audio/ui && " +
            "chmod 644 $SOUND_MODULE_DIR/system/media/audio/ui/ChargingStarted.ogg && " +
            "printf 'id=box_sound\\nname=box 充电提示音\\ndescription=自定义充电提示音（自用工具箱写入）\\n" +
            "version=1\\nversionCode=1\\nauthor=box\\n' > $SOUND_MODULE_DIR/module.prop && " +
            "chmod 644 $SOUND_MODULE_DIR/module.prop && echo OK"
        val out = Root.exec(cmd, 20_000)
        return if (out.lineSequence().any { it.trim() == "OK" }) {
            "已写入充电提示音模块，重启后生效"
        } else {
            "写入失败：${out.trim().take(100).ifBlank { "需要 root" }}"
        }
    }

    fun removeChargingSound(): String {
        val out = Root.exec("rm -rf $SOUND_MODULE_DIR && echo OK", 15_000)
        return if (out.lineSequence().any { it.trim() == "OK" }) "已移除充电提示音模块，重启后恢复原样"
        else "移除失败：${out.trim().take(100).ifBlank { "需要 root" }}"
    }

    /** 解码到 PCM 再编码 AAC；较简单的两段式实现，兼容性优先。 */
    private fun transcodeToM4a(src: File, startMs: Long, endMs: Long, dst: File) {
        val extractor = MediaExtractor()
        extractor.setDataSource(src.absolutePath)
        val pcm = File.createTempFile("box_pcm_", ".raw", dst.parentFile)
        try {
            val track = (0 until extractor.trackCount).firstOrNull { i ->
                extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("文件里没有音频轨道")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: error("读不到音频编码")
            val info = decodeToPcm(extractor, format, mime, startMs * 1000L, endMs * 1000L, pcm)
            encodePcmToM4a(pcm, info, dst, 192_000)
        } finally {
            runCatching { extractor.release() }
            pcm.delete()
        }
    }

    private data class PcmInfo(val sampleRate: Int, val channels: Int)

    private fun decodeToPcm(
        extractor: MediaExtractor,
        inputFormat: MediaFormat,
        mime: String,
        startUs: Long,
        endUs: Long,
        out: File,
    ): PcmInfo {
        val format = MediaFormat(inputFormat)
        format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
        val decoder = MediaCodec.createDecoderByType(mime)
        var sampleRate = format.intOr(MediaFormat.KEY_SAMPLE_RATE, 44100)
        var channels = format.intOr(MediaFormat.KEY_CHANNEL_COUNT, 2)
        try {
            decoder.configure(format, null, null, 0)
            decoder.start()
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var written = 0L
            val deadline = SystemClock.elapsedRealtime() + 120_000
            out.outputStream().buffered().use { stream ->
                while (!outputDone) {
                    if (SystemClock.elapsedRealtime() > deadline) error("音频解码超时")
                    if (!inputDone) {
                        val inIdx = decoder.dequeueInputBuffer(10_000)
                        if (inIdx >= 0) {
                            val buffer = decoder.getInputBuffer(inIdx)!!
                            buffer.clear()
                            val size = extractor.readSampleData(buffer, 0)
                            val timeUs = extractor.sampleTime
                            if (size < 0 || timeUs < 0 || timeUs >= endUs) {
                                decoder.queueInputBuffer(
                                    inIdx, 0, 0, endUs.coerceAtLeast(0),
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                )
                                inputDone = true
                            } else {
                                decoder.queueInputBuffer(inIdx, 0, size, timeUs, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val outIdx = decoder.dequeueOutputBuffer(bufferInfo, 10_000)
                    when {
                        outIdx >= 0 -> {
                            val buffer = decoder.getOutputBuffer(outIdx)!!
                            if (bufferInfo.size > 0) {
                                if (bufferInfo.presentationTimeUs >= startUs - 12_000L) {
                                    if (bufferInfo.presentationTimeUs >= endUs) {
                                        outputDone = true
                                    } else {
                                        val bytes = ByteArray(bufferInfo.size)
                                        buffer.position(bufferInfo.offset)
                                        buffer.get(bytes)
                                        stream.write(bytes)
                                        written += bytes.size
                                    }
                                }
                            }
                            decoder.releaseOutputBuffer(outIdx, false)
                            if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                                outputDone = true
                            }
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val outFormat = decoder.outputFormat
                            sampleRate = outFormat.intOr(MediaFormat.KEY_SAMPLE_RATE, sampleRate)
                            channels = outFormat.intOr(MediaFormat.KEY_CHANNEL_COUNT, channels)
                            val encoding = outFormat.intOr(
                                MediaFormat.KEY_PCM_ENCODING,
                                AudioFormat.ENCODING_PCM_16BIT,
                            )
                            if (encoding != AudioFormat.ENCODING_PCM_16BIT) {
                                error("解码器输出不是 16-bit PCM（$encoding）")
                            }
                        }
                    }
                }
            }
            if (written <= 0L) error("没有解码出音频数据")
            return PcmInfo(sampleRate, channels.coerceAtLeast(1))
        } finally {
            runCatching { decoder.stop() }
            runCatching { decoder.release() }
        }
    }

    private fun encodePcmToM4a(pcm: File, info: PcmInfo, dst: File, bitRate: Int) {
        val frameBytes = info.channels * 2
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, info.sampleRate, info.channels)
            .apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            }
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val muxer = MediaMuxer(dst.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var muxerStarted = false
        var trackIndex = -1
        try {
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()
            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var totalBytes = 0L
            val deadline = SystemClock.elapsedRealtime() + 120_000
            pcm.inputStream().buffered().use { input ->
                while (!outputDone) {
                    if (SystemClock.elapsedRealtime() > deadline) error("音频编码超时")
                    if (!inputDone) {
                        val inIdx = encoder.dequeueInputBuffer(10_000)
                        if (inIdx >= 0) {
                            val buffer = encoder.getInputBuffer(inIdx)!!
                            buffer.clear()
                            val cap = (buffer.capacity() / frameBytes) * frameBytes
                            val chunk = ByteArray(cap)
                            var read = 0
                            while (read < cap) {
                                val n = input.read(chunk, read, cap - read)
                                if (n <= 0) break
                                read += n
                            }
                            val aligned = (read / frameBytes) * frameBytes
                            val ptsUs = totalBytes * 1_000_000L / (info.sampleRate * frameBytes.toLong())
                            if (aligned > 0) {
                                buffer.put(chunk, 0, aligned)
                                encoder.queueInputBuffer(inIdx, 0, aligned, ptsUs, 0)
                                totalBytes += aligned
                            } else {
                                encoder.queueInputBuffer(
                                    inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                )
                                inputDone = true
                            }
                        }
                    }
                    val outIdx = encoder.dequeueOutputBuffer(bufferInfo, 10_000)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (muxerStarted) error("编码器重复输出格式")
                            trackIndex = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                        outIdx >= 0 -> {
                            val buffer = encoder.getOutputBuffer(outIdx)!!
                            if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                                bufferInfo.size = 0
                            }
                            if (bufferInfo.size > 0 && muxerStarted) {
                                buffer.position(bufferInfo.offset)
                                buffer.limit(bufferInfo.offset + bufferInfo.size)
                                muxer.writeSampleData(trackIndex, buffer, bufferInfo)
                            }
                            encoder.releaseOutputBuffer(outIdx, false)
                            if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                                outputDone = true
                            }
                        }
                    }
                }
            }
            if (!muxerStarted) error("编码器没有输出音频")
        } finally {
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            if (muxerStarted) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }
    }

    private fun MediaFormat.intOr(key: String, def: Int): Int =
        if (containsKey(key)) runCatching { getInteger(key) }.getOrDefault(def) else def
}
