/*
 * box 解析层 —— 云盘解析入口。
 *
 * 移植自 YunX（云析）https://github.com/CYQawa/YunX
 * Copyright (C) 2026 CYQawa
 *
 * 本程序是自由软件：你可以按 GNU Affero 通用公共许可证第 3 版重新分发和/或修改它。
 *
 * 把十个平台的解析统一成一个入口：上层只管「给一段文本 → 拿到文件列表和直链」。
 */
package com.bacosta.d.box.parse.cloud

import com.bacosta.d.box.parse.CloudPlatform
import com.bacosta.d.box.parse.DownloadLink
import com.bacosta.d.box.parse.ParseErrorKind
import com.bacosta.d.box.parse.ParseException
import com.bacosta.d.box.parse.ParsedShare
import com.bacosta.d.box.parse.ShareFile

/** 一次云盘解析的结果。 */
data class CloudResult(
    val platform: CloudPlatform,
    val title: String,
    /** 分享里的文件（蓝奏文件夹分享会一次返回多个）。 */
    val files: List<ShareFile>,
    /** 需要用户补提取码时为 true。 */
    val needsPassword: Boolean = false,
)

/**
 * 云盘分享解析入口。
 *
 * 用法：
 * ```
 * val share = ShareLinkParser.parse(text) ?: 提示「不是网盘链接」
 * val result = CloudResolver.resolve(share)              // 拿文件列表
 * val link = CloudResolver.download(share, result.files[0])  // 拿直链
 * ```
 */
object CloudResolver {

    private val quark = QuarkCloud()
    private val uc = UcCloud()
    private val lanzou = LanzouCloud()
    private val iLanzou = ILanzouCloud()
    private val guangYa = GuangYaCloud()
    private val pan123 = Pan123Cloud()
    private val pan115 = Pan115Cloud()
    private val c139 = C139Cloud()
    private val baidu = BaiduCloud()
    private val xunlei = XunleiCloud()

    /** 识别分享链接；不是网盘链接返回 null。 */
    fun detect(text: String): ParsedShare? = ShareLinkParser.parse(text)

    /** 解析分享内容，返回文件列表。 */
    suspend fun resolve(share: ParsedShare): CloudResult = when (share.platform) {
        CloudPlatform.QUARK -> resolveQuark(share)
        CloudPlatform.UC -> resolveUc(share)
        CloudPlatform.LANZOU -> resolveLanzou(share)
        CloudPlatform.ILANZOU -> resolveILanzou(share)
        CloudPlatform.GUANGYA -> resolveGuangYa(share)
        CloudPlatform.PAN123 -> resolvePan123(share)
        CloudPlatform.PAN115 -> resolvePan115(share)
        CloudPlatform.C139 -> resolveC139(share)
        CloudPlatform.BAIDU -> resolveBaidu(share)
        CloudPlatform.XUNLEI -> resolveXunlei(share)
    }

