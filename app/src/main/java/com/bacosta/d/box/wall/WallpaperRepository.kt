package com.bacosta.d.box.wall

import com.bacosta.d.box.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * 壁纸图库的数据来源。
 *
 * 数据与图片都来自 [IT-NuanxinPro/wallpaper-gallery] 背后的同一份图床仓库
 * `IT-NuanxinPro/nuanXinProPic`：
 *
 * - 元数据：`https://wallpaper.061129.xyz/data/<系列>/<分类>.json`，
 *   内容是编码后的 JSON，用 [WallpaperCodec] 还原；
 * - 图片：`https://wallpaper.061129.xyz/images/<cdnTag>/<相对路径>`，
 *   这是站内代理入口，同一路径也能走 jsDelivr 直连。
 *
 * cdnTag 是**逐条目**的（上游为精准缓存控制而生成），所以拼 URL 必须用条目自己的 tag，
 * 用统一版本号会 404。
 */
object WallpaperRepository {

    /** 元数据站点。 */
    private const val DATA_BASE = "https://wallpaper.061129.xyz/data"

    /** 图片站内代理入口。 */
    private const val IMAGE_BASE = "https://wallpaper.061129.xyz/images"

    /** jsDelivr 直连，前缀拼上 cdnTag 与相对路径。 */
    private const val CDN_BASE = "https://cdn.jsdelivr.net/gh/IT-NuanxinPro/nuanXinProPic"

    /** 动态壁纸（视频与封面）在 R2 对象存储，不走图床仓库。 */
    private const val R2_BASE = "https://img.061129.xyz"

    /** Bing 官方取图入口。 */
    private const val BING_BASE = "https://cn.bing.com"

    /**
     * 随机精选的来源（birdpaper 图库的中转接口）。
     *
     * 只有「随机取一批、按分类过滤」，没有分页；每批最多 10 张，
     * 所以界面上配「换一批」而不是翻页。限流 60 次/分钟。
     */
    private const val RANDOM_API = "https://wp.upx8.com/api.php"

    /** 栗次元随机图（免 Key）。 */
    private const val ALCY_BASE = "https://t.alcy.cc"


    /** 直接返回完整图片地址的来源，拼 URL 时不再套图床规则。 */
    private val ABSOLUTE_SERIES = setOf(
        Series.RANDOM.id,
        Series.ALCY.id,
    )

    /** 支持的系列。 */
    enum class Series(
        val id: String,
        val label: String,
        /** 是否在界面里开放；关掉的项直接不显示，避免点进去一片空白。 */
        val enabled: Boolean = true,
        val isDaily: Boolean = false,
        /** 每次只能取一批随机图，不缓存、不翻页。 */
        val isRandom: Boolean = false,
    ) {
        MOBILE("mobile", "手机壁纸"),
        DESKTOP("desktop", "电脑壁纸"),
        AVATAR("avatar", "头像"),

        /**
         * 动态壁纸：视频与封面都存在 R2（`img.061129.xyz`），
         * 目前该域名对这些路径返回 404，图床仓库里也没有对应文件，先关掉。
         * 等上游把 R2 域名恢复后，把 enabled 改回 true 即可（URL 拼接已经写好）。
         */
        VIDEO("video", "动态壁纸", enabled = false),

        BING("bing", "每日 Bing", isDaily = true),

        /** 随机精选：按分类随机取图，用来补「图库之外的另一种口味」。 */
        RANDOM("random", "随机精选", isRandom = true),

        /** 栗次元随机图：免 Key，每次 302 到一张真实图片。 */
        ALCY("alcy", "栗次元随机", isRandom = true);

        companion object {
            /** 界面上可选的系列。 */
            val visible: List<Series> get() = entries.filter { it.enabled }

            fun fromId(id: String): Series = entries.firstOrNull { it.id == id } ?: MOBILE
        }
    }

