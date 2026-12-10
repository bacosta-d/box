/*
 * box 解析层 —— 115 网盘分享解析。
 *
 * 移植自 YunX（云析）https://github.com/CYQawa/YunX
 * Copyright (C) 2026 CYQawa
 *
 * 本程序是自由软件：你可以按 GNU Affero 通用公共许可证第 3 版重新分发和/或修改它。
 *
 * 与 YunX 的 data/network/Pan115Api.kt + Pan115Constants.kt 同源，
 * 只保留分享链路（列目录 → 取直链）。
 *
 * ★ 115 的取直链必须用**客户端 UA**（`Mozilla/5.0 115Browser/<版本>`）：
 *   浏览器 UA 会被判「版本过低」直接拒发直链（50029），连小文件都不行。
 *   版本号从 appversion.115.com 动态拉，拉不到才用兜底值。
 */
package com.bacosta.d.box.parse.cloud

import com.bacosta.d.box.parse.DownloadLink
import com.bacosta.d.box.parse.ParseErrorKind
import com.bacosta.d.box.parse.ParseException
import com.bacosta.d.box.parse.ParseHttp
import com.bacosta.d.box.parse.ShareFile
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

/** 115 网盘常量（与 YunX 的 Pan115Constants 一致）。 */
object Pan115Constants {

    const val API_BASE = "https://webapi.115.com"
    const val SHARE_HOST = "https://115cdn.com"
    const val REFERER = "https://115.com/"
    const val DOWNLOAD_REFERER = "https://115.com/"

    /** 网页登录页。 */
    const val WEB_LOGIN_URL = "https://115.com/"

    /** 读 WebView 登录态用的 Cookie 域。 */
    const val COOKIE_URL = "https://115.com"

    /** 用户信息接口（校验登录态 / 取昵称）。 */
    const val USER_INFO_URL = "$API_BASE/user/info?ct=json"

    const val SHARE_SNAP_URL = "$API_BASE/share/snap"
    const val SHARE_DOWNLOAD_URL = "$API_BASE/share/downurl"

    const val ROOT_CID = "0"
    const val SHARE_PAGE_LIMIT = 100

    const val WEB_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/127.0.0.0 Safari/537.36"

    /** 携带 Cookie 时必须声明。 */
    const val X_REQUESTED_WITH = "XMLHttpRequest"

    /** 下载专用客户端 UA 的版本号兜底值。 */
    const val CLIENT_UA_VERSION_FALLBACK = "36.0.1"

    /** 115 客户端版本接口（免登录可用）。 */
    const val APP_VERSION_URL = "https://appversion.115.com/1/web/1.0/api/chrome"

    /** 拼客户端 UA。 */
    fun clientUa(version: String): String = "Mozilla/5.0 115Browser/$version"

    /**
     * **下载专用客户端 UA**（进程级缓存）。
     *
     * 115 会按 UA 判定「网页端 / 客户端」：浏览器 UA 连小文件的下载请求都会被差别对待；
     * 版本号过低则直接 `50029`。取直链前会先刷新版本号。
     */
    @Volatile
    var CLIENT_UA: String = clientUa(CLIENT_UA_VERSION_FALLBACK)
        private set

    /** 用最新的客户端版本号刷新 [CLIENT_UA]（非法值忽略，失败时保留旧值）。 */
    fun applyClientVersion(version: String?) {
        val value = version?.trim().orEmpty()
        if (value.isEmpty() || !value.first().isDigit() || value.length > 16) return
        if (!value.all { it.isDigit() || it == '.' }) return
        if (CLIENT_UA.endsWith("/$value")) return
        CLIENT_UA = clientUa(value)
    }

    /** 分享页 Referer。 */
    fun shareReferer(shareCode: String, receiveCode: String): String =
        if (receiveCode.isBlank()) {
            "$SHARE_HOST/s/$shareCode"
        } else {
            "$SHARE_HOST/s/$shareCode?password=$receiveCode&"
        }

    /** 取 Cookie 中某字段的值。 */
    fun cookieValue(cookie: String, name: String): String? =
        cookie.split(';')
            .asSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("$name=") }
            ?.substringAfter('=')
            ?.takeIf { it.isNotBlank() }

    /** 登录态 Cookie 是否可用：只校验 `UID`（SEID/KID 是 HttpOnly 且会轮换）。 */
    fun hasLoginCookie(cookie: String): Boolean = cookieValue(cookie, "UID") != null

    /**
     * Cookie 里的 `UID` 形如 `103616022_A1_<时间戳>`，取前面的纯数字部分。
     * 分享直链的 `user_id` 要这个数字形式。
     */
    fun extractUserId(cookie: String): String? =
        cookieValue(cookie, "UID")?.substringBefore('_')?.takeIf { it.isNotBlank() }
}

