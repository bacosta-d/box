package com.bacosta.d.box

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismGlyphs
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun CrashDetailPage(entry: CrashLogs.Entry, onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    var content by remember(entry.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(entry.id) {
        content = withContext(Dispatchers.IO) { CrashLogs.read(entry, 80_000) }
    }

    PrismScaffold(
        title = entry.title,
        subtitle = if (entry.timeMs == 0L) "logcat -b crash" else entry.timeMs.formatTime(),
        leading = { PrismGlyphs.Chevron(color = colors.onSurface, pointingRight = false) },
        leadingOnClick = onBack,
        actions = {
            val body = content
            PrismBarButton(onClick = { body?.let { copyText(context, it, "日志") } }) {
                Icon(
                    Icons.Rounded.ContentCopy,
                    contentDescription = "复制",
                    tint = colors.onSurface,
                    modifier = Modifier.size(21.dp),
                )
            }
            PrismBarButton(onClick = {
                body?.let { text ->
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, entry.title)
                        putExtra(Intent.EXTRA_TEXT, text)
                    }
                    context.startActivity(Intent.createChooser(intent, "分享日志"))
                }
            }) {
                Icon(
                    Icons.Rounded.Share,
                    contentDescription = "分享",
                    tint = colors.onSurface,
                    modifier = Modifier.size(20.dp),
                )
            }
        },
    ) { padding ->
        val body = content
        if (body == null) {
            Text(
                text = "读取中…",
                style = PrismType.Footnote,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(
                    top = padding.calculateTopPadding() + 24.dp,
                    start = 20.dp,
                ),
            )
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(
                        start = 20.dp,
                        end = 20.dp,
                        top = padding.calculateTopPadding() + 4.dp,
                    ),
            ) {
                Text(
                    text = body,
                    style = PrismType.Caption1.copy(fontFamily = FontFamily.Monospace),
                    color = colors.onSurface,
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = entry.id,
                    style = PrismType.Caption2,
                    color = colors.onSurfaceVariant,
                )
                Spacer(Modifier.height(48.dp))
            }
        }
    }
}

/** 保留给「日志为空」时的统一提示样式。 */
@Composable
private fun EmptyHint(padding: PaddingValues) {
    val colors = LocalPrismColors.current
    Text(
        text = "没有内容。",
        style = PrismType.Footnote,
        color = colors.onSurfaceVariant,
        modifier = Modifier.padding(
            top = padding.calculateTopPadding() + 24.dp,
            start = 20.dp,
        ),
    )
}
