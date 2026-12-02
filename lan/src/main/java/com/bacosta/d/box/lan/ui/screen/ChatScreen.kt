package com.bacosta.d.box.lan.ui.screen

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bacosta.d.box.lan.model.ChatMessage
import com.bacosta.d.box.lan.model.Device
import com.bacosta.d.box.lan.model.MessageDirection
import com.bacosta.d.box.lan.model.MessageKind
import com.bacosta.d.box.lan.model.MessageStatus
import com.bacosta.d.box.lan.model.TransferItem
import com.bacosta.d.box.lan.model.TransferStatus
import com.bacosta.d.box.lan.network.DiscoveryService
import com.bacosta.d.box.lan.transfer.FileUtils
import com.bacosta.d.box.lan.transfer.MessageStore
import com.bacosta.d.box.lan.transfer.TransferEngine
import com.bacosta.d.box.lan.transfer.TransferStore
import com.bacosta.d.box.lan.ui.components.MxProgress
import com.bacosta.d.box.lan.ui.components.MxRow
import com.bacosta.d.box.lan.ui.components.MxType
import com.bacosta.d.box.lan.ui.components.MxTextField
import com.bacosta.d.box.lan.ui.components.fileIcon
import com.bacosta.d.box.lan.ui.components.formatSize
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.LocalPrismSurface
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismEmptyState
import io.github.prism.ui.PrismGlyphs
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismMetrics
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSurface
import io.github.prism.ui.PrismType
import io.github.prism.ui.prismColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ChatScreen(
    deviceId: String,
    fallbackName: String,
    modifier: Modifier = Modifier,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val discovery = remember(context) { DiscoveryService.get(context) }
    val engine = remember { TransferEngine.get() }
    val messageStore = remember { MessageStore.get() }
    val transferStore = remember { TransferStore.get() }
    val clipboard = LocalClipboardManager.current
    val colors = prismColors()

    val devices by discovery.devices.collectAsStateWithLifecycle()
    val allMessages by messageStore.messages.collectAsStateWithLifecycle()
    val transfers by transferStore.transfers.collectAsStateWithLifecycle()
    val transferById = remember(transfers) { transfers.associateBy { it.id } }

    val device: Device? = remember(devices, deviceId) { devices.firstOrNull { it.id == deviceId } }
    val online = device?.isOnline == true
    val displayName = device?.name ?: fallbackName.ifBlank { "未知设备" }
    val messages = remember(allMessages, deviceId) {
        allMessages.filter { it.deviceId == deviceId }.sortedBy { it.timestamp }
    }

    var input by remember { mutableStateOf("") }
    var actionTarget by remember { mutableStateOf<ChatMessage?>(null) }
    var deleteTarget by remember { mutableStateOf<ChatMessage?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val target = device
        if (target == null) {
            errorText = "对方不在线，无法发送。"
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val files = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri: Uri -> FileUtils.copyUriToCache(context, uri) }
            }
            if (files.isNotEmpty()) {
                engine.sendFiles(target, files)
            } else {
                errorText = "读取文件失败。"
            }
        }
    }

    val resendMessage: (ChatMessage) -> Unit = { msg ->
        val target = device
        if (target == null || !target.isOnline) {
            errorText = "对方离线，无法重新发送。"
        } else when (msg.kind) {
            MessageKind.TEXT -> engine.sendText(target, msg.text.orEmpty())
            MessageKind.FILE -> scope.launch {
                val file = withContext(Dispatchers.IO) {
                    val path = msg.localPath
                    when {
                        path.isNullOrBlank() -> null
                        path.startsWith("content://") -> FileUtils.copyUriToCache(context, Uri.parse(path))
                        else -> File(path).takeIf { it.exists() }
                    }
                }
                if (file != null) {
                    engine.sendFiles(target, listOf(file))
                } else {
                    errorText = "原文件不存在，无法重发。"
                }
            }
        }
    }

    // 新消息到达时滚动到底部（reverseLayout 下 index 0 就是底部）
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            runCatching { listState.animateScrollToItem(0) }
        }
    }

    PrismScaffold(
        modifier = modifier,
        title = displayName,
        subtitle = if (online) "在线" else "离线",
        leading = {
            PrismGlyphs.Chevron(
                color = colors.onSurface,
                size = 20.dp,
                pointingRight = false,
            )
        },
        leadingOnClick = onBack,
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding()),
        ) {
            if (!online) {
                Text(
                    text = "对方离线，消息无法发送。",
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
                )
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (messages.isEmpty()) {
                    PrismEmptyState(
                        title = "开始对话吧",
                        message = "文本与文件都以消息形式直达对方，不经过服务器。",
                        seed = 5,
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        reverseLayout = true,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(messages.asReversed(), key = { it.id }) { msg ->
                            MessageBubble(
                                message = msg,
                                transfer = msg.transferId?.let { transferById[it] },
                                onLongPress = { actionTarget = msg },
                                onOpenFile = {
                                    val ok = FileUtils.open(context, msg.localPath, msg.mimeType)
                                    if (!ok) errorText = "无法打开「${msg.fileName ?: "文件"}」，文件可能已被移动或删除。"
                                },
                            )
                        }
                    }
                }
            }

            ChatInputBar(
                value = input,
                onValueChange = { input = it },
                enabled = online,
                onSend = {
                    val target = device
                    if (target != null && input.isNotBlank()) {
                        engine.sendText(target, input)
                        input = ""
                    }
                },
                onAttach = { filePicker.launch(arrayOf("*/*")) },
            )
        }
    }

    // 长按消息 = 底部操作表，不再是浮动菜单
    actionTarget?.let { msg ->
        PrismModalSheet(
            onDismissRequest = { actionTarget = null },
            skipPartiallyExpanded = true,
        ) {
            Column(Modifier.padding(bottom = 12.dp)) {
                Text(
                    text = "消息操作",
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, bottom = 8.dp),
                )
                PrismListGroup {
                    if (msg.kind == MessageKind.TEXT && !msg.text.isNullOrBlank()) {
                        MxRow(
                            title = "复制文本",
                            showDivider = true,
                            onClick = {
                                clipboard.setText(AnnotatedString(msg.text.orEmpty()))
                                actionTarget = null
                            },
                        )
                    }
                    if (msg.direction == MessageDirection.OUT) {
                        val canResend = online &&
                            (msg.kind == MessageKind.TEXT || !msg.localPath.isNullOrBlank())
                        MxRow(
                            title = "重新发送",
                            showDivider = true,
                            subtitle = if (canResend) null else "对方离线或原文件不存在",
                            onClick = {
                                actionTarget = null
                                resendMessage(msg)
                            },
                        )
                    }
                    MxRow(
                        title = "删除消息",
                        titleColor = colors.destructive,
                        onClick = {
                            deleteTarget = msg
                            actionTarget = null
                        },
                    )
                }
            }
        }
    }

    deleteTarget?.let { target ->
        PrismAlert(
            title = "删除消息",
            message = "只删除聊天记录，不会删除已接收的文件。",
            onDismiss = { deleteTarget = null },
            confirmText = "删除",
            destructive = true,
            onConfirm = {
                messageStore.remove(target.id)
                target.transferId?.let { transferStore.remove(it) }
            },
        )
    }

    errorText?.let { message ->
        PrismAlert(
            title = "提示",
            message = message,
            onDismiss = { errorText = null },
            confirmText = "知道了",
        )
    }
}

