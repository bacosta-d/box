package com.bacosta.d.box

import com.bacosta.d.box.core.BoxPaths
import com.bacosta.d.box.parse.cloud.Pan123Constants
import com.bacosta.d.box.parse.cloud.XunleiConstants

import android.content.Context

enum class ThemeMode(val label: String) {
    System("跟随系统"),
    Light("浅色"),
    Dark("深色"),
}

/**
 * 轻量偏好存储。只用 SharedPreferences，读写在 UI 线程也是微秒级，
 * 所以这里不做异步包装。
 */
class BoxPrefs(context: Context) {

    private val appContext = context.applicationContext

    private val sp = context.applicationContext
        .getSharedPreferences("box_settings", Context.MODE_PRIVATE)

    var themeMode: ThemeMode
        get() = runCatching {
            ThemeMode.valueOf(sp.getString("theme", ThemeMode.System.name)!!)
        }.getOrDefault(ThemeMode.System)
        set(value) = sp.edit().putString("theme", value.name).apply()

    /** 默认色板：灰（PrismPalettes 里第 8 枚，index 7）。 */
    var paletteIndex: Int
        get() = sp.getInt("palette", 7)
        set(value) = sp.edit().putInt("palette", value).apply()

    var pureBlack: Boolean
        get() = sp.getBoolean("pure_black", false)
        set(value) = sp.edit().putBoolean("pure_black", value).apply()

    /** 主题色彩样式：0 鲜明 / 1 淡彩 / 2 柔和 / 3 单色（顺序同 PrismColorStyle）。 */
    var colorStyle: Int
        get() = sp.getInt("color_style", 3).coerceIn(0, 3)
        set(value) = sp.edit().putInt("color_style", value.coerceIn(0, 3)).apply()

    /** 自定义主题色（ARGB）；0 表示跟随预设色板。 */
    var customSeed: Int
        get() = sp.getInt("custom_seed", 0)
        set(value) = sp.edit().putInt("custom_seed", value).apply()

    /** 本机页卡片模式：0 标准 / 1 紧凑 / 2 分栏（顺序同 DashboardCardMode）。 */
    var dashboardCardMode: Int
        get() = sp.getInt("dashboard_card_mode", 0).coerceIn(0, 2)
        set(value) = sp.edit().putInt("dashboard_card_mode", value.coerceIn(0, 2)).apply()

    /**
     * 本机页隐藏掉的卡片 id（逗号分隔）。
     *
     * 存「隐藏」而不是「显示」；默认显示每日必应 / 万能解析 / 状态 / 工具收藏 / 音乐，
     * 只把实时负载收起来。
     */
    var hiddenDashboardCards: Set<String>
        get() = sp.getString("dashboard_hidden", DEFAULT_HIDDEN_DASHBOARD_CARDS).orEmpty()
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        set(value) = sp.edit().putString("dashboard_hidden", value.joinToString(",")).apply()

    /**
     * 本机页卡片的显示顺序（卡片 id 列表）；不在表里的卡片按枚举默认顺序排在后面。
     *
     * 没排过顺序时用 [DEFAULT_DASHBOARD_ORDER]：每日必应 → 万能解析 → 状态 → 工具收藏 → 音乐。
     */
    var dashboardOrder: List<String>
        get() = sp.getString("dashboard_order", DEFAULT_DASHBOARD_ORDER).orEmpty()
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { DEFAULT_DASHBOARD_ORDER.split(',') }
        set(value) = sp.edit().putString("dashboard_order", value.joinToString(",")).apply()

    /** 是否开启后台剪贴板采集（需要 root 给 READ_CLIPBOARD appop）。 */
    var clipWatch: Boolean
        get() = sp.getBoolean("clip_watch", false)
        set(value) = sp.edit().putBoolean("clip_watch", value).apply()

    /** 剪贴板历史（最新的在前）；用 \u0001 分隔，避免条目里的换行破坏结构。 */
    var clipHistory: List<String>
        get() = sp.getString("clip_history", "").orEmpty()
            .split('\u0001')
            .filter { it.isNotEmpty() }
        set(value) = sp.edit()
            .putString("clip_history", value.take(50).joinToString("\u0001"))
            .apply()

    /** 网络诊断里默认使用的 DNS；空串表示跟随系统解析。 */
    var defaultDns: String
        get() = sp.getString("default_dns", "").orEmpty()
        set(value) = sp.edit().putString("default_dns", value.trim()).apply()

