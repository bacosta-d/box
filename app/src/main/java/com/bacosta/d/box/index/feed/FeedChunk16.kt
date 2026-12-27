package com.bacosta.d.box.index.feed

import com.bacosta.d.box.index.IndexEntry

internal fun chunk16(): List<IndexEntry> = chunk(
    idPrefix = "feed-ch-news-05",
    lang = "中文",
    group = "新闻 / 商业",
    items = listOf(
        f("商业 - 财富中文网", "https://plink.anyfeeder.com/fortunechina/shangye", "https://www.fortunechina.com/shangye"),
        f("社群 - 韭研公社-研究共享，茁壮成长（原韭菜公社）", "https://rsshub.bestblogs.dev/jiuyangongshe/community", "https://www.jiuyangongshe.com/"),
        f("今日话题 - 雪球", "https://xueqiu.com/hots/topic/rss", "http://xueqiu.com/hots/topic"),
        f("经济日报", "https://plink.anyfeeder.com/jingjiribao", "http://www.ce.cn/"),
        f("界面新闻: 商业", "https://plink.anyfeeder.com/jiemian/business", "https://www.jiemian.com/lists/2.html"),
        f("界面新闻: 财经", "https://plink.anyfeeder.com/jiemian/finance", "https://www.jiemian.com/lists/800.html"),
        f("7*24小时全球财经直播_同花顺财经", "https://rsshub.bestblogs.dev/10jqka/realtimenews", "https://news.10jqka.com.cn/realtimenews.html"),
        f("第一财经 - 头条", "https://rsshub.bestblogs.dev/yicai/headline", "https://www.yicai.com/"),
        f("快讯 - Followin", "https://rsshub.bestblogs.dev/followin/news/zh-Hans", "https://followin.io/zh-Hans/news"),
        f("最热文章 - 日排行 - 格隆汇", "https://rsshub.bestblogs.dev/gelonghui/hot-article", "https://www.gelonghui.com/"),
        f("财联社 - 头条", "https://rsshub.bestblogs.dev/cls/depth/1000", "https://www.cls.cn/depth?id=1000"),
        f("穆迪评级(全部)", "https://rsshub.bestblogs.dev/moodysmismicrosite/report/%E5%85%A8%E9%83%A8", "https://www.moodysmismicrosite.com/report"),
        f("36氪", "https://www.36kr.com/feed", "http://36kr.com/"),
        f("财富中文网", "https://plink.anyfeeder.com/fortunechina", "https://www.fortunechina.com/"),
        f("21财经 - 热点", "https://rsshub.bestblogs.dev/21caijing/channel/%E7%83%AD%E7%82%B9"),
        f("新浪专栏-创事记", "https://plink.anyfeeder.com/sina/csj", "https://tech.sina.com.cn/chuangshiji"),
        f("财联社 - 热门文章排行榜", "https://rsshub.bestblogs.dev/cls/hot", "https://www.cls.cn/"),
    ),
)
