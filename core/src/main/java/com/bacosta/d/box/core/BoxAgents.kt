package com.bacosta.d.box.core

/**
 * 请求头里「我们是谁」的唯一出处。
 *
 * 之前 7 个 UA 常量散在各模块：`box/1.0`（Net / GitHub / 测速 / 壁纸）、
 * `okhttp/3.12.2`（小米主题）、桌面 Chrome 131 在 `DownloadService` 与 `ParseHttp`
 * 各写一遍。值变了要改 7 处，改漏就有一批来源开始 403。
 */
object BoxAgents {

    /** 自家接口 / 公开 CDN 用的标识。 */
    const val BOX = "box/1.0"

    /** 桌面 Chrome：解析直链、下载引擎默认用它，多数站点按它放行。 */
    const val CHROME_DESKTOP =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/131.0.0.0 Safari/537.36"

    /** 移动端 Chrome：应用商店、手机版页面要它才给移动版数据。 */
    const val CHROME_MOBILE =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/126.0.0.0 Mobile Safari/537.36"
}
