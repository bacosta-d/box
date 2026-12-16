package com.bacosta.d.box

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Tv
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.zhuiju.ZhuijuCategory
import com.bacosta.d.box.zhuiju.ZhuijuResource
import com.bacosta.d.box.zhuiju.ZhuijuRepository
import com.bacosta.d.box.zhuiju.ZhuijuSnapshot
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSheetHeader
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import io.github.prism.ui.squircle
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 影视资源导航：读取 awesome-zhuiju-free 的 136 条精选数据，
 * 按分类 / 可用性 / 登录要求筛选，点开详情再交给浏览器。
 *
 * 这里刻意不做站内解析或播放：数据项目只提供导航，第三方站点的版权、广告、
 * 隐私和安全风险都由用户自行判断；详情页会把原始风险等级与检测时间一并显示。
 */
@Composable
fun ZhuijuPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf<ZhuijuSnapshot?>(null) }
    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<String?>(null) }
    var onlyReachable by remember { mutableStateOf(false) }
    var onlyNoLogin by remember { mutableStateOf(false) }
    var onlyFeatured by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<ZhuijuResource?>(null) }

    fun apply(result: ZhuijuSnapshot) {
        snapshot = result
        error = null
    }

    fun load() {
        scope.launch {
            loading = true
            error = null
            runCatching { ZhuijuRepository.load(context) }
                .onSuccess(::apply)
                .onFailure { error = it.message ?: "读取失败" }
            loading = false
        }
    }

    fun refresh() {
        if (loading || refreshing) return
        scope.launch {
            refreshing = true
            runCatching { ZhuijuRepository.refresh(context) }
                .onSuccess {
                    apply(it)
                    toast(context, "已更新 ${it.resources.size} 个资源")
                }
                .onFailure { toast(context, "更新失败：${it.message ?: "网络不可用"}") }
            refreshing = false
        }
    }

    LaunchedEffect(Unit) { load() }

    val all = snapshot?.resources.orEmpty()
    val counts = remember(all) { all.groupingBy { it.category }.eachCount() }
    val categoryChips = remember(counts) {
        listOf("all" to all.size) + ZhuijuCategory.entries.map { it.key to (counts[it] ?: 0) }
    }
    val shown = remember(all, query, category, onlyReachable, onlyNoLogin, onlyFeatured) {
        val word = query.trim().lowercase(Locale.getDefault())
        all.asSequence()
            .filter { category == null || it.category.key == category }
            .filter { !onlyReachable || it.availability?.status == "reachable" }
            .filter { !onlyNoLogin || !it.requiresLogin }
            .filter { !onlyFeatured || it.featured }
            .filter {
                word.isEmpty() ||
                    it.name.lowercase(Locale.getDefault()).contains(word) ||
                    it.summary.lowercase(Locale.getDefault()).contains(word) ||
                    it.url.lowercase(Locale.getDefault()).contains(word) ||
                    it.linkUrl.orEmpty().lowercase(Locale.getDefault()).contains(word) ||
                    it.category.label.lowercase(Locale.getDefault()).contains(word) ||
                    it.tags.any { tag -> tag.lowercase(Locale.getDefault()).contains(word) } ||
                    it.platforms.any { platform ->
                        platform.lowercase(Locale.getDefault()).contains(word)
                    }
            }
            .sortedWith(
                compareByDescending<ZhuijuResource> { if (it.featured) 1 else 0 }
                    .thenBy { it.featuredOrder ?: Int.MAX_VALUE }
                    .thenByDescending { it.scores.average }
                    .thenBy { it.name },
            )
            .toList()
    }

    PrismScaffold(
        title = "影视资源",
        subtitle = snapshot?.subtitle ?: "追剧资源导航",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxRefreshButton(onClick = { refresh() })
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = 48.dp,
            ),
        ) {
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    PrismSearchField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = "搜资源名、简介或标签",
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        categoryChips.forEach { (key, count) ->
                            val label = if (key == "all") "全部" else {
                                ZhuijuCategory.from(key).label
                            }
                            PrismChip(
                                text = "$label $count",
                                selected = (category ?: "all") == key,
                                onClick = { category = key.takeUnless { it == "all" } },
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PrismChip(
                            text = "只看可访问",
                            selected = onlyReachable,
                            onClick = { onlyReachable = !onlyReachable },
                        )
                        PrismChip(
                            text = "无需登录",
                            selected = onlyNoLogin,
                            onClick = { onlyNoLogin = !onlyNoLogin },
                        )
                        PrismChip(
                            text = "精选",
                            selected = onlyFeatured,
                            onClick = { onlyFeatured = !onlyFeatured },
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "第三方资源导航，版权与安全风险请自行判断",
                        style = PrismType.Caption1,
                        color = colors.onSurfaceVariant,
                    )
                }
            }

            if (loading) {
                item {
                    BoxLoadingHint("正在读取影视资源…", modifier = Modifier.fillMaxWidth())
                }
            } else if (error != null && all.isEmpty()) {
                item {
                    BoxErrorGroup(
                        title = "读取失败",
                        message = error ?: "影视资源数据缺失",
                        hint = "点右上角刷新重试",
                    )
                }
            } else {
                if (refreshing) {
                    item {
                        Text(
                            text = "正在从 GitHub 更新资源…",
                            style = PrismType.Footnote,
                            color = colors.primary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }
                }
                item {
                    PrismListFooter(
                        if (shown.size == all.size) {
                            "${all.size} 个资源 · 数据 ${snapshot?.origin ?: "内置"}"
                        } else {
                            "筛选出 ${shown.size} / ${all.size} 个资源"
                        },
                    )
                }
                if (shown.isEmpty()) {
                    item {
                        BoxEmptyState(
                            title = "没有匹配的资源",
                            message = "换个关键词，或关掉一个筛选条件。",
                        )
                    }
                } else {
                    items(shown, key = { it.id }) { resource ->
                        ZhuijuCard(resource = resource, onClick = { selected = resource })
                    }
                }
            }

            if (snapshot != null) {
                item {
                    Spacer(Modifier.height(22.dp))
                    PrismListGroup {
                        PrismListRow(
                            title = "数据来源",
                            subtitle = "laoma528/awesome-zhuiju-free · CC BY 4.0",
                            leading = { BoxLeadingGlyph(Icons.Rounded.Code) },
                            trailing = {
                                BoxCopyButton(
                                    "https://github.com/laoma528/awesome-zhuiju-free",
                                    "链接",
                                )
                            },
                            onClick = {
                                openZhuijuUrl(
                                    context,
                                    "https://github.com/laoma528/awesome-zhuiju-free",
                                )
                            },
                        )
                    }
                    PrismListFooter(
                        "可用性检测 ${snapshot?.availabilityAt ?: "—"}；第三方站点仅作导航，" +
                            "版权、广告与隐私风险请自行判断，本工具不存储、不转码影视内容。",
                    )
                    Spacer(Modifier.height(36.dp))
                }
            }
        }
    }

    selected?.let { resource ->
        ZhuijuDetailSheet(resource = resource, onDismiss = { selected = null })
    }
}