    /**
     * 列出分享里的子目录。
     *
     * 各平台「进入文件夹」的参数口径不一样，这里统一收口：
     * - 夸克 / UC：[ShareFile.fid] 直接就是 pdir_fid；
     * - 百度：目录用 path（如 `/folder`）作 fid；
     * - 123：目录用 FileId 作 fid；
     * - 115：目录用 cid 作 fid；
     * - 139：目录用 caID \/ coID；
     * - 迅雷：目录用 id（parent_id）；
     * - 光鸭：目录用 fileId；
     * - 蓝奏优享：目录用 `d:<folderId>`，要去掉前缀再传；
     * - 蓝奏云：文件夹分享是**平铺**的（成员本身带签名地址），不按目录递归。
     */
    suspend fun listDir(share: ParsedShare, dir: ShareFile): List<ShareFile> =
        when (share.platform) {
            CloudPlatform.QUARK -> quark.getShareFiles(
                shareId = share.shareId,
                stoken = quarkStoken(share),
                pdirFid = dir.fid,
            )

            CloudPlatform.UC -> uc.getShareFiles(
                shareId = share.shareId,
                stoken = ucStoken(share),
                pdirFid = dir.fid,
            )

            CloudPlatform.LANZOU -> lanzou.listShareFolder(
                page = lanzouPage(share),
                pwd = share.pwd,
                dirFid = dir.fid,
            )

            CloudPlatform.ILANZOU -> iLanzou.shareList(
                shareId = share.shareId,
                folderId = dir.fid.removePrefix(ILanzouConstants.FOLDER_PREFIX)
                    .takeIf { it.isNotBlank() && it != ILanzouConstants.ROOT_FOLDER_ID },
                uuid = iLanzouUuid,
            )

            CloudPlatform.GUANGYA -> {
                // 光鸭的访问令牌每次列目录都要重取（会过期）
                val token = guangYa.getShareAccessToken(share.shareId, share.pwd.orEmpty())
                guangYaTokens[share.shareId] = token
                val files = mutableListOf<ShareFile>()
                var cursor: String? = null
                do {
                    val (page, next) = guangYa.listShareFiles(token, dir.fid, cursor)
                    files += page
                    cursor = next
                } while (cursor != null)
                files
            }

            CloudPlatform.PAN123 -> {
                val files = mutableListOf<ShareFile>()
                var next = ""
                var page = 1
                do {
                    val (list, cursor) = pan123.getShareFiles(
                        shareKey = share.shareId,
                        sharePwd = share.pwd.orEmpty(),
                        parentFileId = dir.fid,
                        next = next,
                        page = page,
                    )
                    files += list
                    if (cursor.isNullOrBlank()) break
                    next = cursor
                    page++
                } while (page <= 100)
                files
            }

            CloudPlatform.PAN115 -> {
                val page = pan115.getSharePage(
                    shareCode = share.shareId,
                    receiveCode = share.pwd.orEmpty(),
                    cid = dir.fid,
                    cookie = pan115Cookie,
                )
                page.files
            }

            CloudPlatform.C139 -> c139.getShareFiles(
                linkId = share.shareId,
                pcaId = dir.fid,
                passwd = share.pwd.orEmpty(),
            )

            CloudPlatform.BAIDU -> baidu.listShare(
                surl = baiduShareId(share),
                sekey = baiduSekey(share),
                dir = dir.fid,
                cookie = baiduCookie,
            ).files

            CloudPlatform.XUNLEI -> {
                val (files, _) = xunlei.getShareDetail(
                    shareId = share.shareId,
                    parentId = dir.fid,
                    passCodeToken = xunleiPassCodeToken(share),
                )
                files
            }
        }

