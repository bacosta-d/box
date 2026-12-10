package com.bacosta.d.box

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.prism.ui.PrismSegmentedControl

/**
 * 「Activity 和进程」工具的容器页：顶部一段控件在 Activity 页与进程页之间切换。
 *
 * 两页各自持有自己的搜索与列表状态，切换时保留；返回键回到工具箱。
 * 分段控件作为页面内容的一部分传给子页，避免悬浮在顶栏上遮住副标题。
 */
@Composable
fun ActivityProcessPage(onBack: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }

    val header: @Composable () -> Unit = {
        PrismSegmentedControl(
            options = listOf("Activity", "进程"),
            selected = tab,
            onSelect = { tab = it },
        )
    }
    when (tab) {
        0 -> ActivityPage(onBack = onBack, header = header)
        else -> ProcessPage(onBack = onBack, header = header)
    }
}
