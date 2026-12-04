/*
 * box 解析层 —— 小红书笔记解析器。
 *
 * 移植自 YunX（云析）https://github.com/CYQawa/YunX
 * Copyright (C) 2026 CYQawa
 *
 * 本程序是自由软件：你可以按 GNU Affero 通用公共许可证第 3 版重新分发和/或修改它。
 *
 * 与 YunX 的 data/network/video/XhsParser.kt 同源。
 */
package com.bacosta.d.box.parse.video

import com.bacosta.d.box.parse.Media
import com.bacosta.d.box.parse.MediaKind
import com.bacosta.d.box.parse.ParseErrorKind
import com.bacosta.d.box.parse.ParseException
import com.bacosta.d.box.parse.ParseHttp
import com.bacosta.d.box.parse.VideoResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject

/**
 * 小红书笔记解析器。
 *
 * 不走私有 API，直接 GET 分享页，再从 HTML 内嵌的 `window.__INITIAL_STATE__` 里取数据。
 *
 * ★ **需要登录**：小红书网页端的笔记页对未登录会话一律拦截（explore 路径 302 到 `/login`、
 *   discovery 路径 302 到 `/website-login/captcha`），两种页面里都没有 `__INITIAL_STATE__`。
 *
 * ★ 分享链接里的 `xsec_token` **必须原样带上**：小红书按请求校验这个令牌。
 *
 * ★ 分享页有两种形态，内嵌 JSON 的结构完全不同：
 *   - `/explore/<id>`：`note.noteDetailMap[<id>].note`（图片字段 `urlDefault`，作者名 `nickname`）；
 *   - `/discovery/item/<id>`：`noteData.data.noteData`（图片字段 `url`，作者名 `nickName`）。
 */
object XhsParser : VideoParser {

    override val platform: VideoPlatform = VideoPlatform.XHS

    /** 分享页请求头（桌面 UA 才会下发完整的 SSR 数据）。 */
    private const val ACCEPT =
        "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8," +
            "application/signed-exchange;v=b3;q=0.7"

    private const val XHS_HOME = "https://www.xiaohongshu.com"

    /** 登录态探测地址：未登录访问首页会被 302 到 /login（与解析时同一道门，口径一致）。 */
    private const val EXPLORE_PROBE_URL = "$XHS_HOME/explore"

    /**
     * 原图 CDN：`https://sns-img-bd.xhscdn.com/<图片ID>` 直接返回原始图 ——
     * 不带网页处理规格（无水印、不二次压成 webp），是图集去水印的关键。
     */
    private const val XHS_IMAGE_CDN = "https://sns-img-bd.xhscdn.com"

    /** 探测去水印原图时视为「图已不存在」的状态码。 */
    private val MISSING_IMAGE_STATUS = setOf(404, 410)

    private const val REFERER = "$XHS_HOME/"

    /** 最终地址命中这些片段 = 被登录墙/风控拦下（不是作品被删）。 */
    private val LOGIN_WALL_MARKERS = listOf("/login", "website-login", "captcha")

    /** 清晰度优先级：h265 无水印，h264 有水印。 */
    private val streamOrder = listOf(
        "h265" to "H.265",
        "h264" to "H.264",
        "av1" to "AV1",
        "h266" to "H.266",
    )

    /**
     * 登录态校验：**行为探测**，不按 Cookie 名字判断。
     *
     * ★ 小红书网页端在 JS 启动后会自己种一个**游客态的 `web_session`** ——
     *   它只说明「浏览器有过会话」，不能说明「用户已登录」。
     *   所以改成和解析同口径的探测：带 Cookie 请求首页 `/explore`，
     *   未登录会被 302 到 `/login`（实测），登录态则正常返回内容页。
     *
     * @return 昵称（Web 端没有稳定接口可取，这里恒为空串 → 界面显示「已登录」）；未登录返回 null
     */
    override suspend fun validateCookie(cookie: String): String? {
        if (cookie.isBlank()) return null
        val response = runCatching {
            ParseHttp.request(EXPLORE_PROBE_URL, headers = exploreHeaders(cookie))
        }.getOrNull() ?: return null
        if (LOGIN_WALL_MARKERS.any { response.finalUrl.contains(it) }) return null
        return ""
    }

