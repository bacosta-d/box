package com.bacosta.d.box.index.feed

import com.bacosta.d.box.index.IndexEntry

internal fun chunk27(): List<IndexEntry> = chunk(
    idPrefix = "feed-en-gaming-01",
    lang = "英文",
    group = "游戏娱乐",
    items = listOf(
        f("Eurogamer.net Latest Articles Feed", "https://www.eurogamer.net/feed", "https://www.eurogamer.net/feed"),
        f("PCGamer latest", "https://www.pcgamer.com/rss/", "https://www.pcgamer.com/"),
        f("Steam RSS News Feed", "https://store.steampowered.com/feeds/news.xml", "http://www.steampowered.com/"),
        f("Rock Paper Shotgun Latest Articles Feed", "https://www.rockpapershotgun.com/feed/", "https://www.rockpapershotgun.com/feed"),
        f("Gematsu", "https://www.gematsu.com/feed"),
        f("VGChartz", "http://feeds.feedburner.com/VGChartz"),
        f("Giant Bomb's Site Mashup", "https://www.giantbomb.com/feeds/mashup/", "https://www.giantbomb.com/feeds/mashup/"),
        f("GamesIndustry.biz Latest Articles Feed", "https://www.gamesindustry.biz/feed", "https://www.gamesindustry.biz/feed"),
        f("IGN Articles", "https://feeds.ign.com/ign/all", "https://www.ign.com/articles"),
        f("GameSpot", "https://www.gamespot.com/rss/news/"),
        f("RPG Cast", "http://feeds.feedburner.com/Rpgcast"),
        f("Kotaku", "https://kotaku.com/feed"),
        f("Polygon.com", "https://www.polygon.com/feed/", "https://www.polygon.com/"),
        f("The Escapist", "https://www.escapistmagazine.com/feed/", "https://www.escapistmagazine.com/"),
    ),
)
