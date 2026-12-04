/*
 * box 解析层 —— 视频解析入口。
 *
 * 移植自 YunX（云析）https://github.com/CYQawa/YunX
 * Copyright (C) 2026 CYQawa
 *
 * 本程序是自由软件：你可以按 GNU Affero 通用公共许可证第 3 版重新分发和/或修改它。
 *
 * 与 YunX 的 data/repository/VideoParseRepository.kt 同源（去掉了 Room 账号表）。
 */
package com.bacosta.d.box.parse.video

import com.bacosta.d.box.parse.ParseErrorKind
import com.bacosta.d.box.parse.ParseException
import com.bacosta.d.box.parse.ParseHttp
import com.bacosta.d.box.parse.VideoResult

/**
 * 视频解析入口。
 *
 * 用法：
 * ```
 * val link = VideoLinkParser.parse(text) ?: 提示「不是视频链接」
 * val result = VideoResolver.parse(link, cookie)
 * ```
 */
object VideoResolver {

    /**
     * 解析一条视频链接。
     *
     * @param cookie 该平台的 Cookie；未登录时传空串。
     */
    suspend fun parse(link: DetectedVideoLink, cookie: String = ""): VideoResult {
        // 短链先跟随重定向拿到最终地址，再重新识别
        val resolved = if (link.isShortLink) expandShortLink(link) else link
        val parser = VideoParsers.of(resolved.platform)
            ?: throw ParseException(ParseErrorKind.UNSUPPORTED, "暂不支持这个平台")
        return parser.parse(resolved, cookie)
    }

    /** 展开短链：跟随一次重定向后重新识别。 */
    private suspend fun expandShortLink(link: DetectedVideoLink): DetectedVideoLink {
        val headers = mapOf(
            "User-Agent" to ParseHttp.UA_IPHONE,
            "Referer" to "https://www.douyin.com/",
        )
        val target = ParseHttp.expandRedirect(link.url, headers)
            ?: ParseHttp.expandRedirect(link.url, mapOf("User-Agent" to ParseHttp.UA_CHROME))
            ?: return link
        // 重定向后的地址可能又带别的参数，识别不出来就退回原链接
        val re = VideoLinkParser.parse(target) ?: return link
        return re.copy(url = target, isShortLink = false)
    }
}
