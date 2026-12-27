package com.bacosta.d.box

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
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
        display = "ScreamingHawk/phone-saver",
        url = "https://github.com/ScreamingHawk/phone-saver",
        note = "分享保存的落盘流程参考：分享入口、文件名解析、同名策略与相册通知（MIT）",
    ),
    Source(
        display = "GTDaven/MyPassword",
        url = "https://github.com/GTDaven/MyPassword",
        note = "密码管理的条目模型与交互参考（Apache-2.0），解锁改为系统验证，落盘改为 AES-GCM 加密",
    ),
    Source(
        display = "laoma528/awesome-zhuiju-free",
        url = "https://github.com/laoma528/awesome-zhuiju-free",
        note = "影视资源工具的 136 条资源数据与可用性检测结果（CC BY 4.0）",
    ),
    Source(
        display = "liufuyou/read",
        url = "https://github.com/liufuyou/read",
        note = "资源索引「阅读」分类的数据来源（CC BY-SA 4.0），书源版权归各作者",
    ),
    Source(
        display = "Lin-arm/GKD_subscription",
        url = "https://github.com/Lin-arm/GKD_subscription",
        note = "资源索引「GKD订阅」分类的订阅地址与说明；规则版权归作者",
    ),
    Source(
        display = "Adpro-Team/GKD_THS_List",
        url = "https://github.com/Adpro-Team/GKD_THS_List",
        note = "资源索引「GKD订阅」分类的第三方订阅列表来源（CC BY-NC-SA 4.0）",
    ),
    Source(
        display = "skxingyu/lx_music-",
        url = "https://github.com/skxingyu/lx_music-",
        note = "资源索引「洛雪音源」分类的本地音源包与在线音源地址；音源版权归各作者",
    ),
    Source(
        display = "zhiyuan1i/adblock_list",
        url = "https://github.com/zhiyuan1i/adblock_list",
        note = "资源索引「adblock规则」分类的中文区广告与隐私规则（GPL-3.0）",
    ),
    Source(
        display = "217heidai/adblockfilters",
        url = "https://github.com/217heidai/adblockfilters",
        note = "资源索引「adblock规则」分类的 AdGuard / DNS / hosts 合并规则（GPL-3.0）",
    ),
    Source(
        display = "zerahchu/rsslist",
        url = "https://github.com/zerahchu/rsslist",
        note = "资源索引「RSS订阅」分类的中英文 / 社交平台 OPML 订阅源合集",
    ),
    Source(
        display = "gh_mirrors/read3/read",
        url = "https://gitcode.com/gh_mirrors/read3/read",
        note = "小说工具的书源格式与真实示例来源（阅读书源索引仓库）",
    ),
    Source(
        display = "LegadoTeam/legado",
        url = "https://github.com/LegadoTeam/legado",
        note = "小说工具的规则语法参考：Jsoup / JSONPath / XPath 书源解析",
    ),
    Source(
        display = "bacosta-d/adm-prism",
        url = "https://github.com/bacosta-d/adm-prism",
        note = "内建下载器引擎的来源（ADM-COUI），分片下载、断点续传、进度与通知按该项目移植",
    ),
    Source(
        display = "chen08209/prism_ui",
        url = "https://github.com/chen08209/prism_ui",
        note = "界面与配色规范的来源，prism 模块是 Compose 复刻",
    ),
    Source(
        display = "kelecn/Built-in-wallpaper",
        url = "https://github.com/kelecn/Built-in-wallpaper",
        note = "壁纸图库「厂商壁纸」来源：19 个品牌的原厂壁纸（缩略图走 wsrv.nl 缩放）",
    ),
    Source(
        display = "api.zhuti.xiaomi.com",
        url = "https://api.zhuti.xiaomi.com",
        note = "壁纸图库「小米壁纸」来源：小米主题商店的壁纸专区（WALLPAPER）",
    ),
    Source(
        display = "IT-NuanxinPro/wallpaper-gallery",
        url = "https://github.com/IT-NuanxinPro/wallpaper-gallery",
        note = "壁纸图库的数据接口与 v1. 数据编码，解码逻辑按 codec.js 移植",
    ),
    Source(
        display = "hunshcn/gh-proxy",
        url = "https://github.com/hunshcn/gh-proxy",
        note = "GitHub 解析使用的加速镜像",
    ),
    Source(
        display = "moshengdeni/ghstore",
        url = "https://github.com/moshengdeni/ghstore",
        note = "GitHub 商店（代码货架）的推荐池、搜索查询与详情解析来源（MIT）",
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
        display = "CYQawa/YunX",
        url = "https://github.com/CYQawa/YunX",
        note = "云盘解析与视频解析的来源，10 个网盘与 6 个视频平台的解析链路按该项目移植（AGPL-3.0）",
    ),
    Source(
        display = "CharlesPikachu/musicsquare",
        url = "https://github.com/CharlesPikachu/musicsquare",
        note = "音乐工具的来源：四个平台的搜索与详情接口、交错合并、歌词与歌单结构按该项目移植（上游是纯前端单页站）",
    ),
    Source(
        display = "radio-browser.info",
        url = "https://www.radio-browser.info",
        note = "电台工具的公开目录：固定取国内（CN）电台，按标签 / 名称检索与流地址来自该服务",
    ),
    Source(
        display = "aimok04/podium",
        url = "https://github.com/aimok04/podium",
        note = "播客工具的来源：Apple Podcasts 搜索、lookup 与榜单接口、RSS 订阅结构与 OPML 备份按该项目移植（GPL-3.0）",
    ),
    Source(
        display = "Foxlape/GhostMode",
        url = "https://github.com/Foxlape/GhostMode",
        note = "幽灵模式工具的来源：IMS 关闭、网络掩码快照与预设命令按该项目移植（Apache-2.0）",
    ),
    Source(
        display = "jjjyu1940/-app",
        url = "https://github.com/jjjyu1940/-app",
        note = "临时邮箱工具的来源：Mail.tm 临时邮箱的调用流程按该项目的 Web Client 移植（MIT）",
    ),
    Source(
        display = "酷安@昆仑山下的儿子娃娃",
        url = "https://www.coolapk.com/u/28019551",
        note = "hosts 去广告与 CPU 调度工具的来源，点击打开该酷安主页",
    ),
    Source(
        display = "酷安@鼻炎重症患者",
        url = "https://www.coolapk.com/u/1242221",
        note = "小米主题工具的接口来源，点击打开该酷安主页",
    ),
    Source(
        display = "酷安@for_hk流星",
        url = "https://www.coolapk.com/u/555883",
        note = "氢壁纸的合成思路与贴图来源（原版氢气应用作者），点击打开该酷安主页",
    ),
)
@Composable
fun SourcesPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current

    PrismScaffold(
        title = "开源许可",
        subtitle = "${sources.size} 个仓库",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxHelpButton(
                ToolHelp(
                    title = "开源许可",
                    sections = listOf(
                        helpText(
                            "点一行用浏览器打开仓库，右侧「复制」只复制地址。",
                        ),
                    ),
                ),
            )
        },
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
                                BoxCopyButton(source.url, "复制")
                            },
                        )
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
