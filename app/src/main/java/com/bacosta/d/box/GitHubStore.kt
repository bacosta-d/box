package com.bacosta.d.box

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale

/**
 * GitHub 商店（代码货架）的数据层，移植自 moshengdeni/ghstore（MIT）。
 *
 * 只做三件事：推荐/星榜的仓库池、关键词搜索、项目详情（含 README）。
 * Release 资产与下载复用仓库里已有的 [GitHub]（镜像回退 + 源码包兜底），
 * 不在这里重复造一套。
 */
object GitHubStore {

    /** 搜索/详情走 GitHub API，失败自动改走 box 已有的加速镜像。 */
    private const val API = "https://api.github.com"
    private val HEADERS = mapOf("Accept" to "application/vnd.github+json")

    /** 搜索结果每页条数：滚动到底部时用同一个页大小取下一页。 */
    const val SEARCH_PER_PAGE = 20

    /** 搜索结果 / 榜单里的一张卡片。 */
    data class Repo(
        val full: String,
        val desc: String = "",
        val avatar: String = "",
        val stars: Long = -1,
        val forks: Long = 0,
        val language: String = "",
        val pushedAt: String = "",
        val topics: List<String> = emptyList(),
    ) {
        val owner: String get() = full.substringBefore('/')
        val name: String get() = full.substringAfter('/')
        /**
         * 搜索结果带头像就用它；推荐池只有路径时按 owner 取头像。
         * 用 avatars.githubusercontent.com 而不是 github.com/<owner>.png：
         * 后者会 302 且走加速镜像会 404，前者直连与镜像都可用。
         */
        val avatarUrl: String
            get() = avatar.ifBlank { "https://avatars.githubusercontent.com/$owner?s=76" }
    }

    /** 项目详情：仓库信息 + README 正文。 */
    data class Detail(
        val full: String,
        val author: String = "",
        val avatar: String = "",
        val desc: String = "",
        val homepage: String = "",
        val language: String = "",
        val license: String = "",
        val updated: String = "",
        val stars: Long = 0,
        val forks: Long = 0,
        val issues: Long = 0,
        val topics: List<String> = emptyList(),
        val readme: String = "",
        /** 默认分支名：README 里的相对图片路径按它拼 raw 地址。 */
        val branch: String = "",
        val error: String? = null,
    )

    private data class Preset(val full: String, val desc: String, val stars: Long)

    /** 推荐池：githubstore 的 Preset.java，描述与已知星标数原样带来。 */
    private val POOL = listOf(
        Preset("2dust/v2rayNG", "Xray 内核代理客户端", 67640),
        Preset("MetaCubeX/ClashMetaForAndroid", "Clash Meta 图形客户端", 51326),
        Preset("TeamNewPipe/NewPipe", "轻量 YouTube 客户端", 41388),
        Preset("libre-tube/LibreTube", "Material 风格 YouTube 客户端", 13174),
        Preset("termux/termux-app", "Android 终端模拟器", 66911),
        Preset("RikkaApps/Shizuku", "免 Root 授权桥", 36439),
        Preset("gedoor/legado", "开源阅读器", 47388),
        Preset("maotoumao/MusicFree", "插件化音乐播放器", 29698),
        Preset("zhanghai/MaterialFiles", "Material Design 文件管理器", 0),
        Preset("ReVanced/revanced-manager", "ReVanced 补丁管理器", 0),
        Preset("yuliskov/SmartTube", "智能电视 / 手机 YouTube 客户端", 0),
        Preset("FongMi/TV", "影视聚合播放器", 0),
        Preset("organicmaps/organicmaps", "离线地图导航", 0),
        Preset("osmandapp/OsmAnd", "离线地图与导航", 0),
        Preset("signalapp/Signal-Android", "端到端加密聊天", 0),
        Preset("thunderbird/thunderbird-android", "Thunderbird 邮件客户端", 0),
        Preset("nextcloud/android", "Nextcloud 网盘客户端", 0),
        Preset("owncloud/android", "ownCloud 网盘客户端", 0),
        Preset("videolan/vlc-android", "VLC 播放器 Android 版", 0),
        Preset("mpv-android/mpv-android", "mpv 播放器 Android 版", 0),
        Preset("ankidroid/Anki-Android", "Anki 记忆卡片", 0),
        Preset("syncthing/syncthing-android", "Syncthing 文件同步", 0),
        Preset("bitwarden/android", "Bitwarden 密码管理器", 0),
        Preset("k9mail/k-9", "开源邮件客户端", 0),
        Preset("duckduckgo/Android", "DuckDuckGo 浏览器", 0),
        Preset("wikimedia/apps-android-wikipedia", "维基百科客户端", 0),
        Preset("wordpress-mobile/WordPress-Android", "WordPress 客户端", 0),
        Preset("yairm210/Unciv", "开源文明类策略游戏", 0),
        Preset("lichess-org/mobile", "Lichess 国际象棋", 0),
        Preset("florisboard/florisboard", "开源输入法", 0),
        Preset("NeoApplications/Neo-Store", "F-Droid 兼容应用商店", 0),
        Preset("FossifyOrg/Gallery", "开源相册", 0),
        Preset("FossifyOrg/Calendar", "开源日历", 0),
        Preset("FossifyOrg/File-Manager", "开源文件管理器", 0),
        Preset("Kunzisoft/KeePassDX", "KeePass 密码库客户端", 0),
        Preset("mattermost/mattermost-mobile", "Mattermost 客户端", 0),
        Preset("element-hq/element-android", "Matrix 聊天客户端", 0),
        Preset("termux/termux-api", "Termux 扩展 API", 0),
        Preset("termux/termux-widget", "Termux 桌面小部件", 0),
        Preset("termux/termux-x11", "Termux X11 显示支持", 0),
    )

