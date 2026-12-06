package com.bacosta.d.box.wall

import org.json.JSONArray
import org.json.JSONObject

/**
 * wallpaper-gallery 的数据模型。
 *
 * 字段命名沿用上游 JSON（snake / camel 混用是上游原样），
 * 这里只补上 box 需要而上游没有的东西：系列 id、归一化后的图片 URL。
 */

/** 一个分类（上游 `index.json` 解码后的数组元素）。 */
data class WallpaperCategory(
    val id: String,
    val name: String,
    val count: Int,
    val file: String,
    val subcategories: List<String>,
) {
    companion object {
        fun fromJson(json: JSONObject): WallpaperCategory {
            val subs = json.optJSONArray("subcategories")
                ?.let { array ->
                    buildList {
                        for (i in 0 until array.length()) {
                            val sub = array.optJSONObject(i) ?: continue
                            val name = sub.optString("name").trim()
                            if (name.isNotEmpty()) add(name)
                        }
                    }
                }
                .orEmpty()
            return WallpaperCategory(
                id = json.optString("id").ifBlank { json.optString("name") },
                name = json.optString("name").ifBlank { json.optString("id") },
                count = json.optInt("count"),
                file = json.optString("file"),
                subcategories = subs,
            )
        }
    }
}

/** 分辨率标签（上游给的是 `{width,height,label,type}`）。 */
data class WallpaperResolution(
    val width: Int,
    val height: Int,
    val label: String,
) {
    companion object {
        val UNKNOWN = WallpaperResolution(0, 0, "")

        fun fromJson(json: JSONObject?): WallpaperResolution {
            if (json == null) return UNKNOWN
            return WallpaperResolution(
                width = json.optInt("width"),
                height = json.optInt("height"),
                label = json.optString("label"),
            )
        }
    }
}

/** 一张壁纸。 */
data class Wallpaper(
    val id: String,
    val series: String,
    val filename: String,
    val title: String,
    val description: String,
    val category: String,
    val subcategory: String,
    val tags: List<String>,
    val sizeBytes: Long,
    val format: String,
    val createdAt: String,
    val cdnTag: String,
    /** 原图相对路径，例如 `/wallpaper/desktop/插画/国风/x.jpg`。 */
    val path: String,
    /** 缩略图相对路径，例如 `/thumbnail/desktop/插画/国风/x.webp`。 */
    val thumbnailPath: String,
    val previewPath: String,
    val resolution: WallpaperResolution,
    /** 动态壁纸才有。 */
    val mediaType: String,
    val durationSeconds: Double,
    /** Bing 专用：官方取图路径片段（形如 `/th?id=OHR.XXX`），其它系列为空。 */
    val urlBase: String = "",
) {
    val isVideo: Boolean get() = mediaType == "video"

    /** 卡片比例：桌面 16:10、手机 9:16、头像 1:1、Bing / 视频 16:9。 */
    val aspectRatio: Float
        get() = when {
            isVideo && (category == "mobile" || category == "social-cover") -> 9f / 16f
            isVideo -> 16f / 9f
            // 手机壁纸、小米壁纸、厂商壁纸都是竖图。
            series == "mobile" || series == "mi" || series == "vendor" -> 9f / 16f
            series == "avatar" -> 1f
            series == "bing" -> 16f / 9f
            else -> 16f / 10f
        }

    /** 展示名：优先用上游给的标题，其次文件名，最后分类。 */
    val displayName: String
        get() = title.ifBlank {
            filename.substringBeforeLast('.').ifBlank { category.ifBlank { "壁纸" } }
        }

    companion object {
        fun fromJson(json: JSONObject, series: String): Wallpaper {
            val tags = json.optJSONArray("tags")
                ?.let { array ->
                    buildList {
                        for (i in 0 until array.length()) {
                            val tag = array.optString(i).trim()
                            if (tag.isNotEmpty()) add(tag)
                        }
                    }
                }
                .orEmpty()
            val keywords = json.optJSONArray("keywords")
                ?.let { array ->
                    buildList {
                        for (i in 0 until array.length()) {
                            val keyword = array.optString(i).trim()
                            if (keyword.isNotEmpty()) add(keyword)
                        }
                    }
                }
                .orEmpty()
            // 视频的标题与描述放在 ai 字段里。
            val ai = json.optJSONObject("ai")
            val title = json.optString("displayTitle").ifBlank {
                ai?.optString("displayTitle").orEmpty()
            }.ifBlank { json.optString("filename").substringBeforeLast('.') }
            val description = json.optString("description").ifBlank {
                ai?.optString("description").orEmpty()
            }
            return Wallpaper(
                id = json.optString("id"),
                series = series,
                filename = json.optString("filename"),
                title = title,
                description = description,
                category = json.optString("category"),
                subcategory = json.optString("subcategory"),
                tags = (tags + keywords).distinct(),
                sizeBytes = json.optLong("size"),
                format = json.optString("format"),
                createdAt = json.optString("createdAt"),
                cdnTag = json.optString("cdnTag"),
                path = json.optString("path"),
                thumbnailPath = json.optString("thumbnailPath"),
                previewPath = json.optString("previewPath"),
                resolution = WallpaperResolution.fromJson(json.optJSONObject("resolution")),
                mediaType = json.optString("mediaType"),
                durationSeconds = json.optDouble("duration", 0.0),
            )
        }
    }
}

/** Bing 每日壁纸（结构与普通系列不同）。 */
data class BingWallpaper(
    val date: String,
    val title: String,
    val copyright: String,
    val copyrightLink: String,
    /** Bing 的取图路径片段，形如 `/th?id=OHR.XXX_ZH-CN%401234567`。 */
    val urlBase: String,
) {
    companion object {
        fun fromJson(json: JSONObject): BingWallpaper = BingWallpaper(
            date = json.optString("date"),
            title = json.optString("title"),
            copyright = json.optString("copyright"),
            copyrightLink = json.optString("copyrightlink"),
            urlBase = json.optString("urlbase"),
        )
    }
}

/** 解析一个 JSON 数组为壁纸列表。 */
fun JSONArray.toWallpapers(series: String): List<Wallpaper> = buildList {
    for (i in 0 until length()) {
        val obj = optJSONObject(i) ?: continue
        add(Wallpaper.fromJson(obj, series))
    }
}
