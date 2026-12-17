package com.bacosta.d.box

object Catalog {

    const val SHOW_LAUNCHER_AND_IME = false

    const val DEFAULT = "android.intent.category.DEFAULT"
    const val OPENABLE = "android.intent.category.OPENABLE"
    const val HOME = "android.intent.category.HOME"
    const val LAUNCHER = "android.intent.category.LAUNCHER"

    const val A_VIEW = "android.intent.action.VIEW"
    const val A_GET_CONTENT = "android.intent.action.GET_CONTENT"
    const val A_OPEN_DOCUMENT = "android.intent.action.OPEN_DOCUMENT"
    const val A_OPEN_TREE = "android.intent.action.OPEN_DOCUMENT_TREE"
    const val A_CREATE_DOCUMENT = "android.intent.action.CREATE_DOCUMENT"
    const val A_VIEW_DOWNLOADS = "android.intent.action.VIEW_DOWNLOADS"
    const val A_SEND = "android.intent.action.SEND"
    const val A_SENDTO = "android.intent.action.SENDTO"
    const val A_DIAL = "android.intent.action.DIAL"
    const val A_CALL = "android.intent.action.CALL"
    const val A_ASSIST = "android.intent.action.ASSIST"
    const val A_EMERGENCY = "android.intent.action.EMERGENCY_ASSIST"
    const val A_IMAGE_CAPTURE = "android.media.action.IMAGE_CAPTURE"
    const val A_MAIN = "android.intent.action.MAIN"
    const val A_CREATE_NOTE = "android.intent.action.CREATE_NOTE"

    data class RuleCategory(
        val key: String,
        val title: String,
        val desc: String,
        val action: String,
        val type: String? = null,
        val data: String? = null,
        val schemes: List<String> = emptyList(),
        val categories: List<String> = listOf(DEFAULT),
    )

    data class RoleCategory(
        val key: String,
        val role: String,
        val title: String,
        val desc: String,
        val action: String? = null,
        val type: String? = null,
        val data: String? = null,
        val categories: List<String> = listOf(DEFAULT),
        /** 系统角色探测不在列表里时仍显示（桌面是首选 Activity，部分机型不算 role）。 */
        val alwaysShow: Boolean = false,
    )

    const val LAUNCHER_KEY = "launcher"

    private val allRoles: List<RoleCategory> = listOf(
        RoleCategory(
            key = "home",
            role = "android.app.role.HOME",
            title = "桌面",
            desc = "按 Home 键回到的主屏幕",
            action = A_MAIN,
            categories = listOf(HOME, DEFAULT),
            alwaysShow = true,
        ),
        RoleCategory(
            key = "browser",
            role = "android.app.role.BROWSER",
            title = "浏览器",
            desc = "打开所有网页链接的归属",
            action = A_VIEW,
            data = "https://example.com",
        ),
        RoleCategory(
            key = "dialer",
            role = "android.app.role.DIALER",
            title = "电话",
            desc = "拨号与通话界面",
            action = A_DIAL,
        ),
        RoleCategory(
            key = "sms",
            role = "android.app.role.SMS",
            title = "短信",
            desc = "收发短信与验证码",
            action = A_SENDTO,
            data = "smsto:10086",
        ),
        RoleCategory(
            key = "assistant",
            role = "android.app.role.ASSISTANT",
            title = "数字助手",
            desc = "长按电源键 / 手势唤起",
            action = A_ASSIST,
        ),
        RoleCategory(
            key = "emergency",
            role = "android.app.role.EMERGENCY",
            title = "紧急求助",
            desc = "锁屏紧急呼叫按钮",
            action = A_EMERGENCY,
        ),
        RoleCategory(
            key = "call_redirection",
            role = "android.app.role.CALL_REDIRECTION",
            title = "通话转接",
            desc = "通话中的转接服务",
            action = A_CALL,
        ),
        RoleCategory(
            key = "contacts",
            role = "android.app.role.SYSTEM_CONTACTS",
            title = "联系人",
            desc = "通话记录与联系人数据来源",
            action = A_VIEW,
            type = "vnd.android.cursor.dir/contact",
        ),
        RoleCategory(
            key = "doc_manager",
            role = "android.app.role.SYSTEM_DOCUMENT_MANAGER",
            title = "文件管理器（系统角色）",
            desc = "Android 16+ 的「默认文档管理」角色",
        ),
        RoleCategory(
            key = "gallery",
            role = "android.app.role.SYSTEM_GALLERY",
            title = "图库（系统角色）",
            desc = "系统「默认图库」角色",
        ),
    )

