package com.bacosta.d.box

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.random.Random

/**
 * 应用来源。每个来源就是「一个请求地址 + 一段解析」，没有额外依赖。
 */
enum class AppSource(val id: String, val label: String) {
    TENCENT("tencent", "应用宝"),
    VIVO("vivo", "vivo"),
    APPCHINA("appchina", "应用汇"),
    BOX7723("7723", "7723"),
    KUAIBAO("kuaibao", "好游快爆");

    companion object {
        fun fromId(id: String?): AppSource = entries.firstOrNull { it.id == id } ?: TENCENT
    }
}

/**
 * 应用商店检索：搜索应用，拿到直链后交给系统下载。
 *
 * 各来源的取链方式：
 *  - 应用宝   sj.qq.com 的 __NEXT_DATA__ 里每条结果都带 download_url（imtt 直链）；
 *             imtt2.dd.qq.com 走 https 会回空页，必须换成 imtt.dd.qq.com。
 *  - vivo     main.appstore.vivo.com.cn 的搜索接口直接给 download_url。
 *  - 应用汇   m.appchina.com/ajax/search 直接给 apkUrl。
 *  - 7723     搜索只给站内 id，要 POST /game/down 换 downsurl。
 *  - 好游快爆 搜索只给站内 id，详情页内嵌 downInfo.apkurl。
 *
 * 本模块只负责检索和取直链，下载交给系统。
 */
object AppStore {

    private const val MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/126.0 Mobile Safari/537.36"
    private const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/126.0 Safari/537.36"
    private val NEXT_DATA = Regex(
        "<script id=\"__NEXT_DATA__\"[^>]*>(.*?)</script>",
        RegexOption.DOT_MATCHES_ALL,
    )

    data class App(
        val pkg: String,
        val name: String,
        val version: String,
        val sizeBytes: Long,
        val icon: String,
        val intro: String,
        val developer: String,
        val category: String,
        /** 已知直链；为空表示点下去要先解析一次。 */
        val url: String,
        val source: AppSource,
        /** 解析直链用的站内 id（7723 / 好游快爆）。 */
        val extraId: String = "",
    )

    val sources = listOf(
        AppSource.TENCENT,
        AppSource.VIVO,
        AppSource.APPCHINA,
        AppSource.BOX7723,
        AppSource.KUAIBAO,
    )

    suspend fun search(source: AppSource, keyword: String): List<App> = withContext(Dispatchers.IO) {
        val word = keyword.trim()
        if (word.isEmpty()) return@withContext emptyList()
        when (source) {
            AppSource.TENCENT -> searchTencent(word)
            AppSource.VIVO -> searchVivo(word)
            AppSource.APPCHINA -> searchAppchina(word)
            AppSource.BOX7723 -> search7723(word)
            AppSource.KUAIBAO -> searchKuaibao(word)
        }
    }

    /** 拿直链：本来就有就原样返回，没有就按来源再解析一次。 */
    suspend fun resolveUrl(app: App): String = withContext(Dispatchers.IO) {
        if (app.url.isNotBlank()) return@withContext app.url
        when (app.source) {
            AppSource.TENCENT, AppSource.VIVO, AppSource.APPCHINA -> app.url
            AppSource.BOX7723 -> resolve7723(app.extraId)
            AppSource.KUAIBAO -> resolveKuaibao(app.extraId)
        }
    }

    // ---------------------------------------------------------------- 应用宝

    private fun searchTencent(keyword: String): List<App> {
        val html = request(
            "https://sj.qq.com/search?q=" + enc(keyword),
            headers = mapOf("User-Agent" to MOBILE_UA),
        )
        val raw = NEXT_DATA.find(html)?.groupValues?.getOrNull(1) ?: return emptyList()
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyList()
        val components = root.optJSONObject("props")
            ?.optJSONObject("pageProps")
            ?.optJSONObject("dynamicCardResponse")
            ?.optJSONObject("data")
            ?.optJSONArray("components")
            ?: return emptyList()

        val out = LinkedHashMap<String, App>()
        for (i in 0 until components.length()) {
            val items = components.optJSONObject(i)
                ?.optJSONObject("data")
                ?.optJSONArray("itemData")
                ?: continue
            for (j in 0 until items.length()) {
                val item = items.optJSONObject(j) ?: continue
                val pkg = str(item, "pkg_name")
                if (pkg.isEmpty() || out.containsKey(pkg)) continue

                val apk = str(item, "download_url")
                val exe = str(item, "apk_url")
                val direct = if (apk.isNotEmpty()) apk else exe
                // 没有直链的小游戏 / 占位条目直接跳过
                if (direct.isEmpty()) continue

                out[pkg] = App(
                    pkg = pkg,
                    name = str(item, "name").ifEmpty { pkg },
                    version = str(item, "version_name"),
                    sizeBytes = item.optLong("apk_size"),
                    icon = https(str(item, "icon")),
                    intro = str(item, "editor_intro"),
                    developer = str(item, "developer"),
                    category = str(item, "cate_name_new").ifEmpty { str(item, "cate_name") },
                    url = https(direct.replace("imtt2.dd.qq.com", "imtt.dd.qq.com")),
                    source = AppSource.TENCENT,
                )
            }
        }
        return out.values.toList()
    }

