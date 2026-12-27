package com.bacosta.d.box

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxShell
import io.github.prism.ui.LocalPrismColors
import ui.feice.mochi.basic.Text
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSwitch
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * 快捷开关：读写系统 `settings` / `cmd` 里的一批常用开关，
 * 每个开关都走 root shell（`settings get/put`、`svc`、`cmd`）。
 *
 * 状态按「读一次 → 展示 → 写后回读」处理；写失败会提示原因，
 * 不缓存「以为成功」的状态。
 */
private data class ToggleSpec(
    val key: String,
    val title: String,
    val subtitle: String,
    val namespace: String,
    val settingsKey: String,
    /** 值等于 onValue 时为开启。 */
    val onValue: String,
    val offValue: String,
    /** true 表示用 shell 命令读写（值不是简单 settings 字符串）。 */
    val command: Boolean = false,
    /** command 模式下读状态的命令，输出 1 视为开启。 */
    val readCmd: String = "",
    /** command 模式下开 / 关的命令。 */
    val onCmd: String = "",
    val offCmd: String = "",
)

private val TOGGLES = listOf(
    ToggleSpec(
        "adb", "USB 调试", "设置里的 adb_enabled，改完需重新插拔线",
        "global", "adb_enabled", "1", "0",
    ),
    ToggleSpec(
        "dev_options", "开发者选项", "设置里的 development_settings_enabled",
        "global", "development_settings_enabled", "1", "0",
    ),
    ToggleSpec(
        "wireless_debug", "无线调试", "设置里的 adb_wifi_enabled（Android 11+）",
        "global", "adb_wifi_enabled", "1", "0",
    ),
    ToggleSpec(
        "usb_config", "USB 调试通知", "设置里的 adb_notify",
        "global", "adb_notify", "1", "0",
    ),
    ToggleSpec(
        "anim_window", "窗口动画", "window_animation_scale 1.0 开 / 0 关",
        "global", "window_animation_scale", "1.0", "0",
    ),
    ToggleSpec(
        "anim_transition", "过渡动画", "transition_animation_scale 1.0 开 / 0 关",
        "global", "transition_animation_scale", "1.0", "0",
    ),
    ToggleSpec(
        "anim_animator", "动画时长", "animator_duration_scale 1.0 开 / 0 关",
        "global", "animator_duration_scale", "1.0", "0",
    ),
    ToggleSpec(
        "show_taps", "显示点按操作", "开发者选项里的指针位置 / 点按反馈",
        "system", "show_touches", "1", "0",
    ),
    ToggleSpec(
        "pointer_loc", "指针位置", "开发者选项里的指针位置",
        "system", "pointer_location", "1", "0",
    ),
    ToggleSpec(
        "stay_awake", "充电时保持唤醒", "开发者选项里的不锁定屏幕",
        "global", "stay_on_while_plugged_in", "3", "0",
    ),
    ToggleSpec(
        "auto_time", "自动校时", "auto_time 1 开 / 0 关",
        "global", "auto_time", "1", "0",
    ),
    ToggleSpec(
        "auto_timezone", "自动时区", "auto_time_zone 1 开 / 0 关",
        "global", "auto_time_zone", "1", "0",
    ),
    ToggleSpec(
        "rotation_lock", "屏幕旋转锁定", "system accelerometer_rotation 0 锁定 / 1 自动",
        "system", "accelerometer_rotation", "0", "1",
    ),
    ToggleSpec(
        "nfc", "NFC", "svc nfc enable / disable",
        "global", "", "1", "0", command = true,
        readCmd = "settings get global nfc_on 2>/dev/null | grep -q 1 && echo 1 || echo 0",
        onCmd = "svc nfc enable", offCmd = "svc nfc disable",
    ),
    ToggleSpec(
        "airplane", "飞行模式", "cmd connectivity airplane-mode enable / disable",
        "global", "airplane_mode_on", "1", "0",
        readCmd = "settings get global airplane_mode_on 2>/dev/null | tr -d ' '",
        onCmd = "cmd connectivity airplane-mode enable", offCmd = "cmd connectivity airplane-mode disable",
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
        actions = { BoxRefreshButton { reload++ } },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = 40.dp,
            ),
        ) {
            item { PrismSectionHeader("系统开关", caption = "写 settings / svc / cmd，均需 root", first = true) }
            item {
                PrismListGroup {
                    TOGGLES.forEachIndexed { index, spec ->
                        PrismListRow(
                            title = spec.title,
                            subtitle = spec.subtitle,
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
            item {
                PrismListFooter(
                    "这些开关直接改系统设置：改完会立即生效，部分需要重启对应服务或设备。" +
                        "误改可在此页再拨回来，或用终端手动写回。",
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

/** 批量读取所有开关状态，一次 root 调用，避免几十次授权往返。 */
private fun readAll(): Map<String, Boolean> {
    val script = buildString {
        TOGGLES.forEach { spec ->
            if (spec.command) {
                append("echo \"${spec.key}=\$(${spec.readCmd})\"; ")
            } else {
                append("echo \"${spec.key}=\$(settings get ${spec.namespace} ${spec.settingsKey} 2>/dev/null | tr -d ' ')\"; ")
            }
        }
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
            spec.command -> value == "1"
            spec.namespace == "global" && spec.settingsKey.startsWith("anim") ->
                (value.toFloatOrNull() ?: 0f) > 0f
            spec.settingsKey == "stay_on_while_plugged_in" -> value.toIntOrNull()?.let { it != 0 } ?: false
            else -> value == spec.onValue
        }
    }
    return map
}

/** 写单个开关并回读确认；成功返回 null，失败返回可读原因。 */
private fun writeOne(spec: ToggleSpec, next: Boolean): String? {
    val cmd = if (spec.command) {
        if (next) spec.onCmd else spec.offCmd
    } else {
        val value = if (next) spec.onValue else spec.offValue
        "settings put ${spec.namespace} ${spec.settingsKey} $value"
    }
    val result = BoxShell.exec(cmd, 10_000)
    if (!result.ok) {
        return "写入失败：${result.error ?: result.output.trim().take(120).ifEmpty { "退出码 ${result.exitCode}" }}"
    }
    // 回读确认（有些 ROM 会拒绝写开发者选项）
    val check = BoxShell.exec(
        if (spec.command) spec.readCmd else
            "settings get ${spec.namespace} ${spec.settingsKey} 2>/dev/null | tr -d ' '",
        8_000,
    ).output.trim()
    val ok = if (spec.command) check == "1" else check == (if (next) spec.onValue else spec.offValue)
    return if (ok) null else "写入后回读不一致（当前值：$check），系统可能限制了该开关"
}
