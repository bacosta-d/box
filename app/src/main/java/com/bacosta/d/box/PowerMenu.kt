package com.bacosta.d.box

import ui.feice.mochi.icons.MochiLucideIcon

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismSheetHeader

enum class PowerAction(
    val label: String,
    val command: String,
    val icon: String,
) {
    Shutdown(
        label = "关机",
        command = "svc power shutdown",
        icon = "power",
    ),
    Reboot(
        label = "重启",
        command = "reboot",
        icon = "refresh-cw",
    ),
    SoftReboot(
        label = "软重启",
        command = "setprop ctl.restart zygote",
        icon = "rotate-ccw",
    ),
    Bootloader(
        label = "重启至 bootloader",
        command = "reboot bootloader",
        icon = "usb",
    ),
    Recovery(
        label = "重启至 recovery",
        command = "reboot recovery",
        icon = "rotate-ccw-clock",
    ),
    Download(
        label = "重启至 download",
        command = "reboot download",
        icon = "download",
    ),
    Edl(
        label = "重启至 EDL",
        command = "reboot edl",
        icon = "cpu",
    ),
}

object PowerRunner {

    data class Result(val ok: Boolean, val detail: String)

    private val failureMarkers = listOf(
        "not found",
        "Permission denied",
        "Operation not permitted",
        "inaccessible or not found",
    )

    fun run(action: PowerAction): Result {
        Root.lastError = null
        val out = Root.exec("sync; ${action.command}", 6000).trim()
        val err = Root.lastError
        return when {
            out.isNotEmpty() && failureMarkers.any { out.contains(it, ignoreCase = true) } ->
                Result(false, out)

            err != null && err.contains("无法执行") ->
                Result(false, err)

            else -> Result(true, out)
        }
    }
}

@Composable
fun PowerActionSheet(
    onDismiss: () -> Unit,
    onPick: (PowerAction) -> Unit,
) {
    val colors = LocalPrismColors.current
    val items = PowerAction.entries
    PrismModalSheet(
        onDismissRequest = onDismiss,
        skipPartiallyExpanded = true,
    ) {
        Column(Modifier.fillMaxWidth()) {
            PrismSheetHeader(title = "高级重启")
            PrismListGroup {
                items.forEachIndexed { index, action ->
                    PrismListRow(
                        title = action.label,
                        leading = {
                            MochiLucideIcon(
                                name = action.icon,
                                contentDescription = null,
                                tint = if (action == PowerAction.Shutdown) colors.destructive else colors.onSurfaceVariant,
                                size = 22.dp,
                                modifier = Modifier.size(20.dp),
                            )
                        },
                        showDivider = index != items.lastIndex,
                        onClick = { onPick(action) },
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
