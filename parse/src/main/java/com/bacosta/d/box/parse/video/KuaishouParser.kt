/*
 * box 解析层 —— 快手解析器。
 *
 * 移植自 YunX（云析）https://github.com/CYQawa/YunX
 * Copyright (C) 2026 CYQawa
 *
 * 本程序是自由软件：你可以按 GNU Affero 通用公共许可证第 3 版重新分发和/或修改它。
 *
 * 与 YunX 的 data/network/video/KuaishouParser.kt 同源。
 */
package com.bacosta.d.box.parse.video

import com.bacosta.d.box.parse.Media
import com.bacosta.d.box.parse.MediaKind
import com.bacosta.d.box.parse.ParseErrorKind
import com.bacosta.d.box.parse.ParseException
import com.bacosta.d.box.parse.ParseHttp
import com.bacosta.d.box.parse.VideoResult
import org.json.JSONArray
import org.json.JSONObject

/**
 * 快手解析器（视频 + 图集）。
 *
 * - 请求作品页 SSR，从 HTML 里抠出 `window.INIT_STATE`；
 * - 不需要登录；带上账号 Cookie 更稳。
 *
 * 已知限制：完全依赖 `window.INIT_STATE` 的结构，快手改版即失效；CDN 直链有时效性。
 */
object KuaishouParser : VideoParser {

    override val platform: VideoPlatform = VideoPlatform.KUAISHOU

    private const val DEFAULT_REFERER = "https://v.kuaishou.com/"

    /** 取作品页的真实地址：跟随一次重定向（拿不到 Location 就退回原地址）。 */
    private suspend fun resolvePageUrl(url: String, headers: Map<String, String>): String {
        val normalized = if (url.startsWith("http")) url else "https://$url"
        return ParseHttp.expandRedirect(normalized, headers)?.takeIf { it.isNotBlank() } ?: normalized
    }

    override suspend fun parse(link: DetectedVideoLink, cookie: String): VideoResult {
        // ★ UA 与 Referer 必须如此：拿桌面 UA 去请求时，快手返回的是「桌面 SPA 页面」，
        //   里面根本没有 window.INIT_STATE。
        val headers = buildMap {
            put("User-Agent", ParseHttp.UA_IPHONE)
            put("Referer", DEFAULT_REFERER)
            if (cookie.isNotBlank()) put("Cookie", cookie)
        }
        // 先跟随一次重定向再请求真实作品页：short-video 与 /f/ 都是**入口页**，
        // 移动端作品页（v.m.chenzhongtech.com/fw/photo/…）才是带 SSR 数据的那一页。
        val pageUrl = resolvePageUrl(link.url, headers).replace("/fw/long-video/", "/fw/photo/")

        val response = ParseHttp.request(pageUrl, headers = headers)
        ParseHttp.requireSuccess(response, "快手作品页")
        val initJson = ParseHttp.extractInlineJson(response.body, "window.INIT_STATE")
            ?: throw ParseException(ParseErrorKind.UNKNOWN, "快手页面结构变了，没能取到作品数据")
        val photo = findPhoto(initJson)

        val title = jsonString(photo, "caption")
        val videoUrl = firstUrl(photo.optJSONArray("mainMvUrls"))
        val coverUrl = firstUrl(photo.optJSONArray("coverUrls")).orEmpty()
        val imageUrls = atlasImageUrls(photo.optJSONObject("ext_params")?.optJSONObject("atlas"))

        val medias = mutableListOf<Media>()
        if (videoUrl != null) {
            medias += Media(
                url = videoUrl,
                kind = MediaKind.VIDEO,
                fileName = videoFileName(link.id, title),
                headers = headers,
            )
        }
        imageUrls.forEachIndexed { index, url ->
            medias += Media(
                url = url,
                kind = MediaKind.IMAGE,
                fileName = imageFileName(link.id, title, index + 1),
                headers = headers,
            )
        }

        return VideoResult(
            platform = platform,
            title = title,
            // 昵称里常见的 U+3164 是占位空白字符
            author = jsonString(photo, "userName").replace("ㅤ", "").trim(),
            avatar = jsonString(photo, "headUrl"),
            cover = coverUrl,
            text = title,
            timestampSeconds = photo.optLong("timestamp", 0L) / 1000,
            url = link.url,
            medias = medias,
        )
    }

    /** 从 `window.INIT_STATE` 里取出第一个含作品数据的 value。 */
    private fun findPhoto(initJson: String): JSONObject {
        val initState = try {
            JSONObject(initJson)
        } catch (e: Exception) {
            throw ParseException(ParseErrorKind.UNKNOWN, "快手作品数据不是合法 JSON", e)
        }
        for (key in initState.keys()) {
            val photo = initState.optJSONObject(key)?.optJSONObject("photo")
            if (photo != null) return photo
        }
        throw ParseException(ParseErrorKind.UNKNOWN, "快手作品数据里没有作品")
    }

    /** 图集直链：由 CDN 域名 + 路由拼出。 */
    private fun atlasImageUrls(atlas: JSONObject?): List<String> {
        atlas ?: return emptyList()
        val cdn = atlas.optJSONArray("cdnList")?.optJSONObject(0)?.let { jsonString(it, "cdn") }.orEmpty()
        val routes = atlas.optJSONArray("list") ?: return emptyList()
        if (cdn.isBlank()) return emptyList()
        return (0 until routes.length())
            .map { routes.optString(it) }
            .filter { it.isNotBlank() }
            .map { route -> "https://$cdn/$route" }
    }

    /** 从 CdnUrl 数组里取第一条有 url 的。 */
    private fun firstUrl(nodes: JSONArray?): String? {
        if (nodes == null) return null
        for (i in 0 until nodes.length()) {
            val url = nodes.optJSONObject(i)?.let { jsonString(it, "url") }.orEmpty()
            if (url.isNotBlank()) return url
        }
        return null
    }

    /** 兜底名里的 id：短链一路跳过来时 id 可能为空，用时间戳避免重名。 */
    private fun fallbackName(id: String): String =
        "kuaishou_${id.ifBlank { System.currentTimeMillis().toString(36) }}"

    private fun videoFileName(id: String, title: String): String =
        "${safeFileName(title, fallbackName(id))}.mp4"

    private fun imageFileName(id: String, title: String, index: Int): String =
        "${safeFileName(title, fallbackName(id))}_$index.jpg"

    /** 缺失或 JSON `null` 一律当成空串。 */
    private fun jsonString(node: JSONObject, key: String): String =
        if (node.isNull(key)) "" else node.optString(key, "")
}
