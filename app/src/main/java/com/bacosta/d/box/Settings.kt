package com.bacosta.d.box

import com.bacosta.d.box.core.BoxPaths
import com.bacosta.d.box.parse.cloud.Pan123Constants
import com.bacosta.d.box.parse.cloud.XunleiConstants

import android.content.Context
import com.bacosta.d.box.core.BoxBackup

enum class ThemeMode(val label: String) {
    System("跟随系统"),
    Light("浅色"),
    Dark("深色"),
}

/**
 * 轻量偏好存储。只用 SharedPreferences，读写在 UI 线程也是微秒级，
 * 所以这里不做异步包装。
 *
 * ★ 派生值（收藏、隐藏卡片、工具次数…）在内存里留一份缓存：
 *   这些值都是「一串分隔符 → 集合 / 列表」的解析，
 *   之前每次读都要重新切一次字符串、开一个新集合，
 *   而本机页与工具箱在组合期就反复读它们。
 *   现在解析一次就缓存住，写入时同步更新缓存。
 */
class BoxPrefs(context: Context) {

    private val appContext = context.applicationContext

    private val sp = context.applicationContext
        .getSharedPreferences("box_settings", Context.MODE_PRIVATE)

    fun exportBackup(): String {
        val values = LinkedHashMap<String, Any?>()
        sp.all.forEach { (key, value) -> values[key] = value }
        return BoxBackup.export(values)
    }

    fun importBackup(raw: String): Int {
        val values = BoxBackup.parse(raw) ?: return -1
        val edit = sp.edit()
        values.forEach { (key, value) ->
            when (value) {
                is String -> edit.putString(key, value)
                is Boolean -> edit.putBoolean(key, value)
                is Int -> edit.putInt(key, value)
                is Long -> edit.putLong(key, value)
            }
        }
        edit.apply()
        cache.clear()
        return values.size
    }

    /**
     * 进程内共享的解析缓存。
     *
     * 整个 App 只有 `box_settings` 这一个 SharedPreferences 在用（见下），
     * 而 [BoxPrefs] 在二十来处被各自 new 出来 —— 缓存必须挂在**存储**上，
     * 不能挂在实例上，否则每个实例都会各解析一次。
     */
    private val cache: PrefCache = synchronized(caches) {
        caches.getOrPut(appContext) { PrefCache() }
    }

    init {
        // 新增卡片默认收起：老版本里只存了 "cpu" 之类的隐藏表，升级后补一次新卡片 id。
        // 用独立标记保证只迁移一次，之后用户手动添加的新卡片不会被再次隐藏。
        if (!sp.getBoolean(KEY_HIDDEN_DEFAULTS_MIGRATED, false)) {
            val current = sp.getString(KEY_DASHBOARD_HIDDEN, DEFAULT_HIDDEN_DASHBOARD_CARDS)
                .orEmpty()
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toMutableSet()
            current.addAll(DEFAULT_HIDDEN_NEW_CARDS)
            sp.edit()
                .putString(KEY_DASHBOARD_HIDDEN, current.joinToString(","))
                .putBoolean(KEY_HIDDEN_DEFAULTS_MIGRATED, true)
                .apply()
            cache.hiddenCards = null
        }
    }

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
     * 存「隐藏」而不是「显示」；默认只显示每日必应 / 万能解析 / 状态 / 工具收藏 / 音乐，
     * 实时负载与新增卡片默认收起，用户可在编辑模式里按需添加。
     */
    var hiddenDashboardCards: Set<String>
        get() = cache.hiddenCards ?: sp.getString(KEY_DASHBOARD_HIDDEN, DEFAULT_HIDDEN_DASHBOARD_CARDS).orEmpty()
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
            .also { cache.hiddenCards = it }
        set(value) {
            sp.edit().putString(KEY_DASHBOARD_HIDDEN, value.joinToString(",")).apply()
            cache.hiddenCards = value
        }

    /**
     * 本机页卡片的显示顺序（卡片 id 列表）；不在表里的卡片按枚举默认顺序排在后面。
     *
     * 没排过顺序时用 [DEFAULT_DASHBOARD_ORDER]：每日必应 → 万能解析 → 状态 → 工具收藏 → 音乐。
     */
    var dashboardOrder: List<String>
        get() = cache.dashboardOrder ?: sp.getString("dashboard_order", DEFAULT_DASHBOARD_ORDER).orEmpty()
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { DEFAULT_DASHBOARD_ORDER.split(',') }
            .also { cache.dashboardOrder = it }
        set(value) {
            sp.edit().putString("dashboard_order", value.joinToString(",")).apply()
            cache.dashboardOrder = value
        }

