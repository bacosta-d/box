package com.bacosta.d.box

import com.bacosta.d.box.lan.FileTransferApplication
import com.bacosta.d.box.parse.video.HeadlessWebView

/**
 * box 的 Application。
 *
 * 继承局域网会话的 Application（Mosend 移植版），再补上解析层需要的东西：
 * 视频解析的抖音路线要挂一个隐藏 WebView 让 JS 跑起来，WebView 需要知道当前 Activity。
 */
class BoxApplication : FileTransferApplication() {

    override fun onCreate() {
        super.onCreate()
        // 隐藏 WebView 要挂到当前 Activity 上，这里先记住它
        runCatching { HeadlessWebView.install(this) }
        // FMHY 资源索引：启动时按设定间隔静默检查仓库更新（失败不影响启动）
        runCatching { FmhyIndexRepository.scheduleLaunchCheck(this) }
    }
}
