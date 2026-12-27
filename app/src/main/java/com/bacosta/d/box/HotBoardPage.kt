package com.bacosta.d.box

import android.content.Intent
import android.net.Uri
import ui.feice.mochi.basic.Text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxHttp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 摸鱼热榜：微博 / 知乎 / B 站 / 抖音 / 百度 / GitHub 热门聚合。
 * 全部走公开接口，按需拉取；单源失败不影响其它源。
 */
private data class HotEntry(
    val title: String,
    val extra: String,
    val url: String,
    val hot: String = "",
)

private data class HotSource(
    val key: String,
    val label: String,
    val loader: suspend () -> List<HotEntry>,
)

private object HotApi {
    private const val MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"

    private fun getText(url: String, headers: Map<String, String> = emptyMap()): String {
        val builder = Request.Builder().url(url).header("User-Agent", MOBILE_UA)
        headers.forEach { (k, v) -> builder.header(k, v) }
        BoxHttp.client.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            return resp.body?.string() ?: error("空响应")
        }
    }

    private fun encode(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun formatHot(n: Long): String = when {
        n >= 100_000_000 -> String.format(Locale.US, "%.1f亿", n / 100_000_000.0)
        n >= 10_000 -> String.format(Locale.US, "%.1f万", n / 10_000.0)
        else -> n.toString()
    }

    suspend fun weibo(): List<HotEntry> = withContext(Dispatchers.IO) {
        val text = getText(
            "https://weibo.com/ajax/side/hotSearch",
            mapOf("Referer" to "https://weibo.com/", "Accept" to "application/json"),
        )
        val data = JSONObject(text).optJSONObject("data") ?: return@withContext emptyList()
        val arr = data.optJSONArray("realtime") ?: return@withContext emptyList()
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val word = o.optString("word_scheme").ifBlank { o.optString("word") }
                if (word.isBlank()) continue
                val tag = o.optString("flag_desc").ifBlank { o.optString("label_name") }
                val num = o.optLong("num")
                add(
                    HotEntry(
                        title = word,
                        extra = tag,
                        hot = if (num > 0) formatHot(num) else "",
                        url = "https://s.weibo.com/weibo?q=" + encode("#$word#"),
                    ),
                )
            }
        }
    }

    suspend fun zhihu(): List<HotEntry> = withContext(Dispatchers.IO) {
        val text = getText("https://api.zhihu.com/topstory/hot-lists/total?limit=50")
        val arr = JSONObject(text).optJSONArray("data") ?: return@withContext emptyList()
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val target = o.optJSONObject("target") ?: continue
                val id = target.optString("id")
                val type = target.optString("type")
                val title = target.optString("title")
                if (title.isBlank()) continue
                val url = when (type) {
                    "question" -> "https://www.zhihu.com/question/$id"
                    "article" -> "https://zhuanlan.zhihu.com/p/$id"
                    else -> target.optString("url")
                }
                add(
                    HotEntry(
                        title = title,
                        extra = target.optString("excerpt").take(60),
                        hot = o.optString("detail_text"),
                        url = url,
                    ),
                )
            }
        }
    }

    suspend fun bilibili(): List<HotEntry> = withContext(Dispatchers.IO) {
        val text = getText("https://api.bilibili.com/x/web-interface/popular?ps=50&pn=1")
        val list = JSONObject(text).optJSONObject("data")?.optJSONArray("list")
            ?: return@withContext emptyList()
        buildList {
            for (i in 0 until list.length()) {
                val o = list.optJSONObject(i) ?: continue
                val bvid = o.optString("bvid")
                val owner = o.optJSONObject("owner")?.optString("name").orEmpty()
                val view = o.optJSONObject("stat")?.optLong("view") ?: 0L
                add(
                    HotEntry(
                        title = o.optString("title"),
                        extra = if (owner.isBlank()) "" else "UP $owner",
                        hot = formatHot(view) + "播放",
                        url = if (bvid.isBlank()) o.optString("short_link_v2")
                        else "https://www.bilibili.com/video/$bvid",
                    ),
                )
            }
        }
    }

    suspend fun douyin(): List<HotEntry> = withContext(Dispatchers.IO) {
        val text = getText("https://www.iesdouyin.com/web/api/v2/hotsearch/billboard/word/")
        val arr = JSONObject(text).optJSONArray("word_list") ?: return@withContext emptyList()
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val word = o.optString("word")
                if (word.isBlank()) continue
                add(
                    HotEntry(
                        title = word,
                        extra = "",
                        hot = formatHot(o.optLong("hot_value")),
                        url = "https://www.douyin.com/search/" + encode(word),
                    ),
                )
            }
        }
    }

    suspend fun baidu(): List<HotEntry> = withContext(Dispatchers.IO) {
        val text = getText("https://top.baidu.com/api/board?platform=wise&tab=realtime")
        val cards = JSONObject(text).optJSONObject("data")?.optJSONArray("cards")
            ?: return@withContext emptyList()
        buildList {
            for (c in 0 until cards.length()) {
                val card = cards.optJSONObject(c) ?: continue
                val groups = card.optJSONArray("content") ?: continue
                for (g in 0 until groups.length()) {
                    val items = groups.optJSONObject(g)?.optJSONArray("content") ?: continue
                    for (i in 0 until items.length()) {
                        val o = items.optJSONObject(i) ?: continue
                        val word = o.optString("word")
                        if (word.isBlank()) continue
                        add(
                            HotEntry(
                                title = word,
                                extra = if (o.optBoolean("isTop")) "置顶" else "",
                                hot = o.optString("hotTag").takeIf { it != "0" }.orEmpty(),
                                url = o.optString("url").ifBlank {
                                    "https://www.baidu.com/s?wd=" + encode(word)
                                },
                            ),
                        )
                    }
                }
            }
        }
    }

    suspend fun github(): List<HotEntry> = withContext(Dispatchers.IO) {
        val trending = runCatching {
            val doc = Jsoup.connect("https://github.com/trending?since=daily")
                .userAgent(MOBILE_UA)
                .timeout(4_000)
                .get()
            doc.select("article.Box-row").mapNotNull { article ->
                val link = article.selectFirst("h2 a") ?: return@mapNotNull null
                val href = link.attr("href").trim('/')
                val desc = article.selectFirst("p")?.text().orEmpty()
                val stars = article.selectFirst("a[href$='/stargazers']")?.text().orEmpty()
                HotEntry(
                    title = href,
                    extra = desc,
                    hot = if (stars.isBlank()) "" else "$stars stars",
                    url = "https://github.com/$href",
                )
            }
        }.getOrNull().orEmpty()
        if (trending.isNotEmpty()) return@withContext trending
        githubMirror()
    }

    /** GitHub 网页直连失败时，走 cdn.gh-proxy.org 镜像请求搜索接口，按近期新建仓库的星标数排行。 */
    private fun githubMirror(): List<HotEntry> {
        val cutoff = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }.format(Date(System.currentTimeMillis() - 7 * 86_400_000L))
        val query = encode("created:>$cutoff stars:>10")
        val text = getText(
            "${GitHub.MIRROR}/https://api.github.com/search/repositories?q=$query" +
                "&sort=stars&order=desc&per_page=25",
            mapOf("Accept" to "application/vnd.github+json"),
        )
        val arr = JSONObject(text).optJSONArray("items") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val full = o.optString("full_name")
                if (full.isBlank()) continue
                val stars = o.optLong("stargazers_count")
                val desc = o.optString("description").takeUnless { it == "null" }.orEmpty()
                add(
                    HotEntry(
                        title = full,
                        extra = desc,
                        hot = if (stars > 0) "${formatHot(stars)} stars" else "",
                        url = "https://github.com/$full",
                    ),
                )
            }
        }
    }
}