    /** 取某个文件的下载直链。 */
    suspend fun download(share: ParsedShare, file: ShareFile): DownloadLink =
        when (share.platform) {
            CloudPlatform.QUARK -> if (quarkCookie.isNotBlank()) {
                quark.getShareDownloadLink(
                    fid = file.fid,
                    fidToken = file.fidToken,
                    shareId = share.shareId,
                    stoken = quarkStoken(share),
                    cookie = quarkCookie,
                )
            } else {
                quark.getGuestShareDownloadLink(
                    fid = file.fid,
                    fidToken = file.fidToken,
                    shareId = share.shareId,
                    stoken = quarkStoken(share),
                )
            }

            CloudPlatform.UC -> if (ucCookie.isNotBlank()) {
                uc.getShareDownloadLink(
                    fid = file.fid,
                    fidToken = file.fidToken,
                    stoken = ucStoken(share),
                    pwdId = share.shareId,
                    cookie = ucCookie,
                )
            } else {
                uc.getGuestShareDownloadLink(
                    fid = file.fid,
                    fidToken = file.fidToken,
                    stoken = ucStoken(share),
                    pwdId = share.shareId,
                )
            }

            CloudPlatform.LANZOU -> lanzou.getShareDownloadLink(
                page = lanzouPage(share),
                file = file,
                pwd = share.pwd,
            )

            CloudPlatform.ILANZOU -> iLanzou.shareDownload(
                shareId = share.shareId,
                fileId = file.fid.removePrefix(ILanzouConstants.FILE_PREFIX),
                userId = "",
                uuid = iLanzouUuid,
            )

            CloudPlatform.GUANGYA -> guangYa.getShareDownloadUrl(file, guangYaToken(share))

            CloudPlatform.PAN123 -> pan123.getShareDownloadLink(share.shareId, file)

            CloudPlatform.PAN115 -> pan115.getShareDownloadLink(
                shareCode = share.shareId,
                receiveCode = share.pwd.orEmpty(),
                userId = pan115UserId(share),
                file = file,
                cookie = pan115Cookie,
            )

            CloudPlatform.C139 -> c139.getShareDownloadLink(
                coId = file.fid,
                linkId = share.shareId,
                account = C139Constants.extractAccountFull(c139Cookie).orEmpty(),
                authorization = C139Constants.extractAuthorization(c139Cookie),
            )

            CloudPlatform.BAIDU -> baidu.getShareDownloadLink(
                shareId = baiduShareId(share),
                uk = baiduUk(share),
                sekey = baiduSekey(share),
                file = file,
                cookie = baiduCookie,
            )

            CloudPlatform.XUNLEI -> {
                // 迅雷要先转存到自己的网盘，再按文件详情取直链
                val tempDir = xunleiTempDir()
                val newId = xunlei.restore(
                    shareId = share.shareId,
                    passCodeToken = xunleiPassCodeToken(share),
                    parentFolderId = tempDir,
                    fileIds = listOf(file.fid),
                )
                xunlei.getFileLink(newId)
            }
        }

    // ---------- 账号 Cookie ----------

    @Volatile
    private var quarkCookie: String = ""

    @Volatile
    private var ucCookie: String = ""

    @Volatile
    private var pan115Cookie: String = ""

    @Volatile
    private var c139Cookie: String = ""

    @Volatile
    private var baiduCookie: String = ""

    /**
     * 设置某平台的账号 Cookie（登录后调用）。
     *
     * 由界面层在解析前写入（解析层不碰存储）。
     */
    fun setAccountCookie(platform: CloudPlatform, cookie: String) {
        when (platform) {
            CloudPlatform.QUARK -> quarkCookie = cookie
            CloudPlatform.UC -> ucCookie = cookie
            CloudPlatform.PAN115 -> pan115Cookie = cookie
            CloudPlatform.C139 -> c139Cookie = cookie
            CloudPlatform.BAIDU -> baiduCookie = cookie
            else -> Unit
        }
    }

    /** 设置 123 云盘的登录态（Bearer JWT）。 */
    fun setPan123Token(token: String) {
        pan123.setToken(token)
    }

    /** 设置 123 云盘的设备标识（长期稳定）。 */
    fun setPan123DeviceId(uuid: String) {
        pan123.setDeviceId(uuid)
    }

    /**
     * 设置迅雷的登录态。
     *
     * ★ 传入的是网页登录页保存的**整段 credential JSON**（`credentials_<clientId>` 的值），
     *   不能直接当 Bearer token —— 必须解出里面的 access_token。
     * ★ 设备指纹也必须用这份凭据自带的 device_id：迅雷要求 token / 设备号 / captcha 三者同源，
     *   拿本机另造的 device_id 配网页 token 会被服务端拒（400）。
     *   旧数据（裸 token 字符串）照旧兼容，用调用方传进来的 deviceId 兜底。
     */
    fun setXunleiAccount(credential: String, deviceId: String) {
        val tokens = XunleiWebCredential.parse(credential)
        if (tokens != null && tokens.accessToken.isNotBlank()) {
            xunlei.setAccount(
                tokens.accessToken,
                tokens.deviceId.ifBlank { deviceId },
            )
        } else {
            xunlei.setAccount(credential, deviceId)
        }
    }

