package com.bacosta.d.box.lan.ui.screen

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bacosta.d.box.lan.model.TransferDirection
import com.bacosta.d.box.lan.model.TransferItem
import com.bacosta.d.box.lan.model.TransferStatus
import com.bacosta.d.box.lan.transfer.FileUtils
import com.bacosta.d.box.lan.transfer.TransferEngine
import com.bacosta.d.box.lan.transfer.TransferStore
import com.bacosta.d.box.lan.ui.components.MxAction
import com.bacosta.d.box.lan.ui.components.MxProgress
import com.bacosta.d.box.lan.ui.components.MxRow
import com.bacosta.d.box.lan.ui.components.MxType
import com.bacosta.d.box.lan.ui.components.dockBottomPadding
import com.bacosta.d.box.lan.ui.components.fileIcon
import com.bacosta.d.box.lan.ui.components.formatRelative
import com.bacosta.d.box.lan.ui.components.formatSize
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismEmptyState
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.prismColors
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.Icon
import io.github.prism.ui.PrismAlert

/** 传输记录的内容区（不含顶栏），由 box 的页面框架承载。 */
@Composable
fun TransfersContent(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    val context = LocalContext.current
    val store = remember { TransferStore.get() }
    val engine = remember { TransferEngine.get() }
    val transfers by store.transfers.collectAsStateWithLifecycle()
    val colors = prismColors()

    var errorText by remember { mutableStateOf<String?>(null) }

    val active = remember(transfers) {
        transfers.filter { it.isActive || it.status == TransferStatus.WAITING_ACCEPT }
            .sortedByDescending { it.startTime }
    }
    val finished = remember(transfers, active) {
        val activeIds = active.map { it.id }.toSet()
        transfers.filterNot { it.id in activeIds }.sortedByDescending { it.startTime }
    }

    val topPadding = contentPadding.calculateTopPadding()
    if (transfers.isEmpty()) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(top = topPadding),
            contentAlignment = Alignment.Center,
        ) {
            PrismEmptyState(
                title = "暂无传输记录",
                message = "在会话里发送或接收文件后，记录会按时间显示在这里。",
                seed = 7,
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
    ) {
            if (active.isNotEmpty()) {
                item { PrismSectionHeader(title = "进行中", titleStyle = MxType.SecondaryEmphasized, first = true) }
                item {
                    PrismListGroup {
                        active.forEachIndexed { index, item ->
                            TransferRow(
                                item = item,
                                showDivider = index != active.lastIndex,
                                onCancel = { engine.cancel(item.id) },
                            )
                        }
                    }
                }
            }
            if (finished.isNotEmpty()) {
                item { PrismSectionHeader(title = "已完成", titleStyle = MxType.SecondaryEmphasized, first = active.isEmpty()) }
                item {
                    PrismListGroup {
                        finished.forEachIndexed { index, item ->
                            TransferRow(
                                item = item,
                                showDivider = index != finished.lastIndex,
                                onOpen = {
                                    val ok = FileUtils.open(context, item.localPath, item.mimeType)
                                    if (!ok) errorText = "无法打开「${item.fileName}」，文件可能已被移动或删除。"
                                },
                            )
                        }
                    }
                }
            }
        }

    errorText?.let { message ->
        PrismAlert(
            title = "打开失败",
            message = message,
            onDismiss = { errorText = null },
            confirmText = "知道了",
        )
    }
}

@Composable
private fun TransferRow(
    item: TransferItem,
    showDivider: Boolean,
    onCancel: (() -> Unit)? = null,
    onOpen: (() -> Unit)? = null,
) {
    val colors = LocalPrismColors.current
    val active = item.isActive || item.status == TransferStatus.WAITING_ACCEPT
    val statusColor: Color = when (item.status) {
        TransferStatus.WAITING_ACCEPT -> colors.warning
        TransferStatus.FAILED -> colors.error
        TransferStatus.COMPLETED -> colors.primary
        TransferStatus.CANCELLED, TransferStatus.PENDING -> colors.onSurfaceVariant
        else -> colors.primary
    }

    val detail = buildString {
        append(if (item.direction == TransferDirection.SEND) "发送" else "接收")
        append(" · ")
        append(formatSize(item.fileSize))
        append(" · ")
        if (active) {
            if (item.speedBps > 0) {
                append(item.formattedSpeed)
                append(" · ")
            }
            append("${(item.progress * 100).toInt()}%")
        } else {
            append(formatRelative(item.startTime))
        }
    }

    MxRow(
        title = item.fileName,
        subtitle = detail,
        leading = {
            Icon(
                // 文件类型字形是次要信息：中性灰，状态由行尾短词和进度条表达
                imageVector = fileIcon(item.mimeType),
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
        },
        trailing = {
            when {
                active && onCancel != null -> MxAction(
                    text = "取消",
                    onClick = onCancel,
                    color = colors.destructive,
                )
                item.status == TransferStatus.COMPLETED && onOpen != null -> {
                    // 已完成的打开动作走图标，不再占一行文字
                    PrismPressSurface(
                        shape = CircleShape,
                        modifier = Modifier.size(40.dp),
                        delay = false,
                        onClick = onOpen,
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = "打开",
                                tint = colors.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
                else -> Text(
                    text = statusLabel(item.status),
                    style = MxType.Meta,
                    color = statusColor,
                )
            }
        },
        showDivider = showDivider,
        footer = if (active) {
            { MxProgress(progress = item.progress, color = statusColor) }
        } else {
            null
        },
        onClick = onOpen,
    )
}

private fun statusLabel(status: TransferStatus): String = when (status) {
    TransferStatus.PENDING -> "等待中"
    TransferStatus.CONNECTING -> "连接中"
    TransferStatus.WAITING_ACCEPT -> "待确认"
    TransferStatus.TRANSFERRING -> "传输中"
    TransferStatus.COMPLETED -> "已完成"
    TransferStatus.FAILED -> "失败"
    TransferStatus.CANCELLED -> "已取消"
}
