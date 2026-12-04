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
    private val _items = MutableStateFlow<List<DownloadItem>>(emptyList())
    val items: StateFlow<List<DownloadItem>> = _items.asStateFlow()

    private val prefs get() = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun init(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        _items.value = load()
    }

    /** 分片临时目录：留在应用私有存储，重启后仍可续传。 */
    fun workDir(): File = File(appContext.filesDir, "work").apply { mkdirs() }

    /** 默认下载目录。 */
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

    fun persist() {
        if (!::appContext.isInitialized) return
        val array = JSONArray()
        _items.value.forEach { item ->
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
                    put("speed", item.speedBps)
                    put("added", item.addedAt)
                    put("message", item.message ?: JSONObject.NULL)
                    put("slots", JSONArray(item.slots))
                    put("headers", JSONObject(item.headers))
                    put("threads", item.threads)
                    put("chunk", item.chunkBytes)
                },
            )
        }
        prefs.edit().putString(KEY_TASKS, array.toString()).apply()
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
                )
            }
        }.getOrDefault(emptyList())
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
