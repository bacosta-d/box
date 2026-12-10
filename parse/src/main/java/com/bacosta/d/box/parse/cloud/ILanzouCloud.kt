/*
 * box 解析层 —— 蓝奏云优享版（ilanzou.com）分享解析（匿名）。
 *
 * 移植自 YunX（云析）https://github.com/CYQawa/YunX
 * Copyright (C) 2026 CYQawa
 *
 * 本程序是自由软件：你可以按 GNU Affero 通用公共许可证第 3 版重新分发和/或修改它。
 *
 * 与 YunX 的 data/network/ILanzouApi.kt + ILanzouConstants.kt 同源，
 * 只保留匿名分享链路（shareList / shareDownload）。
 */
package com.bacosta.d.box.parse.cloud

import com.bacosta.d.box.parse.DownloadLink
import com.bacosta.d.box.parse.ParseErrorKind
import com.bacosta.d.box.parse.ParseException
import com.bacosta.d.box.parse.ParseHttp
import com.bacosta.d.box.parse.ShareFile
import java.net.URI
import java.net.URLEncoder
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import com.bacosta.d.box.core.BoxAgents

/** 蓝奏云优享版常量（与 YunX 的 ILanzouConstants 一致）。 */
object ILanzouConstants {

    const val WEB_SITE = "https://www.ilanzou.com"

    /** 分享业务主机（分享页 JS config.apiBaseURL）。 */
    const val SHARE_API_BASE = "https://apix.ilanzou.com"

    const val SHARE_LIST = "$SHARE_API_BASE/unproved/share/list"
    const val SHARE_REDIRECT = "$SHARE_API_BASE/unproved/file/redirect"

    const val WEB_UA =
        BoxAgents.CHROME_DESKTOP

    const val DEV_TYPE = "6"
    const val DEV_VERSION = "125"

    /** 分享页 devModel 与网页一致（首字母大写）。 */
    const val SHARE_DEV_MODEL = "Chrome"

    /** 页大小固定 60。 */
    const val PAGE_SIZE = 60

    /** AES 密钥。 */
    const val AES_KEY = "lanZouY-disk-app"

    /** 文件 id 前缀 f:。 */
    const val FILE_PREFIX = "f:"

    /** 文件夹 id 前缀 d:（与 YunX 的 ILanzouConstants 一致）。 */
    const val FOLDER_PREFIX = "d:"

    /** 根目录 id。 */
    const val ROOT_FOLDER_ID = "0"

    fun newUuid(): String {
        val chars = "abcdefghijklmnopqrstuvwxyz0123456789"
        return buildString(16) { repeat(16) { append(chars.random()) } }
    }
}

/**
 * 蓝奏云优享版分享解析。
 *
 * 链路（匿名）：
 * ```
 * GET  /unproved/share/list?…&shareId=…   → 列表
 * GET  /unproved/file/redirect?downloadId=AES(fileId|userId)&auth=AES(fileId|ts)&timestamp=AES(ts)
 * ```
 */
class ILanzouCloud {

    /** 分享文件列表（匿名）。[folderId] 为空时返回分享根条目。 */
    suspend fun shareList(shareId: String, folderId: String?, uuid: String): List<ShareFile> =
        withContext(Dispatchers.IO) {
            val all = mutableListOf<ShareFile>()
            val seen = mutableSetOf<String>()
            var page = 1
            while (page <= 1000) {
                val params = mutableListOf<Pair<String, String>>()
                if (!folderId.isNullOrBlank()) params += "folderId" to folderId
                params += "offset" to page.toString()
                params += "limit" to ILanzouConstants.PAGE_SIZE.toString()
                val url = shareUrl(ILanzouConstants.SHARE_LIST, uuid, shareId, params)
                val json = execShare(
                    Request.Builder().url(url).headers(commonHeaders()).get().build(),
                )
                val list = json.optJSONArray("list") ?: break
                if (list.length() == 0) break
                var added = 0
                for (i in 0 until list.length()) {
                    val item = list.optJSONObject(i) ?: continue
                    val file = parseItem(item) ?: continue
                    if (seen.add(file.fid)) {
                        all.add(file)
                        added++
                    }
                }
                if (added == 0) break
                val totalPage = json.optInt("totalPage", 0)
                if (totalPage > 0 && page >= totalPage) break
                if (totalPage <= 0 && list.length() < ILanzouConstants.PAGE_SIZE) break
                page++
            }
            all
        }

