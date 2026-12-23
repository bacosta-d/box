package com.bacosta.d.box.novel

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.List
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismBarButton
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismSheetHeader
import io.github.prism.ui.PrismType
import java.util.Locale
import com.bacosta.d.box.ui.swipeBackExempt
import com.bacosta.d.box.ui.SwipeExemptRow

/**
 * 阅读页（Legado 风格的单页阅读器）。
 *
 * 参照 Legado ReadBookActivity 的结构：全屏正文、点击中部呼出菜单、按屏分页、
 * 章内翻页、四类翻页方式、顶栏 / 底栏、阅读设置。所有阅读状态集中在本页，
 * 书源、书架与后台朗读留在 NovelPage / NovelReadService，避免互相刷新。
 */
@Composable
fun NovelReaderPage(
    book: ShelfBook,
    index: Int,
    text: String,
    loading: Boolean,
    fontSize: Float,
    lineSpacing: Float,
    readerTheme: Int,
    readerPage: Int,
    audioActive: Boolean,
    highlightStart: Int,
    highlightEnd: Int,
    onFontSize: (Float) -> Unit,
    onLineSpacing: (Float) -> Unit,
    onTheme: (Int) -> Unit,
    onPageMode: (Int) -> Unit,
    onBack: () -> Unit,
    onToc: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onReload: () -> Unit,
    onJump: (Int) -> Unit,
    onSwitchSource: () -> Unit,
    onDownload: () -> Unit,
    onEngine: () -> Unit,
    onSpeak: () -> Unit,
) {
    val colors = LocalPrismColors.current
    val configuration = LocalConfiguration.current
    val scroll = rememberScrollState()

    var chrome by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    var pageIndex by remember { mutableIntStateOf(0) }
    var direction by remember { mutableIntStateOf(1) }
    var drag by remember { mutableStateOf(0f) }
    var sliderIndex by remember { mutableStateOf(index.toFloat()) }

    val pages = remember(text, fontSize, lineSpacing, configuration.screenWidthDp, configuration.screenHeightDp) {
        paginate(text, fontSize, lineSpacing, configuration.screenWidthDp, configuration.screenHeightDp)
    }
    val bg = when (readerTheme) {
        1 -> Color(0xFF000000)
        2 -> Color(0xFF303030)
        3 -> Color(0xFFF0F0F0)
        4 -> Color(0xFFCCD9B8)
        else -> Color(0xFFFFFFFF)
    }
    val ink = when (readerTheme) {
        1, 2 -> Color(0xFFE2E2E2)
        3 -> Color(0xFF242424)
        4 -> Color(0xFF25301F)
        else -> Color(0xFF1A1A1A)
    }
    val muted = ink.copy(alpha = 0.56f)

    LaunchedEffect(index, text, fontSize, lineSpacing) {
        pageIndex = 0
        sliderIndex = index.toFloat()
        scroll.scrollTo(0)
    }

    fun goPrev() { direction = -1; onPrev() }
    fun goNext() { direction = 1; onNext() }

    BackHandler { if (chrome) chrome = false else onBack() }

    Box(Modifier.fillMaxSize().background(bg)) {
        val content: @Composable (Int, String) -> Unit = { offset, body ->
            Column {
                if (loading) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
                    Spacer(Modifier.height(6.dp))
                }
                ReaderParagraphs(
                    body = body,
                    offset = offset,
                    highlightStart = if (audioActive) highlightStart else -1,
                    highlightEnd = if (audioActive) highlightEnd else -1,
                    ink = ink,
                    accent = colors.primary,
                    fontSize = fontSize,
                    lineSpacing = lineSpacing,
                )
                Spacer(Modifier.height(48.dp))
                if (chrome && pages.size > 1) {
                    Text(
                        "第 ${pageIndex + 1} / ${pages.size} 页",
                        style = PrismType.Caption1,
                        color = muted,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                }
            }
        }

        if (readerPage == 2) {
            Box(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .verticalScroll(scroll)
                    .clickable { chrome = !chrome }
                    .padding(horizontal = 22.dp, vertical = 20.dp),
            ) {
                if (loading && text.isBlank()) ReaderLoading() else content(0, text)
            }
        } else {
            // 翻页模式下左右拖动是翻页，不让整页返回手势抢走
            swipeBackExempt {
            Box(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .pointerInput(readerPage, pages.size, pageIndex) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                if (drag > 72f) {
                                    direction = -1
                                    if (pageIndex > 0) pageIndex-- else goPrev()
                                } else if (drag < -72f) {
                                    direction = 1
                                    if (pageIndex < pages.lastIndex) pageIndex++ else goNext()
                                }
                                drag = 0f
                            },
                        ) { _, amount -> drag += amount }
                    }
                    .clickable { chrome = !chrome }
                    .padding(horizontal = 22.dp, vertical = 20.dp),
            ) {
                if (loading && text.isBlank()) {
                    ReaderLoading()
                } else {
                    AnimatedContent(
                        targetState = "$index-$pageIndex",
                        transitionSpec = {
                            when (readerPage) {
                                0 -> (slideInHorizontally { if (direction > 0) it else -it } + fadeIn()) togetherWith
                                    (slideOutHorizontally { if (direction > 0) -it else it } + fadeOut())
                                1 -> (slideInHorizontally { if (direction > 0) it / 3 else -it / 3 } + fadeIn()) togetherWith
                                    (slideOutHorizontally { if (direction > 0) -it / 3 else it / 3 } + fadeOut())
                                else -> (scaleIn(initialScale = 0.94f) + fadeIn()) togetherWith
                                    (scaleOut(targetScale = 1.06f) + fadeOut())
                            }
                        },
                    ) {
                        val page = pages.getOrNull(pageIndex)
                        content(page?.start ?: 0, page?.text.orEmpty())
                    }
                }
            }
            }
        }

        AnimatedVisibility(
            visible = chrome,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(),
        ) {
            Column(Modifier.fillMaxWidth().background(bg)) {
                Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                Row(
                    Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PrismBarButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = ink)
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                        Text(book.book.name, style = PrismType.Headline, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            book.chapters.getOrNull(index)?.title.orEmpty(),
                            style = PrismType.Caption1,
                            color = muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    PrismBarButton(onClick = onReload) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "刷新本章", tint = ink, modifier = Modifier.size(20.dp))
                    }
                    PrismBarButton(onClick = onSwitchSource) {
                        Icon(Icons.Rounded.SwapHoriz, contentDescription = "换源", tint = ink, modifier = Modifier.size(20.dp))
                    }
                    PrismBarButton(onClick = onDownload) {
                        Icon(Icons.Rounded.Download, contentDescription = "下载本章", tint = ink, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = chrome,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
        ) {
            Column(
                Modifier.fillMaxWidth().background(bg).windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("上一章", style = PrismType.Footnote, color = if (index > 0) ink else muted,
                        modifier = Modifier.clickable(enabled = index > 0) { goPrev() })
                    if (book.chapters.size > 1) {
                        Slider(
                            value = sliderIndex,
                            onValueChange = { sliderIndex = it },
                            onValueChangeFinished = {
                                direction = if (sliderIndex.toInt() >= index) 1 else -1
                                onJump(sliderIndex.toInt())
                            },
                            valueRange = 0f..book.chapters.lastIndex.toFloat(),
                            steps = book.chapters.size - 2,
                            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                        )
                    } else {
                        Text("1/1", style = PrismType.Footnote, color = muted, modifier = Modifier.weight(1f))
                    }
                    Text("下一章", style = PrismType.Footnote, color = if (index < book.chapters.lastIndex) ink else muted,
                        modifier = Modifier.clickable(enabled = index < book.chapters.lastIndex) { goNext() })
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                    ReaderAction(Icons.Rounded.List, "目录", ink) { onToc() }
                    ReaderAction(Icons.Rounded.VolumeUp, if (audioActive) "朗读中" else "朗读", ink) { onSpeak() }
                    ReaderAction(Icons.Rounded.Brightness6, "界面", ink) { settings = true }
                    ReaderAction(Icons.Rounded.Settings, "朗读引擎", ink) { onEngine() }
                }
            }
        }

        PrismBarButton(
            onClick = { onTheme(if (readerTheme == 1) 0 else 1) },
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = if (chrome) 156.dp else 24.dp),
        ) {
            Icon(
                if (readerTheme == 1) Icons.Rounded.Brightness6 else Icons.Rounded.DarkMode,
                contentDescription = "切换昼夜",
                tint = ink,
                modifier = Modifier.size(20.dp),
            )
        }
    }

    if (settings) ReaderSettings(
        fontSize = fontSize,
        lineSpacing = lineSpacing,
        theme = readerTheme,
        pageMode = readerPage,
        onFont = onFontSize,
        onSpacing = onLineSpacing,
        onTheme = onTheme,
        onPageMode = onPageMode,
        onDismiss = { settings = false },
    )
}