    /** 上次成功检查更新的时间（毫秒时间戳），0 = 从没检查过。 */
    var lastUpdateCheckMs: Long
        get() = sp.getLong("last_update_check_ms", 0L)
        set(value) = sp.edit().putLong("last_update_check_ms", value).apply()

    /** 用户点过「以后」而暂不安装的版本；启动检查时不再提示这个版本。 */
    var ignoredUpdateVersion: String
        get() = sp.getString("ignored_update_version", "").orEmpty()
        set(value) = sp.edit().putString("ignored_update_version", value).apply()

    var glassDock: Boolean
        get() = sp.getBoolean("glass_dock", false)
        set(value) = sp.edit().putBoolean("glass_dock", value).apply()

    var showSystemLogs: Boolean
        get() = sp.getBoolean("show_system_logs", true)
        set(value) = sp.edit().putBoolean("show_system_logs", value).apply()

    /** 应用商店当前选的来源（AppSource.id）。 */
    var appStoreSource: String
        get() = sp.getString("app_store_source", AppSource.TENCENT.id) ?: AppSource.TENCENT.id
        set(value) = sp.edit().putString("app_store_source", value).apply()

    /** GitHub 商店翻译：服务商（GitHubStoreTranslate.Provider.id）。 */
    var translateProvider: String
        get() = sp.getString("translate_provider", GitHubStoreTranslate.Provider.DEEPSEEK.id)
            ?: GitHubStoreTranslate.Provider.DEEPSEEK.id
        set(value) = sp.edit().putString("translate_provider", value).apply()

    /** GitHub 商店翻译：API key，只存本机。 */
    var translateKey: String
        get() = sp.getString("translate_key", "") ?: ""
        set(value) = sp.edit().putString("translate_key", value).apply()

    /** GitHub 商店翻译：自定义 OpenAI 兼容端点。 */
    var translateEndpoint: String
        get() = sp.getString("translate_endpoint", "") ?: ""
        set(value) = sp.edit().putString("translate_endpoint", value).apply()

    /** GitHub 商店翻译：自定义模型名。 */
    var translateModel: String
        get() = sp.getString("translate_model", "") ?: ""
        set(value) = sp.edit().putString("translate_model", value).apply()

    /** 下载器：单任务下载线程数（1–16）。 */
    var downloadThreads: Int
        get() = sp.getInt("download_threads", 8).coerceIn(1, 16)
        set(value) = sp.edit().putInt("download_threads", value.coerceIn(1, 16)).apply()

    /** 下载器：分片大小（字节，1–64 MiB，步进 1 MiB）。 */
    var downloadChunkBytes: Long
        get() = sp.getLong("download_chunk_bytes", 4L * 1024 * 1024).coerceIn(
            1L * 1024 * 1024,
            64L * 1024 * 1024,
        )
        set(value) = sp.edit().putLong(
            "download_chunk_bytes",
            value.coerceIn(1L * 1024 * 1024, 64L * 1024 * 1024),
        ).apply()

    /** 工具使用次数：key 是工具名，用来给工具箱排「常用在前」。 */
    fun toolOpens(): Map<String, Int> {
        val raw = sp.getString("tool_opens", "").orEmpty()
        if (raw.isBlank()) return emptyMap()
        return raw.split('\n').mapNotNull { line ->
            val name = line.substringBefore('=')
            val count = line.substringAfter('=', "").toIntOrNull()
            if (name.isBlank() || count == null) null else name to count
        }.toMap()
    }

    /** 收藏的工具名（与工具箱卡片标题一致），收藏的工具排在工具箱最前。 */
    var favoriteTools: Set<String>
        get() = sp.getString("tool_favorites", DEFAULT_FAVORITE_TOOLS).orEmpty()
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        set(value) = sp.edit().putString("tool_favorites", value.joinToString("\n")).apply()

    /** 切换收藏；返回 true 表示这次是「加入收藏」。 */
    fun toggleFavoriteTool(name: String): Boolean {
        val current = favoriteTools.toMutableSet()
        val added = current.add(name)
        if (!added) current.remove(name)
        favoriteTools = current
        return added
    }

    fun recordToolOpen(name: String) {
        val current = toolOpens().toMutableMap()
        current[name] = (current[name] ?: 0) + 1
        sp.edit()
            .putString("tool_opens", current.entries.joinToString("\n") { "${it.key}=${it.value}" })
            .apply()
    }