    /**
     * 解析入口：照搬参考实现的两条路径 —— **先 explore（桌面 UA）、失败再 discovery（iOS UA + XHR 头）**。
     */
    override suspend fun parse(link: DetectedVideoLink, cookie: String): VideoResult {
        val explore = tryOf { parseExplorePage(link, cookie) }
        explore.getOrNull()?.let { return it }
        val exploreError = explore.exceptionOrNull()
        if (exploreError is ParseException && exploreError.kind == ParseErrorKind.UNSUPPORTED) {
            throw exploreError
        }

        val discovery = tryOf { parseDiscoveryPage(link, cookie) }
        discovery.getOrNull()?.let { return it }
        val discoveryError = discovery.exceptionOrNull()
        if (discoveryError is ParseException && discoveryError.kind == ParseErrorKind.UNSUPPORTED) {
            throw discoveryError
        }
        throw discoveryError as? ParseException
            ?: exploreError as? ParseException
            ?: ParseException(ParseErrorKind.UNKNOWN, "小红书解析失败", discoveryError ?: exploreError)
    }

    /** explore 形态：重建 `/explore/<id>?<原查询串>`（用桌面 UA）。 */
    private suspend fun parseExplorePage(link: DetectedVideoLink, cookie: String): VideoResult {
        val html = fetchPage("$XHS_HOME/explore/${link.id}${queryOf(link)}", exploreHeaders(cookie))
        val state = extractInitialState(html)
        val note = state.optJSONObject("note")
            ?.optJSONObject("noteDetailMap")
            ?.optJSONObject(link.id)
            ?.optJSONObject("note")
            ?: throw ParseException(ParseErrorKind.NOT_FOUND, "没有找到这条笔记")
        return buildFromExplore(note, link, cookie)
    }

    /** discovery 形态：重建 `/discovery/item/<id>?<原查询串>`（用 iOS UA + XHR 头）。 */
    private suspend fun parseDiscoveryPage(link: DetectedVideoLink, cookie: String): VideoResult {
        val html = fetchPage("$XHS_HOME/discovery/item/${link.id}${queryOf(link)}", discoveryHeaders(cookie))
        return buildFromDiscovery(extractInitialState(html), link, cookie)
    }

    /**
     * 取分享页并**先把「被登录墙拦住」识别出来**。
     *
     * ★ 未登录时小红书会把请求 302 到 `/login` 或 `/website-login/captcha`，
     *   页面里没有 `__INITIAL_STATE__` —— 不区分就会把这种情况报成「内容不存在或已删除」。
     */
    private suspend fun fetchPage(url: String, headers: Map<String, String>): String {
        val response = ParseHttp.request(url, headers = headers)
        ParseHttp.requireSuccess(response, "小红书笔记页")
        val finalUrl = response.finalUrl
        if (LOGIN_WALL_MARKERS.any { finalUrl.contains(it) }) {
            throw ParseException(ParseErrorKind.UNSUPPORTED, "小红书需要登录才能查看笔记")
        }
        return response.body
    }

    /**
     * 抠出 `window.__INITIAL_STATE__` 并解析成 JSON。
     *
     * ★ 关键坑：这段 JSON 里混有裸的 `undefined`（JS 字面量，不是合法 JSON），
     *   直接丢给 JSONObject 会抛异常。先把 `undefined` 替换成 `null` 再解析。
     */
    private fun extractInitialState(html: String): JSONObject {
        val raw = ParseHttp.extractInlineJson(html, "window.__INITIAL_STATE__")
            ?: throw ParseException(ParseErrorKind.UNKNOWN, "小红书页面里没有笔记数据")
        return runCatching { JSONObject(raw.replace("undefined", "null")) }.getOrElse {
            throw ParseException(ParseErrorKind.UNKNOWN, "小红书笔记数据解析失败", it)
        }
    }

    /** 原分享链接的查询串（含 `xsec_token`）。 */
    private fun queryOf(link: DetectedVideoLink): String =
        link.url.substringAfter('?', "").takeIf { it.isNotBlank() }?.let { "?$it" }.orEmpty()

    /** explore 路径的请求头。 */
    private fun exploreHeaders(cookie: String): Map<String, String> = buildMap {
        put("User-Agent", ParseHttp.UA_CHROME)
        put("accept", ACCEPT)
        put("Referer", REFERER)
        if (cookie.isNotBlank()) put("Cookie", cookie)
    }

    /** discovery 路径的请求头。 */
    private fun discoveryHeaders(cookie: String): Map<String, String> = buildMap {
        put("User-Agent", ParseHttp.UA_IPHONE)
        put("accept", ACCEPT)
        put("Referer", REFERER)
        put("origin", XHS_HOME)
        put("x-requested-with", "XMLHttpRequest")
        put("sec-fetch-site", "same-origin")
        put("sec-fetch-mode", "cors")
        put("sec-fetch-dest", "empty")
        if (cookie.isNotBlank()) put("Cookie", cookie)
    }

