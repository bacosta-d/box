package com.bacosta.d.box.wall

import com.bacosta.d.box.Net
import com.bacosta.d.box.core.BoxFormat
import kotlinx.coroutines.Dispatchers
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

    /** 小米主题商店 · 壁纸搜索（免登录，`kind=WALLPAPER`）。 */
    private const val MI_SEARCH = "https://api.zhuti.xiaomi.com/app/v9/uipages/search/WALLPAPER/index"

    /** 小米壁纸的分类关键词；接口按关键词搜，没有独立的分类枚举。 */
    /**
     * 小米壁纸的分类：`搜索关键词 to 界面上显示的名字`。
     *
     * 顺序和名字照搬主题商店「壁纸」页的分类（你想要的我都都有 / 我的Style /
     * 艺术·设计·科技 / 其他分类），只有两处关键词要换：
     * - 「流行动漫」搜 `动漫`：直接用「流行动漫」会被拆词，返回珠宝、流行乐手
     * - 「热门游戏」搜 `游戏`：「热门游戏」一条都搜不到
     * 排行榜（热销/新品/飙升/种草）是另一套榜单接口，不是分类，没有放进来。
     */
    private val MI_CATEGORIES = listOf(
        // 你想要的我都都有
        "热门IP" to "热门IP",
        "系统壁纸" to "系统壁纸",
        "官方壁纸" to "官方壁纸",
        "轻奢商务" to "轻奢商务",
        "女明星" to "女明星",
        "男明星" to "男明星",
        "动漫" to "流行动漫",
        "游戏" to "热门游戏",
        "自然风光" to "自然风光",
        "城市建筑" to "城市建筑",
        "性感美女" to "性感美女",
        "星空银河" to "星空银河",
        "帅哥鲜肉" to "帅哥鲜肉",
        // 我的 Style
        "极简范" to "极简范",
        "中国风" to "中国风",
        "超可爱" to "超可爱",
        "最文艺" to "最文艺",
        "高清护眼" to "高清护眼",
        "文字壁纸" to "文字壁纸",
        // 艺术·设计·科技
        "平铺纹理" to "平铺纹理",
        "纯色壁纸" to "纯色壁纸",
        "炫彩设计" to "炫彩设计",
        "手绘插画" to "手绘插画",
        "酷炫科技" to "酷炫科技",
        // 其他分类
        "抽象" to "抽象",
        "搞笑" to "搞笑",
        "动物" to "动物",
        "生活" to "生活",
        "爱情" to "爱情",
        "人物" to "人物",
        "美食" to "美食",
        "运动" to "运动",
    )

    /** 小米壁纸每页条数（接口固定给 12 条）。 */
    private const val MI_PAGE_SIZE = 12

    /** 厂商原生壁纸仓库。 */
    private const val VENDOR_REPO = "https://api.github.com/repos/kelecn/Built-in-wallpaper/contents"

    /** 原图直链前缀（raw 支持 Range，下载可以断点）。 */
    private const val VENDOR_RAW = "https://raw.githubusercontent.com/kelecn/Built-in-wallpaper/master"

    /** 图片缩放服务：只为九宫格生成小图，原图仍走 raw。 */
    private const val RESIZE = "https://wsrv.nl/"

    /** 仓库里的品牌目录 → 中文名。 */
    private val VENDOR_BRANDS = listOf(
        "Samsung" to "三星",
        "Huawei" to "华为",
        "Xiaomi" to "小米",
        "OPPO" to "OPPO",
        "VIVO" to "vivo",
        "OnePlus" to "一加",
        "Google" to "谷歌 Pixel",
        "Meizu" to "魅族",
        "Motorola" to "摩托罗拉",
        "Sony" to "索尼",
        "Nokia" to "诺基亚",
        "HTC" to "HTC",
        "LG" to "LG",
        "Lenovo" to "联想",
        "ZTE" to "中兴",
        "Meitu" to "美图",
        "Elephone" to "Elephone",
        "Android" to "安卓原生",
        "Apple" to "苹果",
    )

    /** 支持的系列。 */
    enum class Series(
        val id: String,
        val label: String,
        /** 是否在界面里开放；关掉的项直接不显示，避免点进去一片空白。 */
        val enabled: Boolean = true,
        /** 支持翻页（「换一批」= 下一页）。 */
        val isPaged: Boolean = false,
        val isDaily: Boolean = false,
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

        /**
         * 小米主题商店的壁纸专区（`productType=WALLPAPER`）。
         *
         * 走商店的搜索接口按关键词取，返回 12 条一页、`cardStart` 翻页；
         * 图标是 1080×1920 的 webp，正好是常见的手机壁纸尺寸，可直接设壁纸。
         */
        MI("mi", "小米壁纸", isPaged = true),

        /**
         * 厂商原生壁纸：开源仓库 `kelecn/Built-in-wallpaper` 收的 19 个品牌原厂壁纸。
         *
         * 走 GitHub contents 接口列目录、raw 取原图（支持 Range），
         * 缩略图借 wsrv.nl 现场缩放，避免为了九宫格去下十几 MB 的 PNG。
         */
        VENDOR("vendor", "厂商壁纸");

        companion object {
            /** 界面上可选的系列。 */
            val visible: List<Series> get() = entries.filter { it.enabled }

            fun fromId(id: String): Series = entries.firstOrNull { it.id == id } ?: MOBILE
        }
    }

    /** 读取一个系列的分类列表（优先缓存）。 */
    suspend fun categories(series: Series, forceRefresh: Boolean = false): List<WallpaperCategory> =
        withContext(Dispatchers.IO) {
            if (series == Series.VENDOR) return@withContext vendorCategories()
            if (series == Series.MI) return@withContext miCategories()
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
        if (series == Series.VENDOR) return@withContext vendorCategories()
        if (series == Series.MI) return@withContext miCategories()
        if (series.isDaily) return@withContext bingCategories()
        val key = "${series.id}/index"
        memoryCategories[key]?.let { return@withContext it }
        val text = WallpaperCache.read(key) ?: return@withContext null
        parseCategories(text).also { memoryCategories[key] = it }
    }

    /** 分类数据是否是陈旧的（没有缓存也算陈旧）。 */
    fun categoriesStale(series: Series): Boolean {
        if (series.isDaily) return false
        val age = WallpaperCache.ageMillis("${series.id}/index")
        return age < 0 || age > WallpaperCache.INDEX_TTL_MS
    }

    /** 缓存年龄（毫秒），没有缓存返回 -1；界面用来显示「x 小时前」。 */
    fun categoriesAge(series: Series): Long = WallpaperCache.ageMillis("${series.id}/index")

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
        if (series == Series.VENDOR) return@withContext vendorItems(file)
        if (series == Series.MI) return@withContext miItems(file, page)
        if (series.isDaily) return@withContext if (file.isBlank()) latestBingItems() else bingItems(file)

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

    /**
     * 只读缓存里的条目（不联网、不管是否过期）。
     *
     * 只有「图库本体」的系列用这套缓存格式（`v1.` 编码的条目数组）；
     * Bing / 小米 / 厂商各有各的响应结构，走不到这里，直接返回 null。
     *
     * ★ 解析必须包一层：缓存文件可能是别的结构（比如厂商壁纸缓存的是
     * GitHub 目录数组），裸解析会抛异常，而调用点不在异常保护里，会直接把 App 崩掉。
     */
    suspend fun peekItems(series: Series, file: String): List<Wallpaper>? = withContext(Dispatchers.IO) {
        if (series.isDaily || series.isPaged || series == Series.VENDOR) return@withContext null
        val key = "${series.id}/items/$file"
        memoryItems[key]?.let { return@withContext it }
        val text = WallpaperCache.read(key) ?: return@withContext null
        runCatching { parseItems(text, series.id) }
            .getOrNull()
            ?.also { memoryItems[key] = it }
    }

    /** 条目缓存是否陈旧。 */
    fun itemsStale(series: Series, file: String): Boolean {
        if (series.isDaily) return true
        val age = WallpaperCache.ageMillis("${series.id}/items/$file")
        return age < 0 || age > WallpaperCache.ITEMS_TTL_MS
    }

    // ------------------------------------------------------------------
    // 厂商原生壁纸（开源仓库 kelecn/Built-in-wallpaper）
    // ------------------------------------------------------------------

    private fun vendorCategories(): List<WallpaperCategory> = VENDOR_BRANDS.map { (dir, label) ->
        WallpaperCategory(id = dir, name = label, count = 0, file = dir, subcategories = emptyList())
    }

    /**
     * 列出一个品牌目录下的原图。
     *
     * GitHub contents 接口一次返回整目录（三星 400 多条），
     * 未登录限流 60 次/小时，所以按品牌落盘缓存 12 小时，翻来翻去只算一次。
     */
    private fun vendorItems(brand: String): List<Wallpaper> {
        val dir = brand.ifBlank { VENDOR_BRANDS.first().first }
        val label = VENDOR_BRANDS.firstOrNull { it.first == dir }?.second ?: dir
        val cacheKey = "vendor/items/$dir"

        val text = WallpaperCache.read(cacheKey, WallpaperCache.ITEMS_TTL_MS)
            ?: runCatching {
                Net.getText(
                    "$VENDOR_REPO/$dir",
                    headers = mapOf(
                        "Accept" to "application/vnd.github+json",
                        "User-Agent" to com.bacosta.d.box.core.BoxAgents.BOX,
                    ),
                    readTimeoutMs = 30_000,
                ).also { WallpaperCache.write(cacheKey, it) }
            }.getOrElse { error ->
                // 拉不到就用旧缓存，别让分类点开是空的。
                WallpaperCache.read(cacheKey)
                    ?: throw IllegalStateException(
                        "拉取${label}壁纸失败：${error.message ?: error.javaClass.simpleName}",
                        error,
                    )
            }

        val array = JSONArray(text)
        val out = mutableListOf<Wallpaper>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            if (obj.optString("type") != "file") continue
            val name = obj.optString("name")
            val extension = name.substringAfterLast('.', "").lowercase()
            if (extension !in setOf("png", "jpg", "jpeg", "webp")) continue
            val raw = "$VENDOR_RAW/$dir/" + encSegment(name)
            out += Wallpaper(
                id = "vendor-$dir-$name",
                series = Series.VENDOR.id,
                filename = name,
                title = name.substringBeforeLast('.')
                    .replace(UNDERSCORE_DASH, " ")
                    .trim(),
                description = "",
                category = label,
                // 标题就是文件名，副标题补「品牌 · 原图大小」，别让品牌重复显示两遍。
                subcategory = buildString {
                    append(label)
                    val bytes = obj.optLong("size")
                    if (bytes > 0) {
                        append(" · ")
                        append(formatBytes(bytes))
                    }
                },
                tags = listOf(label),
                sizeBytes = obj.optLong("size"),
                format = extension.uppercase(),
                createdAt = "",
                cdnTag = "",
                path = raw,
                thumbnailPath = resized(raw, 400),
                previewPath = resized(raw, 1280),
                resolution = WallpaperResolution.UNKNOWN,
                mediaType = "",
                durationSeconds = 0.0,
            )
        }
        return out
    }

    /** 让 wsrv.nl 现场缩一张小图，九宫格用。 */
    private fun resized(raw: String, width: Int): String =
        "$RESIZE?url=${encSegment(raw)}&w=$width&output=webp&q=65"

    // ------------------------------------------------------------------
    // 小米壁纸（主题商店 WALLPAPER 专区）
    // ------------------------------------------------------------------

    private fun miCategories(): List<WallpaperCategory> = MI_CATEGORIES.map { (keyword, label) ->
        // file 存搜索关键词，界面上显示 label。
        WallpaperCategory(id = label, name = label, count = 0, file = keyword, subcategories = emptyList())
    }

    /**
     * 取一页小米壁纸。
     *
     * `originalImageUrl` 实测是 1080×1920 的 webp（约 240 KB），
     * 已经是可直接当手机壁纸的尺寸；`imageUrl` 是压缩更狠的缩略图。
     */
    private fun miItems(keyword: String, page: Int): List<Wallpaper> {
        val word = keyword.ifBlank { MI_CATEGORIES.first().first }
        val label = MI_CATEGORIES.firstOrNull { it.first == word }?.second ?: word
        val pageNo = page.coerceAtLeast(1)
        val start = (pageNo - 1) * MI_PAGE_SIZE
        val cacheKey = "mi/items/$word/$pageNo"

        val text = WallpaperCache.read(cacheKey, WallpaperCache.ITEMS_TTL_MS)
            ?: run {
                val query = BoxFormat.queryString(
                    linkedMapOf("keywords" to word, "cardStart" to start.toString()),
                )
                Net.getText(
                    "$MI_SEARCH?$query",
                    headers = mapOf(
                        "Accept" to "application/json",
                        "User-Agent" to "okhttp/3.12.2",
                    ),
                    readTimeoutMs = 30_000,
                ).also { WallpaperCache.write(cacheKey, it) }
            }

        val root = JSONObject(text)
        val cards = root.optJSONObject("apiData")?.optJSONArray("cards") ?: JSONArray()
        val out = mutableListOf<Wallpaper>()
        for (i in 0 until cards.length()) {
            val products = cards.optJSONObject(i)?.optJSONArray("products") ?: continue
            for (j in 0 until products.length()) {
                val obj = products.optJSONObject(j) ?: continue
                val uuid = obj.optString("productUuid").ifBlank { obj.optString("uuid") }
                val original = obj.optString("originalImageUrl").ifBlank {
                    obj.optString("imageUrl")
                }
                if (uuid.isBlank() || original.isBlank()) continue
                val downloads = obj.optInt("downloadCount")
                out += Wallpaper(
                    id = "mi-$uuid",
                    series = Series.MI.id,
                    filename = "$uuid.webp",
                    title = obj.optString("name").ifBlank { label },
                    description = obj.optString("authorName"),
                    category = label,
                    subcategory = if (downloads > 0) "下载 ${formatCount(downloads)}" else "",
                    tags = listOfNotNull(word, obj.optString("name").takeIf { it.isNotBlank() }),
                    // 商店的 fileSizeInKB 名不副实（按 KB 算是几百 MB，按字节才算正常），
                    // 拿不准就别显示，免得详情页给出离谱的「原图大小」。
                    sizeBytes = 0,
                    format = "WEBP",
                    createdAt = "",
                    cdnTag = "",
                    path = original,
                    thumbnailPath = obj.optString("imageUrl").ifBlank { original },
                    previewPath = original,
                    // 接口不给真实像素，预览实测是 1080×1920。
                    resolution = WallpaperResolution(1080, 1920, "1080P"),
                    mediaType = "",
                    durationSeconds = 0.0,
                )
            }
        }
        return out
    }

    /** 字节数转「1.2 MB」这种文案。 */
    private fun formatBytes(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB")
        var value = bytes.toDouble()
        var index = 0
        while (value >= 1024 && index < units.lastIndex) {
            value /= 1024
            index++
        }
        return if (index == 0) {
            "${value.toInt()} ${units[index]}"
        } else {
            String.format(java.util.Locale.US, "%.1f %s", value, units[index])
        }
    }

    /** 下载量做成「1.2 万」这种短文案。 */
    private fun formatCount(value: Int): String = when {
        value >= 100_000_000 -> "${value / 100_000_000} 亿"
        value >= 10_000 -> "${value / 10_000}.${(value % 10_000) / 1_000} 万"
        else -> value.toString()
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

    /** Bing 元数据转成统一的壁纸条目（Bing 的元数据没有路径，只有 `urlbase`，图片由 [bingUrl] 现拼）。 */
    private fun bingToWallpapers(items: List<BingWallpaper>): List<Wallpaper> =
        items.map { bing ->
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

    private suspend fun bingItems(year: String): List<Wallpaper> =
        bingToWallpapers(bingYear(year))

    /**
     * 最新的 Bing 壁纸条目（每日必应卡片用）。
     *
     * 不直接取 `Calendar.YEAR` 拼年度文件：上游按年生成 JSON，跨年时新一年份的
     * `2027.json` 往往还没生成，直接请求会拿到 404 的 HTML 错误页。
     * 这里按 `index.json` 里的年份倒序找第一个能读到的年度文件，
     * 年度文件缺失时也能自动退回上一个可用年份。
     */
    suspend fun latestBingItems(): List<Wallpaper> = withContext(Dispatchers.IO) {
        val years = runCatching {
            bingYearsWithCount().map { it.first }.distinct().sortedDescending()
        }.getOrDefault(emptyList())
        var lastError: Throwable? = null
        for (year in years) {
            val items = runCatching { bingYear(year.toString()) }.getOrElse {
                lastError = it
                null
            }
            if (items != null) return@withContext bingToWallpapers(items)
        }
        throw lastError ?: IllegalStateException("没有可用的必应壁纸数据")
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

    /** 厂商目录名里的下划线 / 连字符转成空格。 */
    private val UNDERSCORE_DASH = Regex("[_-]+")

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
        if (wallpaper.series == Series.BING.id) return bingUrl(wallpaper.urlBase, kind)
        // 厂商商店直接给完整图片地址（小米壁纸就是），按用途取对应字段即可。
        if (wallpaper.path.startsWith("http")) {
            val picked = when (kind) {
                Kind.THUMBNAIL -> wallpaper.thumbnailPath
                Kind.PREVIEW -> wallpaper.previewPath
                Kind.ORIGINAL -> wallpaper.path
            }
            return picked.ifBlank { wallpaper.path }
        }
        val relative = relativePath(wallpaper, kind)
        if (relative.isBlank()) return ""
        if (wallpaper.isVideo) return "$R2_BASE${encodePath(relative)}"
        val tag = wallpaper.cdnTag.ifBlank { FALLBACK_TAG }
        return "$IMAGE_BASE/$tag${encodePath(relative)}"
    }

    /** 同一张图的备用地址（jsDelivr 直连；Bing 与动态壁纸没有备用）。 */
    fun fallbackUrls(wallpaper: Wallpaper, kind: Kind = Kind.ORIGINAL): List<String> {
        if (wallpaper.series == Series.BING.id) return emptyList()
        if (wallpaper.path.startsWith("http")) return emptyList()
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

    /** 单段 URL 编码（不编码斜杠）。 */
    private fun encSegment(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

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