@Composable
private fun ChatInputBar(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    onSend: () -> Unit,
    onAttach: () -> Unit,
) {
    val colors = LocalPrismColors.current
    val page = PrismSurface.Page.colorOf(colors)
    Column(
        Modifier
            .fillMaxWidth()
            .background(page)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
            .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            PrismBarButton(onClick = onAttach) {
                Icon(
                    imageVector = Icons.Filled.AttachFile,
                    contentDescription = "发送文件",
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(PrismMetrics.barGlyph),
                )
            }
            MxTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.weight(1f),
                placeholder = if (enabled) "输入消息…" else "对方离线",
                enabled = enabled,
                singleLine = false,
                minHeight = PrismMetrics.buttonBar,
            )
            val canSend = enabled && value.isNotBlank()
            PrismPressSurface(
                shape = CircleShape,
                modifier = Modifier.size(PrismMetrics.buttonBar),
                fill = if (canSend) colors.primary else colors.onSurface.copy(alpha = 0.12f),
                enabled = canSend,
                delay = false,
                onClick = onSend,
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "发送",
                        tint = if (canSend) colors.onPrimary else colors.onSurface.copy(alpha = 0.38f),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(
    message: ChatMessage,
    transfer: TransferItem?,
    onLongPress: () -> Unit,
    onOpenFile: () -> Unit,
) {
    val colors = LocalPrismColors.current
    val isOut = message.direction == MessageDirection.OUT
    val fill = if (isOut) colors.primary else LocalPrismSurface.current.next.colorOf(colors)
    val ink = if (isOut) colors.onPrimary else colors.onSurface
    val canOpen = message.kind == MessageKind.FILE && message.localPath != null &&
        FileUtils.exists(LocalContext.current, message.localPath)

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (isOut) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        PrismPressSurface(
            shape = bubbleShape(out = isOut),
            modifier = Modifier.widthIn(max = 300.dp),
            fill = fill,
            delay = false,
            onClick = { if (canOpen) onOpenFile() },
            onLongClick = onLongPress,
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 9.dp)) {
                when (message.kind) {
                    MessageKind.TEXT -> Text(
                        text = message.text.orEmpty(),
                        style = PrismType.Body,
                        color = ink,
                    )
                    MessageKind.FILE -> FileBubbleContent(
                        message = message,
                        transfer = transfer,
                        ink = ink,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = formatTime(message.timestamp),
                        style = MxType.Meta,
                        color = ink.copy(alpha = 0.7f),
                    )
                    if (isOut) {
                        val statusText = when {
                            transfer?.status == TransferStatus.WAITING_ACCEPT -> "等待接收"
                            transfer?.status == TransferStatus.CONNECTING -> "连接中"
                            transfer?.status == TransferStatus.FAILED -> "失败"
                            message.status == MessageStatus.PENDING -> "发送中"
                            message.status == MessageStatus.SENT -> "已发送"
                            message.status == MessageStatus.DELIVERED -> "已送达"
                            message.status == MessageStatus.FAILED -> "失败"
                            else -> ""
                        }
                        if (statusText.isNotEmpty()) {
                            Text(
                                text = statusText,
                                style = MxType.Meta,
                                color = if (transfer?.status == TransferStatus.FAILED || message.status == MessageStatus.FAILED) {
                                    colors.onErrorContainer
                                } else {
                                    ink.copy(alpha = 0.8f)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FileBubbleContent(
    message: ChatMessage,
    transfer: TransferItem?,
    ink: Color,
) {
    val active = transfer?.isActive == true
    val detail = buildString {
        append(formatSize(message.fileSize))
        val status = when {
            transfer?.status == TransferStatus.WAITING_ACCEPT -> "等待对方接收"
            transfer?.status == TransferStatus.CONNECTING -> "连接中"
            transfer?.status == TransferStatus.TRANSFERRING -> "传输中 ${(transfer.progress * 100).toInt()}%"
            transfer?.status == TransferStatus.FAILED -> "失败"
            transfer?.status == TransferStatus.COMPLETED ->
                if (message.direction == MessageDirection.OUT) "已发送" else "已保存 · 点击打开"
            message.status == MessageStatus.FAILED -> "失败"
            message.status == MessageStatus.DELIVERED -> "已保存 · 点击打开"
            message.status == MessageStatus.PENDING -> "等待中"
            else -> ""
        }
        if (status.isNotEmpty()) {
            append(" · ")
            append(status)
        }
        if (transfer?.status == TransferStatus.TRANSFERRING && transfer.speedBps > 0) {
            append(" · ")
            append(transfer.formattedSpeed)
        }
    }

    Row(
        modifier = Modifier.widthIn(min = 180.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = fileIcon(message.mimeType),
            contentDescription = null,
            tint = ink,
            modifier = Modifier.size(24.dp),
        )
        Column(Modifier.weight(1f, fill = false)) {
            Text(
                text = message.fileName ?: "文件",
                style = MxType.Primary,
                color = ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = detail,
                style = MxType.Secondary,
                color = ink.copy(alpha = 0.75f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    if (active) {
        Spacer(Modifier.height(8.dp))
        MxProgress(
            progress = transfer?.progress ?: 0f,
            color = ink,
            track = ink.copy(alpha = 0.2f),
        )
    }
}

private fun bubbleShape(out: Boolean): RoundedCornerShape = if (out) {
    RoundedCornerShape(
        topStart = 20.dp,
        topEnd = 20.dp,
        bottomEnd = 6.dp,
        bottomStart = 20.dp,
    )
} else {
    RoundedCornerShape(
        topStart = 20.dp,
        topEnd = 20.dp,
        bottomEnd = 20.dp,
        bottomStart = 6.dp,
    )
}

private val bubbleTimeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
private fun formatTime(ts: Long): String = bubbleTimeFmt.format(Date(ts))
