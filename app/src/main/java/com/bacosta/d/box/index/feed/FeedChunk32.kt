package com.bacosta.d.box.index.feed

import com.bacosta.d.box.index.IndexEntry

internal fun chunk32(): List<IndexEntry> = chunk(
    idPrefix = "feed-en-sport-01",
    lang = "英文",
    group = "体育",
    items = listOf(
        f("Sports News - Latest Sports and Football News | Sky News", "https://feeds.skynews.com/feeds/rss/sports.xml", "https://news.sky.com/sports"),
        f("Soccer News", "https://www.soccernews.com/feed/", "https://www.soccernews.com/"),
        f("Sportskeeda", "https://api.sportskeeda.com/v3/feeds_v2/1414?limit=1000&response_type=w3c", "https://www.sportskeeda.com/"),
        f("Cricket news from ESPN Cricinfo.com", "https://www.espncricinfo.com/rss/content/story/feeds/0.xml", "https://www.espncricinfo.com/"),
        f("Tennis - ATP World Tour", "https://www.atptour.com/en/media/rss-feed/xml-feed", "https://www.atptour.com/"),
        f("www.espn.com - SOCCER", "https://www.espn.com/espn/rss/soccer/news", "https://www.espn.com/"),
        f("NDTV News Search Records Found 1000", "http://feeds.feedburner.com/ndtvsports-cricket"),
        f("CBS Sports Headlines", "https://www.cbssports.com/rss/headlines/", "https://www.cbssports.com/"),
        f("Perfect Tennis", "https://www.perfect-tennis.com/feed/", "https://www.perfect-tennis.com/"),
    ),
)
