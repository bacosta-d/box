package com.bacosta.d.box.index.feed

import com.bacosta.d.box.index.IndexEntry

internal fun chunk12(): List<IndexEntry> = chunk(
    idPrefix = "feed-ch-news-01",
    lang = "中文",
    group = "新闻",
    items = listOf(
        f("界面新闻: 新闻", "https://plink.anyfeeder.com/jiemian/news", "https://www.jiemian.com/lists/801.html"),
        f("光明日报", "https://plink.anyfeeder.com/guangmingribao", "https://www.gmw.cn/"),
        f("喷嚏网-财经风云", "https://plink.anyfeeder.com/dapenti/caijing", "https://www.dapenti.com/blog/blog.asp?name=caijing"),
        f("中国日报: 时政", "https://plink.anyfeeder.com/chinadaily/china", "http://china.chinadaily.com.cn/5bd5639ca3101a87ca8ff636"),
        f("- 求是网", "https://plink.anyfeeder.com/qstheory", "http://www.qstheory.cn/v9zhuanqu/toutiao/index.htm"),
        f("人民日报", "https://plink.anyfeeder.com/people-daily", "http://www.people.com.cn/"),
        f("澎湃新闻", "https://feedx.net/rss/thepaper.xml"),
        f("喷嚏网-铂程斋", "https://plink.anyfeeder.com/dapenti/xilei", "https://www.dapenti.com/blog/blog.asp?name=xilei"),
        f("新华社新闻_新华网", "https://plink.anyfeeder.com/newscn/whxw", "http://www.news.cn/xhsxw.htm"),
        f("南方周末", "https://feedx.net/rss/infzm.xml"),
        f("虎嗅", "https://rss.huxiu.com/", "https://www.huxiu.com/"),
        f("爱思想 - 地缘政治", "https://rsshub.bestblogs.dev/aisixiang/zhuanti/366", "https://www.aisixiang.com/zhuanti/366.html"),
    ),
)
