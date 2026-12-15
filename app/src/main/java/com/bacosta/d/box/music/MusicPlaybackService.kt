package com.bacosta.d.box.music

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.bacosta.d.box.AppPlayer
import com.bacosta.d.box.core.BoxAgents
import java.io.IOException

/**
 * 音乐工具的后台播放服务。
 *
 * 只负责把 ExoPlayer 跑起来并暴露成 MediaSession：
 * 界面通过 [MusicPlayer] 里的 MediaController 驱动它，
 * 退到后台时由系统媒体通知（上一首 / 播放暂停 / 下一首）接管。
 *
 * ★ **整队交给播放器**（`setMediaItems`），不是一次只放一首。
 * 通知栏的「下一首」按钮是按 `hasNextMediaItem()` 决定显示与否的
 * （实测单曲时系统只给上一首 + 播放暂停），所以队列必须真的在播放器里。
 *
 * ★ 直链用 [LazyUriDataSource] 懒解析：队列里每首只带 mediaId，
 * 播到哪首才把它的直链填进 DataSpec。直链带签名会过期，
 * 提前给整队解析既浪费也会在没播到时就失效。
 *
 * ★ **音频走 [MusicCache] 的磁盘缓存**：播过的歌重播时直接读本地，
 * 秒开且不耗流量；缓存不可用时自动退回纯网络播放。
 *
 * ★ HTTP 数据源必须开 `allowCrossProtocolRedirects`：网易云的
 * `song/media/outer/url` 是 **https → http** 的 302（实测），
 * ExoPlayer 默认拒绝跨协议跳转，直接报 `PlaybackException` 播放失败。
 */
class MusicPlaybackService : MediaSessionService() {

    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        MusicCache.init(this)
        // 多数音乐 CDN 不接受空 UA；给一个桌面 Chrome 的标识
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(BoxAgents.CHROME_DESKTOP)
            .setAllowCrossProtocolRedirects(true)

        // 缓存层：上游是网络，中间是磁盘缓存，最外层再包懒解析（按 mediaId 填直链）。
        // FLAG_IGNORE_CACHE_ON_ERROR：缓存损坏时不要中断播放，回退到上游重取。
        // 音频流磁盘缓存：播过的歌重播时直接读本地
        val cache = MusicCache.audio
        val cachedFactory: DataSource.Factory = if (cache != null) {
            CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(httpFactory)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        } else {
            httpFactory
        }

        // 直播电台不能走磁盘缓存：缓存只有前面一小段，播完后按 Range 回源，
        // 电台服务器多不支持，于是十几秒后报 ERROR_CODE_IO_UNSPECIFIED。
        // 按当前占用者选路：音乐/播客走缓存，电台（含 HLS 分片）直连网络。
        val routedFactory: DataSource.Factory = LiveAwareDataSource.Factory(cachedFactory, httpFactory)

        // 先包一层懒解析，再交给媒体源工厂
        val mediaSourceFactory = DefaultMediaSourceFactory(LazyUriDataSource.Factory(routedFactory))

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                // 通知栏的播放控制要真的接管音量焦点
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()

        // 通知栏点回 box 的音乐播放器页。
        //
        // 用显式 Intent + 自定义动作，而不是 getLaunchIntentForPackage：
        // 后者只会打开 App 的启动页，用户得自己再找到音乐工具。
        // MainActivity 是 singleTask，已在前台时走 onNewIntent，同样能认出这个动作。
        val openPlayer = Intent("com.bacosta.d.box.action.OPEN_MUSIC")
            .setClassName(this, "com.bacosta.d.box.MainActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            openPlayer,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        session = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivity)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // 用户划掉 App 时音乐继续播；真正要停的是用户点通知栏的关闭或暂停。
        // 这里什么都不做，交给 MediaSessionService 的默认行为。
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}

/**
 * 音乐 / 播客走磁盘缓存，直播电台直连网络。
 *
 * CacheDataSource 按 URL 把流缓存成本地片段；直播流没有固定长度，
 * 缓存片段播完后再按 Range 回源，电台服务器通常不支持，表现为
 * 播十几秒就报 IO 错。这里在每次 open 时按 AppPlayer 的归属选路，
 * 电台的 HLS 分片也会一并走直连。
 */
private class LiveAwareDataSource(
    private val cached: DataSource,
    private val direct: DataSource,
) : DataSource {

    private var delegate: DataSource = cached

    override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {
        cached.addTransferListener(transferListener)
        direct.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        delegate = if (AppPlayer.kind.value == AppPlayer.Kind.RADIO) direct else cached
        return delegate.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        delegate.read(buffer, offset, length)

    override fun getUri(): Uri? = delegate.uri

    override fun getResponseHeaders(): Map<String, List<String>> = delegate.responseHeaders

    override fun close() = delegate.close()

    class Factory(
        private val cached: DataSource.Factory,
        private val direct: DataSource.Factory,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            LiveAwareDataSource(cached.createDataSource(), direct.createDataSource())
    }
}

/**
 * 把「只有 mediaId、还没解析直链」的 MediaItem 补上地址。
 *
 * 队列里的曲目在 [MusicPlayer] 里已经预先解析好直链，这里按 mediaId 查缓存；
 * 查不到就原样交给底层（多半是详情接口没解析出来，播放器会报错并跳下一首）。
 */
private class LazyUriDataSource(
    private val delegate: DataSource,
) : DataSource {

    override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {
        delegate.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val resolved = MusicPlayer.resolveUri(dataSpec.uri)
        var spec = if (resolved != null) dataSpec.withUri(resolved) else dataSpec
        // 缓存键用稳定的歌曲 uid：直链换签名（重新解析 / 升级）后仍能命中旧缓存，
        // 不然每次重新解析都按新 URL 存一份，播过的歌也要重新下载。
        MusicPlayer.cacheKeyFor(dataSpec.uri)?.let { key ->
            spec = spec.buildUpon().setKey(key).build()
        }
        return delegate.open(spec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        delegate.read(buffer, offset, length)

    override fun getUri(): Uri? = delegate.uri

    override fun getResponseHeaders(): Map<String, List<String>> = delegate.responseHeaders

    override fun close() = delegate.close()

    class Factory(private val delegateFactory: DataSource.Factory) : DataSource.Factory {
        override fun createDataSource(): DataSource = LazyUriDataSource(delegateFactory.createDataSource())
    }
}
