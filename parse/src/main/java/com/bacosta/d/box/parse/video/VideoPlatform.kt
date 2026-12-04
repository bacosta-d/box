/*
 * box 解析层 —— 视频平台定义与链接识别。
 *
 * 移植自 YunX（云析）https://github.com/CYQawa/YunX
 * Copyright (C) 2026 CYQawa
 *
 * 本程序是自由软件：你可以按 GNU Affero 通用公共许可证第 3 版重新分发和/或修改它。
 *
 * 与 YunX 的 data/network/video/VideoPlatform.kt + VideoLinkParser.kt 同源。
 */
package com.bacosta.d.box.parse.video

import com.bacosta.d.box.parse.ParseErrorKind
import com.bacosta.d.box.parse.ParseException

/**
 * 视频解析支持的平台。
 *
 * [needsCookie] 表示该平台的高清/完整内容依赖登录态（Cookie）。
 */
enum class VideoPlatform(
    val displayName: String,
    val needsCookie: Boolean = false,
    /** 登录页地址；为空 = 无需登录。 */
    val loginUrl: String = "",
    /** 读 WebView 登录态用的 Cookie 域（必须是完整 URL，CookieManager.getCookie 要 scheme）。 */
    val cookieUrl: String = "",
    /** 一句话说明这个平台能解析什么、有什么限制。 */
    val capability: String = "",
) {
    DOUYIN(
        displayName = "抖音",
        capability = "视频与图文作品；匿名可解析，改版可能失效",
    ),
    KUAISHOU(
        displayName = "快手",
        capability = "视频与图集；匿名可解析",
    ),
    WEIBO(
        displayName = "微博",
        capability = "视频、九宫格图片与动态；匿名可解析",
    ),
    ACFUN(
        displayName = "AcFun",
        capability = "视频（m3u8 流）；匿名可解析",
    ),
    BILIBILI(
        displayName = "哔哩哔哩",
        needsCookie = true,
        loginUrl = "https://passport.bilibili.com/login",
        cookieUrl = "https://www.bilibili.com",
        capability = "视频；未登录只有低清，登录后取 DASH 高清",
    ),
    XHS(
        displayName = "小红书",
        needsCookie = true,
        // 登录地址必须直指 /login：根地址会被 302 到 /explore（桌面信息流）再叠登录弹窗
        loginUrl = "https://www.xiaohongshu.com/login",
        cookieUrl = "https://www.xiaohongshu.com",
        capability = "笔记视频与图集；匿名会被登录墙拦下，必须登录",
    ),
    ;

    /** 该平台是否有网页登录页（否则只能手动填 Cookie）。 */
    val hasWebLogin: Boolean get() = loginUrl.isNotBlank()
}

/**
 * 识别结果：一条链接属于哪个平台、是哪种资源。
 *
 * [kind] 用平台自己的词（`video` / `note` / `photo` / `status` / `fid` / `artwork` / `ac`）。
 * [isShortLink] 为 true 时 [id] 为空 —— 短链要先跟随重定向拿到最终地址，再重新识别。
 */
data class DetectedVideoLink(
    val platform: VideoPlatform,
    val kind: String,
    val id: String,
    val url: String,
    val isShortLink: Boolean = false,
)

/**
 * 从用户粘贴的任意文本里识别视频平台链接。
 *
 * ★ 只在**链接**上做匹配（不看链接外的文案）：抖音/快手的分享文案里常带一堆数字，
 *   拿整段文本匹配必然误判。
 */
object VideoLinkParser {

    private val urlRegex = Regex("""https?://[^\s]+""")

    /** 需要去掉的尾标点（中文文案里链接后面常跟句号/逗号/括号）。 */
    private const val TRAILING = "。，,；;)]}\"'、！？…"

    private data class Rule(val platform: VideoPlatform, val kind: String, val regex: Regex)