    /** 读取一个系列的分类列表（优先缓存）。 */
    suspend fun categories(series: Series, forceRefresh: Boolean = false): List<WallpaperCategory> =
        withContext(Dispatchers.IO) {
        if (series == Series.ALCY) return@withContext alcyCategories()
        if (series == Series.ALCY) return@withContext alcyCategories()
        if (series.isRandom) return@withContext randomCategories()
            if (series.isDaily) return@withContext bingCategories()

            val key = "${series.id}/index"
            if (!forceRefresh) {
                memoryCategories[key]?.let { return@withContext it }
                WallpaperCache.read(key, WallpaperCache.INDEX_TTL_MS)?.let { text ->
                    parseCategories(text).also { memoryCategories[key] = it }
                }?.let { return@withContext it }
            }
            // 过期或强制刷新：拉一次并落盘；失败时退回旧缓存，别让页面空着。
            val text = runCatching { Net.getText(dataUrl(series, "index.json"), readTimeoutMs = 40_000) }
                .getOrElse { error ->
                    WallpaperCache.read(key)?.let { return@withContext parseCategories(it) }
                    throw IllegalStateException(
                        "拉取分类失败：${error.message ?: error.javaClass.simpleName}",
                        error,
                    )
                }
            WallpaperCache.write(key, text)
            parseCategories(text).also { memoryCategories[key] = it }
        }

    /**
     * 只读缓存里的分类（不联网、不管是否过期）。
     *
     * 页面打开时先用它把界面画出来，再决定要不要后台刷新，
     * 这样即使数据过期也不会先看到一个空列表加转圈。
     */
    suspend fun peekCategories(series: Series): List<WallpaperCategory>? = withContext(Dispatchers.IO) {
        if (series == Series.ALCY) return@withContext alcyCategories()
        if (series.isRandom) return@withContext randomCategories()
        if (series.isDaily) return@withContext bingCategories()
        val key = "${series.id}/index"
        memoryCategories[key]?.let { return@withContext it }
        val text = WallpaperCache.read(key) ?: return@withContext null
        parseCategories(text).also { memoryCategories[key] = it }
    }

    /** 分类数据是否是陈旧的（没有缓存也算陈旧）。 */
    fun categoriesStale(series: Series): Boolean {
        if (series.isRandom || series.isDaily) return false
        val age = WallpaperCache.ageMillis("${series.id}/index")
        return age < 0 || age > WallpaperCache.INDEX_TTL_MS
    }

    /** 缓存年龄（毫秒），没有缓存返回 -1；界面用来显示「x 小时前」。 */
    fun categoriesAge(series: Series): Long = WallpaperCache.ageMillis("${series.id}/index")

    /** 读取一个系列的最新条目（`latest.json`），首屏用。 */
    suspend fun latest(series: Series): List<Wallpaper> = withContext(Dispatchers.IO) {
        val text = Net.getText(dataUrl(series, "latest.json"), readTimeoutMs = 40_000)
        parseItems(text, series.id)
    }

    /**
     * 读取某个分类下的条目（优先缓存）。
     *
     * 分类文件名带中文（如 `插画.json`），需要编码后再拼 URL。
     */
    suspend fun categoryItems(
        series: Series,
        file: String,
        forceRefresh: Boolean = false,
        page: Int = 1,
    ): List<Wallpaper> = withContext(Dispatchers.IO) {
        if (series == Series.ALCY) return@withContext alcyItems(file)
        if (series.isRandom) return@withContext randomItems(file)
        if (series.isDaily) return@withContext bingItems(file.ifBlank { "2026" })

        val key = "${series.id}/items/${file}"
        if (!forceRefresh) {
            memoryItems[key]?.let { return@withContext it }
            WallpaperCache.read(key, WallpaperCache.ITEMS_TTL_MS)?.let { text ->
                parseItems(text, series.id).also { memoryItems[key] = it }
            }?.let { return@withContext it }
        }
        val url = "$DATA_BASE/${series.id}/${encodePath(file)}"
        val text = runCatching { Net.getText(url, readTimeoutMs = 40_000) }
            .getOrElse { error ->
                WallpaperCache.read(key)?.let { return@withContext parseItems(it, series.id) }
                throw IllegalStateException(
                    "拉取壁纸失败：${error.message ?: error.javaClass.simpleName}",
                    error,
                )
            }
        WallpaperCache.write(key, text)
        parseItems(text, series.id).also { memoryItems[key] = it }
    }

    /** 只读缓存里的条目（不联网、不管是否过期）。 */
    suspend fun peekItems(series: Series, file: String): List<Wallpaper>? = withContext(Dispatchers.IO) {
        if (series.isRandom || series.isDaily) return@withContext null
        val key = "${series.id}/items/$file"
        memoryItems[key]?.let { return@withContext it }
        val text = WallpaperCache.read(key) ?: return@withContext null
        parseItems(text, series.id).also { memoryItems[key] = it }
    }

