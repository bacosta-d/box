/*
 * box 解析层 —— 云盘分享链接识别。
 *
 * 移植自 YunX（云析）https://github.com/CYQawa/YunX
 * Copyright (C) 2026 CYQawa
 *
 * 本程序是自由软件：你可以按 GNU Affero 通用公共许可证第 3 版重新分发和/或修改它。
 *
 * 与 YunX 的 data/network/ShareLinkParser.kt 同源，只保留 box 支持的四个平台
 * （夸克 / UC / 蓝奏云 / 蓝奏优享），并去掉了 R.string 依赖。
 */
package com.bacosta.d.box.parse.cloud

import com.bacosta.d.box.parse.CloudPlatform
import com.bacosta.d.box.parse.ParsedShare

/**
 * 从分享链接或整段分享文案中提取 share_id 与提取码。
 *
 * 只在**链接**上做平台匹配，提取码可以来自链接参数或文案里的「提取码：xxxx」。
 */
object ShareLinkParser {

    private val urlRegex = Regex("""https?://[^\s]+""")

    private val quarkShareIdRegex = Regex("""pan\.quark\.cn/s/([A-Za-z0-9]+)""", RegexOption.IGNORE_CASE)
    private val ucShareIdRegex = Regex("""drive\.uc\.cn/s/([A-Za-z0-9]+)""", RegexOption.IGNORE_CASE)

