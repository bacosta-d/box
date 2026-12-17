/*
 * box 解析层 —— 139（和彩云）分享解析。
 *
 * 移植自 YunX（云析）https://github.com/CYQawa/YunX
 * Copyright (C) 2026 CYQawa
 *
 * 本程序是自由软件：你可以按 GNU Affero 通用公共许可证第 3 版重新分发和/或修改它。
 *
 * 与 YunX 的 data/network/C139Api.kt + C139Constants.kt 同源。
 *
 * ★ 139 的请求体是 **AES-CBC 加密**的（base64(IV(16B) ‖ 密文)），
 *   `mcloud-sign` 头则按**明文 body**计算（加密只是传输包装）。
 *   列目录是匿名端点（不带 Authorization / mcloud-sign），取直链要账号。
 */
package com.bacosta.d.box.parse.cloud

import android.util.Base64
import com.bacosta.d.box.parse.DownloadLink
import com.bacosta.d.box.parse.ParseErrorKind
import com.bacosta.d.box.parse.ParseException
import com.bacosta.d.box.parse.ParseHttp
import com.bacosta.d.box.parse.ShareFile
import java.io.ByteArrayInputStream
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.GZIPInputStream
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** 139 网盘常量（与 YunX 的 C139Constants 一致）。 */
object C139Constants {

    const val LOGIN_URL = "https://yun.139.com/m/#/login"

    /** 读 WebView 登录态用的 Cookie 域。 */
    const val COOKIE_URL = "https://mail.10086.cn"

    /** 备用 Cookie 域：网页版直接下发的 authorization / ud_id 在这里。 */
    const val COOKIE_URL_BACKUP = "https://yun.139.com"

    const val SHARE_BASE = "https://share-kd-njs.yun.139.com"

    const val SHARE_LIST_URL = "$SHARE_BASE/yun-share/richlifeApp/devapp/IOutLink/getOutLinkInfoV6"
    const val SHARE_LINK_URL = "$SHARE_BASE/yun-share/richlifeApp/devapp/IOutLink/dlFromOutLinkV3"

    /** 分享接口用的 16 字节 AES 密钥（口令 XML 接口用另一把 24 字节的，不能串用）。 */
    const val SHARE_AES_KEY = "PVGDwmcvfs1uV3d1"

    const val SHARE_X_DEVICEINFO = "||3|12.27.0|||||chrome 150.0.0.0|360X444|zh-cn|||"
    const val SHARE_X_HUAWEI_CHANNELSRC = "10245500"
    const val SHARE_X_MM_SOURCE = "0002"

    /** 分享接口 User-Agent（必须浏览器 UA，不能用 okhttp 自己的）。 */
    const val SHARE_MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/150.0.0.0 Mobile Safari/537.36"

    /** 直链 redrUrl 下载用的桌面 UA（对齐 YunX C139Constants.PC_UA）。 */
    const val DOWNLOAD_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/120.0.0.0 Safari/537.36"

    /** 提取 authorization（形如 "Basic cGM6..."）；没有返回 null。 */
    fun extractAuthorization(cookie: String?): String? {
        if (cookie.isNullOrBlank()) return null
        for (kv in cookie.split(";")) {
            val kv2 = kv.trim()
            if (kv2.startsWith("authorization=")) {
                val v = kv2.substringAfter('=')
                if (v.isNotBlank()) return v
            }
        }
        return null
    }

