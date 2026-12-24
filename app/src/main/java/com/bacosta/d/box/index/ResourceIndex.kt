package com.bacosta.d.box.index

import com.bacosta.d.box.core.BoxAgents
import com.bacosta.d.box.core.BoxHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

/**
 * 网络资源索引的静态条目。
 *
 * 分类数据来自 liufuyou/read、Lin-arm/GKD_subscription、Adpro-Team/GKD_THS_List、
 * skxingyu/lx_music-、pdone/lx-music-source、zhiyuan1i/adblock_list、
 * 217heidai/adblockfilters 和 zerahchu/rsslist 的公开页面；只收录入口、订阅地址与说明，
 * 不内置规则 / 音源。
 *
 * 洛雪在线音源的「可用」状态来自 pdone 仓库的健康检查文件，进页时由 [refreshLxHealth]
 * 拉取最新结果覆盖静态标注（拉不到就沿用静态值）。
 * 这些资源可能执行 JS 或请求第三方接口，使用前请只选择可信来源。
 */

enum class IndexCategory(val key: String, val label: String) {
    READ_SOURCES("read_sources", "阅读"),
    GKD_SUBSCRIPTION("gkd_subscription", "GKD订阅"),
    LX_SOURCES("lx_sources", "洛雪音源"),
    ADBLOCK("adblock", "adblock规则"),
    FEED("feed", "RSS订阅"),
}

data class IndexEntry(
    val id: String,
    val category: IndexCategory,
    val title: String,
    val summary: String,
    val url: String,
    val pageUrl: String? = null,
    /** 可直接交给小说工具的网络导入地址；第一项是首选，失败后依次尝试镜像。 */
    val importUrls: List<String> = emptyList(),
    /** 需要在 GKD 等外部 App 里粘贴的订阅/镜像地址。 */
    val mirrorUrls: List<String> = emptyList(),
    /** 详情页主按钮改为复制订阅地址，而不是打开网页。 */
    val copyPrimary: Boolean = false,
    /** 本地音源包/压缩包这类需要下载的条目。 */
    val download: Boolean = false,
    val count: String? = null,
    val size: String? = null,
    val badge: String? = null,
    val warning: String? = null,
) {
    val isImportable: Boolean get() = importUrls.isNotEmpty()
    val openUrl: String get() = pageUrl ?: url
}

private const val LX_REPO_PAGE = "https://github.com/pdone/lx-music-source"
private const val LX_REPO_RAW = "https://gh-proxy.org/raw.githubusercontent.com/pdone/lx-music-source/main/"

private const val LX_ONLINE_WARNING = "在线源可能随上游失效；索引会尽量显示最新健康状态，优先选择标「可用」的。"

/** pdone 仓库的健康检查结果：sources 里是 音源名 → 可用 / 异常 / 失效。 */
private const val LX_HEALTH_URL =
    "https://raw.githubusercontent.com/pdone/lx-music-source/health-status/health-state.json"

