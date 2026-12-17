/*
 * box 解析层 —— 登录目标注册表。
 *
 * 移植自 YunX（云析）https://github.com/CYQawa/YunX
 * Copyright (C) 2026 CYQawa
 *
 * 本程序是自由软件：你可以按 GNU Affero 通用公共许可证第 3 版重新分发和/或修改它。
 *
 * 与 YunX 的 ui/login/QuarkLoginScreen.kt / UCLoginScreen.kt / VideoLoginScreen.kt 同源，
 * 去掉 Room 账号表，落库由调用方回调。
 */
package com.bacosta.d.box.parse.login

import com.bacosta.d.box.parse.CloudPlatform
import com.bacosta.d.box.parse.cloud.BaiduCloud
import com.bacosta.d.box.parse.cloud.BaiduConstants
import com.bacosta.d.box.parse.cloud.C139Cloud
import com.bacosta.d.box.parse.cloud.C139Constants
import com.bacosta.d.box.parse.cloud.Pan115Cloud
import com.bacosta.d.box.parse.cloud.Pan115Constants
import com.bacosta.d.box.parse.cloud.Pan123Cloud
import com.bacosta.d.box.parse.cloud.Pan123Constants
import com.bacosta.d.box.parse.cloud.QuarkCloud
import com.bacosta.d.box.parse.cloud.QuarkConstants
import com.bacosta.d.box.parse.cloud.UcCloud
import com.bacosta.d.box.parse.cloud.UcConstants
import com.bacosta.d.box.parse.cloud.XunleiCloud
import com.bacosta.d.box.parse.cloud.XunleiWebCredential
import com.bacosta.d.box.parse.video.VideoParsers
import com.bacosta.d.box.parse.video.VideoPlatform

/**
 * 一个可登录的平台。
 *
 * @param id 存 Cookie 用的键（BoxPrefs 里是 `parse_cookie_<id>`）。
 * @param validator 校验 Cookie 是否真的是登录态；返回昵称或空串表示有效，null 表示无效。
 * @param credentialIn 登录态的读取位置：COOKIE（浏览器 Cookie）或 LOCAL_STORAGE（网页 localStorage）。
 */
data class LoginEntry(
    val id: String,
    val displayName: String,
    val target: LoginTarget,
    val validator: suspend (String) -> String?,
    /** 登录态从哪儿读。 */
    val credentialIn: CredentialSource = CredentialSource.COOKIE,
)

/** 登录态的存放位置。 */
enum class CredentialSource {
    /** 浏览器 Cookie（WebView 的 CookieManager）。 */
    COOKIE,

    /** 网页 localStorage（123 云盘把 Bearer JWT 写在那里，不是 Cookie）。 */
    LOCAL_STORAGE,
}

/**
 * 云盘与视频平台的登录目标。
 *
 * 只有**游客态拿不到的内容**才需要登录：
 * - 网盘：夸克游客直链有大小上限，UC/123/115/139/百度/迅雷取直链都要登录；
 * - 视频：小红书匿名一律被拦、B 站高清要登录。
 */
object LoginRegistry {

    private val quark = QuarkCloud()
    private val uc = UcCloud()
    private val pan115 = Pan115Cloud()
    private val c139 = C139Cloud()
    private val baidu = BaiduCloud()
    private val pan123 = Pan123Cloud()
    private val xunlei = XunleiCloud()

