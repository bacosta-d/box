package com.bacosta.d.box

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import ui.feice.mochi.basic.MochiSlider
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import ui.feice.mochi.basic.Text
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
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismButtonRow
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismToggleRow
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

private data class SettingKey(val ns: String, val key: String) {
    val id: String get() = "$ns|$key"
}

private val SECONDS_KEYS = listOf(
    SettingKey("secure", "clock_seconds"),
    SettingKey("secure", "status_bar_show_clock_seconds"),
    SettingKey("system", "status_bar_show_clock_seconds"),
)
private val SPEED_KEYS = listOf(
    SettingKey("system", "status_bar_show_network_speed"),
    SettingKey("secure", "status_bar_show_network_speed"),
    SettingKey("global", "status_bar_show_network_speed"),
)
private val BATTERY_KEYS = listOf(
    SettingKey("secure", "status_bar_show_battery_percent"),
    SettingKey("system", "status_bar_show_battery_percent"),
    SettingKey("secure", "battery_percentage"),
)
private val OPERATOR_KEYS = listOf(
    SettingKey("global", "show_operator_name"),
    SettingKey("secure", "status_bar_show_operator_name"),
    SettingKey("system", "status_bar_show_operator_name"),
)
private val BLACKLIST_KEY = SettingKey("secure", "icon_blacklist")
private val BLUR_ENABLE_KEY = SettingKey("secure", "background_blur_enable")
private val DISABLE_BLUR_KEY = SettingKey("global", "disable_window_blurs")
private val ALL_KEYS = (SECONDS_KEYS + SPEED_KEYS + BATTERY_KEYS + OPERATOR_KEYS + BLACKLIST_KEY +
    BLUR_ENABLE_KEY + DISABLE_BLUR_KEY).distinctBy { it.id }

private const val OVERLAY_PKG = "com.android.shell"
private const val OVERLAY_TARGET = "com.android.systemui"
private const val STYLE_PREFS = "statusbar_style"
private const val DEFAULT_BG_ALPHA = 0x66
private const val DEFAULT_MASK_ALPHA = 0x4D
private const val DEFAULT_CCDIM_ALPHA = 0x59

private data class ColorOverlaySpec(
    val prefKey: String,
    val overlayName: String,
    val resource: String,
    val rgb: Int,
    val defaultAlpha: Int,
)

private val OVERLAY_SPECS = listOf(
    ColorOverlaySpec(
        prefKey = "bg_alpha",
        overlayName = "BoxStbBgColor",
        resource = "status_bar_background_semi_transparent",
        rgb = 0x000000,
        defaultAlpha = DEFAULT_BG_ALPHA,
    ),
    ColorOverlaySpec(
        prefKey = "mask_alpha",
        overlayName = "BoxStbBlurMask",
        resource = "blur_background_mask",
        rgb = 0x000000,
        defaultAlpha = DEFAULT_MASK_ALPHA,
    ),
    ColorOverlaySpec(
        prefKey = "ccdim_alpha",
        overlayName = "BoxStbCcDim",
        resource = "notification_control_center_blur_dim_color",
        rgb = 0x555555,
        defaultAlpha = DEFAULT_CCDIM_ALPHA,
    ),
)

private val ICON_OPTIONS = listOf(
    "alarm_clock" to "闹钟",
    "bluetooth" to "蓝牙",
    "location" to "定位",
    "headset" to "耳机",
    "vibrate" to "振动",
    "do_not_disturb" to "勿扰",
    "cast" to "投屏",
    "volume" to "静音",
)

private data class StatusBarState(
    val root: Boolean,
    val values: Map<String, String>,
    val snapshot: Map<String, String>?,
)

private fun snapshotFile(context: Context): File = File(context.filesDir, "statusbar_backup.json")

private fun loadSnapshot(context: Context): Map<String, String>? = runCatching {
    val file = snapshotFile(context)
    if (!file.exists()) return null
    val obj = JSONObject(file.readText())
    obj.keys().asSequence().associateWith { obj.optString(it) }
}.getOrNull()

private fun saveSnapshot(context: Context, values: Map<String, String>) {
    val obj = JSONObject()
    values.forEach { (key, value) -> obj.put(key, value) }
    snapshotFile(context).writeText(obj.toString())
}

