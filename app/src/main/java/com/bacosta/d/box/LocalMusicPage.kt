package com.bacosta.d.box

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxFormat
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 本地音乐库：扫描 MediaStore 里的音频文件，点一首直接用共享播放器播放。
 *
 * 与在线「音乐」工具互补：那边搜的是网易云 / QQ 等在线源，这里只管本机音频。
 * 播放复用 [com.bacosta.d.box.music.MusicPlayer]（同一个 MediaSessionService），
 * 所以通知栏控制、后台播放、暂停续播都能用。
 */
private data class LocalTrack(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val uri: Uri,
)

@Composable
fun LocalMusicPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current

    var tracks by remember { mutableStateOf<List<LocalTrack>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var keyword by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        loading = true
        val result = withContext(Dispatchers.IO) { runCatching { scanLocalMusic(context) } }
        loading = false
        result.onSuccess { tracks = it }.onFailure { error = it.message ?: it.toString() }
    }

    val query = keyword.trim()
    val shown = remember(tracks, query) {
        if (query.isEmpty()) tracks
        else tracks.filter {
            it.title.contains(query, true) || it.artist.contains(query, true) ||
                it.album.contains(query, true)
        }
    }

    PrismScaffold(
        title = "本地音乐",
        subtitle = if (loading) "扫描中…" else "共 ${tracks.size} 首",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = 40.dp,
            ),
        ) {
            item {
                PrismSearchField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    placeholder = "搜索歌名 / 歌手 / 专辑",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
            val err = error
            if (err != null) {
                item { BoxEmptyState(title = "扫描失败", message = err) }
            }
            if (loading) {
                item { BoxLoadingHint("扫描本机音频文件…") }
            } else if (tracks.isEmpty() && err == null) {
                item { BoxEmptyState(title = "没有本地音乐", message = "本机还没有扫描到音频文件") }
            }
            if (!loading && shown.isNotEmpty()) {
                item { PrismSectionHeader("本机音频", caption = "${shown.size} 首，点击播放") }
                item {
                    PrismListGroup {
                        shown.forEachIndexed { index, track ->
                            PrismListRow(
                                title = track.title.ifBlank { "未命名" },
                                subtitle = listOf(track.artist, track.album)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" · ")
                                    .ifBlank { BoxFormat.duration(track.durationMs / 1000) },
                                showDivider = index != shown.lastIndex,
                                onClick = { playLocal(context, shown, index) },
                            )
                        }
                    }
                }
            }
            item {
                PrismListFooter(
                    "本地音乐通过 MediaStore 扫描，需要系统已索引音频文件；" +
                        "播放复用共享播放器，切到后台会继续播放并在通知栏显示控制。",
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

private fun scanLocalMusic(context: Context): List<LocalTrack> {
    val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    val projection = arrayOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.ALBUM,
        MediaStore.Audio.Media.DURATION,
    )
    val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
    val out = ArrayList<LocalTrack>()
    context.contentResolver.query(collection, projection, selection, null, "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC")
        ?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val durIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idIdx)
                out.add(
                    LocalTrack(
                        id = id,
                        title = cursor.getString(titleIdx) ?: "",
                        artist = cursor.getString(artistIdx) ?: "",
                        album = cursor.getString(albumIdx) ?: "",
                        durationMs = cursor.getLong(durIdx),
                        uri = ContentUris.withAppendedId(collection, id),
                    ),
                )
            }
        }
    return out
}

private fun playLocal(context: Context, tracks: List<LocalTrack>, start: Int) {
    // 延迟到本地音乐里再碰播放器，避免工具箱页面加载时就初始化 MediaSession。
    com.bacosta.d.box.music.MusicPlayer.init(context)
    val selected = tracks[start]
    // 用 uri 作为 songId，source 选 NETEASE 只是占位（播放走本地 uri，不经过在线解析）。
    val musicTrack = com.bacosta.d.box.music.MusicTrack(
        uid = "local:${selected.id}",
        source = com.bacosta.d.box.music.MusicSource.NETEASE,
        songId = selected.uri.toString(),
        title = selected.title.ifBlank { "未命名" },
        artist = selected.artist.ifBlank { "本地音乐" },
        album = selected.album,
        durationSec = selected.durationMs / 1000,
    )
    com.bacosta.d.box.music.MusicPlayer.playOne(musicTrack)
    toast(context, "开始播放：${selected.title}")
}
