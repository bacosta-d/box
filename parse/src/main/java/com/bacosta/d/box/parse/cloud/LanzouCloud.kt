/*
 * box 解析层 —— 蓝奏云分享解析（完全匿名）。
 *
 * 移植自 YunX（云析）https://github.com/CYQawa/YunX
 * Copyright (C) 2026 CYQawa
 *
 * 本程序是自由软件：你可以按 GNU Affero 通用公共许可证第 3 版重新分发和/或修改它。
 *
 * 与 YunX 的 data/network/LanzouApi.kt + LanzouConstants.kt 同源。
 * 只保留匿名分享链路（resolveShare / listShareFolder / getShareDownloadLink），
 * 去掉了个人盘、上传、账号登录。
 */
package com.bacosta.d.box.parse.cloud

import com.bacosta.d.box.parse.DownloadLink
import com.bacosta.d.box.parse.ParseErrorKind
import com.bacosta.d.box.parse.ParseException
import com.bacosta.d.box.parse.ParseHttp
import com.bacosta.d.box.parse.ShareFile
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.Request
import org.json.JSONObject
import com.bacosta.d.box.core.BoxAgents

/** 蓝奏云常量（与 YunX 的 LanzouConstants 一致）。 */
object LanzouConstants {

    const val WEB_UA =
        BoxAgents.CHROME_DESKTOP

    /** 分页上限。 */
    const val MAX_FOLDER_PAGES = 500

    /** 下载节点注入的 Cookie。 */
    const val DOWN_IP_COOKIE = "down_ip=1"

    /**
     * 域名族：lanzou*、lan[zs]o[ux]、lanzn，后缀 com/net/org/cn。
     * ★ lanzn 是新起的域名族，漏了它会把新链接判成非蓝奏。
     */
    private val HOST_REGEX =
        Regex(
            """^(?:[a-z0-9-]+\.)*(?:lanzou[a-z]?|lan[zs]o[ux]|lanzn)\.(?:com|net|org|cn)$""",
            RegexOption.IGNORE_CASE,
        )

    /** 明文 http 前缀（分享链接有时给 http）。 */
    private val HTTP_PREFIX = Regex("^http://", RegexOption.IGNORE_CASE)

    fun isLanzouHost(host: String): Boolean = HOST_REGEX.matches(host)

    /** 把分享链接规范为 https、去掉 fragment。 */
    fun normalizeShareUrl(url: String): String {
        var u = url.trim()
        u = u.replaceFirst(HTTP_PREFIX, "https://")
        u = u.substringBefore('#')
        return u.trimEnd('/')
    }
}

/** 一次分享页解析出来的信息。 */
data class LanzouSharePage(
    val shareUrl: String,
    val baseUrl: String,
    val title: String,
    val isFolder: Boolean,
    val needsPwd: Boolean,
    val iframeUrl: String?,
    val fileId: String?,
    val folderParams: LanzouFolderParams?,
    val html: String,
    val singleFile: ShareFile?,
)

/** 文件夹分享的四个 JS 变量。 */
data class LanzouFolderParams(val lx: String, val fid: String, val t: String, val k: String)

/**
 * 蓝奏云分享解析。
 *
 * 链路：
 * ```
 * GET  <分享页>                      → 标题 / 是否要提取码 / iframe / fileId / lx,fid,t,k
 * POST <base>/filemoreajax.php       → 文件夹分页列表
 * POST <ajaxm|ajaxfile>.php?file=N   → {dom, url} → 直链
 * GET  <dom>/file/<url>              → 跟随重定向拿到最终直链
 * ```
 */
/**
 * 蓝奏云页面解析用的正则。
 *
 * 页面结构解析要跑十几个正则，字面量写在调用处每次都要重新编译；
 * 收成常量后只编译一次。
 */
