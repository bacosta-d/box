package com.bacosta.d.box.index.feed

import com.bacosta.d.box.index.IndexEntry

internal fun chunk15(): List<IndexEntry> = chunk(
    idPrefix = "feed-ch-news-04",
    lang = "中文",
    group = "新闻 / 外文媒体",
    items = listOf(
        f("自由亚洲电台普通话", "https://www.rfa.org/arc/outboundfeeds/mandarin/rss/"),
        f("共同网", "https://feedx.net/rss/kyodo.xml"),
        f("《联合早报》-中港台-即时", "https://plink.anyfeeder.com/zaobao/realtime/china", "https://www.zaobao.com/realtime/china"),
        f("Axios每日简报", "https://axiosbriefautorss.onrender.com/axiosbrief.xml", "https://github.com/yourusername/AxiosRSS"),
        f("日经中文网", "https://feedx.net/rss/nikkei.xml"),
        f("澳大利亚广播公司", "https://plink.anyfeeder.com/abc/cn", "http://www.abc.net.au/"),
        f("BBC News 中文网", "https://feeds.feedburner.com/cnbbc"),
        f("纽约时报", "https://plink.anyfeeder.com/nytimes/cn", "https://nytimes.com/"),
        f("华尔街日报", "https://cn.wsj.com/zh-hans/rss"),
        f("朝鲜日报", "https://feedx.net/rss/chosun.xml"),
        f("德国之声", "https://feedx.net/rss/dw.xml"),
        f("iDaily · 每日环球视野", "https://plink.anyfeeder.com/idaily/today", "https://idai.ly/"),
        f("法广", "https://plink.anyfeeder.com/rfi/cn", "http://rfi.fr/"),
        f("中央社", "https://feedx.net/rss/cna.xml"),
        f("《联合早报》-国际-即时", "https://plink.anyfeeder.com/zaobao/realtime/world", "https://www.zaobao.com/realtime/world"),
        f("新闻提要 | NHK WORLD-JAPAN News", "https://rsshub.bestblogs.dev/nhk/news/zh", "https://www3.nhk.or.jp/nhkworld/zh/news/list/"),
    ),
)
