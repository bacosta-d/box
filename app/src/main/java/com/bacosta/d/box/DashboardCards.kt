package com.bacosta.d.box

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.LocalPrismSurface
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismType
import io.github.prism.ui.PrismColors
import io.github.prism.ui.PrismPalettes
import io.github.prism.ui.PrismSeeds
import io.github.prism.ui.hct.Hct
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
            placeholder = "粘贴 GitHub / 视频 / 云盘链接，回车解析",
            textStyle = PrismType.Subheadline,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { parse() }),
            // 底色跟随卡片本身：解析框与卡片融为一体，不再是一块更亮的独立输入框。
            fill = LocalPrismSurface.current.colorOf(colors),
        )
        // 搜索框贴边铺满整张卡片；解析结果等文字内容仍保留内边距，避免贴着卡片边缘
        if (busy || error != null || draft != null) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 12.dp),
            ) {
                if (busy) {
                    BoxLoadingHint("正在取直链…", modifier = Modifier.fillMaxWidth())
                }
                error?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, style = PrismType.Footnote, color = colors.destructive)
                }
                val result = draft
                if (result != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "${result.kind} · ${result.title}",
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${result.options.count { !it.folder }} 个可下载条目，去下载中心勾选",
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                    )
                    if (showOpenButton) {
                        Spacer(Modifier.height(8.dp))
                        PrismButton(text = "去下载中心选择", onClick = onOpenDownloads)
                    }
                }
            }
        }
    }
}

/**
 * 工具收藏：每个工具一张独立小卡（与面板其它卡同一圆角），四列排布，点一下直接打开。
 * 没有收藏时退回一张带说明的卡片。
 */
@Composable
fun FavoritesCard(
    tools: List<ToolItem>,
    onOpenTools: () -> Unit,
    onOpenTool: (ToolItem) -> Unit,
) {
    val colors = LocalPrismColors.current
    if (tools.isEmpty()) {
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
            padding = PaddingValues(16.dp),
        ) {
            Text(
                text = "还没有收藏。去工具箱长按工具卡片即可收藏，收藏的工具会排在最前面。",
                style = PrismType.Footnote,
                color = colors.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            PrismButton(text = "去工具箱", onClick = onOpenTools)
        }
        return
    }
    // 每个工具一张独立卡片，四列一行
    val rows = tools.chunked(4)
    Column(Modifier.fillMaxWidth()) {
        rows.forEachIndexed { rowIndex, rowTools ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                rowTools.forEach { tool ->
                    PrismCard(
                        modifier = Modifier.weight(1f),
                        padding = PaddingValues(horizontal = 4.dp, vertical = 12.dp),
                        radius = PrismCorners.md,
                        onClick = { onOpenTool(tool) },
                    ) {
                        Column(
                            Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            ToolIconChip(tool = tool)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = tool.title,
                                style = PrismType.Caption1,
                                color = colors.onSurface,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                // 不足四列时补等宽空位，保持网格对齐
                repeat(4 - rowTools.size) { Spacer(Modifier.weight(1f)) }
            }
            if (rowIndex != rows.lastIndex) Spacer(Modifier.height(6.dp))
        }
    }
}

/**
 * 工具图标的小色块：面板收藏卡与工具箱共用。
 *
 * 不按分类、也不按工具名称算，而是从「设置 → 主题色」那 30 枚原色里随机派发：
 * 每次启动重新洗牌，同一次运行内每个工具的颜色保持稳定（滚动、切页、排序都不会变）。
 */
@Composable
fun ToolIconChip(
    tool: ToolItem,
    size: androidx.compose.ui.unit.Dp = 38.dp,
    corner: androidx.compose.ui.unit.Dp = 12.dp,
    /** 已收藏：在色块右上角折一个角，不再靠标题字重或颜色区分。 */
    favorite: Boolean = false,
) {
    val dark = LocalPrismColors.current.dark
    val (fill, ink) = remember(tool.title, dark) { ToolAccent.of(tool.title, dark) }
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(corner))
            .background(fill),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            tool.icon,
            contentDescription = null,
            tint = ink,
            modifier = Modifier.size(size * 0.52f),
        )
        if (favorite) {
            Canvas(Modifier.matchParentSize()) {
                val edge = this.size.minDimension * 0.34f
                val w = this.size.width
                val fold = Path().apply {
                    moveTo(w - edge, 0f)
                    lineTo(w, 0f)
                    lineTo(w, edge)
                    close()
                }
                // 折角跟图标同色，原色底上都能看清
                drawPath(fold, ink)
            }
        }
    }
}

private object ToolAccent {
    /** 主题色设置里的 30 枚：8 枚预设 + 22 枚自定义（18 个色相 + 灰 / 黑 / 白 / 淡蓝）。 */
    private val pool: List<Color> by lazy {
        PrismPalettes.all.map { it.seed } + PrismSeeds.swatches()
    }

    /** 每次启动洗一次牌：进程内固定，重启后换一组。 */
    private val order: List<Color> = pool.shuffled()
    private val seeds = LinkedHashMap<String, Color>()
    private var next = 0

    @Synchronized
    fun of(title: String, dark: Boolean): Pair<Color, Color> {
        // 颜色只跟「第一次出现」有关，与工具名无关；工具名只是记住分到了哪枚
        val seed = seeds.getOrPut(title) {
            order[next++ % order.size]
        }
        return chip(seed, dark)
    }

    /** 图标用原色，底色用同色相的淡彩；暗色主题下反过来压暗底色、提亮图标。 */
    private fun chip(seed: Color, dark: Boolean): Pair<Color, Color> {
        val hct = Hct.fromInt(seed.toArgb())
        return if (dark) {
            val fill = Color(Hct.from(hct.hue, hct.chroma, 30.0).toInt())
            val ink = if (hct.tone <= 20.0) {
                Color(Hct.from(hct.hue, hct.chroma, 78.0).toInt())
            } else {
                seed
            }
            fill to ink
        } else {
            val fill = Color(Hct.from(hct.hue, hct.chroma, 92.0).toInt())
            // 白、浅黄这类原色落在淡底上看不清，压一档再画图标
            val ink = if (hct.tone >= 82.0) {
                Color(Hct.from(hct.hue, hct.chroma, 55.0).toInt())
            } else {
                seed
            }
            fill to ink
        }
    }
}
