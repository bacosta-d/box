/*
 * box 解析层 —— AcFun 解析器。
 *
 * 移植自 YunX（云析）https://github.com/CYQawa/YunX
 * Copyright (C) 2026 CYQawa
 *
 * 本程序是自由软件：你可以按 GNU Affero 通用公共许可证第 3 版重新分发和/或修改它。
 *
 * 与 YunX 的 data/network/video/AcFunParser.kt 同源。
 */
package com.bacosta.d.box.parse.video

import com.bacosta.d.box.parse.Media
import com.bacosta.d.box.parse.MediaKind
import com.bacosta.d.box.parse.ParseErrorKind
import com.bacosta.d.box.parse.ParseException
import com.bacosta.d.box.parse.ParseHttp
import com.bacosta.d.box.parse.VideoResult
import java.text.SimpleDateFormat
import java.util.Locale
import org.json.JSONObject

/**
 * AcFun 解析器。
 *
 * 作品页带 `ajaxpipe=1` 时会直接把 `window.videoInfo` 内嵌在返回的 HTML 里，
 * 从中取到 `currentVideoInfo.ksPlayJson`（一段**再嵌一层的 JSON 字符串**），
 * 其 `adaptationSet[0].representation` 是各清晰度的 m3u8 直链数组。
 */
object AcFunParser : VideoParser {

    override val platform: VideoPlatform = VideoPlatform.ACFUN

    private const val REFERER = "https://www.acfun.cn/"

    override suspend fun parse(link: DetectedVideoLink, cookie: String): VideoResult {
        val url = "https://www.acfun.cn/v/ac${link.id}?quickViewId=videoInfo_new&ajaxpipe=1"
        val headers = buildMap {
            put("User-Agent", ParseHttp.UA_CHROME)
            put("Referer", REFERER)
            if (cookie.isNotBlank()) put("Cookie", cookie)
        }
        val html = ParseHttp.getText(url, headers, "AcFun 视频")

        val raw = ParseHttp.extractInlineJson(html, "window.videoInfo")
            ?: throw ParseException(ParseErrorKind.NOT_FOUND, "没有取到 AcFun 视频信息")
        // 这段内嵌 JSON 被转义了两层：先还原 `\\"` → `\"`，再把 `\"` → `"`，否则 JSONObject 解析不了
        val jsonText = ParseHttp.unescapeQuotes(raw.replace("\\\\\"", "\\\""))
        val info = runCatching { JSONObject(jsonText) }.getOrElse {
            throw ParseException(ParseErrorKind.UNKNOWN, "AcFun 视频信息解析失败", it)
        }

        val title = info.str("title")
        val description = info.str("description")
        val m3u8Url = pickM3u8(info)
            ?: throw ParseException(ParseErrorKind.UNKNOWN, "AcFun 没有返回可用的视频流")

        return VideoResult(
            platform = platform,
            title = title,
            author = info.optJSONObject("user")?.str("name").orEmpty(),
            cover = info.str("coverUrl"),
            text = description,
            timestampSeconds = parseCreateTime(info.str("createTime")),
            url = link.url,
            medias = listOf(
                Media(
                    url = m3u8Url,
                    kind = MediaKind.VIDEO,
                    fileName = "${safeFileName(title, "${platform.displayName}_${link.id}")}.mp4",
                    isHls = true,
                    headers = mediaHeaders(cookie),
                    quality = "720P",
                ),
            ),
        )
    }

    /**
     * 取某一档 m3u8 地址。
     *
     * 直链数组按 4K → 360P 降序排列，固定取第 4 档（≈720P）；档位不足 4 个时退回首档。
     */
    private fun pickM3u8(info: JSONObject): String? {
        val current = info.optJSONObject("currentVideoInfo") ?: return null
        // ksPlayJson 正常是字符串（要再解析一次），个别版本直接给对象，两种都兜住
        val ksPlay = current.optJSONObject("ksPlayJson")
            ?: runCatching { JSONObject(current.str("ksPlayJson")) }.getOrNull()
            ?: return null
        val representations = ksPlay.optJSONArray("adaptationSet")
            ?.optJSONObject(0)
            ?.optJSONArray("representation") ?: return null
        val urls = (0 until representations.length()).mapNotNull { i ->
            representations.optJSONObject(i)?.str("url")?.takeIf { it.isNotBlank() }
        }
        return urls.getOrNull(3) ?: urls.firstOrNull()
    }

    /** `createTime` 一般是 `2024-12-1`；万一某天变成毫秒/秒时间戳也能兜住。 */
    private fun parseCreateTime(value: String): Long {
        if (value.isBlank()) return 0L
        if (value.all { it.isDigit() }) {
            val number = value.toLongOrNull() ?: return 0L
            return if (number > 1_000_000_000_000L) number / 1000 else number
        }
        return runCatching { SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(value)?.time }
            .getOrNull()?.div(1000) ?: 0L
    }

    private fun mediaHeaders(cookie: String): Map<String, String> = buildMap {
        put("User-Agent", ParseHttp.UA_CHROME)
        put("Referer", REFERER)
        if (cookie.isNotBlank()) put("Cookie", cookie)
    }
}
