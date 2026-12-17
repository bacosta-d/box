package com.bacosta.d.box

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismButtonRow
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismSheetHeader
import io.github.prism.ui.PrismSwitch
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import io.github.prism.ui.PrismMeter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private data class CpuUi(
    val clusters: List<CpuSchedule.Cluster>,
    val gpu: CpuSchedule.GpuInfo,
    val uperf: CpuSchedule.UperfProfile?,
    val uperfWhy: String,
    val uperfAligned: Boolean,
    val conflict: String,
    val root: Boolean,
    val lock: Boolean,
    val boot: Boolean,
    val guard: Boolean,
    val bootScript: Boolean,
)

private fun loadCpuUi(context: Context): CpuUi {
    val list = CpuSchedule.clusters()
    CpuSchedule.snapshotFactoryIfMissing(context, list)
    val gpu = CpuSchedule.readGpu()
    val profile = CpuSchedule.detectUperf(context)
    val why = CpuSchedule.uperfWhy(context)
    val aligned = CpuSchedule.uperfAligned(profile, list)
    val conflict = CpuSchedule.uperfConflict()
    val prefs = CpuSchedule.prefs(context)
    return CpuUi(
        clusters = list,
        gpu = gpu,
        uperf = profile,
        uperfWhy = why,
        uperfAligned = aligned,
        conflict = conflict,
        root = Root.check(),
        lock = prefs.getBoolean(CpuSchedule.K_LOCK, false),
        boot = prefs.getBoolean(CpuSchedule.K_BOOT, false),
        guard = prefs.getBoolean(CpuSchedule.K_GUARD, false),
        bootScript = CpuSchedule.bootScriptInstalled(),
    )
}

/** 待确认的动作。 */
private sealed interface CpuAction {
    data class Preset(val preset: CpuSchedule.Preset, val next: List<CpuSchedule.Cluster>) : CpuAction
    data class LibPreset(val mode: Int, val next: List<CpuSchedule.Cluster>) : CpuAction
    data class ClusterOp(val cluster: CpuSchedule.Cluster, val gov: String?) : CpuAction
    data class RestoreFactory(val cpus: String?) : CpuAction
    data object Unlock : CpuAction
}

/**
 * CPU 调度：调速器、频率上下限、四档预设、Uperf 机型库参考、GPU 频率、
 * 开机自动应用与后台守护。
 *
 * 移植自 vivo 工具箱的 CPU 调度页面（CpuActivity / Cpu / Gpu / Uperf），
 * 逻辑收在 [CpuSchedule]，这里只负责状态与展示。
 */
