/*
 * box 解析层 —— 云盘与视频解析的数据模型。
 *
 * 移植自 YunX（云析）https://github.com/CYQawa/YunX
 * Copyright (C) 2026 CYQawa
 *
 * 本程序是自由软件：你可以按 GNU Affero 通用公共许可证第 3 版重新分发和/或修改它。
 *
 * 与 YunX 的 data/network/model/ShareModels.kt 同源，去掉了 Room / 上传 / 个人网盘
 * 相关字段，只保留「解析出直链」需要的那部分。
 */
package com.bacosta.d.box.parse

import com.bacosta.d.box.parse.video.VideoPlatform

/** 分享访问令牌。 */
data class ShareToken(
    val stoken: String,
    val title: String,
    val firstFid: String,
)

/** 分享里的一个文件或目录。 */
data class ShareFile(
    val fid: String,
    val fname: String,
    val fsize: Long,
    val isdir: Boolean,
    val pdirFid: String,
    val fidToken: String,
    /** 修改时间（各平台字段名不统一，统一成字符串）。 */
    val modifyTime: String = "",
)

/**
 * 解析出来的下载直链。
 *
 * [guestCookie] 是游客态（未登录）直链必须携带的 Cookie —— 夸克/UC 的 CDN 会校验它，
 * 缺了会返回 412/403，所以「直链 + 这份 Cookie」要当成一体交给下载器。
 */
data class DownloadLink(
    val fid: String,
    val filename: String,
    val downloadUrl: String,
    val size: Long,
    val guestCookie: String = "",
    val referer: String = "",
    /**
     * 直链下载必须携带的 User-Agent。多数平台用默认浏览器 UA 即可，
     * 但迅雷直链必须用官方 App UA——浏览器 UA 会被 CDN 判成网页端并降级（返回 200 整文件、
     * 不认 Range，导致多线程分片失败）。对齐 YunX `buildDownloadHeaders` 的 XUNLEI 分支。
     */
    val userAgent: String = "",
    /**
     * 直链下载还要带的其它请求头（如 115 的中转 Cookie、UC 的 Sec-Ch-Ua、蓝奏优享的 Origin）。
     * 对齐 YunX `buildDownloadHeaders`：这些头缺一个就会被 CDN 限速／拒绝。
     */
    val extraHeaders: Map<String, String> = emptyMap(),
)

/**
 * 云盘平台。
 *
 * [needsLogin] 表示该平台**要登录才能拿到完整能力**（游客态受限）。
 */
enum class CloudPlatform(
    val displayName: String,
    val needsLogin: Boolean = false,
    /** 一句话说明这个平台能解析什么、有什么限制。 */
    val capability: String = "",
) {
    QUARK(
        displayName = "夸克网盘",
        needsLogin = true,
        capability = "分享链接与提取码；游客直链有大小上限，登录后不限",
    ),
    UC(
        displayName = "UC 网盘",
        needsLogin = true,
        capability = "分享链接与提取码；游客态即可取链，登录后更稳",
    ),
    LANZOU(
        displayName = "蓝奏云",
        capability = "分享链接与提取码；完全匿名，偶尔要过人机验证",
    ),
    ILANZOU(
        displayName = "蓝奏优享",
        capability = "分享链接；完全匿名",
    ),
    GUANGYA(
        displayName = "光鸭云盘",
        capability = "分享链接与提取码；完全匿名，受限分享要登录转存",
    ),
    PAN123(
        displayName = "123 云盘",
        needsLogin = true,
        capability = "分享链接与提取码；列目录匿名，取直链要登录",
    ),
    PAN115(
        displayName = "115 网盘",
        needsLogin = true,
        capability = "分享链接与访问码；取直链要登录，大文件另走私有协议",
    ),
    C139(
        displayName = "139 和彩云",
        needsLogin = true,
        capability = "分享链接与提取码；列目录匿名，取直链要登录",
    ),
    BAIDU(
        displayName = "百度网盘",
        needsLogin = true,
        capability = "分享链接与提取码；要登录后先转存再取链，风控较严",
    ),
    XUNLEI(
        displayName = "迅雷网盘",
        needsLogin = true,
        capability = "分享链接与提取码；列目录匿名，取直链要登录",
    ),
}

/**
 * 从分享链接或整段分享文案里解析出的平台与分享 id。
 *
 * [url] 是原始分享地址：蓝奏云的域名不固定（lanzou* / lan[zs]o[ux] / lanzn），
 * shareId 里不含域名，所以取链时要用原始 URL 还原站点。
 */
data class ParsedShare(
    val shareId: String,
    val pwd: String?,
    val platform: CloudPlatform,
    val url: String = "",
)

/** 媒体类型。 */
enum class MediaKind { VIDEO, IMAGE, AUDIO }

/**
 * 一条可下载的媒体。
 *
 * [headers] 是**每条媒体自带**的请求头：各平台的直链往往要求特定的 Referer/UA/Cookie
 * 才不返回 403，而这个头是解析那一刻才知道的，所以跟随媒体一起传下去。
 */
data class Media(
    val url: String,
    val kind: MediaKind,
    val fileName: String = "",
    val size: Long = -1L,
    val isHls: Boolean = false,
    val headers: Map<String, String> = emptyMap(),
    val quality: String = "",
    /** DASH 分轨的音轨地址（B 站高清是音视频分离的）。 */
    val audioUrl: String = "",
    val audioHeaders: Map<String, String> = emptyMap(),
)

/** 一次视频解析的结果：一个作品。 */
data class VideoResult(
    val platform: VideoPlatform,
    val title: String,
    val author: String = "",
    val avatar: String = "",
    val cover: String = "",
    val text: String = "",
    val timestampSeconds: Long = 0L,
    val url: String = "",
    val medias: List<Media> = emptyList(),
    /** 非致命提示：解析成功但部分内容降级了。空串 = 一切正常。 */
    val notice: String = "",
) {
    val videoCount: Int get() = medias.count { it.kind == MediaKind.VIDEO }
    val imageCount: Int get() = medias.count { it.kind == MediaKind.IMAGE }
}

/** 解析失败的原因分类 —— 决定给用户看什么话，而不是把 HTTP 状态码甩出去。 */
enum class ParseErrorKind {
    /** 被平台风控拦截（403/418/验证码页）。 */
    BLOCKED,

    /** 内容不存在/已删除/私密。 */
    NOT_FOUND,

    /** 网络请求失败（超时、DNS、连接被拒）。 */
    NETWORK,

    /** 链接形态不支持，或该平台必须登录但当前没有登录态。 */
    UNSUPPORTED,

    /** 其他（响应格式变了、平台改版等）。 */
    UNKNOWN,
}

/** 解析异常。各解析器必须用它抛出失败，上层靠 [kind] 决定提示文案。 */
class ParseException(
    val kind: ParseErrorKind,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/** 面向用户的一句话提示。 */
fun ParseException.userMessage(): String = when (kind) {
    ParseErrorKind.BLOCKED -> "被平台风控拦截了，请稍后重试"
    ParseErrorKind.NOT_FOUND -> "内容不存在、已删除或需要登录才能看"
    ParseErrorKind.NETWORK -> "网络请求失败，检查网络后重试"
    ParseErrorKind.UNSUPPORTED -> message?.takeIf { it.isNotBlank() } ?: "不支持这个链接"
    ParseErrorKind.UNKNOWN -> message?.takeIf { it.isNotBlank() } ?: "解析失败"
}