object ResourceIndex {
    val entries: List<IndexEntry> = listOf(
        IndexEntry(
            id = "yck-novel",
            category = IndexCategory.READ_SOURCES,
            title = "YCK 书单 1067 · 墨辰整理 7.1",
            summary = "从 YCK 书单里筛出的纯小说书源，保留搜索与发现规则；267 条，适合想一次导入较多源的人。",
            url = "https://raw.githubusercontent.com/liufuyou/read/main/sources/yck-novel.json",
            pageUrl = "https://liufuyou.github.io/read/import/yck-novel.html",
            importUrls = listOf(
                "https://raw.githubusercontent.com/liufuyou/read/main/sources/yck-novel.json",
                "https://cdn.jsdelivr.net/gh/liufuyou/read@main/sources/yck-novel.json",
            ),
            count = "267 条",
            size = "3.0 MB",
            badge = "书源",
        ),
        IndexEntry(
            id = "yiove-novel",
            category = IndexCategory.READ_SOURCES,
            title = "Yiove 星辰整理书源合集",
            summary = "从 Yiove 书源合集里筛出的 714 条纯小说书源；覆盖更广，导入时需要多等一会儿。",
            url = "https://raw.githubusercontent.com/liufuyou/read/main/sources/yiove-novel.json",
            pageUrl = "https://liufuyou.github.io/read/import/yiove-novel.html",
            importUrls = listOf(
                "https://raw.githubusercontent.com/liufuyou/read/main/sources/yiove-novel.json",
                "https://cdn.jsdelivr.net/gh/liufuyou/read@main/sources/yiove-novel.json",
            ),
            count = "714 条",
            size = "3.3 MB",
            badge = "书源",
        ),
        IndexEntry(
            id = "xiu2-yuedu",
            category = IndexCategory.READ_SOURCES,
            title = "XIU2 书源 · 22 条",
            summary = "条数最少、导入最快的一份书源；适合先试水，或只想要少量稳定来源。",
            url = "https://bitbucket.org/xiu2/yuedu/raw/master/shuyuan",
            pageUrl = "https://yuedu.xiu2.xyz",
            importUrls = listOf(
                "https://bitbucket.org/xiu2/yuedu/raw/master/shuyuan",
                "https://jsd.onmicrosoft.cn/gh/XIU2/Yuedu/shuyuan",
                "https://cdn.jsdmirror.com/gh/XIU2/Yuedu/shuyuan",
            ),
            count = "22 条",
            size = "163 KB",
            badge = "书源",
            warning = "22 条里有 3 条 http:// 地址，Android 9 起可能导入失败；第三方镜像能看到请求内容。",
        ),
        IndexEntry(
            id = "gkd-lin-arm",
            category = IndexCategory.GKD_SUBSCRIPTION,
            title = "Lin-arm GKD 第三方订阅 · v666",
            summary = "社区续更的 GKD 规则订阅：11 类、1025 个应用、2581 条规则；默认只开启「开屏广告」，其它按需开启。",
            url = "https://gkd-subscription-667.pages.dev/gkd.json5",
            mirrorUrls = listOf(
                "https://gkd-subscription-667.pages.dev/gkd.json5",
                "https://raw.githubusercontent.com/Lin-arm/GKD_subscription/main/dist/gkd.json5",
                "https://xget.xi-xu.me/gh/Lin-arm/GKD_subscription/raw/main/dist/gkd.json5",
                "https://fastly.jsdelivr.net/gh/Lin-arm/GKD_subscription@main/dist/gkd.json5",
                "https://cdn.jsdelivr.net/gh/Lin-arm/GKD_subscription@main/dist/gkd.json5",
            ),
            count = "1025 应用",
            size = "2581 规则",
            badge = "订阅",
            copyPrimary = true,
            warning = "国内平台请勿传播；规则开得越多越耗电，也可能拖慢触发。订阅每日 02:30 后更新。",
        ),
        IndexEntry(
            id = "gkd-adpro",
            category = IndexCategory.GKD_SUBSCRIPTION,
            title = "Adpro 的 GKD 订阅",
            summary = "作者 Adpro，订阅标识 825；提供 gitmirror 与 npmmirror 国内源，已停止维护。",
            url = "https://raw.gitmirror.com/Adpro-Team/GKD_subscription/main/dist/Adpro_gkd.json5",
            mirrorUrls = listOf(
                "https://raw.gitmirror.com/Adpro-Team/GKD_subscription/main/dist/Adpro_gkd.json5",
                "https://registry.npmmirror.com/@adpro/gkd_subscription/latest/files/dist/Adpro_gkd.json5",
            ),
            count = "标识 825",
            size = "已停止",
            badge = "订阅",
            copyPrimary = true,
            warning = "已停止维护，优先选择仍在维护的订阅。",
        ),
        IndexEntry(
            id = "gkd-aisouler",
            category = IndexCategory.GKD_SUBSCRIPTION,
            title = "AIsouler 的 GKD 订阅",
            summary = "作者 AIsouler，订阅标识 666；提供 npmmirror 与 GitHub 源，已停止维护。",
            url = "https://registry.npmmirror.com/@aisouler/gkd_subscription/latest/files/dist/AIsouler_gkd.json5",
            mirrorUrls = listOf(
                "https://registry.npmmirror.com/@aisouler/gkd_subscription/latest/files/dist/AIsouler_gkd.json5",
                "https://raw.githubusercontent.com/AIsouler/GKD_subscription/main/dist/AIsouler_gkd.json5",
            ),
            count = "标识 666",
            size = "已停止",
            badge = "订阅",
            copyPrimary = true,
            warning = "已停止维护，优先选择仍在维护的订阅。",
        ),
        IndexEntry(
            id = "gkd-aoguai",
            category = IndexCategory.GKD_SUBSCRIPTION,
            title = "奥怪的 GKD 订阅",
            summary = "作者 aoguai，订阅标识 86；提供 GitHub、npmmirror、gitmirror 与 jsDelivr 四个来源。",
            url = "https://raw.githubusercontent.com/aoguai/subscription/custom/dist/aoguai_gkd.json5",
            mirrorUrls = listOf(
                "https://raw.githubusercontent.com/aoguai/subscription/custom/dist/aoguai_gkd.json5",
                "https://registry.npmmirror.com/@aoguai/subscription/latest/files/dist/aoguai_gkd.json5",
                "https://raw.gitmirror.com/aoguai/subscription/custom/dist/aoguai_gkd.json5",
                "https://cdn.jsdelivr.net/gh/aoguai/subscription@custom/dist/aoguai_gkd.json5",
            ),
            count = "标识 86",
            size = "维护中",
            badge = "订阅",
            copyPrimary = true,
            warning = "订阅标识相同只能选一个导入。",
        ),
        IndexEntry(
            id = "gkd-ganlin",
            category = IndexCategory.GKD_SUBSCRIPTION,
            title = "甘霖的 GKD 订阅",
            summary = "作者 ganlinte，订阅标识 233；提供 GitHub 与 npmmirror 国内源。",
            url = "https://raw.githubusercontent.com/ganlinte/GKD-subscription/main/dist/ganlin_gkd.json5",
            mirrorUrls = listOf(
                "https://raw.githubusercontent.com/ganlinte/GKD-subscription/main/dist/ganlin_gkd.json5",
                "https://registry.npmmirror.com/@ganlinte/gkd-subscription/latest/files",
            ),
            count = "标识 233",
            size = "维护中",
            badge = "订阅",
            copyPrimary = true,
        ),
        IndexEntry(
            id = "gkd-mengnian",
            category = IndexCategory.GKD_SUBSCRIPTION,
            title = "梦念逍遥的 GKD 订阅",
            summary = "作者 梦念逍遥，订阅标识 1；npmmirror 国内源，订阅由内部规定更新链接。",
            url = "https://registry.npmmirror.com/gkd-subscription/latest/files",
            count = "标识 1",
            size = "维护中",
            badge = "订阅",
            copyPrimary = true,
            warning = "更新链接由订阅内部规定，导入后不要随意更换来源。",
        ),
        IndexEntry(
            id = "gkd-jiuqianyuan",
            category = IndexCategory.GKD_SUBSCRIPTION,
            title = "九千院的 GKD 订阅",
            summary = "作者 jiuqianyuan，订阅标识 717；提供 gitmirror 国内源，已停止维护。",
            url = "https://raw.gitmirror.com/jiuqianyuan/GKD_subscription/main/dist/gkd.json5",
            count = "标识 717",
            size = "已停止",
            badge = "订阅",
            copyPrimary = true,
            warning = "已停止维护，优先选择仍在维护的订阅。",
        ),
        IndexEntry(
            id = "gkd-mrlc",
            category = IndexCategory.GKD_SUBSCRIPTION,
            title = "Mrlc 的 GKD 订阅",
            summary = "作者 Mrlc，订阅标识 2；Cloudflare 国内源。",
            url = "https://gkd-mrlc.pages.dev/gkd.json5",
            count = "标识 2",
            size = "维护中",
            badge = "订阅",
            copyPrimary = true,
        ),
        IndexEntry(
            id = "lx-pack-0912",
            category = IndexCategory.LX_SOURCES,
            title = "洛雪音源整合包 · 0912",
            summary = "推荐的本地音源包，含 lx-music-source-v6（修复）等 12 个文件；解压后在 LX Music 音源设置里本地导入 .js。",
            url = "https://raw.githubusercontent.com/skxingyu/lx_music-/main/0912-update.zip",
            mirrorUrls = listOf(
                "https://cdn.jsdelivr.net/gh/skxingyu/lx_music-@main/0912-update.zip",
                "https://fastly.jsdelivr.net/gh/skxingyu/lx_music-@main/0912-update.zip",
            ),
            count = "12 个文件",
            size = "119 KB",
            badge = "音源包",
            download = true,
            warning = "本地音源测试截止 2026-09-12；在线音源未测试，导入前自行确认。",
        ),
        IndexEntry(
            id = "lx-single-v8",
            category = IndexCategory.LX_SOURCES,
            title = "LX 单个音源 · v8",
            summary = "11-26 更新的单文件音源包，包含 lx-music-source-v8.js；只需要一个音源时用它。",
            url = "https://raw.githubusercontent.com/skxingyu/lx_music-/main/11-26-lx_source%28lx%E5%8D%95%E4%B8%AA%E9%9F%B3%E6%BA%90%29.zip",
            mirrorUrls = listOf(
                "https://cdn.jsdelivr.net/gh/skxingyu/lx_music-@main/11-26-lx_source%28lx%E5%8D%95%E4%B8%AA%E9%9F%B3%E6%BA%90%29.zip",
                "https://fastly.jsdelivr.net/gh/skxingyu/lx_music-@main/11-26-lx_source%28lx%E5%8D%95%E4%B8%AA%E9%9F%B3%E6%BA%90%29.zip",
            ),
            count = "1 个文件",
            size = "29 KB",
            badge = "音源包",
            download = true,
        ),
        IndexEntry(
            id = "lx-qingliang",
            category = IndexCategory.LX_SOURCES,
            title = "清凉音源 · QingLiang",
            summary = "pdone/lx-music-source 的单文件在线音源；在 LX Music 的音源导入里选在线导入并粘贴地址。",
            url = LX_REPO_RAW + "qingliang/latest.js",
            pageUrl = LX_REPO_PAGE,
            count = "在线源",
            size = "26 KB",
            badge = "音源",
            copyPrimary = true,
            warning = LX_ONLINE_WARNING,
        ),
        IndexEntry(
            id = "lx-changqing",
            category = IndexCategory.LX_SOURCES,
            title = "长青 SVIP 音源 · ChangQing",
            summary = "长青 SVIP 在线音源，覆盖 QQ / 网易云 / 酷我 / 酷狗等平台；直接在线导入 LX Music。",
            url = LX_REPO_RAW + "changqing/latest.js",
            pageUrl = LX_REPO_PAGE,
            count = "在线源",
            size = "27 KB",
            badge = "音源",
            copyPrimary = true,
            warning = LX_ONLINE_WARNING,
        ),
        IndexEntry(
            id = "lx-doubao",
            category = IndexCategory.LX_SOURCES,
            title = "豆包音源 · DouBao",
            summary = "体积较大的在线音源，内置网易云官方、GD Studio 等多个接口，覆盖面广。",
            url = LX_REPO_RAW + "doubao/latest.js",
            pageUrl = LX_REPO_PAGE,
            count = "在线源",
            size = "60 KB",
            badge = "音源",
            copyPrimary = true,
            warning = LX_ONLINE_WARNING,
        ),
        IndexEntry(
            id = "lx-suyin",
            category = IndexCategory.LX_SOURCES,
            title = "溯音音源 · SuYin",
            summary = "溯音在线音源，包含 QQ、网易云、酷我音乐三个接口。",
            url = LX_REPO_RAW + "suyin/latest.js",
            pageUrl = LX_REPO_PAGE,
            count = "在线源",
            size = "17 KB",
            badge = "音源",
            copyPrimary = true,
            warning = LX_ONLINE_WARNING,
        ),
        IndexEntry(
            id = "lx-huanyin",
            category = IndexCategory.LX_SOURCES,
            title = "幻音音源 · HuanYin",
            summary = "幻音在线音源，体积小、加载快；在 LX Music 的在线导入里粘贴地址。",
            url = LX_REPO_RAW + "huanyin/latest.js",
            pageUrl = LX_REPO_PAGE,
            count = "在线源",
            size = "7 KB",
            badge = "音源",
            copyPrimary = true,
            warning = LX_ONLINE_WARNING,
        ),
        IndexEntry(
            id = "lx-helloworld",
            category = IndexCategory.LX_SOURCES,
            title = "HelloWorld 音源",
            summary = "按平台拆成酷我、酷狗、QQ 等多个接口的在线音源，适合只想要某一平台的场景。",
            url = LX_REPO_RAW + "helloworld/latest.js",
            pageUrl = LX_REPO_PAGE,
            count = "在线源",
            size = "21 KB",
            badge = "音源",
            copyPrimary = true,
            warning = LX_ONLINE_WARNING,
        ),
        IndexEntry(
            id = "lx-xinghai",
            category = IndexCategory.LX_SOURCES,
            title = "星海音乐源 · XingHai",
            summary = "星海音乐源在线地址；导入后按需在 LX Music 里启用。",
            url = LX_REPO_RAW + "xinghai/latest.js",
            pageUrl = LX_REPO_PAGE,
            count = "在线源",
            size = "25 KB",
            badge = "音源",
            copyPrimary = true,
            warning = LX_ONLINE_WARNING,
        ),
        IndexEntry(
            id = "lx-qdy",
            category = IndexCategory.LX_SOURCES,
            title = "QDY 音源",
            summary = "以星海主 / 备与溯音为主的聚合在线音源，QQ 接口较多。",
            url = LX_REPO_RAW + "qdy/latest.js",
            pageUrl = LX_REPO_PAGE,
            count = "在线源",
            size = "30 KB",
            badge = "音源",
            copyPrimary = true,
            warning = LX_ONLINE_WARNING,
        ),
        IndexEntry(
            id = "lx-fish",
            category = IndexCategory.LX_SOURCES,
            title = "Fish 音源",
            summary = "接口最多的在线音源，但单文件约 600 KB，在线导入和首次加载都偏慢。",
            url = LX_REPO_RAW + "fish/latest.js",
            pageUrl = LX_REPO_PAGE,
            count = "在线源",
            size = "600 KB",
            badge = "音源",
            copyPrimary = true,
            warning = "文件较大，导入与解析都慢；网络差时建议改用体积小的音源。",
        ),
        IndexEntry(
            id = "lx-hyw",
            category = IndexCategory.LX_SOURCES,
            title = "HYW 音源",
            summary = "HYW 在线音源，带版本号与更新检查。",
            url = LX_REPO_RAW + "hyw/latest.js",
            pageUrl = LX_REPO_PAGE,
            count = "在线源",
            size = "24 KB",
            badge = "音源",
            copyPrimary = true,
            warning = LX_ONLINE_WARNING,
        ),
        IndexEntry(
            id = "lx-jiexiang",
            category = IndexCategory.LX_SOURCES,
            title = "解响音源 · JieXiang",
            summary = "解响在线音源，提供单 / 双 songmid、空 uin 等 QQ 接口变体。",
            url = LX_REPO_RAW + "jiexiang/latest.js",
            pageUrl = LX_REPO_PAGE,
            count = "在线源",
            size = "83 KB",
            badge = "音源",
            copyPrimary = true,
            warning = LX_ONLINE_WARNING,
        ),
        IndexEntry(
            id = "lx-xinglan",
            category = IndexCategory.LX_SOURCES,
            title = "星岚音源 · XingLan",
            summary = "聚合落月 QQ、云记 QQ、HYWmusic 等多个 QQ 接口的在线音源，文件较大。",
            url = LX_REPO_RAW + "xinglan/latest.js",
            pageUrl = LX_REPO_PAGE,
            count = "在线源",
            size = "74 KB",
            badge = "音源",
            copyPrimary = true,
            warning = LX_ONLINE_WARNING,
        ),
        IndexEntry(
            id = "lx-yuningxi",
            category = IndexCategory.LX_SOURCES,
            title = "雨凝溪音源 · YuNingXi",
            summary = "大体积聚合音源，接口多；在线导入和加载都偏慢。",
            url = LX_REPO_RAW + "yuningxi/latest.js",
            pageUrl = LX_REPO_PAGE,
            count = "在线源",
            size = "140 KB",
            badge = "音源",
            copyPrimary = true,
            warning = "文件较大，加载偏慢；网络差时建议改用体积小的音源。",
        ),
        IndexEntry(
            id = "lx-site",
            category = IndexCategory.LX_SOURCES,
            title = "洛雪音源站 · lx-ms",
            summary = "pdone/lx-music-source 的网页版，按「本站链接」在线导入；站点托管在 Cloudflare Pages 等三处。",
            url = "https://lx-ms.pages.dev",
            pageUrl = "https://lx-ms.vercel.app",
            count = "在线站",
            badge = "站点",
            warning = "页面上的本站链接随仓库更新；打不开时换 vercel / netlify 镜像。",
        ),
        IndexEntry(
            id = "lx-pdone-repo",
            category = IndexCategory.LX_SOURCES,
            title = "洛雪音源仓库 · pdone",
            summary = "上面所有在线音源的来源仓库，含原始 GitHub 地址、加速地址与更新说明。",
            url = LX_REPO_PAGE,
            badge = "来源",
        ),
        IndexEntry(
            id = "lx-repo",
            category = IndexCategory.LX_SOURCES,
            title = "洛雪音源仓库 · skxingyu",
            summary = "本分类的本地音源包与说明来源；仓库里还有旧版包和更多音源。",
            url = "https://github.com/skxingyu/lx_music-",
            badge = "来源",
        ),
        IndexEntry(
            id = "xiu2-site",
            category = IndexCategory.READ_SOURCES,
            title = "XIU2/Yuedu 分享页",
            summary = "作者整理的轻量书源页，提供二维码、本地下载和多个网络导入地址。",
            url = "https://yuedu.xiu2.xyz",
            badge = "站点",
        ),
        IndexEntry(
            id = "yiove-site",
            category = IndexCategory.READ_SOURCES,
            title = "Yiove 书源仓库",
            summary = "可自己挑书源的站点；星辰整理合集收录较全，里面约八成是小说。",
            url = "https://shuyuan.yiove.com/",
            badge = "站点",
        ),
        IndexEntry(
            id = "yck-site",
            category = IndexCategory.READ_SOURCES,
            title = "YckCeo 源仓库",
            summary = "书源、漫画源与 TVBox 接口都有，站方称收录 5000+ 书源；域名常换，收藏发布页更稳。",
            url = "https://www.yck2026.fun/",
            pageUrl = "https://yckceo.vip/",
            badge = "站点",
        ),
        IndexEntry(
            id = "dahuilang-backup",
            category = IndexCategory.READ_SOURCES,
            title = "大灰狼书源备份仓",
            summary = "原仓库被 GitHub 屏蔽后的备份，含书源、净化规则与安装包；这里只作为来源索引。",
            url = "https://github.com/shidahuilang/shuyuan-bak",
            badge = "站点",
            warning = "不要再使用流传的旧 raw 地址；安装包不要装。书源包很大，失败率也高。",
        ),
        IndexEntry(
            id = "dahuilang-clean",
            category = IndexCategory.READ_SOURCES,
            title = "大灰狼净化规则 · 26 条",
            summary = "30 KB 的净化规则包，导入很快；和书源不是同一种 JSON，不能直接导入小说工具。",
            url = "https://raw.githubusercontent.com/shidahuilang/shuyuan-bak/main/jinghua.json",
            count = "26 条",
            size = "30 KB",
            badge = "规则",
            warning = "规则文件仅适合支持净化规则的阅读客户端；本工具只提供链接复制。",
        ),
        IndexEntry(
            id = "import-page",
            category = IndexCategory.READ_SOURCES,
            title = "阅读书源一键导入页",
            summary = "liufuyou/read 的 GitHub Pages 导入页；用浏览器打开后，点按钮唤起阅读客户端。",
            url = "https://liufuyou.github.io/read/import/",
            badge = "工具",
            warning = "微信 / QQ 内置浏览器可能拦截 legado:// 唤起链接，需要点「在浏览器打开」。",
        ),
        IndexEntry(
            id = "tts",
            category = IndexCategory.READ_SOURCES,
            title = "TTS 语音转发",
            summary = "第三方的微软朗读转发服务，和书源无关，但常和阅读一起使用。",
            url = "https://tts.228088.xyz",
            badge = "工具",
        ),
        IndexEntry(
            id = "index-repo",
            category = IndexCategory.READ_SOURCES,
            title = "索引仓库 · liufuyou/read",
            summary = "本工具第一批数据的来源仓库，包含完整 README、导入页生成脚本与书源清单。",
            url = "https://github.com/liufuyou/read",
            badge = "来源",
        ),
        IndexEntry(
            id = "adblock-zhiyuan-basic",
            category = IndexCategory.ADBLOCK,
            title = "adblock-basic · 基础规则",
            summary = "针对中文区网站的快速去广告规则，体积小、适合直接订阅；可能漏掉部分广告。",
            url = "https://cdn.jsdelivr.net/gh/zhiyuan1i/adblock_list@master/adblock.txt",
            mirrorUrls = listOf(
                "https://cdn.jsdelivr.net/gh/zhiyuan1i/adblock_list@master/adblock.txt",
                "https://raw.githubusercontent.com/zhiyuan1i/adblock_list/master/adblock.txt",
            ),
            count = "基础规则",
            size = "748 KB",
            badge = "规则",
            copyPrimary = true,
            warning = "中文区规则；未过滤的广告可换用 plus 版复现。",
        ),
        IndexEntry(
            id = "adblock-zhiyuan-lite",
            category = IndexCategory.ADBLOCK,
            title = "adblock-lite · 移动规则",
            summary = "面向中文网站并针对移动设备优化，文件比基础版更小，适合手机常驻订阅。",
            url = "https://cdn.jsdelivr.net/gh/zhiyuan1i/adblock_list@master/adblock_lite.txt",
            mirrorUrls = listOf(
                "https://cdn.jsdelivr.net/gh/zhiyuan1i/adblock_list@master/adblock_lite.txt",
                "https://raw.githubusercontent.com/zhiyuan1i/adblock_list/master/adblock_lite.txt",
            ),
            count = "移动规则",
            size = "691 KB",
            badge = "规则",
            copyPrimary = true,
        ),
        IndexEntry(
            id = "adblock-zhiyuan-plus",
            category = IndexCategory.ADBLOCK,
            title = "adblock-plus · 增强规则",
            summary = "覆盖中文及大部分常用网站的高质量规则，拦截更全，体积也更大。",
            url = "https://cdn.jsdelivr.net/gh/zhiyuan1i/adblock_list@master/adblock_plus.txt",
            mirrorUrls = listOf(
                "https://cdn.jsdelivr.net/gh/zhiyuan1i/adblock_list@master/adblock_plus.txt",
                "https://raw.githubusercontent.com/zhiyuan1i/adblock_list/master/adblock_plus.txt",
            ),
            count = "增强规则",
            size = "11 MB",
            badge = "规则",
            copyPrimary = true,
            warning = "拦截更全但体积大；移动设备导入前先确认客户端的规则上限。",
        ),
        IndexEntry(
            id = "adblock-zhiyuan-privacy",
            category = IndexCategory.ADBLOCK,
            title = "adblock-privacy · 隐私规则",
            summary = "阻止常见隐私跟踪、日志收集器和分析脚本，可与广告规则并用。",
            url = "https://cdn.jsdelivr.net/gh/zhiyuan1i/adblock_list@master/adblock_privacy.txt",
            mirrorUrls = listOf(
                "https://cdn.jsdelivr.net/gh/zhiyuan1i/adblock_list@master/adblock_privacy.txt",
                "https://raw.githubusercontent.com/zhiyuan1i/adblock_list/master/adblock_privacy.txt",
            ),
            count = "隐私规则",
            size = "19 MB",
            badge = "规则",
            copyPrimary = true,
            warning = "隐私规则体积较大，适合桌面端或不限规则数量的客户端。",
        ),
        IndexEntry(
            id = "adblock-217-dns",
            category = IndexCategory.ADBLOCK,
            title = "AdGuard DNS 合并规则",
            summary = "217heidai 每 8 小时合并更新的 AdGuard / AdGuard Home DNS 规则，已去重并清理失效域名。",
            url = "https://cdn.jsdelivr.net/gh/217heidai/adblockfilters@dist/adblockdns.txt",
            mirrorUrls = listOf(
                "https://cdn.jsdelivr.net/gh/217heidai/adblockfilters@dist/adblockdns.txt",
                "https://raw.githubusercontent.com/217heidai/adblockfilters/dist/adblockdns.txt",
                "https://gh-proxy.com/https://raw.githubusercontent.com/217heidai/adblockfilters/dist/adblockdns.txt",
            ),
            count = "AdGuard DNS",
            size = "5.6 MB",
            badge = "规则",
            copyPrimary = true,
            warning = "完整版体积大；移动端或规则上限较低时先用 Lite。",
        ),
        IndexEntry(
            id = "adblock-217-filter",
            category = IndexCategory.ADBLOCK,
            title = "AdGuard 浏览器合并规则",
            summary = "面向 AdGuard 等浏览器插件的完整合并规则，覆盖广告、跟踪与常见弹窗。",
            url = "https://cdn.jsdelivr.net/gh/217heidai/adblockfilters@dist/adblockfilters.txt",
            mirrorUrls = listOf(
                "https://cdn.jsdelivr.net/gh/217heidai/adblockfilters@dist/adblockfilters.txt",
                "https://raw.githubusercontent.com/217heidai/adblockfilters/dist/adblockfilters.txt",
                "https://ghfast.top/https://raw.githubusercontent.com/217heidai/adblockfilters/dist/adblockfilters.txt",
            ),
            count = "AdGuard",
            size = "5.8 MB",
            badge = "规则",
            copyPrimary = true,
            warning = "完整版体积大；与 DNS 规则同时订阅前先确认客户端是否重复处理。",
        ),
        IndexEntry(
            id = "adblock-217-lite",
            category = IndexCategory.ADBLOCK,
            title = "AdGuard Lite 合并规则",
            summary = "只保留国内域名的轻量版，体积明显更小，适合手机和规则数量受限的客户端。",
            url = "https://cdn.jsdelivr.net/gh/217heidai/adblockfilters@dist/adblockfilterslite.txt",
            mirrorUrls = listOf(
                "https://cdn.jsdelivr.net/gh/217heidai/adblockfilters@dist/adblockfilterslite.txt",
                "https://raw.githubusercontent.com/217heidai/adblockfilters/dist/adblockfilterslite.txt",
                "https://gh-proxy.com/https://raw.githubusercontent.com/217heidai/adblockfilters/dist/adblockfilterslite.txt",
            ),
            count = "Lite",
            size = "2.9 MB",
            badge = "规则",
            copyPrimary = true,
        ),
        IndexEntry(
            id = "adblock-217-domain",
            category = IndexCategory.ADBLOCK,
            title = "域名拦截规则",
            summary = "纯域名列表，适配 InviZible Pro、personalDNSfilter 等按域名拦截的工具。",
            url = "https://cdn.jsdelivr.net/gh/217heidai/adblockfilters@dist/adblockdomain.txt",
            mirrorUrls = listOf(
                "https://cdn.jsdelivr.net/gh/217heidai/adblockfilters@dist/adblockdomain.txt",
                "https://raw.githubusercontent.com/217heidai/adblockfilters/dist/adblockdomain.txt",
            ),
            count = "域名列表",
            size = "4.9 MB",
            badge = "规则",
            copyPrimary = true,
        ),
        IndexEntry(
            id = "adblock-217-hosts",
            category = IndexCategory.ADBLOCK,
            title = "Hosts 拦截规则",
            summary = "可直接用于 hosts 的合并列表，适合路由器、Pi-hole 或本地 hosts 工具。",
            url = "https://cdn.jsdelivr.net/gh/217heidai/adblockfilters@dist/adblockhosts.txt",
            mirrorUrls = listOf(
                "https://cdn.jsdelivr.net/gh/217heidai/adblockfilters@dist/adblockhosts.txt",
                "https://raw.githubusercontent.com/217heidai/adblockfilters/dist/adblockhosts.txt",
            ),
            count = "Hosts",
            size = "6.7 MB",
            badge = "规则",
            copyPrimary = true,
        ),
    ) + FeedIndex.entries

