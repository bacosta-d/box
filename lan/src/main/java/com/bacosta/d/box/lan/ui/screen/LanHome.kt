package com.bacosta.d.box.lan.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bacosta.d.box.lan.model.TransferStatus
import com.bacosta.d.box.lan.network.DiscoveryService
import com.bacosta.d.box.lan.transfer.TransferStore
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismGlyphs
import io.github.prism.ui.PrismMetrics
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismType

/**
 * 局域网会话主页：会话 / 传输 两段，头部是 box 的顶栏。
 *
 * 外框（返回箭头、标题、右上刷新与设置）来自 box；
 * 分段控件、统计条与会话卡片沿用 Mosend 的排布。
 */
@Composable
fun LanHome(
    modifier: Modifier = Modifier,
    onExit: () -> Unit,
    onOpenChat: (deviceId: String, name: String) -> Unit,
) {
    val context = LocalContext.current
    val discovery = remember(context) { DiscoveryService.get(context) }
    val transferStore = remember { TransferStore.get() }
    val colors = LocalPrismColors.current

    val devices by discovery.devices.collectAsStateWithLifecycle()
    val transfers by transferStore.transfers.collectAsStateWithLifecycle()

    var tab by rememberSaveable { mutableIntStateOf(0) }

    val onlineCount = devices.count { it.isOnline }
    val activeCount = transfers.count {
        it.isActive || it.status == TransferStatus.WAITING_ACCEPT
    }

    PrismScaffold(
        modifier = modifier,
        title = "局域网会话",
        subtitle = if (onlineCount > 0) "$onlineCount 台设备在线" else "等待设备接入",
        leading = { PrismGlyphs.Chevron(color = colors.onSurface, pointingRight = false) },
        leadingOnClick = onExit,
        actions = {
            PrismBarButton(onClick = { discovery.refresh() }) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = "刷新",
                    tint = colors.onSurface,
                    modifier = Modifier.size(PrismMetrics.barGlyph),
                )
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
                .navigationBarsPadding(),
        ) {
            PrismSegmentedControl(
                options = listOf("会话", "传输"),
                selected = tab,
                onSelect = { tab = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )

            LanStatsRow(onlineCount = onlineCount, activeCount = activeCount)

            Spacer(Modifier.height(4.dp))

            Box(Modifier.weight(1f)) {
                when (tab) {
                    0 -> HomeContent(onOpenChat = onOpenChat)
                    else -> TransfersContent()
                }
            }
        }
    }
}

/** 统计条：在线设备 / 进行中，右侧标出「局域网直连」这条链路属性。 */
@Composable
private fun LanStatsRow(onlineCount: Int, activeCount: Int) {
    val colors = LocalPrismColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatItem(
            icon = Icons.Outlined.Devices,
            value = onlineCount.toString(),
            label = "在线设备",
        )
        Spacer(Modifier.width(20.dp))
        StatItem(
            icon = Icons.Outlined.SwapVert,
            value = activeCount.toString(),
            label = "进行中",
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = "局域网直连",
            style = PrismType.Caption1,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun StatItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    value: String,
    label: String,
) {
    val colors = LocalPrismColors.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(text = value, style = PrismType.SubheadlineEmphasized, color = colors.onSurface)
        Spacer(Modifier.width(4.dp))
        Text(text = label, style = PrismType.Caption1, color = colors.onSurfaceVariant)
    }
}

/** 会话卡左侧的圆形首字头像，在线时右下角带一颗绿点。 */
@Composable
internal fun InitialAvatar(name: String, online: Boolean, size: androidx.compose.ui.unit.Dp = 38.dp) {
    val colors = LocalPrismColors.current
    val initial = name.trim().firstOrNull()?.toString()?.uppercase().orEmpty()
    Box(Modifier.size(size)) {
        Box(
            Modifier
                .fillMaxSize()
                .background(colors.primary.copy(alpha = if (colors.dark) 0.24f else 0.12f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = initial.ifBlank { "?" },
                style = PrismType.SubheadlineEmphasized,
                color = colors.primary,
            )
        }
    }
}
