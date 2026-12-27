package com.bacosta.d.box.dl

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.bacosta.d.box.GitHub
import com.bacosta.d.box.core.BoxAgents
import com.bacosta.d.box.core.BoxFiles
import com.bacosta.d.box.UpdateVerifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.BufferedInputStream
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

/**
 * 前台下载服务：分片多线程 + 断点续传 + 并发排队。
 * 移植自 ADM-COUI 的 `DownloadService`，两处适配：
 * - 每任务请求头（[DownloadItem.headers]）逐个 set 到连接上——夸克 / UC 的游客
 *   Cookie、视频平台的 Referer / UA 靠它过 CDN 校验；
 * - 默认 UA 用桌面 Chrome（解析直链大多按它放行），任务头可覆盖。
 */
class DownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = mutableMapOf<Long, Job>()
    private val activeSlots = mutableSetOf<Long>()
    private val sinks = mutableMapOf<Long, MediaStoreSink>()
    private val slotLock = Any()
    /** 上一帧活动任务数：从 >0 变 0 时发完成通知。 */
    private var lastActiveCount = 0

    override fun onCreate() {
        super.onCreate()
        DownloadStore.init(applicationContext)
        createChannel()
        scope.launch {
            DownloadStore.items.collect { updateNotification(it) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, buildNotification("准备下载…"))
        when (intent?.action) {
            ACTION_START -> intent.getLongExtra(EXTRA_ID, -1L).takeIf { it > 0 }?.let(::startTask)
            ACTION_STOP -> {
                val id = intent.getLongExtra(EXTRA_ID, -1L)
                jobs[id]?.cancel()
            }
            ACTION_STOP_ALL -> {
                jobs.values.forEach { it.cancel() }
                jobs.clear()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        jobs.values.forEach { it.cancel() }
        scope.cancel()
        super.onDestroy()
    }

    private fun startTask(id: Long) {
        if (jobs[id]?.isActive == true) return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            acquireSlot(id)
            try {
                DownloadStore.update(id) {
                    it.copy(status = DownloadStatus.Downloading, speedBps = 0L, message = null, slots = emptyList())
                }
                download(id)
            } catch (e: CancellationException) {
                sinks.remove(id)?.abort()
                DownloadStore.update(id) {
                    it.copy(status = DownloadStatus.Stopped, speedBps = 0L)
                }
                throw e
            } catch (e: Exception) {
                sinks.remove(id)?.abort()
                DownloadStore.update(id) {
                    it.copy(
                        status = DownloadStatus.Error,
                        speedBps = 0L,
                        message = e.message?.take(160) ?: "未知错误",
                    )
                }
            } finally {
                releaseSlot(id)
            }
        }
        jobs[id] = job
        job.invokeOnCompletion {
            jobs.remove(id)
            maybeStopForeground()
        }
        job.start()
    }

    private suspend fun acquireSlot(id: Long) {
        while (true) {
            val acquired = synchronized(slotLock) {
                if (activeSlots.size < SIMULTANEOUS) {
                    activeSlots.add(id)
                    true
                } else {
                    false
                }
            }
            if (acquired) return
            DownloadStore.update(id, persist = false) {
                it.copy(status = DownloadStatus.Queued, speedBps = 0L)
            }
            delay(250)
        }
    }

    private fun releaseSlot(id: Long) {
        synchronized(slotLock) { activeSlots.remove(id) }
    }

    private suspend fun download(id: Long) {
        var item = DownloadStore.find(id) ?: return
        // 本地来源（content://、file://）：别的 app 的 DownloadManager 下不了
        // content URI（Unknown URL），box 用 ContentResolver 直接读流落盘。
        val uri = runCatching { Uri.parse(item.url) }.getOrNull()
        if (uri?.scheme == "content" || uri?.scheme == "file") {
            downloadLocal(id, item, uri)
            return
        }
        // 先探测：Content-Disposition 和重定向后的最终 URL 往往才是真名，
        // 而调用方给的 URL 可能是 `/export` 这类无扩展名路径。
        // GitHub 资产在「镜像 ↔ 源站」之间自动选通，探测失败就换下一条。
        val urlPool = DownloadUrlPool(id, item)
        val probe = urlPool.probeInitial()
        val resolvedName = resolveFileName(item, probe)

        var requested = File(
            item.path.ifBlank {
                File(DownloadStore.downloadDir(), resolvedName).absolutePath
            },
        )
        if (resolvedName != requested.name) {
            requested = File(requested.parentFile, resolvedName)
        }
        if (resolvedName != item.name || requested.absolutePath != item.path) {
            item = item.copy(name = resolvedName, path = requested.absolutePath)
            DownloadStore.update(id) { it.copy(name = resolvedName, path = requested.absolutePath) }
        }

        // 公共目录（Download/…）走 MediaStore 发布；应用目录直接写。
        // 分片文件始终放在应用 work 目录，重启后仍可续传。
        val sink = if (DownloadDirs.isPublicPath(this, requested.absolutePath)) {
            MediaStoreSink.create(this, requested.parentFile?.absolutePath ?: "/", requested.name)
        } else {
            null
        }
        if (sink != null) sinks[id] = sink
        val workDir = if (sink != null) DownloadStore.workDir() else requested.parentFile ?: DownloadStore.workDir()
        workDir.mkdirs()
        val dest = if (sink != null) File(workDir, requested.name) else requested
        dest.parentFile?.mkdirs()
        val part = { index: Int -> File(dest.parentFile, "${dest.name}.part$index") }

        // 旧的单流文件或预创建的空文件：分片偏移不可信，重来。
        if (dest.exists() && !part(0).exists()) {
            dest.delete()
        }

        val total = probe.total
        // 线程数 / 分片大小：任务里设了就用它，没设就跟随全局（设置 → 下载器）
        val prefs = com.bacosta.d.box.BoxPrefs(this)
        val chunkBytes = if (item.chunkBytes > 0L) item.chunkBytes else prefs.downloadChunkBytes
        val chunkCount = if (total > 0) ((total + chunkBytes - 1) / chunkBytes).toInt() else 1
        // 清掉计划之外的过期分片。
        var stale = chunkCount
        while (part(stale).exists()) {
            part(stale).delete()
            stale++
            if (stale > 4096) break
        }

        val wantedThreads = if (item.threads > 0) item.threads else prefs.downloadThreads
        val threadCount = if (probe.ranges) wantedThreads.coerceIn(1, 128) else 1
        val workers = min(threadCount, chunkCount).coerceAtLeast(1)

        DownloadStore.update(id) {
            it.copy(
                sizeBytes = if (total > 0) total else it.sizeBytes,
                status = DownloadStatus.Downloading,
                slots = slotFills(chunkCount, workers) { i ->
                    part(i).length() / chunkLength(i, total, chunkBytes).coerceAtLeast(1L).toFloat()
                },
            )
        }

        val written = AtomicLong(0)
        val chunkWritten = Array(chunkCount) { AtomicLong(0) }
        for (i in 0 until chunkCount) {
            val expected = chunkLength(i, total, chunkBytes)
            val length = part(i).length()
            written.addAndGet(if (expected > 0) length.coerceAtMost(expected) else length)
        }
        DownloadStore.update(id, persist = false) { it.copy(downloadedBytes = written.get()) }

        // 3 秒滑动窗口：显示的速度是均值，重连与调度抖动不会让数值乱跳。
        val samples = mutableListOf(System.currentTimeMillis() to written.get())
        val progressJob = scope.launch {
            var ticks = 0
            while (isActive) {
                delay(400)
                ticks++
                val nowBytes = written.get()
                val now = System.currentTimeMillis()
                samples.add(now to nowBytes)
                while (samples.size > 2 && now - samples.first().first > SPEED_WINDOW_MS) {
                    samples.removeAt(0)
                }
                val baseline = samples.first()
                val elapsed = (now - baseline.first).coerceAtLeast(1L)
                val speed = ((nowBytes - baseline.second) * 1000L / elapsed).coerceAtLeast(0L)
                val fills = slotFills(chunkCount, workers) { i ->
                    val expected = chunkLength(i, total, chunkBytes)
                    if (expected > 0) {
                        (chunkWritten.getOrElse(i) { 0L }.toFloat() / expected).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                }
                DownloadStore.update(id, persist = false) {
                    it.copy(downloadedBytes = nowBytes, speedBps = speed, slots = fills)
                }
                // 进程被杀时保留一个粗粒度检查点。
                if (ticks % 12 == 0) DownloadStore.persist()
            }
        }

        val onRetry = { attempt: Int ->
            DownloadStore.update(id, persist = false) {
                it.copy(message = "连接中断，自动续传中…（第 $attempt 次）")
            }
        }
        try {
            coroutineScope {
                val next = AtomicInteger(0)
                val tasks = (0 until workers).map {
                    launch {
                        while (true) {
                            val index = next.getAndIncrement()
                            if (index >= chunkCount) break
                            downloadChunk(
                                urlPool = urlPool,
                                headers = item.headers,
                                part = part(index),
                                start = index.toLong() * chunkBytes,
                                end = chunkEnd(index, total, chunkBytes),
                                expected = chunkLength(index, total, chunkBytes),
                                chunked = chunkCount > 1,
                                rangesSupported = probe.ranges,
                                written = written,
                                chunkWritten = chunkWritten[index],
                                onRetry = onRetry,
                            )
                        }
                    }
                }
                tasks.joinAll()
            }
            progressJob.cancelAndJoin()

            merge(dest, part, chunkCount)
            if (sink != null) {
                publishToSink(sink, dest)
                sinks.remove(id)
            }
            val finalSize = if (sink != null) {
                requested.takeIf { it.exists() }?.length() ?: dest.length()
            } else {
                dest.length()
            }
            if (total > 0 && finalSize != total) {
                throw IOException("合并后大小不符：$finalSize/$total")
            }
            item.integrity?.let { integrity ->
                val file = requested.takeIf { it.exists() } ?: dest
                val error = UpdateVerifier.validateApk(
                    context = applicationContext,
                    file = file,
                    expectedSha256 = integrity.sha256,
                    expectedPackage = integrity.packageName,
                    expectedVersion = integrity.versionName,
                )
                if (error != null) {
                    runCatching { file.delete() }
                    throw IOException(error)
                }
            }
            DownloadStore.update(id) {
                it.copy(
                    status = DownloadStatus.Finished,
                    sizeBytes = finalSize,
                    downloadedBytes = finalSize,
                    speedBps = 0L,
                    message = null,
                    slots = List(workers) { 1f },
                )
            }
        } finally {
            progressJob.cancel()
        }
    }

    /**
     * 任务的候选地址池。
     *
     * GitHub 资产自动在「镜像 ↔ 源站」之间互备：镜像卡住或反复超时
     * 时可以切到源站，反之亦然；切换后按 Range 从 `.partN` 续传，不会重头下。
     * 其它任务只有原地址，403/410 时仍能重新探测刷新过期签名。
     */
    private inner class DownloadUrlPool(
        private val taskId: Long,
        private val item: DownloadItem,
    ) {
        private val candidates: List<String> = buildCandidates(item.url)
        private val lock = Mutex()
        private var index = 0
        private var resolved: String = item.url
        private var switches = 0

        val canSwitch: Boolean get() = candidates.size > 1

        private fun buildCandidates(url: String): List<String> {
            val list = mutableListOf<String>()
            fun add(candidate: String) {
                if (candidate.isNotBlank() && candidate !in list) list += candidate
            }
            add(url)
            add(runCatching { GitHub.unmirrored(url) }.getOrDefault(url))
            add(runCatching { GitHub.mirrored(url) }.getOrDefault(url))
            return list
        }

        /** 首轮探测：挨个候选试，直到拿到可用的直链与元信息。 */
        suspend fun probeInitial(): Probe = lock.withLock {
            var last: Exception? = null
            repeat(candidates.size) {
                try {
                    val found = probeWithRetry(candidates[index], item.headers)
                    resolved = found.finalUrl ?: candidates[index]
                    return found
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    last = e
                    index = (index + 1) % candidates.size
                }
            }
            throw last ?: IOException("无法探测下载地址")
        }

        suspend fun current(): String = lock.withLock { resolved }

        /** 当前地址失效时切到下一个候选并重探直链；并发时只推进一次。 */
        suspend fun switchFrom(failed: String): String = lock.withLock {
            if (resolved == failed) {
                if (switches >= DownloadRetry.MAX_URL_SWITCHES) {
                    throw IOException("下载地址多次中断，请重新解析或更换网络")
                }
                switches++
                index = (index + 1) % candidates.size
                resolved = probeWithRetry(candidates[index], item.headers).finalUrl
                    ?: candidates[index]
                DownloadStore.update(taskId, persist = false) {
                    it.copy(message = "正在切换下载通道…")
                }
            }
            resolved
        }
    }

    private suspend fun probeWithRetry(url: String, headers: Map<String, String>): Probe {
        var attempt = 0
        while (true) {
            attempt++
            try {
                return probe(url, headers)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (attempt >= DownloadRetry.MAX_PROBE_ATTEMPTS || !DownloadRetry.isTransient(e)) throw e
                delay(DownloadRetry.backoffMs(attempt))
            }
        }
    }

    private fun probe(url: String, headers: Map<String, String>): Probe {
        val followed = connectFollowing(url, headers, range = "bytes=0-0")
        val connection = followed.connection
        return try {
            val code = connection.responseCode
            val finalUrl = followed.url
            val disposition = connection.getHeaderField("Content-Disposition")
            val contentType = connection.contentType
            if (code == 206) {
                val range = connection.getHeaderField("Content-Range") ?: ""
                val total = range.substringAfter('/', "").toLongOrNull() ?: -1L
                Probe(total, total > 0, finalUrl, disposition, contentType)
            } else if (code in 200..299) {
                Probe(connection.contentLengthLong, false, finalUrl, disposition, contentType)
            } else {
                throw IOException("HTTP $code ${connection.responseMessage ?: ""}".trim())
            }
        } finally {
            connection.disconnect()
        }
    }

    /** 本地 content/file 的元信息：显示名与大小，供命名和进度用。 */
    private data class LocalMeta(val name: String?, val size: Long, val mime: String?)

    private fun localMeta(uri: Uri): LocalMeta {
        if (uri.scheme == "file") {
            val file = uri.path?.let(::File)?.takeIf { it.exists() }
            return LocalMeta(file?.name, file?.length() ?: -1L, null)
        }
        var name: String? = null
        var size = -1L
        runCatching {
            contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null, null, null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val ni = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (ni >= 0 && !cursor.isNull(ni)) name = cursor.getString(ni)
                    val si = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (si >= 0 && !cursor.isNull(si)) size = cursor.getLong(si)
                }
            }
        }
        val mime = runCatching { contentResolver.getType(uri) }.getOrNull()
        return LocalMeta(name, size, mime)
    }

    private fun openLocalInput(uri: Uri) =
        if (uri.scheme == "file") {
            val path = uri.path ?: throw IOException("文件路径为空")
            File(path).inputStream()
        } else {
            contentResolver.openInputStream(uri)
                ?: throw IOException("打不开 content 链接（可能没有读取权限）")
        }

    /**
     * 单流复制：content:// 不支持 Range、没有断点续传，整段读完再落盘。
     * 进度与完成态跟 HTTP 任务一致，仍走同一个「已完成」列表。
     */
    private suspend fun downloadLocal(id: Long, item: DownloadItem, uri: Uri) {
        val meta = localMeta(uri)
        // 自动推导的名字（无扩展名或等于 URL 末段）才用媒体库的显示名覆盖；
        // 用户在编辑器里手动改过的名字要保留。
        val autoNamed = item.name == fileNameFromUrl(item.url) ||
            item.name.substringAfterLast('.', "").isBlank()
        var name = sanitizeFileName(
            if (autoNamed) meta.name?.takeIf { it.isNotBlank() } ?: item.name else item.name,
        )
        if (name.substringAfterLast('.', "").isBlank()) {
            val ext = extensionFromMime(meta.mime) ?: extensionFromQuery(item.url)
            if (!ext.isNullOrBlank()) name = "$name.$ext"
        }

        var requested = File(
            item.path.ifBlank { File(DownloadStore.downloadDir(), name).absolutePath },
        )
        if (name != requested.name) requested = File(requested.parentFile, name)
        if (name != item.name || requested.absolutePath != item.path) {
            DownloadStore.update(id) { it.copy(name = name, path = requested.absolutePath) }
        }

        val sink = if (DownloadDirs.isPublicPath(this, requested.absolutePath)) {
            MediaStoreSink.create(this, requested.parentFile?.absolutePath ?: "/", requested.name)
        } else {
            null
        }
        if (sink != null) sinks[id] = sink
        val workDir = if (sink != null) {
            DownloadStore.workDir()
        } else {
            requested.parentFile ?: DownloadStore.workDir()
        }
        workDir.mkdirs()
        val dest = if (sink != null) File(workDir, requested.name) else requested
        dest.parentFile?.mkdirs()
        val part = File(dest.parentFile, "${dest.name}.part")
        if (part.exists()) part.delete()

        val total = meta.size.takeIf { it > 0 }
        DownloadStore.update(id) {
            it.copy(
                sizeBytes = total ?: it.sizeBytes,
                downloadedBytes = 0L,
                status = DownloadStatus.Downloading,
                speedBps = 0L,
                slots = emptyList(),
                message = null,
            )
        }
        val written = AtomicLong(0)
        val sampleAt = AtomicLong(System.currentTimeMillis())
        val sampleBytes = AtomicLong(0)
        openLocalInput(uri).use { input ->
            BufferedInputStream(input).use { buffered ->
                FileOutputStream(part).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = buffered.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        written.addAndGet(read.toLong())
                        val now = System.currentTimeMillis()
                        val last = sampleAt.get()
                        if (now - last >= 400L) {
                            val speed = (written.get() - sampleBytes.get()) * 1000L /
                                (now - last).coerceAtLeast(1L)
                            sampleAt.set(now)
                            sampleBytes.set(written.get())
                            DownloadStore.update(id, persist = false) {
                                it.copy(downloadedBytes = written.get(), speedBps = speed)
                            }
                        }
                    }
                }
            }
        }
        if (dest.exists()) dest.delete()
        if (!part.renameTo(dest)) {
            part.copyTo(dest, overwrite = true)
            part.delete()
        }
        if (sink != null) {
            sink.publish(dest)
            sinks.remove(id)
        }
        val finalSize = if (sink != null) {
            requested.takeIf { it.exists() }?.length() ?: dest.length()
        } else {
            dest.length()
        }
        DownloadStore.update(id) {
            it.copy(
                status = DownloadStatus.Finished,
                sizeBytes = finalSize,
                downloadedBytes = finalSize,
                speedBps = 0L,
                message = null,
                slots = listOf(1f),
            )
        }
    }

    /** 不可重试的 HTTP 错误（如 404）：继续重试或切通道都没意义。 */
    private class FatalHttpException(message: String) : IOException(message)

    /** 签名直链过期（403/410）：需要重新解析或切换镜像 / 源站。 */
    private class UrlExpiredException(message: String) : IOException(message)

    /**
     * 下载一个分片：失败时保留 `.partN` 已落盘字节并自动重试，不会取消其它分片。
     *
     * 连续失败或签名过期时通过 [DownloadUrlPool] 切换镜像 / 源站，
     * 已完成的其它分片与当前分片的断点都保留，避免「反复重头」。
     */
    private suspend fun downloadChunk(
        urlPool: DownloadUrlPool,
        headers: Map<String, String>,
        part: File,
        start: Long,
        end: Long,
        expected: Long,
        chunked: Boolean,
        rangesSupported: Boolean,
        written: AtomicLong,
        chunkWritten: AtomicLong,
        onRetry: (Int) -> Unit,
    ) {
        if (expected > 0 && part.length() >= expected) {
            if (part.length() > expected) {
                java.io.RandomAccessFile(part, "rw").use { it.setLength(expected) }
            }
            return
        }
        var attempt = 0
        var failuresOnUrl = 0
        var currentUrl = urlPool.current()
        while (true) {
            currentCoroutineContext().ensureActive()
            attempt++
            var connection: HttpURLConnection? = null
            var offset = if (part.exists()) part.length() else 0L
            // 总长未知、或服务器不支持 Range：半截分片无法安全续传，重下这一片。
            if (offset > 0 && (end < 0 || !rangesSupported || offset >= end - start + 1)) {
                if (end < 0 || !rangesSupported) {
                    part.delete()
                    written.addAndGet(-offset)
                    offset = 0
                } else {
                    return
                }
            }
            chunkWritten.set(offset)
            val range = if (rangesSupported) {
                "bytes=${start + offset}-${if (end >= 0) end else ""}"
            } else null

            try {
                val followed = connectFollowing(currentUrl, headers, range)
                connection = followed.connection
                val code = connection.responseCode
                if (code !in 200..299) {
                    val message = "HTTP $code ${connection.responseMessage ?: ""}".trim()
                    if (DownloadRetry.expiredStatus(code)) throw UrlExpiredException(message)
                    if (!DownloadRetry.retryableStatus(code)) throw FatalHttpException(message)
                    throw IOException(message)
                }
                // 服务器忽略了 Range 却返回 200：若长度吻合整份文件，跳过前缀照样续上这一片。
                val fullBody = code == 200 && (offset > 0 || start > 0 || chunked)
                if (fullBody) {
                    val bodyLength = connection.contentLengthLong
                    if (bodyLength <= 0 || expected <= 0 || bodyLength != start + expected) {
                        throw IOException("服务器返回内容异常（HTTP 200，长度 $bodyLength）")
                    }
                }
                if (offset == 0L && part.exists()) part.delete()

                BufferedInputStream(connection.inputStream, BUFFER_SIZE).use { input ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    if (fullBody) {
                        var skip = start + offset
                        while (skip > 0) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer, 0, min(buffer.size.toLong(), skip).toInt())
                            if (read < 0) throw EOFException("响应提前结束")
                            skip -= read
                        }
                    }
                    FileOutputStream(part, offset > 0).use { output ->
                        // 别信服务端真会停在 range 末尾：到分片边界就停。
                        var remaining = if (expected > 0) expected - offset else Long.MAX_VALUE
                        while (remaining > 0) {
                            currentCoroutineContext().ensureActive()
                            val request = min(buffer.size.toLong(), remaining).toInt()
                            val read = input.read(buffer, 0, request)
                            if (read < 0) throw EOFException("连接提前结束")
                            output.write(buffer, 0, read)
                            written.addAndGet(read.toLong())
                            chunkWritten.addAndGet(read.toLong())
                            remaining -= read
                        }
                        output.flush()
                    }
                }
                if (expected > 0 && part.length() != expected) {
                    throw IOException("分片不完整：${part.length()}/$expected")
                }
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is FatalHttpException || !DownloadRetry.isTransient(e)) throw e
                if (attempt >= DownloadRetry.MAX_CHUNK_ATTEMPTS) throw e
                failuresOnUrl++
                if (urlPool.canSwitch &&
                    (e is UrlExpiredException || failuresOnUrl >= DownloadRetry.FAILURES_BEFORE_SWITCH)
                ) {
                    val next = urlPool.switchFrom(currentUrl)
                    failuresOnUrl = 0
                    if (next != currentUrl) {
                        currentUrl = next
                        onRetry(attempt)
                        delay(DownloadRetry.backoffMs(attempt))
                        continue
                    }
                }
                onRetry(attempt)
                delay(DownloadRetry.backoffMs(attempt))
            } finally {
                connection?.disconnect()
            }
        }
    }

    private fun publishToSink(sink: MediaStoreSink, file: File) {
        val out = sink.openOutput()
        if (out != null) {
            java.io.FileInputStream(file).use { input ->
                java.io.FileOutputStream(out.fileDescriptor).use { output ->
                    input.copyTo(output, BUFFER_SIZE)
                    output.flush()
                }
            }
            runCatching { out.close() }
            sink.publish(file)
            file.delete()
        } else {
            sink.publish(file)
        }
    }

    /** 把固定分片归并成 [segments] 根进度条（每条连接一根）。 */
    private fun slotFills(chunkCount: Int, segments: Int, fillOf: (Int) -> Float): List<Float> {
        if (chunkCount <= 0) return emptyList()
        val bars = segments.coerceIn(1, chunkCount)
        return List(bars) { index ->
            val from = index * chunkCount / bars
            val to = ((index + 1) * chunkCount + bars - 1) / bars
            if (to <= from) {
                fillOf(from.coerceAtMost(chunkCount - 1)).coerceIn(0f, 1f)
            } else {
                (from until min(to, chunkCount)).map { fillOf(it) }.average().toFloat().coerceIn(0f, 1f)
            }
        }
    }

    /**
     * 先归并到临时文件再原子替换目标，最后才删分片。
     * 归并途中进程被杀时分片仍然完整，下次续传直接重新归并，不会整包重下。
     */
    private fun merge(dest: File, part: (Int) -> File, chunkCount: Int) {
        val temp = File(dest.parentFile, "${dest.name}.merging")
        try {
            FileOutputStream(temp, false).use { output ->
                for (i in 0 until chunkCount) {
                    part(i).inputStream().use { it.copyTo(output, BUFFER_SIZE) }
                }
            }
            if (dest.exists() && !dest.delete()) throw IOException("无法覆盖目标文件")
            if (!temp.renameTo(dest)) {
                temp.copyTo(dest, overwrite = true)
                temp.delete()
            }
        } finally {
            runCatching { temp.delete() }
        }
        for (i in 0 until chunkCount) part(i).delete()
    }

    private fun chunkLength(index: Int, total: Long, chunkBytes: Long): Long {
        return DownloadSegments.length(index, total, chunkBytes)
    }

    private fun chunkEnd(index: Int, total: Long, chunkBytes: Long): Long {
        return DownloadSegments.end(index, total, chunkBytes)
    }

    private fun open(url: String, headers: Map<String, String>): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            // 读超时短一点：CDN 卡住时尽快断开并换通道续传，而不是干等
            readTimeout = 15_000
            // 跳转自己跟：vivo / 应用汇 都会 302 到 `http://` 的 CDN，
            // HttpURLConnection 遇到跨协议跳转不会跟，只会把 302 原样返回。
            instanceFollowRedirects = false
            requestMethod = "GET"
            setRequestProperty("User-Agent", DEFAULT_UA)
            setRequestProperty("Accept-Encoding", "identity")
            headers.forEach { (key, value) ->
                if (value.isNotBlank()) setRequestProperty(key, value)
            }
        }

    /** 一次「跟到终点」的连接：最终 URL + 已连上的连接。 */
    private data class Followed(val url: String, val connection: HttpURLConnection)

    /**
     * 跟随 3xx 取到真正的下载地址（含 http↔https 跨协议），最多 [MAX_REDIRECTS] 跳。
     *
     * 302 的 Location 可能是相对路径，也可能是另一个协议；每次重发都带上原请求头
     * （UA、Referer、Cookie、Range），否则 CDN 会 403 或忽略断点续传。
     */
    private fun connectFollowing(
        url: String,
        headers: Map<String, String>,
        range: String? = null,
    ): Followed {
        var current = url
        repeat(MAX_REDIRECTS + 1) {
            val connection = open(current, headers)
            range?.let { connection.setRequestProperty("Range", it) }
            val code = connection.responseCode
            val location = connection.getHeaderField("Location")
            if (code in 300..399 && !location.isNullOrBlank()) {
                runCatching { connection.disconnect() }
                current = runCatching { URL(URL(current), location).toString() }
                    .getOrElse { throw IOException("重定向地址无效：$location") }
                return@repeat
            }
            return Followed(current, connection)
        }
        throw IOException("重定向次数过多（> $MAX_REDIRECTS）")
    }

    private fun maybeStopForeground() {
        Handler(Looper.getMainLooper()).post {
            if (jobs.values.none { it.isActive }) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "下载", NotificationManager.IMPORTANCE_LOW).apply {
                description = "box 下载进度与完成通知"
                setShowBadge(false)
            },
        )
    }

    private fun buildNotification(text: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("box")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

    /** ADM 式进度通知：单任务带进度条（setProgress），多任务只显示汇总。 */
    private fun buildProgressNotification(text: String, progress: Int): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("box 下载中")
            .setContentText(text)
            .setProgress(100, progress, progress < 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

    /** 下载完成通知：点按进下载中心。 */
    private fun buildDoneNotification(text: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("box")
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(doneIntent())
            .build()

    private fun doneIntent(): android.app.PendingIntent =
        android.app.PendingIntent.getActivity(
            this,
            0,
            packageManager.getLaunchIntentForPackage(packageName),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
        )

    private fun updateNotification(items: List<DownloadItem>) {
        val active = items.filter { it.status == DownloadStatus.Downloading }
        val manager = getSystemService(NotificationManager::class.java)
        if (active.isEmpty()) {
            // 全部完成 / 暂停时收掉进度通知；刚有任务从下载态转出时给一条完成通知。
            val justFinished = items.filter { it.status == DownloadStatus.Finished }
            if (lastActiveCount > 0 && justFinished.isNotEmpty()) {
                val done = if (justFinished.size == 1) {
                    "${justFinished.first().name} 下载完成"
                } else {
                    "${justFinished.size} 个任务下载完成"
                }
                runCatching { manager.notify(NOTIFICATION_DONE_ID, buildDoneNotification(done)) }
            }
            lastActiveCount = 0
            runCatching { manager.cancel(NOTIFICATION_ID) }
            return
        }
        lastActiveCount = active.size
        val speed = active.sumOf { it.speedBps }
        val notification = if (active.size == 1) {
            val item = active.first()
            val text = "${item.name} · ${formatSpeed(speed)}"
            buildProgressNotification(text, (item.progress * 100).toInt())
        } else {
            val totalBytes = active.sumOf { it.downloadedBytes }.toFloat()
            val totalSize = active.sumOf { it.sizeBytes }.toFloat()
            val pct = if (totalSize > 0f) (totalBytes / totalSize * 100).toInt() else -1
            buildProgressNotification("${active.size} 个任务 · ${formatSpeed(speed)}", pct)
        }
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    private data class Probe(
        val total: Long,
        val ranges: Boolean,
        val finalUrl: String?,
        val contentDisposition: String?,
        val contentType: String?,
    )

    /** 选最好的文件名：Content-Disposition → 重定向后的 URL → 原名。 */
    private fun resolveFileName(item: DownloadItem, probe: Probe): String {
        val fromHeader = probe.contentDisposition?.let(::nameFromDisposition)
        val fromFinalUrl = probe.finalUrl?.let(::fileNameFromUrl)
        var name = sanitizeFileName(fromHeader ?: fromFinalUrl ?: item.name)
        if (name.substringAfterLast('.', "").isBlank()) {
            val extension = extensionFromMime(probe.contentType)
                ?: extensionFromQuery(item.url)
            if (!extension.isNullOrBlank()) name = "$name.$extension"
        }
        val autoNamed = item.name == fileNameFromUrl(item.url) ||
            item.name.substringAfterLast('.', "").isBlank()
        return if (autoNamed) name else item.name
    }

    /** MIME → 扩展名，补上 Android MimeTypeMap 缺的常见类型。 */
    private fun extensionFromMime(contentType: String?): String? {
        val mime = contentType?.substringBefore(';')?.trim()?.lowercase() ?: return null
        return when (mime) {
            "text/markdown", "text/x-markdown" -> "md"
            "application/json" -> "json"
            "text/csv" -> "csv"
            "application/xml", "text/xml" -> "xml"
            "application/vnd.android.package-archive" -> "apk"
            "application/zip" -> "zip"
            else -> android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
        }
    }

    /** 部分导出端点把真实格式放在 `?format=md|json|csv`，没有 header。 */
    private fun extensionFromQuery(url: String): String? {
        val format = runCatching {
            android.net.Uri.parse(url).getQueryParameter("format")
        }.getOrNull()?.lowercase()
        return format?.takeIf { it.matches(FORMAT_EXT) }
    }

    private fun nameFromDisposition(header: String): String? {
        val star = DISPOSITION_STAR.find(header)?.groupValues?.get(1)?.trim()?.trim('"')
        if (!star.isNullOrBlank()) {
            val parts = star.split('\'', limit = 3)
            val value = if (parts.size == 3) parts[2] else star
            return runCatching { java.net.URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
        }
        val plain = DISPOSITION_PLAIN.find(header) ?: return null
        val value = (plain.groupValues.getOrNull(2)?.takeIf { it.isNotBlank() }
            ?: plain.groupValues.getOrNull(1) ?: return null).trim().trim('"')
        return runCatching { java.net.URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
    }

    private fun sanitizeFileName(raw: String): String = BoxFiles.sanitizeName(raw)

    companion object {
        private const val CHANNEL_ID = "box_downloads"
        private const val NOTIFICATION_ID = 9100
        private const val NOTIFICATION_DONE_ID = 9101
        private const val ACTION_START = "com.bacosta.d.box.dl.action.START"
        private const val ACTION_STOP = "com.bacosta.d.box.dl.action.STOP"
        private const val ACTION_STOP_ALL = "com.bacosta.d.box.dl.action.STOP_ALL"
        private const val EXTRA_ID = "task_id"
        private const val BUFFER_SIZE = 64 * 1024
        private const val SPEED_WINDOW_MS = 3_000L

        /** 下载地址最多跟几跳 302（vivo 是源站 → CDN 一跳，留余量）。 */
        private const val MAX_REDIRECTS = 6

        /** 并发任务数与单任务线程数（与 ADM 默认一致）。 */
        private const val SIMULTANEOUS = 3

        /** 桌面 Chrome UA：解析直链大多按它放行；任务头可覆盖。 */
        private const val DEFAULT_UA = BoxAgents.CHROME_DESKTOP

        /** `?format=md` 这类后缀：只允许短小写字母数字。 */
        private val FORMAT_EXT = Regex("[a-z0-9]{1,8}")

        /** `Content-Disposition: filename*=UTF-8''xxx`（RFC 5987 形式）。 */
        private val DISPOSITION_STAR = Regex("""filename\*\s*=\s*([^;]+)""", RegexOption.IGNORE_CASE)

        /** `Content-Disposition: filename="xxx"`。 */
        private val DISPOSITION_PLAIN = Regex("""filename\s*=\s*("([^"]*)"|[^;]+)""", RegexOption.IGNORE_CASE)

        fun startIntent(context: Context, id: Long): Intent =
            Intent(context, DownloadService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_ID, id)

        fun stop(context: Context, id: Long) {
            runCatching {
                context.startService(
                    Intent(context, DownloadService::class.java)
                        .setAction(ACTION_STOP)
                        .putExtra(EXTRA_ID, id),
                )
            }
        }

        fun stopAll(context: Context) {
            runCatching {
                context.startService(
                    Intent(context, DownloadService::class.java).setAction(ACTION_STOP_ALL),
                )
            }
        }
    }
}
