/*
 * box 解析层 —— 哔哩哔哩视频解析。
 *
 * 移植自 YunX（云析）https://github.com/CYQawa/YunX
 * Copyright (C) 2026 CYQawa
 *
 * 本程序是自由软件：你可以按 GNU Affero 通用公共许可证第 3 版重新分发和/或修改它。
 *
 * 与 YunX 的 data/network/video/BilibiliParser.kt 同源。
 */
package com.bacosta.d.box.parse.video

import com.bacosta.d.box.parse.Media
import com.bacosta.d.box.parse.MediaKind
import com.bacosta.d.box.parse.ParseErrorKind
import com.bacosta.d.box.parse.ParseException
import com.bacosta.d.box.parse.ParseHttp
import com.bacosta.d.box.parse.VideoResult
import org.json.JSONObject

/**
 * 哔哩哔哩视频解析。
 *
 * 数据来源（都是公开的 web 接口，未登录也能用）：
 * 1. `x/web-interface/view` 取 bvid/aid/cid/标题/作者/封面/时长；
 * 2. `x/player/playurl` 取视频流。
 *
 * ★ 已登录时优先取 DASH 高清（音视频分离的两路流）；未登录退回单文件 durl。
 *
 * 已知限制：只解析**第一个分P**；番剧/课程不在识别范围内。
 */
object BilibiliParser : VideoParser {

    override val platform: VideoPlatform = VideoPlatform.BILIBILI

    private const val VIEW_URL = "https://api.bilibili.com/x/web-interface/view"
    private const val PLAY_URL = "https://api.bilibili.com/x/player/playurl"
    private const val NAV_URL = "https://api.bilibili.com/x/web-interface/nav"

    /** 页面/接口请求头：Referer 必须是 bilibili.com，否则会被风控挡。 */
    private fun apiHeaders(cookie: String): Map<String, String> = buildMap {
        put("User-Agent", ParseHttp.UA_CHROME)
        put("Referer", "https://www.bilibili.com/")
        if (cookie.isNotBlank()) put("Cookie", cookie)
    }

    /**
     * 下载直链的请求头。
     *
     * ★ 必须带 `Referer`：B 站 CDN（upos-*.bilivideo.com）会校验来源，缺了直接 403。
     */
    private fun mediaHeaders(cookie: String): Map<String, String> = buildMap {
        put("User-Agent", ParseHttp.UA_CHROME)
        put("Referer", "https://www.bilibili.com/")
        if (cookie.isNotBlank()) put("Cookie", cookie)
    }

    /**
     * 登录态校验：`nav` 接口顺带返回用户名，可以直接作为昵称。
     *
     * ★ `isLogin` 是 JSON 布尔值，必须用 `optBoolean` 读：Android 的 org.json 不会把
     *   Boolean 转成 int，`optInt("isLogin")` 恒得 0，会让所有合法 Cookie 都被判「校验不通过」。
     */
    override suspend fun validateCookie(cookie: String): String? {
        if (cookie.isBlank()) return null
        val json = runCatching {
            ParseHttp.getJson(NAV_URL, apiHeaders(cookie), "B 站登录状态")
        }.getOrNull() ?: return null
        val data = json.optJSONObject("data") ?: return null
        if (!data.optBoolean("isLogin")) return null
        return data.optString("uname")
    }

    override suspend fun parse(link: DetectedVideoLink, cookie: String): VideoResult {
        val viewUrl = if (link.id.startsWith("BV", ignoreCase = true)) {
            "$VIEW_URL?bvid=${link.id}"
        } else {
            "$VIEW_URL?aid=${link.id.removePrefix("av")}"
        }
        val view = ParseHttp.getJson(viewUrl, apiHeaders(cookie), "B 站视频信息")
        if (view.optInt("code") != 0) {
            throw ParseException(
                ParseErrorKind.NOT_FOUND,
                "B 站接口报错 ${view.optInt("code")}：${view.optString("message")}",
            )
        }
        val data = view.optJSONObject("data")
            ?: throw ParseException(ParseErrorKind.UNKNOWN, "B 站接口没有返回 data")

        val bvid = data.optString("bvid")
        val cid = data.optJSONArray("pages")?.optJSONObject(0)?.optLong("cid") ?: data.optLong("cid")
        if (bvid.isBlank() || cid <= 0L) {
            throw ParseException(ParseErrorKind.UNKNOWN, "B 站接口没有返回 bvid/cid")
        }

        val title = data.optString("title")
        val fileBase = safeFileName(title, "bilibili_$bvid")

        // ① 已登录才试 DASH 高清
        if (cookie.isNotBlank()) {
            dashQuality(bvid, cid, cookie)?.let { dash ->
                return buildResult(
                    data = data,
                    bvid = bvid,
                    media = Media(
                        url = dash.videoUrl,
                        kind = MediaKind.VIDEO,
                        fileName = "$fileBase.mp4",
                        headers = mediaHeaders(cookie),
                        quality = qualityLabel(dash.quality),
                        audioUrl = dash.audioUrl,
                        audioHeaders = mediaHeaders(cookie),
                    ),
                )
            }
        }

        // ② 退回单文件 durl：能直接下载播放，代价是清晰度偏低
        val play = ParseHttp.getJson(
            "$PLAY_URL?bvid=$bvid&cid=$cid&qn=80&fnval=1&fnver=0&fourk=1&platform=html5&high_quality=1",
            apiHeaders(cookie),
            "B 站播放地址",
        )
        val playData = play.optJSONObject("data")
        val durl = playData?.optJSONArray("durl")
        if (durl == null || durl.length() == 0) {
            throw ParseException(
                ParseErrorKind.UNSUPPORTED,
                "B 站没有返回可用的视频流（code=${play.optInt("code")} ${play.optString("message")}）",
            )
        }
        val first = durl.optJSONObject(0)
            ?: throw ParseException(ParseErrorKind.UNKNOWN, "B 站视频流是空的")
        val url = first.optString("url")
        if (url.isBlank()) {
            throw ParseException(ParseErrorKind.BLOCKED, "B 站没有返回下载地址")
        }

        return buildResult(
            data = data,
            bvid = bvid,
            media = Media(
                url = httpsUrl(url),
                kind = MediaKind.VIDEO,
                fileName = "$fileBase.mp4",
                size = first.optLong("size", -1L),
                headers = mediaHeaders(cookie),
                quality = qualityLabel(playData.optInt("quality")),
            ),
        )
    }

