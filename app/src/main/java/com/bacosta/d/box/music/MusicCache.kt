package com.bacosta.d.box.music

import com.bacosta.d.box.core.BoxFormat

import android.content.Context
import android.util.Log
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File
import java.security.MessageDigest

/**
 * 音乐工具的本地缓存，两层：
 *
 * 1. **音频流**（[audio]）：media3 的 `SimpleCache`。播过的歌落在 app 私有目录，
 *    重播时直接从本地读（秒开、不耗流量）；超上限按最近最少使用淘汰。
 * 2. **解析结果**（[details]）：歌名 / 歌手 / 歌词 / 直链这些详情接口的产物。
 *    详情接口每次播放都要打一遍网络（网易云还要两次请求），缓存下来能省掉大部分。
 *
 * 两层都放在 app 私有目录（`filesDir`），不占公共存储、卸载即清。
 * 缓存只是加速手段：任何一层读失败都当没命中，照常走网络，不会让播放失败。
 */
object MusicCache {

    private const val TAG = "MusicCache"

    /** 音频缓存上限：512 MB，按一首歌 4–10 MB 算能放几十到一百多首。 */
    private const val AUDIO_LIMIT_BYTES = 512L * 1024 * 1024

    /** 详情缓存上限：每条 1–3 KB，16 MB 足够。 */
    private const val DETAILS_LIMIT_BYTES = 16L * 1024 * 1024

    /**
     * 详情缓存多久算过期。
     *
     * 直链带签名（QQ / 酷我 / JOOX 的地址里都有 vkey 之类），过期后再用会 403，
     * 所以不能缓存太久；歌词和元信息其实很少变，但它们和直链存在同一条里，
     * 只能一起过期。6 小时是「听过的歌当天再听不用重新解析」与「直链失效」的折中。
     */
    private const val DETAILS_TTL_MS = 6L * 60 * 60 * 1000

    /** 发现页榜单缓存：榜单几小时才变一次，24 小时内重新打开直接用。 */
    private const val CHARTS_TTL_MS = 24L * 60 * 60 * 1000

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var audioCache: SimpleCache? = null

    private val detailsLock = Any()
    private var detailsTotalBytes = -1L

    /**
     * 缓存目录版本：改动缓存策略后要 +1，让旧分片整体作废。
     *
     * 0.1 版的缓存分片与索引对不上，ExoPlayer 会读到错误数据并报
     * `PARSING_CONTAINER_UNSUPPORTED`，所以换目录名而不是试图兼容。
     */
    private const val AUDIO_DIR = "music-audio-v2"
    private const val DETAILS_DIR = "music-details-v2"
    private const val CHARTS_DIR = "music-charts-v1"

