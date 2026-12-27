package com.bacosta.d.box.index.feed

import com.bacosta.d.box.index.IndexEntry

internal fun chunk30(): List<IndexEntry> = chunk(
    idPrefix = "feed-en-politics-01",
    lang = "英文",
    group = "政治",
    items = listOf(
        f("Al Jazeera", "https://www.aljazeera.com/xml/rss/all.xml"),
        f("The Wire China", "https://chinadigitaltimes.net/chinese/feed"),
        f("France 24 - International breaking news, top stories and headlines", "https://www.france24.com/en/rss", "https://www.france24.com/en/"),
        f("Swarajya", "https://prod-qt-images.s3.amazonaws.com/production/swarajya/feed.xml"),
        f("Article | The Nation", "https://www.thenation.com/feed/?post_type=article", "https://www.thenation.com/article/"),
        f("OpIndia", "https://feeds.feedburner.com/opindia"),
        f("BBC/Politics", "https://plink.anyfeeder.com/bbc/politics", "https://www.bbc.co.uk/news/politics"),
        f("Latest & Breaking News on Fox News", "https://moxie.foxnews.com/google-publisher/latest.xml", "https://www.foxnews.com/"),
        f("ABC News: Top Stories", "https://abcnews.go.com/abcnews/topstories", "http://abcnews.go.com/"),
        f("The Washington Post", "https://feeds.washingtonpost.com/rss/world"),
        f("Deutsche Welle", "https://rss.dw.com/rdf/rss-en-all"),
        f("Breitbart News", "http://feeds.feedburner.com/BreitbartFeed"),
        f("Jakarta Globe", "https://jakartaglobe.id/feed/"),
        f("Associated Press (AP)", "https://apnews.com/hub/ap-top-news/rss"),
        f("CNN.com - RSS Channel - Politics", "http://rss.cnn.com/rss/edition_politics.rss"),
        f("Associated Press", "https://feedx.net/rss/ap.xml"),
        f("Twitchy", "https://twitchy.com/category/us-politics/feed/"),
        f("The Moscow Times - Independent News From Russia", "https://www.themoscowtimes.com/rss/news", "https://www.themoscowtimes.com/news"),
        f("BBC/Top Stories", "https://plink.anyfeeder.com/bbc", "https://www.bbc.co.uk/news"),
        f("BBC News", "https://feeds.bbci.co.uk/news/rss.xml"),
        f("The New York Times", "https://rss.nytimes.com/services/xml/rss/nyt/HomePage.xml"),
        f("RedState", "https://redstate.com/feed/"),
        f("The Atlantic", "https://plink.anyfeeder.com/theatlantic", "https://www.theatlantic.com/"),
        f("CNN.com - RSS Channel - Top Stories", "http://rss.cnn.com/rss/edition.rss"),
        f("The Washington Post", "https://feeds.washingtonpost.com/rss/home-page"),
        f("Playbook", "https://rss.politico.com/playbook.xml", "https://rss.politico.com/playbook.xml"),
    ),
)