private fun readStatusBarValues(): Pair<Boolean, Map<String, String>> {
    val sb = StringBuilder()
    sb.append("echo __ROOT__; id -u; echo __VALS__; ")
    ALL_KEYS.forEach { k ->
        sb.append("printf '%s\\t%s\\t%s\\n' ")
        sb.append(BoxShell.quote(k.ns)).append(' ')
        sb.append(BoxShell.quote(k.key)).append(' ')
        sb.append("\"$(settings get ${k.ns} ${k.key} 2>/dev/null)\"; ")
    }
    val out = Root.exec(sb.toString(), 20_000)
    val lines = out.lines()
    val valsIndex = lines.indexOf("__VALS__")
    val root = valsIndex >= 0 && lines.take(valsIndex).any { it.trim() == "0" }
    val map = mutableMapOf<String, String>()
    if (valsIndex >= 0) {
        lines.drop(valsIndex + 1).forEach { line ->
            val parts = line.split('\t')
            if (parts.size >= 3) {
                val value = parts.subList(2, parts.size).joinToString("\t").trim()
                map["${parts[0]}|${parts[1]}"] = value
            }
        }
    }
    return root to map
}

private fun truthy(value: String?): Boolean =
    value == "1" || value.equals("true", ignoreCase = true)

private fun hiddenIcons(values: Map<String, String>): Set<String> =
    values[BLACKLIST_KEY.id].orEmpty()
        .split(',')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toSet()

private fun ensureSnapshot(context: Context, live: Map<String, String>) {
    if (snapshotFile(context).exists()) return
    val copy = ALL_KEYS.associate { it.id to (live[it.id] ?: "null") }
    saveSnapshot(context, copy)
}

private fun applyFeature(context: Context, keys: List<SettingKey>, enable: Boolean): String {
    val (root, live) = readStatusBarValues()
    if (!root) return "需要 root 权限"
    ensureSnapshot(context, live)
    val value = if (enable) "1" else "0"
    val cmd = keys.joinToString("; ") { "settings put ${it.ns} ${it.key} $value" }
    Root.exec(cmd, 20_000)
    val after = readStatusBarValues().second
    val ok = keys.all { k ->
        val v = after[k.id]
        if (enable) truthy(v) else !truthy(v)
    }
    return if (ok) "已写入设置（部分机型可能不生效）" else "写入失败"
}

private fun toggleHiddenIcon(context: Context, tag: String, hide: Boolean): String {
    val (root, live) = readStatusBarValues()
    if (!root) return "需要 root 权限"
    ensureSnapshot(context, live)
    val next = hiddenIcons(live).toMutableSet()
    if (hide) next += tag else next -= tag
    val cmd = if (next.isEmpty()) {
        "settings delete secure ${BLACKLIST_KEY.key}"
    } else {
        "settings put secure ${BLACKLIST_KEY.key} ${BoxShell.quote(next.joinToString(","))}"
    }
    Root.exec(cmd, 20_000)
    val after = hiddenIcons(readStatusBarValues().second)
    return if ((tag in after) == hide) {
        if (hide) "已隐藏该图标" else "已恢复该图标"
    } else {
        "写入失败"
    }
}

private fun stylePrefs(context: Context) =
    context.getSharedPreferences(STYLE_PREFS, Context.MODE_PRIVATE)

internal fun hasCustomStatusBarStyle(context: Context): Boolean {
    val prefs = stylePrefs(context)
    return OVERLAY_SPECS.any { prefs.contains(it.prefKey) }
}

private fun applyOverlayRaw(spec: ColorOverlaySpec, alpha: Int): Boolean {
    val argb = ((alpha and 0xFF) shl 24) or (spec.rgb and 0xFFFFFF)
    val argbHex = String.format(Locale.US, "0x%08X", argb)
    val expected = String.format(Locale.US, "#%08X", argb)
    val cmd = "cmd overlay fabricate --target $OVERLAY_TARGET --name ${spec.overlayName} " +
        "$OVERLAY_TARGET:color/${spec.resource} color $argbHex; " +
        "cmd overlay enable --user 0 $OVERLAY_PKG:${spec.overlayName}"
    Root.exec(cmd, 20_000)
    val lookup = Root.exec(
        "cmd overlay lookup $OVERLAY_TARGET $OVERLAY_TARGET:color/${spec.resource}",
        10_000,
    ).trim()
    return lookup.equals(expected, ignoreCase = true)
}