    /** 分享文件取链（匿名）。 */
    suspend fun shareDownload(shareId: String, fileId: String, userId: String, uuid: String): DownloadLink =
        withContext(Dispatchers.IO) {
            val ts = System.currentTimeMillis()
            val params = listOf(
                "downloadId" to aesHex("$fileId|$userId"),
                "enable" to "1",
                "devType" to ILanzouConstants.DEV_TYPE,
                "uuid" to uuid,
                "timestamp" to aesHex(ts.toString()),
                "auth" to aesHex("$fileId|$ts"),
                "shareId" to shareId,
            )
            val query = params.joinToString("&") { (k, v) -> "$k=${encodeToken(v)}" }
            val url = "${ILanzouConstants.SHARE_REDIRECT}?$query"
            val noRedirect = ParseHttp.client.newBuilder().followRedirects(false).build()
            noRedirect.newCall(
                Request.Builder().url(url).headers(commonHeaders()).get().build(),
            ).execute().use { resp ->
                val location = resp.header("Location")
                if (resp.code in 300..399 && !location.isNullOrBlank()) {
                    val resolved = runCatching {
                        URI(ILanzouConstants.SHARE_API_BASE).resolve(location).toString()
                    }.getOrDefault(location)
                    return@withContext DownloadLink(
                        fid = ILanzouConstants.FILE_PREFIX + fileId,
                        filename = "",
                        downloadUrl = resolved,
                        size = 0L,
                        referer = "${ILanzouConstants.WEB_SITE}/",
                        extraHeaders = mapOf("Origin" to ILanzouConstants.WEB_SITE),
                    )
                }
                val body = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(body) }.getOrNull()
                    ?: throw ParseException(ParseErrorKind.UNKNOWN, "没有拿到下载直链")
                val link = firstNonBlank(
                    json.optString("url"),
                    json.optJSONObject("data")?.optString("url").orEmpty(),
                )
                if (link.isBlank()) {
                    throw ParseException(
                        ParseErrorKind.UNKNOWN,
                        firstNonBlank(json.optString("msg"), "没有拿到下载直链"),
                    )
                }
                DownloadLink(
                    fid = ILanzouConstants.FILE_PREFIX + fileId,
                    filename = "",
                    downloadUrl = link,
                    size = 0L,
                    referer = "${ILanzouConstants.WEB_SITE}/",
                    extraHeaders = mapOf("Origin" to ILanzouConstants.WEB_SITE),
                )
            }
        }

    // ---------- 内部 ----------

    /**
     * 分享列表条目。
     *
     * ★ `fileType == 2` 是**文件夹**：它的 id 字段是 `folderId`（不是 `fileId`），
     *   名字字段是 `folderName`。移植时只按文件解析，文件夹会被当成空名文件丢掉，
     *   于是文件夹分享解析出来是空的。
     */
    private fun parseItem(item: JSONObject): ShareFile? {
        if (item.optInt("fileType", 0) == 2) {
            val folderId = firstNonBlank(
                item.optString("folderId"),
                item.optInt("folderId", 0).toString(),
            )
            if (folderId.isBlank() || folderId == "0") return null
            return ShareFile(
                fid = ILanzouConstants.FOLDER_PREFIX + folderId,
                fname = item.optString("folderName"),
                fsize = 0L,
                isdir = true,
                pdirFid = "",
                fidToken = "",
            )
        }
        val fid = firstNonBlank(
            item.optString("fileId"),
            item.optInt("fileId", 0).toString(),
        )
        if (fid.isBlank() || fid == "0") return null
        return ShareFile(
            fid = ILanzouConstants.FILE_PREFIX + fid,
            fname = item.optString("fileName"),
            fsize = item.optLong("fileSize", 0L) * 1024L,
            isdir = false,
            pdirFid = "",
            fidToken = "",
        )
    }

    /** 分享专用 URL 组装：公共参数 + shareId + 业务参数（不带 appToken）。 */
    private fun shareUrl(
        path: String,
        uuid: String,
        shareId: String,
        params: List<Pair<String, String>>,
    ): String {
        val parts = mutableListOf<Pair<String, String>>()
        parts += "uuid" to uuid
        parts += "devType" to ILanzouConstants.DEV_TYPE
        parts += "devCode" to uuid
        parts += "devModel" to ILanzouConstants.SHARE_DEV_MODEL
        parts += "devVersion" to ILanzouConstants.DEV_VERSION
        parts += "appVersion" to ""
        parts += "timestamp" to aesHex(System.currentTimeMillis().toString())
        parts += "extra" to "2"
        parts += "shareId" to shareId
        parts += params
        val query = parts.joinToString("&") { (k, v) -> "$k=${encodeToken(v)}" }
        return "$path?$query"
    }

    /** appToken 特殊编码：标准 query 编码后把 %3A 还原为字面冒号。 */
    private fun encodeToken(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("%3A", ":")

    private fun commonHeaders(): okhttp3.Headers {
        val builder = okhttp3.Headers.Builder()
            .add("User-Agent", ILanzouConstants.WEB_UA)
            .add("Origin", ILanzouConstants.WEB_SITE)
            .add("Referer", "${ILanzouConstants.WEB_SITE}/")
            .add("Accept", "application/json, text/plain, */*")
            .add("Accept-Language", "zh-CN,zh;q=0.9")
            // 该站 CDN/WAF（ESA + acw_tc）会对浏览器式请求放行、对「裸」HTTP 客户端返回空列表，
            // 故补全 Chrome 客户端提示头，否则 share/list 恒为空。
            .add(
                "sec-ch-ua",
                "\"Google Chrome\";v=\"131\", \"Chromium\";v=\"131\", \"Not_A Brand\";v=\"24\"",
            )
            .add("sec-ch-ua-mobile", "?0")
            .add("sec-ch-ua-platform", "\"Windows\"")
            .add("sec-fetch-dest", "empty")
            .add("sec-fetch-mode", "cors")
            .add("sec-fetch-site", "same-site")
        return builder.build()
    }

    /** 分享接口执行：非 200 时用服务端 msg（如「分享id不能为空」）。 */
    private fun execShare(request: Request): JSONObject {
        ParseHttp.client.newCall(request).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            val json = runCatching { JSONObject(body) }.getOrElse {
                throw ParseException(
                    ParseErrorKind.UNKNOWN,
                    "分享接口请求失败（HTTP ${resp.code}）",
                    it,
                )
            }
            val code = json.optInt("code", -1)
            if (code != 200) {
                throw ParseException(
                    ParseErrorKind.UNKNOWN,
                    firstNonBlank(json.optString("msg"), "分享接口请求失败（code=$code）"),
                )
            }
            return json
        }
    }

    private fun aesHex(plain: String): String {
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        val key = SecretKeySpec(ILanzouConstants.AES_KEY.toByteArray(Charsets.UTF_8), "AES")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val out = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return out.joinToString("") { "%02x".format(it) }
    }

    private fun firstNonBlank(vararg values: String): String =
        values.firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()
}