    /** 必须先调一次；重复调用无副作用。 */
    fun init(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
        }
    }

    private fun context(): Context =
        appContext ?: throw IllegalStateException("MusicCache 未初始化")

    // ------------------------------------------------------------ 音频流

    private fun audioDir(): File = File(context().filesDir, AUDIO_DIR)

    /**
     * 音频缓存实例；同一目录只能被一个 `SimpleCache` 占用，
     * 所以全局只建一次，进程内复用（重复 new 会抛 `IllegalStateException`）。
     */
    val audio: Cache?
        get() = runCatching {
            audioCache ?: synchronized(this) {
                audioCache ?: SimpleCache(
                    audioDir(),
                    LeastRecentlyUsedCacheEvictor(AUDIO_LIMIT_BYTES),
                    StandaloneDatabaseProvider(context()),
                ).also { audioCache = it }
            }
        }.onFailure { Log.w(TAG, "音频缓存初始化失败，退回无缓存播放", it) }.getOrNull()

    /** 音频缓存已占用字节；缓存不可用时返回 0。 */
    fun audioBytes(): Long = runCatching { audio?.cacheSpace ?: 0L }.getOrDefault(0L)

    // ------------------------------------------------------------ 发现页榜单

    private fun chartsDir(): File =
        File(context().filesDir, CHARTS_DIR).apply { mkdirs() }

    private fun chartsFile(key: String): File = File(chartsDir(), hash(key) + ".json")

    /** 读榜单缓存；过期或读失败返回 null（调用方照常走网络）。 */
    fun readCharts(key: String): String? {
        val file = chartsFile(key)
        if (!file.isFile) return null
        val age = System.currentTimeMillis() - file.lastModified()
        if (age > CHARTS_TTL_MS) {
            runCatching { file.delete() }
            return null
        }
        return runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun writeCharts(key: String, json: String) {
        if (json.isBlank()) return
        runCatching { chartsFile(key).writeText(json) }
            .onFailure { Log.w(TAG, "写榜单缓存失败", it) }
    }

    // ------------------------------------------------------------ 详情

    private fun detailsDir(): File =
        File(context().filesDir, DETAILS_DIR).apply { mkdirs() }

    private fun detailsFile(key: String): File =
        File(detailsDir(), hash(key) + ".json")

    /** 读详情缓存；过期或读失败返回 null（调用方照常走网络）。 */
    fun readDetails(key: String): String? {
        val file = detailsFile(key)
        if (!file.isFile) return null
        val age = System.currentTimeMillis() - file.lastModified()
        if (age > DETAILS_TTL_MS) {
            // 过期的条目顺手删掉，免得占额度
            runCatching { file.delete() }
            return null
        }
        return runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun writeDetails(key: String, json: String) {
        if (json.isBlank()) return
        val file = detailsFile(key)
        val existed = file.isFile
        val oldLength = if (existed) file.length() else 0L
        runCatching {
            file.writeText(json)
            synchronized(detailsLock) {
                if (detailsTotalBytes < 0) {
                    detailsTotalBytes = detailsDir().listFiles()?.sumOf { it.length() } ?: 0L
                } else {
                    detailsTotalBytes += file.length() - oldLength
                }
            }
            trimDetails()
        }.onFailure { Log.w(TAG, "写详情缓存失败", it) }
    }

    /** 超过上限时按最旧优先删；增量记账，只在真的超限才全量扫一遍。 */
    private fun trimDetails() {
        val dir = detailsDir()
        synchronized(detailsLock) {
            if (detailsTotalBytes <= DETAILS_LIMIT_BYTES) return
            val files = dir.listFiles()?.sortedBy { it.lastModified() } ?: return
            var total = files.sumOf { it.length() }
            for (file in files) {
                if (total <= DETAILS_LIMIT_BYTES) break
                val length = file.length()
                if (file.delete()) total -= length
            }
            detailsTotalBytes = total
        }
    }

    /** 详情缓存已占用字节。 */
    fun detailsBytes(): Long {
        synchronized(detailsLock) {
            if (detailsTotalBytes < 0) {
                detailsTotalBytes = runCatching { detailsDir().listFiles()?.sumOf { it.length() } ?: 0L }
                    .getOrDefault(0L)
            }
            return detailsTotalBytes
        }
    }

    /**
     * 清空全部音乐缓存；正在播放的那一首会在下次读取时重新走网络。
     *
     * **不能 `release()` 音频缓存实例**：播放服务持有的 `CacheDataSource` 里是同一个
     * `SimpleCache`，release 之后它的磁盘索引已关闭，之后每次读取都抛
     * `ERROR_CODE_IO_UNSPECIFIED`，播放器于是不断重试/跳歌，表现为频繁切歌闪烁。
     * 改为逐条 `removeResource`，实例保持可用，清空后只是缓存未命中、回源网络。
     */
    fun clear(keepKey: String? = null) {
        runCatching {
            val cache = audioCache
            if (cache != null) {
                // 先集齐 key 再删：getKeys() 返回的是实时集合，边遍历边删会并发修改
                // keepKey 是正在播放的 URL：删掉会让当前这首歌读失败，跳过
                cache.keys.toList()
                    .filter { it != keepKey }
                    .forEach { key -> runCatching { cache.removeResource(key) } }
            } else {
                // 还没有实例：直接清磁盘，等下次播放再重建
                runCatching { audioDir().listFiles()?.forEach { it.deleteRecursively() } }
            }
        }.onFailure { Log.w(TAG, "清空音频缓存失败", it) }
        runCatching {
            detailsDir().listFiles()?.forEach { it.delete() }
            synchronized(detailsLock) { detailsTotalBytes = 0L }
        }.onFailure { Log.w(TAG, "清空详情缓存失败", it) }
        runCatching {
            chartsDir().listFiles()?.forEach { it.delete() }
        }.onFailure { Log.w(TAG, "清空榜单缓存失败", it) }
    }

    private fun hash(key: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(key.toByteArray(Charsets.UTF_8))
        return BoxFormat.hex(digest)
    }
}
