/*
 * box 解析层 —— 光鸭云盘分享解析（匿名）。
 *
 * 移植自 YunX（云析）https://github.com/CYQawa/YunX
 * Copyright (C) 2026 CYQawa
 *
 * 本程序是自由软件：你可以按 GNU Affero 通用公共许可证第 3 版重新分发和/或修改它。
 *
 * 与 YunX 的 data/network/GuangYaApi.kt + GuangYaConstants.kt 同源，
 * 只保留匿名分享链路（摘要 → 提取码换令牌 → 游标翻页 → 取链）。
 */
package com.bacosta.d.box.parse.cloud

import com.bacosta.d.box.parse.DownloadLink
import com.bacosta.d.box.parse.ParseErrorKind
import com.bacosta.d.box.parse.ParseException
import com.bacosta.d.box.parse.ParseHttp
import com.bacosta.d.box.parse.ShareFile
import java.util.concurrent.ThreadLocalRandom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** 光鸭云盘常量（与 YunX 的 GuangYaConstants 一致）。 */
object GuangYaConstants {

    const val API_BASE = "https://api.guangyapan.com"
    const val WEB_SITE = "https://www.guangyapan.com"

    /** 下载直链必须携带的 Referer。 */
    const val DOWNLOAD_REFERER = "$WEB_SITE/"

    const val WEB_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/131.0.0.0 Safari/537.36"

    const val SHARE_SUMMARY = "$API_BASE/userres/v1/get_share_summary"
    const val SHARE_ACCESS_TOKEN = "$API_BASE/userres/v1/get_share_access_token"
    const val SHARE_FILES = "$API_BASE/userres/v1/get_share_page_files_list"
    const val SHARE_DOWNLOAD = "$API_BASE/userres/v1/get_share_download_url"

    /** 分享页大小。 */
    const val PAGE_SIZE = 100

    /** 分享根目录 id（空串）。 */
    const val ROOT_PARENT_ID = ""

    /** 生成 32 位十六进制设备 id。 */
    fun newDeviceId(): String {
        val rnd = ThreadLocalRandom.current()
        return buildString(32) {
            repeat(32) { append("0123456789abcdef"[rnd.nextInt(16)]) }
        }
    }

    /** 生成 traceparent（每次请求重新生成）。 */
    fun newTraceparent(): String {
        val rnd = ThreadLocalRandom.current()
        fun hex(n: Int) = buildString(n) { repeat(n) { append("0123456789abcdef"[rnd.nextInt(16)]) } }
        return "00-${hex(32)}-${hex(16)}-01"
    }
}

/**
 * 光鸭云盘分享解析。
 *
 * 链路（匿名）：
 * ```
 * POST get_share_summary          {shareId}                → 标题
 * POST get_share_access_token     {shareId, code}          → 分享访问令牌
 * POST get_share_page_files_list  {parentId, accessToken,…} → 文件列表（游标翻页）
 * POST get_share_download_url     {fileId, accessToken}    → 直链
 * ```
 *
 * ★ 分享访问令牌**会过期**，所以每次列目录/取链都要重新用提取码换一次
 *   （网页端就是这么做的）。
 * ★ 业务码 207 表示「需登录并转存」，受限分享取不到链。
 */
class GuangYaCloud {

    private val jsonMediaType = "application/json".toMediaType()

    /** 匿名设备标识：业务 API 的 `did` 头要带。 */
    private val deviceId: String = GuangYaConstants.newDeviceId()

