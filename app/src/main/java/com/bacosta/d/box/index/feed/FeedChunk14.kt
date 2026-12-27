package com.bacosta.d.box.index.feed

import com.bacosta.d.box.index.IndexEntry

internal fun chunk14(): List<IndexEntry> = chunk(
    idPrefix = "feed-ch-news-03",
    lang = "中文",
    group = "新闻 / 科技",
    items = listOf(
        f("IT之家", "https://www.ithome.com/rss/", "https://www.ithome.com/"),
        f("人人都是产品经理", "https://www.woshipm.com/feed", "https://www.woshipm.com/"),
        f("奇客Solidot–传递最新科技情报", "https://www.solidot.org/index.rss", "https://www.solidot.org/"),
        f("机核", "https://www.gcores.com/rss", "https://www.gcores.com/"),
        f("InfoQ 推荐", "https://plink.anyfeeder.com/infoq/recommend", "https://www.infoq.cn/"),
        f("反斗限免", "https://free.apprcn.com/feed/", "https://free.apprcn.com/"),
        f("极道", "https://www.jdon.com/rss", "https://www.jdon.com/"),
        f("简书首页", "https://plink.anyfeeder.com/jianshu/home", "https://www.jianshu.com/"),
        f("掘金本周最热", "https://rsshub.bestblogs.dev/juejin/trending/all/weekly", "https://juejin.im/recommended?sort=weekly_hottest"),
        f("超能网", "https://plink.anyfeeder.com/expreview"),
        f("最新限免 / 促销应用", "https://rsshub.bestblogs.dev/gofans", "https://gofans.cn/"),
        f("小众软件", "https://feeds.appinn.com/appinns/", "https://www.appinn.com/"),
        f("动点科技", "https://cn.technode.com/feed/", "https://cn.technode.com/"),
        f("异次元软件世界", "https://feed.iplaysoft.com/", "https://www.iplaysoft.com/"),
        f("拆盒", "http://www.chaihezi.com/feed/", "https://www.chaihezi.com/"),
        f("极客公园", "https://www.geekpark.net/rss", "http://mainssl.geekpark.net/rss.rss"),
        f("雷峰网", "https://plink.anyfeeder.com/leiphone", "https://www.leiphone.com//"),
        f("爱范儿", "https://www.ifanr.com/feed", "https://www.ifanr.com?utm_source=rss&utm_medium=rss&utm_campaign=/"),
        f("精品MAC应用分享", "https://xclient.info/feed/", "https://xclient.info/"),
        f("收藏榜-周榜", "https://rsshub.bestblogs.dev/coolapk/hot/scb/weekly", "https://www.coolapk.com/"),
    ),
)
