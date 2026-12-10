/*
 * box 解析层 —— 微博解析器。
 *
 * 移植自 YunX（云析）https://github.com/CYQawa/YunX
 * Copyright (C) 2026 CYQawa
 *
 * 本程序是自由软件：你可以按 GNU Affero 通用公共许可证第 3 版重新分发和/或修改它。
 *
 * 与 YunX 的 data/network/video/WeiboParser.kt 同源。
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
 * 微博解析器。
 *
 * 三种入参分别对应三条路径：
 * - `status`：wid（如 `P5kWdcfDe`）→ 手机站 JSON 接口 `m.weibo.cn/statuses/show`；
 * - `fid`（如 `1034:5145615399845897`）→ 视频组件接口 `h5.video.weibo.com/api/component`；
 * - `tv`：链接里的 `mid`（纯数字）先 `mid2id` 转成 id，再走 `status` 那条接口。
 */
object WeiboParser : VideoParser {

    override val platform: VideoPlatform = VideoPlatform.WEIBO

    private const val REFERER = "https://weibo.com/"

    override suspend fun parse(link: DetectedVideoLink, cookie: String): VideoResult = when (link.kind) {
        "status" -> parseWeiboStatus(link, link.id, cookie)
        // tv 链接的 id 是 mid：先 mid → id，再按 status 处理
        "tv" -> parseWeiboStatus(link, mid2id(link.id), cookie)
        "fid" -> parseVideoFid(link, cookie)
        else -> throw ParseException(ParseErrorKind.UNSUPPORTED, "不支持这种微博链接")
    }

    /** 按 wid 拉手机站 JSON（无 Cookie + 伪装 XHR + 不跟随重定向）。 */
    private suspend fun parseWeiboStatus(
        link: DetectedVideoLink,
        weiboId: String,
        cookie: String,
    ): VideoResult {
        val headers = buildMap {
            put("accept", "application/json, text/plain, */*")
            put("referer", "https://m.weibo.cn/detail/$weiboId")
            put("origin", "https://m.weibo.cn")
            put("x-requested-with", "XMLHttpRequest")
            put("mweibo-pwa", "1")
            put("sec-fetch-site", "same-origin")
            put("sec-fetch-mode", "cors")
            put("sec-fetch-dest", "empty")
            put("User-Agent", ParseHttp.UA_CHROME)
            if (cookie.isNotBlank()) put("Cookie", cookie)
        }
        // 加一个时间戳参数，减少被缓存/规则命中的概率
        val url = "https://m.weibo.cn/statuses/show?id=$weiboId&_=${System.currentTimeMillis()}"

        // ★ 关键点：**不跟随重定向**。跟随的话会被 302 到登录/验证页，
        //   既拿不到 JSON 又会把 Cookie 顺带发给二跳域名。
        val response = ParseHttp.request(url, headers = headers, followRedirects = false)
        if (response.status != 200) {
            throw when (response.status) {
                403, 418, 429 -> ParseException(
                    ParseErrorKind.BLOCKED,
                    "微博拦截了这次请求（HTTP ${response.status}），请稍后重试",
                )

                404, 410 -> ParseException(
                    ParseErrorKind.NOT_FOUND,
                    "微博内容不存在（HTTP ${response.status}）",
                )

                else -> ParseException(
                    ParseErrorKind.UNKNOWN,
                    "微博请求失败（HTTP ${response.status}）",
                )
            }
        }

        val contentType = response.headers.entries
            .firstOrNull { it.key.equals("content-type", ignoreCase = true) }?.value.orEmpty()
        // 状态 200 但 content-type 不是 JSON，说明被风控换成了验证页
        if (!contentType.contains("application/json")) {
            throw ParseException(ParseErrorKind.BLOCKED, "微博返回了验证页面，请稍后重试")
        }

        val json = runCatching { JSONObject(response.body) }.getOrElse {
            throw ParseException(ParseErrorKind.UNKNOWN, "微博数据解析失败", it)
        }
        val data = json.optJSONObject("data")
            ?: throw ParseException(ParseErrorKind.NOT_FOUND, "没找到这条微博")
        return buildWeiboData(link, data, cookie, allowRetweet = true)
    }