/** 115 分享页的一页数据。 */
data class Pan115SharePage(
    val files: List<ShareFile>,
    val total: Int,
    /** 分享者 UID：取直链必需。 */
    val userId: String,
    val title: String,
    val shareState: Int,
)

/**
 * 115 网盘分享解析。
 *
 * 链路：
 * ```
 * GET /share/snap?share_code&receive_code&cid&format=json → 列表 + 分享者 user_id
 * GET /share/downurl?dl=1&user_id&share_code&file_id        → 直链（客户端 UA）
 * ```
 *
 * ★ 响应头会下发 900 秒的 CDN Cookie，必须与直链一起使用。
 */
class Pan115Cloud {

    /** 分享列目录，同时带回分享者 `user_id` 与分享标题。 */
    suspend fun getSharePage(
        shareCode: String,
        receiveCode: String,
        cid: String,
        cookie: String,
        offset: Int = 0,
        limit: Int = Pan115Constants.SHARE_PAGE_LIMIT,
    ): Pan115SharePage = withContext(Dispatchers.IO) {
        val url = buildString {
            append(Pan115Constants.SHARE_SNAP_URL)
            append("?share_code=").append(encode(shareCode))
            append("&receive_code=").append(encode(receiveCode))
            append("&offset=").append(offset)
            append("&limit=").append(limit)
            append("&asc=0&cid=").append(encode(cid.ifBlank { Pan115Constants.ROOT_CID }))
            append("&format=json")
        }
        val json = getJson(url, cookie, Pan115Constants.shareReferer(shareCode, receiveCode))
        checkState(json, "取分享列表失败")
        val data = json.optJSONObject("data") ?: return@withContext Pan115SharePage(
            files = emptyList(),
            total = 0,
            userId = "",
            title = "",
            shareState = 0,
        )
        val shareInfo = data.optJSONObject("shareinfo")
        Pan115SharePage(
            files = parseShareFiles(data),
            total = data.optInt("count", 0),
            userId = data.optJSONObject("userinfo")?.optString("user_id").orEmpty(),
            title = shareInfo?.optString("share_title").orEmpty(),
            shareState = data.optInt("share_state", shareInfo?.optInt("share_state") ?: 0),
        )
    }

    /**
     * 分享直链。
     *
     * ★ **必须用客户端 UA**：浏览器 UA 会被判「版本过低」直接拒发直链（50029）。
     */
    suspend fun getShareDownloadLink(
        shareCode: String,
        receiveCode: String,
        userId: String,
        file: ShareFile,
        cookie: String,
    ): DownloadLink = withContext(Dispatchers.IO) {
        if (userId.isBlank()) {
            throw ParseException(ParseErrorKind.UNKNOWN, "缺少分享者 ID")
        }
        refreshClientVersion()
        val url = buildString {
            append(Pan115Constants.SHARE_DOWNLOAD_URL)
            append("?dl=1")
            append("&user_id=").append(encode(userId))
            append("&share_code=").append(encode(shareCode))
            append("&file_id=").append(encode(file.fid))
            if (receiveCode.isNotBlank()) {
                append("&receive_code=").append(encode(receiveCode))
            }
        }
        val (json, cdnCookie) = executeJson(
            baseBuilder(
                url,
                cookie,
                Pan115Constants.shareReferer(shareCode, receiveCode),
                Pan115Constants.CLIENT_UA,
            ).get().build(),
        )
        checkState(json, "取下载直链失败")
        val data = json.optJSONObject("data")
            ?: throw ParseException(ParseErrorKind.UNKNOWN, "没有拿到下载直链")
        // 网页 JS 取的是 file_url_302 || url.url，这里三种形态都兜住
        val fileUrl = data.optString("file_url_302")
            .ifBlank { data.optString("file_url") }
            .ifBlank { data.optJSONObject("url")?.optString("url").orEmpty() }
        if (fileUrl.isBlank()) {
            throw ParseException(ParseErrorKind.UNKNOWN, "没有拿到下载直链")
        }
        DownloadLink(
            fid = file.fid,
            filename = data.optString("fn").ifBlank { file.fname },
            downloadUrl = fileUrl,
            size = data.optString("fs").toLongOrNull() ?: file.fsize,
            // 115 CDN 同时校验登录 Cookie + 直链响应下发的 900 秒中转 Cookie，缺一即 403 no cookie value。
            guestCookie = listOf(cookie, cdnCookie.orEmpty()).filter { it.isNotBlank() }.joinToString("; "),
            referer = Pan115Constants.DOWNLOAD_REFERER,
            userAgent = Pan115Constants.CLIENT_UA,
        )
    }

