package com.bacosta.d.box.index.feed

import com.bacosta.d.box.index.IndexEntry
import com.bacosta.d.box.index.IndexCategory

internal const val REPO_PAGE = "https://github.com/zerahchu/rsslist"

internal data class RawFeed(
    val title: String,
    val url: String,
    val pageUrl: String,
)

internal fun f(title: String, url: String, pageUrl: String = REPO_PAGE): RawFeed =
    RawFeed(title, url, pageUrl)

internal fun chunk(
    idPrefix: String,
    lang: String,
    group: String,
    items: List<RawFeed>,
): List<IndexEntry> = items.mapIndexed { index, item ->
    IndexEntry(
        id = "$idPrefix-${index + 1}",
        category = IndexCategory.FEED,
        title = item.title,
        summary = "$lang · $group RSS 订阅源",
        url = item.url,
        pageUrl = item.pageUrl,
        count = group,
        badge = lang,
        copyPrimary = true,
        warning = proxyWarning(item.url),
    )
}

private fun proxyWarning(url: String): String? {
    val host = url.substringAfter("://").substringBefore('/').lowercase()
    return if (host.contains("rsshub.") || host == "plink.anyfeeder.com" || host == "feedx.net")
        "公共 RSSHub 或代理地址可能限流或失效；订阅失败时可换用其他来源。"
    else null
}
