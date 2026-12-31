package com.bacosta.d.box

import android.provider.Settings
import com.bacosta.d.box.core.BoxShell
import com.bacosta.d.box.ghost.domain.NetworkMask

/** `TelephonyManager.NETWORK_TYPE_NR` —— allowed network types 位掩码里的第 20 位。 */
private const val NETWORK_TYPE_NR = 20

/** 5G 开关的 key；它不是 settings 项，走 `cmd phone`，单独一个常量。 */
private const val FIVE_G_KEY = "five_g"

/** 5G 开关作用的主卡卡槽。 */
private const val FIVE_G_SLOT = 0

/**
 * 一个快捷开关项：叫什么、图标是什么、怎么读写。
 *
 * 工具页（列表 + 开关行）与面板卡（图标网格）共用这一份，
 * 两边看到的开关完全一致，不会各写一套。
 */
data class QuickToggleSpec(
    val key: String,
    /** 显示名。 */
    val title: String,
    /** Lucide 图标名；面板卡的图标网格用。 */
    val icon: String,
    /** 行内的补充说明；为空就不出副标题，说明放帮助里。 */
    val subtitle: String = "",
    /** 常规开关读写的 settings 命名空间；5G 项为 null。 */
    val namespace: String?,
    val settingsKey: String?,
    /** 写入「开」时用的值；5G 项为 null。 */
    val onValue: String?,
    /** 写入「关」时用的值；5G 项为 null。 */
    val offValue: String?,
    /**
     * 读到的值是否代表「开」。
     *
     * 默认按等于 [onValue] 判断；常亮这种「非 0 即开」的键要自己给判据
     * （`stay_on_while_plugged_in` 是位掩码，可能是 7 / 15 等值）。
     */
    val isOn: ((String) -> Boolean)? = null,
    /**
     * 长按这个开关时打开的系统设置落点。
     *
     * null 表示没有对应的系统页（如 5G 只能靠命令行改），
     * 长按时不跳转，只提示一句。
     */
    val target: QuickToggleTarget? = null,
)

/**
 * 快捷开关的开关项定义与读写。
 *
 * 两种实现：
 * - 常规项：`settings get/put` 读写一个 1/0 的键。
 * - 5G：走 `cmd phone set-allowed-network-types-for-users`，
 *   按 allowed 网络类型位掩码里的 NR 位判断开/关。
 *
 * 状态按「读一次 → 展示 → 写后回读」处理；写失败会提示原因，
 * 不缓存「以为成功」的状态。
 */
object QuickToggles {

