package com.bacosta.d.box

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SettingsBackupRestore
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismType

/** 高级重启的目标；每条都在 root shell 里执行。 */
enum class PowerAction(
    val label: String,
    val hint: String,
    val command: String,
    val icon: ImageVector,
) {
    Shutdown(
        label = "关机",
        hint = "svc power shutdown，走系统正常关机流程",
        command = "svc power shutdown",
        icon = Icons.Rounded.PowerSettingsNew,
    ),
    SoftReboot(
        label = "软重启",
        hint = "只重启上层框架，内核与开机动画不动",
        command = "setprop ctl.restart zygote",
        icon = Icons.Rounded.RestartAlt,
    ),
    Bootloader(
        label = "重启至 bootloader",
        hint = "进入 fastboot / bootloader 模式",
        command = "reboot bootloader",
        icon = Icons.Rounded.Usb,
    ),
    Recovery(
        label = "重启至 recovery",
        hint = "进入恢复模式",
        command = "reboot recovery",
        icon = Icons.Rounded.SettingsBackupRestore,
    ),
    Download(
        label = "重启至 download",
        hint = "三星 Odin 下载模式，其他机型不认这个目标",
        command = "reboot download",
        icon = Icons.Rounded.Download,
    ),
    Edl(
        label = "重启至 EDL",
        hint = "高通 9008；部分机型或系统会拦截",
        command = "reboot edl",
        icon = Icons.Rounded.Memory,
    ),
}

/** 电源指令的执行器。设备重启会带走本进程，所以这里只判断「明显失败」。 */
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
            Column(Modifier.padding(start = 22.dp, end = 22.dp, bottom = 10.dp)) {
                Text(
                    text = "高级重启",
                    style = PrismType.PageTitle,
                    color = colors.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "以 root 身份向系统发送电源指令，选完还要再确认一次",
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                )
            }
            PrismListGroup {
                items.forEachIndexed { index, action ->
                    PrismListRow(
                        title = action.label,
                        subtitle = action.hint,
                        leading = {
                            Icon(
                                action.icon,
                                contentDescription = null,
                                tint = if (action == PowerAction.Shutdown) colors.destructive else colors.onSurfaceVariant,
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
