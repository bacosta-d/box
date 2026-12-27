package com.bacosta.d.box.index.feed

import com.bacosta.d.box.index.IndexEntry

internal fun chunk31(): List<IndexEntry> = chunk(
    idPrefix = "feed-en-science-01",
    lang = "英文",
    group = "科学",
    items = listOf(
        f("Grist", "https://grist.org/feed/", "https://grist.org/"),
        f("Scientific American Content: Global", "http://rss.sciam.com/ScientificAmerican-Global", "https://www.scientificamerican.com/"),
        f("Latest Science News -- ScienceDaily", "https://www.sciencedaily.com/rss/all.xml", "https://www.sciencedaily.com/news/"),
        f("The Christian Science Monitor | Science", "https://rss.csmonitor.com/feeds/science"),
        f("Science | HowStuffWorks", "https://syndication.howstuffworks.com/rss/science", "https://science.howstuffworks.com/"),
        f("Conge", "https://conge.livingwithfcs.org/feed.xml", "https://conge.livingwithfcs.org/"),
        f("60-Second Science", "http://rss.sciam.com/sciam/60secsciencepodcast", "https://www.sciencequickly.com/"),
        f("Science", "https://feeds.science.org/rss/science.xml", "https://www.science.org/journal/science"),
        f("Phys.org - latest science and technology news stories", "https://phys.org/rss-feed/", "https://phys.org/"),
        f("This Week in Science – The Kickass Science Podcast", "http://www.twis.org/feed/", "https://www.twis.org/"),
        f("Interjected Future", "https://interjectedfuture.com/rss/", "https://interjectedfuture.com/"),
        f("Science | The Guardian", "https://www.theguardian.com/science/rss"),
        f("New Scientist - Home", "https://www.newscientist.com/feed/home/", "https://www.newscientist.com/"),
        f("MedPageToday.com - medical news for physicians", "https://www.medpagetoday.com/rss/headlines.xml", "https://www.medpagetoday.com/"),
        f("BBC/Health", "https://plink.anyfeeder.com/bbc/health", "https://www.bbc.co.uk/news/health"),
        f("Shirtloads of Science", "https://shirtloadsofscience.libsyn.com/rss", "http://shirtloadsofscience.libsyn.com/podcast"),
        f("BBC/Science & Environment", "https://plink.anyfeeder.com/bbc/science_and_environment", "https://www.bbc.co.uk/news/science_and_environment"),
        f("Nature", "https://www.nature.com/nature.rss", "http://feeds.nature.com/nature/rss/current"),
        f("Scientific American News", "http://rss.sciam.com/ScientificAmerican-News", "https://www.scientificamerican.com/section/news/"),
        f("Science-Based Medicine", "https://sciencebasedmedicine.org/feed/", "https://sciencebasedmedicine.org/"),
    ),
)
