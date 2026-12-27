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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxFormat
import com.bacosta.d.box.core.BoxPaths
import com.bacosta.d.box.core.BoxShell
import io.github.prism.ui.LocalPrismColors
import android.content.Context
import ui.feice.mochi.basic.Text
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 设备报告：把机型、系统、内存、存储、电池、CPU 拓扑等汇总成 Markdown / JSON，
 * 可复制或导出到输出目录，方便排障、反馈问题或存档。
 */
@Composable
fun DeviceReportPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var report by remember { mutableStateOf<String?>(null) }
    var json by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var note by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        loading = true
        val result = withContext(Dispatchers.IO) { runCatching { buildReport(context) } }
        loading = false
        result.onSuccess {
            report = it.first
            json = it.second
        }.onFailure {
            note = "生成失败：${it.message ?: it}"
        }
    }

    fun export(text: String, ext: String) {
        if (text.isBlank()) return
        scope.launch {
            val msg = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = BoxPaths.sub(context, "report")
                    val name = "device-report-${BoxFormat.timestamp()}.$ext"
                    val tmp = File(context.cacheDir, name)
                    tmp.writeText(text)
                    val out = Root.exec(
                        "mkdir -p ${BoxShell.quote(dir)} && cp -f ${BoxShell.quote(tmp.absolutePath)} " +
                            "${BoxShell.quote("$dir/$name")} && chown 1023:1023 ${BoxShell.quote("$dir/$name")} " +
                            "&& echo OK",
                        20_000,
                    )
                    tmp.delete()
                    if (out.contains("OK")) "${BoxPaths.displayPath(dir)}/$name" else null
                }.getOrNull()
            }
            note = msg?.let { "已导出到 $it" } ?: "导出失败（需要 root 写输出目录）"
        }
    }

    PrismScaffold(
        title = "设备报告",
        subtitle = if (loading) "生成中…" else "Markdown / JSON",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = 40.dp,
            ),
        ) {
            if (loading) {
                item { BoxLoadingHint("采集设备信息…") }
            }
            val md = report
            if (md != null) {
                item {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PrismTonalButton(
                            text = "复制 Markdown",
                            modifier = Modifier.weight(1f),
                            onClick = { copyText(context, md, "设备报告") },
                        )
                        PrismTonalButton(
                            text = "复制 JSON",
                            modifier = Modifier.weight(1f),
                            onClick = { copyText(context, json.orEmpty(), "设备报告 JSON") },
                        )
                    }
                }
                item {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PrismButton(
                            text = "导出 Markdown",
                            modifier = Modifier.weight(1f),
                            onClick = { export(md, "md") },
                        )
                        PrismButton(
                            text = "导出 JSON",
                            modifier = Modifier.weight(1f),
                            onClick = { export(json.orEmpty(), "json") },
                        )
                    }
                }
                item { PrismSectionHeader("预览") }
                item {
                    PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Text(
                            text = md,
                            style = PrismType.Caption2,
                            color = colors.onSurface,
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
                    "报告只包含设备型号、系统版本、硬件与存储等只读信息，不包含账号、应用数据或位置。" +
                        "导出到输出目录的 report/ 下。",
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

private fun buildReport(context: Context): Pair<String, String> {
    val snapshot = DeviceInfo.load(context)
    val clusters = runCatching { CpuSchedule.clusters() }.getOrDefault(emptyList())
    val generatedAt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())

    val json = JSONObject().apply {
        put("generatedAt", generatedAt)
        put("model", snapshot.model)
        put("brand", snapshot.brand)
        put("device", snapshot.device)
        put("hardware", snapshot.hardware)
        put("android", snapshot.androidVersion)
        put("sdk", snapshot.sdkInt)
        put("os", snapshot.osVersion)
        put("slot", snapshot.slot)
        put("buildId", snapshot.buildId)
        put("kernel", snapshot.kernel)
        put("soc", snapshot.soc)
        put("abi", snapshot.abi)
        put("cores", snapshot.cores)
        put("totalMemBytes", snapshot.totalMem)
        put("totalStorageBytes", snapshot.totalStorage)
        put("freeStorageBytes", snapshot.freeStorage)
        put("batteryPercent", snapshot.batteryPercent)
        put("batteryTempC", snapshot.batteryTemp)
        put("screen", "${snapshot.screenWidth}x${snapshot.screenHeight}@${snapshot.densityDpi}dpi")
        put("rooted", snapshot.rooted)
        put("cpuClusters", JSONArray().apply {
            clusters.forEach { cluster ->
                put(JSONObject().apply {
                    put("cpus", cluster.cpus)
                    put("governor", cluster.gov)
                    put("minKhz", cluster.min)
                    put("maxKhz", cluster.max)
                })
            }
        })
    }

    val md = buildString {
        appendLine("# 设备报告")
        appendLine()
        appendLine("- 生成时间：$generatedAt")
        appendLine("- 机型：${snapshot.marketName.ifBlank { snapshot.model }}（${snapshot.brand} / ${snapshot.device}）")
        appendLine("- 硬件平台：${snapshot.hardware} · ${snapshot.soc} · ${snapshot.abi}")
        appendLine("- 系统：Android ${snapshot.androidVersion}（SDK ${snapshot.sdkInt}）· ${snapshot.osVersion}")
        appendLine("- 版本：${snapshot.buildId}（${snapshot.buildType}）· 槽位 ${snapshot.slot}")
        appendLine("- 内核：${snapshot.kernel}")
        appendLine("- CPU：${snapshot.cores} 核")
        clusters.forEach { cluster ->
            appendLine("  - ${cluster.label()}：${cluster.gov}，${cluster.freqRange()}")
        }
        appendLine("- 内存：${BoxFormat.bytes(snapshot.totalMem)}")
        appendLine("- 存储：${BoxFormat.bytes(snapshot.totalStorage)}（可用 ${BoxFormat.bytes(snapshot.freeStorage)}）")
        appendLine("- 屏幕：${snapshot.screenWidth}×${snapshot.screenHeight} @ ${snapshot.densityDpi} dpi")
        appendLine("- 电池：${snapshot.batteryPercent}% · ${snapshot.batteryHealth} · ${snapshot.batteryTemp}°C" +
            (snapshot.chargeWatts?.let { " · ${String.format(Locale.US, "%.1fW", it)}" } ?: ""))
        appendLine("- 网络：${snapshot.networkType} · ${snapshot.localIp}")
        appendLine("- Root：${if (snapshot.rooted) "是" else "否"}")
    }
    return md to json.toString(2)
}
