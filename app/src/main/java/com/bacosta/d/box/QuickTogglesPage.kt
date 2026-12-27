package com.bacosta.d.box

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxShell
import com.bacosta.d.box.ghost.domain.NetworkMask
import io.github.prism.ui.LocalPrismColors
import ui.feice.mochi.basic.Text
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSwitch
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 快捷开关：读写系统 `settings` 里的一批常用开关，
 * 每个开关都走 root shell（`settings get/put`）。
 *
 * 状态按「读一次 → 展示 → 写后回读」处理；写失败会提示原因，
 * 不缓存「以为成功」的状态。
 *
 * 两种实现：
 * - 常规项：`settings get/put` 读写一个 1/0 的键。
 * - 5G：走 `cmd phone set-allowed-network-types-for-users`，
 *   按 allowed 网络类型位掩码里的 NR 位判断开/关。
 */
/** `TelephonyManager.NETWORK_TYPE_NR` —— allowed network types 位掩码里的第 20 位。 */
private const val NETWORK_TYPE_NR = 20

/** 5G 开关的 key；它不是 settings 项，走 `cmd phone`，单独一个常量。 */
private const val FIVE_G_KEY = "five_g"

/** 5G 开关作用的主卡卡槽。 */
private const val FIVE_G_SLOT = 0

private data class ToggleSpec(
    val key: String,
    val title: String,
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
)

private val TOGGLES = listOf(
    ToggleSpec(
        "adb", "USB 调试", "改完需重新插拔数据线",
        "global", "adb_enabled", "1", "0",
    ),
    ToggleSpec(
        "dev_options", "开发者选项", "",
        "global", "development_settings_enabled", "1", "0",
    ),
    ToggleSpec(
        "wireless_debug", "无线调试", "需要 Android 11 以上",
        "global", "adb_wifi_enabled", "1", "0",
    ),
    ToggleSpec(
        "usb_config", "USB 调试通知", "",
        "global", "adb_notify", "1", "0",
    ),
    ToggleSpec(
        FIVE_G_KEY, "5G 网络", "只改主卡的 5G 开关",
        null, null, null, null,
    ),
    ToggleSpec(
        "stay_on", "屏幕常亮", "充电时保持屏幕不熄",
        "global", "stay_on_while_plugged_in", "7", "0",
        // 位掩码：非 0 即为已开启（与 vivo 工具箱同一口径）
        isOn = { it.isNotEmpty() && it != "0" && it != "null" },
    ),
)

@Composable
fun QuickTogglesPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var states by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var loading by remember { mutableStateOf(true) }
    var busyKey by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(reload) {
        loading = true
        val read = withContext(Dispatchers.IO) { readAll() }
        states = read
        loading = false
    }

    fun toggle(spec: ToggleSpec, next: Boolean) {
        if (busyKey != null) return
        busyKey = spec.key
        scope.launch {
            val result = withContext(Dispatchers.IO) { writeOne(spec, next) }
            busyKey = null
            if (result == null) {
                note = "${spec.title}：已${if (next) "开启" else "关闭"}"
                reload++
            } else {
                note = "${spec.title}：$result"
            }
        }
    }

    PrismScaffold(
        title = "快捷开关",
        subtitle = if (loading) "读取中…" else "共 ${TOGGLES.size} 项",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxHelpButton(
                ToolHelp(
                    title = "快捷开关",
                    sections = listOf(
                        helpText(
                            "这些开关直接改系统设置：改完会立即生效，部分需要重启对应服务或设备。" +
                                "误改可在此页再拨回来，或用终端手动写回。",
                        ),
                    ),
                ),
            )
            BoxRefreshButton { reload++ }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = 40.dp,
            ),
        ) {
            item { PrismSectionHeader("系统开关", caption = "写 settings，均需 root", first = true) }
            item {
                PrismListGroup {
                    TOGGLES.forEachIndexed { index, spec ->
                        PrismListRow(
                            title = spec.title,
                            subtitle = spec.subtitle.ifBlank { null },
                            showDivider = index != TOGGLES.lastIndex,
                            enabled = busyKey != spec.key,
                            trailing = {
                                PrismSwitch(
                                    checked = states[spec.key] ?: false,
                                    onCheckedChange = { toggle(spec, it) },
                                    enabled = busyKey == null && !loading,
                                )
                            },
                        )
                    }
                }
            }
            if (note.isNotBlank()) {
                item {
                    Text(
                        text = note,
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

/** 批量读取所有开关状态，一次 root 调用，避免多次授权往返。 */
private fun readAll(): Map<String, Boolean> {
    val script = buildString {
        TOGGLES.forEach { spec ->
            if (spec.namespace != null) {
                append("echo \"${spec.key}=\$(settings get ${spec.namespace} ${spec.settingsKey} 2>/dev/null | tr -d ' ')\"; ")
            }
        }
        // 5G：allowed 网络类型里的 NR 位决定开/关（作用在主卡 slot 0）
        append("echo \"${FIVE_G_KEY}=\$(cmd phone get-allowed-network-types-for-users -s 0 2>/dev/null)\"; ")
    }
    val out = Root.exec(script, 15_000)
    val map = HashMap<String, Boolean>()
    out.lineSequence().forEach { line ->
        val idx = line.indexOf('=')
        if (idx <= 0) return@forEach
        val key = line.substring(0, idx).trim()
        val value = line.substring(idx + 1).trim()
        val spec = TOGGLES.firstOrNull { it.key == key } ?: return@forEach
        map[key] = when {
            spec.namespace != null -> spec.isOn?.invoke(value) ?: (value == spec.onValue)
            // 5G：输出是制式名列表（`...|NR`）或二进制掩码，两种都按 NR 位判断
            else -> NetworkMask.parse(value)
                ?.let { NetworkMask.toTypes(it).contains(NETWORK_TYPE_NR) } == true
        }
    }
    return map
}

/** 写单个开关并回读确认；成功返回 null，失败返回可读原因。 */
private fun writeOne(spec: ToggleSpec, next: Boolean): String? {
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