    /** 把异常收成 [Result]，但**协程取消必须原样抛出**。 */
    private inline fun <T> tryOf(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }

    private suspend fun buildFromExplore(
        note: JSONObject,
        link: DetectedVideoLink,
        cookie: String,
    ): VideoResult {
        val mediaHeaders = mediaHeaders(cookie)
        val title = note.str("title")
        val base = safeFileName(title, "${platform.displayName}_${link.id}")

        // 原始字段（explore 是 urlDefault）：带水印，图集要经 resolveImages 换算+探测
        val rawImages = imageUrls(note.optJSONArray("imageList")) { rawImageUrlOf(it) }
        val video = pickVideo(note)

        val medias = mutableListOf<Media>()
        var cover = ""
        var notice = ""
        if (video != null) {
            cover = watermarkFreeOrRaw(rawImages.firstOrNull().orEmpty())
            medias += Media(
                url = video.url,
                kind = MediaKind.VIDEO,
                fileName = "$base.mp4",
                headers = mediaHeaders,
                quality = video.quality,
            )
        } else if (isVideoNote(note)) {
            // ★ 是视频笔记却没取到直链：**明确报错，不要退回图片**
            throw ParseException(ParseErrorKind.UNKNOWN, "这条是视频笔记，但没有取到视频流")
        } else {
            val images = resolveImages(rawImages, mediaHeaders)
            images.urls.forEachIndexed { index, url ->
                medias += Media(
                    url = url,
                    kind = MediaKind.IMAGE,
                    fileName = "${base}_${index + 1}.jpg",
                    headers = mediaHeaders,
                    quality = "原图",
                )
            }
            notice = images.notice
        }

        return VideoResult(
            platform = platform,
            title = title,
            author = note.optJSONObject("user")?.str("nickname").orEmpty(),
            avatar = note.optJSONObject("user")?.str("avatar").orEmpty(),
            cover = cover,
            text = note.str("desc"),
            timestampSeconds = note.optLong("time", 0L) / 1000,
            url = link.url,
            medias = medias,
            notice = notice,
        )
    }

    private suspend fun buildFromDiscovery(
        state: JSONObject,
        link: DetectedVideoLink,
        cookie: String,
    ): VideoResult {
        val noteRoot = state.optJSONObject("noteData")
            ?: throw ParseException(ParseErrorKind.NOT_FOUND, "链接无效")
        // discovery 的数据比 explore 多嵌一层：noteData.data.noteData
        val note = noteRoot.optJSONObject("data")?.optJSONObject("noteData")
            ?: throw ParseException(ParseErrorKind.NOT_FOUND, "笔记已删除")

        val mediaHeaders = mediaHeaders(cookie)
        val title = note.str("title")
        val base = safeFileName(title, "${platform.displayName}_${link.id}")

        val rawNoteImages = imageUrls(note.optJSONArray("imageList")) { rawImageUrlOf(it) }
        val preloadImages = imageUrls(
            noteRoot.optJSONObject("normalNotePreloadData")?.optJSONArray("imagesList"),
        ) {
            it.str("urlSizeLarge").ifBlank { it.str("url") }
        }

        val video = pickVideo(note)

        val medias = mutableListOf<Media>()
        var cover = ""
        var notice = ""
        if (video != null) {
            cover = watermarkFreeOrRaw((preloadImages.ifEmpty { rawNoteImages }).firstOrNull().orEmpty())
            medias += Media(
                url = video.url,
                kind = MediaKind.VIDEO,
                fileName = "$base.mp4",
                headers = mediaHeaders,
                quality = video.quality,
            )
        } else {
            val images = resolveImages(rawNoteImages, mediaHeaders)
            images.urls.forEachIndexed { index, url ->
                medias += Media(
                    url = url,
                    kind = MediaKind.IMAGE,
                    fileName = "${base}_${index + 1}.jpg",
                    headers = mediaHeaders,
                    quality = "原图",
                )
            }
            notice = images.notice
        }

        return VideoResult(
            platform = platform,
            title = title,
            // discovery 形态的昵称字段是大写 N 的 nickName
            author = note.optJSONObject("user")?.str("nickName").orEmpty(),
            avatar = note.optJSONObject("user")?.str("avatar").orEmpty(),
            cover = cover,
            text = note.str("desc"),
            timestampSeconds = note.optLong("time", 0L) / 1000,
            url = link.url,
            medias = medias,
            notice = notice,
        )
    }

    private data class VideoPick(val url: String, val quality: String)

