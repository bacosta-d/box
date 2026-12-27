package com.bacosta.d.box

import android.os.SystemClock
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import ui.feice.mochi.basic.Text
import io.github.prism.ui.LocalPrismColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.random.Random

private data class IfaceInfo(val name: String, val addresses: List<String>)

private data class NetSnapshot(
    val ifaces: List<IfaceInfo>,
    val gateway: String?,
    val dns: List<String>,
    /** 首选地址，扫描网段与默认探测主机都用它。 */
    val preferred: String?,
    /** 首选地址所在的接口名，用来区分 Wi-Fi 与移动数据。 */
    val primaryIface: String?,
)

private data class DnsAnswer(val type: String, val value: String)

private data class DnsLookup(
    val server: String,
    val name: String,
    val latencyMs: Long,
    val answers: List<DnsAnswer>,
    val error: String? = null,
)

private data class LanDevice(val ip: String, val mac: String?)

private data class PortProbe(val port: Int, val open: Boolean)

private data class DnsPreset(val label: String, val address: String)

/** 国内常用公共 DNS；地址为空表示跟随系统。 */
private val dnsPresets = listOf(
    DnsPreset("系统", ""),
    DnsPreset("114DNS", "114.114.114.114"),
    DnsPreset("阿里", "223.5.5.5"),
    DnsPreset("腾讯", "119.29.29.29"),
    DnsPreset("百度", "180.76.76.76"),
    DnsPreset("360", "101.226.4.6"),
    DnsPreset("Cloudflare", "1.1.1.1"),
    DnsPreset("Google", "8.8.8.8"),
)

private val ipv4 = Regex("^(\\d{1,3}\\.){3}\\d{1,3}${'$'}")
private val IFACE_LINE = Regex("^\\d+:\\s+([^:@]+)")
private val GATEWAY_VIA = Regex("via\\s+(\\S+)")
private val DNS_IP = Regex("(\\d{1,3}(?:\\.\\d{1,3}){3})")
private val WHITESPACE = Regex("\\s+")

private fun systemServer(snapshot: NetSnapshot?): String =
    snapshot?.dns?.firstOrNull { ipv4.matches(it) } ?: "114.114.114.114"

/**
 * 网络诊断：本机地址、DNS 查询、局域网扫描、端口探测。
 *
 * 都是「手掌上的排查」：换 DNS 前先看结果、连不上先看同网段谁在线、
 * 服务开没开先扫端口。需要 root 的只有读取系统 DNS 与 `ip` 输出。
 */