    /** 组装解析结果（DASH 与单文件两条路径共用）。 */
    private fun buildResult(data: JSONObject, bvid: String, media: Media): VideoResult =
        VideoResult(
            platform = platform,
            title = data.optString("title"),
            author = data.optJSONObject("owner")?.optString("name").orEmpty(),
            avatar = data.optJSONObject("owner")?.optString("face").orEmpty(),
            cover = httpsUrl(data.optString("pic")),
            text = data.optString("desc"),
            timestampSeconds = data.optLong("pubdate"),
            url = "https://www.bilibili.com/video/$bvid",
            medias = listOf(media),
        )

    /** DASH 分轨直链（视频轨 + 音轨 + 清晰度编号）。 */
    private data class DashStream(val videoUrl: String, val audioUrl: String, val quality: Int)

    /**
     * 取 DASH 分轨直链：视频轨取清晰度最高的一路、音轨取码率最高的一路。
     *
     * ★ `fnval=4048` 是「DASH + HDR + 4K + 杜比」的组合位；`qn=120` 表示「能给多高给多高」。
     *   任何一步不对都返回 null，由调用方退回单文件路径 —— 宁可低清可用，也不要在这里抛错。
     */
    private suspend fun dashQuality(bvid: String, cid: Long, cookie: String): DashStream? {
        val json = runCatching {
            ParseHttp.getJson(
                "$PLAY_URL?bvid=$bvid&cid=$cid&qn=120&fnval=4048&fnver=0&fourk=1",
                apiHeaders(cookie),
                "B 站 DASH",
            )
        }.getOrNull() ?: return null
        val dash = json.optJSONObject("data")?.optJSONObject("dash") ?: return null
        val videos = dash.optJSONArray("video") ?: return null
        val audios = dash.optJSONArray("audio") ?: return null

        val bestVideo = (0 until videos.length())
            .mapNotNull { videos.optJSONObject(it) }
            .maxByOrNull { it.optInt("id") } ?: return null
        val bestAudio = (0 until audios.length())
            .mapNotNull { audios.optJSONObject(it) }
            .maxByOrNull { it.optInt("id") } ?: return null

        // 直链字段名有两种（baseUrl / base_url），且可能被下发成 JSON null
        val videoUrl = bestVideo.dashUrl() ?: return null
        val audioUrl = bestAudio.dashUrl() ?: return null
        return DashStream(videoUrl = videoUrl, audioUrl = audioUrl, quality = bestVideo.optInt("id"))
    }

    private fun JSONObject.dashUrl(): String? =
        (optString("baseUrl").takeIf { it.isNotBlank() } ?: optString("base_url"))
            .takeIf { it.isNotBlank() && it != "null" }
            ?.let { httpsUrl(it) }

    /** B 站清晰度编号 → 展示文案。 */
    private fun qualityLabel(qn: Int): String = when (qn) {
        6, 7 -> "240P"
        16 -> "360P"
        32 -> "480P"
        64 -> "720P"
        74 -> "720P60"
        80 -> "1080P"
        112 -> "1080P+"
        116 -> "1080P60"
        120 -> "4K"
        else -> if (qn > 0) "${qn}P" else ""
    }

    /** 接口偶尔给 `//` 开头的协议相对地址。 */
    private fun httpsUrl(url: String): String = when {
        url.isBlank() -> ""
        url.startsWith("//") -> "https:$url"
        else -> url
    }
}