    /** 从 Cookie 提取完整账号（解析接口用，必须完整手机号）。 */
    fun extractAccountFull(cookie: String?): String? {
        if (cookie.isNullOrBlank()) return null
        // 1) ORCHES-I-ACCOUNT-ENCRYPT：base64 手机号
        cookie.split(";").forEach { kv ->
            val kv2 = kv.trim()
            if (kv2.startsWith("ORCHES-I-ACCOUNT-ENCRYPT=")) {
                val v = kv2.substringAfter('=')
                if (v.isNotBlank()) {
                    val decoded = runCatching {
                        String(Base64.decode(v, Base64.DEFAULT), Charsets.UTF_8)
                    }.getOrNull()
                    if (!decoded.isNullOrBlank()) return decoded
                }
            }
        }
        // 2) authorization："Basic base64(pc:账号:authToken)"
        extractAuthorization(cookie)?.let { auth ->
            val account = runCatching {
                val b64 = auth.removePrefix("Basic").trim()
                String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)
                    .split(":").getOrNull(1)
            }.getOrNull()
            if (!account.isNullOrBlank()) return account
        }
        // 3) Login_UserNumber：手机号 / 账号（139 邮箱 SSO 会种这个字段）
        cookie.split(";").forEach { kv ->
            val kv2 = kv.trim()
            if (kv2.startsWith("Login_UserNumber=")) {
                val v = kv2.substringAfter('=')
                if (v.isNotBlank()) return v
            }
        }
        return null
    }

    /**
     * 登录态是否有效：authorization 存在，或快速登录双字段 Os_SSo_Sid + RMKEY 齐全。
     *
     * 139 手机版登录后可能只下发快速登录 Cookie，此时也应视为已登录。
     */
    fun isValidCookie(cookie: String?): Boolean {
        if (cookie.isNullOrBlank()) return false
        if (cookie.split(";").any { kv ->
                val v = kv.trim()
                v.startsWith("authorization=") && v.length > "authorization=".length
            }
        ) {
            return true
        }
        return listOf("Os_SSo_Sid", "RMKEY").all { key ->
            cookie.split(";").any { kv ->
                val v = kv.trim()
                v.startsWith("$key=") && v.length > key.length + 1
            }
        }
    }
}

/**
 * 139（和彩云）分享解析。
 *
 * 链路：
 * ```
 * POST getOutLinkInfoV6（匿名，AES-CBC 加密体）  → 文件列表
 * POST dlFromOutLinkV3（需 authorization）        → data.redrUrl（OBS 直链，900s）
 * ```
 *
 * ★ 139 把【子文件夹】放在 `caLst`、【文件】放在 `coLst`，两个都要解析，
 *   否则「顶层是文件夹」的分享会显示为空。
 */
class C139Cloud {

    private val jsonMediaType = "application/json;charset=UTF-8".toMediaType()

    private val shareAesKey: SecretKeySpec =
        SecretKeySpec(C139Constants.SHARE_AES_KEY.toByteArray(Charsets.UTF_8), "AES")

    /** 分享列目录（匿名）。[pcaId] 根目录传 "root"，子目录传父级 caID。 */
    suspend fun getShareFiles(
        linkId: String,
        pcaId: String,
        passwd: String,
        begin: Int = 1,
        end: Int = 200,
    ): List<ShareFile> = withContext(Dispatchers.IO) {
        val req = JSONObject()
            .put("account", "")          // 列表端点 account 必须为空串
            .put("linkID", linkId)
            .put("passwd", passwd)
            .put("caSrt", 1)
            .put("coSrt", 1)
            .put("srtDr", 0)
            .put("bNum", begin)
            .put("pCaID", pcaId)
            .put("eNum", end)
        val plain = JSONObject().put("getOutLinkInfoReq", req).toString()
        val respJson = sharePostAnonymous(C139Constants.SHARE_LIST_URL, plain)
        checkResult(respJson, "取文件列表失败")
        val data = respJson.optJSONObject("data") ?: return@withContext emptyList()
        val result = mutableListOf<ShareFile>()

        // 1) 子文件夹列表 caLst
        data.optJSONArray("caLst")?.let { ca ->
            for (i in 0 until ca.length()) {
                val item = ca.optJSONObject(i) ?: continue
                result.add(
                    ShareFile(
                        fid = item.optString("caID"),
                        fname = item.optString("caName"),
                        fsize = 0,
                        isdir = true,
                        pdirFid = pcaId,
                        fidToken = "",
                        modifyTime = item.optString("udTime").ifBlank { item.optString("ctTime") },
                    ),
                )
            }
        }

        // 2) 文件列表 coLst（含 coType==2 的文件夹）
        data.optJSONArray("coLst")?.let { co ->
            for (i in 0 until co.length()) {
                val item = co.optJSONObject(i) ?: continue
                result.add(
                    ShareFile(
                        fid = item.optString("coID"),
                        fname = item.optString("coName"),
                        fsize = item.optLong("coSize"),
                        isdir = item.optBoolean("isdir", item.optInt("coType", 1) == 2),
                        pdirFid = pcaId,
                        fidToken = "",
                        modifyTime = item.optString("udTime").ifBlank { item.optString("ctTime") },
                    ),
                )
            }
        }
        result
    }

