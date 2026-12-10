/*
 * box 解析层 —— 视频解析器公共部分。
 *
 * 移植自 YunX（云析）https://github.com/CYQawa/YunX
 * Copyright (C) 2026 CYQawa
 *
 * 本程序是自由软件：你可以按 GNU Affero 通用公共许可证第 3 版重新分发和/或修改它。
 *
 * 与 YunX 的 data/network/video/VideoParser.kt + VideoParsers.kt 同源。
 */
package com.bacosta.d.box.parse.video

import com.bacosta.d.box.parse.Media
import com.bacosta.d.box.parse.VideoResult
import org.json.JSONObject

/**
 * 单个视频平台的解析器。
 *
 * - [cookie] 为该平台账号的完整 Cookie 头（未登录时为空串）；
 * - 产出的 [Media.headers] 要带上该直链真正需要的 Referer/UA/Cookie。
 */
interface VideoParser {

    val platform: VideoPlatform

    /** 解析一条已识别的链接。 */
    suspend fun parse(link: DetectedVideoLink, cookie: String): VideoResult

    /**
     * 保存登录态前的校验：返回**昵称**（拿不到昵称时返回空串），Cookie 无效返回 null。
     *
     * ★ 为什么要有这一步：网页登录抓到的 Cookie 可能是「页面已加载但没真正登录」的中间态，
     *   不做校验就会存下一份永远解析失败的账号。
     * 默认实现只校验非空，能真正问平台「我是谁」的解析器应当覆盖它。
     */
    suspend fun validateCookie(cookie: String): String? =
        cookie.trim().takeIf { it.isNotBlank() }?.let { "" }
}

/** 平台 → 解析器注册表。 */
object VideoParsers {

    /**
     * 全部已实现的解析器。
     * 顺序只影响账号页里的展示先后：免登录的平台在前，需要登录的在后。
     */
    val all: List<VideoParser> = listOf(
        DouyinParser,
        KuaishouParser,
        WeiboParser,
        AcFunParser,
        BilibiliParser,
        XhsParser,
    )

    private val byPlatform: Map<VideoPlatform, VideoParser> = all.associateBy { it.platform }

    fun of(platform: VideoPlatform): VideoParser? = byPlatform[platform]

    /** 账号页展示用：免登录的排在前面，需要登录的聚在最后。 */
    val supportedPlatforms: List<VideoPlatform> get() = all.map { it.platform }.sortedBy { it.needsCookie }
}

/**
 * `JSONObject.optString` 遇到 JSON 里的显式 `null` 会返回字符串 "null"
 * （Android org.json 的实现是 `String.valueOf(JSONObject.NULL)`），
 * 直接当字段值用会把 "null" 当成有效内容，这里统一过滤。
 */
internal fun JSONObject.str(key: String): String =
    optString(key).takeIf { it.isNotBlank() && it != "null" }.orEmpty()

/** 标题里不能出现的文件名字符（含控制符）。 */
private val ILLEGAL_TITLE_CHARS = Regex("""[\\/:*?"<>|\x00-\x1f]""")

/** 清洗标题里的非法文件名字符并截断。 */
internal fun safeFileName(title: String, fallback: String): String {
    val cleaned = title
        .replace(ILLEGAL_TITLE_CHARS, "_")
        .trim()
        .take(80)
    return cleaned.ifBlank { fallback }
}