@Composable
private fun ZhuijuCard(resource: ZhuijuResource, onClick: () -> Unit) {
    val colors = LocalPrismColors.current
    PrismCard(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp),
        padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        onClick = onClick,
    ) {
        Row(verticalAlignment = Alignment.Top) {
            ZhuijuGlyph(resource.category)
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = resource.name,
                        style = PrismType.Headline,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    StatusPill(
                        text = resource.availabilityLabel,
                        tint = zhuijuStatusColor(resource, colors),
                    )
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = resource.summaryShort.ifBlank { resource.summary },
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(7.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BoxTagChip(resource.category.label)
                    if (resource.featured) {
                        Spacer(Modifier.width(6.dp))
                        BoxTagChip("精选")
                    }
                    if (resource.requiresLogin) {
                        Spacer(Modifier.width(6.dp))
                        BoxTagChip("需登录")
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "★ ${scoreText(resource.scores.average)}",
                        style = PrismType.Caption1Emphasized,
                        color = colors.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun ZhuijuDetailSheet(resource: ZhuijuResource, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current

    PrismModalSheet(
        onDismissRequest = onDismiss,
        skipPartiallyExpanded = true,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            PrismSheetHeader(
                title = resource.name,
                subtitle = "${resource.category.label} · ${resource.freeLabel}",
                leadingSlot = { ZhuijuGlyph(resource.category, size = 42.dp) },
            )
            Column(Modifier.padding(horizontal = 22.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusPill(
                        text = resource.availabilityLabel,
                        tint = zhuijuStatusColor(resource, colors),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "★ ${scoreText(resource.scores.average)}",
                        style = PrismType.SubheadlineEmphasized,
                        color = colors.primary,
                    )
                    if (resource.featured) {
                        Spacer(Modifier.width(8.dp))
                        BoxTagChip("精选")
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = resource.summary,
                    style = PrismType.Body,
                    color = colors.onSurface,
                )
                if (resource.tags.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = resource.tags.joinToString(" · "),
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                    )
                }
                if (resource.platforms.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "支持：${resource.platforms.joinToString(" / ")}",
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = if (resource.isConfig) {
                        "配置 / 订阅地址：${resource.url}"
                    } else {
                        "地址：${resource.primaryUrl}"
                    },
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                )
                if (resource.linkUrl != null && resource.linkUrl != resource.url) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "说明页：${resource.linkUrl}",
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            PrismSectionHeader("能力评分")
            PrismListGroup {
                scoreRows(resource).forEachIndexed { index, (label, value) ->
                    PrismListRow(
                        title = label,
                        trailing = {
                            Text(
                                text = scoreText(value),
                                style = PrismType.FootnoteEmphasized,
                                color = colors.onSurface,
                            )
                        },
                        showDivider = index != 4,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            PrismSectionHeader("风险")
            PrismListGroup {
                riskRows(resource).forEachIndexed { index, (label, risk) ->
                    PrismListRow(
                        title = label,
                        trailing = {
                            Text(
                                text = resource.risks.label(risk),
                                style = PrismType.FootnoteEmphasized,
                                color = zhuijuRiskColor(risk, colors),
                            )
                        },
                        showDivider = index != 3,
                    )
                }
            }
            PrismListFooter(
                "版权、安全、隐私与支付风险来自数据项目的人工标记，不替代你自己的判断。",
            )

            Spacer(Modifier.height(12.dp))
            PrismSectionHeader("检测与说明")
            PrismListGroup {
                PrismListRow(
                    title = "检测状态",
                    subtitle = resource.availability?.let {
                        buildString {
                            append("检测于 ${it.checkedAt.take(10).ifBlank { "—" }}")
                            it.httpStatus?.let { code -> append(" · HTTP $code") }
                            it.error?.let { message -> append(" · $message") }
                        }
                    } ?: "还没有自动检测记录",
                    trailing = { BoxTrailingValue(resource.verification.label) },
                    showDivider = true,
                )
                PrismListRow(
                    title = "人工验证",
                    subtitle = "验证于 ${resource.verification.lastChecked.ifBlank { "—" }} · " +
                        resource.verification.methodLabel,
                    trailing = { BoxTrailingValue(resource.verification.label) },
                )
            }
            if (resource.verification.notes.isNotBlank()) {
                Text(
                    text = resource.verification.notes,
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp),
                )
            }

            Spacer(Modifier.height(14.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (resource.isConfig) {
                    PrismTonalButton(
                        text = if (resource.linkUrl != null) "打开说明页" else "打开地址",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            openZhuijuUrl(
                                context,
                                resource.linkUrl ?: resource.url,
                            )
                        },
                    )
                    PrismButton(
                        text = "复制配置",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            copyText(context, resource.url, "配置地址")
                        },
                    )
                } else {
                    PrismTonalButton(
                        text = "复制地址",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            copyText(context, resource.primaryUrl, "资源地址")
                        },
                    )
                    PrismButton(
                        text = "打开网站",
                        modifier = Modifier.weight(1f),
                        onClick = { openZhuijuUrl(context, resource.primaryUrl) },
                    )
                }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun ZhuijuGlyph(category: ZhuijuCategory, size: androidx.compose.ui.unit.Dp = 36.dp) {
    val colors = LocalPrismColors.current
    Box(
        Modifier
            .size(size)
            .clip(squircle(12.dp))
            .background(colors.primary.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = categoryIcon(category),
            contentDescription = null,
            tint = colors.primary,
            modifier = Modifier.size(size * 0.56f),
        )
    }
}

private fun categoryIcon(category: ZhuijuCategory): ImageVector = when (category) {
    ZhuijuCategory.ONLINE_VIDEO -> Icons.Rounded.Movie
    ZhuijuCategory.VIDEO_APP -> Icons.Rounded.PhoneAndroid
    ZhuijuCategory.CLOUD_SEARCH -> Icons.Rounded.Cloud
    ZhuijuCategory.MAGNET_SEARCH -> Icons.Rounded.Download
    ZhuijuCategory.SUBTITLES -> Icons.Rounded.Subtitles
    ZhuijuCategory.PLAYER -> Icons.Rounded.Tv
    ZhuijuCategory.SUBSCRIPTION -> Icons.Rounded.Podcasts
    ZhuijuCategory.TVBOX_CONFIG -> Icons.Rounded.Tune
    ZhuijuCategory.OPEN_SOURCE -> Icons.Rounded.Code
    ZhuijuCategory.OTHER -> Icons.Rounded.LiveTv
}

private fun zhuijuStatusColor(
    resource: ZhuijuResource,
    colors: io.github.prism.ui.PrismColors,
): Color = when (resource.statusKey) {
    "reachable", "recommended", "verified" -> colors.success
    "restricted", "caution", "pending" -> colors.warning
    "unreachable", "temporarily_unavailable", "removed" -> colors.error
    else -> colors.onSurfaceVariant
}

private fun zhuijuRiskColor(
    risk: String,
    colors: io.github.prism.ui.PrismColors,
): Color = when (risk) {
    "high" -> colors.error
    "medium" -> colors.warning
    "low" -> colors.success
    else -> colors.onSurfaceVariant
}

private fun scoreText(value: Double): String =
    String.format(Locale.US, "%.1f", value)

private fun scoreRows(resource: ZhuijuResource): List<Pair<String, Double>> = listOf(
    "资源数量" to resource.scores.more,
    "打开速度" to resource.scores.speed,
    "干净程度" to resource.scores.clean,
    "长期稳定" to resource.scores.stable,
    "使用门槛" to resource.scores.ease,
)

private fun riskRows(resource: ZhuijuResource): List<Pair<String, String>> = listOf(
    "版权风险" to resource.risks.copyright,
    "安全风险" to resource.risks.safety,
    "隐私风险" to resource.risks.privacy,
    "支付风险" to resource.risks.payment,
)

private fun openZhuijuUrl(context: android.content.Context, url: String) {
    if (!url.startsWith("http")) {
        copyText(context, url, "地址")
        return
    }
    val opened = runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    }.getOrDefault(false)
    if (!opened) copyText(context, url, "地址")
}