    // 迅雷分享链接：https://pan.xunlei.com/s/<id>（提取码在 ?pwd= 或文案里）
    private val xunleiShareIdRegex = Regex("""pan\.xunlei\.com/s/([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE)

    // 百度分享链接：https://pan.baidu.com/s/1xxxxx?pwd=xxxx（surl 不含开头的 1）
    private val baiduShareIdRegex = Regex("""pan\.baidu\.com/s/(1[A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE)

    // 139（和彩云）：https://yun.139.com/shareweb/#/w/i/<linkID>
    private val c139ShareIdRegex =
        Regex("""yun\.139\.com/shareweb/.*?/w/i/([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE)

    // 123 云盘：https://www.123pan.com/s/<ShareKey>、share.123pan.cn/123pan/<ShareKey>
    private val pan123ShareIdRegex =
        Regex("""123(?:865|pan)\.(?:com|cn)/s/([A-Za-z0-9]+-[A-Za-z0-9]+)""", RegexOption.IGNORE_CASE)
    private val pan123ShareSubRegex =
        Regex("""share\.123pan\.cn/123pan/([A-Za-z0-9-]+)""", RegexOption.IGNORE_CASE)

    // 115 网盘：https://115.com/s/<share_code>（sw 开头）；口令形式 <code>-<提取码>
    private val pan115ShareIdRegex = Regex("""115(?:cdn|rc)?\.com/s/(sw[A-Za-z0-9]+)""", RegexOption.IGNORE_CASE)
    private val pan115CommandRegex =
        Regex("""115(?:cdn|rc)?\.com/(sw[A-Za-z0-9]{8,})-([A-Za-z0-9]{4,8})""", RegexOption.IGNORE_CASE)
    private val pwdIn115UrlRegex = Regex("""[?&]password=([A-Za-z0-9]+)""")

    // 光鸭云盘：https://www.guangyapan.com/s/<shareId>
    private val guangyaShareIdRegex =
        Regex("""guangyapan\.com/s/([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE)

    // 蓝奏云优享版：域名 ilanzou.com，路径 /s/<id>。先于蓝奏云判断，避免混淆。
    private val ilanzouShareIdRegex =
        Regex("""(?:^|[/.])ilanzou\.(?:com|net|org|cn)/s/([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE)

    // 蓝奏云：域名族 lanzou*、lan[zs]o[ux]、lanzn，后缀 com/net/org/cn；
    // shareId 为路径末段（i... 文件 / b... 文件夹）。
    // 前置边界 (?:^|[/.]) 用于带子域的域名（如 wwx.lanzoui.com）。
    private val lanzouShareIdRegex = Regex(
        """(?:^|[/.])(?:lanzou[a-z0-9-]*|lan[zs]o[ux]|lanzn)\.(?:com|net|org|cn)/([A-Za-z0-9]+)""",
        RegexOption.IGNORE_CASE,
    )

    private val pwdInUrlRegex = Regex("""[?&]pwd=([A-Za-z0-9]+)""")
    private val pwdInLanzouUrlRegex =
        Regex("""[?&](?:pwd|pass|passcode|password)=([A-Za-z0-9]+)""", RegexOption.IGNORE_CASE)
    private val pwdInTextRegex = Regex("""(?:提取码|访问码|密码)[：:]\s*([A-Za-z0-9]{4,8})""")

    /** 识别文本里的云盘分享链接；识别不到返回 null。 */
    fun parse(text: String): ParsedShare? {
        val url = urlRegex.find(text.trim())?.value
            ?.trimEnd('。', '，', ',', '；', ';', ')', ']', '}', '"', '\'')
            ?: return null

        quarkShareIdRegex.find(url)?.groupValues?.getOrNull(1)?.let { sid ->
            val pwd = pwdInUrlRegex.find(url)?.groupValues?.getOrNull(1)
                ?: pwdInTextRegex.find(text)?.groupValues?.getOrNull(1)
            return ParsedShare(sid, pwd, CloudPlatform.QUARK, url)
        }

        ucShareIdRegex.find(url)?.groupValues?.getOrNull(1)?.let { sid ->
            val pwd = pwdInUrlRegex.find(url)?.groupValues?.getOrNull(1)
                ?: pwdInTextRegex.find(text)?.groupValues?.getOrNull(1)
            return ParsedShare(sid, pwd, CloudPlatform.UC, url)
        }

        // 蓝奏云优享版先于蓝奏云判断：否则 www.ilanzou.com 里的 lanzou.com 会被当成蓝奏云。
        ilanzouShareIdRegex.find(url)?.groupValues?.getOrNull(1)?.let { sid ->
            val pwd = pwdInLanzouUrlRegex.find(url)?.groupValues?.getOrNull(1)
                ?: pwdInTextRegex.find(text)?.groupValues?.getOrNull(1)
            return ParsedShare(sid, pwd, CloudPlatform.ILANZOU, url)
        }

        lanzouShareIdRegex.find(url)?.groupValues?.getOrNull(1)?.let { sid ->
            val pwd = pwdInLanzouUrlRegex.find(url)?.groupValues?.getOrNull(1)
                ?: pwdInTextRegex.find(text)?.groupValues?.getOrNull(1)
            return ParsedShare(sid, pwd, CloudPlatform.LANZOU, url)
        }

        xunleiShareIdRegex.find(url)?.groupValues?.getOrNull(1)?.let { sid ->
            val pwd = pwdInUrlRegex.find(url)?.groupValues?.getOrNull(1)
                ?: pwdInTextRegex.find(text)?.groupValues?.getOrNull(1)
            return ParsedShare(sid, pwd, CloudPlatform.XUNLEI, url)
        }

        baiduShareIdRegex.find(url)?.groupValues?.getOrNull(1)?.let { sid ->
            // 百度 surl 不包含开头的 "1"（verify/list 接口用 1 后面的部分）
            val surl = sid.removePrefix("1")
            val pwd = pwdInUrlRegex.find(url)?.groupValues?.getOrNull(1)
                ?: pwdInTextRegex.find(text)?.groupValues?.getOrNull(1)
            return ParsedShare(surl, pwd, CloudPlatform.BAIDU, url)
        }

        c139ShareIdRegex.find(url)?.groupValues?.getOrNull(1)?.let { sid ->
            val pwd = pwdInUrlRegex.find(url)?.groupValues?.getOrNull(1)
                ?: pwdInTextRegex.find(text)?.groupValues?.getOrNull(1)
            return ParsedShare(sid, pwd, CloudPlatform.C139, url)
        }

        pan123ShareIdRegex.find(url)?.groupValues?.getOrNull(1)?.let { sid ->
            val pwd = pwdInUrlRegex.find(url)?.groupValues?.getOrNull(1)
                ?: pwdInTextRegex.find(text)?.groupValues?.getOrNull(1)
            return ParsedShare(sid, pwd, CloudPlatform.PAN123, url)
        }
        pan123ShareSubRegex.find(url)?.groupValues?.getOrNull(1)?.let { sid ->
            val pwd = pwdInUrlRegex.find(url)?.groupValues?.getOrNull(1)
                ?: pwdInTextRegex.find(text)?.groupValues?.getOrNull(1)
            return ParsedShare(sid, pwd, CloudPlatform.PAN123, url)
        }

        pan115ShareIdRegex.find(url)?.groupValues?.getOrNull(1)?.let { sid ->
            val pwd = pwdIn115UrlRegex.find(url)?.groupValues?.getOrNull(1)
                ?: pwdInTextRegex.find(text)?.groupValues?.getOrNull(1)
            return ParsedShare(sid, pwd, CloudPlatform.PAN115, url)
        }
        // 115 口令形式：https://115.com/sws8lxs36jf-n307/
        pan115CommandRegex.find(url)?.let { match ->
            return ParsedShare(
                shareId = match.groupValues[1],
                pwd = match.groupValues[2],
                platform = CloudPlatform.PAN115,
                url = url,
            )
        }

        guangyaShareIdRegex.find(url)?.groupValues?.getOrNull(1)?.let { sid ->
            val pwd = pwdInUrlRegex.find(url)?.groupValues?.getOrNull(1)
                ?: pwdInTextRegex.find(text)?.groupValues?.getOrNull(1)
            return ParsedShare(sid, pwd, CloudPlatform.GUANGYA, url)
        }

        return null
    }
}