    /** 云盘平台的登录入口。 */
    val cloud: List<LoginEntry> = listOf(
        LoginEntry(
            id = CloudPlatform.QUARK.name,
            displayName = CloudPlatform.QUARK.displayName,
            target = LoginTarget(
                displayName = CloudPlatform.QUARK.displayName,
                loginUrl = QuarkConstants.LOGIN_URL,
                cookieUrl = QuarkConstants.COOKIE_URL,
            ),
            validator = { cookie -> quark.fetchNickname(cookie) },
        ),
        LoginEntry(
            id = CloudPlatform.UC.name,
            displayName = CloudPlatform.UC.displayName,
            target = LoginTarget(
                displayName = CloudPlatform.UC.displayName,
                loginUrl = UcConstants.LOGIN_URL,
                cookieUrl = UcConstants.COOKIE_URL,
            ),
            validator = { cookie -> uc.fetchNickname(cookie) },
        ),
        LoginEntry(
            id = CloudPlatform.PAN115.name,
            displayName = CloudPlatform.PAN115.displayName,
            target = LoginTarget(
                displayName = CloudPlatform.PAN115.displayName,
                loginUrl = Pan115Constants.WEB_LOGIN_URL,
                cookieUrl = Pan115Constants.COOKIE_URL,
            ),
            validator = { cookie -> pan115.fetchNickname(cookie) },
        ),
        LoginEntry(
            id = CloudPlatform.C139.name,
            displayName = CloudPlatform.C139.displayName,
            target = LoginTarget(
                displayName = CloudPlatform.C139.displayName,
                loginUrl = C139Constants.LOGIN_URL,
                cookieUrl = C139Constants.COOKIE_URL,
                // 139 手机版页面在 WebView 里渲染稳定；PC 版 SPA 会因环境检测白屏。
                // 登录态分散在 mail.10086.cn 与 yun.139.com 两个域，两个都要读。
                userAgent = null,
                mobileViewport = true,
                extraCookieUrls = listOf(C139Constants.COOKIE_URL_BACKUP),
            ),
            validator = { cookie -> c139.fetchNickname(cookie) },
        ),
        LoginEntry(
            id = CloudPlatform.BAIDU.name,
            displayName = CloudPlatform.BAIDU.displayName,
            target = LoginTarget(
                displayName = CloudPlatform.BAIDU.displayName,
                loginUrl = BaiduConstants.LOGIN_URL,
                cookieUrl = BaiduConstants.COOKIE_URL,
            ),
            validator = { cookie -> baidu.fetchNickname(cookie) },
        ),
        LoginEntry(
            id = CloudPlatform.PAN123.name,
            displayName = CloudPlatform.PAN123.displayName,
            target = LoginTarget(
                displayName = CloudPlatform.PAN123.displayName,
                loginUrl = Pan123Constants.WEB_LOGIN_URL,
                cookieUrl = Pan123Constants.COOKIE_URL,
            ),
            // 123 的登录态在 localStorage（authorToken），不是 Cookie
            credentialIn = CredentialSource.LOCAL_STORAGE,
            validator = { token -> pan123.fetchNickname() },
        ),
        LoginEntry(
            id = CloudPlatform.XUNLEI.name,
            displayName = CloudPlatform.XUNLEI.displayName,
            target = LoginTarget(
                displayName = CloudPlatform.XUNLEI.displayName,
                loginUrl = XunleiWebCredential.LOGIN_URL,
                cookieUrl = "https://pan.xunlei.com",
            ),
            // 迅雷的登录态在 localStorage（credentials_<clientId>），不是 Cookie
            credentialIn = CredentialSource.LOCAL_STORAGE,
            validator = { token -> xunlei.fetchNickname(token) },
        ),
    )

    /** 视频平台的登录入口（只列需要登录的）。 */
    val video: List<LoginEntry> = listOf(
        LoginEntry(
            id = VideoPlatform.BILIBILI.name,
            displayName = VideoPlatform.BILIBILI.displayName,
            target = LoginTarget(
                displayName = VideoPlatform.BILIBILI.displayName,
                loginUrl = VideoPlatform.BILIBILI.loginUrl,
                cookieUrl = VideoPlatform.BILIBILI.cookieUrl,
            ),
            validator = { cookie -> VideoParsers.of(VideoPlatform.BILIBILI)?.validateCookie(cookie) },
        ),
        LoginEntry(
            id = VideoPlatform.XHS.name,
            displayName = VideoPlatform.XHS.displayName,
            target = LoginTarget(
                displayName = VideoPlatform.XHS.displayName,
                loginUrl = VideoPlatform.XHS.loginUrl,
                cookieUrl = VideoPlatform.XHS.cookieUrl,
                // 小红书的登录页是固定 440px 宽容器，手机 WebView 会把确认按钮裁掉
                viewportWidth = 1280,
            ),
            validator = { cookie -> VideoParsers.of(VideoPlatform.XHS)?.validateCookie(cookie) },
        ),
    )

    /** 按 id 找条目。 */
    fun of(id: String): LoginEntry? =
        (cloud + video).firstOrNull { it.id == id }

    /**
     * 判断 Cookie 是否「形态可疑」（可能已经是登录态）。
     *
     * ★ 只做**廉价**预检：绝不发网络请求，用于挡掉登录前的初始化中间态
     *   （小红书会自己种一个游客态 `web_session`，它只说明「有过会话」）。
     */
    fun looksLoggedIn(entry: LoginEntry, cookie: String): Boolean {
        if (cookie.isBlank()) return false
        return when (entry.id) {
            CloudPlatform.QUARK.name, CloudPlatform.UC.name -> quark.isValidCookie(cookie)
            CloudPlatform.PAN115.name -> Pan115Constants.hasLoginCookie(cookie)
            else -> true
        }
    }
}