    /** 静态默认状态：以 pdone 仓库 2026-12-22 的健康检查为准，拉不到在线结果时用它。 */
    private val LX_HEALTH_DEFAULT = mapOf(
        "changqing" to "可用",
        "doubao" to "可用",
        "feichangdao" to "可用",
        "fish" to "可用",
        "flower" to "异常",
        "grass" to "异常",
        "helloworld" to "可用",
        "huanyin" to "可用",
        "huibq" to "失效",
        "hyw" to "可用",
        "jiexiang" to "可用",
        "juhe" to "异常",
        "qdy" to "可用",
        "qingliang" to "可用",
        "suyin" to "可用",
        "xinghai" to "可用",
        "xinglan" to "可用",
        "yuningxi" to "可用",
    )

    val categories: List<IndexCategory> = IndexCategory.entries

    /**
     * 当前列表：静态条目 + 在线音源的健康状态。
     *
     * 洛雪在线音源的条目地址统一是 [LX_REPO_RAW] + `音源名/latest.js`，
     * 从地址就能取回音源名去查 [health]；健康检查里出现、静态条目还没收录的音源
     * 会补一条合成条目，badge 直接显示 可用 / 异常 / 失效。
     */
    @Volatile
    var current: List<IndexEntry> = applyHealth(entries)
        private set

