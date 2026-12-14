package com.bacosta.d.box.rss

/**
 * RSS / Atom 阅读器的数据模型。
 *
 * 订阅以 feed 地址（[RssFeed.origin]）为唯一标识；每篇文章的稳定 id 取 feed 里的
 * guid / id，缺失时回退到链接或「标题 + 时间」。与播客工具不同，这里不关心音频
 * enclosure，只保留正文、来源与发布时间，供「rss订阅」的卡片列表和阅读页使用。
 */

/** 一篇文章。 */
data class RssArticle(
    /** guid / id；订阅内唯一。 */
    val uid: String,
    val title: String,
    /** 原文链接。 */
    val link: String = "",
    val author: String = "",
    /** 原始发布时间字符串（用于展示兜底）。 */
    val pubDate: String = "",
    /** 解析后的发布时间（epoch 毫秒），0 表示无法解析。 */
    val timestamp: Long = 0L,
    /** 列表里用的一小段纯文本摘要。 */
    val summary: String = "",
    /** 正文纯文本（feed 提供全文时优先用它）。 */
    val content: String = "",
    /** 正文原始 HTML，阅读页用它保留图片 / 链接 / 排版。 */
    val contentHtml: String = "",
    val imageUrl: String = "",
)

/** 一个订阅：feed 元数据 + 已解析文章 + 增量校验信息。 */
data class RssFeed(
    /** feed 地址，订阅的唯一 id。 */
    val origin: String,
    val title: String,
    val siteLink: String = "",
    val description: String = "",
    val articles: List<RssArticle> = emptyList(),
    /** 上次拉取时间（毫秒）。 */
    val fetchedAt: Long = 0L,
    val eTag: String = "",
    val lastModified: String = "",
)

/** feed 解析结果。 */
data class ParsedRssFeed(
    val title: String,
    val siteLink: String,
    val description: String,
    val articles: List<RssArticle>,
    val eTag: String = "",
    val lastModified: String = "",
)