    /** 条目缓存是否陈旧。 */
    fun itemsStale(series: Series, file: String): Boolean {
        if (series.isRandom || series.isDaily) return true
        val age = WallpaperCache.ageMillis("${series.id}/items/$file")
        return age < 0 || age > WallpaperCache.ITEMS_TTL_MS
    }

    // ------------------------------------------------------------------
    // 随机精选（birdpaper 中转）
    // ------------------------------------------------------------------

    /** birdpaper 的分类；`count` 拿不到，界面上不显示数量。 */
    private val RANDOM_CATEGORIES = listOf(
        "nature" to "风景",
        "anime" to "动漫",
        "game" to "游戏",
        "animal" to "动物",
        "city" to "城市",
        "abstract" to "抽象",
        "space" to "宇宙",
        "car" to "汽车",
        "girl" to "美女",
        "sport" to "运动",
    )

    private fun randomCategories(): List<WallpaperCategory> = RANDOM_CATEGORIES.map { (key, name) ->
        WallpaperCategory(id = key, name = name, count = 0, file = key, subcategories = emptyList())
    }

    /**
     * 随机取一批图。
     *
     * 接口没有分页，每批最多 10 张；`id` 用图片 URL 的哈希，
     * 同一批里天然去重，换一批也不会和上一批撞 key。
     */
    private fun randomItems(category: String): List<Wallpaper> {
        val key = category.ifBlank { "nature" }
        val url = "$RANDOM_API?format=json&count=10&category=" +
            URLEncoder.encode(key, "UTF-8")
        val json = fetchJson(url)
        val data = json.optJSONArray("data") ?: throw IllegalStateException("接口没返回图片")
        val name = RANDOM_CATEGORIES.firstOrNull { it.first == key }?.second ?: key
        return buildList {
            for (i in 0 until data.length()) {
                val obj = data.optJSONObject(i) ?: continue
                val imageUrl = obj.optString("url").trim()
                if (imageUrl.isBlank()) continue
                val resolution = WallpaperResolution(
                    width = obj.optInt("width"),
                    height = obj.optInt("height"),
                    label = "",
                )
                add(
                    Wallpaper(
                        id = "random-" + Integer.toHexString(imageUrl.hashCode()),
                        series = Series.RANDOM.id,
                        filename = imageUrl.substringAfterLast('/').substringBefore('?'),
                        title = obj.optString("title").ifBlank { RANDOM_TITLE },
                        description = "",
                        category = name,
                        subcategory = name,
                        tags = listOf(name),
                        sizeBytes = 0,
                        format = imageUrl.substringAfterLast('.', "jpg").uppercase()
                            .substringBefore('?').take(4),
                        createdAt = "",
                        cdnTag = "",
                        // 随机源给的是完整地址，直接当原图路径用。
                        path = imageUrl,
                        thumbnailPath = imageUrl,
                        previewPath = imageUrl,
                        resolution = resolution,
                        mediaType = "",
                        durationSeconds = 0.0,
                    ),
                )
            }
        }
    }

    // ------------------------------------------------------------------
    // 栗次元随机图（免 Key）
    // ------------------------------------------------------------------

    /**
     * 栗次元的分类。
     *
     * `acg` 会混进视频（`.mp4`），取图时按扩展名过滤掉。
     */
    private val ALCY_CATEGORIES = listOf(
        "pc" to "电脑壁纸",
        "mp" to "手机壁纸",
        "bd" to "风景",
        "moe" to "萌系",
        "miku" to "初音",
        "acg" to "动漫",
        "ys" to "原神",
    )

    /** 随机图没有真正的标题，统一给一个，避免和分类名重复显示。 */
    private const val RANDOM_TITLE = "随机壁纸"

    /** 每批取几张。 */
    private const val ALCY_BATCH = 8

    private fun alcyCategories(): List<WallpaperCategory> = ALCY_CATEGORIES.map { (key, name) ->
        WallpaperCategory(id = key, name = name, count = 0, file = key, subcategories = emptyList())
    }