    /** 推荐池的稳定顺序：打乱一次后按页取，换一批时重新打乱。 */
    @Volatile
    private var poolOrder: List<Preset> = POOL.shuffled()

    /** 星榜：已知星标数的仓库按星标降序，数据来自推荐池自带的快照。 */
    val starRanking: List<Repo>
        get() = POOL.filter { it.stars > 0 }
            .sortedByDescending { it.stars }
            .map { it.toRepo() }

    /**
     * 星榜分页：与 ghstore 一致，走 GitHub 搜索 `topic:android-app stars:>200`
     * 按星标降序，每页 20 条；滚动到底部时取下一页，取完返回空列表。
     */
    suspend fun rankPage(page: Int, perPage: Int = 20): List<Repo> = withContext(Dispatchers.IO) {
        val query = URLEncoder.encode("topic:android-app stars:>200", "UTF-8")
        val path = "/search/repositories?q=$query&sort=stars&order=desc&per_page=$perPage&page=$page"
        parseItems(api(path))
    }

    /**
     * 推荐分页：滚动到底部时取下一页；一轮取完后重新打乱，从头再来，
     * 所以可以一直往下滑，不需要手动「换一批」。
     */
    fun recommendedPage(page: Int, pageSize: Int = 8): List<Repo> {
        if (pageSize <= 0 || poolOrder.isEmpty()) return emptyList()
        val pages = (poolOrder.size + pageSize - 1) / pageSize
        val target = Math.floorMod(page, pages)
        if (target == 0 && page > 0) poolOrder = POOL.shuffled()
        return poolOrder.drop(target * pageSize).take(pageSize).map { it.toRepo() }
    }

    private fun Preset.toRepo() = Repo(
        full = full,
        desc = desc,
        stars = stars,
    )