@Composable
fun NetworkDiagPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var snapshot by remember { mutableStateOf<NetSnapshot?>(null) }
    var loading by remember { mutableStateOf(true) }
    var reload by remember { mutableIntStateOf(0) }

    val prefs = remember { BoxPrefs(context) }
    var domain by remember { mutableStateOf("") }
    // 默认解析服务器可在页面里改并记住；空串 = 跟随系统
    var server by remember { mutableStateOf(prefs.defaultDns) }
    var customDns by remember { mutableStateOf("") }
    var lookup by remember { mutableStateOf<DnsLookup?>(null) }
    var dnsBusy by remember { mutableStateOf(false) }

    var lanBusy by remember { mutableStateOf(false) }
    var devices by remember { mutableStateOf<List<LanDevice>?>(null) }
    var lanError by remember { mutableStateOf<String?>(null) }

    var host by remember { mutableStateOf("") }
    var portsText by remember { mutableStateOf("22,80,443,8080") }
    var probes by remember { mutableStateOf<List<PortProbe>?>(null) }
    var portBusy by remember { mutableStateOf(false) }
    var portError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(reload) {
        loading = true
        val fresh = withContext(Dispatchers.IO) { readNetwork() }
        snapshot = fresh
        if (host.isBlank()) {
            host = fresh.gateway ?: fresh.preferred ?: ""
        }
        loading = false
    }

    fun runLookup() {
        val name = domain.trim()
        if (name.isEmpty() || dnsBusy) return
        dnsBusy = true
        lookup = null
        scope.launch {
            val address = if (server.isEmpty()) systemServer(snapshot) else server
            val started = SystemClock.elapsedRealtime()
            val answers = ArrayList<DnsAnswer>()
            var failure: String? = null
            withContext(Dispatchers.IO) {
                runCatching { DnsClient.query(address, name, 1) }
                    .onSuccess { records -> records.forEach { answers.add(DnsAnswer("A", it)) } }
                    .onFailure { failure = it.message ?: it.toString() }
                runCatching { DnsClient.query(address, name, 28) }
                    .onSuccess { records -> records.forEach { answers.add(DnsAnswer("AAAA", it)) } }
            }
            val elapsed = SystemClock.elapsedRealtime() - started
            lookup = DnsLookup(
                server = if (server.isEmpty()) "系统（$address）" else address,
                name = name,
                latencyMs = elapsed,
                answers = answers,
                error = if (answers.isEmpty()) failure ?: "没有返回记录（域名不存在或服务器不响应）" else null,
            )
            dnsBusy = false
        }
    }

    fun scanLan() {
        val base = snapshot?.let { guessSubnet(it) }
        if (base == null || lanBusy) {
            lanError = "没有找到局域网地址，先连上 Wi-Fi"
            return
        }
        lanBusy = true
        lanError = null
        devices = null
        scope.launch {
            val found = withContext(Dispatchers.IO) { scanSubnet(base) }
            devices = found
            if (found.isEmpty()) lanError = "没有发现在线设备（也可能是网络禁止了 ICMP）"
            lanBusy = false
        }
    }

    fun runPorts() {
        val target = host.trim()
        val ports = portsText.split(',', ' ', '，')
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it in 1..65535 }
            .distinct()
            .take(64)
        if (target.isEmpty() || ports.isEmpty() || portBusy) {
            portError = "填一个主机和至少一个端口"
            return
        }
        portBusy = true
        portError = null
        probes = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                coroutineScope {
                    ports.map { port -> async { PortProbe(port, probePort(target, port)) } }.awaitAll()
                }
            }
            probes = result.sortedBy { it.port }
            portBusy = false
        }
    }

    PrismScaffold(
        title = "网络诊断",
        subtitle = when {
            loading -> "读取中…"
            snapshot?.preferred != null -> snapshot?.preferred
            else -> "本机网络"
        },
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxHelpButton(
                ToolHelp(
                    title = "网络诊断",
                    sections = listOf(
                        helpText(
                            "DNS 查询不受系统 Private DNS 影响。" +
                                "默认服务器可在本页手动输入并「设为默认」，会记在设置里。" +
                                "局域网扫描依赖 ARP 表，某些系统会限制 ARP 读取。",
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
            item {
                PrismSectionHeader("本机网络", first = true, caption = if (loading) "读取中" else null)
            }
            item {
                val current = snapshot
                if (current == null) {
                    BoxLoadingHint("读取地址与 DNS…")
                } else {
                    PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        MetricLine("接口", current.ifaces.joinToString("、") { it.name }.ifEmpty { "无" })
                        MetricLine("地址", current.preferred ?: "无")
                        MetricLine("网关", current.gateway ?: "直连（无网关）")
                        MetricLine(
                            "DNS",
                            current.dns.filter { it != "0.0.0.0" }.joinToString("  ")
                                .ifEmpty { "读取不到（部分系统需要 root）" },
                        )
                    }
                }
            }

            item {
                PrismSectionHeader(
                    "DNS 查询",
                    caption = "UDP 直连，默认 ${prefs.defaultDns.ifEmpty { "系统解析" }}",
                )
            }
            item {
                PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    PrismSearchField(
                        value = domain,
                        onValueChange = { domain = it },
                        placeholder = "输入域名，例如 github.com",
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        dnsPresets.forEach { preset ->
                            PrismChip(
                                text = preset.label,
                                selected = server == preset.address,
                                onClick = { server = preset.address },
                            )
                        }
                        if (server.isNotEmpty() && dnsPresets.none { it.address == server }) {
                            PrismChip(text = "自定义", selected = true, onClick = { })
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PrismSearchField(
                            value = customDns,
                            onValueChange = { customDns = it },
                            placeholder = "自定义 DNS，例如 1.2.4.8",
                            modifier = Modifier.weight(1f),
                        )
                        PrismTonalButton(
                            text = "使用",
                            enabled = ipv4.matches(customDns.trim()),
                            onClick = {
                                server = customDns.trim()
                                customDns = ""
                            },
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "默认：${prefs.defaultDns.ifEmpty { "系统解析" }}",
                            style = PrismType.Caption2,
                            color = LocalPrismColors.current.onSurfaceVariant,
                        )
                        PrismTonalButton(
                            text = "设为默认",
                            enabled = prefs.defaultDns != server,
                            onClick = {
                                prefs.defaultDns = server
                                toast(context, "默认 DNS：${server.ifEmpty { "系统解析" }}")
                            },
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    PrismButton(
                        text = if (dnsBusy) "查询中…" else "查询",
                        enabled = !dnsBusy && domain.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { runLookup() },
                    )
                }
            }
            val dns = lookup
            if (dns != null) {
                item {
                    PrismSectionHeader(
                        dns.name,
                        caption = "${dns.server} · ${dns.latencyMs} ms",
                    )
                }
                item {
                    if (dns.error != null) {
                        PrismListGroup {
                            PrismListRow(
                                title = "查询失败",
                                subtitle = dns.error,
                                enabled = false,
                            )
                        }
                    } else {
                        PrismListGroup {
                            dns.answers.forEachIndexed { index, answer ->
                                PrismListRow(
                                    title = answer.value,
                                    subtitle = answer.type,
                                    showDivider = index != dns.answers.lastIndex,
                                    onClick = {
                                        copyText(context, answer.value, "解析结果")
                                    },
                                )
                            }
                        }
                    }
                }
            }

            item {
                PrismSectionHeader(
                    "局域网扫描",
                    caption = "1–254 逐个 ping，再读 ARP 表",
                )
            }
            item {
                PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    val mobile = snapshot?.primaryIface?.startsWith("rmnet") == true ||
                        snapshot?.primaryIface?.startsWith("ccmni") == true
                    MetricLine("网段", snapshot?.let { guessSubnet(it) }?.let { "${it}.0/24" } ?: "未连接")
                    if (mobile) {
                        Text(
                            text = "当前走移动数据，扫不到家里的设备，连上 Wi-Fi 再扫。",
                            style = PrismType.Caption2,
                            color = LocalPrismColors.current.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                    Spacer(Modifier.height(10.dp))
                    PrismButton(
                        text = if (lanBusy) "扫描中…" else "扫描本网段",
                        enabled = !lanBusy && snapshot != null,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { scanLan() },
                    )
                }
            }
            val found = devices
            if (lanError != null) {
                item {
                    PrismListGroup {
                        PrismListRow(title = "扫描结果", subtitle = lanError, enabled = false)
                    }
                }
            }
            if (found != null && found.isNotEmpty()) {
                item {
                    PrismSectionHeader(
                        "在线设备",
                        caption = "共 ${found.size} 台",
                    )
                }
                item {
                    PrismListGroup {
                        found.forEachIndexed { index, device ->
                            PrismListRow(
                                title = device.ip,
                                subtitle = device.mac ?: "ARP 表里没有 MAC",
                                showDivider = index != found.lastIndex,
                                onClick = { copyText(context, device.ip, "地址") },
                            )
                        }
                    }
                }
            }

            item {
                PrismSectionHeader("端口探测", caption = "TCP 连接，最多 64 个")
            }
            item {
                PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    PrismSearchField(
                        value = host,
                        onValueChange = { host = it },
                        placeholder = "主机或 IP",
                    )
                    Spacer(Modifier.height(8.dp))
                    PrismSearchField(
                        value = portsText,
                        onValueChange = { portsText = it },
                        placeholder = "端口，逗号分隔",
                    )
                    Spacer(Modifier.height(10.dp))
                    PrismButton(
                        text = if (portBusy) "探测中…" else "开始探测",
                        enabled = !portBusy,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { runPorts() },
                    )
                }
            }
            val result = probes
            if (portError != null) {
                item {
                    PrismListGroup {
                        PrismListRow(title = "探测失败", subtitle = portError, enabled = false)
                    }
                }
            }
            if (result != null) {
                item {
                    val open = result.filter { it.open }
                    PrismSectionHeader(
                        "探测结果",
                        caption = "开放 ${open.size} / ${result.size}",
                    )
                }
                item {
                    PrismListGroup {
                        result.forEachIndexed { index, probe ->
                            PrismListRow(
                                title = "${probe.port}  ${if (probe.open) "开放" else "关闭"}",
                                subtitle = portHint(probe.port),
                                showDivider = index != result.lastIndex,
                            )
                        }
                    }
                }
            }

            item {
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

private fun portHint(port: Int): String = when (port) {
    22 -> "SSH"
    53 -> "DNS"
    80 -> "HTTP"
    443 -> "HTTPS"
    445 -> "SMB"
    631 -> "IPP 打印"
    1080 -> "SOCKS"
    3306 -> "MySQL"
    5037 -> "ADB"
    5555 -> "ADB over TCP"
    6379 -> "Redis"
    8080, 8000 -> "HTTP 备用"
    8443 -> "HTTPS 备用"
    9090, 8081 -> "常见面板"
    else -> ""
}

private fun readNetwork(): NetSnapshot {
    val ifaces = ArrayList<IfaceInfo>()
    val ipOut = Root.exec("ip -4 addr show 2>/dev/null", 12_000)
    var currentName: String? = null
    for (raw in ipOut.lineSequence()) {
        val line = raw.trim()
        val ifaceMatch = IFACE_LINE.find(line)
        when {
            ifaceMatch != null -> {
                val name = ifaceMatch.groupValues[1].trim()
                currentName = name
                if (name.isNotEmpty() && name != "lo") ifaces.add(IfaceInfo(name, emptyList()))
            }
            line.startsWith("inet ") -> {
                val addr = line.removePrefix("inet ").substringBefore('/').trim()
                val name = currentName ?: continue
                val index = ifaces.indexOfFirst { it.name == name }
                if (index >= 0 && addr.isNotEmpty()) {
                    ifaces[index] = ifaces[index].copy(addresses = ifaces[index].addresses + addr)
                }
            }
        }
    }

    val route = Root.exec("ip route 2>/dev/null", 8_000)
    val gateway = route.lineSequence()
        .firstOrNull { it.trim().startsWith("default") }
        ?.let { GATEWAY_VIA.find(it)?.groupValues?.get(1) }
    val preferred = ifaces
        .firstOrNull { it.name.startsWith("wlan") && it.addresses.isNotEmpty() }
        ?: ifaces.firstOrNull { it.addresses.isNotEmpty() }

    val dnsOut = Root.exec(
        "dumpsys connectivity 2>/dev/null | grep -m 6 -i 'DnsAddresses'",
        12_000,
    )
    val dns = DNS_IP.findAll(dnsOut)
        .map { it.value }
        .filter { it != "0.0.0.0" }
        .distinct()
        .take(4)
        .toList()

    return NetSnapshot(
        ifaces = ifaces,
        gateway = gateway,
        dns = dns,
        preferred = preferred?.addresses?.firstOrNull(),
        primaryIface = preferred?.name,
    )
}

private fun guessSubnet(snapshot: NetSnapshot): String? {
    val address = snapshot.preferred ?: return null
    val parts = address.split('.')
    if (parts.size != 4) return null
    return "${parts[0]}.${parts[1]}.${parts[2]}"
}

private fun probePort(host: String, port: Int): Boolean = runCatching {
    Socket().use { socket ->
        socket.connect(InetSocketAddress(host, port), 500)
        true
    }
}.getOrDefault(false)

private fun scanSubnet(base: String): List<LanDevice> {
    val alive = java.util.Collections.synchronizedList(ArrayList<String>())
    val pool = java.util.concurrent.Executors.newFixedThreadPool(32)
    val latch = java.util.concurrent.CountDownLatch(254)
    try {
        for (index in 1..254) {
            pool.execute {
                try {
                    val ip = "$base.$index"
                    if (pingOnce(ip)) alive.add(ip)
                } finally {
                    latch.countDown()
                }
            }
        }
        latch.await(70, java.util.concurrent.TimeUnit.SECONDS)
    } finally {
        pool.shutdownNow()
    }
    val arp = readArpTable()
    return synchronized(alive) { alive.toList() }
        .map { LanDevice(it, arp[it]) }
        .sortedBy { it.ip.substringAfterLast('.').toIntOrNull() ?: 0 }
}

private fun pingOnce(ip: String): Boolean = runCatching {
    val process = ProcessBuilder("ping", "-c", "1", "-W", "1", ip)
        .redirectErrorStream(true)
        .start()
    val finished = process.waitFor(1600, java.util.concurrent.TimeUnit.MILLISECONDS)
    if (!finished) process.destroy()
    finished && process.exitValue() == 0
}.getOrDefault(false)

private fun readArpTable(): Map<String, String> {
    val result = HashMap<String, String>()
    runCatching {
        File("/proc/net/arp").readLines().drop(1).forEach { line ->
            val parts = line.split(WHITESPACE)
            if (parts.size >= 4) {
                val ip = parts[0]
                val mac = parts[3]
                if (mac != "00:00:00:00:00:00") result[ip] = mac
            }
        }
    }
    return result
}

/** 极简 DNS 客户端：只发一个查询，读回 A / AAAA / CNAME。 */
private object DnsClient {

    fun query(server: String, name: String, type: Int, timeoutMs: Int = 2500): List<String> {
        val id = Random.nextInt(0xffff)
        val payload = buildQuery(id, name, type)
        DatagramSocket().use { socket ->
            socket.soTimeout = timeoutMs
            socket.send(DatagramPacket(payload, payload.size, InetAddress.getByName(server), 53))
            val buffer = ByteArray(1500)
            val packet = DatagramPacket(buffer, buffer.size)
            socket.receive(packet)
            return parse(packet.data, packet.length)
        }
    }

    private fun buildQuery(id: Int, name: String, type: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(id shr 8)
        out.write(id and 0xff)
        out.write(0x01) // RD
        out.write(0x00)
        repeat(4) {
            out.write(0x00); out.write(0x01)
        }
        for (label in name.trim('.').split('.')) {
            val bytes = label.toByteArray(Charsets.UTF_8)
            out.write(bytes.size)
            out.write(bytes)
        }
        out.write(0)
        out.write(type shr 8); out.write(type and 0xff)
        out.write(0x00); out.write(0x01)
        return out.toByteArray()
    }

    private fun parse(data: ByteArray, length: Int): List<String> {
        if (length < 12) return emptyList()
        val questionCount = u16(data, 4)
        val answerCount = u16(data, 6)
        val results = ArrayList<String>()
        var position = 12
        repeat(questionCount) {
            position = skipName(data, position)
            position += 4
        }
        repeat(answerCount) {
            position = skipName(data, position)
            if (position + 10 > length) return results
            val type = u16(data, position)
            val dataLength = u16(data, position + 8)
            val start = position + 10
            if (start + dataLength > length) return results
            when (type) {
                1 -> if (dataLength == 4) {
                    results.add(
                        (0 until 4).joinToString(".") { (data[start + it].toInt() and 0xff).toString() },
                    )
                }
                28 -> if (dataLength == 16) {
                    results.add(
                        (0 until 8).joinToString(":") { index ->
                            val high = data[start + index * 2].toInt() and 0xff
                            val low = data[start + index * 2 + 1].toInt() and 0xff
                            Integer.toHexString(high shl 8 or low)
                        },
                    )
                }
                5 -> results.add("CNAME ${readName(data, start)}")
            }
            position = start + dataLength
        }
        return results
    }

    private fun u16(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xff) shl 8) or (data[offset + 1].toInt() and 0xff)

    private fun skipName(data: ByteArray, start: Int): Int {
        var position = start
        while (position < data.size) {
            val length = data[position].toInt() and 0xff
            if (length == 0) return position + 1
            if (length and 0xC0 == 0xC0) return position + 2
            position += 1 + length
        }
        return position
    }

    private fun readName(data: ByteArray, start: Int): String {
        val labels = ArrayList<String>()
        var position = start
        var guard = 0
        while (position < data.size && guard < 32) {
            val length = data[position].toInt() and 0xff
            if (length == 0) break
            if (length and 0xC0 == 0xC0) {
                if (position + 1 >= data.size) break
                val pointer = ((length and 0x3f) shl 8) or (data[position + 1].toInt() and 0xff)
                labels.add(readName(data, pointer))
                break
            }
            position += 1
            if (position + length > data.size) break
            labels.add(String(data, position, length, Charsets.UTF_8))
            position += length
            guard++
        }
        return labels.joinToString(".")
    }
}