    // ---------------------------------------------------------------- vivo

    private fun searchVivo(keyword: String): List<App> {
        val body = linkedMapOf(
            "key" to keyword,
            "id" to "0",
            "page_index" to "1",
            "apps_per_page" to "20",
            "target" to "local",
            "cfrom" to "2",
            "app_version" to "2100",
            "model" to "V2405A",
            "deviceType" to "android",
            "av" to "35",
            "an" to "15",
            "mfr" to "vivo",
            "density" to "3.0",
            "screensize" to "1220_2712",
            "pictype" to "webp",
            "cs" to "0",
        ).entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }

        val text = request(
            "https://main.appstore.vivo.com.cn/port/packages/",
            method = "POST",
            body = body,
            headers = mapOf(
                "User-Agent" to MOBILE_UA,
                "Content-Type" to "application/x-www-form-urlencoded",
            ),
        )
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return emptyList()
        val response = root.optJSONObject("data")?.optJSONObject("appSearchResponse") ?: root
        val list = response.optJSONArray("value") ?: JSONArray()
        val out = mutableListOf<App>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val pkg = str(item, "package_name")
            val name = str(item, "title_zh")
            if (pkg.isEmpty() || name.isEmpty()) continue
            val download = https(str(item, "download_url"))
            if (download.isEmpty()) continue
            out += App(
                pkg = pkg,
                name = name,
                version = str(item, "version_name"),
                // vivo 的 size 单位是 KB
                sizeBytes = item.optLong("size") * 1024,
                icon = https(str(item, "icon_url")),
                intro = str(item, "description"),
                developer = str(item, "developer"),
                category = "",
                url = download,
                source = AppSource.VIVO,
            )
        }
        return out
    }

    // ---------------------------------------------------------------- 应用汇

    private fun searchAppchina(keyword: String): List<App> {
        val text = request(
            "https://m.appchina.com/ajax/search/" + encPath(keyword) + "/1",
            headers = mapOf(
                "User-Agent" to MOBILE_UA,
                "Accept" to "application/json",
                "Referer" to "https://m.appchina.com/",
            ),
        )
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return emptyList()
        val list = root.optJSONArray("list") ?: JSONArray()
        val out = mutableListOf<App>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val name = str(item, "name")
            if (name.isEmpty()) continue
            out += App(
                pkg = str(item, "packageName"),
                name = name,
                version = "",
                sizeBytes = parseSize(str(item, "size")),
                icon = https(str(item, "iconUrl")),
                intro = str(item, "shortDesc"),
                developer = "",
                category = str(item, "likePercentage"),
                url = https(str(item, "apkUrl")),
                source = AppSource.APPCHINA,
            )
        }
        return out
    }

    // ---------------------------------------------------------------- 7723

    private fun search7723(keyword: String): List<App> {
        val text = request(
            "https://www.7723.cn/search?keyword=" + enc(keyword) + "&page=1&limit=20",
            headers = mapOf(
                "User-Agent" to DESKTOP_UA,
                "Accept" to "application/json",
                "X-Requested-With" to "XMLHttpRequest",
            ),
        )
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return emptyList()
        val data = root.optJSONArray("data") ?: JSONArray()
        val out = mutableListOf<App>()
        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val id = item.optString("id").trim()
            val name = str(item, "title")
            if (id.isEmpty() || name.isEmpty()) continue
            // UP 资源（/ups/）不是官方应用，过掉
            if (str(item, "detail_url").contains("/ups/")) continue
            out += App(
                pkg = "",
                name = name,
                version = "",
                sizeBytes = parseSize(str(item, "size")),
                icon = https(str(item, "icon")),
                intro = str(item, "intro"),
                developer = "",
                category = "",
                url = "",
                source = AppSource.BOX7723,
                extraId = id,
            )
        }
        return out
    }

    private fun resolve7723(appId: String): String {
        val text = request(
            "https://www.7723.cn/game/down",
            method = "POST",
            body = "id=" + enc(appId),
            headers = mapOf(
                "User-Agent" to DESKTOP_UA,
                "X-Requested-With" to "XMLHttpRequest",
            ),
        )
        val url = runCatching { JSONObject(text).optString("downsurl").trim() }.getOrNull().orEmpty()
        if (url.isEmpty()) throw IOException("7723 没给出下载地址")
        return https(url)
    }

    // ---------------------------------------------------------------- 好游快爆

    private fun searchKuaibao(keyword: String): List<App> {
        val body = "p=1&word=" + enc(keyword) + "&r=" + Random.nextDouble()
        val text = request(
            "https://www.3839.com/app/hykb_web/index.php?m=search&ac=searchjson",
            method = "POST",
            body = body,
            headers = mapOf(
                "User-Agent" to DESKTOP_UA,
                "X-Requested-With" to "XMLHttpRequest",
                "Referer" to "https://www.3839.com/search.php",
            ),
        )
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return emptyList()
        val fragment = root.optString("result").orEmpty()
        val out = mutableListOf<App>()
        for (match in Regex("<li[^>]*>[\\s\\S]*?</li>").findAll(fragment)) {
            val block = match.value
            val id = Regex("/a/(\\d+)\\.htm").find(block)?.groupValues?.get(1) ?: continue
            val name = Regex("sp-name\">([^<]+)").find(block)?.groupValues?.get(1)?.trim().orEmpty()
            if (name.isEmpty()) continue
            val stats = Regex("list-1-4\">([\\s\\S]*?)</p>").find(block)?.groupValues?.get(1).orEmpty()
            val tags = Regex("list-1-5\">([\\s\\S]*?)</div>").find(block)?.groupValues?.get(1).orEmpty()
            val category = Regex("<span>([^<]+)</span>").findAll(tags)
                .map { it.groupValues[1] }
                .lastOrNull()
                .orEmpty()
            out += App(
                pkg = "",
                name = name,
                version = "",
                sizeBytes = parseSize(stats),
                icon = https(Regex("<img[^>]+src=\"([^\"]+)\"").find(block)?.groupValues?.get(1).orEmpty()),
                intro = Regex("list-1-3\">([\\s\\S]*?)</p>").find(block)?.groupValues?.get(1).orEmpty().trim(),
                developer = "",
                category = category,
                url = "",
                source = AppSource.KUAIBAO,
                extraId = id,
            )
        }
        return out
    }

    private fun resolveKuaibao(appId: String): String {
        val html = request(
            "https://m.3839.com/a/" + appId + ".htm",
            headers = mapOf("User-Agent" to MOBILE_UA),
        )
        val raw = Regex("downInfo\\s*=\\s*(\\{[^{}]*\\})").find(html)?.groupValues?.get(1)
            ?: throw IOException("好游快爆没给出下载地址")
        val json = runCatching { JSONObject(raw) }.getOrNull()
            ?: throw IOException("好游快爆下载信息解析失败")
        val url = str(json, "apkurl")
        if (url.isEmpty()) throw IOException("好游快爆没给出下载地址")
        return https(url)
    }

    // ---------------------------------------------------------------- 工具

    private fun https(url: String): String {
        if (url.isEmpty()) return url
        val withScheme = if (url.startsWith("//")) "https:$url" else url
        return if (withScheme.startsWith("http://")) {
            "https://" + withScheme.removePrefix("http://")
        } else {
            withScheme
        }
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun encPath(value: String): String = enc(value).replace("+", "%20")

    /** org.json 的 optString 遇到 JSON null 会吐出 "null"，这里统一按空串处理。 */
    private fun str(item: JSONObject, key: String): String {
        if (!item.has(key) || item.isNull(key)) return ""
        return (item.opt(key) as? String)?.trim() ?: ""
    }

    /** "273.06MB" / "1.63G" → 字节数。 */
    private fun parseSize(text: String): Long {
        val match = Regex("([\\d.]+)\\s*([KMGT])B?", RegexOption.IGNORE_CASE).find(text) ?: return 0
        val value = match.groupValues[1].toDoubleOrNull() ?: return 0
        val unit = when (match.groupValues[2].uppercase()) {
            "K" -> 1024.0
            "M" -> 1024.0 * 1024
            "G" -> 1024.0 * 1024 * 1024
            "T" -> 1024.0 * 1024 * 1024 * 1024
            else -> return 0
        }
        return (value * unit).toLong()
    }

    // ---------------------------------------------------------------- HTTP

    private fun request(
        url: String,
        method: String = "GET",
        body: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 25_000
            instanceFollowRedirects = true
            requestMethod = method
            setRequestProperty("User-Agent", MOBILE_UA)
            setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
            setRequestProperty("Accept-Encoding", "identity")
            headers.forEach { (key, value) -> setRequestProperty(key, value) }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            }
        }
        try {
            if (body != null) {
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            val text = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw IOException(if (text.isBlank()) "HTTP $code" else "HTTP $code · ${text.take(120)}")
            }
            return text
        } finally {
            connection.disconnect()
        }
    }
}