@Composable
private fun ReaderLoading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text("正在加载章节…", style = PrismType.Footnote, color = LocalPrismColors.current.onSurfaceVariant)
    }
}

@Composable
private fun ReaderParagraphs(
    body: String,
    offset: Int,
    highlightStart: Int,
    highlightEnd: Int,
    ink: Color,
    accent: Color,
    fontSize: Float,
    lineSpacing: Float,
) {
    val lines = remember(body) {
        var pos = 0
        body.split('\n').map { line ->
            val s = pos
            pos += line.length + 1
            Triple(s, line, s + line.length)
        }
    }
    Column {
        lines.forEach { (start, line, end) ->
            val active = highlightStart >= 0 && highlightStart < offset + end && highlightEnd > offset + start
            Text(
                line,
                color = if (active) accent else ink,
                fontSize = fontSize.sp,
                lineHeight = (fontSize * lineSpacing).sp,
                style = TextStyle(textIndent = TextIndent(firstLine = fontSize.sp * 2)),
            )
            if (line.isBlank()) Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun ReaderSettings(
    fontSize: Float,
    lineSpacing: Float,
    theme: Int,
    pageMode: Int,
    onFont: (Float) -> Unit,
    onSpacing: (Float) -> Unit,
    onTheme: (Int) -> Unit,
    onPageMode: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalPrismColors.current
    PrismModalSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        PrismSheetHeader(title = "阅读设置", subtitle = "字号、行距、主题背景与翻页方式")
        Column(Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text("字号 ${fontSize.toInt()}", style = PrismType.Subheadline, color = colors.onSurface)
            Slider(value = fontSize, onValueChange = onFont, valueRange = 12f..32f, steps = 20, modifier = Modifier.fillMaxWidth())
            Text("行距 ${String.format(Locale.ROOT, "%.2f", lineSpacing)}", style = PrismType.Subheadline, color = colors.onSurface)
            Slider(value = lineSpacing, onValueChange = onSpacing, valueRange = 1.1f..2.4f, steps = 13, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            Text("主题背景", style = PrismType.Subheadline, color = colors.onSurface)
            SwipeExemptRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("白", "黑", "深灰", "浅灰", "护眼").forEachIndexed { i, name ->
                    PrismChip(text = name, selected = theme == i, onClick = { onTheme(i) })
                }
            }
            Spacer(Modifier.height(14.dp))
            Text("翻页模式", style = PrismType.Subheadline, color = colors.onSurface)
            SwipeExemptRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("滑动", "翻页", "滚动", "仿真").forEachIndexed { i, name ->
                    PrismChip(text = name, selected = pageMode == i, onClick = { onPageMode(i) })
                }
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

@Composable
private fun ReaderAction(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(onClick = onClick).padding(vertical = 4.dp),
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, style = PrismType.Caption1, color = tint)
    }
}

private data class ReaderPage(val start: Int, val text: String)

private fun paginate(text: String, fontSize: Float, lineSpacing: Float, widthDp: Int, heightDp: Int): List<ReaderPage> {
    val charWidth = fontSize.coerceAtLeast(12f)
    val charsPerLine = ((widthDp - 44f) / charWidth).toInt().coerceAtLeast(12)
    val linesPerPage = ((heightDp - 130f) / (fontSize * lineSpacing)).toInt().coerceAtLeast(6)
    val size = charsPerLine * linesPerPage
    if (text.length <= size) return listOf(ReaderPage(0, text))
    val pages = mutableListOf<ReaderPage>()
    var rest = text.trimStart()
    var cursor = text.length - rest.length
    while (rest.length > size) {
        val window = rest.take(size)
        val candidates = listOf(window.lastIndexOf('\n'), window.lastIndexOf('。'), window.lastIndexOf('，'), window.lastIndexOf(' '))
        val cut = candidates.filter { it >= size * 0.6 }.maxOrNull()
        val at = (cut?.plus(1) ?: size).coerceIn(1, rest.length)
        pages += ReaderPage(cursor, rest.substring(0, at).trimEnd())
        val remaining = rest.substring(at)
        cursor += at + (remaining.length - remaining.trimStart().length)
        rest = remaining.trimStart()
    }
    if (rest.isNotBlank()) pages += ReaderPage(cursor, rest)
    return pages.ifEmpty { listOf(ReaderPage(0, "")) }
}
