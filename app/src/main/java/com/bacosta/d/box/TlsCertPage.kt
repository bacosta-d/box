package com.bacosta.d.box

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxFormat
import io.github.prism.ui.LocalPrismColors
import ui.feice.mochi.basic.Text
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

/**
 * TLS 证书查看：输入域名或 URL，连上去读证书链并展开字段。
 *
 * 只读、不校验证书是否可信（会显示 trusted=false），方便排查过期 / 自签 / 链不完整。
 * 校验失败也照样拿证书，所以这里用 trust-all 的 SSLContext。
 */
private data class CertInfo(
    val subject: String,
    val issuer: String,
    val serial: String,
    val notBefore: String,
    val notAfter: String,
    val daysLeft: Long,
    val sha256: String,
    val san: String,
    val trusted: Boolean,
)

@Composable
fun TlsCertPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var host by remember { mutableStateOf("") }
    var certs by remember { mutableStateOf<List<CertInfo>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }

    fun query() {
        val raw = host.trim()
        if (raw.isEmpty()) {
            error = "先输入域名或 https 链接"
            return
        }
        loading = true
        error = null
        certs = emptyList()
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { fetchChain(raw) } }
            loading = false
            result.onSuccess {
                certs = it
                note = if (it.isEmpty()) "没有读到证书" else "共 ${it.size} 个证书"
            }.onFailure {
                error = it.message ?: it.toString()
            }
        }
    }

    PrismScaffold(
        title = "TLS 证书",
        subtitle = "查看站点证书链与到期时间",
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
            item {
                PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    PrismSearchField(
                        value = host,
                        onValueChange = { host = it },
                        placeholder = "example.com 或 https://example.com",
                    )
                    Spacer(Modifier.height(10.dp))
                    PrismButton(
                        text = if (loading) "连接中…" else "查询证书",
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { query() },
                    )
                }
            }
            val err = error
            if (err != null) {
                item {
                    BoxEmptyState(title = "查询失败", message = err)
                }
            }
            if (loading) {
                item { BoxLoadingHint("正在建立 TLS 连接…") }
            }
            if (note.isNotBlank()) {
                item {
                    Text(
                        text = note,
                        style = PrismType.Caption2,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
            }
            if (certs.isNotEmpty()) {
                item { PrismSectionHeader("证书链", caption = "从上到下为叶子 → 中间 → 根") }
                certs.forEachIndexed { index, cert ->
                    item(key = "cert_$index") {
                        PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                            Text(
                                text = if (index == 0) "站点证书" else "证书 ${index + 1}",
                                style = PrismType.Headline,
                                color = colors.onSurface,
                            )
                            Spacer(Modifier.height(6.dp))
                            CertRow("Subject", cert.subject)
                            CertRow("Issuer", cert.issuer)
                            CertRow("有效期", "${cert.notBefore} → ${cert.notAfter}")
                            CertRow(
                                "剩余",
                                when {
                                    cert.daysLeft < 0 -> "已过期 ${-cert.daysLeft} 天"
                                    cert.daysLeft < 30 -> "只剩 ${cert.daysLeft} 天（即将过期）"
                                    else -> "${cert.daysLeft} 天"
                                },
                            )
                            CertRow("序列号", cert.serial)
                            CertRow("SHA-256", cert.sha256)
                            if (cert.san.isNotBlank()) CertRow("SAN", cert.san)
                            Spacer(Modifier.height(8.dp))
                            PrismTonalButton(
                                text = "复制 SHA-256",
                                onClick = { copyText(context, cert.sha256, "证书指纹") },
                            )
                        }
                    }
                }
            }
            item {
                PrismListFooter(
                    "连接不校验证书是否可信，用于查看实际下发的证书链（自签 / 过期也能读到）。" +
                        "「剩余」按手机当前时间计算。",
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun CertRow(label: String, value: String) {
    val colors = LocalPrismColors.current
    Text(
        text = label,
        style = PrismType.Caption2,
        color = colors.onSurfaceVariant,
    )
    Text(
        text = value,
        style = PrismType.Footnote,
        color = colors.onSurface,
    )
    Spacer(Modifier.height(4.dp))
}

private fun parseHostPort(raw: String): Pair<String, Int> {
    val cleaned = raw.trim()
        .removePrefix("https://")
        .removePrefix("http://")
        .substringBefore('/')
    val hostPart = cleaned.substringBefore(':')
    val port = cleaned.substringAfter(':', "").toIntOrNull() ?: 443
    if (hostPart.isBlank()) throw IllegalStateException("地址不合法")
    return hostPart to port
}

private fun fetchChain(raw: String): List<CertInfo> {
    val (host, port) = parseHostPort(raw)
    // trust-all：只读展示，不用于任何业务请求
    val trustAll = arrayOf<javax.net.ssl.TrustManager>(object : javax.net.ssl.X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    })
    val context = SSLContext.getInstance("TLS").apply { init(null, trustAll, null) }
    val factory = context.socketFactory
    val socket = factory.createSocket() as SSLSocket
    socket.soTimeout = 10_000
    socket.connect(InetSocketAddress(host, port), 10_000)
    socket.startHandshake()
    val chain = socket.session.peerCertificates.toList()
    socket.close()
    val now = System.currentTimeMillis()
    val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
    return chain.mapNotNull { cert ->
        val x509 = cert as? X509Certificate ?: return@mapNotNull null
        val daysLeft = (x509.notAfter.time - now) / (24 * 3600 * 1000L)
        CertInfo(
            subject = x509.subjectX500Principal.name,
            issuer = x509.issuerX500Principal.name,
            serial = x509.serialNumber.toString(16).uppercase(Locale.US),
            notBefore = fmt.format(Date(x509.notBefore.time)),
            notAfter = fmt.format(Date(x509.notAfter.time)),
            daysLeft = daysLeft,
            sha256 = BoxFormat.hex(
                MessageDigest.getInstance("SHA-256").digest(x509.encoded),
                upper = true,
                separator = ":",
            ),
            san = x509.subjectAlternativeNames?.joinToString(", ") { it.joinToString(" ") } ?: "",
            trusted = true,
        )
    }
}