    /** 按 fid 拉视频组件接口。 */
    private suspend fun parseVideoFid(link: DetectedVideoLink, cookie: String): VideoResult {
        val reqUrl = "https://h5.video.weibo.com/api/component?page=/show/${link.id}"
        val headers = buildMap {
            put("Referer", "https://h5.video.weibo.com/show/${link.id}")
            put("User-Agent", ParseHttp.UA_CHROME)
            if (cookie.isNotBlank()) put("Cookie", cookie)
        }
        // 参考实现把整段 JSON 塞在名为 data 的表单字段里
        val form = mapOf("data" to """{"Component_Play_Playinfo":{"oid":"${link.id}"}}""")
        val text = ParseHttp.postForm(reqUrl, form, headers, "微博视频")

        val json = runCatching { JSONObject(text) }.getOrElse {
            throw ParseException(ParseErrorKind.UNKNOWN, "微博视频数据解析失败", it)
        }
        val data = json.optJSONObject("data")?.optJSONObject("Component_Play_Playinfo")
            ?: throw ParseException(ParseErrorKind.NOT_FOUND, "微博视频没有返回内容")

        val mediaHeaders = mediaHeaders(cookie)
        val title = data.str("title")
        val base = fileBase(title, link)
        val cover = httpsUrl(data.str("cover_image"))

        val medias = mutableListOf<Media>()
        // urls 是「码率 → 直链」的字典，第一条码率最高（stream_url 是最低码率兜底）
        val urls = data.optJSONObject("urls")
        val firstKey = urls?.let { obj -> obj.keys().asSequence().firstOrNull() }
        val videoUrl = if (urls != null && firstKey != null) {
            httpsUrl(urls.str(firstKey))
        } else {
            httpsUrl(data.str("stream_url"))
        }
        if (videoUrl.isNotBlank()) {
            medias += Media(
                url = videoUrl,
                kind = MediaKind.VIDEO,
                fileName = "$base.mp4",
                headers = mediaHeaders,
            )
        }

        return VideoResult(
            platform = platform,
            title = title,
            author = data.optJSONObject("reward")?.optJSONObject("user")?.str("name").orEmpty(),
            avatar = data.optJSONObject("reward")?.optJSONObject("user")?.str("profile_image_url").orEmpty(),
            cover = cover,
            text = cleanFidText(data.str("text")),
            timestampSeconds = parseRealDate(data.str("real_date")),
            url = link.url,
            medias = medias,
        )
    }

    /**
     * 组装结果。
     *
     * 转发微博：退化成「外层**没有任何媒体**时，直接用一层被转发内容作为结果」，
     * 只取一层以避免无限递归。
     */
    private fun buildWeiboData(
        link: DetectedVideoLink,
        data: JSONObject,
        cookie: String,
        allowRetweet: Boolean,
    ): VideoResult {
        val mediaHeaders = mediaHeaders(cookie)
        val pageInfo = data.optJSONObject("page_info")
        val title = pageInfo?.str("title").orEmpty()
        val base = fileBase(title, link)

        val medias = mutableListOf<Media>()
        val videoUrl = weiboVideoUrl(pageInfo)
        if (videoUrl.isNotBlank()) {
            medias += Media(
                url = videoUrl,
                kind = MediaKind.VIDEO,
                fileName = "$base.mp4",
                headers = mediaHeaders,
            )
        }
        // 图片取九宫格原图：pics[].large.url
        val pics = data.optJSONArray("pics")
        if (pics != null) {
            var imageIndex = 0
            for (i in 0 until pics.length()) {
                val pic = pics.optJSONObject(i) ?: continue
                val url = pic.optJSONObject("large")?.str("url").orEmpty()
                if (url.isBlank()) continue
                imageIndex += 1
                medias += Media(
                    url = url,
                    kind = MediaKind.IMAGE,
                    fileName = "${base}_$imageIndex.jpg",
                    headers = mediaHeaders,
                    quality = "原图",
                )
            }
        }

        if (medias.isEmpty() && allowRetweet) {
            val retweeted = data.optJSONObject("retweeted_status")
            if (retweeted != null) {
                return buildWeiboData(link, retweeted, cookie, allowRetweet = false)
            }
        }

        val user = data.optJSONObject("user")
        val userId = user?.optLong("id", 0L) ?: 0L
        val bid = data.str("bid")

        return VideoResult(
            platform = platform,
            title = title,
            author = user?.str("screen_name").orEmpty(),
            avatar = user?.str("profile_image_url").orEmpty(),
            cover = pageInfo?.optJSONObject("page_pic")?.str("url").orEmpty(),
            text = cleanStatusText(data.str("text")),
            timestampSeconds = parseWeiboTime(data.str("created_at")),
            url = if (userId > 0 && bid.isNotBlank()) "https://weibo.com/$userId/$bid" else link.url,
            medias = medias,
        )
    }