    /** 分享摘要标题。 */
    suspend fun getShareSummary(shareId: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val json = postBusiness(
                GuangYaConstants.SHARE_SUMMARY,
                JSONObject().put("shareId", shareId).toString(),
            )
            checkBusiness(json, "取分享信息失败")
            val data = dataOf(json) ?: json
            firstNonBlank(data.optString("title"), data.optString("shareName")).ifBlank { null }
        }.getOrNull()
    }

    /** 用提取码换取分享访问令牌。业务码 209 = 提取码错误。 */
    suspend fun getShareAccessToken(shareId: String, code: String): String =
        withContext(Dispatchers.IO) {
            val json = postBusiness(
                GuangYaConstants.SHARE_ACCESS_TOKEN,
                JSONObject()
                    .put("shareId", shareId)
                    .put("code", code.ifBlank { "" })
                    .toString(),
            )
            checkBusiness(json, "取分享令牌失败")
            val data = dataOf(json)
                ?: throw ParseException(ParseErrorKind.UNSUPPORTED, "分享链接无效")
            firstNonBlank(data.optString("accessToken"), data.optString("access_token"))
                .ifBlank { throw ParseException(ParseErrorKind.UNSUPPORTED, "分享链接无效") }
        }

    /**
     * 分享列目录：返回 (文件列表, 下一页游标 or null=无更多)。
     *
     * ★ 翻页判定必须三级回落（网页端 `more` 的计算口径）：
     *   ① 有 `hasMore` 就听它的；② 没有 `hasMore` 但有 `total`，用「下一页游标的数值偏移 < total」
     *   （total 含被过滤条目，拿可见条数去比会永远翻不完或提前停）；
     *   ③ 两者都没有，才退回「本页满 100 条且给了游标」。
     */
    suspend fun listShareFiles(
        accessToken: String,
        parentId: String,
        cursor: String?,
    ): Pair<List<ShareFile>, String?> = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("parentId", parentId)
            .put("pageSize", GuangYaConstants.PAGE_SIZE)
            .put("orderBy", 0)
            .put("sortType", 0)
            .put("accessToken", accessToken)
        // 游标在网页端是数值偏移，原样回传数字；只有非数字游标才按字符串发
        if (!cursor.isNullOrBlank()) {
            body.put("cursor", cursor.toLongOrNull() ?: cursor)
        }
        val json = postBusiness(GuangYaConstants.SHARE_FILES, body.toString())
        checkBusiness(json, "取文件列表失败")
        val data = dataOf(json) ?: return@withContext Pair(emptyList(), null)
        val list = parseFileList(listArray(data))
        val next = data.optString("cursor").takeIf { it.isNotBlank() }
        val hasMore = when {
            data.has("hasMore") -> data.optBoolean("hasMore")
            data.has("total") -> {
                val total = data.optLong("total", 0L)
                val offset = next?.toLongOrNull() ?: list.size.toLong()
                total > 0 && offset < total
            }
            else -> list.size >= GuangYaConstants.PAGE_SIZE && next != null
        }
        Pair(list, if (hasMore) next else null)
    }

    /** 分享取下载地址。业务码 207 表示需登录并转存。 */
    suspend fun getShareDownloadUrl(file: ShareFile, accessToken: String): DownloadLink =
        withContext(Dispatchers.IO) {
            val json = postBusiness(
                GuangYaConstants.SHARE_DOWNLOAD,
                JSONObject()
                    .put("fileId", file.fid)
                    .put("accessToken", accessToken)
                    .toString(),
            )
            if (json.optString("code") == "207") {
                throw ParseException(
                    ParseErrorKind.UNSUPPORTED,
                    "这个分享受限，需要登录并转存后才能下载",
                )
            }
            checkBusiness(json, "取下载地址失败")
            val data = dataOf(json)
                ?: throw ParseException(ParseErrorKind.UNKNOWN, "没有拿到下载地址")
            val url = firstNonBlank(
                data.optString("signedURL"),
                data.optString("signedUrl"),
                data.optString("downloadUrl"),
                data.optString("download_url"),
                data.optString("url"),
                data.optString("cdnUrl"),
            )
            if (url.isBlank()) {
                throw ParseException(ParseErrorKind.UNKNOWN, "没有拿到下载地址")
            }
            val size = data.optString("size").toLongOrNull() ?: file.fsize
            DownloadLink(
                fid = file.fid,
                filename = file.fname,
                downloadUrl = url,
                size = size,
                referer = GuangYaConstants.DOWNLOAD_REFERER,
            )
        }

    // ---------- 内部 ----------

    private fun postBusiness(url: String, body: String): JSONObject {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json, text/plain, */*")
            .header("Content-Type", "application/json")
            .header("User-Agent", GuangYaConstants.WEB_UA)
            .header("Origin", GuangYaConstants.WEB_SITE)
            .header("Referer", GuangYaConstants.DOWNLOAD_REFERER)
            .header("dt", "4")
            .header("traceparent", GuangYaConstants.newTraceparent())
            .header("did", deviceId)
            .post(body.toRequestBody(jsonMediaType))
            .build()
        val response = ParseHttp.client.newCall(request).execute()
        val text = response.use { it.body?.string().orEmpty() }
        if (text.isBlank()) {
            throw ParseException(
                ParseErrorKind.UNKNOWN,
                "光鸭云盘响应为空（HTTP ${response.code}）",
            )
        }
        return runCatching { JSONObject(text) }.getOrElse {
            throw ParseException(ParseErrorKind.UNKNOWN, "光鸭云盘响应不是 JSON", it)
        }
    }

    /** 列出阵列字段：光鸭不同接口/版本用 list / items / files / records / content 等多种命名。 */
    private fun listArray(data: JSONObject): JSONArray? =
        data.optJSONArray("list")
            ?: data.optJSONArray("items")
            ?: data.optJSONArray("files")
            ?: data.optJSONArray("records")
            ?: data.optJSONArray("content")

    private fun parseFileList(arr: JSONArray?): List<ShareFile> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                add(parseFile(item))
            }
        }
    }

    private fun parseFile(item: JSONObject): ShareFile {
        val fid = firstNonBlank(
            item.optString("fileId"),
            item.optString("file_id"),
            item.optString("id"),
            item.optString("resId"),
            item.optString("resourceId"),
        )
        val name = firstNonBlank(
            item.optString("fileName"),
            item.optString("name"),
            item.optString("filename"),
            item.optString("dirName"),
            item.optString("title"),
        )
        val size = firstNonBlank(
            item.optString("fileSize"),
            item.optString("size"),
            item.optString("file_size"),
        ).toLongOrNull() ?: 0L
        val resType = item.optString("resType")
        val dirType = item.optString("dirType")
        val isDir = when (resType) {
            "2" -> true
            "1" -> false
            else -> {
                item.optBoolean("isDir") || item.optBoolean("isdir") || item.optBoolean("dir") ||
                    item.optBoolean("isFolder") || item.optBoolean("folder") ||
                    item.optString("dirName").isNotBlank() ||
                    item.optString("type").lowercase() in setOf("folder", "dir", "directory", "0") ||
                    item.optString("fileType").lowercase() in setOf("folder", "dir", "directory", "0") ||
                    (!name.contains('.') && dirType == "1")
            }
        }
        val parent = firstNonBlank(
            item.optString("parentId"),
            item.optString("parentFileId"),
            item.optString("parent_id"),
        )
        return ShareFile(
            fid = fid,
            fname = name,
            fsize = size,
            isdir = isDir,
            pdirFid = parent,
            fidToken = "",
        )
    }

    private fun checkBusiness(json: JSONObject, fallback: String) {
        if (isSuccess(json)) return
        val code = json.optString("code")
        val serverMsg = firstNonBlank(
            json.optString("msg"),
            json.optString("message"),
            json.optString("error_description"),
        )
        val mapped = when (code) {
            "209" -> "提取码不正确"
            "200", "201", "202" -> "分享已失效"
            "205", "206", "207", "504" -> "这个分享受限，需要登录并转存后才能下载"
            "157" -> "空间不足"
            else -> null
        }
        throw ParseException(
            ParseErrorKind.UNKNOWN,
            mapped ?: serverMsg.ifBlank { "$fallback（code=$code）" },
        )
    }

    private fun isSuccess(json: JSONObject): Boolean {
        if (!json.optBoolean("success", true)) return false
        if (json.optString("error").isNotBlank()) return false
        val code = json.optString("code")
        return code.isBlank() || code == "0"
    }

    /** 业务响应通常裹在 `data` 里，但少数接口把字段直接放在顶层，故回退顶层。 */
    private fun dataOf(json: JSONObject): JSONObject? =
        json.optJSONObject("data") ?: json.takeIf { it.length() > 0 }

    private fun firstNonBlank(vararg values: String): String =
        values.firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()
}
