package com.bacosta.d.box.lan.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bacosta.d.box.lan.model.ChatMessage
import com.bacosta.d.box.lan.model.Device
import com.bacosta.d.box.lan.model.DeviceType
import com.bacosta.d.box.lan.model.MessageDirection
import com.bacosta.d.box.lan.model.MessageKind
import com.bacosta.d.box.lan.network.DiscoveryService
import com.bacosta.d.box.lan.transfer.MessageStore
import com.bacosta.d.box.lan.settings.SettingsStore
import com.bacosta.d.box.lan.transfer.TransferStore
import com.bacosta.d.box.lan.ui.components.DeviceGlyph
import com.bacosta.d.box.lan.ui.components.MxType
import com.bacosta.d.box.lan.ui.components.MxDot
import com.bacosta.d.box.lan.ui.components.dockBottomPadding
import com.bacosta.d.box.lan.ui.components.formatRelative
import io.github.prism.ui.ListInset
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismEmptyState
import io.github.prism.ui.PrismMetrics
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismType
import io.github.prism.ui.prismColors

private data class ConversationEntry(
    val deviceId: String,
    val name: String,
    val online: Boolean,
    val lastMessage: ChatMessage?,
    val device: Device?,
    val deviceType: DeviceType,
)

/**
 * 会话列表的内容区（不含顶栏）。
 * box 的页面框架负责顶栏与返回，这里只出列表。
 */
