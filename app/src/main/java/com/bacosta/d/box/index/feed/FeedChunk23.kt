package com.bacosta.d.box.index.feed

import com.bacosta.d.box.index.IndexEntry

internal fun chunk23(): List<IndexEntry> = chunk(
    idPrefix = "feed-en-blogs-02",
    lang = "英文",
    group = "个人博客",
    items = listOf(
        f("Amit Merchant", "https://www.amitmerchant.com/feed.xml", "https://www.amitmerchant.com/"),
    ),
)