private fun disableOverlay(spec: ColorOverlaySpec) {
    Root.exec("cmd overlay disable --user 0 $OVERLAY_PKG:${spec.overlayName}", 10_000)
}

internal fun replayStatusBarOverlays(context: Context): Boolean {
    val prefs = stylePrefs(context)
    var ok = true
    OVERLAY_SPECS.forEach { spec ->
        if (prefs.contains(spec.prefKey)) {
            val alpha = prefs.getInt(spec.prefKey, spec.defaultAlpha).coerceIn(0, 255)
            if (alpha != spec.defaultAlpha) {
                ok = applyOverlayRaw(spec, alpha) && ok
            }
        }
    }
    return ok
}

private fun applyStatusBarStyle(
    context: Context,
    spec: ColorOverlaySpec,
    alpha: Int,
): String {
    val (root, live) = readStatusBarValues()
    if (!root) return "需要 root 权限"
    ensureSnapshot(context, live)
    val prefs = stylePrefs(context)
    val value = alpha.coerceIn(0, 255)
    if (value == spec.defaultAlpha) {
        disableOverlay(spec)
        prefs.edit().remove(spec.prefKey).apply()
        return "已恢复默认，重启 SystemUI 后生效"
    }
    if (!applyOverlayRaw(spec, value)) return "系统 RRO 覆盖写入失败"
    prefs.edit().putInt(spec.prefKey, value).apply()
    return "已应用，重启 SystemUI 后生效"
}

private fun restartSystemUi(): String {
    Root.exec("killall com.android.systemui", 10_000)
    return "已请求重启 SystemUI"
}

private fun restoreStatusBar(context: Context): String {
    val snap = loadSnapshot(context) ?: return "还没有可还原的备份"
    OVERLAY_SPECS.forEach { spec ->
        disableOverlay(spec)
    }
    stylePrefs(context).edit().clear().apply()
    val cmd = snap.entries.joinToString("; ") { (id, value) ->
        val ns = id.substringBefore('|')
        val key = id.substringAfter('|')
        if (value == "null" || value.isBlank()) "settings delete $ns $key"
        else "settings put $ns $key ${BoxShell.quote(value)}"
    }
    val out = Root.exec(cmd, 20_000).trim()
    val (_, after) = readStatusBarValues()
    val ok = snap.all { (id, value) ->
        val now = after[id] ?: "null"
        val want = value.ifBlank { "null" }
        if (want == "null") now == "null" || now.isBlank() else now == want
    }
    if (ok) {
        snapshotFile(context).delete()
        return "已还原状态栏原始设置与外观覆盖，重启 SystemUI 后生效"
    }
    return "还原未完全成功：${out.take(80)}"
}

