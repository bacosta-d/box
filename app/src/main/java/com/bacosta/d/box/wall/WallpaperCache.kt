package com.bacosta.d.box.wall

import android.content.Context
import java.io.File
import java.security.MessageDigest

/**
 * 壁纸图库的本地缓存。
 *
 * 上游数据一天才更新一次（GitHub Actions 每天 UTC 18:00 同步），
 * 每次进页面都重新拉分类和条目纯属浪费：分类文件动辄 300–500 KB，
 * 弱网下要等几秒，体验很差。这里把**原始响应**落到 app 私有目录，
 * 并记录写入时间，由上层按 TTL 决定是直接用还是后台刷新。
 *
 * 只缓存文本（JSON），不缓存图片——图片由 [WallpaperImageLoader] 自己管。
 */
object WallpaperCache {

    /** 分类索引（`index.json`）多久算过期：上游每天更新一次，6 小时足够新。 */
    const val INDEX_TTL_MS = 6L * 60 * 60 * 1000

    /** 分类条目文件多大算过期：新增壁纸会追加到这个文件里，12 小时内基本不变。 */
    const val ITEMS_TTL_MS = 12L * 60 * 60 * 1000

    @Volatile
    private var root: File? = null

    /** 初始化缓存目录，首次使用前调用一次即可。 */
    fun init(context: Context) {
        if (root == null) {
            root = File(context.applicationContext.filesDir, "wallpaper-gallery/cache").apply { mkdirs() }
        }
    }

    /**
     * 读缓存。
     *
     * @param maxAgeMs 允许的最大年龄；传 [Long.MAX_VALUE] 表示只要存在就返回（忽略过期）。
     * @return 命中的内容，未命中或已过期返回 null。
     */
    fun read(key: String, maxAgeMs: Long = Long.MAX_VALUE): String? {
        val file = fileFor(key) ?: return null
        if (!file.isFile) return null
        if (maxAgeMs != Long.MAX_VALUE) {
            val age = System.currentTimeMillis() - file.lastModified()
            if (age > maxAgeMs) return null
        }
        return runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    /** 磁盘缓存上限；分类文件单个 100–400 KB，32 MB 够放全部分类还有余量。 */
    private const val DISK_LIMIT_BYTES = 32L * 1024 * 1024

    /** 缓存目录的锁：写缓存与统计总量共用一把。 */
    private val diskLock = Any()

    /** 磁盘缓存当前总量；-1 表示还没统计过。 */
    private var diskTotalBytes = -1L

    /** 写入缓存（覆盖），并在超限时按最旧优先清理。 */
    fun write(key: String, text: String) {
        val file = fileFor(key, create = true) ?: return
        runCatching {
            val before = if (file.isFile) file.length() else 0L
            file.writeText(text)
            synchronized(diskLock) {
                if (diskTotalBytes < 0) {
                    diskTotalBytes = root?.listFiles()?.sumOf { it.length() } ?: 0L
                } else {
                    diskTotalBytes += file.length() - before
                }
            }
            trim()
        }
    }

    /**
     * 超出上限就从最旧的开始删，避免长期使用越积越多。
     *
     * 只在真的超限时才全量扫目录；平时靠增量计数判断。
     */
    private fun trim() {
        synchronized(diskLock) {
            if (diskTotalBytes in 0..DISK_LIMIT_BYTES) return
            val files = root?.listFiles()?.sortedBy { it.lastModified() } ?: return
            var total = files.sumOf { it.length() }
            for (file in files) {
                if (total <= DISK_LIMIT_BYTES) break
                val size = file.length()
                if (runCatching { file.delete() }.getOrDefault(false)) total -= size
            }
            diskTotalBytes = total
        }
    }

    /** 缓存写入时间，没有缓存返回 0。 */
    fun writtenAt(key: String): Long {
        val file = fileFor(key) ?: return 0
        return if (file.isFile) file.lastModified() else 0
    }

    /** 缓存年龄（毫秒），没有缓存返回 -1。 */
    fun ageMillis(key: String): Long {
        val at = writtenAt(key)
        if (at <= 0) return -1
        return (System.currentTimeMillis() - at).coerceAtLeast(0)
    }

    /** 清理全部缓存（设置里可留入口）。 */
    fun clear() {
        root?.listFiles()?.forEach { runCatching { it.delete() } }
        synchronized(diskLock) { diskTotalBytes = 0 }
    }

    /** 缓存占用的字节数。 */
    fun sizeBytes(): Long = root?.listFiles()?.sumOf { it.length() } ?: 0

    private fun fileFor(key: String, create: Boolean = false): File? {
        val dir = root
        if (dir == null) {
            // 没 init 过就跳过后端读写，不能因此让页面崩掉。
            if (!create) return null
            return null
        }
        dir.mkdirs()
        return File(dir, md5(key) + ".json")
    }

    private fun md5(text: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(text.toByteArray())
        // 自己拼十六进制：String.format("%02x") 每次都要建 Formatter，
        // 每次读缓存都要算一次，开销明显。
        val out = CharArray(digest.size * 2)
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            out[i * 2] = HEX[v ushr 4]
            out[i * 2 + 1] = HEX[v and 0x0F]
        }
        return String(out)
    }

    private val HEX = "0123456789abcdef".toCharArray()
}
