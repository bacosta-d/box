package com.bacosta.d.box.index.feed

import com.bacosta.d.box.index.IndexEntry

internal fun chunk21(): List<IndexEntry> = chunk(
    idPrefix = "feed-en-big-02",
    lang = "英文",
    group = "大厂与技术平台",
    items = listOf(
        f("JavaScript", "https://developer.mozilla.org/en-US/docs/Web/JavaScript/news.rss"),
        f("Josh Haberman", "https://blog.reverberate.org/feed.xml", "https://blog.reverberate.org/"),
        f("8th Light Insights", "https://8thlight.com/insights/feed/rss.xml", "https://8thlight.com/insights"),
        f("HashiCorp Blog", "https://www.hashicorp.com/blog/feed.xml", "https://hashicorp.com/blog"),
        f("NPR visuals team blog", "https://blog.apps.npr.org/atom.xml"),
        f("Infrequently Noted", "https://infrequently.org/feed/"),
        f("NVIDIA Blog", "https://blogs.nvidia.com/feed/", "https://blogs.nvidia.com/"),
        f("Hashrocket", "https://hashrocket.com/blog.rss", "https://hashrocket.com/blog.rss"),
        f("</> htmx - high power tools for html", "https://htmx.org/atom.xml", "https://htmx.org/"),
        f("Farnam Street", "https://fs.blog/feed/", "https://fs.blog/"),
        f("Replit Blog", "https://blog.replit.com/feed.xml", "https://blog.replit.com/"),
        f("Uber Engineering", "https://www.uber.com/blog/engineering/feed/"),
        f("Elastic Blog - Elasticsearch, Kibana, and ELK Stack", "https://www.elastic.co/blog/feed", "https://www.elastic.co/"),
        f("OLX Engineering - Medium", "https://tech.olx.com/feed", "https://tech.olx.com?source=rss----761b019b483f---4/"),
        f("The Cloudflare Blog", "https://blog.cloudflare.com/rss", "https://blog.cloudflare.com/"),
        f("Spotify Engineering", "https://engineering.atspotify.com/feed", "https://engineering.atspotify.com/"),
    ),
)
