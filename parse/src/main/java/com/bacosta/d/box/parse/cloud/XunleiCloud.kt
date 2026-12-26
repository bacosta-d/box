/*
 * box 解析层 —— 迅雷网盘分享解析。
 *
 * 移植自 YunX（云析）https://github.com/CYQawa/YunX
 * Copyright (C) 2026 CYQawa
 *
 * 本程序是自由软件：你可以按 GNU Affero 通用公共许可证第 3 版重新分发和/或修改它。
 *
 * 与 YunX 的 data/network/XunleiApi.kt + XunleiConstants.kt + XunleiWebCredential.kt 同源，
 * 只保留分享链路（列目录 → 转存 → 取直链）。
 *
 * ★ 迅雷的每个请求都要三件套：**access_token + 设备指纹 + captcha_token**，
 *   三者必须属于同一个账号，拿主账号的设备号配另一个账号的 token 会被服务端直接拒。
 *
 * ★ 列目录**允许游客**（不带 Authorization 头）；取直链必须登录：
 *   先转存到临时目录，再按文件详情取直链。
 */
package com.bacosta.d.box.parse.cloud

import com.bacosta.d.box.parse.DownloadLink
import com.bacosta.d.box.parse.ParseErrorKind
import com.bacosta.d.box.parse.ParseException
import com.bacosta.d.box.parse.ParseHttp
import com.bacosta.d.box.parse.ShareFile
import java.net.URLEncoder
import java.security.SecureRandom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** 迅雷网盘常量（与 YunX 的 XunleiConstants 一致）。 */
object XunleiConstants {

    const val AUTH_BASE = "https://xluser-ssl.xunlei.com"
    const val PAN_BASE = "https://api-pan.xunlei.com"

    /** 网页通道的 client_id（与 App 通道不同，不能混用）。 */
    const val WEB_CLIENT_ID = XunleiWebCredential.CLIENT_ID
    const val WEB_CLIENT_VERSION = XunleiWebCredential.WEB_CLIENT_VERSION
    const val WEB_PACKAGE_NAME = XunleiWebCredential.WEB_PACKAGE_NAME

    const val APP_UA =
        "ANDROID-com.xunlei.downloadprovider/8.31.0.9726 netWorkType/5G appid/40 " +
            "SSTAR/20220825.161119 sdkVersion/1.62.2.0 "

    const val WEB_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"

    const val CAPTCHA_INIT_URL = "$AUTH_BASE/v1/shield/captcha/init"

    const val SHARE_URL = "$PAN_BASE/drive/v1/share"
    const val SHARE_DETAIL_URL = "$PAN_BASE/drive/v1/share/detail"
    const val RESTORE_URL = "$PAN_BASE/drive/v1/share/restore"
    const val FILES_URL = "$PAN_BASE/drive/v1/files"

    const val TEMP_DIR_NAME = "box临时转存"

    /**
     * 网页版 captcha_sign：`client_id + version + host + device_id + timestamp_ms`
     * → 9 层 `md5(raw + salt)`，前缀 `1.`。
     */
    fun computeCaptchaSign(deviceId: String, timestampMs: Long): String =
        XunleiWebCredential.computeCaptchaSign(deviceId, timestampMs)

    /** 生成设备 id（32 位十六进制）。 */
    fun newDeviceId(): String {
        val rnd = SecureRandom()
        val chars = "0123456789abcdef"
        return buildString(32) {
            repeat(32) { append(chars[rnd.nextInt(16)]) }
        }
    }
}

/** 迅雷分享的一页数据。 */
data class XunleiShareResult(
    val title: String,
    val files: List<ShareFile>,
    val passCodeToken: String,
    val shareId: String,
    val nextPageToken: String,
)

/**
 * 迅雷网盘分享解析。
 *
 * 链路：
 * ```
 * GET  /drive/v1/share?share_id&pass_code      → 列表 + pass_code_token
 * GET  /drive/v1/share/detail?parent_id       → 子目录
 * POST /drive/v1/share/restore                → 转存（需登录）
 * GET  /drive/v1/files?ids=…                  → 文件详情里的直链
 * ```
 */
