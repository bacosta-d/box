package com.bacosta.d.box

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast

/**
 * 文本选中菜单里的「复制」选项（由本应用提供，默认禁用，可在「文本选中选项」里启用）。
 *
 * 只做一件事：把选中的文字写入剪贴板后立即退出，不显示任何界面。
 * 通过 activity-alias 注册到 ACTION_PROCESS_TEXT，别名默认 enabled=false，
 * 需要时由管理工具 pm enable 打开。
 */
class ProcessTextCopyActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val text = intent
            ?.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)
            ?.toString()
            .orEmpty()

        if (text.isNotBlank()) {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("复制", text))
            // Android 13+ 系统自己会弹「已复制」气泡，低版本才需要 Toast。
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                Toast.makeText(this, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
            }
        }

        finish()
    }
}