    /** 校验登录态并取昵称。 */
    suspend fun fetchNickname(cookie: String): String? = withContext(Dispatchers.IO) {
        if (!Pan115Constants.hasLoginCookie(cookie)) return@withContext null
        val json = runCatching {
            getJson(Pan115Constants.USER_INFO_URL, cookie, Pan115Constants.REFERER)
        }.getOrNull() ?: return@withContext null
        if (!json.optBoolean("state", false)) return@withContext null
        val data = json.optJSONObject("data") ?: return@withContext null
        data.optString("user_name").takeIf { it.isNotBlank() }
    }

    // ---------- 内部 ----------

    /** 刷新客户端版本号（拉不到就保留旧值）。 */
    private suspend fun refreshClientVersion() = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(Pan115Constants.APP_VERSION_URL)
                .header("User-Agent", Pan115Constants.WEB_UA)
                .get()
                .build()
            ParseHttp.client.newCall(request).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(text) }.getOrNull() ?: return@use
                val version = json.optJSONObject("data")?.optString("version_code")
                    ?: json.optString("version_code")
                Pan115Constants.applyClientVersion(version)
            }
        }
    }

    private fun parseShareFiles(data: JSONObject): List<ShareFile> {
        val array = data.optJSONArray("list") ?: return emptyList()
        val result = ArrayList<ShareFile>(array.length())
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val fid = item.optString("fid")
            val isDir = item.optInt("fc", if (fid.isBlank()) 0 else 1) == 0
            val id = if (isDir) item.optString("cid") else fid
            if (id.isBlank()) continue
            result.add(
                ShareFile(
                    fid = id,
                    fname = item.optString("n"),
                    fsize = if (isDir) 0L else item.optLong("s"),
                    isdir = isDir,
                    pdirFid = if (isDir) item.optString("pid") else item.optString("cid"),
                    fidToken = "",
                    modifyTime = item.optString("t"),
                ),
            )
        }
        return result
    }

    private fun baseBuilder(
        url: String,
        cookie: String,
        referer: String,
        userAgent: String = Pan115Constants.WEB_UA,
    ): Request.Builder {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Referer", referer)
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .header("Accept-Encoding", "gzip, deflate")
        if (cookie.isNotBlank()) {
            builder.header("Cookie", cookie)
            builder.header("X-Requested-With", Pan115Constants.X_REQUESTED_WITH)
        }
        return builder
    }

    /** 发请求并同时取出响应头下发的 CDN Cookie（115 的直链要带它，有效期 900 秒）。 */
    private fun executeJson(request: Request): Pair<JSONObject, String?> {
        val response = ParseHttp.client.newCall(request).execute()
        val cdnCookie = response.headers("Set-Cookie")
            .firstOrNull { it.contains("cdn") || it.contains("UID") }
            ?.substringBefore(';')
            ?.takeIf { it.isNotBlank() }
        val text = response.use { it.body?.string().orEmpty() }
        if (text.isBlank()) {
            throw ParseException(ParseErrorKind.UNKNOWN, "响应为空（HTTP ${response.code}）")
        }
        return runCatching { JSONObject(text) }.getOrElse {
            throw ParseException(ParseErrorKind.UNKNOWN, "响应不是 JSON", it)
        } to cdnCookie
    }

    private fun getJson(url: String, cookie: String, referer: String): JSONObject {
        val request = baseBuilder(url, cookie, referer).get().build()
        return executeJson(request).first
    }

    private fun checkState(json: JSONObject, fallback: String) {
        if (json.optBoolean("state", false)) return
        val errno = json.optInt("errno")
        val message = json.optString("error").orEmpty().ifBlank { fallback }
        throw ParseException(
            ParseErrorKind.UNKNOWN,
            if (errno > 0) "$message（errno=$errno）" else message,
        )
    }

    private fun encode(s: String): String = URLEncoder.encode(s, "UTF-8")
}
