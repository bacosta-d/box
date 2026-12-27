package com.bacosta.d.box.dl

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 进程内任务存储，SharedPreferences 持久化。
 * 移植自 ADM-COUI 的 `DownloadStore`；进度只在内存，状态与任务元数据落盘，
 * 进程被杀后列表还在、从已写盘的字节续传。新增 [persist] 里的 headers 字段。
 */
object DownloadStore {
    private const val PREFS = "box_downloads"
    private const val KEY_TASKS = "tasks"

    private lateinit var appContext: Context
    private var recovered = false
    private val _items = MutableStateFlow<List<DownloadItem>>(emptyList())
    val items: StateFlow<List<DownloadItem>> = _items.asStateFlow()

    private val prefs get() = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * 落盘用的单线程执行器。
     *
     * 序列化 + 写盘放在后台线程：主线程只负责把任务表交出去。
     * 单线程保证后写的覆盖先写的，不会出现「旧快照后落盘」的错乱。
     */
    private val persistExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "box-download-persist").apply { isDaemon = true }
    }

    fun init(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        _items.value = load()
    }

    /** 分片临时目录：留在应用私有存储，重启后仍可续传。 */
    fun workDir(): File = File(appContext.filesDir, "work").apply { mkdirs() }

    /**
     * 下载目录（绝对路径）。
     *
     * @param subDir 相对子目录名（如 `cloud`），或绝对路径（原样使用，不二次拼接）。
     */
    fun downloadDir(subDir: String = ""): String =
        File(DownloadDirs.current(appContext, subDir)).apply { mkdirs() }.absolutePath

    fun find(id: Long): DownloadItem? = _items.value.firstOrNull { it.id == id }

    fun add(item: DownloadItem) {
        _items.value = listOf(item) + _items.value.filterNot { it.id == item.id }
        persist()
    }

    fun update(id: Long, persist: Boolean = true, transform: (DownloadItem) -> DownloadItem) {
        var changed = false
        val next = _items.value.map {
            if (it.id == id) {
                changed = true
                transform(it)
            } else {
                it
            }
        }
        if (changed) {
            _items.value = next
            if (persist) persist()
        }
    }

    fun remove(ids: Set<Long>, withFile: Boolean) {
        val removed = _items.value.filter { it.id in ids }
        if (withFile) {
            removed.forEach { item -> deleteFiles(item.path) }
        }
        _items.value = _items.value.filterNot { it.id in ids }
        persist()
    }

    fun clear(status: DownloadStatus?) {
        if (status == null) {
            _items.value = emptyList()
        } else {
            _items.value = _items.value.filterNot { it.status == status }
        }
        persist()
    }

    fun startDownload(context: Context, id: Long) {
        runCatching {
            context.startForegroundService(DownloadService.startIntent(context, id))
        }.onFailure { error ->
            update(id) {
                it.copy(
                    status = DownloadStatus.Error,
                    speedBps = 0L,
                    message = error.message ?: "无法启动下载服务",
                )
            }
        }
    }

    fun stopDownload(context: Context, id: Long) {
        val item = find(id) ?: return
        if (item.status == DownloadStatus.Downloading || item.status == DownloadStatus.Queued) {
            DownloadService.stop(context, id)
            update(id) {
                it.copy(status = DownloadStatus.Stopped, speedBps = 0L, slots = emptyList())
            }
        }
    }

    /** 继续暂停 / 失败的任务；服务在拿到并发槽后翻回 Downloading。 */
    fun resumeDownload(context: Context, id: Long) {
        val item = find(id) ?: return
        if (item.status != DownloadStatus.Stopped && item.status != DownloadStatus.Error) return
        update(id) {
            it.copy(status = DownloadStatus.Queued, speedBps = 0L, message = null)
        }
        startDownload(context, id)
    }

    fun restart(context: Context, id: Long) {
        val item = find(id) ?: return
        deleteFiles(item.path)
        update(id) {
            it.copy(
                status = DownloadStatus.Downloading,
                downloadedBytes = 0L,
                speedBps = 0L,
                sizeBytes = 0L,
                message = null,
            )
        }
        startDownload(context, id)
    }

    /**
     * 进程被系统杀掉后，任务表里会残留 `Downloading` / `Queued`，
     * 但服务已经不在了，进度会永远停在 0 且点不了「继续」。
     * 冷启动时把它们重新排队，从已落盘的 `.partN` 断点续传。
     */
    fun recoverInterrupted(context: Context) {
        // 每个进程只恢复一次：Activity 重建时服务可能仍在跑，别把下载中状态改回排队
        if (recovered) return
        recovered = true
        val interrupted = _items.value.filter {
            it.status == DownloadStatus.Downloading || it.status == DownloadStatus.Queued
        }
        if (interrupted.isEmpty()) return
        interrupted.forEach { item ->
            update(item.id) {
                it.copy(status = DownloadStatus.Queued, speedBps = 0L, slots = emptyList())
            }
            startDownload(context, item.id)
        }
    }

    fun startAll(context: Context) {
        _items.value
            .filter { it.status == DownloadStatus.Queued || it.status == DownloadStatus.Stopped || it.status == DownloadStatus.Error }
            .forEach { startDownload(context, it.id) }
    }

    fun stopAll(context: Context) {
        DownloadService.stopAll(context)
        _items.value = _items.value.map {
            if (it.status == DownloadStatus.Downloading) it.copy(status = DownloadStatus.Stopped, speedBps = 0L) else it
        }
        persist()
    }

    private fun deleteFiles(path: String) {
        runCatching {
            val file = File(path)
            if (DownloadDirs.isPublicPath(appContext, path)) {
                MediaStoreSink.deletePublic(appContext, path)
            }
            file.delete()
            for (index in 0..1023) {
                val part = File("$path.part$index")
                if (part.exists()) part.delete()
            }
            // 公共目标的分片在应用 work 目录里。
            File(workDir(), file.name).delete()
        }
    }

    /**
     * 落盘：把当前任务表序列化进 SharedPreferences。
     *
     * ★ 序列化放到后台线程：这份 JSON 要把每个任务展开成一个大对象，
     *   任务多的时候在主线程上序列化会明显卡一下（加任务、删任务都走这里）。
     *   先把任务表**快照**下来（O(1) 的引用拷贝），再在单线程执行器上慢慢序列化。
     *
     * 用单线程执行器而不是并行的：落盘有顺序，后写的必须覆盖先写的。
     * `sp.edit().apply()` 本身就是异步写盘，这里只是把「拼 JSON」也挪出主线程。
     */
    fun persist() {
        if (!::appContext.isInitialized) return
        val snapshot = _items.value
        persistExecutor.execute {
            val array = JSONArray()
            snapshot.forEach { item ->
                array.put(
                    JSONObject().apply {
                        put("id", item.id)
                        put("name", item.name)
                        put("url", item.url)
                        put("path", item.path)
                        put("size", item.sizeBytes)
                        put("downloaded", item.downloadedBytes)
                        put("status", item.status.name)
                        put("kind", item.kind.name)
                        put("added", item.addedAt)
                        put("message", item.message ?: JSONObject.NULL)
                        // 速度与分片进度不落盘：它们是纯易变值，每 400ms 变一次，
                        // 落盘只会让每次状态变更都多写一大段 JSON；
                        // 进程重启后速度归零、分片进度按分片文件大小重算。
                        put("headers", JSONObject(item.headers))
                        put("threads", item.threads)
                        put("chunk", item.chunkBytes)
                        item.integrity?.let { integrity ->
                            put("integrity", JSONObject().apply {
                                put("sha256", integrity.sha256)
                                put("packageName", integrity.packageName)
                                put("versionName", integrity.versionName)
                            })
                        }
                    },
                )
            }
            runCatching { prefs.edit().putString(KEY_TASKS, array.toString()).apply() }
        }
    }

    private fun load(): List<DownloadItem> {
        val raw = prefs.getString(KEY_TASKS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val obj = array.optJSONObject(i) ?: return@mapNotNull null
                DownloadItem(
                    id = obj.optLong("id"),
                    name = obj.optString("name"),
                    url = obj.optString("url"),
                    path = obj.optString("path"),
                    sizeBytes = obj.optLong("size"),
                    downloadedBytes = obj.optLong("downloaded"),
                    status = runCatching {
                        DownloadStatus.valueOf(obj.optString("status"))
                    }.getOrDefault(DownloadStatus.Stopped),
                    kind = runCatching {
                        FileKind.valueOf(obj.optString("kind"))
                    }.getOrDefault(FileKind.Other),
                    speedBps = 0L,
                    addedAt = obj.optLong("added"),
                    message = obj.optString("message").takeIf { it.isNotBlank() },
                    slots = emptyList(),
                    headers = obj.optJSONObject("headers")?.let { headers ->
                        buildMap {
                            headers.keys().forEach { key -> put(key, headers.optString(key)) }
                        }
                    } ?: emptyMap(),
                    threads = obj.optInt("threads", 0),
                    chunkBytes = obj.optLong("chunk", 0L),
                    integrity = obj.optJSONObject("integrity")?.let { integrity ->
                        DownloadIntegrity(
                            sha256 = integrity.optString("sha256"),
                            packageName = integrity.optString("packageName"),
                            versionName = integrity.optString("versionName"),
                        )
                    },
                )
            }
        }.getOrDefault(emptyList()).let { migrateNested(it) }
    }

    /**
     * 迁移旧版写坏的嵌套路径。
     *
     * 旧版把绝对路径当子目录名再拼一次，任务路径成了
     * `…/box/dl/sdcard/Download/box/dl/cloud/x.apk`。
     * 这里把路径修正，并把已经落盘的文件搬到正确位置，
     * 免得升级后旧文件再也找不到。
     */
    private fun migrateNested(items: List<DownloadItem>): List<DownloadItem> {
        var changed = false
        val fixed = items.map { item ->
            val oldPath = item.path
            val newPath = DownloadDirs.repairNested(appContext, oldPath)
            if (newPath == oldPath || !moveFile(oldPath, newPath)) {
                item
            } else {
                changed = true
                item.copy(path = newPath)
            }
        }
        if (changed) {
            _items.value = fixed
            persist()
        }
        return fixed
    }

    /** 把文件搬到新位置，公共目录还要把 MediaStore 行一起搬。 */
    private fun moveFile(oldPath: String, newPath: String): Boolean {
        val old = File(oldPath)
        val new = File(newPath)
        if (!old.exists()) return true
        // 同名目标已存在时不覆盖，也不把任务指向另一个文件；保留旧记录供用户处理。
        if (new.exists()) return false
        new.parentFile?.mkdirs()
        return if (runCatching { old.renameTo(new) }.getOrDefault(false)) {
            if (DownloadDirs.isPublicPath(appContext, newPath)) {
                MediaStoreSink.republish(appContext, oldPath, newPath)
            }
            true
        } else {
            false
        }
    }

    /**
     * 建一个新任务并入队启动。同名自动加 `(1)` 这类后缀。
     *
     * @return 任务 id
     */
    fun enqueue(
        context: Context,
        url: String,
        fileName: String,
        subDir: String,
        headers: Map<String, String> = emptyMap(),
        integrity: DownloadIntegrity? = null,
    ): Long {
        val id = nextId()
        val dir = downloadDir(subDir)
        val name = uniqueName(dir, fileName)
        val path = File(dir, name).absolutePath
        add(
            DownloadItem(
                id = id,
                name = name,
                url = url,
                path = path,
                sizeBytes = 0L,
                downloadedBytes = 0L,
                status = DownloadStatus.Queued,
                kind = kindForName(name),
                headers = headers,
                integrity = integrity,
            ),
        )
        startDownload(context, id)
        return id
    }

    private fun nextId(): Long =
        (_items.value.maxOfOrNull { it.id } ?: 0L) + 1L

    /** 同名文件自动 `name (1).ext`。 */
    private fun uniqueName(dir: String, fileName: String): String {
        val stem = fileName.substringBeforeLast('.', fileName)
        val ext = fileName.substringAfterLast('.', "")
        var candidate = fileName
        var index = 1
        while (File(dir, candidate).exists()) {
            candidate = if (ext.isBlank()) "$stem ($index)" else "$stem ($index).$ext"
            index++
        }
        return candidate
    }
}
