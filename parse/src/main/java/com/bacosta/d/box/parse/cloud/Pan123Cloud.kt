/*
 * box 解析层 —— 123 云盘分享解析。
 *
 * 移植自 YunX（云析）https://github.com/CYQawa/YunX
 * Copyright (C) 2026 CYQawa
 *
 * 本程序是自由软件：你可以按 GNU Affero 通用公共许可证第 3 版重新分发和/或修改它。
 *
 * 与 YunX 的 data/network/Pan123Api.kt + Pan123Constants.kt 同源。
 *
 * ★ 列目录**匿名**（GET /b/api/share/get，无签名）；
 * ★ 取直链**需要登录**（POST /b/api/share/download/info，要 Bearer JWT + CRC32 签名）。
 */
package com.bacosta.d.box.parse.cloud

import android.util.Base64
import com.bacosta.d.box.parse.DownloadLink
import com.bacosta.d.box.parse.ParseErrorKind
import com.bacosta.d.box.parse.ParseException
import com.bacosta.d.box.parse.ParseHttp
import com.bacosta.d.box.parse.ShareFile
import java.net.URLEncoder
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.ThreadLocalRandom
import java.util.zip.CRC32
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/** 123 云盘常量（与 YunX 的 Pan123Constants 一致）。 */
object Pan123Constants {

    const val API_BASE = "https://yun.123pan.cn"
    const val DOWNLOAD_BASE = "https://www.123865.com"

    /** 网页登录页：未登录自动进入登录流程；登录后 localStorage 写入 authorToken。 */
    const val WEB_LOGIN_URL = "https://yun.123pan.cn/"

    /** 读 WebView 登录态用的 Cookie 域。 */
    const val COOKIE_URL = "https://yun.123pan.cn"

    /** 网页登录态在 localStorage 中的键名：值即 Bearer JWT。 */
    const val LOCAL_STORAGE_TOKEN_KEY = "authorToken"

    /** 分享文件列表（GET /b/api/share/get，匿名、无签名）。 */
    const val SHARE_GET_URL = "$API_BASE/b/api/share/get"

    /** 分享下载信息（POST /b/api/share/download/info，需登录+签名）。 */
    const val SHARE_DOWNLOAD_INFO_URL = "$DOWNLOAD_BASE/b/api/share/download/info"

    /** 用户信息（GET /b/api/user/info，校验登录态/取昵称）。 */
    const val USER_INFO_URL = "$API_BASE/b/api/user/info"

    const val WEB_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/127.0.0.0 Safari/537.36"

    /** Dart UA（分享列表匿名请求）。 */
    const val DART_UA = "Dart/3.12 (dart:io)"

    const val PLATFORM_WEB = "web"
    const val PLATFORM_ANDROID = "android"
    const val APP_VERSION_WEB = "3"
    const val APP_VERSION_ANDROID = "39"

    /** 分享下载真实 CDN 直链下载时必须携带的 Referer。 */
    const val DOWNLOAD_REFERER = "https://yun.123pan.cn/"

    /** 数字 0-9 的替换表，索引 = 数字值。 */
    const val SIGN_TABLE = "adefghlmyijnopkqrstubcvwsz"

    /** 签名内部固定 OS / VER。 */
    const val SIGN_OS = "web"
    const val SIGN_VER = "3"

    /** timeSign 时间基准偏移：ts + 57600 秒（+16h，UTC 格式化）。 */
    const val SIGN_OFFSET_SECONDS = 57600L

    /** 生成 32 位十六进制 loginuuid（设备标识，不参与签名，可固定复用）。 */
    fun newLoginUuid(): String {
        val chars = "0123456789abcdef"
        return buildString {
            repeat(32) { append(chars.random()) }
        }
    }
}

/**
 * 123 云盘分享解析。
 *
 * 链路：
 * ```
 * GET  /b/api/share/get?shareKey&SharePwd&Page   → 列表（匿名）
 * POST /b/api/share/download/info                → 直链（需 Bearer + 签名）
 * ```
 */
class Pan123Cloud {

    private val jsonMediaType = "application/json;charset=UTF-8".toMediaType()

