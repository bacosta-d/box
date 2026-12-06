package com.bacosta.d.box.wall

import com.bacosta.d.box.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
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

    /** 支持的系列。 */
    enum class Series(
        val id: String,
        val label: String,
        /** 是否在界面里开放；关掉的项直接不显示，避免点进去一片空白。 */
        val enabled: Boolean = true,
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

        BING("bing", "每日 Bing", isDaily = true);

        companion object {
            /** 界面上可选的系列。 */
            val visible: List<Series> get() = entries.filter { it.enabled }

            fun fromId(id: String): Series = entries.firstOrNull { it.id == id } ?: MOBILE
        }
    }

    /** 读取一个系列的分类列表。 */
    suspend fun categories(series: Series): List<WallpaperCategory> = withContext(Dispatchers.IO) {
        // Bing 的 index.json 里没有分类 blob，只有年份列表。
        if (series.isDaily) {
            return@withContext bingYearsWithCount().map { (year, count) ->
                WallpaperCategory(
                    id = year.toString(),
                    name = "${year} 年",
                    count = count,
                    file = year.toString(),
                    subcategories = emptyList(),
                )
            }
        }
        val json = fetchJson("$DATA_BASE/${series.id}/index.json")
        val decoded = decodePayload(json)
        val array = JSONArray(decoded)
        buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                add(WallpaperCategory.fromJson(obj))
            }
        }
    }

    /** 读取一个系列的最新条目（`latest.json`），首屏用。 */
    suspend fun latest(series: Series): List<Wallpaper> = withContext(Dispatchers.IO) {
        val json = fetchJson("$DATA_BASE/${series.id}/latest.json")
        decodeWallpapers(json, series.id)
    }

    /**
     * 读取某个分类下的全部条目。
     *
     * 分类文件名带中文（如 `插画.json`），需要编码后再拼 URL。
     */
    suspend fun categoryItems(series: Series, file: String): List<Wallpaper> =
        withContext(Dispatchers.IO) {
            if (series.isDaily) {
                val year = file.ifBlank { "2026" }
                return@withContext bingItems(year)
            }
            val encoded = file.split('/').joinToString("/") { segment ->
                URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
            }
            val json = fetchJson("$DATA_BASE/${series.id}/$encoded")
            decodeWallpapers(json, series.id)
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
        val json = fetchJson("$DATA_BASE/bing/$year.json")
        val items = json.optJSONArray("items") ?: JSONArray()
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
        val json = fetchJson("$DATA_BASE/bing/index.json")
        val years = json.optJSONArray("years") ?: JSONArray()
        buildList {
            for (i in 0 until years.length()) {
                val obj = years.optJSONObject(i) ?: continue
                val year = obj.optInt("year")
                if (year > 0) add(year to obj.optInt("count"))
            }
        }
    }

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
        val relative = relativePath(wallpaper, kind)
        if (relative.isBlank()) return ""
        if (wallpaper.isVideo) return "$R2_BASE${encodePath(relative)}"
        val tag = wallpaper.cdnTag.ifBlank { FALLBACK_TAG }
        return "$IMAGE_BASE/$tag${encodePath(relative)}"
    }

    /** 同一张图的备用地址（jsDelivr 直连；Bing 与动态壁纸没有备用）。 */
    fun fallbackUrls(wallpaper: Wallpaper, kind: Kind = Kind.ORIGINAL): List<String> {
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

    /** 解码出一个壁纸数组。 */
    private fun decodeWallpapers(json: JSONObject, series: String): List<Wallpaper> {
        val blob = json.optString("blob").ifBlank { json.optString("payload") }
        val text = if (blob.isBlank()) {
            json.optJSONArray("items")?.toString() ?: "[]"
        } else {
            WallpaperCodec.decode(blob)
        }
        return JSONArray(text).toWallpapers(series)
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

    /** 缓存目录（放 app 私有目录，不占公共存储）。 */
    fun cacheDir(context: android.content.Context): File =
        File(context.filesDir, "wallpaper-gallery").apply { mkdirs() }
}