    /** `page_info.urls` 里 mp4_720p → mp4_hd → mp4_ld 取第一个非空。 */
    private fun weiboVideoUrl(pageInfo: JSONObject?): String {
        val urls = pageInfo?.optJSONObject("urls") ?: return ""
        val value = urls.str("mp4_720p_mp4")
            .ifBlank { urls.str("mp4_hd_mp4") }
            .ifBlank { urls.str("mp4_ld_mp4") }
        return httpsUrl(value)
    }

    /** 去掉 HTML 标签；静态化后只编译一次。 */
    private val HTML_TAG = Regex("<[^>]*>")

    /** 微博正文里的 `<br />` 换成换行，再去掉其余 HTML 标签。 */
    private fun cleanStatusText(raw: String): String =
        raw.replace("<br />", "\n").replace(HTML_TAG, "")

    /** fid 接口的正文：先去标签，再去掉多余空行。 */
    private fun cleanFidText(raw: String): String =
        raw.replace(HTML_TAG, "").replace("\n\n", "").trim()

    /** `Thu Oct 02 14:39:33 +0800 2025` → 秒级时间戳（Locale.US，否则英文月份解析不出来）。 */
    private fun parseWeiboTime(createdAt: String): Long {
        if (createdAt.isBlank()) return 0L
        return runCatching {
            SimpleDateFormat("EEE MMM dd HH:mm:ss Z yyyy", Locale.US).parse(createdAt)?.time
        }.getOrNull()?.div(1000) ?: 0L
    }

    /** fid 接口的 `real_date`：能是毫秒/秒时间戳，也可能是 `yyyy-MM-dd HH:mm:ss`。 */
    private fun parseRealDate(value: String): Long {
        if (value.isBlank()) return 0L
        if (value.all { it.isDigit() }) {
            val number = value.toLongOrNull() ?: return 0L
            return if (number > 1_000_000_000_000L) number / 1000 else number
        }
        for (pattern in listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd")) {
            val millis = runCatching { SimpleDateFormat(pattern, Locale.US).parse(value)?.time }.getOrNull()
            if (millis != null) return millis / 1000
        }
        return 0L
    }

    /** 微博直链常写成 `//f.video.weibocdn.com/...`，补上协议。 */
    private fun httpsUrl(value: String): String = when {
        value.isBlank() -> ""
        value.startsWith("http") -> value
        value.startsWith("//") -> "https:$value"
        else -> "https:$value"
    }

    /** base62 编码（字母表：0-9 a-z A-Z）。 */
    private fun base62Encode(number: Long): String {
        val alphabet = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
        if (number == 0L) return "0"
        var value = number
        val builder = StringBuilder()
        while (value > 0) {
            builder.insert(0, alphabet[(value % 62).toInt()])
            value /= 62
        }
        return builder.toString()
    }

    /**
     * 微博 mid → id：先整体反转，每 7 位切一段、段内再反转，每段按 base62 编码，
     * 非尾段不足 4 位左侧补零，最后把段序反转后拼接。
     */
    private fun mid2id(mid: String): String {
        val reversed = mid.reversed()
        if (reversed.isEmpty()) return ""
        val size = (reversed.length + 6) / 7
        val chunks = mutableListOf<String>()
        for (i in 0 until size) {
            val end = minOf((i + 1) * 7, reversed.length)
            val piece = reversed.substring(i * 7, end).reversed()
            var encoded = base62Encode(piece.toLong())
            if (i < size - 1 && encoded.length < 4) {
                encoded = "0".repeat(4 - encoded.length) + encoded
            }
            chunks += encoded
        }
        return chunks.reversed().joinToString("")
    }

    private fun mediaHeaders(cookie: String): Map<String, String> = buildMap {
        put("User-Agent", ParseHttp.UA_CHROME)
        put("Referer", REFERER)
        if (cookie.isNotBlank()) put("Cookie", cookie)
    }

    /** 文件名主干：清洗非法字符并截断；标题为空时兜底为「平台_id」。 */
    private fun fileBase(title: String, link: DetectedVideoLink): String =
        safeFileName(title, "${platform.displayName}_${link.id}")
}
