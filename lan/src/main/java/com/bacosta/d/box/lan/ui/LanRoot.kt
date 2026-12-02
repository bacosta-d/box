package com.bacosta.d.box.lan.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.bacosta.d.box.lan.ui.screen.ChatScreen
import com.bacosta.d.box.lan.ui.screen.LanHome

/**
 * 局域网会话的入口：会话/传输（同一页，页内分段切换）与会话详情两个界面。
 *
 * 外框全部用 box 的页面框架（PrismScaffold + 左上返回箭头 + 顶栏动作），
 * Mosend 只贡献协议层与内容布局，不自带主题、Dock 和设置页。
 */
@Composable
fun LanRoot(onExit: () -> Unit = {}) {
    var chatDeviceId by rememberSaveable { mutableStateOf<String?>(null) }
    var chatName by rememberSaveable { mutableStateOf("") }

    Box(Modifier.fillMaxSize()) {
        val chat = chatDeviceId
        when {
            chat != null -> {
                BackHandler { chatDeviceId = null }
                ChatScreen(
                    deviceId = chat,
                    fallbackName = chatName,
                    onBack = { chatDeviceId = null },
                )
            }

            else -> LanHome(
                onExit = onExit,
                onOpenChat = { deviceId, name ->
                    chatDeviceId = deviceId
                    chatName = name
                },
            )
        }
    }
}