    /** 取某平台的账号 Cookie。 */
    fun accountCookie(platform: CloudPlatform): String = when (platform) {
        CloudPlatform.QUARK -> quarkCookie
        CloudPlatform.UC -> ucCookie
        CloudPlatform.PAN115 -> pan115Cookie
        CloudPlatform.C139 -> c139Cookie
        CloudPlatform.BAIDU -> baiduCookie
        else -> ""
    }

    // ---------- 各平台 ----------

    /** stoken 缓存：解析完列表后取直链还要用，不能重新换。 */
    private val quarkStokens = mutableMapOf<String, String>()
    private val ucStokens = mutableMapOf<String, String>()
    private val lanzouPages = mutableMapOf<String, LanzouSharePage>()
    private val guangYaTokens = mutableMapOf<String, String>()
    private val pan123Tokens = mutableMapOf<String, String>()
    private val pan115Pages = mutableMapOf<String, Pan115SharePage>()
    private val baiduSekeys = mutableMapOf<String, String>()
    private val baiduShareInfos = mutableMapOf<String, Pair<String, String>>()
    private val xunleiPassCodeTokens = mutableMapOf<String, String>()

    /** 蓝奏优享的 uuid 需要在同一台设备上保持稳定。 */
    private val iLanzouUuid: String by lazy { ILanzouConstants.newUuid() }

    private suspend fun resolveQuark(share: ParsedShare): CloudResult {
        val token = quark.getShareToken(share.shareId, share.pwd)
        quarkStokens[share.shareId] = token.stoken
        val files = quark.getShareFiles(
            shareId = share.shareId,
            stoken = token.stoken,
            pdirFid = QuarkConstants.DEFAULT_PDIR_FID,
        )
        return CloudResult(share.platform, token.title.ifBlank { "夸克分享" }, files)
    }

    private suspend fun resolveUc(share: ParsedShare): CloudResult {
        val token = uc.getShareToken(share.shareId, share.pwd)
        ucStokens[share.shareId] = token.stoken
        val files = uc.getShareFiles(
            shareId = share.shareId,
            stoken = token.stoken,
            pdirFid = UcConstants.DEFAULT_PDIR_FID,
        )
        return CloudResult(share.platform, token.title.ifBlank { "UC 分享" }, files)
    }

    private suspend fun resolveLanzou(share: ParsedShare): CloudResult {
        val page = lanzou.resolveShare(share.shareUrl(), share.pwd)
        lanzouPages[share.shareId] = page
        if (page.needsPwd && share.pwd.isNullOrBlank()) {
            return CloudResult(share.platform, page.title, emptyList(), needsPassword = true)
        }
        val files = if (page.isFolder) {
            lanzou.listShareFolder(page, share.pwd, "")
        } else {
            listOfNotNull(page.singleFile)
        }
        return CloudResult(share.platform, page.title, files)
    }

    private suspend fun resolveILanzou(share: ParsedShare): CloudResult {
        val files = iLanzou.shareList(share.shareId, null, iLanzouUuid)
        return CloudResult(share.platform, "蓝奏优享分享", files)
    }

    private suspend fun resolveGuangYa(share: ParsedShare): CloudResult {
        val title = guangYa.getShareSummary(share.shareId).orEmpty()
        // 分享访问令牌每次都要重取（会过期）
        val token = guangYa.getShareAccessToken(share.shareId, share.pwd.orEmpty())
        guangYaTokens[share.shareId] = token
        val files = mutableListOf<ShareFile>()
        var cursor: String? = null
        do {
            val (page, next) = guangYa.listShareFiles(token, GuangYaConstants.ROOT_PARENT_ID, cursor)
            files += page
            cursor = next
        } while (cursor != null)
        return CloudResult(share.platform, title.ifBlank { "光鸭分享" }, files)
    }

    private suspend fun resolvePan123(share: ParsedShare): CloudResult {
        val files = mutableListOf<ShareFile>()
        var next = ""
        var page = 1
        do {
            val (list, cursor) = pan123.getShareFiles(
                shareKey = share.shareId,
                sharePwd = share.pwd.orEmpty(),
                next = next,
                page = page,
            )
            files += list
            if (cursor.isNullOrBlank()) break
            next = cursor
            page++
        } while (page <= 100)
        return CloudResult(share.platform, "123 云盘分享", files)
    }