class XunleiCloud {

    private val jsonMediaType = "application/json".toMediaType()

    /** 游客设备标识：未登录时进程内复用。 */
    private val guestDeviceId: String = XunleiConstants.newDeviceId()

    /** 登录态：access_token。空串 = 游客模式。 */
    @Volatile
    var accessToken: String = ""
        private set

    /** 登录态的设备指纹（登录后必须用它，不能用游客那套）。 */
    @Volatile
    private var accountDeviceId: String = ""

    /** 设置登录态。 */
    fun setAccount(token: String, deviceId: String) {
        accessToken = token
        accountDeviceId = deviceId
    }

    /** 分享列表（游客可用）。 */
    suspend fun getShare(
        shareId: String,
        passCode: String,
        pageToken: String = "",
    ): XunleiShareResult = withContext(Dispatchers.IO) {
        val url = buildString {
            append(XunleiConstants.SHARE_URL)
            append("?share_id=").append(shareId)
            append("&pass_code=").append(URLEncoder.encode(passCode, "UTF-8"))
            append("&limit=100&page_token=")
                .append(URLEncoder.encode(pageToken, "UTF-8"))
                .append("&thumbnail_size=SIZE_SMALL")
        }
        val request = panRequest(url, accessToken, deviceIdOrGuest())
        val data = panCall(request, "GET:/drive/v1/share")
        // 提取码状态检查：这三种情况 files 为空数组且 HTTP 200，不识别会被误判为「目录为空」
        when (data.optString("share_status")) {
            "PASS_CODE_EMPTY" -> throw ParseException(ParseErrorKind.UNSUPPORTED, "请输入提取码")
            "PASS_CODE_ERROR" -> throw ParseException(ParseErrorKind.UNKNOWN, "提取码不正确")
            "PASS_CODE_NEED" -> throw ParseException(ParseErrorKind.UNSUPPORTED, "这个分享需要提取码")
        }
        XunleiShareResult(
            title = data.optString("title"),
            files = data.optJSONArray("files")?.let(::parseFileArray) ?: emptyList(),
            passCodeToken = data.optString("pass_code_token"),
            shareId = shareId,
            nextPageToken = data.optString("next_page_token"),
        )
    }

    /** 分享子目录文件列表。 */
    suspend fun getShareDetail(
        shareId: String,
        parentId: String,
        passCodeToken: String,
        pageToken: String = "",
    ): Pair<List<ShareFile>, String> = withContext(Dispatchers.IO) {
        val url = buildString {
            append(XunleiConstants.SHARE_DETAIL_URL)
            append("?share_id=").append(shareId)
            append("&parent_id=").append(parentId)
            append("&pass_code_token=").append(URLEncoder.encode(passCodeToken, "UTF-8"))
            append("&limit=100&page_token=")
                .append(URLEncoder.encode(pageToken, "UTF-8"))
                .append("&thumbnail_size=SIZE_SMALL")
        }
        val request = panRequest(url, accessToken, deviceIdOrGuest())
        val data = panCall(request, "GET:/drive/v1/share/detail")
        val files = data.optJSONArray("files")?.let(::parseFileArray) ?: emptyList()
        files to data.optString("next_page_token")
    }

    /** 转存到自己的网盘，返回转存后的新文件 id。 */
    suspend fun restore(
        shareId: String,
        passCodeToken: String,
        parentFolderId: String,
        fileIds: List<String>,
    ): String = withContext(Dispatchers.IO) {
        requireLogin()
        val body = JSONObject()
            .put("share_id", shareId)
            .put("pass_code_token", passCodeToken)
            .put("parent_id", parentFolderId)
            .put("ancestor_ids", JSONArray())
            .put("file_ids", JSONArray().apply { fileIds.forEach { put(it) } })
            .put("specify_parent_id", true)
            .toString()
        val request = panRequest(
            XunleiConstants.RESTORE_URL,
            accessToken,
            deviceIdOrGuest(),
            body,
        )
        val data = panCall(request, "POST:/drive/v1/share/restore")
        // params.trace_file_ids 是 JSON 字符串：{"分享文件id":"转存后新id"}
        val trace = data.optJSONObject("params")?.optString("trace_file_ids").orEmpty()
        runCatching { JSONObject(trace) }.getOrNull()?.optString(fileIds.firstOrNull().orEmpty())
            ?.takeIf { it.isNotBlank() }
            ?: data.optString("file_id").takeIf { it.isNotBlank() }
            ?: throw ParseException(ParseErrorKind.UNKNOWN, "转存没有返回文件")
    }

