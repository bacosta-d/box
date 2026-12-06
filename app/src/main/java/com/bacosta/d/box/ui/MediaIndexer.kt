package com.bacosta.d.box.ui

import android.content.Context
import android.media.MediaScannerConnection
import android.webkit.MimeTypeMap

/**
 * root 直接写文件系统会绕过 MediaStore——文件在磁盘上但相册数据库里没有记录，
 * 相册应用就看不到。保存后调一次 [scanImage] 让 MediaScanner 把文件登记进相册。
 *
 * 与原版氢气的做法一致（bc2.java：MediaScannerConnection + scanFile）。
 */
object MediaIndexer {

    /**
     * 让相册立即索引一张图片。
     *
     * @param path 文件绝对路径（root 落盘的位置）。
     * @param onIndexed 扫描完成回调（可空），contentUri 是相册里的条目。
     */
    fun scanImage(
        context: Context,
        path: String,
        onIndexed: ((contentUri: android.net.Uri?) -> Unit)? = null,
    ) {
        val mime = MimeTypeMap.getSingleton()
            .getMimeTypeFromExtension(path.substringAfterLast('.', "png").lowercase())
            ?: "image/png"
        MediaScannerConnection.scanFile(context, arrayOf(path), arrayOf(mime)) { _, uri ->
            onIndexed?.invoke(uri)
        }
    }
}