    /** 是否开启后台剪贴板采集（需要 root 给 READ_CLIPBOARD appop）。 */
    var clipWatch: Boolean
        get() = sp.getBoolean("clip_watch", false)
        set(value) = sp.edit().putBoolean("clip_watch", value).apply()

    /** 剪贴板历史（最新的在前）；用 \u0001 分隔，避免条目里的换行破坏结构。 */
    var clipHistory: List<String>
        get() = cache.clipHistory ?: sp.getString("clip_history", "").orEmpty()
            .split('\u0001')
            .filter { it.isNotEmpty() }
            .also { cache.clipHistory = it }
        set(value) {
            val kept = value.take(50)
            sp.edit()
                .putString("clip_history", kept.joinToString("\u0001"))
                .apply()
            cache.clipHistory = kept
        }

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

    /** 下载器：单任务下载线程数（8–128，步进 8）。 */
    var downloadThreads: Int
        get() = normalizeDownloadThreads(sp.getInt("download_threads", 8))
        set(value) = sp.edit().putInt("download_threads", normalizeDownloadThreads(value)).apply()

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

    private fun normalizeDownloadThreads(value: Int): Int =
        (((value.coerceIn(8, 128) + 4) / 8) * 8).coerceIn(8, 128)

    /** 工具使用次数：key 是工具名，用来给工具箱排「常用在前」。 */
    fun toolOpens(): Map<String, Int> {
        cache.toolOpens?.let { return it }
        val raw = sp.getString("tool_opens", "").orEmpty()
        if (raw.isBlank()) {
            cache.toolOpens = emptyMap()
            return emptyMap()
        }
        return raw.split('\n').mapNotNull { line ->
            val name = line.substringBefore('=')
            val count = line.substringAfter('=', "").toIntOrNull()
            if (name.isBlank() || count == null) null else name to count
        }.toMap().also { cache.toolOpens = it }
    }

    /** 收藏的工具名（与工具箱卡片标题一致），收藏的工具排在工具箱最前。 */
    var favoriteTools: Set<String>
        get() = cache.favoriteTools ?: sp.getString("tool_favorites", DEFAULT_FAVORITE_TOOLS).orEmpty()
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
            .also { cache.favoriteTools = it }
        set(value) {
            sp.edit().putString("tool_favorites", value.joinToString("\n")).apply()
            cache.favoriteTools = value
        }

    /** 切换收藏；返回 true 表示这次是「加入收藏」。 */
    fun toggleFavoriteTool(name: String): Boolean {
        val current = favoriteTools.toMutableSet()
        val added = current.add(name)
        if (!added) current.remove(name)
        favoriteTools = current
        return added
    }

    /** 最近打开过的工具名，最新的在前，最多 8 个。 */
    var recentTools: List<String>
        get() = cache.recentTools ?: sp.getString("tool_recent", "").orEmpty()
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(8)
            .also { cache.recentTools = it }
        set(value) {
            val kept = value.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(8)
            sp.edit().putString("tool_recent", kept.joinToString("\n")).apply()
            cache.recentTools = kept
        }

