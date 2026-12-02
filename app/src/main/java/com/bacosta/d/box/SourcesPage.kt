package com.bacosta.d.box

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismGlyphs
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismType

/**
 * 工具引用的公开仓库。
 * 没有公开仓库的来源（例如小米主题链路是逆向本机应用的接口）不在这里展示。
 *
 * 行标题只放 `owner/repo`，去掉协议与 github.com 前缀，把宽度留给文字。
 */
private data class Source(
    /** 行标题显示的地址片段，GitHub 只留 owner/repo，其它站点留域名 + 路径。 */
    val display: String,
    /** 点击与复制用的完整地址。 */
    val url: String,
    val note: String,
)

private val sources = listOf(
    Source(
        display = "bacosta-d/box",
        url = "https://github.com/bacosta-d/box",
        note = "本应用源码",
    ),
    Source(
        display = "chen08209/prism_ui",
        url = "https://github.com/chen08209/prism_ui",
        note = "界面与配色规范的来源，prism 模块是 Compose 复刻",
    ),
    Source(
        display = "hunshcn/gh-proxy",
        url = "https://github.com/hunshcn/gh-proxy",
        note = "GitHub 解析使用的加速镜像",
    ),
    Source(
        display = "bjbjshao/RedmiK80Ultra-wallpaper-dock",
        url = "https://github.com/bjbjshao/RedmiK80Ultra-wallpaper-dock",
        note = "玻璃 Dock 的壁纸取色与毛玻璃方案来源",
    ),
    Source(
        display = "macherui/DevicesTool",
        url = "https://github.com/macherui/DevicesTool",
        note = "分区刷写的分区表与 dd 流程来源",
    ),
    Source(
        display = "Elaina-Liv/bootanim-maker",
        url = "https://github.com/Elaina-Liv/bootanim-maker",
        note = "开机动画的取帧、desc.txt 与模块结构来源，已移植为原生实现",
    ),
    Source(
        display = "bacosta-d/Mosend",
        url = "https://github.com/bacosta-d/Mosend",
        note = "局域网会话的协议来源，发现与传输帧格式与该项目一致",
    ),
    Source(
        display = "FengGuan/AppMarket",
        url = "https://gitlab.com/FengGuan/AppMarket",
        note = "应用商店多来源搜索与直链的来源，签名逻辑参考该项目的实现",
    ),
    Source(
        display = "酷安@鼻炎重症患者",
        url = "https://www.coolapk.com/u/1242221",
        note = "小米主题工具的接口来源，点击打开该酷安主页",
    ),
)
@Composable
fun SourcesPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current

    PrismScaffold(
        title = "代码来源",
        subtitle = "${sources.size} 个仓库",
        leading = { PrismGlyphs.Chevron(color = colors.onSurface, pointingRight = false) },
        leadingOnClick = onBack,
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = 40.dp,
            ),
        ) {
            item {
                PrismSectionHeader("仓库", first = true)
                PrismListGroup {
                    sources.forEachIndexed { index, source ->
                        PrismListRow(
                            title = source.display,
                            titleStyle = PrismType.SubheadlineEmphasized,
                            subtitle = source.note,
                            subtitleStyle = PrismType.Footnote,
                            showDivider = index != sources.lastIndex,
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(source.url))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }.onFailure { toast(context, "没有浏览器能打开") }
                            },
                            trailing = {
                                Text(
                                    text = "复制",
                                    style = PrismType.Caption2,
                                    color = colors.primary,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { copyText(context, source.url, "仓库地址") }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            },
                        )
                    }
                }
                PrismListFooter("点一行用浏览器打开仓库，右侧「复制」只复制完整地址；没有公开仓库的来源不在这里列出。")
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