    private val LINK = Regex(
        "(?i)(?:https?://)?(?:www\\.)?github\\.com/([A-Za-z0-9][A-Za-z0-9-]{0,38})/([A-Za-z0-9._-]{1,100})",
    )
    private val SSH_LINK = Regex(
        "(?i)git@github\\.com:([A-Za-z0-9][A-Za-z0-9-]{0,38})/([A-Za-z0-9._-]{1,100})",
    )
    private val EXACT = Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,38}/[A-Za-z0-9._-]{1,100}")
    private val RESERVED = setOf(
        "search", "explore", "settings", "marketplace", "topics", "login", "join", "signup",
        "notifications", "new", "orgs", "apps", "features", "pricing", "about", "collections",
        "trending", "sponsors", "site", "security", "customer-stories", "enterprise", "team",
        "pulls", "issues", "codespaces",
    )

    /**
     * 把 GitHub 链接 / git@ / 裸 owner/repo 归一成 `owner/repo`；普通关键词返回 null。
     * 逻辑跟 ghstore 的 GithubLink.java 一致（含 github 保留路径排除）。
     */
    fun parseLink(input: String): String? {
        val raw = input.trim()
        if (raw.isEmpty()) return null
        fun normalize(owner: String, repo: String): String? {
            val r = repo.removeSuffix(".git")
            if (r.isEmpty() || RESERVED.contains(owner.lowercase(Locale.US))) return null
            return "$owner/$r"
        }
        LINK.find(raw)?.let { return normalize(it.groupValues[1], it.groupValues[2]) }
        SSH_LINK.find(raw)?.let { return normalize(it.groupValues[1], it.groupValues[2]) }
        if (EXACT.matches(raw)) {
            val owner = raw.substringBefore('/')
            return normalize(owner, raw.substringAfter('/'))
        }
        return null
    }

    /**
     * 搜索仓库。查询串与 ghstore 一致：in:name,description / archived:false / fork:true，
     * 再加星标、语言、更新时间和排序。
     */
    suspend fun search(
        keyword: String,
        page: Int = 1,
        sort: String = "",
        order: String = "desc",
        language: String = "",
        minStars: Int = 0,
        days: Int = 0,
    ): List<Repo> = withContext(Dispatchers.IO) {
        val key = keyword.trim()
        if (key.isEmpty()) return@withContext emptyList()
        val q = buildString {
            append(key)
            append(" in:name,description archived:false fork:true")
            if (minStars > 0) append(" stars:>=").append(minStars)
            if (language.isNotBlank()) append(" language:").append(language.trim().replace(" ", ""))
            if (days > 0) {
                val cutoff = System.currentTimeMillis() - days * 86_400_000L
                val stamp = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                    timeZone = java.util.TimeZone.getTimeZone("UTC")
                }.format(java.util.Date(cutoff))
                append(" pushed:>=").append(stamp)
            }
        }
        var path = "/search/repositories?q=" + URLEncoder.encode(q, "UTF-8") +
            "&per_page=$SEARCH_PER_PAGE&page=$page"
        if (sort.isNotBlank()) path += "&sort=$sort&order=${if (order == "asc") "asc" else "desc"}"
        parseItems(api(path))
    }

    /** 项目详情：仓库信息与 README 并发拉取，任一失败仍能显示其它部分。 */
    suspend fun detail(full: String): Detail = withContext(Dispatchers.IO) {
        coroutineScope {
            val repoBody = async { runCatching { api("/repos/$full") }.getOrNull() }
            val readmeBody = async { runCatching { api("/repos/$full/readme") }.getOrNull() }
            val body = repoBody.await()
            if (body == null) {
                return@coroutineScope Detail(full = full, error = "仓库不存在、被屏蔽，或网络不可用")
            }
            val json = runCatching { JSONObject(body) }.getOrNull()
                ?: return@coroutineScope Detail(full = full, error = "仓库信息解析失败")
            if (json.optBoolean("disabled", false) || json.optBoolean("blocked", false)) {
                return@coroutineScope Detail(full = full, error = "该项目已被 GitHub 屏蔽")
            }
            val owner = json.optJSONObject("owner")
            val topics = mutableListOf<String>()
            json.optJSONArray("topics")?.let { arr ->
                for (i in 0 until minOf(arr.length(), 6)) {
                    val t = arr.optString(i)
                    if (t.isNotBlank()) topics += t
                }
            }
            val lic = json.optJSONObject("license")
            val license = lic?.optString("spdx_id").orEmpty()
                .ifBlank { lic?.optString("name").orEmpty() }
                .let { if (it == "NOASSERTION") "其它" else it }
            val readme = readmeBody.await()?.let { decodeReadme(it) }.orEmpty()
            Detail(
                full = full,
                author = owner?.optString("login").orEmpty().ifBlank { full.substringBefore('/') },
                avatar = smallAvatar(owner?.optString("avatar_url").orEmpty()),
                desc = nullable(json.optString("description")),
                homepage = nullable(json.optString("homepage")),
                language = nullable(json.optString("language")),
                license = license,
                updated = json.optString("pushed_at").take(10),
                stars = json.optLong("stargazers_count"),
                forks = json.optLong("forks_count"),
                issues = json.optLong("open_issues_count"),
                topics = topics,
                readme = readme,
                branch = json.optString("default_branch"),
            )
        }
    }

    /**
     * Release 分页：详情页滚动到底部时取下一页，取完返回空列表。
     * 没有 release 的仓库补一个源码包，保证第一页也一定可下载。
     */
    suspend fun releases(full: String, page: Int, perPage: Int = 10): List<GitHub.Release> =
        withContext(Dispatchers.IO) {
            val body = api("/repos/$full/releases?per_page=$perPage&page=$page")
            val arr = runCatching { JSONArray(body) }.getOrNull() ?: return@withContext emptyList()
            val repoName = full.substringAfter('/')
            if (page == 1 && arr.length() == 0) {
                return@withContext listOf(
                    GitHub.Release(
                        tag = "源码",
                        name = "源码",
                        publishedAt = null,
                        prerelease = false,
                        assets = listOf(
                            GitHub.Asset(
                                name = "$repoName-source.zip",
                                sizeBytes = 0L,
                                url = "https://github.com/$full/archive/HEAD.zip",
                                source = true,
                            ),
                        ),
                    ),
                )
            }
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val tag = o.optString("tag_name").ifBlank { o.optString("name") }
                val assets = mutableListOf<GitHub.Asset>()
                o.optJSONArray("assets")?.let { list ->
                    for (j in 0 until list.length()) {
                        val a = list.optJSONObject(j) ?: continue
                        val url = a.optString("browser_download_url")
                        if (url.isBlank()) continue
                        assets += GitHub.Asset(
                            name = a.optString("name").ifBlank { fileNameFromUrl(url) },
                            sizeBytes = a.optLong("size"),
                            url = url,
                        )
                    }
                }
                if (tag.isNotBlank() && assets.isEmpty()) {
                    assets += GitHub.Asset(
                        name = "$repoName-$tag.zip",
                        sizeBytes = 0L,
                        url = "https://github.com/$full/archive/refs/tags/$tag.zip",
                        source = true,
                    )
                }
                GitHub.Release(
                    tag = tag,
                    name = o.optString("name"),
                    publishedAt = o.optString("published_at").ifBlank { null },
                    prerelease = o.optBoolean("prerelease"),
                    assets = assets,
                )
            }
        }

    private fun decodeReadme(body: String): String = try {
        val content = JSONObject(body).optString("content")
        val bytes = Base64.decode(content.replace("\n", "").replace("\r", ""), Base64.DEFAULT)
        String(bytes, Charsets.UTF_8)
    } catch (_: Exception) {
        ""
    }

    private fun parseItems(body: String): List<Repo> {
        // 搜索 / 星榜接口返回 {"total_count":…,"items":[…]}，其余是 [...]; 两种都吃。
        val arr = runCatching {
            val trimmed = body.trimStart()
            if (trimmed.startsWith("{")) {
                JSONObject(body).optJSONArray("items")
            } else {
                JSONArray(body)
            }
        }.getOrNull() ?: return emptyList()
        val out = mutableListOf<Repo>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val full = o.optString("full_name")
            if (full.isBlank()) continue
            val topics = mutableListOf<String>()
            o.optJSONArray("topics")?.let { t ->
                for (j in 0 until minOf(t.length(), 4)) {
                    val name = t.optString(j)
                    if (name.isNotBlank()) topics += name
                }
            }
            out += Repo(
                full = full,
                desc = nullable(o.optString("description")),
                avatar = smallAvatar(o.optJSONObject("owner")?.optString("avatar_url").orEmpty()),
                stars = o.optLong("stargazers_count"),
                forks = o.optLong("forks_count"),
                language = nullable(o.optString("language")),
                pushedAt = o.optString("pushed_at").take(10),
                topics = topics,
            )
        }
        return out
    }

    private fun nullable(value: String): String =
        if (value.isBlank() || value == "null") "" else value

    /** avatar 走 76px 小图，省流量。 */
    private fun smallAvatar(url: String): String {
        if (url.isBlank()) return ""
        val separator = if (url.contains("?")) "&" else "?"
        return "$url${separator}s=76"
    }

    /** 与 GitHub 工具同一套镜像回退与错误文案。 */
    private fun api(path: String): String {
        var last: IOException? = null
        for (candidate in listOf("${GitHub.MIRROR}/$API$path", "$API$path")) {
            try {
                return Net.getText(candidate, headers = HEADERS, readTimeoutMs = 20_000)
            } catch (error: IOException) {
                last = error
            }
        }
        val message = last?.message.orEmpty()
        val reason = when {
            message.contains("404") -> "仓库不存在"
            message.contains("403") || message.contains("429") ->
                "GitHub API 配额用尽（匿名 60 次/小时），稍后再试"
            message.contains("451") -> "该项目已被 GitHub 屏蔽或删除"
            message.contains("rate limit", ignoreCase = true) -> "GitHub API 配额用尽，稍后再试"
            else -> message.ifBlank { "GitHub 请求失败" }
        }
        throw IOException(reason)
    }
}