    /**
     * 取一批栗次元的随机图。
     *
     * 接口每次 `/分类` 都 302 到一张随机图片，所以「一批」= 并发请求几次拿各自的目标地址。
     * 只读重定向头、不下载正文，单次开销很小；缩略图再挂 `?w=480` 按需缩小。
     */
    private suspend fun alcyItems(category: String): List<Wallpaper> {
        val key = category.ifBlank { "pc" }
        val name = ALCY_CATEGORIES.firstOrNull { it.first == key }?.second ?: key
        val resolved = coroutineScope {
            (1..ALCY_BATCH).map {
                async(Dispatchers.IO) { runCatching { resolveAlcy(key) }.getOrNull() }
            }.awaitAll()
        }
        return resolved.filterNotNull()
            .filter { isImagePath(it) }
            .distinct()
            .map { path ->
                Wallpaper(
                    id = "alcy-" + Integer.toHexString(path.hashCode()),
                    series = Series.ALCY.id,
                    filename = path.substringAfterLast('/'),
                    title = RANDOM_TITLE,
                    description = "",
                    category = name,
                    subcategory = name,
                    tags = listOf(name),
                    sizeBytes = 0,
                    format = path.substringAfterLast('.', "webp").uppercase(),
                    createdAt = "",
                    cdnTag = "",
                    // 原图；缩略图/预览按宽度参数缩小。
                    path = path,
                    thumbnailPath = withWidth(path, 480),
                    previewPath = withWidth(path, 1280),
                    resolution = WallpaperResolution.UNKNOWN,
                    mediaType = "",
                    durationSeconds = 0.0,
                )
            }
    }

    /** 请求一次获取 302 目标地址（绝对地址）。 */
    private fun resolveAlcy(category: String): String? {
        val connection = Net.open(
            "$ALCY_BASE/$category",
            connectTimeoutMs = 8_000,
            readTimeoutMs = 8_000,
        )
        connection.instanceFollowRedirects = false
        return try {
            val code = connection.responseCode
            if (code !in 300..399) return null
            val location = connection.getHeaderField("Location") ?: return null
            if (location.startsWith("http")) location else "$ALCY_BASE$location"
        } catch (e: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    /** 只保留图片扩展名（`acg` 里会混视频）。 */
    private fun isImagePath(path: String): Boolean {
        val ext = path.substringAfterLast('.', "").lowercase().substringBefore('?')
        return ext in setOf("jpg", "jpeg", "png", "webp", "bmp")
    }

    /** 给图片地址挂宽度参数，让服务端直接给缩好的小图。 */
    private fun withWidth(path: String, width: Int): String {
        if (!path.startsWith("http")) return path
        val separator = if (path.contains('?')) "&" else "?"
        return "$path${separator}w=$width"
    }

    // ------------------------------------------------------------------
    // Bing
    // ------------------------------------------------------------------

    private suspend fun bingCategories(): List<WallpaperCategory> =
        bingYearsWithCount().map { (year, count) ->
            WallpaperCategory(
                id = year.toString(),
                name = "${year} 年",
                count = count,
                file = year.toString(),
                subcategories = emptyList(),
            )
        }

    /**
     * Bing 年度数据转成统一的壁纸条目。
     *
     * Bing 的元数据没有路径，只有 `urlbase`；图片由 [bingUrl] 现拼。
     */
    private suspend fun bingItems(year: String): List<Wallpaper> {
        val items = bingYear(year)
        return items.map { bing ->
            Wallpaper(
                id = "bing-${bing.date}",
                series = Series.BING.id,
                filename = "bing-${bing.date}.jpg",
                title = bing.title,
                description = bing.copyright,
                category = bing.date.take(7),
                subcategory = bing.date,
                tags = listOfNotNull(bing.title.takeIf { it.isNotBlank() }, bing.date),
                sizeBytes = 0,
                format = "JPG",
                createdAt = bing.date,
                cdnTag = "",
                path = "",
                thumbnailPath = "",
                previewPath = "",
                resolution = WallpaperResolution(3840, 2160, "4K"),
                mediaType = "",
                durationSeconds = 0.0,
                urlBase = bing.urlBase,
            )
        }
    }

    /**
     * 读取 Bing 年度数据。
     *
     * ★ Bing 的文件是**明文 JSON**，没有 `v1.` 编码层（只有图文系列才有 blob），
     * 所以这里直接取 `items`，不要走 [decodePayload]。
     */
    suspend fun bingYear(year: String): List<BingWallpaper> = withContext(Dispatchers.IO) {
        val key = "bing/year/$year"
        val text = WallpaperCache.read(key, WallpaperCache.ITEMS_TTL_MS)
            ?: Net.getText(dataUrl(Series.BING, "$year.json"), readTimeoutMs = 40_000)
                .also { WallpaperCache.write(key, it) }
        val items = JSONObject(text).optJSONArray("items") ?: JSONArray()
        buildList {
            for (i in 0 until items.length()) {
                val obj = items.optJSONObject(i) ?: continue
                add(BingWallpaper.fromJson(obj))
            }
        }
    }

    /** Bing 可用的年份列表。 */
    suspend fun bingYears(): List<Int> = bingYearsWithCount().map { it.first }

    /** Bing 年份与当年壁纸数量（`index.json` 的 `years` 里带 count）。 */
    suspend fun bingYearsWithCount(): List<Pair<Int, Int>> = withContext(Dispatchers.IO) {
        val key = "bing/index"
        val text = WallpaperCache.read(key, WallpaperCache.INDEX_TTL_MS)
            ?: Net.getText(dataUrl(Series.BING, "index.json"), readTimeoutMs = 40_000)
                .also { WallpaperCache.write(key, it) }
        val years = JSONObject(text).optJSONArray("years") ?: JSONArray()
        buildList {
            for (i in 0 until years.length()) {
                val obj = years.optJSONObject(i) ?: continue
                val year = obj.optInt("year")
                if (year > 0) add(year to obj.optInt("count"))
            }
        }
    }

    // ------------------------------------------------------------------
    // 解析与缓存容器
    // ------------------------------------------------------------------

    /** 解析后的分类列表的内存缓存（进程内），切系列来回切不用再读盘。 */
    private val memoryCategories = object : LinkedHashMap<String, List<WallpaperCategory>>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<WallpaperCategory>>) = size > 8
    }

