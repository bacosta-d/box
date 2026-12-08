package com.bacosta.d.box

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismType

/**
 * 发现新版本的提示弹层。
 *
 * 设置页「检查更新」和启动时检查共用这一个，避免两处逻辑分叉。
 *
 * @param current 当前安装的版本名
 * @param onLater 用户点「以后」：调用方记住这个版本，启动检查时不再提示
 * @param onDismiss 手势下滑关闭（不记住版本，下次仍可提示）
 */
@Composable
fun UpdateSheet(
    update: AppUpdate.Result.Available,
    current: String,
    onLater: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val sizeText = if (update.sizeBytes > 0) {
        "，约 ${update.sizeBytes.formatBytes()}"
    } else {
        ""
    }
    PrismModalSheet(
        onDismissRequest = onDismiss,
        skipPartiallyExpanded = true,
    ) {
        Text(
            text = "发现新版本 ${update.versionName}",
            style = PrismType.Title3,
            color = colors.onSurface,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "当前 $current，新版本 ${update.versionName}$sizeText。下载与安装交给系统完成，下载后需手动确认安装。",
            style = PrismType.Footnote,
            color = colors.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        )
        // Release body 是 markdown，用轻量渲染器解析成标题/列表/行内代码
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            val notes = update.notes.trim()
            if (notes.isNotEmpty()) {
                ReleaseNotes(notes)
            } else {
                Text(
                    text = "本次更新暂无详细说明",
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PrismButton(
                text = "以后",
                onClick = onLater,
                modifier = Modifier.weight(1f),
            )
            PrismButton(
                text = "下载",
                onClick = {
                    AppUpdate.openDownload(context, update.apkUrl)
                    onDismiss()
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}
