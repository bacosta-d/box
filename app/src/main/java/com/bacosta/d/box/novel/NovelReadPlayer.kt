package com.bacosta.d.box.novel

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharedFlow

/** 小说朗读的进程内状态；后台服务与界面都更新这一份 StateFlow。 */
object NovelReadPlayer {

    data class State(
        val playing: Boolean = false,
        val speed: Float = 1f,
        val title: String = "",
        val book: String = "",
        val positionMs: Long = 0L,
        val durationMs: Long = 0L,
        /** 当前朗读到的字符区间（相对本章全文），-1 表示不高亮。 */
        val highlightStart: Int = -1,
        val highlightEnd: Int = -1,
        val audioActive: Boolean = false,
        val currentBookKey: String = "",
        val currentChapterIndex: Int = 0,
        /** 当前朗读章节正文缓存，重进小说页时直接用它，避免重新拉取刷新进度。 */
        val currentText: String = "",
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val _chapterEvents = MutableSharedFlow<Int>(extraBufferCapacity = 2)
    val chapterEvents: SharedFlow<Int> = _chapterEvents

    /** 悬浮条上章 / 下章：应用层的条把事件发出来，小说页接住后切章。 */
    fun requestChapterStep(delta: Int) {
        _chapterEvents.tryEmit(delta)
    }

    fun setContext(bookKey: String, chapterIndex: Int, text: String) {
        _state.value = _state.value.copy(
            currentBookKey = bookKey,
            currentChapterIndex = chapterIndex,
            currentText = text,
            audioActive = true,
        )
    }

    fun play(context: Context, path: String?, text: String?, title: String, book: String) {
        val intent = Intent(context, NovelReadService::class.java).apply {
            action = NovelReadService.ACTION_PLAY
            putExtra(NovelReadService.EXTRA_PATH, path)
            putExtra(NovelReadService.EXTRA_TEXT, text)
            putExtra(NovelReadService.EXTRA_TITLE, title)
            putExtra(NovelReadService.EXTRA_BOOK, book)
            putExtra(NovelReadService.EXTRA_SPEED, _state.value.speed)
        }
        context.startForegroundService(intent)
        _state.value = State(
            playing = true,
            speed = _state.value.speed,
            title = title,
            book = book,
            audioActive = true,
            currentBookKey = _state.value.currentBookKey,
            currentChapterIndex = _state.value.currentChapterIndex,
            currentText = _state.value.currentText,
        )
    }

    fun toggle(context: Context) = send(context, NovelReadService.ACTION_TOGGLE)

    fun stop(context: Context) = send(context, NovelReadService.ACTION_STOP)

    fun setSpeed(context: Context, speed: Float) {
        val intent = Intent(context, NovelReadService::class.java).apply {
            action = NovelReadService.ACTION_SPEED
            putExtra(NovelReadService.EXTRA_SPEED, speed)
        }
        context.startForegroundService(intent)
        _state.value = _state.value.copy(speed = speed)
    }

    fun setPlaying(playing: Boolean) {
        _state.value = _state.value.copy(playing = playing)
    }

    fun setSpeedInternal(speed: Float) {
        _state.value = _state.value.copy(speed = speed)
    }

    fun setProgress(positionMs: Long, durationMs: Long) {
        _state.value = _state.value.copy(positionMs = positionMs, durationMs = durationMs)
    }

    fun setHighlight(start: Int, end: Int) {
        _state.value = _state.value.copy(highlightStart = start, highlightEnd = end)
    }

    fun onEnded() {
        _state.value = _state.value.copy(
            playing = false, positionMs = 0L, highlightStart = -1, highlightEnd = -1,
        )
    }

    fun onStopped() {
        _state.value = State(speed = _state.value.speed, audioActive = false)
    }

    private fun send(context: Context, action: String) {
        context.startService(Intent(context, NovelReadService::class.java).setAction(action))
    }
}
