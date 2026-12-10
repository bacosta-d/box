/*
 * box 解析层 —— 夸克网盘分享解析（游客态）。
 *
 * 移植自 YunX（云析）https://github.com/CYQawa/YunX
 * Copyright (C) 2026 CYQawa
 *
 * 本程序是自由软件：你可以按 GNU Affero 通用公共许可证第 3 版重新分发和/或修改它。
 *
 * 与 YunX 的 data/network/QuarkApi.kt + QuarkConstants.kt 同源。
 * 只保留「分享解析 + 游客取链」这一条链路，去掉了账号、转存、上传、个人网盘。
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

/** 夸克网盘常量（与 YunX 的 QuarkConstants 一致）。 */
object QuarkConstants {

    /** 解析/下载 API 强制 User-Agent。 */
    const val API_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "quark-cloud-drive/2.5.20 Chrome/100.0.4896.160 Electron/18.3.5.12-a038f7b798 " +
            "Safari/537.36 Channel/pckk_other_ch"

    const val API_BASE = "https://drive-pc.quark.cn"

    /** 获取分享 Token。 */
    const val SHARE_TOKEN_URL = "$API_BASE/1/clouddrive/share/sharepage/token?pr=ucpro&fr=pc"

    /** 获取分享文件列表。 */
    const val SHARE_DETAIL_URL = "$API_BASE/1/clouddrive/share/sharepage/detail?pr=ucpro&fr=pc"

    /** 获取下载直链。 */
    const val DOWNLOAD_URL = "$API_BASE/1/clouddrive/file/download?pr=ucpro&fr=pc&sys=win32&ve=3.23.2"

    /** 根目录 fid。 */
    const val DEFAULT_PDIR_FID = "0"

    /** 登录页（PC 环境）。 */
    const val LOGIN_URL = "https://pan.quark.cn/?fr=pc&platform=pc"

    /** 读 WebView 登录态用的 Cookie 域（CookieManager.getCookie 要完整 URL）。 */
    const val COOKIE_URL = "https://pan.quark.cn"

    /** 验证登录状态的接口。 */
    const val ACCOUNT_INFO_URL = "https://pan.quark.cn/account/info"

    /** 下载直链防盗链必须携带的 Referer。 */
    const val DOWNLOAD_REFERER = "https://pan.quark.cn/"
}

/**
 * 夸克网盘分享解析。
 *
 * 链路（游客态，无需账号）：
 * ```
 * POST sharepage/token   {pwd_id, passcode}                     → stoken
 * GET  sharepage/detail  ?pwd_id&stoken&pdir_fid&ver=2&_page&_size → 列表
 * POST file/download     {fids, fids_token, pwd_id, stoken}       → 直链
 * ```
 *
 * ★ 直链必须回带本次响应 Set-Cookie 下发的游客态令牌 `__pugs`，缺了 CDN 直接 412。
 */
class QuarkCloud {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    /** 游客态令牌 `__pugs`：未登录访问分享时由响应 Set-Cookie 下发，约 3 小时有效。 */
    @Volatile
    var guestPugs: String = ""
        private set