    /** 解析后的条目的内存缓存；分类文件几百条，只留最近 6 个。 */
    private val memoryItems = object : LinkedHashMap<String, List<Wallpaper>>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Wallpaper>>) = size > 6
    }

    /** 分类索引的解码（`index.json` 的 blob 是分类数组）。 */
    private fun parseCategories(text: String): List<WallpaperCategory> {
        val json = JSONObject(text)
        val decoded = decodePayload(json)
        val array = JSONArray(decoded)
        return buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                add(WallpaperCategory.fromJson(obj))
            }
        }
    }

    /** 条目文件解码（blob 是条目数组）。 */
    private fun parseItems(text: String, seriesId: String): List<Wallpaper> {
        val json = JSONObject(text)
        val decoded = decodePayload(json)
        return JSONArray(decoded).toWallpapers(seriesId)
    }

    /** 拼数据地址。 */
    private fun dataUrl(series: Series, file: String): String =
        "$DATA_BASE/${series.id}/${encodePath(file)}"

    // ------------------------------------------------------------------
    // 图片 URL
    // ------------------------------------------------------------------

    /**
     * Bing 图片 URL。
     *
     * ★ 必须用 `id=<urlbase 里的 id>_<宽>x<高>.jpg` 这种归档命名，直接拼
     * `&w=&h=` 参数会返回 404（每个尺寸在 Bing 上是独立预生成的静态文件）。
     */
    fun bingUrl(urlBase: String, kind: Kind = Kind.ORIGINAL): String {
        if (urlBase.isBlank()) return ""
        val id = urlBase.substringAfter("id=", "").substringBefore('&')
        if (id.isBlank()) return ""
        val size = when (kind) {
            Kind.THUMBNAIL -> "640x360"
            Kind.PREVIEW -> "1920x1080"
            Kind.ORIGINAL -> "UHD"
        }
        return "$BING_BASE/th?id=${id}_$size.jpg"
    }

    /** Bing 图片 URL（按壁纸条目取）。 */
    fun bingUrl(bing: BingWallpaper, kind: Kind = Kind.ORIGINAL): String =
        bingUrl(bing.urlBase, kind)

    /**
     * 拼一张图的完整 URL。
     *
     * 静态图走站内代理（更快、更稳），失败时 [fallbackUrls] 给出 jsDelivr 直连；
     * 动态壁纸的视频与封面在 R2，只有一个来源；Bing 走官方 CDN。
     */
    fun imageUrl(wallpaper: Wallpaper, kind: Kind = Kind.ORIGINAL): String {
        // 外部来源（随机 / Unsplash / Pexels）给的就是完整地址，按用途取对应字段。
        if (wallpaper.series in ABSOLUTE_SERIES) {
            val picked = when (kind) {
                Kind.THUMBNAIL -> wallpaper.thumbnailPath
                Kind.PREVIEW -> wallpaper.previewPath
                Kind.ORIGINAL -> wallpaper.path
            }
            return picked.ifBlank { wallpaper.path }
        }
        if (wallpaper.series == Series.BING.id) return bingUrl(wallpaper.urlBase, kind)
        val relative = relativePath(wallpaper, kind)
        if (relative.isBlank()) return ""
        if (wallpaper.isVideo) return "$R2_BASE${encodePath(relative)}"
        val tag = wallpaper.cdnTag.ifBlank { FALLBACK_TAG }
        return "$IMAGE_BASE/$tag${encodePath(relative)}"
    }

    /** 同一张图的备用地址（jsDelivr 直连；Bing 与动态壁纸没有备用）。 */
    fun fallbackUrls(wallpaper: Wallpaper, kind: Kind = Kind.ORIGINAL): List<String> {
        if (wallpaper.series in ABSOLUTE_SERIES) return emptyList()
        if (wallpaper.series == Series.BING.id) return emptyList()
        if (wallpaper.isVideo) return emptyList()
        val relative = relativePath(wallpaper, kind)
        if (relative.isBlank()) return emptyList()
        val tag = wallpaper.cdnTag.ifBlank { FALLBACK_TAG }
        return listOf("$CDN_BASE@$tag${encodePath(relative)}")
    }

    /** 按用途取相对路径，缺失时逐级回退。 */
    private fun relativePath(wallpaper: Wallpaper, kind: Kind): String = when (kind) {
        Kind.THUMBNAIL -> wallpaper.thumbnailPath.ifBlank { wallpaper.path }
        Kind.PREVIEW -> wallpaper.previewPath
            .ifBlank { wallpaper.thumbnailPath.ifBlank { wallpaper.path } }
        Kind.ORIGINAL -> wallpaper.path
    }

    /** 图片用途。 */
    enum class Kind { THUMBNAIL, PREVIEW, ORIGINAL }

    /** 条目没带 cdnTag 时的兜底版本（用当前线上标签，路径不变）。 */
    private const val FALLBACK_TAG = "v1.5.48"

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    /**
     * 把相对路径编码成可直接放进 URL 的形式。
     *
     * 每一段单独编码（斜杠保留），并保留上游已经百分号编码过的部分，
     * 否则中文路径会被二次编码成 `%25E6`。
     */
    private fun encodePath(path: String): String = path.split('/').joinToString("/") { segment ->
        URLEncoder.encode(segment, "UTF-8")
            .replace("+", "%20")
            .replace("%25", "%")
    }

    /** 取 JSON 里的编码内容并解码。 */
    private fun decodePayload(json: JSONObject): String {
        val blob = json.optString("blob").ifBlank { json.optString("payload") }
        if (blob.isBlank()) {
            // 有些接口直接给数组，没有编码层。
            return json.optJSONArray("items")?.toString() ?: "[]"
        }
        return WallpaperCodec.decode(blob)
    }

    /** 按长边给个分辨率标签，和上游同量级。 */
    private fun resolutionLabel(width: Int, height: Int): String {
        val longSide = maxOf(width, height)
        return when {
            longSide >= 7680 -> "8K"
            longSide >= 5120 -> "5K"
            longSide >= 3840 -> "4K"
            longSide >= 2560 -> "2K"
            longSide >= 1920 -> "超清"
            longSide >= 1280 -> "高清"
            longSide > 0 -> "标清"
            else -> ""
        }
    }

    /** 取 JSON，失败时把错误文案翻译成人话。 */
    private fun fetchJson(url: String): JSONObject {
        val text = try {
            Net.getText(url, readTimeoutMs = 40_000)
        } catch (e: Exception) {
            throw IllegalStateException("拉取数据失败：${e.message ?: e.javaClass.simpleName}", e)
        }
        return try {
            JSONObject(text)
        } catch (e: Exception) {
            throw IllegalStateException("数据不是合法 JSON", e)
        }
    }

}
