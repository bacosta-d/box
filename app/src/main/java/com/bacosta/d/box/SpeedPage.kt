package com.bacosta.d.box

import ui.feice.mochi.icons.MochiLucideIcon

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import ui.feice.mochi.basic.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

private enum class SpeedPhase(val label: String, val hint: String, val progress: Float) {
    Idle("待测", "点开始，依次跑延迟、下行、上行", 0f),
    Locating("定位", "读取 Cloudflare 接入点", 0.08f),
    Latency("延迟", "空请求往返，测 RTT 与抖动", 0.22f),
    Download("下行", "持续拉取数据，测下载带宽", 0.55f),
    Upload("上行", "持续上传数据，测上传带宽", 0.88f),
    Done("完成", "本次结果如下", 1f),
    Failed("失败", "检查网络或稍后再试", 0f),
}

@Composable
fun SpeedPage(onBack: () -> Unit) {
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var phase by remember { mutableStateOf(SpeedPhase.Idle) }
    var server by remember { mutableStateOf<CloudflareSpeed.Server?>(null) }
    var latency by remember { mutableStateOf<CloudflareSpeed.Latency?>(null) }
    var down by remember { mutableStateOf<CloudflareSpeed.Throughput?>(null) }
    var up by remember { mutableStateOf<CloudflareSpeed.Throughput?>(null) }
    var liveMbps by remember { mutableStateOf(0.0) }
    var liveBytes by remember { mutableStateOf(0L) }
    var liveMs by remember { mutableStateOf(0L) }
    var error by remember { mutableStateOf<String?>(null) }

    val running = phase == SpeedPhase.Locating || phase == SpeedPhase.Latency ||
        phase == SpeedPhase.Download || phase == SpeedPhase.Upload

    fun start() {
        if (running) return
        scope.launch {
            error = null
            server = null
            latency = null
            down = null
            up = null
            liveMbps = 0.0
            liveBytes = 0L
            liveMs = 0L
            try {
                phase = SpeedPhase.Locating
                server = withTimeoutOrNull(8000) { CloudflareSpeed.locate() }

                phase = SpeedPhase.Latency
                latency = withTimeout(20_000) { CloudflareSpeed.latency() }

                phase = SpeedPhase.Download
                down = withTimeout(20_000) {
                    CloudflareSpeed.download { tick ->
                        liveMbps = tick.mbps
                        liveBytes = tick.bytes
                        liveMs = tick.ms
                    }
                }

                liveMbps = 0.0
                liveBytes = 0L
                liveMs = 0L
                phase = SpeedPhase.Upload
                up = withTimeout(20_000) {
                    CloudflareSpeed.upload { tick ->
                        liveMbps = tick.mbps
                        liveBytes = tick.bytes
                        liveMs = tick.ms
                    }
                }

                phase = SpeedPhase.Done
            } catch (e: TimeoutCancellationException) {
                error = "阶段超时：网络没有响应"
                phase = SpeedPhase.Failed
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: e.toString()
                phase = SpeedPhase.Failed
            }
        }
    }

    val headline = when (phase) {
        SpeedPhase.Idle, SpeedPhase.Failed -> "—"
        SpeedPhase.Locating -> "…"
        SpeedPhase.Latency -> latency?.let { "%.0f".format(it.minMs) } ?: "…"
        SpeedPhase.Download, SpeedPhase.Upload ->
            if (liveMbps > 0.0) "%.1f".format(liveMbps) else "…"
        SpeedPhase.Done -> down?.let { "%.1f".format(it.mbps) } ?: "—"
    }
    val unit = when (phase) {
        SpeedPhase.Idle, SpeedPhase.Done -> "Mbps"
        SpeedPhase.Locating -> ""
        SpeedPhase.Latency -> "ms"
        SpeedPhase.Download, SpeedPhase.Upload -> "Mbps"
        SpeedPhase.Failed -> ""
    }
    val caption = when (phase) {
        SpeedPhase.Download, SpeedPhase.Upload ->
            "%.1f MB · %.1f 秒".format(liveBytes / 1_048_576.0, liveMs / 1000.0)
        SpeedPhase.Latency -> "取最快一次，抖动为相邻差均值"
        else -> phase.hint
    }
    val tint = when {
        phase == SpeedPhase.Failed -> colors.error
        phase == SpeedPhase.Done -> colors.success
        running -> colors.primary
        else -> colors.onSurfaceVariant
    }

    PrismScaffold(
        title = "Cloudflare 测速",
        subtitle = server?.let { "${it.colo} · ${it.loc}" } ?: "延迟、下行与上行",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxHelpButton(
                ToolHelp(
                    title = "Cloudflare 测速",
                    sections = listOf(
                        helpText(
                            "走 speed.cloudflare.com 的官方端点：延迟 6 次往返，" +
                                "下行按 25 MB 分块、上行持续写入，各 6 秒；" +
                                "开着代理时测到的是代理链路，不代表直连速度。",
                        ),
                    ),
                ),
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = 40.dp,
            ),
        ) {
            item {
                PrismCard(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    padding = PaddingValues(20.dp),
                    radius = PrismCorners.dashboardCard,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MochiLucideIcon(
                            name = "gauge",
                            contentDescription = null,
                            tint = colors.onSurfaceVariant,
                            size = 22.dp,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("本次测速", style = PrismType.Headline, color = colors.onSurface)
                        Spacer(Modifier.weight(1f))
                        StatusPill(phase.label, tint)
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = headline,
                            style = PrismType.Display,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            softWrap = false,
                        )
                        if (unit.isNotEmpty()) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = unit,
                                style = PrismType.Footnote,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 7.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = error ?: caption,
                        style = PrismType.Footnote,
                        color = if (error != null) colors.error else colors.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(14.dp))
                    Meter(phase.progress)
                    Spacer(Modifier.height(16.dp))
                    PrismButton(
                        text = when {
                            running -> "测速中…"
                            phase == SpeedPhase.Done || phase == SpeedPhase.Failed -> "重新测速"
                            else -> "开始测速"
                        },
                        onClick = { start() },
                        enabled = !running,
                    )
                }
            }

            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    StatBlock(
                        title = "下行",
                        value = down?.let { "%.1f".format(it.mbps) } ?: "—",
                        caption = down?.let { "%.0f MB / %.1f s".format(it.bytes / 1_048_576.0, it.ms / 1000.0) }
                            ?: "Mbps",
                        modifier = Modifier.weight(1f),
                    )
                    StatBlock(
                        title = "上行",
                        value = up?.let { "%.1f".format(it.mbps) } ?: "—",
                        caption = up?.let { "%.0f MB / %.1f s".format(it.bytes / 1_048_576.0, it.ms / 1000.0) }
                            ?: "Mbps",
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    StatBlock(
                        title = "延迟",
                        value = latency?.let { "%.0f".format(it.minMs) } ?: "—",
                        caption = "ms",
                        modifier = Modifier.weight(1f),
                    )
                    StatBlock(
                        title = "抖动",
                        value = latency?.let { "%.0f".format(it.jitterMs) } ?: "—",
                        caption = "ms",
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            item {
                PrismSectionHeader("服务器")
                PrismListGroup {
                    val s = server
                    PrismListRow(
                        title = "接入点",
                        subtitle = s?.let { "Cloudflare 边缘节点 ${it.colo}" } ?: "未读取到（测速不受影响）",
                        showDivider = true,
                        trailing = {
                            Text(
                                text = s?.loc ?: "—",
                                style = PrismType.Footnote,
                                color = colors.onSurfaceVariant,
                            )
                        },
                    )
                    PrismListRow(
                        title = "出口 IP",
                        subtitle = "Cloudflare 看到的来源地址",
                        showDivider = true,
                        trailing = {
                            Text(
                                text = s?.ip ?: "—",
                                style = PrismType.Footnote,
                                color = colors.onSurfaceVariant,
                            )
                        },
                    )
                    PrismListRow(
                        title = "协议",
                        subtitle = "访问 speed.cloudflare.com 用的版本",
                        trailing = {
                            Text(
                                text = s?.let { "${it.http} / ${it.tls}" } ?: "—",
                                style = PrismType.Footnote,
                                color = colors.onSurfaceVariant,
                            )
                        },
                    )
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