private object LanzouPatterns {
    val IFRAME_SRC = Regex("""<iframe[^>]+src=["']([^"']+)["']""")
    val AJAX_FILE = Regex("""(?:ajaxm|ajaxfile)\.php\?file=(\d+)""")
    val FILE_INPUT = Regex("""name=["']file["']\s+value=["'](\d+)["']""")
    val FILE_PARAM = Regex("""file=(\d+)""")
    val FILE_JSON = Regex("""['"]?file['"]?\s*:\s*['"]([^'"]+)['"]""")
    val FILE_INPUT_2 = Regex("""name=["']file['"][^>]*value=["']([^"']+)["']""")
    val SIGN_JSON = Regex("""['"]?sign['"]?\s*:\s*['"]([^'"]+)['"]""")
    val TITLE = Regex("""<title>([^<]*)</title>""")
    val SIZE_CLASS = Regex("""class=["']n["']>([^<]+)<""")
    val VAR_FILENAME = Regex("""var\s+filename\s*=\s*['"]([^'"]+)['"]""")
    val ARG1 = Regex("""\barg1\s*=\s*'([0-9A-Fa-f]{40})'""")
    val AJAX_URL_IN_SCRIPT = Regex("""['"]?url['"]?\s*:\s*['"]((?:\./)?[^'"]*ajax(?:m|file)\.php\?file=\d+[^'"]*)['"]""")
    val ABSOLUTE_AJAX_URL = Regex("""https?://[^'"\s]+/(?:ajaxm|ajaxfile)\.php\?file=\d+""")
    val DATA_OBJECT = Regex("""\bdata\s*:\s*\{([^{}]*)\}""", RegexOption.DOT_MATCHES_ALL)
    val JS_PROPERTY = Regex("""(?:['"]([A-Za-z_][\w]*)['"]|([A-Za-z_][\w]*))\s*:\s*('(?:\\.|[^'\\])*'|"(?:\\.|[^"\\])*"|[A-Za-z_][\w]*|\d+)""")
    val SIZE_TEXT = Regex("""([\d.]+)\s*([KMGT]?)""", RegexOption.IGNORE_CASE)

    /** 页面里标注的文件大小。 */
    val DISPLAY_SIZE = Regex(
        """(?:文件大小|大小)\s*[:：]\s*([\d.]+)\s*([KMGT]?)(?:i?B)?""",
        RegexOption.IGNORE_CASE,
    )

    /** `data : { … }` 对象（允许嵌套一层）。 */
    val NESTED_DATA_OBJECT = Regex(
        """data\s*:\s*\{([^{}]*(?:\{[^{}]*\}[^{}]*)*)\}""",
        RegexOption.DOT_MATCHES_ALL,
    )

    /** 按 input 名缓存编译好的正则。 */
    val inputValuePatterns = java.util.concurrent.ConcurrentHashMap<String, List<Regex>>()

    /** 按变量名缓存编译好的正则。 */
    val jsVarPatterns = java.util.concurrent.ConcurrentHashMap<String, Regex>()
}

class LanzouCloud {

    /** 每个 host 的 Cookie（放 acw_sc__v2 人机校验值与 down_ip）。 */
    private val cookies = mutableMapOf<String, MutableMap<String, String>>()

    /** 分享页解析。 */
    suspend fun resolveShare(shareUrl: String, pwd: String?): LanzouSharePage =
        withContext(Dispatchers.IO) {
            val normalized = LanzouConstants.normalizeShareUrl(shareUrl)
            val html = fetchPageFollowingLanzou(normalized)
            val uri = URI(normalized)
            val origin = "${uri.scheme}://${uri.host}"
            val title = extractTitle(html)
            val needsPwd = html.contains("请输入密码") || html.contains("id=\"pwbox\"") ||
                html.contains("input_password") || html.contains("密码不正确") ||
                // 新版模板用 `function down_p(` 标记「这个分享要提取码」
                html.contains("function down_p(")
            val isFolder = html.contains("filemoreajax") || html.contains("class=\"filemore\"") ||
                html.contains("file_more")
            val iframeUrl = LanzouPatterns.IFRAME_SRC.find(html)?.groupValues?.get(1)
                ?.let { absolutize(origin, it) }
            val fileId = LanzouPatterns.AJAX_FILE.find(html)?.groupValues?.get(1)
                ?: LanzouPatterns.FILE_INPUT.find(html)?.groupValues?.get(1)
                ?: LanzouPatterns.FILE_PARAM.find(html)?.groupValues?.get(1)
            val folderParams = if (isFolder) {
                val lx = jsVar(html, "lx")
                val fid = jsVar(html, "fid") ?: uri.path.substringAfterLast('/')
                val t = jsVar(html, "t")
                val k = jsVar(html, "k")
                if (lx != null && t != null && k != null) LanzouFolderParams(lx, fid, t, k) else null
            } else {
                null
            }
            val shareId = uri.path.trim('/').substringAfterLast('/').ifBlank { uri.path.trim('/') }
            val displaySize = LanzouPatterns.DISPLAY_SIZE.find(html)
                ?.let { parseDisplaySize("${it.groupValues[1]} ${it.groupValues[2]}") } ?: 0L
            val singleFile = if (!isFolder) {
                ShareFile(
                    fid = shareId,
                    fname = title,
                    fsize = displaySize,
                    isdir = false,
                    pdirFid = "",
                    fidToken = "",
                )
            } else {
                null
            }
            LanzouSharePage(
                shareUrl = normalized,
                baseUrl = origin,
                title = title.ifBlank { "蓝奏分享" },
                isFolder = isFolder,
                needsPwd = needsPwd,
                iframeUrl = iframeUrl,
                fileId = fileId,
                folderParams = folderParams,
                html = html,
                singleFile = singleFile,
            )
        }

