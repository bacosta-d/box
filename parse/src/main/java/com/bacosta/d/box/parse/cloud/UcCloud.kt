/*
 * box 解析层 —— UC 网盘分享解析（游客态）。
 *
 * 移植自 YunX（云析）https://github.com/CYQawa/YunX
 * Copyright (C) 2026 CYQawa
 *
 * 本程序是自由软件：你可以按 GNU Affero 通用公共许可证第 3 版重新分发和/或修改它。
 *
 * 与 YunX 的 data/network/UCApi.kt + UCConstants.kt 同源。
 * 只保留「分享解析 + 游客取链」这一条链路。
 */
package com.bacosta.d.box.parse.cloud

import com.bacosta.d.box.parse.DownloadLink
import com.bacosta.d.box.parse.ParseErrorKind
import com.bacosta.d.box.parse.ParseException
import com.bacosta.d.box.parse.ParseHttp
import com.bacosta.d.box.parse.ShareFile
import com.bacosta.d.box.parse.ShareToken
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** UC 网盘常量（与 YunX 的 UCConstants 一致）。 */
object UcConstants {

    /** 普通 Web 客户端 UA。 */
    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/120.0.0.0 Safari/537.36"

    /** 游客链路专用 UA：uc-cloud-drive Electron 客户端（游客链路风控比登录态严）。 */
    const val GUEST_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "uc-cloud-drive/2.5.20 Chrome/100.0.4896.160 Electron/18.3.5.4-b478491100 " +
            "Safari/537.36 Channel/pckk_other_ch"

    /** 与 [GUEST_UA] 配套的 Sec-Ch-Ua。 */
    const val GUEST_SEC_CH_UA =
        "\"Not=A?Brand\";v=\"99\", \"Chromium\";v=\"100\", \"Google Chrome\";v=\"100\""

    /** 下载 OSS 直链必须携带的 Referer（缺它被 Callback 限速）。 */
    const val DOWNLOAD_REFERER = "https://drive.uc.cn/"

    /** 下载 OSS 直链的 Origin（对齐 YunX UCConstants.WEB_ORIGIN）。 */
    const val WEB_ORIGIN = "https://drive.uc.cn"

    const val API_BASE = "https://pc-api.uc.cn"

    const val SHARE_TOKEN_URL = "$API_BASE/1/clouddrive/share/sharepage/token?pr=UCBrowser&fr=pc"

    /**
     * 转存分享详情（官方下载流程实际使用的文件列表接口，GET + query 带 stoken）。
     * 该接口返回的 share_fid_token 与 stoken 绑定，download 才能通过 token 校验。
     */
    const val TRANSFER_SHARE_DETAIL_URL =
        "$API_BASE/1/clouddrive/transfer_share/detail?entry=ft&fr=pc&pr=UCBrowser"

    const val DOWNLOAD_URL = "$API_BASE/1/clouddrive/file/download?entry=ft&fr=pc&pr=UCBrowser"

    const val DEFAULT_PDIR_FID = "0"

    /** 登录页。 */
    const val LOGIN_URL = "https://drive.uc.cn/"

    /** 读 WebView 登录态用的 Cookie 域（CookieManager.getCookie 要完整 URL）。 */
    const val COOKIE_URL = "https://drive.uc.cn"

    /** 验证登录状态的接口。 */
    const val ACCOUNT_INFO_URL = "https://drive.uc.cn/account/info"
}

/**
 * UC 网盘分享解析。
 *
 * 链路与夸克几乎一致，只换域名、UA 与列表端点。
 * ★ 列表必须走 `transfer_share/detail`：普通 `sharepage/detail` 返回的
 * `share_fid_token` 与 stoken 不绑定，download 会校验不过。
 */
class UcCloud {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    /** 游客态令牌 `__pugs`。 */
    @Volatile
    var guestPugs: String = ""
        private set