    private val allRules: List<RuleCategory> = listOf(
        RuleCategory(
            key = "install",
            title = "安装器",
            desc = "点开 APK 安装包时（请求自带文件路径）",
            action = A_VIEW,
            type = "application/vnd.android.package-archive",
            data = "file:///sdcard/Download/test.apk",
            schemes = listOf("file", "content"),
        ),
        RuleCategory(
            key = "download",
            title = "下载器",
            desc = "系统下载管理入口（VIEW_DOWNLOADS）",
            action = A_VIEW_DOWNLOADS,
        ),
        RuleCategory(
            key = "pick",
            title = "文件管理器 · 选择文件",
            desc = "应用里点「选择文件 / 上传附件」时",
            action = A_GET_CONTENT,
            type = "*/*",
            categories = listOf(DEFAULT, OPENABLE),
        ),
        RuleCategory(
            key = "open_doc",
            title = "文件管理器 · 打开文档",
            desc = "ACTION_OPEN_DOCUMENT 选择文档",
            action = A_OPEN_DOCUMENT,
            type = "*/*",
            categories = listOf(DEFAULT, OPENABLE),
        ),
        RuleCategory(
            key = "open_tree",
            title = "文件夹选择器",
            desc = "选择整个目录（如备份目录）",
            action = A_OPEN_TREE,
        ),
        RuleCategory(
            key = "create_doc",
            title = "新建 / 保存文件",
            desc = "另存为、导出时选择位置",
            action = A_CREATE_DOCUMENT,
            type = "*/*",
        ),
        RuleCategory(
            key = "image",
            title = "图片查看器",
            desc = "打开任意图片",
            action = A_VIEW,
            type = "image/*",
        ),
        RuleCategory(
            key = "video",
            title = "视频播放器",
            desc = "打开任意视频",
            action = A_VIEW,
            type = "video/*",
        ),
        RuleCategory(
            key = "audio",
            title = "音乐播放器",
            desc = "打开任意音频",
            action = A_VIEW,
            type = "audio/*",
        ),
        RuleCategory(
            key = "pdf",
            title = "PDF 阅读器",
            desc = "打开 PDF 文件",
            action = A_VIEW,
            type = "application/pdf",
        ),
        RuleCategory(
            key = "archive",
            title = "压缩包",
            desc = "打开 zip 压缩文件",
            action = A_VIEW,
            type = "application/zip",
        ),
        RuleCategory(
            key = "text",
            title = "文本文件",
            desc = "打开 txt 等纯文本",
            action = A_VIEW,
            type = "text/plain",
        ),
        RuleCategory(
            key = "web",
            title = "网页链接",
            desc = "在别的应用里打开 http/https 链接",
            action = A_VIEW,
            data = "https://example.com",
            schemes = listOf("http", "https"),
        ),
        RuleCategory(
            key = "mail",
            title = "邮件",
            desc = "点 mailto: 邮箱地址时",
            action = A_SENDTO,
            data = "mailto:hi@example.com",
            schemes = listOf("mailto"),
        ),
        RuleCategory(
            key = "map",
            title = "地图",
            desc = "打开 geo: 地理位置",
            action = A_VIEW,
            data = "geo:39.90,116.40",
            schemes = listOf("geo"),
        ),
        RuleCategory(
            key = "create_note",
            title = "新建笔记",
            desc = "其他应用 / 快捷方式「新建笔记」时（需笔记应用声明）",
            action = A_CREATE_NOTE,
            type = "text/plain",
        ),
        RuleCategory(
            key = "camera",
            title = "相机",
            desc = "其他应用调用拍照",
            action = A_IMAGE_CAPTURE,
        ),
        RuleCategory(
            key = "share_text",
            title = "分享 · 文本",
            desc = "分享文字内容时",
            action = A_SEND,
            type = "text/plain",
        ),
        RuleCategory(
            key = "share_image",
            title = "分享 · 图片",
            desc = "分享图片时",
            action = A_SEND,
            type = "image/*",
        ),
        RuleCategory(
            key = "share_file",
            title = "分享 · 任意文件",
            desc = "分享文件时",
            action = A_SEND,
            type = "*/*",
        ),
    )

    val roles: List<RoleCategory> = allRoles

    val rules: List<RuleCategory> = allRules

    /** 系统会把通配类型存成 "image" / "*" 这种形式，这里做归一化比较 */
    private fun typeMatches(want: String, got: String): Boolean {
        val w = want.lowercase().trim()
        val g = got.lowercase().trim()
        if (w == g) return true
        return w.removeSuffix("/*") == g.removeSuffix("/*")
    }

    fun matchRecord(record: PrefRecord, rule: RuleCategory): Boolean {
        if (record.action != rule.action) return false
        val wantType = rule.type
        if (wantType == null) {
            if (record.types.isNotEmpty()) return false
        } else {
            if (!record.types.any { typeMatches(wantType, it) }) return false
        }
        if (rule.schemes.isNotEmpty()) {
            if (record.schemes.isEmpty()) return false
            if (record.schemes.none { s -> rule.schemes.any { it.equals(s, true) } }) return false
        } else if (record.schemes.isNotEmpty()) {
            return false
        }
        return true
    }

    fun currentFor(records: List<PrefRecord>, rule: RuleCategory): PrefRecord? =
        records.firstOrNull { matchRecord(it, rule) }
}