    /**
     * 这条笔记是不是**视频笔记**。
     *
     * ★ 判据是「有没有 `video` 对象」，**不是** `type == "video"`：不同路径/版本下取值不一致，
     *   拿它当闸门一旦判错就会静默退化成只解析封面图。
     */
    private fun isVideoNote(note: JSONObject): Boolean = note.optJSONObject("video") != null

    /** 取视频直链：`<note>.video.media.stream` 按 h265 → h264 → av1 → h266 取第一条 masterUrl。 */
    private fun pickVideo(note: JSONObject): VideoPick? {
        val stream = note.optJSONObject("video")?.optJSONObject("media")?.optJSONObject("stream")
            ?: return null
        for ((key, label) in streamOrder) {
            val first = stream.optJSONArray(key)?.optJSONObject(0) ?: continue
            // 字段名历史上出现过两种写法，都认
            val url = first.str("masterUrl").ifBlank { first.str("master_url") }
            if (url.isNotBlank()) return VideoPick(url, label)
        }
        return null
    }

    private fun imageUrls(array: JSONArray?, pick: (JSONObject) -> String): List<String> {
        if (array == null) return emptyList()
        val result = mutableListOf<String>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val url = pick(obj)
            if (url.isNotBlank()) result += url
        }
        return result
    }

    /**
     * 图集里一张图的**原始**地址（explore 是 `urlDefault`、discovery 是 `url`）。
     *
     * ★ 这个地址**带水印**，只当换算的输入。
     */
    private fun rawImageUrlOf(item: JSONObject): String =
        item.str("urlDefault").ifBlank { item.str("url") }

    /** 一批图集图片的解析结果。 */
    private class ImageResolution(val urls: List<String>, val fallbackCount: Int) {
        /** 回退过就给一句面向用户的提示；一张都没回退则空串。 */
        val notice: String
            get() = if (fallbackCount <= 0) "" else "$fallbackCount 张图没有无水印原图，已回退到带水印版本"
    }

    /**
     * 把图集的原始地址逐张换算成**去水印原图**，并探测它是否真的可用。
     *
     * ★ `sns-img-bd.xhscdn.com/<图片ID>` 对无效 ID 返回 404，不校验就会把一张打不开的图交给用户；
     *   这时**回退到原始地址** —— 宁可带水印，也要能看能下。
     */
    private suspend fun resolveImages(
        rawItems: List<String>,
        headers: Map<String, String>,
    ): ImageResolution {
        if (rawItems.isEmpty()) return ImageResolution(emptyList(), 0)
        val resolved: List<Pair<String, Boolean>> = coroutineScope {
            rawItems.map { raw ->
                async {
                    val clean = watermarkFreeOrRaw(raw)
                    when {
                        // 取不到图片 ID（本来就是原图地址）：没有换算空间，也无需探测
                        clean == raw -> raw to false
                        // 去水印原图确实不存在 → 回退原始地址并记一次降级
                        probeMissing(clean, headers) -> raw to true
                        else -> clean to false
                    }
                }
            }.awaitAll()
        }
        return ImageResolution(resolved.map { it.first }, resolved.count { it.second })
    }

    /**
     * 探测去水印原图是否**已不存在**。
     *
     * ★ 只认 404/410：探测超时、网络抖动、405（CDN 不支持 HEAD）都不是「图没了」。
     */
    private suspend fun probeMissing(url: String, headers: Map<String, String>): Boolean = try {
        ParseHttp.request(url, method = "HEAD", headers = headers).status in MISSING_IMAGE_STATUS
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    /**
     * 把带处理规格的图片地址换算成去水印原图；取不到图片 ID 时原样返回。
     *
     * ★ `urlDefault` / `url` 是带网页处理规格的图（形如 `...!nd_dft_wlteh_webp_3`），
     *   叠不叠水印由服务端按会话决定。原图要拿**图片 ID** 换域名取。
     */
    private fun watermarkFreeOrRaw(raw: String): String {
        if (raw.isBlank()) return raw
        // "host/202501011200/0f5e/<图片ID>!<处理规格>" → 丢掉前两段路径，再截掉 "!" 之后
        val id = raw.substringAfter("://", "")
            .substringAfter('/', "")
            .split('/')
            .drop(2)
            .joinToString("/")
            .substringBefore('!')
        return if (id.isBlank()) raw else "$XHS_IMAGE_CDN/$id"
    }

    private fun mediaHeaders(cookie: String): Map<String, String> = buildMap {
        put("User-Agent", ParseHttp.UA_CHROME)
        put("Referer", REFERER)
        if (cookie.isNotBlank()) put("Cookie", cookie)
    }
}
