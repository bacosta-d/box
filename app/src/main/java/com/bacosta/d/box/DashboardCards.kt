package com.bacosta.d.box

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Star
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismPressSurface
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSurface
import io.github.prism.ui.PrismType
import kotlinx.coroutines.launch

/**
 * 本机页上的万能解析卡片。
 *
 * 与下载中心里那块输入框共用 [UniversalParse]：解析只列候选，勾选后才入队。
 * 上一轮解析结果放在进程内的 [UniversalDraft] 里，跳去下载中心接着选。
 */
object UniversalDraft {
    @Volatile
    var text: String? = null

    @Volatile
    var result: UniversalParse.Result? = null

    fun clear() {
        text = null
        result = null
    }
}

@Composable
fun ParseCard(
    /** 卡片在眼前时才为 true；false 时清掉进行中状态。 */
    active: Boolean,
    /** 本机页用：解析后跳去下载中心勾选。 */
    onOpenDownloads: () -> Unit = {},
    /** 解析结果回传给宿主（下载页拿去显示候选列表）。 */
    onResult: (UniversalParse.Result?) -> Unit = {},
    /** 是否显示「去下载中心选择」按钮；下载页就地勾选，传 false。 */
    showOpenButton: Boolean = true,
) {
    val colors = LocalPrismColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { BoxPrefs(context) }

    var input by remember { mutableStateOf(UniversalDraft.text.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var draft by remember { mutableStateOf(UniversalDraft.result) }

    // 卡片可见时把已有草稿回传给宿主：本机页解析后跳来下载页，下载页首帧就带过去。
    // 卡片被隐藏则清掉进行中状态，不做任何读取。
    LaunchedEffect(active) {
        if (active) {
            UniversalDraft.result?.let { onResult(it) }
        } else {
            busy = false
            error = null
        }
    }

    fun parse() {
        val text = input.trim()
        if (text.isBlank() || busy) return
        busy = true
        error = null
        scope.launch {
            runCatching { UniversalParse.parse(context, text, prefs) }
                .onSuccess {
                    draft = it
                    UniversalDraft.text = text
                    UniversalDraft.result = it
                    onResult(it)
                }
                .onFailure { error = it.universalMessage() }
            busy = false
        }
    }

    DashboardCard(
        title = "万能解析",
        icon = {
            Icon(
                Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        },
        modifier = Modifier.padding(horizontal = 16.dp),
        padding = PaddingValues(18.dp),
    ) {
        // 没有解析按钮：粘贴链接后按键盘回车（Go）触发
        PrismSearchField(
            value = input,
            onValueChange = { input = it },
            placeholder = "支持 GitHub、视频或云盘链接，回车解析",
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { parse() }),
        )
        if (busy) {
            BoxLoadingHint("正在取直链…", modifier = Modifier.fillMaxWidth())
        }
        error?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, style = PrismType.Footnote, color = colors.destructive)
        }
        val result = draft
        if (result != null) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "${result.kind} · ${result.title}",
                style = PrismType.Footnote,
                color = colors.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "${result.options.count { !it.folder }} 个可下载条目，去下载中心勾选",
                style = PrismType.Footnote,
                color = colors.onSurfaceVariant,
            )
            if (showOpenButton) {
                Spacer(Modifier.height(10.dp))
                PrismButton(text = "去下载中心选择", onClick = onOpenDownloads)
            }
        }
    }
}

/** 工具收藏卡：每行两列，点一下直接打开工具。 */
@Composable
fun FavoritesCard(
    tools: List<ToolItem>,
    onOpenTools: () -> Unit,
    onOpenTool: (ToolItem) -> Unit,
) {
    val colors = LocalPrismColors.current
    DashboardCard(
        title = "工具收藏",
        icon = {
            Icon(
                Icons.Rounded.Star,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        },
        modifier = Modifier.padding(horizontal = 16.dp),
        padding = PaddingValues(18.dp),
    ) {
        if (tools.isEmpty()) {
            Text(
                text = "还没有收藏。去工具箱长按工具卡片即可收藏，收藏的工具会排在最前面。",
                style = PrismType.Footnote,
                color = colors.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            PrismButton(text = "去工具箱", onClick = onOpenTools)
            return@DashboardCard
        }
        // 每行两列：只有图标 + 标题，副标题与说明都去掉
        val rows = tools.chunked(2)
        rows.forEachIndexed { rowIndex, rowTools ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                rowTools.forEach { tool ->
                    PrismPressSurface(
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp),
                        fill = PrismSurface.Page.next.colorOf(colors),
                        delay = false,
                        onClick = { onOpenTool(tool) },
                    ) {
                        Row(
                            Modifier
                                .fillMaxSize()
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                tool.icon,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = tool.title,
                                style = PrismType.Headline,
                                color = colors.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                // 奇数个时最后一行补一个等宽空位，保持两列对齐
                if (rowTools.size == 1) Spacer(Modifier.weight(1f))
            }
            if (rowIndex != rows.lastIndex) Spacer(Modifier.height(8.dp))
        }
    }
}
