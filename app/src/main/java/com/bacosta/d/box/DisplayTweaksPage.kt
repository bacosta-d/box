package com.bacosta.d.box

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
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
import com.bacosta.d.box.ui.NumberStepper
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismButtonRow
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private data class DisplayState(
    val root: Boolean,
    val physicalW: Int = 0,
    val physicalH: Int = 0,
    val overrideW: Int? = null,
    val overrideH: Int? = null,
    val physicalDensity: Int = 0,
    val overrideDensity: Int? = null,
    val windowScale: Float = 1f,
    val transitionScale: Float = 1f,
    val animatorScale: Float = 1f,
) {
    val effectiveW: Int get() = overrideW ?: physicalW
    val effectiveH: Int get() = overrideH ?: physicalH
    val effectiveDensity: Int get() = overrideDensity ?: physicalDensity
    val hasOverride: Boolean get() = overrideW != null || overrideDensity != null
}

private val SIZE_PATTERN = Regex("""(\d+)\s*x\s*(\d+)""")
private val PHYSICAL_SIZE = Regex("""Physical size:\s*$SIZE_PATTERN""", RegexOption.IGNORE_CASE)
private val OVERRIDE_SIZE = Regex("""Override size:\s*$SIZE_PATTERN""", RegexOption.IGNORE_CASE)
private val PHYSICAL_DENSITY = Regex("""Physical density:\s*(\d+)""", RegexOption.IGNORE_CASE)
private val OVERRIDE_DENSITY = Regex("""Override density:\s*(\d+)""", RegexOption.IGNORE_CASE)

private const val SIZE_SCALES = "90%,95%,100%,105%,110%"
private val SIZE_PCTS = listOf(90, 95, 100, 105, 110)
private val ANIM_LABELS = listOf("关闭", "0.5×", "1×", "1.5×", "2×")
private val ANIM_VALUES = listOf(0f, 0.5f, 1f, 1.5f, 2f)

private fun loadDisplayState(): DisplayState {
    val script = buildString {
        append("echo __ROOT__; id -u; ")
        append("echo __SIZE__; wm size 2>&1; ")
        append("echo __DENSITY__; wm density 2>&1; ")
        append("echo __ANIM__; ")
        append("settings get global window_animation_scale; ")
        append("settings get global transition_animation_scale; ")
        append("settings get global animator_duration_scale")
    }
    val out = Root.exec(script, 20_000)
    fun section(name: String): String {
        val marker = "__${name}__"
        val start = out.indexOf(marker)
        if (start < 0) return ""
        val bodyStart = out.indexOf('\n', start).let { if (it < 0) out.length else it + 1 }
        val next = listOf("__ROOT__", "__SIZE__", "__DENSITY__", "__ANIM__")
            .map { out.indexOf(it, bodyStart) }
            .filter { it >= 0 }
            .minOrNull() ?: out.length
        return out.substring(bodyStart, next).trim()
    }
    val root = section("ROOT").lineSequence().firstOrNull()?.trim() == "0"
    val sizeOut = section("SIZE")
    val densityOut = section("DENSITY")
    val animLines = section("ANIM").lineSequence().map { it.trim() }.toList()

    val physical = PHYSICAL_SIZE.find(sizeOut)
    val overrideSize = OVERRIDE_SIZE.find(sizeOut)
    val physicalDensity = PHYSICAL_DENSITY.find(densityOut)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    val overrideDensity = OVERRIDE_DENSITY.find(densityOut)?.groupValues?.get(1)?.toIntOrNull()
    fun parseScale(index: Int): Float =
        animLines.getOrNull(index)?.toFloatOrNull() ?: 1f

    return DisplayState(
        root = root,
        physicalW = physical?.groupValues?.get(1)?.toIntOrNull() ?: 0,
        physicalH = physical?.groupValues?.get(2)?.toIntOrNull() ?: 0,
        overrideW = overrideSize?.groupValues?.get(1)?.toIntOrNull(),
        overrideH = overrideSize?.groupValues?.get(2)?.toIntOrNull(),
        physicalDensity = physicalDensity,
        overrideDensity = overrideDensity,
        windowScale = parseScale(0),
        transitionScale = parseScale(1),
        animatorScale = parseScale(2),
    )
}