@Composable
fun StatusBarPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var state by remember { mutableStateOf<StatusBarState?>(null) }
    var loading by remember { mutableStateOf(true) }
    var reload by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var bgAlpha by remember { mutableIntStateOf(stylePrefs(context).getInt("bg_alpha", DEFAULT_BG_ALPHA)) }
    var maskAlpha by remember { mutableIntStateOf(stylePrefs(context).getInt("mask_alpha", DEFAULT_MASK_ALPHA)) }
    var ccdimAlpha by remember { mutableIntStateOf(stylePrefs(context).getInt("ccdim_alpha", DEFAULT_CCDIM_ALPHA)) }

    LaunchedEffect(reload) {
        loading = true
        state = withContext(Dispatchers.IO) {
            runCatching {
                val (root, values) = readStatusBarValues()
                StatusBarState(root = root, values = values, snapshot = loadSnapshot(context))
            }.getOrNull()
        }
        val prefs = stylePrefs(context)
        bgAlpha = prefs.getInt("bg_alpha", DEFAULT_BG_ALPHA)
        maskAlpha = prefs.getInt("mask_alpha", DEFAULT_MASK_ALPHA)
        ccdimAlpha = prefs.getInt("ccdim_alpha", DEFAULT_CCDIM_ALPHA)
        loading = false
    }

    fun runBg(work: () -> String) {
        if (busy) return
        busy = true
        scope.launch {
            val message = withContext(Dispatchers.IO) {
                runCatching(work).getOrElse { "操作失败：${it.message ?: "未知错误"}" }
            }
            busy = false
            toast(context, message.take(160))
            reload++
        }
    }

    PrismScaffold(
        title = "状态栏美化",
        subtitle = when {
            loading && state == null -> "正在读取状态栏设置…"
            state?.root != true -> "读取与写入需要 ROOT"
            busy -> "正在写入设置…"
            else -> "显示项开关、隐藏图标与外观参数"
        },
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = { BoxRefreshButton { reload++ } },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = 48.dp,
            ),
        ) {
            val st = state
            if (loading && st == null) {
                item { BoxLoadingHint("正在读取状态栏设置…") }
            } else if (st == null || !st.root) {
                item {
                    BoxEmptyState(
                        title = "需要 ROOT",
                        message = "读取和修改状态栏设置（Settings.Secure / System / Global）需要 root 授权。",
                        action = { PrismButton(text = "重新检测", onClick = { reload++ }) },
                    )
                }
            } else {
                val hidden = hiddenIcons(st.values)
                val enabledCount = listOf(
                    SECONDS_KEYS to "秒",
                    SPEED_KEYS to "网速",
                    BATTERY_KEYS to "电池百分比",
                    OPERATOR_KEYS to "运营商",
                ).count { (keys, _) -> keys.any { truthy(st.values[it.id]) } }

                item {
                    PrismCard(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    ) {
                        Text(
                            text = "已开启 $enabledCount 项显示 · 已隐藏 ${hidden.size} 个图标",
                            style = PrismType.Headline,
                            color = colors.onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (st.snapshot != null) "已保存修改前的原始设置，可随时还原。"
                            else "修改前不会动系统文件；第一次切换时会自动备份当前设置。",
                            style = PrismType.Subheadline,
                            color = if (st.snapshot != null) colors.primary else colors.onSurfaceVariant,
                        )
                    }
                }

                item {
                    PrismSectionHeader("显示项")
                    PrismListGroup {
                        PrismToggleRow(
                            title = "状态栏显示秒",
                            subtitle = "时钟显示到秒，部分机型 / SystemUI 不支持",
                            checked = SECONDS_KEYS.any { truthy(st.values[it.id]) },
                            onCheckedChange = { on ->
                                runBg { applyFeature(context, SECONDS_KEYS, on) }
                            },
                            showDivider = true,
                        )
                        PrismToggleRow(
                            title = "实时网速",
                            subtitle = "状态栏显示当前上下行网速",
                            checked = SPEED_KEYS.any { truthy(st.values[it.id]) },
                            onCheckedChange = { on ->
                                runBg { applyFeature(context, SPEED_KEYS, on) }
                            },
                            showDivider = true,
                        )
                        PrismToggleRow(
                            title = "电池百分比",
                            subtitle = "在电池图标旁显示电量百分比",
                            checked = BATTERY_KEYS.any { truthy(st.values[it.id]) },
                            onCheckedChange = { on ->
                                runBg { applyFeature(context, BATTERY_KEYS, on) }
                            },
                            showDivider = true,
                        )
                        PrismToggleRow(
                            title = "运营商名称",
                            subtitle = "在状态栏显示当前运营商文字",
                            checked = OPERATOR_KEYS.any { truthy(st.values[it.id]) },
                            onCheckedChange = { on ->
                                runBg { applyFeature(context, OPERATOR_KEYS, on) }
                            },
                        )
                    }
                    PrismListFooter("会同时写入常见 AOSP / 厂商设置键，能否显示取决于机型的 SystemUI。")
                }

                item {
                    PrismSectionHeader("透明度与模糊")
                    PrismListGroup {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            StyleSliderRow(
                                title = "状态栏半透明背景",
                                subtitle = "状态栏处于半透明模式时的背景浓度，0% 完全透明",
                                alpha = bgAlpha,
                                defaultAlpha = DEFAULT_BG_ALPHA,
                                onChange = { bgAlpha = it },
                                onFinished = {
                                    runBg {
                                        applyStatusBarStyle(context, OVERLAY_SPECS[0], bgAlpha)
                                    }
                                },
                            )
                            StyleSliderRow(
                                title = "模糊背景遮罩",
                                subtitle = "系统模糊层黑色遮罩的浓度，越低越清透",
                                alpha = maskAlpha,
                                defaultAlpha = DEFAULT_MASK_ALPHA,
                                onChange = { maskAlpha = it },
                                onFinished = {
                                    runBg {
                                        applyStatusBarStyle(context, OVERLAY_SPECS[1], maskAlpha)
                                    }
                                },
                            )
                            StyleSliderRow(
                                title = "控制中心模糊压暗",
                                subtitle = "控制中心模糊背景的压暗程度，保留原始灰调",
                                alpha = ccdimAlpha,
                                defaultAlpha = DEFAULT_CCDIM_ALPHA,
                                onChange = { ccdimAlpha = it },
                                onFinished = {
                                    runBg {
                                        applyStatusBarStyle(context, OVERLAY_SPECS[2], ccdimAlpha)
                                    }
                                },
                            )
                        }
                        PrismToggleRow(
                            title = "系统背景模糊",
                            subtitle = "HyperOS 原生模糊总开关（Settings.Secure）",
                            checked = st.values[BLUR_ENABLE_KEY.id]?.let { truthy(it) } ?: true,
                            onCheckedChange = { on ->
                                runBg { applyFeature(context, listOf(BLUR_ENABLE_KEY), on) }
                            },
                            showDivider = true,
                        )
                        PrismToggleRow(
                            title = "禁用窗口模糊",
                            subtitle = "AOSP 窗口模糊开关（Settings.Global），开启后关闭窗口模糊",
                            checked = truthy(st.values[DISABLE_BLUR_KEY.id]),
                            onCheckedChange = { on ->
                                runBg { applyFeature(context, listOf(DISABLE_BLUR_KEY), on) }
                            },
                        )
                    }
                    PrismListFooter(
                        "滑动调整后松开即写入系统 RRO 颜色覆盖（默认值会自动移除）；重启 SystemUI 后生效。",
                    )
                    PrismButtonRow(Modifier.padding(vertical = 4.dp)) {
                        PrismTonalButton(
                            text = "重启 SystemUI 生效",
                            onClick = { runBg { restartSystemUi() } },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                item {
                    PrismSectionHeader("隐藏状态栏图标")
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(ICON_OPTIONS) { (tag, label) ->
                            PrismChip(
                                text = label,
                                selected = tag in hidden,
                                onClick = {
                                    runBg { toggleHiddenIcon(context, tag, tag !in hidden) }
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    PrismListFooter("写入 Settings.Secure 的 icon_blacklist，保留列表之外的已有项；再点一次恢复。")
                }

                item {
                    PrismSectionHeader("备份与还原")
                    PrismCard(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        padding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                    ) {
                        Text(
                            text = if (st.snapshot != null) {
                                "原始设置快照已保存（${snapshotFile(context).let { if (it.exists()) "${it.length()} 字节" else "—" }}），" +
                                    "还原会写回修改前的值，并删除不存在的键。"
                            } else {
                                "还没有备份。第一次切换开关或隐藏图标时，会自动保存这些设置键的原始值。"
                            },
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    PrismButtonRow(Modifier.padding(vertical = 8.dp)) {
                        PrismTonalButton(
                            text = "还原原始设置",
                            onClick = { runBg { restoreStatusBar(context) } },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                item {
                    PrismListFooter(
                        "只通过 root 读写 Settings 数据库里的状态栏相关键，并用系统 RRO fabricate 覆盖少量颜色资源，" +
                            "不修改 SystemUI APK、不写系统分区。若某个开关无效果，通常是当前系统版本没有读取该键，" +
                            "点「还原原始设置」即可恢复。",
                    )
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}


@Composable
private fun StyleSliderRow(
    title: String,
    subtitle: String,
    alpha: Int,
    defaultAlpha: Int,
    onChange: (Int) -> Unit,
    onFinished: () -> Unit,
) {
    val colors = LocalPrismColors.current
    val percent = alpha * 100f / 255f
    Column(Modifier.padding(vertical = 8.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = PrismType.Body,
                    color = colors.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                )
            }
            Text(
                text = "${percent.roundToInt()}%",
                style = PrismType.Body,
                color = if (alpha == defaultAlpha) colors.onSurfaceVariant else colors.primary,
            )
        }
        MochiSlider(
            value = percent,
            onValueChange = { p ->
                onChange((p.coerceIn(0f, 100f) / 100f * 255f).roundToInt().coerceIn(0, 255))
            },
            onValueChangeFinished = onFinished,
            valueRange = 0f..100f,
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .padding(top = 4.dp),
        )
    }
}