    /** 所有工具共用的输出根目录（设置里可改）。 */
    var outputDir: String
        get() = BoxPaths.outputRoot(appContext)
        set(value) {
            val next = value.trim().trimEnd('/')
            sp.edit()
                .putString("output_dir", if (next.startsWith("/") && next.length > 1) next else BoxPaths.DEFAULT_OUTPUT_DIR)
                .apply()
        }

    /** 统一输出路径下的子目录，例如 outputSub("bootanim")。 */
    fun outputSub(name: String): String = BoxPaths.sub(appContext, name)

    /** 分区提取的保存目录；没单独设过就跟随统一输出路径的 images 子目录。 */
    var flashDestDir: String
        get() {
            val saved = sp.getString("flash_dest_dir", "")?.trim().orEmpty()
            return if (saved.startsWith("/") && saved != LEGACY_FLASH_DIR) {
                BoxPaths.canonicalize(saved)
            } else {
                outputSub("images")
            }
        }
        set(value) {
            val raw = value.trim()
            sp.edit()
                .putString("flash_dest_dir", if (raw.isBlank()) "" else BoxPaths.canonicalize(raw))
                .apply()
        }

    /**
     * 解析工具各平台的 Cookie。
     *
     * 夸克 / UC 用于绕开游客直链的大小上限，小红书 / B 站用于拿高清内容。
     * key 是平台名（QUARK / UC / BILIBILI / XHS …）。
     */
    fun parseCookie(platform: String): String =
        sp.getString("parse_cookie_$platform", "").orEmpty()

    /** 保存某平台的 Cookie。 */
    fun setParseCookie(platform: String, cookie: String) {
        sp.edit().putString("parse_cookie_$platform", cookie.trim()).apply()
    }

    /**
     * 123 云盘的设备标识（`loginuuid`，32 位十六进制）。
     *
     * 123 把它当设备指纹做风控，**必须长期稳定** —— 每次启动都换一个会被当成新设备，
     * 登录更容易被要求过验证。生成一次即长期复用。
     */
    var pan123DeviceId: String
        get() {
            val saved = sp.getString("pan123_device_id", "").orEmpty()
            if (saved.length == 32 && saved.all { it in "0123456789abcdefABCDEF" }) return saved
            val fresh = Pan123Constants.newLoginUuid()
            sp.edit().putString("pan123_device_id", fresh).apply()
            return fresh
        }
        set(value) {
            sp.edit().putString("pan123_device_id", value).apply()
        }

    /**
     * 迅雷的设备标识。
     *
     * 迅雷每个请求都要「access_token + 设备指纹 + captcha_token」三者同源，
     * 拿别处的设备号配这个 token 会被服务端直接拒。
     */
    var xunleiDeviceId: String
        get() {
            val saved = sp.getString("xunlei_device_id", "").orEmpty()
            if (saved.isNotBlank()) return saved
            val fresh = XunleiConstants.newDeviceId()
            sp.edit().putString("xunlei_device_id", fresh).apply()
            return fresh
        }
        set(value) {
            sp.edit().putString("xunlei_device_id", value).apply()
        }

    /** 终端命令历史，换行分隔，只留最近 50 条。 */
    var terminalHistory: List<String>        get() = sp.getString("terminal_history", "")
            .orEmpty()
            .split('\n')
            .filter { it.isNotBlank() }
        set(value) = sp.edit()
            .putString("terminal_history", value.take(50).joinToString("\n"))
            .apply()

    companion object {
        /** 默认输出根目录：所有工具产物都放在它下面。 */
        const val DEFAULT_OUTPUT_DIR = BoxPaths.DEFAULT_OUTPUT_DIR

        /** 面板页初始默认隐藏的卡片：只收起实时负载，其余五张默认显示。 */
        const val DEFAULT_HIDDEN_DASHBOARD_CARDS = "cpu"

        /** 面板页初始默认顺序：每日必应 → 万能解析 → 状态 → 工具收藏 → 音乐。 */
        const val DEFAULT_DASHBOARD_ORDER = "bing,parse,status,favorites,music"

        /** 初始默认收藏的工具，避免首次进入时工具收藏卡空白。 */
        const val DEFAULT_FAVORITE_TOOLS = "应用商店\n小米主题\n云盘解析\n局域网会话"

        /** 旧版本分区提取的默认目录，读到就当作"没设置过"。 */
        private const val LEGACY_FLASH_DIR = "/sdcard/Download/box-images"
    }
}