private sealed interface DisplayPending {
    data class Density(val value: Int) : DisplayPending
    data class Size(val w: Int, val h: Int, val pct: Int) : DisplayPending
    data object ResetAll : DisplayPending
}

@Composable
fun DisplayTweaksPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var state by remember { mutableStateOf<DisplayState?>(null) }
    var loading by remember { mutableStateOf(true) }
    var reload by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<DisplayPending?>(null) }

    LaunchedEffect(reload) {
        loading = true
        state = withContext(Dispatchers.IO) { runCatching { loadDisplayState() }.getOrNull() }
        loading = false
    }

    fun runBg(label: String, work: () -> String?) {
        if (busy != null) return
        busy = label
        scope.launch {
            val message = withContext(Dispatchers.IO) {
                runCatching(work).getOrElse { "操作失败：${it.message ?: "未知错误"}" }
            }
            busy = null
            if (!message.isNullOrBlank()) toast(context, message.take(160))
            reload++
        }
    }

    fun applyDensity(value: Int) = runBg("正在应用密度…") {
        val out = Root.exec("wm density $value", 15_000).trim()
        val now = loadDisplayState()
        if (now.overrideDensity == value) "显示密度已设为 $value dpi"
        else "设置失败：${out.take(80).ifBlank { "当前有效 ${now.effectiveDensity} dpi" }}"
    }

    fun resetDensity() = runBg("正在还原密度…") {
        val out = Root.exec("wm density reset", 15_000).trim()
        val now = loadDisplayState()
        if (now.overrideDensity == null) "已还原默认密度（${now.effectiveDensity} dpi）"
        else "还原失败：${out.take(80).ifBlank { "当前仍为 ${now.effectiveDensity} dpi" }}"
    }

    fun applySize(w: Int, h: Int, pct: Int) = runBg("正在应用尺寸…") {
        val out = Root.exec("wm size ${w}x$h", 15_000).trim()
        val now = loadDisplayState()
        if (now.overrideW == w && now.overrideH == h) "显示尺寸已设为 ${w}×$h（$pct%）"
        else "设置失败：${out.take(80).ifBlank { "当前有效 ${now.effectiveW}×${now.effectiveH}" }}"
    }

    fun resetSize() = runBg("正在还原尺寸…") {
        val out = Root.exec("wm size reset", 15_000).trim()
        val now = loadDisplayState()
        if (now.overrideW == null && now.overrideH == null) {
            "已还原原生尺寸（${now.effectiveW}×${now.effectiveH}）"
        } else {
            "还原失败：${out.take(80).ifBlank { "当前仍为 ${now.effectiveW}×${now.effectiveH}" }}"
        }
    }

    fun applyAnimations(scale: Float) = runBg("正在调整动画…") {
        val s = String.format(Locale.US, "%.2f", scale)
        val out = Root.exec(
            "settings put global window_animation_scale $s; " +
                "settings put global transition_animation_scale $s; " +
                "settings put global animator_duration_scale $s",
            15_000,
        ).trim()
        val now = loadDisplayState()
        val ok = abs(now.windowScale - scale) < 0.011f &&
            abs(now.transitionScale - scale) < 0.011f &&
            abs(now.animatorScale - scale) < 0.011f
        if (ok) {
            if (scale == 0f) "动画已关闭" else "动画缩放已设为 ${ANIM_LABELS[ANIM_VALUES.indexOfFirst { abs(it - scale) < 0.011f }.coerceAtLeast(0)]}"
        } else {
            "设置失败：${out.take(80).ifBlank { "当前 ${formatScale(now.windowScale)}×" }}"
        }
    }

    fun resetAll() = runBg("正在还原显示设置…") {
        val out = Root.exec(
            "wm density reset; wm size reset; " +
                "settings put global window_animation_scale 1.0; " +
                "settings put global transition_animation_scale 1.0; " +
                "settings put global animator_duration_scale 1.0",
            20_000,
        ).trim()
        val now = loadDisplayState()
        val sizeOk = now.overrideW == null && now.overrideH == null
        val densityOk = now.overrideDensity == null
        val animOk = abs(now.windowScale - 1f) < 0.011f &&
            abs(now.transitionScale - 1f) < 0.011f &&
            abs(now.animatorScale - 1f) < 0.011f
        if (sizeOk && densityOk && animOk) "已还原全部显示设置"
        else "部分还原失败：${out.take(100).ifBlank { "密度=${now.effectiveDensity} dpi，尺寸=${now.effectiveW}×${now.effectiveH}" }}"
    }

    val busyLabel = busy
    PrismScaffold(
        title = "显示微调",
        subtitle = when {
            loading && state == null -> "正在读取显示参数…"
            state == null -> "读取失败"
            state?.root != true -> "写入需要 ROOT"
            busyLabel != null -> busyLabel
            else -> "显示密度、尺寸与动画缩放"
        },
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxHelpButton(
                ToolHelp(
                    title = "显示微调",
                    sections = listOf(
                        helpText(
                            "只改当前用户的显示覆盖，不写系统分区。" +
                                "改完界面异常时回到本页点「全部还原默认」即可。",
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
                bottom = 48.dp,
            ),
        ) {
            val st = state
            if (loading && st == null) {
                item { BoxLoadingHint("正在读取 wm size / density…") }
            } else if (st == null) {
                item {
                    BoxEmptyState(
                        title = "读不到显示参数",
                        message = "读取 wm size / wm density 失败，请确认已授权 root。",
                        action = { PrismButton(text = "重新读取", onClick = { reload++ }) },
                    )
                }
            } else if (!st.root) {
                item {
                    BoxEmptyState(
                        title = "需要 ROOT",
                        message = "读取和修改显示密度、显示尺寸与动画缩放都需要 root 授权。",
                        action = { PrismButton(text = "重新检测", onClick = { reload++ }) },
                    )
                }
            } else {
                item {
                    PrismCard(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    ) {
                        Text(
                            text = "当前有效：${st.effectiveW}×${st.effectiveH} · ${st.effectiveDensity} dpi",
                            style = PrismType.Headline,
                            color = colors.onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "物理：${st.physicalW}×${st.physicalH} · ${st.physicalDensity} dpi" +
                                if (st.hasOverride) "（已覆盖）" else "（未覆盖）",
                            style = PrismType.Subheadline,
                            color = if (st.hasOverride) colors.primary else colors.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "动画缩放：窗口 ${formatScale(st.windowScale)}× · 过渡 ${formatScale(st.transitionScale)}× · 时长 ${formatScale(st.animatorScale)}×",
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }

                item {
                    PrismSectionHeader("显示密度")
                    val defaultDensity = st.overrideDensity ?: st.physicalDensity
                    var densityTarget by remember(defaultDensity) { mutableIntStateOf(defaultDensity.coerceIn(240, 720)) }
                    PrismCard(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        padding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = "目标密度",
                            style = PrismType.Caption1,
                            color = colors.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(2.dp))
                        NumberStepper(
                            value = densityTarget,
                            onChange = { densityTarget = it },
                            step = 10,
                            minValue = 240,
                            maxValue = 720,
                            suffix = " dpi",
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "数值越小界面越紧凑、同屏显示更多；越小越需要确认是否仍能正常点击。" +
                                "当前默认 ${st.physicalDensity} dpi" +
                                (st.overrideDensity?.let { "，已覆盖为 $it dpi" } ?: ""),
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    PrismButtonRow(Modifier.padding(vertical = 8.dp)) {
                        PrismButton(
                            text = "应用密度",
                            onClick = {
                                pending = DisplayPending.Density(densityTarget.coerceIn(240, 720))
                            },
                            modifier = Modifier.weight(1f),
                        )
                        PrismTonalButton(
                            text = "还原默认",
                            onClick = { resetDensity() },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                item {
                    PrismSectionHeader("显示尺寸")
                    var scaleIndex by remember(st.overrideW, st.overrideH, st.physicalW, st.physicalH) {
                        val ow = st.overrideW
                        val oh = st.overrideH
                        val idx = if (ow != null && oh != null && st.physicalW > 0 && st.physicalH > 0) {
                            val ratio = (ow.toFloat() / st.physicalW * 100f + oh.toFloat() / st.physicalH * 100f) / 2f
                            SIZE_PCTS.indices.minByOrNull { abs(SIZE_PCTS[it] - ratio) } ?: 2
                        } else 2
                        mutableIntStateOf(idx)
                    }
                    val pct = SIZE_PCTS[scaleIndex]
                    val targetW = ((st.physicalW * pct / 100) / 2 * 2).coerceAtLeast(2)
                    val targetH = ((st.physicalH * pct / 100) / 2 * 2).coerceAtLeast(2)
                    PrismCard(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        padding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                    ) {
                        PrismSegmentedControl(
                            options = SIZE_PCTS.map { "$it%" },
                            selected = scaleIndex,
                            onSelect = { scaleIndex = it.coerceIn(0, SIZE_PCTS.lastIndex) },
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = if (pct == 100) "100% = 原生 ${st.physicalW}×${st.physicalH}（将清除覆盖）"
                            else "目标：${targetW}×${targetH}（以原生 ${st.physicalW}×${st.physicalH} 为基准）",
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                        )
                        if (st.overrideW != null && st.overrideH != null) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "当前已覆盖为 ${st.overrideW}×${st.overrideH}",
                                style = PrismType.Footnote,
                                color = colors.primary,
                            )
                        }
                    }
                    PrismButtonRow(Modifier.padding(vertical = 8.dp)) {
                        PrismButton(
                            text = "应用尺寸",
                            onClick = {
                                if (pct == 100) resetSize()
                                else pending = DisplayPending.Size(targetW, targetH, pct)
                            },
                            modifier = Modifier.weight(1f),
                        )
                        PrismTonalButton(
                            text = "还原原生",
                            onClick = { resetSize() },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                item {
                    PrismSectionHeader("动画缩放")
                    val avg = (st.windowScale + st.transitionScale + st.animatorScale) / 3f
                    val selected = (ANIM_VALUES.indices.minByOrNull { abs(ANIM_VALUES[it] - avg) } ?: 2).coerceAtLeast(2)
                    PrismCard(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        padding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                    ) {
                        PrismSegmentedControl(
                            options = ANIM_LABELS,
                            selected = selected,
                            onSelect = { idx ->
                                val value = ANIM_VALUES.getOrNull(idx) ?: 1f
                                applyAnimations(value)
                            },
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "同时设置窗口、过渡、Animator 时长缩放；关闭后界面切换瞬间到位。" +
                                "当前：${formatScale(st.windowScale)}× / ${formatScale(st.transitionScale)}× / ${formatScale(st.animatorScale)}×",
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }

                item {
                    PrismButtonRow(Modifier.padding(top = 14.dp, bottom = 4.dp)) {
                        PrismTonalButton(
                            text = "全部还原默认",
                            onClick = { pending = DisplayPending.ResetAll },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                item {
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }

    when (val action = pending) {
        is DisplayPending.Density -> PrismAlert(
            title = "应用显示密度？",
            message = "把显示密度改为 ${action.value} dpi（当前有效 ${state?.effectiveDensity ?: 0} dpi）。\n" +
                "界面会立即缩放，若觉得过小或布局拥挤，回到本页点「还原默认」即可。",
            confirmText = "应用",
            onConfirm = { applyDensity(action.value) },
            onDismiss = { pending = null },
        )

        is DisplayPending.Size -> PrismAlert(
            title = "应用显示尺寸？",
            message = "把显示尺寸覆盖为 ${action.w}×${action.h}（${action.pct}%）。\n" +
                "界面会立即按比例缩放，可随时在本页还原原生尺寸。",
            confirmText = "应用",
            onConfirm = { applySize(action.w, action.h, action.pct) },
            onDismiss = { pending = null },
        )

        DisplayPending.ResetAll -> PrismAlert(
            title = "还原全部显示设置？",
            message = "将清除密度和尺寸覆盖，并把窗口、过渡、Animator 三项动画缩放恢复为 1×。",
            confirmText = "还原",
            destructive = true,
            onConfirm = { resetAll() },
            onDismiss = { pending = null },
        )

        null -> Unit
    }
}

private fun formatScale(value: Float): String =
    if (abs(value - value.roundToInt()) < 0.01f) value.roundToInt().toString()
    else String.format(Locale.US, "%.2f", value)
