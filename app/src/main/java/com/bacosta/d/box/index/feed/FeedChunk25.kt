package com.bacosta.d.box.index.feed

import com.bacosta.d.box.index.IndexEntry

internal fun chunk25(): List<IndexEntry> = chunk(
    idPrefix = "feed-en-design-01",
    lang = "英文",
    group = "设计",
    items = listOf(
        f("UX Movement", "https://uxmovement.com/feed/", "https://uxmovement.com/"),
        f("NN/g Nielsen Norman Group", "https://www.nngroup.com/feed/"),
        f("Figma", "https://medium.com/feed/@figma"),
        f("Brand New", "https://feeds.feedblitz.com/brandnew"),
        f("Interaction Design Foundation", "https://www.interaction-design.org/library/rss"),
        f("UX Magazine", "https://uxmag.com/feed", "https://uxmag.com/"),
        f("Freshome", "https://freshome.com/feed/"),
        f("Charles Féval", "https://fev.al/feed.xml"),
        f("ArchDaily", "https://www.archdaily.com/rss"),
        f("SiteInspire", "https://www.siteinspire.com/blog/feed/"),
        f("Architectural Digest", "https://www.architecturaldigest.com/feed/rss", "https://www.architecturaldigest.com/"),
        f("Trendir", "https://www.trendir.com/feed/"),
        f("JUST™ Creative", "https://feeds.feedburner.com/JustCreativeDesignBlog"),
        f("Sketch Blog", "https://www.sketch.com/blog/feed.xml", "https://www.sketch.com/"),
        f("NN/g latest articles and announcements", "https://www.nngroup.com/feed/rss/", "https://www.nngroup.com/feed/rss/"),
        f("ArchDaily", "http://feeds.feedburner.com/Archdaily"),
        f("Core77", "https://www.core77.com/blog/feed"),
        f("Yanko Design", "http://feeds.feedburner.com/yankodesign"),
        f("Design Milk - Architecture", "https://design-milk.com/category/architecture/feed/"),
        f("A List Apart: The Full Feed", "https://alistapart.com/main/feed/", "https://alistapart.com/"),
        f("The Architect’s Newspaper", "https://www.archpaper.com/feed", "https://www.archpaper.com/"),
        f("Identity Designed", "https://identitydesigned.com/feed/", "https://identitydesigned.com/"),
        f("Dezeen", "https://www.dezeen.com/feed/", "https://www.dezeen.com/"),
        f("MyDomaine", "https://www.mydomaine.com/feed"),
        f("Design Milk", "https://design-milk.com/feed/"),
        f("Awwwards - Blog", "https://www.awwwards.com/blog/feed/", "https://www.awwwards.com/"),
        f("It's Nice That", "https://www.itsnicethat.com/rss"),
        f("Dribbble", "https://dribbble.com/dribbble.rss"),
    ),
)