private val hotSources = listOf(
    HotSource("weibo", "微博", { HotApi.weibo() }),
    HotSource("zhihu", "知乎", { HotApi.zhihu() }),
    HotSource("bili", "B站", { HotApi.bilibili() }),
    HotSource("douyin", "抖音", { HotApi.douyin() }),
    HotSource("baidu", "百度", { HotApi.baidu() }),
    HotSource("github", "GitHub", { HotApi.github() }),
)

@Composable
fun HotBoardPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(initialPage = 0) { hotSources.size }

    // 每个榜单各自缓存：滑回看过的榜单不重新请求，刷新时统一作废。
    val boards = remember { List(hotSources.size) { BoardState() } }
    var stamp by remember { mutableIntStateOf(0) }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.distinctUntilChanged().collect { page ->
            boards[page].ensureLoad(page, stamp)
        }
    }

    PrismScaffold(
        title = "摸鱼热榜",
        subtitle = "微博 / 知乎 / B站 / 抖音 / 百度 / GitHub",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxRefreshButton(onClick = {
                stamp++
                boards.forEach { it.reset() }
                scope.launch { boards[pagerState.settledPage].ensureLoad(pagerState.settledPage, stamp) }
            })
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(hotSources) { s ->
                    PrismChip(
                        text = s.label,
                        selected = s.key == hotSources[pagerState.currentPage].key,
                        onClick = {
                            val idx = hotSources.indexOf(s)
                            if (idx >= 0) scope.launch { pagerState.animateScrollToPage(idx) }
                        },
                    )
                }
            }
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                beyondViewportPageCount = 1,
            ) { page ->
                val source = hotSources[page]
                val state = boards[page]
                LaunchedEffect(page) { state.ensureLoad(page, stamp) }
                Box(Modifier.fillMaxSize()) {
                    when {
                        state.loading && state.items.isEmpty() -> BoxLoadingHint("正在刷新 ${source.label} …")
                        state.error != null && state.items.isEmpty() -> BoxEmptyState(
                            title = "${source.label} 读取失败",
                            message = state.error ?: "检查网络后再试",
                        )
                        state.items.isEmpty() -> BoxEmptyState(title = "没有内容", message = "点右上角刷新")
                        else -> LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                        ) {
                            itemsIndexed(state.items) { index, entry ->
                                PrismListRow(
                                    title = entry.title,
                                    subtitle = listOfNotNull(
                                        entry.hot.takeIf { it.isNotBlank() },
                                        entry.extra.takeIf { it.isNotBlank() },
                                    ).joinToString(" · "),
                                    leading = {
                                        Text(
                                            text = "${index + 1}",
                                            style = PrismType.Headline,
                                            color = if (index < 3) colors.primary else colors.onSurfaceVariant,
                                        )
                                    },
                                    showDivider = index < state.items.lastIndex,
                                    onClick = {
                                        if (entry.url.isNotBlank()) {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(Intent.ACTION_VIEW, Uri.parse(entry.url))
                                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                                )
                                            }
                                        }
                                    },
                                )
                            }
                            item {
                                Text(
                                    text = if (state.updatedAt.isBlank()) "共 ${state.items.size} 条"
                                    else "共 ${state.items.size} 条 · ${state.updatedAt} 更新",
                                    style = PrismType.Footnote,
                                    color = colors.onSurfaceVariant,
                                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private class BoardState {
    var items by mutableStateOf(emptyList<HotEntry>())
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var updatedAt by mutableStateOf("")
    var loadKey by mutableStateOf(-1)

    fun reset() {
        loadKey = -1
        items = emptyList()
        loading = false
        error = null
        updatedAt = ""
    }

    /** 仅当该榜单尚未按当前刷新代加载时才真正发请求。 */
    suspend fun ensureLoad(page: Int, stamp: Int) {
        if (loadKey == stamp && (loading || items.isNotEmpty() || error != null)) return
        loadKey = stamp
        loading = true
        error = null
        val source = hotSources[page]
        runCatching { source.loader() }
            .onSuccess {
                items = it
                updatedAt = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
                if (it.isEmpty()) error = "这个榜单暂时没有内容"
            }
            .onFailure { error = it.message ?: "网络请求失败" }
        loading = false
    }
}