    fun recordToolOpen(name: String) {
        val current = toolOpens().toMutableMap()
        current[name] = (current[name] ?: 0) + 1
        val recent = (listOf(name) + recentTools.filterNot { it == name }).take(8)
        sp.edit()
            .putString("tool_opens", current.entries.joinToString("\n") { "${it.key}=${it.value}" })
            .putString("tool_recent", recent.joinToString("\n"))
            .apply()
        cache.toolOpens = current
        cache.recentTools = recent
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
        get() = deviceId(KEY_PAN123_DEVICE_ID, 32) { Pan123Constants.newLoginUuid() }
        set(value) {
            sp.edit().putString(KEY_PAN123_DEVICE_ID, value).apply()
            cache.deviceIds[KEY_PAN123_DEVICE_ID] = value
        }

    /**
     * 迅雷的设备标识。
     *
     * 迅雷每个请求都要「access_token + 设备指纹 + captcha_token」三者同源，
     * 拿别处的设备号配这个 token 会被服务端直接拒。
     */
    var xunleiDeviceId: String
        get() = deviceId(KEY_XUNLEI_DEVICE_ID, 0) { XunleiConstants.newDeviceId() }
        set(value) {
            sp.edit().putString(KEY_XUNLEI_DEVICE_ID, value).apply()
            cache.deviceIds[KEY_XUNLEI_DEVICE_ID] = value
        }

    /**
     * 取（或首次生成）设备标识。
     *
     * 之前两个属性各自在 getter 里现写 `sp.edit().apply()`：属性 getter 可能被
     * 组合期读到，那就会在主线程上做一次磁盘写。现在第一次生成后**记在内存里**，
     * 后续读同一份，不再每次碰 SharedPreferences。
     *
     * @param length 期望长度；0 表示只要非空即可。
     */
    private fun deviceId(key: String, length: Int, generate: () -> String): String {
        cache.deviceIds[key]?.let { return it }
        val saved = sp.getString(key, "").orEmpty()
        val valid = if (length > 0) {
            saved.length == length && saved.all { it in "0123456789abcdefABCDEF" }
        } else {
            saved.isNotBlank()
        }
        if (valid) {
            cache.deviceIds[key] = saved
            return saved
        }
        val fresh = generate()
        sp.edit().putString(key, fresh).apply()
        cache.deviceIds[key] = fresh
        return fresh
    }

    /** 终端命令历史，换行分隔，只留最近 50 条。 */
    var terminalHistory: List<String>
        get() = cache.terminalHistory ?: sp.getString("terminal_history", "")
            .orEmpty()
            .split('\n')
            .filter { it.isNotBlank() }
            .also { cache.terminalHistory = it }
        set(value) {
            val kept = value.take(50)
            sp.edit().putString("terminal_history", kept.joinToString("\n")).apply()
            cache.terminalHistory = kept
        }

    /**
     * 派生值的进程内缓存。
     *
     * 每个字段都是「null = 还没缓存」：null 时回 SharedPreferences 读一次并填上。
     *
     * 字段标 `@Volatile`：剪贴板采集服务在后台线程写历史，
     * 页面在主线程读，两边要能看到对方的更新。
     */
    private class PrefCache {
        @Volatile var hiddenCards: Set<String>? = null
        @Volatile var dashboardOrder: List<String>? = null
        @Volatile var clipHistory: List<String>? = null
        @Volatile var toolOpens: Map<String, Int>? = null
        @Volatile var favoriteTools: Set<String>? = null
        @Volatile var recentTools: List<String>? = null
        @Volatile var terminalHistory: List<String>? = null

        /** 设备标识：键是 SharedPreferences 的键名。 */
        val deviceIds = java.util.concurrent.ConcurrentHashMap<String, String>()

        fun clear() {
            hiddenCards = null
            dashboardOrder = null
            clipHistory = null
            toolOpens = null
            favoriteTools = null
            recentTools = null
            terminalHistory = null
            deviceIds.clear()
        }
    }

    companion object {
        /** 默认输出根目录：所有工具产物都放在它下面。 */
        const val DEFAULT_OUTPUT_DIR = BoxPaths.DEFAULT_OUTPUT_DIR

        /**
         * 全进程一份的派生值缓存，按 Context 归类。
         *
         * 用 `WeakHashMap`：Context 是 applicationContext，不会被回收，
         * 但用弱引用是为了不把 Context 泄漏进静态表。
         */
        private val caches = java.util.WeakHashMap<Context, PrefCache>()

        private const val KEY_DASHBOARD_HIDDEN = "dashboard_hidden"
        private const val KEY_HIDDEN_DEFAULTS_MIGRATED = "dashboard_hidden_new_cards_migrated"
        private const val KEY_PAN123_DEVICE_ID = "pan123_device_id"
        private const val KEY_XUNLEI_DEVICE_ID = "xunlei_device_id"

        /** 面板页初始默认隐藏的卡片：实时负载与新增卡片默认收起。 */
        const val DEFAULT_HIDDEN_DASHBOARD_CARDS = "cpu,rss,notes,clip,privacy,automation"

        /** 本轮新增、默认不显示的卡片 id；老用户升级时一次性补进隐藏表。 */
        val DEFAULT_HIDDEN_NEW_CARDS = listOf("rss", "notes", "clip", "privacy", "automation")

        /** 面板页初始默认顺序：每日必应 → 万能解析 → 状态 → 工具收藏 → 音乐，其余新卡片排在后面。 */
        const val DEFAULT_DASHBOARD_ORDER =
            "bing,parse,status,favorites,music,rss,notes,clip,privacy,automation"

        /** 初始默认收藏的工具，避免首次进入时工具收藏卡空白。 */
        const val DEFAULT_FAVORITE_TOOLS = "应用商店\n小米主题\n云盘解析\n局域网会话"

        /** 旧版本分区提取的默认目录，读到就当作"没设置过"。 */
        private const val LEGACY_FLASH_DIR = "/sdcard/Download/box-images"
    }
}
