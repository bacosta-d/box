package com.bacosta.d.box.index.feed

import com.bacosta.d.box.index.IndexEntry

internal fun chunk01(): List<IndexEntry> = chunk(
    idPrefix = "feed-ch-bbs-01",
    lang = "中文",
    group = "论坛",
    items = listOf(
        f("『瀚思彼岸』» 智能家居技术论坛 - 『HomeAssistant』综合讨论区", "https://bbs.hassbian.com/forum.php?mod=rss&fid=38", "https://bbs.hassbian.com/forum-38-1.html"),
        f("虫部落", "https://www.chongbuluo.com/forum.php?mod=rss", "https://www.chongbuluo.com/forum.php"),
        f("恩山无线论坛 - 智能家庭网络设备(监控,音箱,无线,传感器,开关,照明等)", "https://www.right.com.cn/forum/forum.php?mod=rss&fid=287", "https://www.right.com.cn/forum/forum-287-1.html"),
        f("恩山无线论坛 - NAS、OSS、网盘等网络存储相关", "https://www.right.com.cn/forum/forum.php?mod=rss&fid=73", "https://www.right.com.cn/forum/forum-73-1.html"),
        f("恩山无线论坛 - OPENWRT专版", "https://www.right.com.cn/forum/forum.php?mod=rss&fid=72", "https://www.right.com.cn/forum/forum-72-1.html"),
        f("十大热门话题", "https://www.newsmth.net/nForum/rss/topten", "http://www.newsmth.net/nForum"),
        f("通信人家园 - 技术综合版块", "https://www.txrjy.com/forum.php?mod=rss&fid=11", "https://www.txrjy.com/forum.php?mod=forumdisplay&fid=11"),
        f("吾爱破解 - 52pojie.cn - 『精品软件区』", "https://www.52pojie.cn/forum.php?mod=rss&fid=16", "https://www.52pojie.cn/forum-16-1.html"),
        f("V2EX", "https://www.v2ex.com/index.xml", "https://www.v2ex.com/"),
    ),
)
