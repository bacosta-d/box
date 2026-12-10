package com.bacosta.d.box

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.prism.ui.PrismSegmentedControl

/**
 * 「Activity 和进程」工具的容器页：顶部一段控件在 Activity 页与进程页之间切换。
 *
 * 两页各自持有自己的搜索与列表状态，切换时保留；返回键回到工具箱。
 */
@Composable
fun ActivityProcessPage(onBack: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }

    Box(Modifier.fillMaxSize()) {
        when (tab) {
            0 -> ActivityPage(onBack = onBack)
            else -> ProcessPage(onBack = onBack)
        }

        // 分段控件叠在顶栏下方：两页各自绘制自己的标题栏，
        // 这里浮一层控件，避免为了分段控件再包一层 Scaffold。
        PrismSegmentedControl(
            options = listOf("Activity", "进程"),
            selected = tab,
            onSelect = { tab = it },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 96.dp, start = 16.dp, end = 16.dp),
        )
    }
}