    /**
     * 账号信息：能问出昵称说明 Cookie 有效，返回 null 表示未登录。
     */
    suspend fun fetchNickname(cookie: String): String? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(UcConstants.ACCOUNT_INFO_URL)
            .header("Cookie", cookie)
            .header("User-Agent", UcConstants.USER_AGENT)
            .get()
            .build()
        runCatching {
            ParseHttp.client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body?.string() ?: return@use null
                val json = JSONObject(body)
                if (json.optBoolean("success", false)) {
                    json.optJSONObject("data")
                        ?.optString("nickname")
                        ?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    /** 关键 Cookie 字段，缺失则视为未登录。 */
    fun isValidCookie(cookie: String?): Boolean =
        cookie != null && cookie.contains("__pus=") && cookie.contains("__puus=")

    /**
     * 登录态取链：与游客取链同一个端点、同一个 body，只是 Cookie 用账号态 ——
     * 因此不受游客态的大小限制。
     */
    suspend fun getShareDownloadLink(
        fid: String,
        fidToken: String,
        stoken: String,
        pwdId: String,
        cookie: String,
    ): DownloadLink = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("fids", JSONArray().put(fid))
            .put("pwd_id", pwdId)
            .put("stoken", stoken)
            .put("fids_token", JSONArray().put(fidToken))
            .toString()
        val request = Request.Builder()
            .url(UcConstants.DOWNLOAD_URL)
            .header("Cookie", cookie)
            .header("User-Agent", UcConstants.USER_AGENT)
            .header("Content-Type", "application/json")
            .post(body.toRequestBody(jsonMediaType))
            .build()
        val response = ParseHttp.client.newCall(request).execute()
        val bodyStr = response.use { it.body?.string().orEmpty() }
        val json = runCatching { JSONObject(bodyStr) }.getOrElse {
            throw ParseException(
                ParseErrorKind.UNKNOWN,
                "直链响应解析失败（HTTP ${response.code}）",
                it,
            )
        }
        val code = json.optInt("code")
        if (json.optInt("status") != 200 && code != 0) {
            throw ParseException(
                ParseErrorKind.UNKNOWN,
                when (code) {
                    31001 -> "登录态已失效，请重新登录"
                    23018 -> "服务端仍按游客大小限制放行"
                    else -> json.optString("message").ifBlank { "获取下载直链失败" }
                },
            )
        }
        val array = json.optJSONArray("data")
            ?: throw ParseException(ParseErrorKind.UNKNOWN, "直链响应缺少 data")
        val item = array.optJSONObject(0)
            ?: throw ParseException(ParseErrorKind.UNKNOWN, "没有拿到下载直链")
        DownloadLink(
            fid = item.optString("fid"),
            filename = item.optString("file_name").ifEmpty { item.optString("filename") },
            downloadUrl = item.optString("download_url"),
            size = item.optLong("size"),
            guestCookie = cookie,
            referer = UcConstants.DOWNLOAD_REFERER,
            userAgent = UcConstants.USER_AGENT,
            extraHeaders = mapOf("Origin" to UcConstants.WEB_ORIGIN),
        )
    }

    /** 获取分享 Token。 */
    suspend fun getShareToken(shareId: String, pwd: String?): ShareToken =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("pwd_id", shareId)
                .put("passcode", pwd ?: "")
                .put("share_for_transfer", true)
                .toString()
            // postJson 返回的已经是响应里的 data 对象（见 parseData），
            // 这里不能再解一次 data —— 那样只会拿到 null。
            val data = postJson(UcConstants.SHARE_TOKEN_URL, body, "", UcConstants.USER_AGENT)
            ShareToken(
                stoken = data.optString("stoken"),
                title = data.optString("title"),
                firstFid = data.optString("first_fid"),
            )
        }

