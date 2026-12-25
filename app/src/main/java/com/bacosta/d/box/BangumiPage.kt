package com.bacosta.d.box

import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import android.content.Context
import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxHttp
import com.bacosta.d.box.music.MusicCover
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AnimeEpisode(
    val seasonId: Long,
    val title: String,
    val pubIndex: String,
    val pubTime: String,
    val cover: String,
    val pubTs: Long,
    val delay: String,
    val kind: String,
)

data class AnimeDay(
    val date: String,
    val dateTs: Long,
    val dayOfWeek: Int,
    val episodes: List<AnimeEpisode>,
)

private object AnimeApi {
    private const val UA =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36"

    private fun fetchTimeline(type: Int): List<AnimeDay> {
        val req = Request.Builder()
            .url("https://api.bilibili.com/pgc/web/timeline?types=$type&before=0&after=6")
            .header("User-Agent", UA)
            .header("Referer", "https://www.bilibili.com/")
            .build()
        BoxHttp.client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            val text = resp.body?.string() ?: error("空响应")
            val root = JSONObject(text)
            if (root.optInt("code") != 0) error(root.optString("message", "接口返回错误"))
            val arr = root.optJSONArray("result") ?: JSONArray()
            val label = if (type == 1) "番剧" else "国创"
            return buildList {
                for (i in 0 until arr.length()) {
                    val day = arr.optJSONObject(i) ?: continue
                    val eps = day.optJSONArray("episodes") ?: continue
                    val list = buildList {
                        for (j in 0 until eps.length()) {
                            val e = eps.optJSONObject(j) ?: continue
                            val title = e.optString("title")
                            val seasonId = e.optLong("season_id")
                            if (title.isBlank() || seasonId == 0L) continue
                            add(
                                AnimeEpisode(
                                    seasonId = seasonId,
                                    title = title,
                                    pubIndex = e.optString("pub_index"),
                                    pubTime = e.optString("pub_time"),
                                    cover = e.optString("cover"),
                                    pubTs = e.optLong("pub_ts"),
                                    delay = e.optString("delay_reason"),
                                    kind = label,
                                ),
                            )
                        }
                    }
                    if (list.isNotEmpty()) {
                        add(
                            AnimeDay(
                                date = day.optString("date"),
                                dateTs = day.optLong("date_ts"),
                                dayOfWeek = day.optInt("day_of_week"),
                                episodes = list,
                            ),
                        )
                    }
                }
            }
        }
    }

    suspend fun calendar(): List<AnimeDay> = withContext(Dispatchers.IO) {
        val merged = LinkedHashMap<String, AnimeDay>()
        val lists = coroutineScope {
            listOf(1, 4).map { type -> async { runCatching { fetchTimeline(type) }.getOrDefault(emptyList()) } }.awaitAll()
        }
        val all = lists.flatten()
        if (all.isEmpty()) error("读取番剧日历失败")
        for (day in all) {
            val old = merged[day.date]
            merged[day.date] = if (old == null) day else old.copy(episodes = (old.episodes + day.episodes).sortedBy { it.pubTs })
        }
        merged.values.sortedBy { it.dateTs }
    }
}

private class AnimeFollowStore(context: Context) {
    private val sp = context.applicationContext
        .getSharedPreferences("box_bangumi_follow", Context.MODE_PRIVATE)

    fun list(): List<AnimeEpisode> = runCatching {
        val arr = JSONArray(sp.getString("items", "[]"))
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    AnimeEpisode(
                        seasonId = o.optLong("seasonId"),
                        title = o.optString("title"),
                        pubIndex = o.optString("pubIndex"),
                        pubTime = o.optString("pubTime"),
                        cover = o.optString("cover"),
                        pubTs = o.optLong("pubTs"),
                        delay = o.optString("delay"),
                        kind = o.optString("kind"),
                    ),
                )
            }
        }
    }.getOrDefault(emptyList())

    fun save(items: List<AnimeEpisode>) {
        val arr = JSONArray()
        items.forEach {
            arr.put(
                JSONObject()
                    .put("seasonId", it.seasonId)
                    .put("title", it.title)
                    .put("pubIndex", it.pubIndex)
                    .put("pubTime", it.pubTime)
                    .put("cover", it.cover)
                    .put("pubTs", it.pubTs)
                    .put("delay", it.delay)
                    .put("kind", it.kind),
            )
        }
        sp.edit().putString("items", arr.toString()).apply()
    }
}

private fun weekdayLabel(day: Int): String = when (day) {
    1 -> "周一"
    2 -> "周二"
    3 -> "周三"
    4 -> "周四"
    5 -> "周五"
    6 -> "周六"
    7, 0 -> "周日"
    else -> "周$day"
}