    /** 最近一次成功拉取健康检查的时间说明；没拉到就是 null。 */
    @Volatile
    var healthNote: String? = null
        private set

    /**
     * 拉取 pdone 仓库的在线音源健康检查结果（每次进页调一次）。
     *
     * 失败静默返回 false，[current] 保持上一次的结果，绝不因为网络问题把列表清空。
     */
    suspend fun refreshLxHealth(): Boolean = withContext(Dispatchers.IO) {
        val text = runCatching {
            val request = Request.Builder()
                .url(LX_HEALTH_URL)
                .header("User-Agent", BoxAgents.CHROME_DESKTOP)
                .build()
            BoxHttp.withTimeouts(connectMs = 8_000, readMs = 8_000).newCall(request)
                .execute().use { response ->
                    if (!response.isSuccessful) return@use ""
                    response.body?.string().orEmpty()
                }
        }.getOrDefault("")
        if (text.isBlank()) return@withContext false
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return@withContext false
        val sources = root.optJSONObject("sources") ?: return@withContext false
        val map = mutableMapOf<String, String>()
        val keys = sources.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val status = sources.optString(key)
            if (status.isNotBlank()) map[key] = status
        }
        if (map.isEmpty()) return@withContext false
        val extra = (map.keys - entries.mapNotNull { it.lxSlug() }.toSet()).sorted().map { slug ->
            IndexEntry(
                id = "lx-health-$slug",
                category = IndexCategory.LX_SOURCES,
                title = "$slug 在线音源",
                summary = "健康检查文件里新出现的音源（$slug），已自动加入索引；在 LX Music 的在线导入里粘贴地址。",
                url = LX_REPO_RAW + "$slug/latest.js",
                pageUrl = LX_REPO_PAGE,
                count = "在线源",
                badge = "音源",
                copyPrimary = true,
                warning = LX_ONLINE_WARNING,
            )
        }
        current = applyHealth(entries + extra, map)
        healthNote = root.optString("updated_at").takeIf { it.isNotBlank() }
        true
    }

    private fun applyHealth(
        base: List<IndexEntry>,
        health: Map<String, String> = LX_HEALTH_DEFAULT,
    ): List<IndexEntry> = base.map { entry ->
        val slug = entry.lxSlug() ?: return@map entry
        val status = health[slug] ?: return@map entry
        entry.copy(badge = status, summary = "${entry.summary}（健康检查：$status）")
    }

    /** 在线音源条目的地址 → 音源名；不是本仓库的在线音源返回 null。 */
    private fun IndexEntry.lxSlug(): String? =
        url.removePrefix(LX_REPO_RAW).takeIf { it != url }
            ?.substringBefore("/latest.js")?.takeIf { it.isNotBlank() }
}