    /** 分享取直链（需账号 authorization）。 */
    suspend fun getShareDownloadLink(
        coId: String,
        linkId: String,
        account: String,
        authorization: String?,
    ): DownloadLink = withContext(Dispatchers.IO) {
        val reqV3 = JSONObject()
            .put("account", account)
            .put("linkID", linkId)
            .put("coIDLst", JSONObject().put("item", JSONArray().put(coId)))
            .put("commonAccountInfo", JSONObject().put("account", account).put("accountType", 1))
        val plain = JSONObject().put("dlFromOutLinkReqV3", reqV3).toString()
        val respJson = sharePostEncrypted(C139Constants.SHARE_LINK_URL, plain, authorization)
        checkResult(respJson, "取下载直链失败")
        val data = respJson.optJSONObject("data")
            ?: throw ParseException(ParseErrorKind.UNKNOWN, "没有拿到下载直链")
        val url = data.optString("redrUrl")
        if (url.isBlank()) {
            throw ParseException(ParseErrorKind.UNKNOWN, "没有拿到下载直链")
        }
        DownloadLink(
            fid = coId,
            filename = data.optString("fileName")
                .ifEmpty { data.optString("coName").ifEmpty { coId } },
            downloadUrl = url,
            size = data.optLong("coSize", data.optLong("size")),
            userAgent = C139Constants.DOWNLOAD_UA,
        )
    }

    /** 校验登录态：有效 Cookie 即算登录成功，账号解不出时用占位昵称。 */
    suspend fun fetchNickname(cookie: String): String? = withContext(Dispatchers.IO) {
        if (!C139Constants.isValidCookie(cookie)) return@withContext null
        C139Constants.extractAccountFull(cookie)?.takeIf { it.isNotBlank() } ?: "139 账号"
    }

    // ---------- 内部 ----------

    /**
     * 匿名 POST（列表端点专用）：
     * 不带 Authorization、不带 mcloud-sign、不带 mcloud-* 头；body 仍加密；
     * 必须带 `hcy-cool-flag: 1`（网关选择解密方案的开关，缺它业务层拿不到明文 → 9530）。
     */
    private fun sharePostAnonymous(url: String, plainBody: String): JSONObject {
        val encrypted = encryptBody(plainBody)
        val request = Request.Builder()
            .url(url)
            .header("hcy-cool-flag", "1")
            .header("x-deviceinfo", C139Constants.SHARE_X_DEVICEINFO)
            .header("x-huawei-channelsrc", C139Constants.SHARE_X_HUAWEI_CHANNELSRC)
            .header("x-mm-source", C139Constants.SHARE_X_MM_SOURCE)
            .header("Content-Type", "application/json;charset=UTF-8")
            .header("User-Agent", C139Constants.SHARE_MOBILE_UA)
            .header("Origin", "https://yun.139.com")
            .header("Referer", "https://yun.139.com/")
            .header("Accept", "application/json, text/plain, */*")
            .post(encrypted.toRequestBody(jsonMediaType))
            .build()
        val response = ParseHttp.client.newCall(request).execute()
        val body = response.use { it.body?.string().orEmpty() }
        // 响应体应为加密 base64；网关透传明文时兜底
        return runCatching { JSONObject(decryptBody(body)) }.getOrElse { JSONObject(body) }
    }