@Composable
fun CpuSchedulePage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var ui by remember { mutableStateOf<CpuUi?>(null) }
    var loading by remember { mutableStateOf(true) }
    var reload by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var action by remember { mutableStateOf<CpuAction?>(null) }
    var clusterMenu by remember { mutableStateOf<CpuSchedule.Cluster?>(null) }
    var pickGovernor by remember { mutableStateOf<CpuSchedule.Cluster?>(null) }
    var pickFreq by remember { mutableStateOf<Pair<CpuSchedule.Cluster, Boolean>?>(null) }
    var pickGpu by remember { mutableStateOf(false) }
    var pickGpuGov by remember { mutableStateOf(false) }
    var scriptSheet by remember { mutableStateOf(false) }
    var liveMhz by remember { mutableStateOf<List<Pair<String, Long>>>(emptyList()) }

    LaunchedEffect(reload) {
        loading = true
        ui = withContext(Dispatchers.IO) { runCatching { loadCpuUi(context) }.getOrNull() }
        loading = false
    }

    // 实时频率：单独轻量轮询，不触发整页重扫
    LaunchedEffect(ui != null) {
        if (ui == null) return@LaunchedEffect
        while (true) {
            val list = ui?.clusters
            if (list != null) {
                liveMhz = withContext(Dispatchers.IO) {
                    list.map { c ->
                        val cur = runCatching {
                            java.io.File("${c.path}/scaling_cur_freq").readText().trim().toLongOrNull()
                        }.getOrNull() ?: Root.exec("cat ${com.bacosta.d.box.core.BoxShell.quote("${c.path}/scaling_cur_freq")} 2>/dev/null").trim().toLongOrNull() ?: c.cur
                        c.label() to cur
                    }
                }
            }
            delay(2000)
        }
    }

    fun runBg(label: String, work: () -> String?) {
        busy = true
        scope.launch {
            val msg = withContext(Dispatchers.IO) { runCatching(work).getOrElse { "出错：${it.message ?: it}" } }
            busy = false
            toast(context, (msg ?: label).take(160))
            reload++
        }
    }

    fun applyClusters(targets: List<CpuSchedule.Cluster>, next: List<CpuSchedule.Cluster>, toastText: String) {
        runBg(toastText) {
            val lock = CpuSchedule.prefs(context).getBoolean(CpuSchedule.K_LOCK, false)
            var ok = 0
            for (c in next) if (CpuSchedule.applyCluster(c, c.gov, c.min, c.max, lock)) ok++
            CpuSchedule.saveProfile(context, next)
            if (CpuSchedule.prefs(context).getBoolean(CpuSchedule.K_BOOT, false)) {
                CpuSchedule.installBootScript(context)?.let { return@runBg "已应用 $ok 个调度域，但开机脚本更新失败：$it" }
            }
            if (ok == 0) "应用失败：cpufreq 节点拒绝写入（需要 ROOT）" else "${toastText}（$ok/${next.size}）"
        }
    }

    val current = ui
    PrismScaffold(
        title = "CPU 调度",
        subtitle = when {
            loading -> "正在读取 CPU 拓扑…"
            current == null -> "读取失败"
            else -> if (current.root) "ROOT 已授权 · ${current.clusters.size} 个调度域" else "只读 · 需要 ROOT 才能写入"
        },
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
            if (loading && current == null) {
                item { BoxLoadingHint("正在读取 CPU 拓扑…") }
            } else if (current == null) {
                item {
                    BoxEmptyState(
                        title = "读不到 CPU 拓扑",
                        message = "没有找到 /sys/devices/system/cpu/*/cpufreq，这台机器可能没暴露 cpufreq 节点",
                        action = { PrismButton(text = "重新读取", onClick = { reload++ }) },
                    )
                }
            } else {
                item {
                    PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Text(
                            text = if (current.clusters.isEmpty()) "未读到 cpufreq 节点" else "已识别 ${current.clusters.size} 个调度域",
                            style = PrismType.Headline,
                            color = colors.onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (current.root) "ROOT 已授权 · 可写入" else "只读模式 · cpufreq 节点属于 root，Shizuku 也写不进去",
                            style = PrismType.Footnote,
                            color = if (current.root) colors.primary else colors.warning,
                        )
                        if (!current.root) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "下面可以看当前调度状态，改参数需要先获取 ROOT。",
                                style = PrismType.Footnote,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        if (current.conflict.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text(current.conflict, style = PrismType.Footnote, color = colors.warning)
                        }
                        if (liveMhz.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "实时：" + liveMhz.joinToString("  ·  ") { (label, khz) ->
                                    "${CpuSchedule.mhz(khz)} MHz"
                                },
                                style = PrismType.Caption1,
                                color = colors.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                item { PrismSectionHeader("预设方案", first = true) }
                item {
                    PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val pairs = CpuSchedule.presets.chunked(2)
                            for (row in pairs) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    for (p in row) {
                                        PrismCard(
                                            modifier = Modifier.weight(1f),
                                            padding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                            onClick = {
                                                if (!current.root) {
                                                    toast(context, "改 CPU 调度需要 ROOT")
                                                } else if (current.clusters.isNotEmpty()) {
                                                    action = CpuAction.Preset(p, CpuSchedule.applyPreset(current.clusters, p))
                                                }
                                            },
                                        ) {
                                            Text(p.name, style = PrismType.Headline, color = colors.onSurface)
                                            Spacer(Modifier.height(2.dp))
                                            Text(p.desc, style = PrismType.Caption1, color = colors.onSurfaceVariant)
                                        }
                                    }
                                    if (row.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }

                item { PrismSectionHeader("机型库 · Uperf 参考") }
                item {
                    PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        val p = current.uperf
                        if (p == null) {
                            Text("未收录当前芯片", style = PrismType.Headline, color = colors.onSurface)
                            Spacer(Modifier.height(4.dp))
                            val body = if (CpuSchedule.uperfSize() > 0) {
                                "内置机型库有 ${CpuSchedule.uperfSize()} 款 SoC 档案，没匹配到这台机器（${current.uperfWhy}）。" +
                                    "上面的预设按频率区间比例换算，不受影响。"
                            } else {
                                "机型库没读出来（${current.uperfWhy}）。上面的预设按区间比例换算，不受影响。"
                            }
                            Text(body, style = PrismType.Footnote, color = colors.onSurfaceVariant)
                        } else {
                            Text(CpuSchedule.uperfTitle(p), style = PrismType.Headline, color = colors.onSurface)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "Uperf 机型库 · ${p.source}",
                                style = PrismType.Caption1,
                                color = colors.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(8.dp))
                            if (!current.uperfAligned) {
                                Text(
                                    "机型库记录的是 ${p.clusters.size} 个簇，实际读到 ${current.clusters.size} 个调度域（核数对不上），" +
                                        "为免写错频点，这里不套用推荐值；上面的预设仍按区间比例压频。",
                                    style = PrismType.Footnote,
                                    color = colors.warning,
                                )
                            } else {
                                current.clusters.forEachIndexed { idx, c ->
                                    val r = CpuSchedule.uperfRec(p, current.clusters, idx) ?: return@forEachIndexed
                                    Text(
                                        "${c.label()}：甜点 ${CpuSchedule.khzGhz(r[0])} · 省电 ${CpuSchedule.khzGhz(r[1])} · 空闲 ${CpuSchedule.khzGhz(r[2])}",
                                        style = PrismType.Footnote,
                                        color = colors.onSurface,
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "甜点 = 每瓦性能最好的频点（把下限抬到这里）；省电 = 日常压上限用；空闲 = 待机下限。" +
                                        "数据来自 Uperf Game Turbo 机型库（Apache-2.0）。",
                                    style = PrismType.Caption1,
                                    color = colors.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(8.dp))
                                PrismButtonRow {
                                    PrismTonalButton(
                                        text = "套用甜点区间",
                                        enabled = current.root && !busy,
                                        onClick = {
                                            val next = current.clusters.mapIndexed { idx, c ->
                                                val r = CpuSchedule.uperfRec(p, current.clusters, idx)
                                                if (r == null) c else {
                                                    val lo = c.freqList.firstOrNull() ?: c.min
                                                    val hi = c.freqList.lastOrNull() ?: c.max
                                                    val mn = pickFreq(c.freqList, CpuSchedule.ghzKhz(r[2]), lo)
                                                    val mx = pickFreq(c.freqList, CpuSchedule.ghzKhz(r[0]), hi)
                                                    c.copy(
                                                        gov = CpuSchedule.pickGov(c, ""),
                                                        min = if (mn > mx) mx else mn,
                                                        max = mx,
                                                    )
                                                }
                                            }
                                            action = CpuAction.LibPreset(0, next)
                                        },
                                    )
                                    PrismTonalButton(
                                        text = "恢复全频区间",
                                        enabled = current.root && !busy,
                                        onClick = {
                                            val next = current.clusters.map { c ->
                                                c.copy(
                                                    gov = CpuSchedule.pickGov(c, ""),
                                                    min = c.freqList.firstOrNull() ?: c.min,
                                                    max = c.freqList.lastOrNull() ?: c.max,
                                                )
                                            }
                                            action = CpuAction.LibPreset(1, next)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                item { PrismSectionHeader("调度域", caption = "${current.clusters.size} 个") }
                if (current.clusters.isEmpty()) {
                    item {
                        PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                            Text(
                                "这台设备没有暴露 cpufreq 节点（可能是内核未开放或为虚拟机）",
                                style = PrismType.Footnote,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    items(current.clusters.size) { idx ->
                        val c = current.clusters[idx]
                        PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(c.label(), style = PrismType.Headline, color = colors.onSurface)
                                    Text(
                                        "${c.count} 核 · ${c.driver.ifEmpty { "驱动未知" }} · ${c.gov.ifEmpty { "调速器未知" }}",
                                        style = PrismType.Footnote,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                                PrismTonalButton(text = "调整", onClick = { clusterMenu = c })
                            }
                            Spacer(Modifier.height(8.dp))
                            KeyValue("当前频率", "${CpuSchedule.mhz(c.cur)} MHz")
                            KeyValue("频率范围", c.freqRange())
                            if (c.max > c.min && c.max > 0) {
                                Spacer(Modifier.height(8.dp))
                                val pct = ((c.cur - c.min).toFloat() / (c.max - c.min).toFloat()).coerceIn(0.04f, 1f)
                                PrismMeter(fraction = pct, height = 6.dp)
                            }
                            val drift = CpuSchedule.driftOf(context, c)
                            if (drift != null) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    drift,
                                    style = PrismType.Caption1,
                                    color = if (drift.startsWith("已被")) colors.warning else colors.onSurfaceVariant,
                                )
                            }
                            val r = CpuSchedule.uperfRec(current.uperf, current.clusters, idx)
                            if (r != null) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "Uperf 参考：甜点 ${CpuSchedule.khzGhz(r[0])} · 省电 ${CpuSchedule.khzGhz(r[1])} · 空闲 ${CpuSchedule.khzGhz(r[2])}",
                                    style = PrismType.Caption1,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                item { PrismSectionHeader("GPU") }
                item {
                    PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        val gpu = current.gpu
                        if (!gpu.valid) {
                            Text(
                                "这台设备没有暴露 GPU 频率节点（kgsl / devfreq 都没找到）",
                                style = PrismType.Footnote,
                                color = colors.onSurfaceVariant,
                            )
                        } else {
                            Text("GPU · ${gpu.gov.ifEmpty { "调速器未知" }}", style = PrismType.Headline, color = colors.onSurface)
                            Text(gpu.dir.removePrefix("/sys/class/"), style = PrismType.Caption1, color = colors.onSurfaceVariant)
                            Spacer(Modifier.height(8.dp))
                            KeyValue("当前频率", "${CpuSchedule.mhz(gpu.cur)} MHz")
                            KeyValue("频率范围", gpu.range())
                            Spacer(Modifier.height(8.dp))
                            PrismButtonRow {
                                PrismTonalButton(
                                    text = "调整最高频率",
                                    enabled = current.root && gpu.freqs.isNotEmpty() && !busy,
                                    onClick = { pickGpu = true },
                                )
                                PrismTonalButton(
                                    text = "切换调速器",
                                    enabled = current.root && gpu.availGov.isNotBlank() && !busy,
                                    onClick = { pickGpuGov = true },
                                )
                            }
                        }
                    }
                }

                item { PrismSectionHeader("重启后保持") }
                item {
                    PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Text(
                            "系统自带的 perfd / power HAL 会在息屏、充电、切后台时把调速器改回默认值。" +
                                "只写一次一定会被覆盖，下面三项是把设置真正固定住的手段。",
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        fun toggleLock() {
                            if (!current.root) {
                                toast(context, "需要 ROOT")
                            } else {
                                action = CpuAction.Unlock
                            }
                        }
                        fun toggleBoot() {
                            if (!current.root) {
                                toast(context, "需要 ROOT")
                            } else if (current.boot) {
                                runBg("已移除开机脚本") {
                                    if (CpuSchedule.removeBootScript()) {
                                        CpuSchedule.prefs(context).edit().putBoolean(CpuSchedule.K_BOOT, false).apply()
                                        "已移除开机脚本"
                                    } else {
                                        "移除失败，检查 /data/adb/service.d 权限"
                                    }
                                }
                            } else {
                                runBg("开机脚本已安装，重启后自动生效") {
                                    CpuSchedule.installBootScript(context) ?: "开机脚本已安装，重启后自动生效"
                                }
                            }
                        }
                        fun toggleGuard() {
                            if (!current.root) {
                                toast(context, "需要 ROOT")
                            } else {
                                val next = !current.guard
                                CpuSchedule.prefs(context).edit().putBoolean(CpuSchedule.K_GUARD, next).apply()
                                if (next) CpuGuardService.start(context) else CpuGuardService.stop(context)
                                reload++
                            }
                        }
                        PrismListGroup {
                            PrismListRow(
                                title = "锁定调速器文件",
                                subtitle = "chmod 444，让 vendor 服务写不进去",
                                trailing = { PrismSwitch(checked = current.lock, onCheckedChange = { toggleLock() }) },
                                onClick = { toggleLock() },
                            )
                            PrismListRow(
                                title = "开机自动应用",
                                subtitle = if (current.bootScript) "已写入 Magisk service.d 脚本" else "需要 ROOT + Magisk / KernelSU",
                                trailing = { PrismSwitch(checked = current.boot, onCheckedChange = { toggleBoot() }) },
                                onClick = { toggleBoot() },
                            )
                            PrismListRow(
                                title = "后台守护回写",
                                subtitle = if (current.guard) "前台服务每 60 秒校验一次" else "被系统改回时自动恢复",
                                trailing = { PrismSwitch(checked = current.guard, onCheckedChange = { toggleGuard() }) },
                                onClick = { toggleGuard() },
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        PrismButtonRow {
                            PrismButton(
                                text = if (busy) "处理中…" else "立即应用当前配置",
                                enabled = current.root && !busy && CpuSchedule.hasProfile(context),
                                onClick = {
                                    runBg("已应用") {
                                        val n = CpuSchedule.enforce(context)
                                        if (n > 0) "已应用到 $n 个调度域" else {
                                            if (current.root) "应用失败，检查内核对 cpufreq 的写权限" else "需要 ROOT"
                                        }
                                    }
                                },
                            )
                            PrismTonalButton(
                                text = "还原出厂默认",
                                enabled = current.root && !busy && CpuSchedule.hasFactory(context),
                                onClick = { action = CpuAction.RestoreFactory(null) },
                            )
                            PrismTonalButton(
                                text = "查看开机脚本",
                                onClick = { scriptSheet = true },
                            )
                        }
                    }
                }

                item {
                    PrismListFooter(
                        "chmod 444 只能让普通写入失败，挡不住以内核态改寄存器的厂商驱动；" +
                            "真正稳定的组合是「开机脚本 + 锁定 + 守护」三项一起开。卸载前先关掉开机脚本，" +
                            "否则重启后仍会应用一次。",
                    )
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }

    val menuCluster = clusterMenu
    if (menuCluster != null) {
        val root = current?.root == true
        PrismModalSheet(onDismissRequest = { clusterMenu = null }) {
            PrismSheetHeader(title = menuCluster.label(), subtitle = menuCluster.freqRange())
            LazyColumn(Modifier.fillMaxWidth()) {
                item {
                    PrismListRow(
                        title = "切换调速器",
                        subtitle = "当前：${menuCluster.gov.ifEmpty { "未读到" }}",
                        enabled = root,
                        onClick = {
                            clusterMenu = null
                            pickGovernor = menuCluster
                        },
                    )
                }
                item {
                    PrismListRow(
                        title = "设置最高频率",
                        subtitle = "上限 ${CpuSchedule.mhz(menuCluster.max)} MHz",
                        enabled = root && menuCluster.freqList.isNotEmpty(),
                        onClick = {
                            clusterMenu = null
                            pickFreq = menuCluster to true
                        },
                    )
                }
                item {
                    PrismListRow(
                        title = "设置最低频率",
                        subtitle = "下限 ${CpuSchedule.mhz(menuCluster.min)} MHz",
                        enabled = root && menuCluster.freqList.isNotEmpty(),
                        onClick = {
                            clusterMenu = null
                            pickFreq = menuCluster to false
                        },
                    )
                }
                item {
                    PrismListRow(
                        title = "恢复该域出厂值",
                        subtitle = "用第一次打开本页时的快照",
                        enabled = root,
                        onClick = {
                            clusterMenu = null
                            action = CpuAction.RestoreFactory(menuCluster.cpus)
                        },
                    )
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }

    val pickingGov = pickGovernor
    if (pickingGov != null) {
        val govs = pickingGov.availGov.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        PrismModalSheet(onDismissRequest = { pickGovernor = null }) {
            PrismSheetHeader(title = "调速器 · ${pickingGov.label()}", subtitle = "当前：${pickingGov.gov.ifEmpty { "未读到" }}")
            LazyColumn(Modifier.fillMaxWidth()) {
                items(govs.size) { i ->
                    val g = govs[i]
                    PrismListRow(
                        title = g + if (g == pickingGov.gov) "（当前）" else "",
                        showDivider = i != govs.lastIndex,
                        onClick = {
                            pickGovernor = null
                            runBg("已切换为 $g") {
                                val lock = CpuSchedule.prefs(context).getBoolean(CpuSchedule.K_LOCK, false)
                                val ok = CpuSchedule.applyCluster(pickingGov, g, pickingGov.min, pickingGov.max, lock)
                                if (ok) {
                                    CpuSchedule.saveProfile(context, current?.clusters?.map {
                                        if (it.cpus == pickingGov.cpus) it.copy(gov = g) else it
                                    }.orEmpty())
                                    if (CpuSchedule.prefs(context).getBoolean(CpuSchedule.K_BOOT, false)) {
                                        CpuSchedule.installBootScript(context)
                                    }
                                    "已切换为 $g"
                                } else {
                                    "写入失败（节点拒绝或没有 ROOT）"
                                }
                            }
                        },
                    )
                }
            }
        }
    }

    val freqPick = pickFreq
    if (freqPick != null) {
        val (c, isMax) = freqPick
        val freqs = c.freqList.reversed()
        PrismModalSheet(onDismissRequest = { pickFreq = null }) {
            PrismSheetHeader(title = (if (isMax) "最高频率" else "最低频率") + " · ${c.label()}")
            LazyColumn(Modifier.fillMaxWidth()) {
                items(freqs.size) { i ->
                    val f = freqs[i]
                    PrismListRow(
                        title = "${CpuSchedule.mhz(f)} MHz" + if (f == (if (isMax) c.max else c.min)) "（当前）" else "",
                        showDivider = i != freqs.lastIndex,
                        onClick = {
                            pickFreq = null
                            runBg("已设置") {
                                var mn = if (isMax) c.min else f
                                val mx = if (isMax) f else c.max
                                if (mn > mx) mn = mx
                                val lock = CpuSchedule.prefs(context).getBoolean(CpuSchedule.K_LOCK, false)
                                val ok = CpuSchedule.applyCluster(c, c.gov, mn, mx, lock) &&
                                    true
                                if (ok) {
                                    CpuSchedule.saveProfile(context, current?.clusters?.map {
                                        if (it.cpus == c.cpus) it.copy(min = mn, max = mx) else it
                                    }.orEmpty())
                                    if (CpuSchedule.prefs(context).getBoolean(CpuSchedule.K_BOOT, false)) {
                                        CpuSchedule.installBootScript(context)
                                    }
                                    "已设置"
                                } else {
                                    "写入失败（节点拒绝或没有 ROOT）"
                                }
                            }
                        },
                    )
                }
            }
        }
    }

    if (pickGpu) {
        val gpu = current?.gpu
        PrismModalSheet(onDismissRequest = { pickGpu = false }) {
            PrismSheetHeader(title = "GPU 最高频率")
            LazyColumn(Modifier.fillMaxWidth()) {
                val freqs = gpu?.freqs?.reversed().orEmpty()
                items(freqs.size) { i ->
                    val f = freqs[i]
                    PrismListRow(
                        title = "${CpuSchedule.mhz(f)} MHz" + if (f == gpu?.max) "（当前）" else "",
                        onClick = {
                            pickGpu = false
                            runBg("已设置") {
                                CpuSchedule.setGpuMax(f)?.let { return@runBg it }
                                "已设为 ${CpuSchedule.mhz(f)} MHz"
                            }
                        },
                    )
                }
            }
        }
    }

    if (pickGpuGov) {
        val govs = current?.gpu?.availGov?.trim()?.split(Regex("\\s+"))?.filter { it.isNotEmpty() }.orEmpty()
        PrismModalSheet(onDismissRequest = { pickGpuGov = false }) {
            PrismSheetHeader(title = "GPU 调速器")
            LazyColumn(Modifier.fillMaxWidth()) {
                items(govs.size) { i ->
                    val g = govs[i]
                    PrismListRow(
                        title = g + if (g == current?.gpu?.gov) "（当前）" else "",
                        onClick = {
                            pickGpuGov = false
                            runBg("已切换为 $g") {
                                CpuSchedule.setGpuGovernor(g)?.let { return@runBg it }
                                "已切换为 $g"
                            }
                        },
                    )
                }
            }
        }
    }

    if (scriptSheet) {
        PrismModalSheet(onDismissRequest = { scriptSheet = false }) {
            PrismSheetHeader(title = "开机脚本", subtitle = CpuSchedule.BOOT_SCRIPT)
            LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                item {
                    Text(
                        CpuSchedule.scriptText(context),
                        style = PrismType.Caption1.copy(fontFamily = FontFamily.Monospace),
                        color = colors.onSurface,
                    )
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }

    when (val pending = action) {
        is CpuAction.Preset -> PrismAlert(
            title = "应用「${pending.preset.name}」",
            message = describeClusters(pending.next) + "\n\n将立即写入内核并保存为开机配置。",
            confirmText = "应用",
            destructive = true,
            onConfirm = {
                action = null
                applyClusters(current?.clusters.orEmpty(), pending.next, "已应用「${pending.preset.name}」")
            },
            onDismiss = { action = null },
        )
        is CpuAction.LibPreset -> PrismAlert(
            title = if (pending.mode == 0) "套用甜点区间" else "恢复全频区间",
            message = describeClusters(pending.next) + "\n\n将立即写入内核并保存为开机配置。",
            confirmText = "应用",
            destructive = true,
            onConfirm = {
                action = null
                applyClusters(current?.clusters.orEmpty(), pending.next, "已应用")
            },
            onDismiss = { action = null },
        )
        is CpuAction.ClusterOp -> Unit
        is CpuAction.RestoreFactory -> PrismAlert(
            title = "还原出厂调度",
            message = pending.cpus?.let { cpus -> "把 $cpus 的 governor 与频率上下限恢复成第一次打开本页时记录的值。" }
                ?: "把所有调度域的 governor 与频率上下限恢复成第一次打开本页时记录的值。",
            confirmText = "还原",
            destructive = true,
            onConfirm = {
                action = null
                runBg("已还原出厂默认") {
                    val text = CpuSchedule.factoryText(context)
                    val which = pending.cpus
                    val target = if (which == null) text else text.lineSequence()
                        .filter { it.split("|").firstOrNull()?.replace(",", " ")?.trim() == which.trim() }
                        .joinToString("\n")
                    val n = CpuSchedule.replay(context, target, false)
                    if (n > 0) "已还原 $n 个调度域" else "没有对应的出厂快照"
                }
            },
            onDismiss = { action = null },
        )
        CpuAction.Unlock -> PrismAlert(
            title = if (current?.lock == true) "解除锁定？" else "锁定调速器文件？",
            message = if (current?.lock == true) {
                "把 cpufreq 的 scaling_* 文件改回 644 可写，系统服务可以再改调速器。"
            } else {
                "把 cpufreq 的 scaling_max_freq / scaling_min_freq / scaling_governor 改回 444 只读，" +
                    "vendor 服务改不动；之后要改回来只能在这里解除锁定。"
            },
            confirmText = if (current?.lock == true) "解锁" else "锁定",
            destructive = true,
            onConfirm = {
                action = null
                val nextLock = !(current?.lock ?: false)
                CpuSchedule.prefs(context).edit().putBoolean(CpuSchedule.K_LOCK, nextLock).apply()
                runBg(if (nextLock) "已锁定" else "已解锁") {
                    if (!nextLock) {
                        current?.clusters?.forEach { CpuSchedule.unlock(it) }
                        "已解除锁定"
                    } else {
                        CpuSchedule.enforce(context)
                        "已锁定并重新写入"
                    }
                }
            },
            onDismiss = { action = null },
        )
        null -> Unit
    }
}

/** 只用于文案：把一簇列表说成人话。 */
private fun describeClusters(list: List<CpuSchedule.Cluster>): String =
    list.joinToString("\n") { c ->
        "${c.label()}：${c.gov.ifEmpty { "默认" }}，${CpuSchedule.mhz(c.min)}–${CpuSchedule.mhz(c.max)} MHz"
    }

/** 频点选择：可用表里不超过目标的最大值。 */
private fun pickFreq(freqs: LongArray, target: Long, fallback: Long): Long {
    if (freqs.isEmpty()) return fallback
    var best = freqs.first()
    for (f in freqs) if (f <= target) best = f
    return best
}