@Composable
fun HomeContent(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    onOpenChat: (deviceId: String, name: String) -> Unit,
) {
    val context = LocalContext.current
    val discovery = remember(context) { DiscoveryService.get(context) }
    val messageStore = remember { MessageStore.get() }
    val transferStore = remember { TransferStore.get() }
    val settings = remember { SettingsStore.get() }
    val deviceTypes by settings.deviceTypesFlow.collectAsStateWithLifecycle()

    val devices by discovery.devices.collectAsStateWithLifecycle()
    val allMessages by messageStore.messages.collectAsStateWithLifecycle()
    val colors = prismColors()

    // 见过的设备类型落盘，离线会话下次打开也能画出正确的图标
    LaunchedEffect(devices) {
        devices.forEach { settings.rememberDeviceType(it.id, it.deviceType.name) }
    }

    // 会话列表 = 已发现设备 ∪ 有消息历史的设备
    val conversations = remember(devices, allMessages, deviceTypes) {
        val grouped = allMessages.groupBy { it.deviceId }
        val onlineIds = devices.map { it.id }.toSet()
        val list = mutableListOf<ConversationEntry>()
        devices.forEach { d ->
            list += ConversationEntry(
                deviceId = d.id,
                name = d.name,
                online = d.isOnline,
                lastMessage = grouped[d.id]?.maxByOrNull { it.timestamp },
                device = d,
                deviceType = d.deviceType,
            )
        }
        grouped.keys.filter { it !in onlineIds }.forEach { id ->
            val msgs = grouped[id] ?: return@forEach
            list += ConversationEntry(
                deviceId = id,
                name = msgs.firstOrNull()?.deviceName ?: "未知设备",
                online = false,
                lastMessage = msgs.maxByOrNull { it.timestamp },
                device = null,
                deviceType = deviceTypes[id]
                    ?.let { runCatching { DeviceType.valueOf(it) }.getOrNull() }
                    ?: DeviceType.UNKNOWN,
            )
        }
        list.sortedWith(
            compareByDescending<ConversationEntry> { it.lastMessage?.timestamp ?: 0L }
                .thenByDescending { it.online }
        )
    }

    // 对方重装/清数据后 deviceId 会变化：把同名旧会话合并到当前设备/最近会话
    LaunchedEffect(devices, allMessages) {
        if (allMessages.isEmpty()) return@LaunchedEffect
        val grouped = allMessages.groupBy { it.deviceId }
        val byName = grouped.entries.groupBy {
            it.value.lastOrNull()?.deviceName?.trim().orEmpty()
        }
        for ((name, entries) in byName) {
            if (name.isBlank() || entries.size <= 1) continue
            val onlineIds = devices.filter { it.isOnline && it.name.trim() == name }.map { it.id }
            val targetId = onlineIds.firstOrNull()
                ?: entries.maxByOrNull { it.value.lastOrNull()?.timestamp ?: 0L }?.key
                ?: continue
            entries.forEach { entry ->
                val oldId = entry.key
                if (oldId == targetId) return@forEach
                // 该旧 ID 仍在线上时不合并，避免把两台同名设备混在一起
                if (devices.any { it.id == oldId && it.isOnline }) return@forEach
                messageStore.migrateDevice(oldId, targetId, name)
                transferStore.migrateDevice(oldId, targetId, name)
            }
        }
    }

    var deleteTarget by remember { mutableStateOf<ConversationEntry?>(null) }

    val online = conversations.filter { it.online }
    val offline = conversations.filterNot { it.online }
    val onlineCount = devices.count { it.isOnline }

    val topPadding = contentPadding.calculateTopPadding()
    if (conversations.isEmpty()) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(top = topPadding),
            contentAlignment = Alignment.Center,
        ) {
            PrismEmptyState(
                title = "未发现设备",
                message = "确保其他设备已打开应用并连接同一 Wi-Fi。发现靠 UDP 广播，部分路由器会拦广播。",
                seed = 3,
                action = {
                    PrismButton(text = "重新扫描", onClick = { discovery.refresh() })
                },
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = topPadding,
            bottom = 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
            if (online.isNotEmpty()) {
                item { PrismSectionHeader(title = "在线", titleStyle = MxType.SecondaryEmphasized, caption = "同一 Wi-Fi 下自动发现", first = true) }
                items(online, key = { "online-${it.deviceId}" }) { entry ->
                    ConversationCard(
                        entry = entry,
                        onClick = { onOpenChat(entry.deviceId, entry.name) },
                        onLongClick = { deleteTarget = entry },
                    )
                }
            }
            if (offline.isNotEmpty()) {
                item { PrismSectionHeader(title = "历史会话", titleStyle = MxType.SecondaryEmphasized, first = online.isEmpty()) }
                items(offline, key = { "offline-${it.deviceId}" }) { entry ->
                    ConversationCard(
                        entry = entry,
                        onClick = { onOpenChat(entry.deviceId, entry.name) },
                        onLongClick = { deleteTarget = entry },
                    )
                }
            }
        item { Spacer(Modifier.height(4.dp)) }
    }

    deleteTarget?.let { entry ->
        PrismAlert(
            title = "删除会话",
            message = "只删除本机的聊天记录和传输记录，不会删除已接收的文件。在线设备仍会留在列表里。",
            onDismiss = { deleteTarget = null },
            confirmText = "删除",
            destructive = true,
            onConfirm = {
                messageStore.clearConversation(entry.deviceId)
                transferStore.removeByDevice(entry.deviceId)
                deleteTarget = null
            },
        )
    }
}

/**
 * 一个会话一张卡（不是一张卡里堆多行），左侧是设备类型字形：手机 / 平板 / 电脑 / 笔记本，
 * 只有历史会话（设备已不在发现列表里）才落到「未知设备」。
 */
@Composable
private fun ConversationCard(
    entry: ConversationEntry,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val colors = LocalPrismColors.current
    PrismCard(
        modifier = Modifier.padding(horizontal = ListInset.margin()),
        padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        onClick = onClick,
        onLongClick = onLongClick,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            InitialAvatar(name = entry.name, online = entry.online)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = entry.name,
                        style = MxType.Primary,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (entry.online) {
                        Spacer(Modifier.width(6.dp))
                        MxDot(colors.success, size = 6.dp)
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = previewOf(entry.lastMessage) ?: "点击开始对话",
                    style = MxType.Secondary,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            if (entry.lastMessage != null) {
                Text(
                    text = formatRelative(entry.lastMessage.timestamp),
                    style = MxType.Meta,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

private fun previewOf(message: ChatMessage?): String? {
    if (message == null) return null
    val prefix = if (message.direction == MessageDirection.OUT) "我：" else ""
    return when (message.kind) {
        MessageKind.TEXT -> prefix + (message.text ?: "")
        MessageKind.FILE -> "$prefix[文件] ${message.fileName ?: ""}"
    }
}