    /** 获取分享文件列表（transfer_share/detail）。 */
    suspend fun getShareFiles(
        shareId: String,
        stoken: String,
        pdirFid: String,
        page: Int = 1,
        size: Int = 50,
    ): List<ShareFile> = withContext(Dispatchers.IO) {
        val url = buildString {
            append(UcConstants.TRANSFER_SHARE_DETAIL_URL)
            append("&pwd_id=").append(shareId)
            append("&pdir_fid=").append(pdirFid)
            append("&fetch_file_list=1")
            append("&passcode=")
            append("&_page=").append(page)
            append("&_size=").append(size)
            append("&_fetch_total=1")
            append("&_fetch_task=1")
            append("&_fetch_share=1")
            append("&_sort=")
            append("&stoken=").append(URLEncoder.encode(stoken, "UTF-8"))
        }
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", UcConstants.USER_AGENT)
            .header("Origin", "https://fast.uc.cn")
            .header("Referer", "https://fast.uc.cn/")
            .get()
            .build()
        val data = parseData(request)
        // 兼容 data.list 与 data.detail_info.list 两种结构
        val array = data.optJSONArray("list")
            ?: data.optJSONObject("detail_info")?.optJSONArray("list")
            ?: JSONArray()
        buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                add(
                    ShareFile(
                        fid = item.optString("fid"),
                        fname = item.optString("file_name"),
                        fsize = item.optLong("size"),
                        isdir = item.optBoolean("dir", false),
                        pdirFid = item.optString("pdir_fid"),
                        fidToken = item.optString("share_fid_token"),
                    ),
                )
            }
        }
    }

    /** 游客取链。 */
    suspend fun getGuestShareDownloadLink(
        fid: String,
        fidToken: String,
        stoken: String,
        pwdId: String,
    ): DownloadLink = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("fids", JSONArray().put(fid))
            .put("pwd_id", pwdId)
            .put("stoken", stoken)
            .put("fids_token", JSONArray().put(fidToken))
            .toString()
        val request = Request.Builder()
            .url(UcConstants.DOWNLOAD_URL)
            .apply { if (guestPugs.isNotBlank()) header("Cookie", guestPugs) }
            .header("User-Agent", UcConstants.GUEST_UA)
            .header("Sec-Ch-Ua", UcConstants.GUEST_SEC_CH_UA)
            .header("Content-Type", "application/json")
            .post(body.toRequestBody(jsonMediaType))
            .build()
        val response = ParseHttp.client.newCall(request).execute()
        val responsePugs = pugsFromSetCookies(response.headers("Set-Cookie"))
        val bodyStr = response.use { it.body?.string().orEmpty() }
        if (responsePugs != null) guestPugs = responsePugs
        val json = runCatching { JSONObject(bodyStr) }.getOrElse {
            throw ParseException(
                ParseErrorKind.UNKNOWN,
                "直链响应解析失败（HTTP ${response.code}）",
                it,
            )
        }
        val code = json.optInt("code")
        if (json.optInt("status") != 200 && code != 0) {
            throw ParseException(ParseErrorKind.UNKNOWN, guestErrorMessage(code, json.optString("message")))
        }
        val array = json.optJSONArray("data")
            ?: throw ParseException(ParseErrorKind.UNKNOWN, "直链响应缺少 data")
        val item = array.optJSONObject(0)
            ?: throw ParseException(ParseErrorKind.UNKNOWN, "没有拿到下载直链")
        DownloadLink(
            fid = item.optString("fid"),
            filename = item.optString("file_name").ifEmpty { item.optString("filename") },
            downloadUrl = item.optString("download_url"),
            size = item.optLong("size"),
            guestCookie = responsePugs ?: guestPugs,
            referer = UcConstants.DOWNLOAD_REFERER,
            userAgent = UcConstants.GUEST_UA,
            extraHeaders = mapOf(
                "Sec-Ch-Ua" to UcConstants.GUEST_SEC_CH_UA,
                "Origin" to UcConstants.WEB_ORIGIN,
            ),
        )
    }

    /** 游客取链的服务端错误码 → 中文提示。 */
    private fun guestErrorMessage(code: Int, message: String): String = when (code) {
        31001 -> "这个分享需要登录才能下载"
        23018 -> "文件超过游客直链的大小上限，需要登录账号才能下载"
        14001 -> "分享已失效"
        41020 -> "访问令牌已过期，请重新解析"
        else -> message.ifBlank { "获取下载直链失败" }
    }

    private fun pugsFromSetCookies(setCookies: List<String>): String? =
        setCookies.asSequence()
            .map { it.substringBefore(';').trim() }
            .firstOrNull { it.startsWith("__pugs=") && it.length > "__pugs=".length }

    private suspend fun postJson(
        url: String,
        body: String,
        cookie: String,
        userAgent: String,
    ): JSONObject {
        val request = Request.Builder()
            .url(url)
            .apply { if (cookie.isNotBlank()) header("Cookie", cookie) }
            .header("User-Agent", userAgent)
            .header("Content-Type", "application/json")
            .post(body.toRequestBody(jsonMediaType))
            .build()
        return parseData(request)
    }

    private fun parseData(request: Request): JSONObject {
        val response = ParseHttp.client.newCall(request).execute()
        val text = response.use { it.body?.string().orEmpty() }
        val json = runCatching { JSONObject(text) }.getOrElse {
            throw ParseException(
                ParseErrorKind.UNKNOWN,
                "响应解析失败（HTTP ${response.code}）",
                it,
            )
        }
        if (json.optInt("status") != 200) {
            throw ParseException(
                ParseErrorKind.UNKNOWN,
                json.optString("message").ifBlank { "请求失败（HTTP ${response.code}）" },
            )
        }
        return json.optJSONObject("data")
            ?: throw ParseException(ParseErrorKind.UNKNOWN, "响应缺少 data")
    }
}