    /**
     * 文件夹分页列表。
     *
     * ★ 蓝奏对连续分页很敏感：每页前要退避，否则触发 `zt=4`（请求频繁）。
     */
    suspend fun listShareFolder(page: LanzouSharePage, pwd: String?, dirFid: String): List<ShareFile> =
        withContext(Dispatchers.IO) {
            val params = page.folderParams
                ?: throw ParseException(ParseErrorKind.UNKNOWN, "这个分享不是文件夹分享")
            val all = mutableListOf<ShareFile>()
            val seen = mutableSetOf<String>()
            var pg = 1
            var retries = 0
            while (pg <= LanzouConstants.MAX_FOLDER_PAGES) {
                if (pg > 1 || retries > 0) delay(if (retries > 0) 600L * (retries + 1) else 250L)
                var body: JSONObject? = null
                try {
                    body = formPost(
                        url = "${page.baseUrl}/filemoreajax.php",
                        fields = listOf(
                            "lx" to params.lx,
                            "fid" to params.fid,
                            "t" to params.t,
                            "k" to params.k,
                            "pwd" to pwd.orEmpty(),
                            "pg" to pg.toString(),
                        ),
                        referer = page.shareUrl,
                        origin = page.baseUrl,
                    )
                } catch (e: Exception) {
                    retries++
                    if (retries > 2) throw ParseException(ParseErrorKind.BLOCKED, "请求太频繁，请稍后重试")
                }
                val pageBody = body ?: continue
                val zt = pageBody.optInt("zt", 0)
                // zt=4 是「请求太频繁」：不换页、只退避后重试同一页
                if (zt == 4) {
                    retries++
                    if (retries > 2) throw ParseException(ParseErrorKind.BLOCKED, "请求太频繁，请稍后重试")
                    continue
                }
                retries = 0
                if (zt == 2) return@withContext all
                if (zt == 3) throw ParseException(ParseErrorKind.UNKNOWN, "提取码不正确")
                if (zt != 1) throw ParseException(ParseErrorKind.UNKNOWN, "蓝奏云返回异常（zt=$zt）")
                val arr = pageBody.optJSONArray("text")
                if (arr == null || arr.length() == 0) break
                var added = 0
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    // 文件夹成员的 id 可能是 `iXXXX?...`（带签名参数）：裸 id 用于去重，
                    // 完整地址存进 fidToken —— 取下载参数时要用它二次落地成员自己的分享页。
                    val reference = item.optString("id")
                    if (reference.isBlank()) continue
                    val id = reference.substringBefore('?')
                    if (id.isBlank() || !seen.add(id)) continue
                    all.add(
                        ShareFile(
                            fid = id,
                            fname = firstNonBlank(item.optString("name_all"), item.optString("name")),
                            fsize = parseDisplaySize(item.optString("size")),
                            isdir = false,
                            pdirFid = "",
                            fidToken = if (reference.contains('?')) "${page.baseUrl}/$reference" else "",
                        ),
                    )
                    added++
                }
                if (added == 0) throw ParseException(ParseErrorKind.UNKNOWN, "分页重复，未能取到新文件")
                pg++
            }
            all
        }

    /** 取分享文件的下载直链（匿名）。 */
    suspend fun getShareDownloadLink(
        page: LanzouSharePage,
        file: ShareFile,
        pwd: String?,
    ): DownloadLink = withContext(Dispatchers.IO) {
        val origin = page.baseUrl
        // ★ 文件夹分享的成员：落地页里没有该文件的下载参数，必须先用成员自己的地址二次落地
        val memberUrl = file.fidToken.takeIf { it.isNotBlank() }
        var referer = memberUrl ?: page.shareUrl
        var html = if (memberUrl != null) fetchPageFollowingLanzou(memberUrl) else page.html
        val iframeSrc = LanzouPatterns.IFRAME_SRC.find(html)?.groupValues?.get(1)
            ?.let { absolutize(origin, it) }
        if (iframeSrc != null) {
            val iframeUri = runCatching { URI(iframeSrc) }.getOrNull()
            if (iframeUri != null && iframeUri.host.equals(URI(referer).host, ignoreCase = true)) {
                html = fetchPage(iframeSrc, referer)
                referer = iframeSrc
            } else if (iframeUri != null && iframeUri.host != null) {
                throw ParseException(ParseErrorKind.UNKNOWN, "下载页地址无效")
            }
        }
        val fileId = page.fileId
            ?: LanzouPatterns.AJAX_FILE.find(html)?.groupValues?.get(1)
            ?: LanzouPatterns.FILE_PARAM.find(html)?.groupValues?.get(1)
            ?: throw ParseException(ParseErrorKind.UNKNOWN, "未能解析出文件编号")
        // 是否走「带密码」分支要看**页面本身**要不要提取码，不能只看用户填没填
        val passwordRequired = page.needsPwd || html.contains("function down_p(")
        if (passwordRequired && pwd.isNullOrBlank()) {
            throw ParseException(ParseErrorKind.UNSUPPORTED, "这个分享需要提取码")
        }
        val withPwd = passwordRequired && !pwd.isNullOrBlank()
        val ajaxUrl = resolveAjaxUrl(html, origin, fileId, withPwd)
        // 新版把参数放在 data:{action:'downprocess',sign:…} 里，旧版才是 var sign / wp_sign
        val downData = dataObjects(html).lastOrNull {
            it["action"] == "downprocess" && !it["sign"].isNullOrBlank()
        }
        val sign = downData?.get("sign")
            ?: jsVar(html, "wp_sign")
            ?: jsVar(html, "sign")
            ?: inputValue(html, "sign")
            ?: throw ParseException(ParseErrorKind.UNKNOWN, "未能取到下载参数")
        val fields = mutableListOf<Pair<String, String>>()
        fields += "action" to "downprocess"
        fields += "sign" to sign
        if (withPwd) {
            fields += "p" to pwd!!
            fields += "kd" to "1"
        } else {
            // 无密码协议：signs/websignkey 来自 ajaxdata（或 data 对象），websign 原样透传
            val ajaxData = jsVar(html, "ajaxdata") ?: downData?.get("signs") ?: ""
            val key = downData?.get("websignkey")?.takeIf { it.isNotBlank() }
                ?: ajaxData.ifBlank { jsVar(html, "websignkey") ?: inputValue(html, "websignkey") ?: "" }
            if (key.isBlank()) throw ParseException(ParseErrorKind.UNKNOWN, "未能取到下载参数")
            if (ajaxData.isNotBlank()) fields += "signs" to ajaxData
            fields += "websignkey" to key
            fields += "websign" to (downData?.get("websign") ?: jsVar(html, "websign") ?: "")
            fields += "kd" to "1"
            fields += "ves" to "1"
        }
        val ajaxJson = formPost(ajaxUrl, fields, referer, origin)
        validateAjax(ajaxJson)
        val dom = ajaxJson.optString("dom")
        val rel = ajaxJson.optString("url")
        if (dom.isBlank() || rel.isBlank() || rel.startsWith("/") || rel.contains("://")) {
            throw ParseException(ParseErrorKind.UNKNOWN, "蓝奏云返回的下载地址异常")
        }
        val domOrigin = runCatching { URI(dom) }.getOrNull()
            ?: throw ParseException(ParseErrorKind.UNKNOWN, "蓝奏云返回的下载地址异常")
        val jump = "${domOrigin.scheme}://${domOrigin.host}/file/$rel"
        val (finalUrl, size) = probeAndVerify(jump, origin)
        DownloadLink(
            fid = file.fid,
            filename = file.fname.ifBlank { ajaxJson.optString("inf") },
            downloadUrl = finalUrl,
            size = size,
            referer = "$origin/",
            // 蓝奏下载节点要注入 down_ip=1，否则按网页下载被拦（对齐 YunX LANZOU 分支）。
            extraHeaders = mapOf("Cookie" to LanzouConstants.DOWN_IP_COOKIE),
        )
    }

    // ---------- 内部 ----------

    /**
     * 探测下载节点并处理人机校验。
     *
     * 节点可能先返回 acw_sc__v2 人机校验页（算 Cookie 后重放）或「验证并下载」确认页
     * （提交 file/el/sign 二次确认）。
     */
    private fun probeAndVerify(jump: String, shareOrigin: String): Pair<String, Long> {
        var url = jump
        // 下载节点要求注入 down_ip=1 Cookie
        setCookie(hostOf(url), "down_ip", "1")
        val confirmedHosts = mutableSetOf<String>()
        val challenges = mutableSetOf<String>()
        val visited = mutableSetOf<String>()
        repeat(8) {
            val uri = runCatching { URI(url) }.getOrNull()
                ?: throw ParseException(ParseErrorKind.UNKNOWN, "下载地址不可用")
            val host = uri.host ?: throw ParseException(ParseErrorKind.UNKNOWN, "下载地址不可用")
            if (!visited.add(url)) throw ParseException(ParseErrorKind.UNKNOWN, "下载地址跳转循环")
            val response = headRequest(url, shareOrigin)
            when {
                response.code in 300..399 -> {
                    val loc = response.location
                        ?: throw ParseException(ParseErrorKind.UNKNOWN, "下载地址不可用")
                    url = absolutize("${uri.scheme}://${uri.host}", loc)
                    response.close()
                }

                response.code == 200 || response.code == 206 -> {
                    val size = response.size
                    val contentType = response.contentType.orEmpty()
                    val isHtml = contentType.contains("text/html")
                    response.close()
                    if (isHtml) {
                        val body = httpGetText(url, shareOrigin)
                        // 下载节点可能先返回 acw_sc__v2 人机校验页：计算 Cookie 后重放
                        val challenge = lanzouChallengeCookie(body)
                        if (challenge != null) {
                            if (!challenges.add(host)) {
                                throw ParseException(ParseErrorKind.BLOCKED, "需要完成人机验证，请稍后重试")
                            }
                            setCookie(host, "acw_sc__v2", challenge)
                            // 带 Cookie 重放的是同一个 URL：先从「已访问」里摘掉，否则会误判成循环
                            visited.remove(url)
                            return@repeat
                        }
                        if (body.contains("验证并下载")) {
                            if (confirmedHosts.add(host)) {
                                val verified = submitVerify(url, body, shareOrigin)
                                if (verified != null) {
                                    url = verified
                                    return@repeat
                                }
                            }
                            throw ParseException(ParseErrorKind.BLOCKED, "需要完成人机验证，请稍后重试")
                        }
                        throw ParseException(ParseErrorKind.UNKNOWN, "下载节点返回了验证页面")
                    }
                    // HEAD 未给大小或缺少 content-type：回退 GET Range
                    if (size <= 0) {
                        val fallback = rangeProbe(url, shareOrigin)
                        if (fallback.second > 0) return url to fallback.second
                    }
                    return url to size
                }

                response.code == 403 || response.code == 404 || response.code == 410 -> {
                    response.close()
                    throw ParseException(ParseErrorKind.NOT_FOUND, "下载地址已失效")
                }

                response.code == 429 -> {
                    response.close()
                    throw ParseException(ParseErrorKind.BLOCKED, "请求太频繁，请稍后重试")
                }

                else -> {
                    response.close()
                    val fallback = rangeProbe(url, shareOrigin)
                    if (fallback.second > 0) return url to fallback.second
                    throw ParseException(ParseErrorKind.UNKNOWN, "下载地址不可用")
                }
            }
        }
        throw ParseException(ParseErrorKind.UNKNOWN, "下载地址不可用")
    }

    /** 提交「验证并下载」，返回新的直链 URL 或 null。 */
    private fun submitVerify(nodeUrl: String, html: String, shareOrigin: String): String? {
        val uri = runCatching { URI(nodeUrl) }.getOrNull() ?: return null
        val dataMatch = LanzouPatterns.NESTED_DATA_OBJECT.findAll(html)
            .map { it.groupValues[1] }
            .firstOrNull { it.contains("'file'") || it.contains("\"file\"") }
        val file = dataMatch?.let {
            LanzouPatterns.FILE_JSON.find(it)?.groupValues?.get(1)
        }
            ?: LanzouPatterns.FILE_INPUT_2.find(html)?.groupValues?.get(1)
            ?: return null
        val sign = dataMatch?.let {
            LanzouPatterns.SIGN_JSON.find(it)?.groupValues?.get(1)
        }
            ?: jsVar(html, "sign") ?: inputValue(html, "sign")
            ?: return null
        // 节点页面 2 秒后才显示按钮，需等同样时长再提交
        Thread.sleep(2000)
        val ajaxUrl = runCatching { uri.resolve("ajax.php").toString() }
            .getOrDefault("${uri.scheme}://${uri.host}/ajax.php")
        val json = runCatching {
            formPost(
                ajaxUrl,
                listOf("file" to file, "el" to "2", "sign" to sign),
                nodeUrl,
                "${uri.scheme}://${uri.host}",
            )
        }.getOrElse {
            throw ParseException(ParseErrorKind.BLOCKED, "验证服务暂时不可用，请稍后重试")
        }
        val zt = json.optInt("zt", 0)
        val url = json.optString("url")
        if (zt != 1 || url.isBlank()) {
            // zt!=1 时 url 字段承载错误文案（如「验证码错误」）
            throw ParseException(ParseErrorKind.BLOCKED, url.ifBlank { "需要完成人机验证，请稍后重试" })
        }
        if (url == "?SignError") throw ParseException(ParseErrorKind.NOT_FOUND, "验证已过期，请重新解析")
        return url
    }

    private class HeadResult(
        val code: Int,
        val location: String?,
        val size: Long,
        val contentType: String?,
        private val closeAction: () -> Unit,
    ) {
        fun close() = closeAction.invoke()
    }

    private fun headRequest(url: String, shareOrigin: String): HeadResult {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", LanzouConstants.WEB_UA)
            .header("Referer", "$shareOrigin/")
            .apply {
                val c = cookieHeader(hostOf(url))
                if (c.isNotEmpty()) header("Cookie", c)
            }
            .head()
            .build()
        val response = noRedirect.newCall(request).execute()
        val cr = response.header("Content-Range")
        val size = when {
            cr != null -> cr.substringAfterLast('/').toLongOrNull() ?: 0L
            response.code == 200 -> response.header("Content-Length")?.toLongOrNull() ?: 0L
            else -> 0L
        }
        return HeadResult(
            code = response.code,
            location = response.header("Location"),
            size = size,
            contentType = response.header("Content-Type"),
            closeAction = { response.close() },
        )
    }

    private fun rangeProbe(url: String, shareOrigin: String): Pair<String, Long> {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", LanzouConstants.WEB_UA)
            .header("Referer", "$shareOrigin/")
            .apply {
                val c = cookieHeader(hostOf(url))
                if (c.isNotEmpty()) header("Cookie", c)
            }
            .header("Range", "bytes=0-8191")
            .get()
            .build()
        noRedirect.newCall(request).execute().use { resp ->
            val cr = resp.header("Content-Range")
            val size = if (cr != null) cr.substringAfterLast('/').toLongOrNull() ?: 0L else 0L
            resp.body?.close()
            return url to size
        }
    }

    private fun httpGetText(url: String, referer: String?): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", LanzouConstants.WEB_UA)
            .apply { if (referer != null) header("Referer", referer) }
            .apply {
                val c = cookieHeader(hostOf(url))
                if (c.isNotEmpty()) header("Cookie", c)
            }
            .get()
            .build()
        ParseHttp.client.newCall(request).execute().use { resp ->
            return resp.body?.string().orEmpty()
        }
    }

    /** 跟随蓝奏域内的跳转取页面（不跨域），并处理 acw_sc__v2 人机校验页。 */
    private fun fetchPageFollowingLanzou(url: String): String {
        var current = url
        val challenged = mutableSetOf<String>()
        repeat(8) {
            val host = hostOf(current)
            val request = Request.Builder()
                .url(current)
                .header("User-Agent", LanzouConstants.WEB_UA)
                .header("Referer", current)
                .apply {
                    val c = cookieHeader(host)
                    if (c.isNotEmpty()) header("Cookie", c)
                }
                .get()
                .build()
            noRedirect.newCall(request).execute().use { resp ->
                val code = resp.code
                if (code in 300..399) {
                    val loc = resp.header("Location")
                        ?: throw ParseException(ParseErrorKind.UNKNOWN, "跳转次数过多")
                    val next = absolutize(current, loc)
                    val nextHost = runCatching { URI(next).host }.getOrNull()
                    if (nextHost == null || !LanzouConstants.isLanzouHost(nextHost)) {
                        throw ParseException(ParseErrorKind.UNSUPPORTED, "分享链接无效")
                    }
                    current = next
                    return@use
                }
                val body = resp.body?.string().orEmpty()
                if (body.length > 2_000_000) throw ParseException(ParseErrorKind.UNKNOWN, "分享页过大")
                // 分享页可能先返回 acw_sc__v2 人机校验页：计算 Cookie 后重放
                val challenge = lanzouChallengeCookie(body)
                if (challenge != null) {
                    if (!challenged.add(host)) {
                        throw ParseException(ParseErrorKind.BLOCKED, "需要完成人机验证，请稍后重试")
                    }
                    setCookie(host, "acw_sc__v2", challenge)
                    return@use
                }
                if (body.contains("文件已取消") || body.contains("不存在")) {
                    throw ParseException(ParseErrorKind.NOT_FOUND, "分享已取消或不存在")
                }
                if (body.contains("请求过于频繁") || body.contains("稍后再试")) {
                    throw ParseException(ParseErrorKind.BLOCKED, "请求太频繁，请稍后重试")
                }
                return body
            }
        }
        throw ParseException(ParseErrorKind.UNKNOWN, "跳转次数过多")
    }

    private fun fetchPage(url: String, referer: String?): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", LanzouConstants.WEB_UA)
            .header("Referer", referer ?: url)
            .apply {
                val c = cookieHeader(hostOf(url))
                if (c.isNotEmpty()) header("Cookie", c)
            }
            .get()
            .build()
        ParseHttp.client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw ParseException(ParseErrorKind.NOT_FOUND, "分享已取消或不存在")
            return resp.body?.string().orEmpty()
        }
    }

    private fun validateAjax(json: JSONObject) {
        if (json.optInt("zt", 0) == 1) return
        val inf = json.optString("inf")
        when {
            inf.contains("密码") || inf.contains("提取码") ->
                throw ParseException(ParseErrorKind.UNKNOWN, "提取码不正确")
            inf.contains("不存在") || inf.contains("取消") || inf.contains("过期") || inf.contains("删除") ->
                throw ParseException(ParseErrorKind.NOT_FOUND, "分享已取消或已过期")
            inf.contains("频繁") || inf.contains("次数") || inf.contains("稍后") ->
                throw ParseException(ParseErrorKind.BLOCKED, "请求太频繁，请稍后重试")
            else -> throw ParseException(ParseErrorKind.UNKNOWN, "蓝奏云返回异常")
        }
    }

    private fun formPost(
        url: String,
        fields: List<Pair<String, String>>,
        referer: String,
        origin: String,
    ): JSONObject {
        val body = formPostRaw(url, fields, referer, origin)
        return runCatching { JSONObject(body) }.getOrElse {
            if (body.trimStart().startsWith("<")) {
                throw ParseException(ParseErrorKind.BLOCKED, "返回了验证页面，请稍后重试")
            }
            throw ParseException(ParseErrorKind.UNKNOWN, "蓝奏云接口返回异常")
        }
    }

    private fun formPostRaw(
        url: String,
        fields: List<Pair<String, String>>,
        referer: String,
        origin: String,
    ): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", LanzouConstants.WEB_UA)
            .header("Referer", referer)
            .header("Origin", origin)
            .header("X-Requested-With", "XMLHttpRequest")
            .apply {
                val c = cookieHeader(hostOf(url))
                if (c.isNotEmpty()) header("Cookie", c)
            }
            .post(formBody(fields))
            .build()
        noRedirect.newCall(request).execute().use { resp ->
            if (resp.code == 429) throw ParseException(ParseErrorKind.BLOCKED, "请求太频繁，请稍后重试")
            val body = resp.body?.string().orEmpty()
            if (body.length > 4_000_000) throw ParseException(ParseErrorKind.UNKNOWN, "响应过大")
            if (!resp.isSuccessful && body.isBlank()) {
                throw ParseException(ParseErrorKind.UNKNOWN, "蓝奏云接口错误（HTTP ${resp.code}）")
            }
            return body
        }
    }

    private fun formBody(fields: List<Pair<String, String>>): FormBody {
        val builder = FormBody.Builder()
        fields.forEach { (k, v) -> builder.add(k, v) }
        return builder.build()
    }

    private fun extractTitle(html: String): String {
        LanzouPatterns.TITLE.find(html)?.groupValues?.get(1)?.let { t ->
            val clean = t.replace(" - 蓝奏云", "").replace("蓝奏云", "").trim()
            if (clean.isNotBlank() && !clean.contains("密码")) return clean
        }
        LanzouPatterns.SIZE_CLASS.find(html)?.groupValues?.get(1)?.let { return it.trim() }
        LanzouPatterns.VAR_FILENAME.find(html)?.groupValues?.get(1)?.let { return it }
        return ""
    }

    /**
     * 取页面里的 JS 变量值。
     *
     * 模式里变量名是插值的，所以正则要按名字编译；这里缓存编译结果，
     * 同一个变量名只编译一次（页面解析会反复取同一个名字）。
     */
    private fun jsVar(html: String, name: String): String? =
        LanzouPatterns.jsVarPatterns.getOrPut(name) {
            Regex("""(?:(?:var|let|const)\s+)?$name\s*=\s*['"]([^'"]*)['"]""")
        }.find(html)?.groupValues?.get(1)

    /** 页面若是 acw_sc__v2 校验页则返回应设置的 Cookie 值。 */
    private fun lanzouChallengeCookie(source: String): String? {
        val arg1 = LanzouPatterns.ARG1.find(source)?.groupValues?.getOrNull(1)
            ?: return null
        return acwScV2(arg1)
    }

    /**
     * 计算 JS 人机校验 Cookie `acw_sc__v2`（固定公开变换，仅字符串运算、不执行页面脚本）：
     * 页面给 40 位十六进制 arg1，按固定位置重排后与掩码逐字节异或。
     */
    private fun acwScV2(arg1: String): String {
        val pos = intArrayOf(
            15, 35, 29, 24, 33, 16, 1, 38, 10, 9, 19, 31, 40, 27, 22, 23, 25, 13, 6, 11,
            39, 18, 20, 8, 14, 21, 32, 26, 2, 30, 7, 4, 17, 5, 3, 28, 34, 37, 12, 36,
        )
        val mask = "3000176000856006061501533003690027800375"
        val q = CharArray(pos.size)
        for (x in arg1.indices) {
            for (z in pos.indices) {
                if (pos[z] == x + 1) q[z] = arg1[x]
            }
        }
        val u = String(q)
        return buildString {
            var i = 0
            while (i + 2 <= u.length && i + 2 <= mask.length) {
                val a = u.substring(i, i + 2).toInt(16)
                val b = mask.substring(i, i + 2).toInt(16)
                append("%02x".format(a xor b))
                i += 2
            }
        }
    }

    /**
     * 下载接口 URL。
     *
     * 优先级：脚本里 `url : '…/ajaxm.php?file=N'` 显式给出的 → domain1/domain2 →
     * 页面里的绝对地址 → 最后才回退同源。
     *
     * ★ 同源回退是最后手段：按「有没有密码」猜端点会把页面打错接口。
     */
    private fun resolveAjaxUrl(html: String, origin: String, fileId: String, withPwd: Boolean): String {
        val fromScript = LanzouPatterns.AJAX_URL_IN_SCRIPT.find(html)?.groupValues?.get(1)
        val candidate = fromScript?.takeIf { it.isNotBlank() }?.let { absolutize(origin, it) }
            ?: jsVar(html, "domain1")?.takeIf { it.contains("/ajax") }
            ?: jsVar(html, "domain2")?.takeIf { it.contains("/ajax") }
            ?: LanzouPatterns.ABSOLUTE_AJAX_URL.find(html)?.value
        if (!candidate.isNullOrBlank()) return candidate
        return if (withPwd) "$origin/ajaxfile.php?file=$fileId" else "$origin/ajaxm.php?file=$fileId"
    }

    /**
     * 解析页面里 `data : { … }` 形式的 JS 对象。
     * 返回每个对象的属性表，调用方按出现顺序取最后一个匹配项。
     */
    private fun dataObjects(html: String): List<Map<String, String>> =
        LanzouPatterns.DATA_OBJECT.findAll(html)
            .map { jsProperties(it.groupValues[1], html) }
            .toList()

    /** 解析 JS 对象字面量的属性：值可以是带引号字符串、数字，或同一页面里的 var 变量名。 */
    private fun jsProperties(source: String, page: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        LanzouPatterns.JS_PROPERTY.findAll(source).forEach { match ->
            val key = match.groupValues[1].ifBlank { match.groupValues[2] }
            val raw = match.groupValues[3]
            val value = when {
                raw.startsWith("'") || raw.startsWith("\"") -> raw.substring(1, raw.length - 1)
                raw.all { it.isDigit() } -> raw
                // 变量引用：到同一页面的 var 定义里找（`sign: sign` 这种赋值）
                else -> jsVar(page, raw) ?: return@forEach
            }
            result[key] = value
        }
        return result
    }

    /**
     * 取隐藏 input 的值。
     *
     * 模式里 input 名是插值的，正则要按名字编译；这里缓存编译结果。
     */
    private fun inputValue(html: String, name: String): String? {
        val patterns = LanzouPatterns.inputValuePatterns.getOrPut(name) {
            listOf(
                Regex("""<input[^>]*name=["']$name["'][^>]*value=["']([^"']*)["']"""),
                Regex("""<input[^>]*value=["']([^"']*)["'][^>]*name=["']$name["']"""),
            )
        }
        for (pattern in patterns) {
            pattern.find(html)?.groupValues?.get(1)?.let { return it }
        }
        return null
    }

    /** 相对地址合并：补全 `//host`、`/path`、`?query`、`./`、`../`。 */
    private fun absolutize(base: String, target: String): String {
        if (target.startsWith("http://") || target.startsWith("https://")) return target
        val uri = runCatching { URI(base) }.getOrNull() ?: return target
        val root = "${uri.scheme}://${uri.host}"
        return when {
            target.startsWith("//") -> "${uri.scheme}:$target"
            target.startsWith("/") -> root + target
            target.startsWith("?") -> root + uri.path.orEmpty() + target
            else -> runCatching { URI("$root/").resolve(target).toString() }.getOrDefault("$root/$target")
        }
    }

    private fun parseDisplaySize(text: String): Long {
        val t = text.trim()
        if (t.isEmpty()) return 0L
        val m = LanzouPatterns.SIZE_TEXT.find(t) ?: return 0L
        val value = m.groupValues[1].toDoubleOrNull() ?: return 0L
        val factor = when (m.groupValues[2].uppercase()) {
            "K" -> 1024L
            "M" -> 1024L * 1024
            "G" -> 1024L * 1024 * 1024
            "T" -> 1024L * 1024 * 1024 * 1024
            else -> 1L
        }
        return (value * factor).toLong()
    }

    private fun firstNonBlank(vararg values: String): String =
        values.firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()

    private fun hostOf(url: String): String =
        runCatching { URI(url).host }.getOrNull().orEmpty().lowercase()

    private fun setCookie(host: String, name: String, value: String) {
        if (host.isBlank()) return
        cookies.getOrPut(host) { mutableMapOf() }[name] = value
    }

    private fun cookieHeader(host: String): String {
        val map = cookies[host] ?: return ""
        val all = buildMap {
            put("down_ip", "1")
            putAll(map)
        }
        return all.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private companion object {
        /** 不跟随重定向的客户端：蓝奏的下载链路要自己看 Location。 */
        val noRedirect: okhttp3.OkHttpClient by lazy {
            ParseHttp.client.newBuilder().followRedirects(false).build()
        }
    }
}