    /** 设备标识（`loginuuid` 请求头）：长期稳定，不能每次都换。 */
    @Volatile
    var loginUuid: String = Pan123Constants.newLoginUuid()
        private set

    /** 设置设备标识（由界面层持久化后传入）。 */
    fun setDeviceId(uuid: String) {
        if (uuid.length == 32 && uuid.all { it in "0123456789abcdefABCDEF" }) {
            loginUuid = uuid
        }
    }

    /** 登录态：Bearer JWT。空串 = 匿名（只能列目录，取不到链）。 */
    @Volatile
    var token: String = ""
        private set

    /** 设置登录态。 */
    fun setToken(value: String) {
        token = value.trim()
    }

    /**
     * 分享文件列表（匿名）。
     *
     * ⚠️ 无提取码时**不能传 `SharePwd`**（传空值会 400）。
     *
     * @return (文件列表, 下一页游标 or null=末页)。`Next=="−1"` 无下一页。
     */
    suspend fun getShareFiles(
        shareKey: String,
        sharePwd: String,
        parentFileId: String = "",
        next: String = "",
        page: Int = 1,
    ): Pair<List<ShareFile>, String?> = withContext(Dispatchers.IO) {
        val url = buildString {
            append(Pan123Constants.SHARE_GET_URL)
            append("?limit=100")
            append("&next=").append(next)
            append("&orderBy=file_name")
            append("&orderDirection=asc")
            append("&shareKey=").append(URLEncoder.encode(shareKey, "UTF-8"))
            append("&ParentFileId=").append(parentFileId)
            append("&Page=").append(page)
            if (sharePwd.isNotBlank()) {
                append("&SharePwd=").append(URLEncoder.encode(sharePwd, "UTF-8"))
            }
        }
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", Pan123Constants.DART_UA)
            .get()
            .build()
        val json = executeJson(request)
        checkOk(json, "取文件列表失败")
        val data = json.optJSONObject("data") ?: return@withContext Pair(emptyList(), null)
        if (data.optBoolean("Expired", false)) {
            throw ParseException(ParseErrorKind.NOT_FOUND, "分享已过期")
        }
        val files = parseInfoList(data)
        // Next=="−1" 无下一页；空串表示还有下一页；数字为游标
        val nextCursor = data.optString("Next").takeIf { it != "-1" }
        Pair(files, nextCursor)
    }

    /** 分享文件取下载直链（需登录 + 签名）。 */
    suspend fun getShareDownloadLink(shareKey: String, file: ShareFile): DownloadLink =
        withContext(Dispatchers.IO) {
            if (token.isBlank()) {
                throw ParseException(ParseErrorKind.UNSUPPORTED, "请先登录 123 云盘")
            }
            val (s3KeyFlag, etag, _) = decodeToken(file.fidToken)
            val body = JSONObject()
                .put("ShareKey", shareKey)
                .put("FileID", file.fid)
                .put("S3KeyFlag", s3KeyFlag)
                .put("Size", file.fsize)
                .put("Etag", etag)
            // 签名 path 与请求头一致（含 /b）；分享下载信息走 android 平台头，签名内部仍固定 web/3
            val json = postAuth(
                Pan123Constants.SHARE_DOWNLOAD_INFO_URL,
                "/b/api/share/download/info",
                body.toString(),
                token,
                platform = Pan123Constants.PLATFORM_ANDROID,
                appVersion = Pan123Constants.APP_VERSION_ANDROID,
            )
            checkOk(json, "取下载直链失败")
            val data = json.optJSONObject("data")
                ?: throw ParseException(ParseErrorKind.UNKNOWN, "没有拿到下载直链")
            val downloadUrl = data.optString("DownloadURL")
            if (downloadUrl.isBlank()) {
                throw ParseException(ParseErrorKind.UNKNOWN, "没有拿到下载直链")
            }
            // download-v2 包装 URL → Base64 解码 params 得真实 CDN 文件 URL
            val decoded = decodeDownloadUrl(downloadUrl) ?: downloadUrl
            // 同样循环跟随可能存在的 redirect_url（auto_redirect=0）
            val realUrl = followRedirectUrl(decoded)
            DownloadLink(
                fid = file.fid,
                filename = file.fname,
                downloadUrl = realUrl,
                size = file.fsize,
                referer = Pan123Constants.DOWNLOAD_REFERER,
                userAgent = Pan123Constants.WEB_UA,
            )
        }