@Composable
fun BangumiPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    val store = remember { AnimeFollowStore(context) }
    var mode by remember { mutableIntStateOf(0) }
    var days by remember { mutableStateOf(emptyList<AnimeDay>()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var stamp by remember { mutableIntStateOf(0) }
    var selectedDate by remember { mutableStateOf("") }
    var follows by remember { mutableStateOf(store.list()) }

    val today = remember { SimpleDateFormat("MM-dd", Locale.getDefault()).format(Date()) }
    LaunchedEffect(stamp) {
        loading = true
        error = null
        runCatching { AnimeApi.calendar() }
            .onSuccess {
                days = it
                if (selectedDate.isBlank() || it.none { d -> d.date == selectedDate }) {
                    selectedDate = it.firstOrNull { d -> d.date == today }?.date ?: it.firstOrNull()?.date.orEmpty()
                }
            }
            .onFailure { error = it.message ?: "网络请求失败" }
        loading = false
    }

    fun toggleFollow(ep: AnimeEpisode) {
        val exists = follows.any { it.seasonId == ep.seasonId }
        follows = if (exists) follows.filterNot { it.seasonId == ep.seasonId } else follows + ep
        store.save(follows)
        toast(context, if (exists) "已取消追番" else "已加入追番")
    }

    fun openSeason(seasonId: Long) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://www.bilibili.com/bangumi/play/ss$seasonId"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    PrismScaffold(
        title = "番剧日历",
        subtitle = "每日新番与国创更新 · 追番",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = { BoxRefreshButton(onClick = { stamp++ }) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            PrismSegmentedControl(
                options = listOf("新番日历", "我的追番 ${follows.size}"),
                selected = mode,
                onSelect = { mode = it },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    mode == 1 -> {
                        if (follows.isEmpty()) {
                            BoxEmptyState(
                                title = "还没有追番",
                                message = "在日历里点条目右侧的爱心即可追番",
                            )
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(bottom = 24.dp),
                            ) {
                                items(follows, key = { it.seasonId }) { item ->
                                    AnimeRow(
                                        ep = item,
                                        followed = true,
                                        onClick = { openSeason(item.seasonId) },
                                        onFollow = { toggleFollow(item) },
                                    )
                                }
                            }
                        }
                    }
                    loading && days.isEmpty() -> BoxLoadingHint("正在读取番剧日历…")
                    error != null && days.isEmpty() -> BoxEmptyState(
                        title = "读取失败",
                        message = error ?: "检查网络后再点右上角刷新",
                    )
                    days.isEmpty() -> BoxEmptyState(title = "暂无排期", message = "稍后再试")
                    else -> {
                        val selectedDay = days.firstOrNull { it.date == selectedDate } ?: days.first()
                        Column(Modifier.fillMaxSize()) {
                            LazyRow(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(days) { day ->
                                    val label = buildString {
                                        if (day.date == today) append("今天 · ")
                                        append(weekdayLabel(day.dayOfWeek))
                                        append(" ")
                                        append(day.date)
                                    }
                                    PrismChip(
                                        text = label,
                                        selected = day.date == selectedDay.date,
                                        onClick = { selectedDate = day.date },
                                    )
                                }
                            }
                            if (selectedDay.episodes.isEmpty()) {
                                BoxEmptyState(title = "今天没有更新", message = "换一天看看")
                            } else {
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                                ) {
                                    items(selectedDay.episodes) { ep ->
                                        AnimeRow(
                                            ep = ep,
                                            followed = follows.any { it.seasonId == ep.seasonId },
                                            onClick = { openSeason(ep.seasonId) },
                                            onFollow = { toggleFollow(ep) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnimeRow(
    ep: AnimeEpisode,
    followed: Boolean,
    onClick: () -> Unit,
    onFollow: () -> Unit,
) {
    val colors = LocalPrismColors.current
    val time = listOf(ep.pubIndex, ep.pubTime.take(5)).filter { it.isNotBlank() }.joinToString(" · ")
    val subtitle = buildString {
        append(ep.kind)
        if (time.isNotBlank()) append(" · ").append(time)
        if (ep.delay.isNotBlank()) append(" · ").append(ep.delay)
    }
    PrismListRow(
        title = ep.title,
        subtitle = subtitle.ifBlank { null },
        leading = {
            MusicCover(
                url = ep.cover.ifBlank { null },
                size = 44.dp,
                corner = 10.dp,
            )
        },
        trailing = {
            PrismBarButton(onClick = onFollow) {
                MochiLucideIcon(
                    name = "heart",
                    contentDescription = if (followed) "取消追番" else "追番",
                    tint = if (followed) colors.primary else colors.onSurfaceVariant,
                    size = 20.dp,
                    modifier = Modifier.size(20.dp),
                )
            }
        },
        showDivider = true,
        onClick = onClick,
    )
}
