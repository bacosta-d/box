/*
 * box 解析层 —— 百度网盘分享解析。
 *
 * 移植自 YunX（云析）https://github.com/CYQawa/YunX
 * Copyright (C) 2026 CYQawa
 *
 * 本程序是自由软件：你可以按 GNU Affero 通用公共许可证第 3 版重新分发和/或修改它。
 *
 * 与 YunX 的 data/network/BaiduApi.kt + BaiduConstants.kt 同源。
 *
 * ★ 百度**没有**「分享直链」接口：必须先转存到自己的网盘，再按转存后的路径取
 *   `locatedownload` 的 appall 高速链，取完立刻把临时转存删掉（直链自带签名，
 *   删了仍有效，所以网盘不留残留）。
 *
 * ⚠️ 风险提示：转存与取链都会带账号 Cookie，百度对频繁调用有风控。
 *   YunX 自己的 README 也标注「不建议使用百度网盘，可能导致账号被风控」。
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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/** 百度网盘常量（与 YunX 的 BaiduConstants 一致）。 */
object BaiduConstants {

    const val LOGIN_URL = "https://pan.baidu.com/"

    /** 读 WebView 登录态用的 Cookie 域。 */
    const val COOKIE_URL = "https://pan.baidu.com"

    const val UA_WEB =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/124.0.0.0 Safari/537.36"

    /** 百度客户端 UA（locatedownload 等老接口使用）。 */
    const val UA_NETDISK =
        "netdisk;12.24.6;piano;android-android;16;JSbridge4.4.0;jointBridge;1.1.0"

    const val APP_ID = "250528"

    /** 临时转存目录名。 */
    const val TEMP_DIR_NAME = "box临时转存"
}

/** 百度分享的一页数据。 */
data class BaiduShareList(
    val title: String,
    val shareId: String,
    val uk: String,
    val files: List<ShareFile>,
)

/** 百度转存结果：转存后的新 fs_id 与新路径。 */
data class BaiduTransferResult(val fsId: String, val path: String)

/**
 * 百度网盘分享解析。
 *
 * 链路：
 * ```
 * POST share/verify（带提取码）      → sekey（randsk）
 * GET  rest/2.0/xpan/share?method=list → 列表 + share_id/uk
 * POST share/transfer                 → 转存到临时目录
 * POST d.pcs.baidu.com locatedownload  → appall 高速直链
 * ```
 */
class BaiduCloud {

    private val formMediaType = "application/x-www-form-urlencoded".toMediaType()

    /** bdstoken 缓存（登录态内长期有效）。 */
    @Volatile
    private var cachedBdstoken: String? = null

    /** 校验提取码，返回 sekey（randsk）。 */
    suspend fun verifyShare(surl: String, pwd: String, cookie: String): String =
        withContext(Dispatchers.IO) {
            val body = "pwd=${urlEncode(pwd)}&vcode_str=&vcode="
            val request = Request.Builder()
                .url("https://pan.baidu.com/share/verify?surl=$surl")
                .header("Cookie", cookie)
                .header("User-Agent", BaiduConstants.UA_WEB)
                .header("Referer", "https://pan.baidu.com/s/$surl")
                .header("Content-Type", "application/x-www-form-urlencoded")
                .post(body.toRequestBody(formMediaType))
                .build()
            val json = executeJson(request)
            checkErrno(json, "验证提取码失败")
            json.optString("randsk").takeIf { it.isNotBlank() }
                ?: throw ParseException(ParseErrorKind.UNKNOWN, "没有拿到分享密钥")
        }