    /**
     * 确保「box临时转存」目录存在并返回其 id。
     *
     * 迅雷个人网盘的根目录 `parent_id` 是空串而非 `"0"`：传 `"0"` 会被服务端拒成
     * `file_not_found`（文件(夹)不存在）。转存接口也要求目标父目录真实存在，
     * 所以先翻根目录找现成的临时目录，没有就创建一个。
     */
    suspend fun ensureTempDir(): String = withContext(Dispatchers.IO) {
        requireLogin()
        val filters = URLEncoder.encode("""{"trashed":{"eq":false}}""", "UTF-8")
        var pageToken = ""
        for (page in 0 until 100) {
            val url = buildString {
                append(XunleiConstants.FILES_URL)
                append("?parent_id=")
                append("&page_token=").append(URLEncoder.encode(pageToken, "UTF-8"))
                append("&limit=100&with_audit=true&filters=").append(filters)
                append("&thumbnail_size=SIZE_SMALL")
            }
            val data = panCall(
                panRequest(url, accessToken, deviceIdOrGuest()),
                "GET:/drive/v1/files",
            )
            val files = data.optJSONArray("files")?.let(::parseFileArray).orEmpty()
            files.firstOrNull { it.isdir && it.fname == XunleiConstants.TEMP_DIR_NAME }
                ?.fid
                ?.takeIf { it.isNotBlank() }
                ?.let { return@withContext it }
            val next = data.optString("next_page_token")
            if (next.isBlank()) break
            pageToken = next
        }
        createTempDir()
    }

    private suspend fun createTempDir(): String {
        val body = JSONObject()
            .put("kind", "drive#folder")
            .put("name", XunleiConstants.TEMP_DIR_NAME)
            .put("parent_id", "")
            .put("space", "")
            .toString()
        val request = panRequest(XunleiConstants.FILES_URL, accessToken, deviceIdOrGuest(), body)
        val data = panCall(request, "POST:/drive/v1/files")
        // 建目录接口返回 {"file":{"id":…},"task":…}；旧版/其它通道直接在顶层给 id。
        val id = data.optJSONObject("file")?.optString("id").orEmpty()
            .ifBlank { data.optString("id") }
        return id.takeIf { it.isNotBlank() }
            ?: throw ParseException(ParseErrorKind.UNKNOWN, "创建临时转存目录失败")
    }

    /**
     * 个人网盘文件详情里的直链。
     *
     * 对齐 YunX `XunleiApi.getFileDetail`：必须用**单文件详情**接口
     * `GET /drive/v1/files/{id}?_magic=2021&usage=PLAY`，直链在
     * `links."application/octet-stream".url`（带签名，可直接下载）；
     * `web_content_link` 只是网页预览链接，不能当下载直链用。
     * 早先用批量接口 `?ids=[id]` + 取 `items[0].web_content_link` 是移植偏差，
     * 取到的是预览链接／空串，加入下载会失败。
     */
    suspend fun getFileLink(fileId: String): DownloadLink = withContext(Dispatchers.IO) {
        requireLogin()
        val url = "${XunleiConstants.FILES_URL}/$fileId?_magic=2021&usage=PLAY" +
            "&thumbnail_size=SIZE_LARGE" +
            "&with=hdr10&with=subtitle_files&with=task&with=public_share_tag"
        val request = panRequest(url, accessToken, deviceIdOrGuest())
        val data = panCall(request, "GET:/drive/v1/files/$fileId")
        val links = data.optJSONObject("links")
        val link = links?.optJSONObject("application/octet-stream")?.optString("url").orEmpty()
            .ifBlank { data.optString("web_content_link") }
        if (link.isBlank()) {
            throw ParseException(ParseErrorKind.UNKNOWN, "没有拿到下载直链")
        }
        DownloadLink(
            fid = data.optString("id").ifBlank { fileId },
            filename = data.optString("name"),
            downloadUrl = link,
            size = data.optLong("size"),
            userAgent = XunleiConstants.APP_UA,
        )
    }

