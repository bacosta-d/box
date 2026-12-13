package com.bacosta.d.box

import com.bacosta.d.box.music.MusicPlayer
import com.bacosta.d.box.podcast.PodcastPlayer
import com.bacosta.d.box.radio.RadioPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * box 应用层共享播放器门面。
 *
 * 音乐与播客底层共用同一个 MediaSessionService / ExoPlayer（[com.bacosta.d.box.music.MusicPlaybackService]），
 * 这里再往上抽一层「当前由谁占用播放器」的抽象：两个工具在发起播放时登记自己的归属，
 * 应用层 UI（面板页音乐卡片）只认这一层——不必分别耦合音乐和播客两套门面，
 * 就能统一显示「正在播什么」并把播放控制路由给真正占用播放器的那一方。
 *
 * 具体曲目解析 / 换源 / 续播仍由 MusicPlayer 与 PodcastPlayer 各自负责，本对象只做
 * 归属登记 + 控制转发，避免把两套已验证的解析逻辑揉在一起产生回归。
 */
object AppPlayer {

    /** 当前占用播放器的媒体类型。 */
    enum class Kind { NONE, MUSIC, PODCAST, RADIO }

    private val _kind = MutableStateFlow(Kind.NONE)
    val kind: StateFlow<Kind> = _kind.asStateFlow()

    /** 音乐发起播放时登记。 */
    fun activateMusic() {
        _kind.value = Kind.MUSIC
    }

    /** 播客发起播放时登记。 */
    fun activatePodcast() {
        _kind.value = Kind.PODCAST
    }

    /** 电台发起播放时登记。 */
    fun activateRadio() {
        _kind.value = Kind.RADIO
    }

    /** 播放被清空时归位。 */
    fun deactivate() {
        _kind.value = Kind.NONE
    }

    fun togglePlayPause() {
        when (_kind.value) {
            Kind.MUSIC -> MusicPlayer.togglePlayPause()
            Kind.PODCAST -> PodcastPlayer.togglePlayPause()
            Kind.RADIO -> RadioPlayer.togglePlayPause()
            Kind.NONE -> Unit
        }
    }

    fun next() {
        when (_kind.value) {
            Kind.MUSIC -> MusicPlayer.next()
            Kind.PODCAST -> PodcastPlayer.next()
            Kind.RADIO -> Unit // 直播电台没有「下一首」
            Kind.NONE -> Unit
        }
    }

    fun previous() {
        when (_kind.value) {
            Kind.MUSIC -> MusicPlayer.previous()
            Kind.PODCAST -> PodcastPlayer.previous()
            Kind.RADIO -> Unit // 直播电台没有「上一首」
            Kind.NONE -> Unit
        }
    }

    fun seekTo(positionMs: Long) {
        when (_kind.value) {
            Kind.MUSIC -> MusicPlayer.seekTo(positionMs)
            Kind.PODCAST -> PodcastPlayer.seekTo(positionMs)
            Kind.RADIO -> Unit // 直播流不可拖动进度
            Kind.NONE -> Unit
        }
    }

    /** 切换「模式」：音乐是播放顺序（列表/单曲/随机），播客是倍速。 */
    fun cycleMode() {
        when (_kind.value) {
            Kind.MUSIC -> MusicPlayer.cyclePlayMode()
            Kind.PODCAST -> PodcastPlayer.cycleSpeed()
            Kind.RADIO -> Unit // 直播电台没有倍速
            Kind.NONE -> Unit
        }
    }
}
