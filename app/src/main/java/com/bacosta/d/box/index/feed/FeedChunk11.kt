package com.bacosta.d.box.index.feed

import com.bacosta.d.box.index.IndexEntry

internal fun chunk11(): List<IndexEntry> = chunk(
    idPrefix = "feed-ch-gov-01",
    lang = "中文",
    group = "政务",
    items = listOf(
        f("例行记者会_中华人民共和国外交部", "https://rsshub.bestblogs.dev/gov/fmprc/fyrbt", "https://www.mfa.gov.cn/web/wjdt_674879/fyrbt_674889"),
        f("领导人活动-外交部", "https://rsshub.bestblogs.dev/gov/mfa/wjdt/gjldrhd", "https://www.mfa.gov.cn/web/wjdt_674879/gjldrhd_674881"),
        f("数据发布", "https://www.stats.gov.cn/sj/zxfb/rss.xml", "https://www.stats.gov.cn/sj/zxfb/"),
        f("新闻发布-国家发展和改革委员会", "https://rsshub.bestblogs.dev/gov/ndrc/xwdt", "https://www.ndrc.gov.cn/xwdt/xwfb"),
        f("中国政府网 - 最新政策", "https://rsshub.bestblogs.dev/gov/zhengce/zuixin", "https://www.gov.cn/zhengce/zuixin/"),
        f("中华人民共和国国家发展和改革委员会 - 政府信息公开", "https://rsshub.bestblogs.dev/gov/ndrc/zfxxgk", "https://zfxxgk.ndrc.gov.cn/web/dirlist.jsp"),
    ),
)