    /** 顺序即优先级：短链优先于长链。 */
    private val rules = listOf(
        // ---------- 抖音 ----------
        Rule(VideoPlatform.DOUYIN, "short", Regex("""v\.douyin\.com/[A-Za-z0-9_\-]+""", RegexOption.IGNORE_CASE)),
        Rule(VideoPlatform.DOUYIN, "short", Regex("""jx\.douyin\.com/[A-Za-z0-9_\-]+""", RegexOption.IGNORE_CASE)),
        Rule(
            VideoPlatform.DOUYIN, "video",
            Regex("""(?:www\.)?douyin\.com/(video|note)/(\d{10,})""", RegexOption.IGNORE_CASE),
        ),
        // 用户页弹层分享出来的链接是 /user/self?...&modal_id=<作品id>
        Rule(
            VideoPlatform.DOUYIN, "video",
            Regex("""douyin\.com/[^\s]*[?&]modal_id=(\d{10,})""", RegexOption.IGNORE_CASE),
        ),
        Rule(
            VideoPlatform.DOUYIN, "video",
            Regex("""iesdouyin\.com/share/(?:slides|video|note)/(\d{10,})""", RegexOption.IGNORE_CASE),
        ),
        Rule(
            VideoPlatform.DOUYIN, "video",
            Regex("""m\.douyin\.com/share/(?:slides|video|note)/(\d{10,})""", RegexOption.IGNORE_CASE),
        ),
        Rule(
            VideoPlatform.DOUYIN, "video",
            Regex("""jingxuan\.douyin\.com/m/(?:slides|video|note)/(\d{10,})""", RegexOption.IGNORE_CASE),
        ),
        // ---------- 小红书 ----------
        Rule(VideoPlatform.XHS, "short", Regex("""xhslink\.(?:com|cn)/[A-Za-z0-9._?%&+=/#@\-]+""", RegexOption.IGNORE_CASE)),
        Rule(
            VideoPlatform.XHS, "note",
            Regex("""xiaohongshu\.com/(?:explore|discovery/item|discovery)/([0-9a-zA-Z]{10,})""", RegexOption.IGNORE_CASE),
        ),
        // ---------- 快手 ----------
        Rule(VideoPlatform.KUAISHOU, "short", Regex("""v\.kuaishou\.com/[A-Za-z\d._?%&+\-=/#]+""", RegexOption.IGNORE_CASE)),
        Rule(
            VideoPlatform.KUAISHOU, "photo",
            Regex("""(?:www\.)?kuaishou\.com/(?:short-video|fw/photo|fw/long-video)/([A-Za-z\d]+)""", RegexOption.IGNORE_CASE),
        ),
        // 分享码形态：https://www.kuaishou.com/f/XxxXxx（入口页，解析器会先跟随一次重定向）
        Rule(
            VideoPlatform.KUAISHOU, "photo",
            Regex("""(?:www\.)?kuaishou\.com/f/([A-Za-z\d]+)""", RegexOption.IGNORE_CASE),
        ),
        Rule(
            VideoPlatform.KUAISHOU, "photo",
            Regex("""(?:v\.m\.)?chenzhongtech\.com/fw/(?:photo|long-video)/([A-Za-z\d]+)""", RegexOption.IGNORE_CASE),
        ),
        // ---------- 微博 ----------
        Rule(
            VideoPlatform.WEIBO, "tv",
            Regex("""weibo\.com/tv/show/\d{4}:\d+\?mid=(\d+)""", RegexOption.IGNORE_CASE),
        ),
        Rule(VideoPlatform.WEIBO, "fid", Regex("""video\.weibo\.com/show\?fid=(\d+:\d+)""", RegexOption.IGNORE_CASE)),
        Rule(
            VideoPlatform.WEIBO, "status",
            Regex("""weibo\.cn/(?:status|statuses|detail)/([0-9a-zA-Z]+)""", RegexOption.IGNORE_CASE),
        ),
        Rule(VideoPlatform.WEIBO, "status", Regex("""weibo\.com/\d+/([0-9a-zA-Z]{6,})""", RegexOption.IGNORE_CASE)),
        // ---------- AcFun ----------
        Rule(VideoPlatform.ACFUN, "ac", Regex("""acfun\.cn/.*(?:ac=|/ac)(\d+)""", RegexOption.IGNORE_CASE)),
        // ---------- 哔哩哔哩 ----------
        Rule(VideoPlatform.BILIBILI, "short", Regex("""b23\.tv/[A-Za-z\d]+""", RegexOption.IGNORE_CASE)),
        Rule(VideoPlatform.BILIBILI, "short", Regex("""bili2233\.cn/[A-Za-z\d]+""", RegexOption.IGNORE_CASE)),
        Rule(
            VideoPlatform.BILIBILI, "video",
            Regex("""bilibili\.com/video/(BV[0-9a-zA-Z]{10}|av\d+)""", RegexOption.IGNORE_CASE),
        ),
    )

    /** 识别文本里的视频链接；识别不到返回 null。 */
    fun parse(text: String): DetectedVideoLink? {
        val url = urlRegex.find(text.trim())?.value?.trimEnd(*TRAILING.toCharArray()) ?: return null
        for (rule in rules) {
            val match = rule.regex.find(url) ?: continue
            // 短链没有独立 id：它的资源标识要等重定向之后才有
            val id = match.groupValues.drop(1).lastOrNull { it.isNotBlank() }.orEmpty()
            val isShort = rule.kind == "short"
            return DetectedVideoLink(
                platform = rule.platform,
                kind = if (isShort) "short" else rule.kind,
                id = if (isShort) "" else id,
                url = if (url.startsWith("http")) url else "https://$url",
                isShortLink = isShort,
            )
        }
        return null
    }

    /** 剪贴板建议用：这段文本里有没有可解析的视频链接。 */
    fun looksLikeVideoLink(text: String): Boolean = parse(text) != null

    /** 识别不了时抛的异常。 */
    fun unsupported(): Nothing = throw ParseException(
        ParseErrorKind.UNSUPPORTED,
        "没识别出视频链接，支持抖音、快手、微博、AcFun、B 站、小红书",
    )
}
