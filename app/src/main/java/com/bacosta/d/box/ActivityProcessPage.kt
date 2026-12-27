package com.bacosta.d.box

import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import io.github.prism.ui.PrismSegmentedControl
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier

/**
 * 「Activity 和进程」工具的容器页：顶部一段控件在 Activity 页与进程页之间切换，
 * 也支持左右滑动切页；两页各自持有自己的搜索与列表状态，切换时保留。
 */
@Composable
fun ActivityProcessPage(onBack: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(initialPage = 0) { 2 }

    LaunchedEffect(tab) {
        if (pagerState.currentPage != tab) pagerState.scrollToPage(tab)
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.distinctUntilChanged().collect { page ->
            if (page != tab) tab = page
        }
    }

    val header: @Composable () -> Unit = {
        PrismSegmentedControl(
            options = listOf("Activity", "进程"),
            selected = tab,
            onSelect = { idx ->
                tab = idx
                scope.launch { pagerState.animateScrollToPage(idx) }
            },
        )
    }
    HorizontalPager(
        state = pagerState,
        modifier = Modifier.fillMaxSize(),
    ) { page ->
        if (page == 0) ActivityPage(onBack = onBack, header = header)
        else ProcessPage(onBack = onBack, header = header)
    }
}