    /**
     * 列出分享文件。
     *
     * - 顶层 `root=1`，子目录 `root=0`（root=1 下百度忽略 dir → 子文件夹进不去）；
     * - 子目录必须携带 `BDCLND` cookie（= verify 返回的 randsk），否则 errno=2；
     * - sekey 为空（公共分享）时省略 `&sekey=` 参数。
     */
    suspend fun listShare(
        surl: String,
        sekey: String,
        dir: String,
        cookie: String,
        page: Int = 1,
    ): BaiduShareList = withContext(Dispatchers.IO) {
        val isRoot = dir.isBlank() || dir == "/"
        val root = if (isRoot) "1" else "0"
        val sekeyPart = if (sekey.isNotBlank()) "&sekey=$sekey" else ""
        val url = "https://pan.baidu.com/rest/2.0/xpan/share?method=list" +
            "&shorturl=$surl&page=$page&num=100&root=$root&dir=" +
            URLEncoder.encode(if (dir.isBlank()) "/" else dir, "UTF-8") +
            sekeyPart
        // 子目录(root=0)必须携带 BDCLND（= verify 的 randsk），否则 errno=2；顶层(root=1)无需
        val authCookie = if (sekey.isNotBlank() && !cookie.contains("BDCLND=")) {
            "$cookie; BDCLND=$sekey"
        } else {
            cookie
        }
        val request = Request.Builder()
            .url(url)
            .header("Cookie", authCookie)
            .header("User-Agent", BaiduConstants.UA_WEB)
            .header("Referer", "https://pan.baidu.com/s/$surl")
            .get()
            .build()
        val json = executeJson(request)
        val errno = json.optInt("errno")
        if (errno != 0) {
            // 无 sekey 却失败 → 多数情况是加密分享或未登录
            if (sekey.isBlank()) {
                throw ParseException(
                    ParseErrorKind.UNSUPPORTED,
                    if (errno == -6) "分享需要登录或提取码（errno=$errno）" else "分享需要提取码（errno=$errno）",
                )
            }
            checkErrno(json, "取分享列表失败")
        }
        val array = json.optJSONArray("list") ?: org.json.JSONArray()
        val files = buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val isdir = item.optString("isdir") == "1"
                val path = item.optString("path")
                add(
                    ShareFile(
                        // 目录用 path 作 fid（导航传参），文件用 fs_id（转存传参）
                        fid = if (isdir) path else item.optString("fs_id"),
                        fname = item.optString("server_filename"),
                        fsize = item.optLong("size"),
                        isdir = isdir,
                        pdirFid = path,
                        fidToken = "",
                        modifyTime = item.optString("server_mtime"),
                    ),
                )
            }
        }
        BaiduShareList(
            title = json.optString("title"),
            shareId = json.optString("share_id"),
            uk = json.optString("uk"),
            files = files,
        )
    }

    /** 取直链：转存临时目录 → locatedownload 拿 appall 高速链 → 立刻删掉临时转存。 */
    suspend fun getShareDownloadLink(
        shareId: String,
        uk: String,
        sekey: String,
        file: ShareFile,
        cookie: String,
    ): DownloadLink = withContext(Dispatchers.IO) {
        val dirPath = ensureTempDir(cookie)
        val transferred = transfer(shareId, uk, sekey, file.fid, dirPath, cookie)
        // appall 直链自带 sign/expires，删除转存后仍有效
        val dlink = locateDownload(transferred.path, cookie)
        deleteFile(transferred.path, cookie)
        DownloadLink(
            fid = transferred.fsId,
            filename = file.fname,
            downloadUrl = dlink,
            size = file.fsize,
            // 百度 CDN 分片下载要登录 Cookie + 网盘客户端 UA（浏览器 UA 会降级）。对齐 YunX buildDownloadHeaders。
            guestCookie = cookie,
            userAgent = BaiduConstants.UA_NETDISK,
        )
    }

    /** 校验登录态并取昵称。 */
    suspend fun fetchNickname(cookie: String): String? = withContext(Dispatchers.IO) {
        val result = templateVariable(cookie, """["username"]""") ?: return@withContext null
        result.optString("username").takeIf { it.isNotBlank() }
    }

    // ---------- 内部 ----------

    /** 获取 bdstoken（带缓存）。 */
    private suspend fun getBdstoken(cookie: String): String? {
        cachedBdstoken?.takeIf { it.isNotBlank() }?.let { return it }
        val result = templateVariable(cookie, """["bdstoken"]""") ?: return null
        val token = result.optString("bdstoken").takeIf { it.isNotBlank() } ?: return null
        cachedBdstoken = token
        return token
    }

    private suspend fun templateVariable(cookie: String, fields: String): JSONObject? =
        withContext(Dispatchers.IO) {
            val url = "https://pan.baidu.com/api/gettemplatevariable" +
                "?clienttype=0&app_id=${BaiduConstants.APP_ID}&web=1&fields=" +
                URLEncoder.encode(fields, "UTF-8")
            val request = Request.Builder()
                .url(url)
                .header("Cookie", cookie)
                .header("User-Agent", BaiduConstants.UA_WEB)
                .get()
                .build()
            runCatching {
                ParseHttp.client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val json = JSONObject(response.body?.string() ?: "{}")
                    if (json.optInt("errno") != 0) return@use null
                    json.optJSONObject("result")
                }
            }.getOrNull()
        }

    /** 确保临时目录存在；创建失败回退根目录（鲁棒性）。 */
    private suspend fun ensureTempDir(cookie: String): String {
        val dir = "/${BaiduConstants.TEMP_DIR_NAME}"
        val exists = runCatching { listDir("/", cookie).any { it == dir } }.getOrDefault(false)
        if (exists) return dir
        val ok = createDir(dir, cookie)
        return if (ok) dir else "/"
    }

    /** 个人网盘根目录下的文件名列表（判断目录是否存在）。 */
    private suspend fun listDir(dir: String, cookie: String): List<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val bdstoken = getBdstoken(cookie) ?: return@runCatching emptyList()
                val url = "https://pan.baidu.com/api/list?dir=" +
                    URLEncoder.encode(dir, "UTF-8") +
                    "&order=name&desc=0&clienttype=0&app_id=${BaiduConstants.APP_ID}" +
                    "&web=1&page=1&num=100&bdstoken=$bdstoken"
                val request = Request.Builder()
                    .url(url)
                    .header("Cookie", cookie)
                    .header("User-Agent", BaiduConstants.UA_NETDISK)
                    .get()
                    .build()
                val json = executeJson(request)
                if (json.optInt("errno") != 0) return@runCatching emptyList()
                val list = json.optJSONArray("list") ?: return@runCatching emptyList()
                buildList {
                    for (i in 0 until list.length()) {
                        list.optJSONObject(i)?.optString("path")?.let { add(it) }
                    }
                }
            }.getOrDefault(emptyList())
        }

    /** 创建目录（个人网盘根目录下）。 */
    private suspend fun createDir(path: String, cookie: String): Boolean =
        withContext(Dispatchers.IO) {
            val bdstoken = getBdstoken(cookie) ?: return@withContext false
            val body = "path=${urlEncode(path)}&isdir=1&size&block_list=%5B%5D&method=post&dataType=json"
            val request = Request.Builder()
                .url(
                    "https://pan.baidu.com/api/create?a=commit&channel=chunlei&web=1" +
                        "&app_id=${BaiduConstants.APP_ID}&clienttype=0&bdstoken=$bdstoken",
                )
                .header("Cookie", cookie)
                .header("User-Agent", BaiduConstants.UA_NETDISK)
                .header("Referer", "https://yun.baidu.com/disk/main")
                .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                .post(body.toRequestBody(formMediaType))
                .build()
            runCatching {
                val json = executeJson(request)
                json.optInt("errno") == 0
            }.getOrDefault(false)
        }

    /** 转存分享文件到指定目录。 */
    private suspend fun transfer(
        shareId: String,
        uk: String,
        sekey: String,
        fsId: String,
        toDir: String,
        cookie: String,
    ): BaiduTransferResult = withContext(Dispatchers.IO) {
        val bdstoken = getBdstoken(cookie)
            ?: throw ParseException(ParseErrorKind.UNKNOWN, "取 bdstoken 失败，请重新登录")
        val url = "https://pan.baidu.com/share/transfer?shareid=$shareId&from=$uk" +
            "&channel=chunlei&sekey=$sekey&ondup=newcopy&web=1&app_id=${BaiduConstants.APP_ID}" +
            "&bdstoken=$bdstoken&clienttype=0"
        val body = "fsidlist=%5B%22$fsId%22%5D&path=${urlEncode(toDir)}"
        // verify 响应会 Set-Cookie: BDCLND=<randsk>，transfer 必须携带，缺失会 errno=2
        val authCookie = if (cookie.contains("BDCLND=")) cookie else "$cookie; BDCLND=$sekey"
        val request = Request.Builder()
            .url(url)
            .header("Cookie", authCookie)
            .header("User-Agent", BaiduConstants.UA_WEB)
            .header("Origin", "https://pan.baidu.com")
            .header("Referer", "https://pan.baidu.com/s/")
            .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            .post(body.toRequestBody(formMediaType))
            .build()
        val json = executeJson(request)
        checkErrno(json, "转存失败")
        val extra = json.optJSONObject("extra")
        val list = extra?.optJSONArray("list")
        val first = list?.optJSONObject(0)
        val fsIdNew = first?.optString("to_fs_id")?.takeIf { it.isNotBlank() }
            ?: throw ParseException(ParseErrorKind.UNKNOWN, "转存没有返回文件")
        val pathNew = first?.optString("to")?.takeIf { it.isNotBlank() } ?: "$toDir/"
        BaiduTransferResult(fsId = fsIdNew, path = pathNew)
    }

    /**
     * 获取高速下载直链（`locatedownload` 接口）。
     *
     * 响应 `urls[]` 按 rank 返回多个候选 CDN 直链（自带 sign/expires）：
     * - rank1 常为 `d2-ant.baidu.com`（encrypt=1 加密通道，内容需 AES-CTR 解密）→ 排除；
     * - rank2+ 为 `appallNN.baidupcs.com`（encrypt=0 明文通道，可直接 Range 下载）。
     */
    private suspend fun locateDownload(path: String, cookie: String): String =
        withContext(Dispatchers.IO) {
            val time = System.currentTimeMillis() / 1000
            val url = "https://d.pcs.baidu.com/rest/2.0/pcs/file" +
                "?method=locatedownload" +
                "&app_id=${BaiduConstants.APP_ID}" +
                "&clienttype=17&ver=4.0" +
                "&ant=1&check_blue=1&es=1&esl=1&apn_id=1_-1" +
                "&freeisp=0&queryfree=0&use=1&dtype=1&eck=1&ehps=1" +
                "&err_ver=1.0&network_type=WIFI&channel=0" +
                "&path=${urlEncode(path)}" +
                "&time=$time" +
                "&rand=5ed606e9da222cde0474cdf70eda884b" +
                "&devuid=0F1E9FC2E084472DA5A61C4CF4C759AF" +
                "&cuid=0F1E9FC2E084472DA5A61C4CF4C759AF" +
                "&deviceid=348642637967375013" +
                "&psign=860a071f77c860e8cea06e4e54c518f3" +
                "&version=2.2.111.34&version_app=12.24.6&vip=0"
            val request = Request.Builder()
                .url(url)
                .header("Cookie", cookie)
                .header("User-Agent", BaiduConstants.UA_NETDISK)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .post("0".toRequestBody(formMediaType))
                .build()
            val json = executeJson(request)
            checkErrno(json, "取高速直链失败")
            val urls = json.optJSONArray("urls")
            val candidates = (0 until (urls?.length() ?: 0))
                .mapNotNull { urls?.optJSONObject(it) }
                .filter { it.optString("url").isNotBlank() }
            candidates
                .filter { it.optInt("encrypt", 1) == 0 }
                .sortedBy { !it.optString("url").startsWith("https") }
                .firstOrNull()?.optString("url")
                ?: candidates.firstOrNull { it.optString("url").startsWith("https") }?.optString("url")
                ?: candidates.firstOrNull()?.optString("url")
                ?: throw ParseException(ParseErrorKind.UNKNOWN, "没有拿到下载直链")
        }

    /** 删除个人网盘文件（转存后清理），按完整路径删除。 */
    private suspend fun deleteFile(path: String, cookie: String): Boolean =
        withContext(Dispatchers.IO) {
            val bdstoken = getBdstoken(cookie) ?: return@withContext false
            val body = "filelist=${URLEncoder.encode("""["$path"]""", "UTF-8")}"
            val request = Request.Builder()
                .url(
                    "https://pan.baidu.com/api/filemanager?opera=delete&async=2&onnest=fail" +
                        "&bdstoken=$bdstoken&clienttype=0&app_id=${BaiduConstants.APP_ID}&web=1",
                )
                .header("Cookie", cookie)
                .header("User-Agent", BaiduConstants.UA_NETDISK)
                .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                .post(body.toRequestBody(formMediaType))
                .build()
            runCatching {
                val json = executeJson(request)
                json.optInt("errno") == 0
            }.getOrDefault(false)
        }

    private fun executeJson(request: Request): JSONObject {
        val response = ParseHttp.client.newCall(request).execute()
        val status = response.code
        val body = response.use { it.body?.string().orEmpty() }
        return runCatching { JSONObject(body) }.getOrElse {
            throw ParseException(
                ParseErrorKind.UNKNOWN,
                "响应解析失败（HTTP $status）",
                it,
            )
        }
    }

    private fun checkErrno(json: JSONObject, fallback: String) {
        val errno = json.optInt("errno")
        if (errno != 0) {
            // 常见：errno=-12 提取码错误 / 403 分享已失效 / 31066 文件不存在
            val msg = json.optString("err_msg").ifBlank { json.optString("show_msg") }.ifBlank { fallback }
            throw ParseException(ParseErrorKind.UNKNOWN, "$msg（errno=$errno）")
        }
    }

    private fun urlEncode(s: String): String = URLEncoder.encode(s, "UTF-8")
}