    /** 校验登录态：能取到 token 就算有效。 */
    suspend fun fetchNickname(token: String): String? = withContext(Dispatchers.IO) {
        if (token.isBlank()) return@withContext null
        // JWT 的第二段是 payload，base64 解出来能读用户名
        runCatching {
            val parts = token.split('.')
            if (parts.size < 2) return@runCatching null
            val payload = parts[1].let {
                String(android.util.Base64.decode(it, android.util.Base64.URL_SAFE), Charsets.UTF_8)
            }
            val json = JSONObject(payload)
            json.optString("name").takeIf { it.isNotBlank() }
                ?: json.optString("sub").takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    // ---------- 网页登录 ----------

    /**
     * 校验一个 access_token 是否真的能用（网页登录落库前调用）。
     *
     * 只用 localStorage 里读到的东西无法判断登录是否已完成——页面在登录过程中会把中间态写进去，
     * 所以这里打一次真实的云盘接口（GET /drive/v1/about）再决定要不要落库；
     * 网络异常也返回 false，交给上层的自动检测继续轮询重试，不会误判成「登录成功」。
     */
    suspend fun verifyAccessToken(
        accessToken: String,
        deviceId: String,
        captchaToken: String = "",
    ): Boolean = withContext(Dispatchers.IO) {
        if (accessToken.isBlank()) return@withContext false
        runCatching {
            val request = panRequest(
                "${XunleiConstants.PAN_BASE}/drive/v1/about",
                accessToken,
                deviceId,
            ).newBuilder().apply {
                if (captchaToken.isNotBlank()) header("X-Captcha-Token", captchaToken)
            }.build()
            ParseHttp.client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@use false
                val json = JSONObject(resp.body?.string() ?: "{}")
                // 该接口的返回结构随通道不同：App 通道包在 data 里，网页通道是**顶层** kind/quota。
                // 只判 data 会把网页登录的合法 token 误判成无效 →「登录后提示未检测到登录态」。
                json.optJSONObject("data") != null || json.optString("kind") == "drive#about"
            }
        }.getOrDefault(false)
    }

    /**
     * 用 refresh_token 换新的 access_token（网页通道）。
     *
     * 网页 token 只能用**网页** client_id 刷新，且不需要 client_secret；
     * 桌面 UA 与配套的 client hints 必须一起带，否则被风控拒绝。
     */
    suspend fun refreshWebToken(
        refreshToken: String,
        deviceId: String,
    ): Pair<String, String>? = withContext(Dispatchers.IO) {
        if (refreshToken.isBlank()) return@withContext null
        val body = JSONObject()
            .put("grant_type", "refresh_token")
            .put("client_id", XunleiWebCredential.CLIENT_ID)
            .put("refresh_token", refreshToken)
            .toString()
        val request = Request.Builder()
            .url("${XunleiConstants.AUTH_BASE}/v1/auth/token")
            .header("Content-Type", "application/json")
            .header("X-Device-Id", deviceId)
            .header("X-Client-Id", XunleiWebCredential.CLIENT_ID)
            .header("Origin", "https://pan.xunlei.com")
            .header("Referer", "https://pan.xunlei.com/")
            .header("User-Agent", XunleiWebCredential.DESKTOP_UA)
            .header("Sec-Ch-Ua", XunleiWebCredential.DESKTOP_SEC_CH_UA)
            .header("Sec-Ch-Ua-Mobile", XunleiWebCredential.DESKTOP_SEC_CH_UA_MOBILE)
            .header("Sec-Ch-Ua-Platform", XunleiWebCredential.DESKTOP_SEC_CH_UA_PLATFORM)
            .post(body.toRequestBody(jsonMediaType))
            .build()
        runCatching {
            ParseHttp.client.newCall(request).execute().use { resp ->
                val json = JSONObject(resp.body?.string() ?: "{}")
                val at = json.optString("access_token").ifBlank { json.optString("accessToken") }
                val rt = json.optString("refresh_token").ifBlank { json.optString("refreshToken") }
                if (at.isBlank()) null else at to rt
            }
        }.getOrNull()
    }

    /** 解析 JWT 的 sub（迅雷 user_id）；解析失败返回空串。 */
    fun jwtUserId(token: String): String = runCatching {
        val payload = token.split(".").getOrNull(1) ?: return@runCatching ""
        val json = String(
            android.util.Base64.decode(payload, android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING),
        )
        JSONObject(json).optString("sub")
    }.getOrDefault("")

    /** 解析 JWT 的 exp（秒）；解析失败返回 0。 */
    fun jwtExp(token: String): Long = runCatching {
        val payload = token.split(".").getOrNull(1) ?: return@runCatching 0L
        val json = String(
            android.util.Base64.decode(payload, android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING),
        )
        JSONObject(json).optLong("exp")
    }.getOrDefault(0L)

    // ---------- 内部 ----------

    private fun requireLogin() {
        if (accessToken.isBlank()) {
            throw ParseException(ParseErrorKind.UNSUPPORTED, "请先登录迅雷网盘")
        }
    }

    private fun deviceIdOrGuest(): String =
        if (accountDeviceId.isNotBlank()) accountDeviceId else guestDeviceId

    /**
     * pan 请求。
     *
     * ★ accessToken 为空 = 游客模式：**不写 Authorization 头** —— 迅雷分享接口允许匿名访问，
     *   但带上失效的 `Bearer ` 反而会被服务端判成 unauthenticated。
     *
     * ★ 必须带 `X-Client-Id`：网页通道的 captcha_token 是按 **client_id** 签发的，
     *   服务端会拿请求头里的 client_id 与 token 里的比对 —— 不一致就直接回
     *   `captcha_invalid` + 「client_id not match」（表现为用户看到的「验证码无效」）。
     */
    private fun panRequest(
        url: String,
        token: String,
        deviceId: String,
        body: String? = null,
    ): Request {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", XunleiConstants.WEB_UA)
            .header("X-Device-Id", deviceId)
            .header("X-Client-Id", XunleiConstants.WEB_CLIENT_ID)
            .header("X-Client-Version", "8.31.0.9726")
            .header("Content-Type", "application/json")
            .header("Origin", "https://pan.xunlei.com")
            .header("Referer", "https://pan.xunlei.com/")
        if (token.isNotBlank()) {
            builder.header("Authorization", "Bearer $token")
        }
        return if (body != null) {
            builder.post(body.toRequestBody(jsonMediaType)).build()
        } else {
            builder.get().build()
        }
    }

    /**
     * 发请求并解析。
     *
     * captcha 无效时重新签一个再试一次（网页通道的 captcha_token 只有 300 秒有效）。
     */
    private suspend fun panCall(request: Request, action: String): JSONObject =
        withContext(Dispatchers.IO) {
            var captcha = initWebCaptcha(deviceIdOrGuest(), action)
            repeat(2) { attempt ->
                val req = request.newBuilder().apply {
                    if (captcha.isNotBlank()) header("X-Captcha-Token", captcha)
                }.build()
                val response = ParseHttp.client.newCall(req).execute()
                val text = response.use { it.body?.string().orEmpty() }
                if (text.isBlank()) {
                    throw ParseException(
                        ParseErrorKind.UNKNOWN,
                        "迅雷响应为空（HTTP ${response.code}）",
                    )
                }
                val json = runCatching { JSONObject(text) }.getOrElse {
                    throw ParseException(
                        ParseErrorKind.UNKNOWN,
                        "迅雷响应解析失败（HTTP ${response.code}）",
                        it,
                    )
                }
                if (response.isSuccessful && !json.has("error")) {
                    // 有的接口把结果包在 data 里，有的直接放顶层；统一按 YunX 口径拆一层。
                    return@withContext json.optJSONObject("data") ?: json
                }
                val err = json.optString("error")
                if (err == "captcha_invalid" && attempt == 0) {
                    // client_id 配错：回退网页会话也救不回来（网页会话同样只认网页 client_id），
                    // 只会白等十几秒再失败，所以直接报错。
                    if (isClientIdMismatch(json)) {
                        throw ParseException(
                            ParseErrorKind.UNKNOWN,
                            "迅雷校验方式不匹配，请重新登录迅雷网盘",
                        )
                    }
                    captcha = initWebCaptcha(deviceIdOrGuest(), action)
                    return@repeat
                }
                val msg = json.optString("error_description")
                    .ifBlank { json.optString("message") }
                    .ifBlank { err }
                    .ifBlank { "迅雷请求失败" }
                throw ParseException(
                    if (err == "unauthenticated") ParseErrorKind.UNSUPPORTED else ParseErrorKind.UNKNOWN,
                    if (err == "unauthenticated") "登录态已失效，请重新登录迅雷网盘" else msg,
                )
            }
            throw ParseException(ParseErrorKind.UNKNOWN, "迅雷请求失败")
        }

    /** 服务端是否明确回了 client_id 配错（`error_details[].detail = "client_id not match"`） */
    private fun isClientIdMismatch(json: JSONObject): Boolean =
        json.toString().contains("client_id not match")

    /**
     * 网页通道 captcha/init：本地用网页 9 盐签名换 token（不依赖 WebView）。
     *
     * 网页的 `captcha_sign` 约一天有效，但换来的 token 只有 300 秒，所以每次都现签一次。
     */
    private suspend fun initWebCaptcha(deviceId: String, action: String): String =
        withContext(Dispatchers.IO) {
            val ts = System.currentTimeMillis()
            val sign = XunleiConstants.computeCaptchaSign(deviceId, ts)
            val body = JSONObject()
                .put("client_id", XunleiConstants.WEB_CLIENT_ID)
                .put("action", action)
                .put("device_id", deviceId)
                .put(
                    "meta",
                    JSONObject()
                        .put("username", "")
                        .put("phone_number", "")
                        .put("email", "")
                        .put("package_name", XunleiConstants.WEB_PACKAGE_NAME)
                        .put("client_version", XunleiConstants.WEB_CLIENT_VERSION)
                        .put("captcha_sign", sign)
                        .put("timestamp", ts.toString())
                        // 登录态必须带 JWT 里的 user_id：匿名签名换到的 captcha 只能读，
                        // 转存/取直链/建目录这类写接口会被判 captcha_invalid。
                        .put("user_id", jwtUserId(accessToken)),
                )
                .toString()
            val request = Request.Builder()
                .url(XunleiConstants.CAPTCHA_INIT_URL)
                .header("Accept", "*/*")
                .header("Content-Type", "text/plain;charset=UTF-8")
                .header("Origin", "https://pan.xunlei.com")
                .header("Referer", "https://pan.xunlei.com/")
                .header("User-Agent", XunleiConstants.WEB_UA)
                .post(body.toRequestBody(jsonMediaType))
                .build()
            runCatching {
                ParseHttp.client.newCall(request).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    val json = runCatching { JSONObject(text) }.getOrNull() ?: return@use null
                    json.optString("captcha_token").takeIf { it.isNotBlank() }
                }
            }.getOrNull().orEmpty()
        }

    private fun parseFileArray(array: JSONArray): List<ShareFile> = buildList {
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            add(
                ShareFile(
                    fid = item.optString("id"),
                    fname = item.optString("name"),
                    fsize = item.optLong("size"),
                    isdir = item.optString("kind") == "drive#folder",
                    pdirFid = item.optString("parent_id"),
                    fidToken = "",
                    modifyTime = item.optString("modified_time"),
                ),
            )
        }
    }
}