    private suspend fun resolvePan115(share: ParsedShare): CloudResult {
        val page = pan115.getSharePage(
            shareCode = share.shareId,
            receiveCode = share.pwd.orEmpty(),
            cid = "",
            cookie = pan115Cookie,
        )
        pan115Pages[share.shareId] = page
        return CloudResult(share.platform, page.title.ifBlank { "115 分享" }, page.files)
    }

    private suspend fun resolveC139(share: ParsedShare): CloudResult {
        val files = c139.getShareFiles(
            linkId = share.shareId,
            pcaId = "root",
            passwd = share.pwd.orEmpty(),
        )
        return CloudResult(share.platform, "139 分享", files)
    }

    private suspend fun resolveBaidu(share: ParsedShare): CloudResult {
        // 公共分享（无提取码）不需要 verify，sekey 置空
        val sekey = if (share.pwd.isNullOrBlank()) "" else {
            baidu.verifyShare(share.shareId, share.pwd, baiduCookie)
        }
        baiduSekeys[share.shareId] = sekey
        val list = baidu.listShare(share.shareId, sekey, "", baiduCookie)
        baiduShareInfos[share.shareId] = list.shareId to list.uk
        return CloudResult(share.platform, list.title.ifBlank { "百度分享" }, list.files)
    }

    private suspend fun resolveXunlei(share: ParsedShare): CloudResult {
        val result = xunlei.getShare(share.shareId, share.pwd.orEmpty())
        xunleiPassCodeTokens[share.shareId] = result.passCodeToken
        return CloudResult(share.platform, result.title.ifBlank { "迅雷分享" }, result.files)
    }

    private fun quarkStoken(share: ParsedShare): String = quarkStokens[share.shareId]
        ?: throw ParseException(ParseErrorKind.UNKNOWN, "会话已失效，请重新解析")

    private fun ucStoken(share: ParsedShare): String = ucStokens[share.shareId]
        ?: throw ParseException(ParseErrorKind.UNKNOWN, "会话已失效，请重新解析")

    private fun lanzouPage(share: ParsedShare): LanzouSharePage = lanzouPages[share.shareId]
        ?: throw ParseException(ParseErrorKind.UNKNOWN, "会话已失效，请重新解析")

    private fun guangYaToken(share: ParsedShare): String = guangYaTokens[share.shareId]
        ?: throw ParseException(ParseErrorKind.UNKNOWN, "会话已失效，请重新解析")

    private fun pan115UserId(share: ParsedShare): String = pan115Pages[share.shareId]?.userId
        ?: throw ParseException(ParseErrorKind.UNKNOWN, "会话已失效，请重新解析")

    private fun baiduSekey(share: ParsedShare): String = baiduSekeys[share.shareId].orEmpty()

    private fun baiduShareId(share: ParsedShare): String =
        baiduShareInfos[share.shareId]?.first
            ?: throw ParseException(ParseErrorKind.UNKNOWN, "会话已失效，请重新解析")

    private fun baiduUk(share: ParsedShare): String =
        baiduShareInfos[share.shareId]?.second
            ?: throw ParseException(ParseErrorKind.UNKNOWN, "会话已失效，请重新解析")

    private fun xunleiPassCodeToken(share: ParsedShare): String =
        xunleiPassCodeTokens[share.shareId].orEmpty()

    /**
     * 迅雷的临时转存目录。
     *
     * 迅雷的转存接口要求父目录已存在，所以每次先列根目录找一个现成的可用目录；
     * 找不到就用分享根目录（转存到根目录同样可行，只是不整齐）。
     */
    private suspend fun xunleiTempDir(): String = xunlei.ensureTempDir()

    /**
     * 蓝奏云的分享地址由原始链接还原（域名不固定，shareId 里不含域名）。
     */
    private fun ParsedShare.shareUrl(): String =
        url.ifBlank { "https://$shareId" }
}