    /**
     * 账号信息：能问出昵称说明 Cookie 有效，返回 null 表示未登录。
     *
     * 该接口无 `status` 字段，成功标志为 `success:true` / `code:"OK"`。
     */
    suspend fun fetchNickname(cookie: String): String? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(QuarkConstants.ACCOUNT_INFO_URL)
            .header("Cookie", cookie)
            .header("User-Agent", QuarkConstants.API_USER_AGENT)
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
     * 登录态取链：与游客取链打的是同一个端点，只是 Cookie 用账号态 ——
     * 因此不受游客态「约 50MB」限制，也不会在用户网盘里留临时目录。
     */
    suspend fun getShareDownloadLink(
        fid: String,
        fidToken: String,
        shareId: String,
        stoken: String,
        cookie: String,
    ): DownloadLink = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("fids", JSONArray().put(fid))
            .put("fids_token", JSONArray().put(fidToken))
            .put("pwd_id", shareId)
            .put("stoken", stoken)
            // 与游客取链同构：这两个是社交转存令牌，游客取不到，官方前端同样传空串
            .put("speedup_session", "")
            .put("token", "")
            .toString()
        val request = Request.Builder()
            .url(QuarkConstants.DOWNLOAD_URL)
            .header("Cookie", cookie)
            .header("User-Agent", QuarkConstants.API_USER_AGENT)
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
            // 登录态直链由账号 Cookie 鉴权，不需要游客令牌
            guestCookie = cookie,
            referer = QuarkConstants.DOWNLOAD_REFERER,
            userAgent = QuarkConstants.API_USER_AGENT,
        )
    }

    /** 获取分享 Token（请求体携带 pwd_id / passcode）。 */
    suspend fun getShareToken(shareId: String, pwd: String?): ShareToken =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("pwd_id", shareId)
                .put("passcode", pwd ?: "")
                .put("support_visit_limit_private_share", true)
                .toString()
            // postJson 返回的已经是响应里的 data 对象（见 parseData），
            // 这里不能再解一次 data —— 那样只会拿到 null。
            val data = postJson(QuarkConstants.SHARE_TOKEN_URL, body, "")
            ShareToken(
                stoken = data.optString("stoken"),
                title = data.optString("title"),
                firstFid = data.optString("first_fid"),
            )
        }

    /**
     * 获取分享文件列表。
     *
     * ★ 该接口需携带 Origin / Referer，否则可能返回 400。
     */
    suspend fun getShareFiles(
        shareId: String,
        stoken: String,
        pdirFid: String,
        page: Int = 1,
        size: Int = 100,
    ): List<ShareFile> = withContext(Dispatchers.IO) {
        val url = buildString {
            append(QuarkConstants.SHARE_DETAIL_URL)
            append("&pwd_id=").append(shareId)
            append("&stoken=").append(URLEncoder.encode(stoken, "UTF-8"))
            append("&pdir_fid=").append(pdirFid)
            append("&ver=2")
            append("&force=0")
            append("&_page=").append(page)
            append("&_size=").append(size)
            append("&_fetch_banner=0")
            append("&_fetch_share=0")
            append("&fetch_relate_conversation=0")
            append("&_fetch_total=1")
            append("&_sort=file_type:asc,file_name:asc")
        }
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", QuarkConstants.API_USER_AGENT)
            .header("Origin", "https://pan.quark.cn")
            .header("Referer", "https://pan.quark.cn/")
            .get()
            .build()
        val data = parseData(request)
        val array = data.optJSONArray("list") ?: JSONArray()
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

    /**
     * 游客取链：把分享凭证直接交给 download 接口换直链，不转存到自己的网盘。
     *
     * ★ 响应 Set-Cookie 里的 `__pugs` 必须回带给 CDN（缺了 412），所以它跟着 [DownloadLink] 走。
     */
    suspend fun getGuestShareDownloadLink(
        fid: String,
        fidToken: String,
        shareId: String,
        stoken: String,
    ): DownloadLink = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("fids", JSONArray().put(fid))
            .put("fids_token", JSONArray().put(fidToken))
            .put("pwd_id", shareId)
            .put("stoken", stoken)
            .put("speedup_session", "")
            .put("token", "")
            .toString()
        val request = Request.Builder()
            .url(QuarkConstants.DOWNLOAD_URL)
            .apply { if (guestPugs.isNotBlank()) header("Cookie", guestPugs) }
            .header("User-Agent", QuarkConstants.API_USER_AGENT)
            .header("Content-Type", "application/json")
            .post(body.toRequestBody(jsonMediaType))
            .build()
        val response = ParseHttp.client.newCall(request).execute()
        // 先取本次响应的 __pugs：它与本次直链同响应绑定，不能用上一次的值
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
            referer = QuarkConstants.DOWNLOAD_REFERER,
            userAgent = QuarkConstants.API_USER_AGENT,
        )
    }

    /** 游客取链的服务端错误码 → 中文提示。 */
    private fun guestErrorMessage(code: Int, message: String): String = when (code) {
        23018 -> "文件超过游客直链的大小上限，需要登录账号才能下载"
        31001 -> "这个分享需要登录才能下载"
        14001 -> "分享已失效"
        41020 -> "访问令牌已过期，请重新解析"
        else -> message.ifBlank { "获取下载直链失败" }
    }

    /** 从响应 Set-Cookie 里取出游客态令牌，返回可直接当 Cookie 头用的 `__pugs=值`。 */
    private fun pugsFromSetCookies(setCookies: List<String>): String? =
        setCookies.asSequence()
            .map { it.substringBefore(';').trim() }
            .firstOrNull { it.startsWith("__pugs=") && it.length > "__pugs=".length }

    private suspend fun postJson(url: String, body: String, cookie: String): JSONObject {
        val request = Request.Builder()
            .url(url)
            .apply { if (cookie.isNotBlank()) header("Cookie", cookie) }
            .header("User-Agent", QuarkConstants.API_USER_AGENT)
            .header("Content-Type", "application/json")
            .post(body.toRequestBody(jsonMediaType))
            .build()
        return parseData(request)
    }

    /** 发请求并校验 status，把 data 交给调用方。 */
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
