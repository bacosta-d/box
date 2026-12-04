package com.bacosta.d.box.lan

import android.app.Application
import android.util.Log
import com.bacosta.d.box.lan.network.DiscoveryService
import com.bacosta.d.box.lan.settings.SettingsStore
import com.bacosta.d.box.lan.transfer.MessageStore
import com.bacosta.d.box.lan.transfer.TransferEngine
import com.bacosta.d.box.lan.transfer.TransferStore

/**
 * Mosend 安卓端的应用入口原样搬过来：负责初始化各个单例，
 * 并在进程起来后就启动设备发现与传输服务。
 *
 * box 通过 manifest 的 `android:name` 指向这里，所以 box 启动即具备局域网会话能力。
 */
open class FileTransferApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        instance = this

        // 初始化顺序：App → Settings → TransferStore → MessageStore → Engine
        SettingsStore.init(this)
        TransferStore.init(this)
        MessageStore.init(this)
        TransferEngine.init(this)

        DiscoveryService.get(this).start()
        TransferEngine.get().start()
        Log.i("Mosend", "局域网会话已启动")

    }

    override fun onTerminate() {
        super.onTerminate()
        runCatching { DiscoveryService.get(this).stop() }
        runCatching { TransferEngine.get().stop() }
    }

    companion object {
        @JvmStatic
        lateinit var instance: FileTransferApplication
            private set
    }
}
