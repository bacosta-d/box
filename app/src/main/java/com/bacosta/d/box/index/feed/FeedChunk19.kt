package com.bacosta.d.box.index.feed

import com.bacosta.d.box.index.IndexEntry

internal fun chunk19(): List<IndexEntry> = chunk(
    idPrefix = "feed-en-automotive-01",
    lang = "英文",
    group = "汽车",
    items = listOf(
        f("Latest Content - Car and Driver", "https://www.caranddriver.com/rss/all.xml/", "https://www.caranddriver.com/"),
        f("Autocar India - News", "https://www.autocarindia.com/rss/news", "https://www.autocarindia.com/"),
        f("BMW Blog", "https://feeds.feedburner.com/BmwBlog"),
        f("TheTruthAboutCars", "https://www.thetruthaboutcars.com/rss/feed/all", "https://www.thetruthaboutcars.com/"),
        f("Autoblog News", "https://www.autoblog.com/.rss/feed/7a401613-317c-4892-acfb-6f19ee932643.xml", "https://www.autoblog.com/"),
        f("Topgear.com.ph", "https://www.topgear.com.ph/feed/rss1", "https://www.topgear.com.ph/"),
        f("Car Body Design", "https://www.carbodydesign.com/feed/", "https://www.carbodydesign.com/"),
        f("Jalopnik - Obsessed with the culture of cars", "https://www.jalopnik.com/feed/", "https://www.jalopnik.com/"),
        f("Autocar RSS Feed", "https://www.autocar.co.uk/rss", "https://www.autocar.co.uk/"),
        f("Top Gear", "https://www.topgear.com/rss"),
        f("Carscoops", "https://www.carscoops.com/feed/", "https://www.carscoops.com/"),
    ),
)
