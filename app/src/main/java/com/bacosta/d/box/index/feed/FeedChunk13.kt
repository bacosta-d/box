package com.bacosta.d.box.index.feed

import com.bacosta.d.box.index.IndexEntry

internal fun chunk13(): List<IndexEntry> = chunk(
    idPrefix = "feed-ch-news-02",
    lang = "中文",
    group = "新闻 / 生活方式",
    items = listOf(
        f("钛媒体：引领未来商业与生活新知", "https://www.tmtpost.com/feed", "http://www.tmtpost.com/"),
        f("果壳网 科学人", "https://plink.anyfeeder.com/guokr/scientific", "https://www.guokr.com/scientific"),
        f("音范丝|影音集", "http://www.yinfans.me/feed", "https://www.yinfans.me/"),
        f("华丽志", "https://luxe.co/feed", "https://luxe.co/"),
        f("理想生活实验室", "https://www.toodaylab.com/feed", "http://www.toodaylab.com/"),
    ),
)
