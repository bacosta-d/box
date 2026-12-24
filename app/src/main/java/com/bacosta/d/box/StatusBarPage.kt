package com.bacosta.d.box

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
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
private val ALL_KEYS = (SECONDS_KEYS + SPEED_KEYS + BATTERY_KEYS + OPERATOR_KEYS + BLACKLIST_KEY).distinctBy { it.id }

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

private fun restoreStatusBar(context: Context): String {
    val snap = loadSnapshot(context) ?: return "还没有可还原的备份"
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
        return "已还原状态栏原始设置"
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

    LaunchedEffect(reload) {
        loading = true
        state = withContext(Dispatchers.IO) {
            runCatching {
                val (root, values) = readStatusBarValues()
                StatusBarState(root = root, values = values, snapshot = loadSnapshot(context))
            }.getOrNull()
        }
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
            else -> "显示项开关与隐藏图标"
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
                        "只通过 root 读写 Settings 数据库里的状态栏相关键，不修改 SystemUI APK、不写系统分区。" +
                            "若某个开关无效果，通常是当前系统版本没有读取该键，点「还原原始设置」即可恢复。",
                    )
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}
