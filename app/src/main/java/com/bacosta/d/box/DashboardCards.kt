package com.bacosta.d.box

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
import androidx.compose.runtime.mutableIntStateOf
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

    /**
     * 解析结果用 Compose 状态承载：面板页与下载页两个解析框直接观察同一份，
     * 不再各自 `remember` 一份镜像——否则第二次解析拿到的结果结构相等时
     * `mutableStateOf` 判定无变化，界面就不刷新。
     */
    val resultState = mutableStateOf<UniversalParse.Result?>(null)

    /**
     * 每次开始解析都自增，作为「刷新信号」注入 UI。即便两次结果完全相同
     * （同一链接重解析），UI 也能靠这个 key 重新读取并刷新。
     */
    val version = mutableIntStateOf(0)

    var result: UniversalParse.Result?
        get() = resultState.value
        set(value) { resultState.value = value }

    /** 开始一次新解析：作废旧结果 + 递增版本，让两处解析框都强制刷新。 */
    fun invalidate() {
        result = null
        version.value++
    }

    fun clear() {
        text = null
        result = null
        version.value++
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
    // 直接观察共享结果，不再本地镜像：面板页与下载页始终看到同一份。
    // 版本作为额外 key，保证同一链接重解析（结果 equals）时也会重组刷新。
    val draft = UniversalDraft.resultState.value
    val refreshKey = UniversalDraft.version.value

    // 卡片可见时把草稿回传给宿主（下载页据此显示候选列表）；隐藏时清掉进行中状态。
    // key 带 draft + refreshKey：面板页解析后跳来下载页、或同链接重解析，下载页都能跟上。
    LaunchedEffect(active, draft, refreshKey) {
        if (active) {
            draft?.let { onResult(it) }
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
        UniversalDraft.invalidate()
        scope.launch {
            runCatching { UniversalParse.parse(context, text, prefs) }
                .onSuccess {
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
        fullBleed = true,
    ) {
        // 没有解析按钮：粘贴链接后按键盘回车（Go）触发
        PrismSearchField(
            value = input,
            onValueChange = { input = it },
            placeholder = "支持 GitHub、视频或云盘链接，回车解析",
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { parse() }),
        )
        // 搜索框贴边铺满整张卡片；解析结果等文字内容仍保留内边距，避免贴着卡片边缘
        if (busy || error != null || draft != null) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 18.dp),
            ) {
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
    }
}

/** 工具收藏卡：三列网格，图标在上、名称在下，点一下直接打开工具。 */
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
        // 四列网格：只有图标 + 名称，副标题与说明都去掉
        val rows = tools.chunked(4)
        rows.forEachIndexed { rowIndex, rowTools ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowTools.forEach { tool ->
                    PrismPressSurface(
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(84.dp),
                        fill = PrismSurface.Page.next.colorOf(colors),
                        delay = false,
                        onClick = { onOpenTool(tool) },
                    ) {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .padding(horizontal = 4.dp, vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                tool.icon,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(24.dp),
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = tool.title,
                                style = PrismType.Footnote,
                                color = colors.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                // 不足四列时补等宽空位，保持网格对齐
                repeat(4 - rowTools.size) { Spacer(Modifier.weight(1f)) }
            }
            if (rowIndex != rows.lastIndex) Spacer(Modifier.height(8.dp))
        }
    }
}
