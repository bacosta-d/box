package com.bacosta.d.box

import ui.feice.mochi.icons.MochiLucideIcon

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.mail.TempMailApi
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSheetHeader
import io.github.prism.ui.PrismSpinner
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.Date
import java.util.Locale

/**
 * 临时邮箱：jjjyu1940/-app 的 Mail.tm Web Client 在 box 里的原生实现。
 *
 * 生成地址、轮询收件箱、阅读正文、复制地址、销毁邮箱；会话存在私有目录，
 * 重启后可直接回到原邮箱（token 过期时用密码自动换新的）。
 */
@Composable
fun TempMailPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    val store = remember { TempMailApi.Store(context) }

    var session by remember { mutableStateOf(store.session) }
    var mails by remember { mutableStateOf<List<TempMailApi.Mail>>(emptyList()) }
    var detail by remember { mutableStateOf<TempMailApi.Mail?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var intervalMs by remember { mutableIntStateOf(3000) }
    val known = remember { mutableSetOf<String>() }

    suspend fun refresh(current: TempMailApi.Session, showError: Boolean = false) {
        try {
            val list = TempMailApi.messages(current.token)
            val fresh = list.filter { it.id !in known }
            if (fresh.isNotEmpty() && known.isNotEmpty()) {
                toast(context, "收到 ${fresh.size} 封新邮件")
                intervalMs = maxOf(2000, intervalMs - 1000)
            } else if (fresh.isEmpty()) {
                intervalMs = minOf(15000, intervalMs + 500)
            }
            list.forEach { known.add(it.id) }
            mails = list
            error = null
        } catch (e: Exception) {
            if (e is TempMailApi.ApiException && e.message == "会话已过期") {
                val token = TempMailApi.refreshToken(current.address, current.password)
                if (token != null) {
                    store.updateToken(token)
                    session = current.copy(token = token)
                    mails = TempMailApi.messages(token)
                    error = null
                    return
                }
            }
            if (showError) error = e.message ?: "刷新失败"
        }
    }

    suspend fun generate() {
        busy = true
        error = null
        val created = runCatching { TempMailApi.createSession() }
        created.onSuccess { newSession ->
            store.session = newSession
            session = newSession
            known.clear()
            mails = emptyList()
            intervalMs = 3000
            toast(context, "已生成 ${newSession.address}")
            refresh(newSession)
        }.onFailure { error = it.message ?: "生成失败" }
        busy = false
    }

    suspend fun destroy() {
        val current = session ?: return
        busy = true
        TempMailApi.deleteAccount(current)
        store.session = null
        session = null
        mails = emptyList()
        known.clear()
        detail = null
        busy = false
        toast(context, "邮箱已销毁")
    }

    LaunchedEffect(session?.token) {
        val current = session ?: return@LaunchedEffect
        refresh(current, showError = true)
        while (true) {
            delay(intervalMs.toLong())
            refresh(current)
        }
    }

    PrismScaffold(
        title = "临时邮箱",
        subtitle = session?.address ?: "尚未生成邮箱",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            if (busy) PrismBarButton(onClick = {}) { PrismSpinner() }
            if (session != null) {
                PrismBarButton(onClick = {
                    val current = session ?: return@PrismBarButton
                    scope.launch { refresh(current, showError = true); toast(context, "已刷新") }
                }) { MochiLucideIcon(
                    name = "rotate-cw",
                    contentDescription = "刷新",
                    tint = colors.onSurface,
                    size = 22.dp,
                    modifier = Modifier.size(22.dp),
                ) }
                PrismBarButton(onClick = {
                    detail = null
                    scope.launch { destroy() }
                }) { MochiLucideIcon(
                    name = "trash",
                    contentDescription = "销毁邮箱",
                    tint = colors.onSurface,
                    size = 22.dp,
                    modifier = Modifier.size(22.dp),
                ) }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            // 独立路由页：底部没有浮动 Dock，别留 108dp 的空档。
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding(),
                bottom = 40.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item(key = "hero") {
                PrismCard(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    padding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                ) {
                    val address = session?.address
                    if (address == null) {
                        Text(
                            text = "生成一个临时邮箱，用来接收验证码与一次性邮件。",
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(12.dp))
                        PrismButton(
                            text = if (busy) "生成中…" else "生成临时邮箱",
                            enabled = !busy,
                            onClick = { scope.launch { generate() } },
                        )
                    } else {
                        Text(text = "邮箱地址", style = PrismType.Footnote, color = colors.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = address,
                            style = PrismType.Headline,
                            color = colors.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrismTonalButton(
                                text = "复制",
                                modifier = Modifier.weight(1f),
                                onClick = { copyText(context, address, "邮箱地址") },
                                leading = { MochiLucideIcon(
                                    name = "copy",
                                    contentDescription = null,
                                    tint = colors.onSurfaceVariant,
                                    size = 22.dp,
                                    modifier = Modifier.size(18.dp),
                                ) },
                            )
                            PrismTonalButton(
                                text = "换一个",
                                modifier = Modifier.weight(1f),
                                enabled = !busy,
                                onClick = { scope.launch { destroy(); generate() } },
                                leading = { MochiLucideIcon(
                                    name = "rotate-cw",
                                    contentDescription = null,
                                    tint = colors.onSurfaceVariant,
                                    size = 22.dp,
                                    modifier = Modifier.size(18.dp),
                                ) },
                            )
                        }
                    }
                    if (error != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(text = error ?: "", style = PrismType.Footnote, color = colors.primary)
                    }
                }
            }

            item(key = "inbox-header") {
                PrismSectionHeader("收件箱（${mails.size}）", first = true)
            }
            if (mails.isEmpty()) {
                item(key = "inbox-empty") {
                    Text(
                        text = if (session == null) "生成邮箱后开始接收邮件" else "等待邮件…",
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    )
                }
            } else {
                item(key = "inbox-list") {
                    PrismListGroup {
                        mails.forEachIndexed { index, mail ->
                            PrismListRow(
                                title = mail.fromName,
                                subtitle = buildString {
                                    append(mail.subject)
                                    if (mail.preview.isNotBlank()) append("，").append(mail.preview)
                                },
                                showDivider = index != mails.lastIndex,
                                onClick = {
                                    scope.launch {
                                        val full = TempMailApi.message(session?.token ?: "", mail.id)
                                        if (full != null) {
                                            detail = full.copy(body = full.body.ifBlank { mail.body })
                                        } else {
                                            toast(context, "读取邮件失败")
                                        }
                                    }
                                },
                                trailing = {
                                    Text(
                                        text = shortTime(mail.createdAt),
                                        style = PrismType.Footnote,
                                        color = if (mail.seen) colors.onSurfaceVariant else colors.primary,
                                    )
                                },
                            )
                        }
                    }
                }
            }

            item(key = "footer") {
                Text(
                    text = "基于 Mail.tm 公共服务，仅供临时接收验证码，请勿用于重要或敏感通信。",
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                )
            }
        }
    }

    val mail = detail
    if (mail != null) {
        PrismModalSheet(
            onDismissRequest = { detail = null },
            skipPartiallyExpanded = true,
        ) {
            PrismSheetHeader(title = mail.subject)
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            ) {
                Text(
                    text = "${mail.fromName} <${mail.fromAddress}> · ${mail.createdAt}",
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Text(text = mail.body, style = PrismType.Body, color = colors.onSurface)
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

private fun shortTime(iso: String): String = try {
    val format = java.text.SimpleDateFormat("HH:mm", Locale.getDefault())
    format.format(Date.from(Instant.parse(iso)))
} catch (_: Exception) {
    ""
}