    /** 校验登录态并取昵称。 */
    suspend fun fetchNickname(): String? = withContext(Dispatchers.IO) {
        if (token.isBlank()) return@withContext null
        val json = runCatching {
            getAuth(Pan123Constants.USER_INFO_URL, "/b/api/user/info", token)
        }.getOrNull() ?: return@withContext null
        checkOk(json, "校验登录态失败")
        json.optJSONObject("data")?.optString("Nickname")?.takeIf { it.isNotBlank() }
    }

    // ---------- 签名与请求 ----------

    /** 标准 CRC-32（IEEE 802.3）→ 8 位小写十六进制。 */
    private fun crc32Hex(s: String): String {
        val crc = CRC32()
        crc.update(s.toByteArray(Charsets.UTF_8))
        return java.lang.Long.toHexString(crc.value and 0xFFFFFFFFL)
    }

    /**
     * 生成 123 云盘签名头：
     * - auth-key (timeSign) = crc32_hex(替换表映射后的 UTC "YYYYMMDDHHmm"，基准 ts + 57600s)；
     * - auth-value = "<ts>-<random>-<crc32_hex(ts|random|path|web|3|auth_key)>"。
     *
     * @param path URL 路径：含 /b 前缀、不含 host、不含 query。
     */
    private fun makeSign(path: String, ts: Long = System.currentTimeMillis() / 1000): Pair<String, String> {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = (ts + Pan123Constants.SIGN_OFFSET_SECONDS) * 1000L
        }
        val minute = String.format(
            "%04d%02d%02d%02d%02d",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH),
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE),
        )
        val substituted = minute.map { Pan123Constants.SIGN_TABLE[it - '0'] }.joinToString("")
        val authKey = crc32Hex(substituted)

        val random = ThreadLocalRandom.current().nextInt(0, 10_000_000)
        val data = "$ts|$random|$path|${Pan123Constants.SIGN_OS}|${Pan123Constants.SIGN_VER}|$authKey"
        val authValue = "$ts-$random-${crc32Hex(data)}"
        return authKey to authValue
    }

    /** 鉴权 GET（带 auth-key/auth-value 签名头）。 */
    private suspend fun getAuth(url: String, path: String, token: String): JSONObject {
        val (ak, av) = makeSign(path)
        val request = Request.Builder()
            .url(url)
            .header("platform", Pan123Constants.PLATFORM_WEB)
            .header("app-version", Pan123Constants.APP_VERSION_WEB)
            .header("authorization", "Bearer $token")
            .header("loginuuid", loginUuid)
            .header("auth-key", ak)
            .header("auth-value", av)
            .header("User-Agent", Pan123Constants.WEB_UA)
            .header("Accept", "application/json, text/plain, */*")
            .get()
            .build()
        return executeJson(request)
    }

    /** 鉴权 POST（带 auth-key/auth-value 签名头）。 */
    private suspend fun postAuth(
        url: String,
        path: String,
        body: String,
        token: String,
        platform: String = Pan123Constants.PLATFORM_WEB,
        appVersion: String = Pan123Constants.APP_VERSION_WEB,
    ): JSONObject {
        val (ak, av) = makeSign(path)
        val request = Request.Builder()
            .url(url)
            .header("platform", platform)
            .header("app-version", appVersion)
            .header("authorization", "Bearer $token")
            .header("loginuuid", loginUuid)
            .header("auth-key", ak)
            .header("auth-value", av)
            .header("Content-Type", "application/json;charset=UTF-8")
            .header("User-Agent", Pan123Constants.WEB_UA)
            .post(body.toRequestBody(jsonMediaType))
            .build()
        return executeJson(request)
    }

    private suspend fun executeJson(request: Request): JSONObject {
        val response = ParseHttp.client.newCall(request).execute()
        val body = response.use { it.body?.string().orEmpty() }
        if (body.isBlank()) {
            throw ParseException(
                ParseErrorKind.UNKNOWN,
                "响应为空（HTTP ${response.code}）",
            )
        }
        return runCatching { JSONObject(body) }.getOrElse {
            throw ParseException(
                ParseErrorKind.UNKNOWN,
                "响应解析失败（HTTP ${response.code}）",
                it,
            )
        }
    }

    /** 成功判定：code == 0。 */
    private fun checkOk(json: JSONObject, fallback: String) {
        val code = json.optInt("code", -1)
        if (code == 0) return
        val msg = json.optString("message").ifBlank { fallback }
        throw ParseException(ParseErrorKind.UNKNOWN, "$msg（code=$code）")
    }

    private fun parseInfoList(data: JSONObject): List<ShareFile> {
        val arr = data.optJSONArray("InfoList") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val type = item.optInt("Type", 0)
                add(
                    ShareFile(
                        fid = item.optString("FileId"),
                        fname = item.optString("FileName"),
                        fsize = item.optLong("Size"),
                        isdir = type == 1,
                        pdirFid = item.optString("ParentFileId"),
                        // 下载/转存需要 S3KeyFlag + Etag + StorageNode，编码进 fidToken
                        fidToken = "${item.optString("S3KeyFlag")}|" +
                            "${item.optString("Etag")}|${item.optString("StorageNode")}",
                        modifyTime = item.optString("UpdateAt"),
                    ),
                )
            }
        }
    }

    /** 解码 fidToken（"S3KeyFlag|Etag|StorageNode"）。 */
    private fun decodeToken(fidToken: String): Triple<String, String, String> {
        val parts = fidToken.split('|')
        return Triple(
            parts.getOrNull(0) ?: "",
            parts.getOrNull(1) ?: "",
            parts.getOrNull(2) ?: "",
        )
    }

    /** 解码 123 下载 URL（兼容整段 base64 与 download-v2?params=<base64> 两种形态）。 */
    private fun decodeDownloadUrl(downloadUrl: String): String? {
        val trimmed = downloadUrl.trim()
        // 形态 1：整段 base64（不含协议头的串）
        if (!trimmed.contains("://")) {
            return runCatching {
                String(Base64.decode(trimmed, Base64.DEFAULT), Charsets.UTF_8)
                    .takeIf { it.startsWith("http", ignoreCase = true) }
            }.getOrNull()
        }
        // 形态 2：download-v2?params=<base64>
        val idx = trimmed.indexOf("params=")
        if (idx < 0) return null
        val params = trimmed.substring(idx + "params=".length).substringBefore("&")
        return runCatching {
            val normalized = params.replace('-', '+').replace('_', '/')
            String(Base64.decode(normalized, Base64.DEFAULT), Charsets.UTF_8)
        }.getOrNull()
    }

    /**
     * 跟随 123 CDN 的 redirect_url：带 `auto_redirect=0` 时，GET 直链返回
     * JSON `{"code":0,"data":{"redirect_url":"…"}}` 而非直接文件，且可能多跳。
     */
    private suspend fun followRedirectUrl(initialUrl: String): String {
        var url = initialUrl
        repeat(5) {
            val next = probeJsonRedirect(url) ?: return url
            url = next
        }
        return url
    }

    /** 探测单跳：响应为小 JSON 且含 data.redirect_url 时返回新地址，否则 null。 */
    private suspend fun probeJsonRedirect(url: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(url)
                .header("Referer", Pan123Constants.DOWNLOAD_REFERER)
                .header("User-Agent", Pan123Constants.DART_UA)
                .get()
                .build()
            ParseHttp.client.newCall(request).execute().use { response ->
                val len = response.header("Content-Length")?.toLongOrNull() ?: -1L
                if (len in 0..8192) {
                    val body = response.body?.string() ?: return@use null
                    if (body.trimStart().startsWith("{")) {
                        runCatching {
                            JSONObject(body).optJSONObject("data")
                                ?.optString("redirect_url")
                                ?.takeIf { it.isNotBlank() }
                        }.getOrNull()
                    } else {
                        null
                    }
                } else {
                    null
                }
            }
        }.getOrNull()
    }
}