    /** 分享专用 POST：body 加密发送，mcloud-sign 按明文算，响应解密。 */
    private fun sharePostEncrypted(
        url: String,
        plainBody: String,
        authorization: String?,
    ): JSONObject {
        val encrypted = encryptBody(plainBody)
        val request = Request.Builder()
            .url(url)
            .apply { if (!authorization.isNullOrBlank()) header("Authorization", authorization) }
            .header("hcy-cool-flag", "1")
            .header("x-deviceinfo", C139Constants.SHARE_X_DEVICEINFO)
            .header("x-huawei-channelsrc", C139Constants.SHARE_X_HUAWEI_CHANNELSRC)
            .header("x-mm-source", C139Constants.SHARE_X_MM_SOURCE)
            .header("mcloud-sign", signHeader(plainBody))
            .header("Content-Type", "application/json;charset=UTF-8")
            .header("User-Agent", C139Constants.SHARE_MOBILE_UA)
            .header("Origin", "https://yun.139.com")
            .header("Referer", "https://yun.139.com/")
            .header("Accept", "application/json, text/plain, */*")
            .post(encrypted.toRequestBody(jsonMediaType))
            .build()
        val response = ParseHttp.client.newCall(request).execute()
        val body = response.use { it.body?.string().orEmpty() }
        return runCatching { JSONObject(decryptBody(body)) }.getOrElse { JSONObject(body) }
    }

    private fun checkResult(json: JSONObject, fallback: String) {
        val resultCode = json.optString("resultCode")
        if (resultCode.isNotBlank() && resultCode != "0") {
            throw ParseException(
                ParseErrorKind.UNKNOWN,
                json.optString("desc").ifBlank { "$fallback（code=$resultCode）" },
            )
        }
        if (!json.optBoolean("success", true)) {
            throw ParseException(
                ParseErrorKind.UNKNOWN,
                json.optString("desc").ifBlank { fallback },
            )
        }
    }

    /** 加密：base64(IV(16B) ‖ AES_CBC(key, IV, 明文))。 */
    private fun encryptBody(plaintext: String): String {
        val iv = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, shareAesKey, IvParameterSpec(iv))
        val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv + ct, Base64.NO_WRAP)
    }

    /** 解密：base64 → 明文 JSON；解密后若为 gzip（首 2 字节 0x1f 0x8b）先解压。 */
    private fun decryptBody(b64: String): String {
        val raw = Base64.decode(b64.trim(), Base64.NO_WRAP)
        val iv = raw.copyOfRange(0, 16)
        val ct = raw.copyOfRange(16, raw.size)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, shareAesKey, IvParameterSpec(iv))
        var d = cipher.doFinal(ct)
        if (d.size > 2 && d[0] == 0x1f.toByte() && d[1] == 0x8b.toByte()) {
            d = GZIPInputStream(ByteArrayInputStream(d)).use { it.readBytes() }
        }
        return String(d, Charsets.UTF_8)
    }

    /** `mcloud-sign` 头值：`<ts>,<rand>,<sign>`。 */
    private fun signHeader(bodyJson: String): String {
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        val rand = buildString {
            val pool = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
            repeat(16) { append(pool.random()) }
        }
        return "$ts,$rand,${calSign(bodyJson, ts, rand)}"
    }

    /**
     * calSign：body' 单字符 ASCII 升序 → base64 → md5(base64) + md5(ts:rand) → md5 → upper。
     * 签名必须基于与实际发送一致的「明文 JSON」字符串（字段顺序、无空格）。
     */
    private fun calSign(bodyJson: String, ts: String, rand: String): String {
        val encoded = encodeURIComponent(bodyJson)
        val sorted = encoded.toCharArray().sorted().joinToString("")
        val b64 = Base64.encodeToString(sorted.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val res = md5(b64) + md5("$ts:$rand")
        return md5(res).uppercase()
    }

    /** encodeURIComponent（+→%20，并还原 ! ' ( ) *）。 */
    private fun encodeURIComponent(s: String): String =
        URLEncoder.encode(s, "UTF-8")
            .replace("+", "%20")
            .replace("%21", "!")
            .replace("%27", "'")
            .replace("%28", "(")
            .replace("%29", ")")
            .replace("%2A", "*")

    private fun md5(s: String): String {
        val digest = MessageDigest.getInstance("MD5")
        return digest.digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }
}