    /** 开发者选项页：USB 调试、开发者选项、USB 调试通知都在这里。 */
    private val DEV_SETTINGS = QuickToggleTarget.Actions(
        listOf(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
    )

    /** 全部开关项，顺序即展示顺序。 */
    val specs: List<QuickToggleSpec> = listOf(
        QuickToggleSpec(
            "adb", "USB 调试", "usb", "改完需重新插拔数据线",
            "global", "adb_enabled", "1", "0",
            // USB 调试在开发者选项页里，和开发者选项同一处。
            target = DEV_SETTINGS,
        ),
        QuickToggleSpec(
            "dev_options", "开发者选项", "code", "",
            "global", "development_settings_enabled", "1", "0",
            target = DEV_SETTINGS,
        ),
        QuickToggleSpec(
            "wireless_debug", "无线调试", "wifi", "需要 Android 11 以上",
            "global", "adb_wifi_enabled", "1", "0",
            // 无线调试在开发者选项下的二级页；没有这一页就退回开发者选项页。
            target = QuickToggleTarget.SubPage(
                fragment = "com.android.settings.development.AdbWirelessDebuggingFragment",
                fallback = DEV_SETTINGS,
            ),
        ),
        QuickToggleSpec(
            "usb_config", "USB 调试通知", "bell", "",
            "global", "adb_notify", "1", "0",
            // 「USB 调试通知」是 AOSP 开发者选项里的一项，落在开发者选项页。
            target = DEV_SETTINGS,
        ),
        QuickToggleSpec(
            FIVE_G_KEY, "5G 网络", "signal", "只改主卡的 5G 开关",
            null, null, null, null,
            // 5G 开关在「移动网络」页里；系统没有单独的 5G 页，落到移动网络。
            target = QuickToggleTarget.Actions(
                listOf(
                    Settings.ACTION_NETWORK_OPERATOR_SETTINGS,
                    Settings.ACTION_DATA_ROAMING_SETTINGS,
                ),
            ),
        ),
        QuickToggleSpec(
            "stay_on", "屏幕常亮", "sun", "充电时保持屏幕不熄",
            "global", "stay_on_while_plugged_in", "7", "0",
            // 位掩码：非 0 即为已开启（与 vivo 工具箱同一口径）
            isOn = { it.isNotEmpty() && it != "0" && it != "null" },
            // 「充电时屏幕不休眠」在锁屏页里。
            target = QuickToggleTarget.Actions(
                listOf(
                    "android.settings.LOCK_SCREEN_SETTINGS",
                    Settings.ACTION_DISPLAY_SETTINGS,
                ),
            ),
        ),
    )

    /**
     * 批量读取所有开关状态，一次 root 调用，避免多次授权往返。
     *
     * 读不到的项目不出现在 [states] 里（调用方据此显示为未知而不是「关」）。
     */
    fun readAll(): Map<String, Boolean> = read().states

    /** 批量读取的结果：[states] 是读到的开关状态，[error] 是读不到的原因。 */
    data class ReadResult(
        val states: Map<String, Boolean>,
        /** 读取失败的原因；null 表示读到了。 */
        val error: String? = null,
    )

    /** 批量读取所有开关状态，并回报失败原因。 */
    fun read(): ReadResult {
        val script = buildString {
            specs.forEach { spec ->
                if (spec.namespace != null) {
                    append("echo \"${spec.key}=\$(settings get ${spec.namespace} ${spec.settingsKey} 2>/dev/null | tr -d ' ')\"; ")
                }
            }
            // 5G：allowed 网络类型里的 NR 位决定开/关（作用在主卡 slot 0）
            append("echo \"${FIVE_G_KEY}=\$(cmd phone get-allowed-network-types-for-users -s 0 2>/dev/null)\"; ")
        }
        val out = Root.exec(script, 15_000)
        val map = HashMap<String, Boolean>()
        var matched = false
        out.lineSequence().forEach { line ->
            val idx = line.indexOf('=')
            if (idx <= 0) return@forEach
            val key = line.substring(0, idx).trim()
            val value = line.substring(idx + 1).trim()
            val spec = specs.firstOrNull { it.key == key } ?: return@forEach
            matched = true
            map[key] = when {
                spec.namespace != null -> spec.isOn?.invoke(value) ?: (value == spec.onValue)
                // 5G：输出是制式名列表（`...|NR`）或二进制掩码，两种都按 NR 位判断
                else -> NetworkMask.parse(value)
                    ?.let { NetworkMask.toTypes(it).contains(NETWORK_TYPE_NR) } == true
            }
        }
        if (matched) return ReadResult(map)
        // 一项都没匹配上：要么没拿到 root，要么这台机器不支持这些开关。
        return ReadResult(emptyMap(), Root.lastError ?: "读不到开关状态，需要 root 权限")
    }

    /** 写单个开关并回读确认；成功返回 null，失败返回可读原因。 */
    fun writeOne(spec: QuickToggleSpec, next: Boolean): String? {
        if (spec.namespace == null) return writeFiveG(next)
        val value = if (next) spec.onValue!! else spec.offValue!!
        val result = BoxShell.exec("settings put ${spec.namespace} ${spec.settingsKey} $value", 10_000)
        if (!result.ok) {
            return "写入失败：${result.error ?: result.output.trim().take(120).ifEmpty { "退出码 ${result.exitCode}" }}"
        }
        // 回读确认（有些 ROM 会拒绝写开发者选项）
        val check = BoxShell.exec(
            "settings get ${spec.namespace} ${spec.settingsKey} 2>/dev/null | tr -d ' '",
            8_000,
        ).output.trim()
        val ok = check == value
        return if (ok) null else "写入后回读不一致（当前值：$check），系统可能限制了该开关"
    }

    /**
     * 5G 开关：改 allowed network types 位掩码里的 NR 位。
     *
     * HyperOS 上 `settings put global preferred_network_mode` 与 `fiveg_user_enable`
     * 都不改射频（前者是 no-op，后者只是系统 UI 的状态键），真正生效的是
     * `cmd phone set-allowed-network-types-for-users`。
     *
     * 位序按 `cmd phone` 自带的帮助：第 n 位对应 `TelephonyManager.NETWORK_TYPE_*` 的第 n 项，
     * NR 是第 20 位，所以 NR only 是 `10000000000000000000`。
     */
    private fun writeFiveG(next: Boolean): String? {
        // 先读当前掩码，保留用户已有的其它限制，只增删 NR 位
        val current = BoxShell.exec(
            "cmd phone get-allowed-network-types-for-users -s $FIVE_G_SLOT 2>/dev/null",
            10_000,
        ).output.trim()
        // 读回来的可能是制式名列表，也可能是二进制掩码，parse 两种都能吃
        val types = NetworkMask.parse(current)?.let { NetworkMask.toTypes(it) }
            ?: NetworkMask.toTypes(NetworkMask.FALLBACK_ALL)
        if (types.isEmpty()) return "读取当前网络类型失败：${current.take(80)}"

        val nextTypes = if (next) types + NETWORK_TYPE_NR else types - NETWORK_TYPE_NR
        val mask = NetworkMask.fromTypes(nextTypes)
        val result = BoxShell.exec(
            "cmd phone set-allowed-network-types-for-users -s $FIVE_G_SLOT $mask",
            15_000,
        )
        if (!result.ok || result.output.contains("failed")) {
            return "写入失败：${result.error ?: result.output.trim().take(120).ifEmpty { "退出码 ${result.exitCode}" }}"
        }
        // 回读确认 NR 位是否真的变了（有些机型拒绝写）
        val check = BoxShell.exec(
            "cmd phone get-allowed-network-types-for-users -s $FIVE_G_SLOT 2>/dev/null",
            10_000,
        ).output.trim()
        val nrOn = NetworkMask.parse(check)
            ?.let { NetworkMask.toTypes(it).contains(NETWORK_TYPE_NR) } == true
        return if (nrOn == next) null else "写入后回读不一致（当前：${check.take(80)}），系统可能限制了该开关"
    }
}
