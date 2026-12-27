package com.bacosta.d.box.index.feed

import com.bacosta.d.box.index.IndexEntry

internal fun chunk24(): List<IndexEntry> = chunk(
    idPrefix = "feed-en-business-01",
    lang = "英文",
    group = "商业财经",
    items = listOf(
        f("Music Business Worldwide", "https://www.musicbusinessworldwide.com/feed/", "https://www.musicbusinessworldwide.com/"),
        f("Moneyweb", "https://www.moneyweb.co.za/feed/"),
        f("Financial Samurai", "https://www.financialsamurai.com/feed/", "https://www.financialsamurai.com/"),
        f("Forbes", "https://www.forbes.com/business/feed/"),
        f("Business News Today: Latest Business News, Finance News", "https://www.thehindubusinessline.com/feeder/default.rss", "https://www.thehindubusinessline.com/"),
        f("Forbes", "https://www.forbes.com/innovation/feed/"),
        f("El Financiero", "https://www.elfinanciero.com.mx/arc/outboundfeeds/rss/?outputType=xml", "https://www.elfinanciero.com.mx/"),
        f("Economic Times", "https://economictimes.indiatimes.com/rssfeedstopstories.cms"),
        f("Business Insider", "https://plink.anyfeeder.com/businessinsider", "https://www.businessinsider.com/"),
        f("Reuters Money", "https://www.reuters.com/rss/money"),
        f("The Economist", "https://www.economist.com/rss/the-economist-sections"),
        f("The Wall Street Journal", "https://feeds.a.wsj.com/rss/WSJCOM-US-NONWS"),
        f("All News", "https://www.investing.com/rss/news.rss"),
        f("The Blog of Author Tim Ferriss", "https://tim.blog/feed/", "https://tim.blog/"),
        f("Money Crashers", "https://www.moneycrashers.com/feed/", "https://www.moneycrashers.com/"),
        f("Fortune | FORTUNE", "https://fortune.com/feed/fortune-feeds/?id=3230629", "https://fortune.com/"),
        f("Money Under 30", "https://www.moneyunder30.com/feed/", "https://www.moneyunder30.com/"),
        f("Yahoo Finance", "https://finance.yahoo.com/news/rssindex"),
        f("Reuters Business", "https://www.reuters.com/rss/business/"),
        f("SurveyMonkey", "https://www.surveymonkey.com/feed/", "https://www.surveymonkey.com/curiosity/"),
        f("The College Investor", "https://thecollegeinvestor.com/feed/"),
        f("Bloomberg", "https://www.bloomberg.com/feed/"),
        f("Bloomberg", "https://www.bloomberg.com/markets/rss"),
        f("BBC/Business", "https://plink.anyfeeder.com/bbc/business", "https://www.bbc.co.uk/news/business"),
        f("Side Hustle Nation", "https://www.sidehustlenation.com/feed", "https://www.sidehustlenation.com/"),
        f("Millennial Money", "https://millennialmoney.com/feed/"),
        f("Financial Times", "https://www.ft.com/rss/home/us"),
    ),
)
