package com.bacosta.d.box

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.bacosta.d.box.parse.DownloadLink
import com.bacosta.d.box.parse.Media

/**
 * 全 App 唯一的下载出口：**ACTION_VIEW 交给系统下载**（view_download），App 不内建下载。
 *
 * 链接以 .apk 结尾时，系统安装器会注册 VIEW + http/https 过滤器；
 * 这里显式声明 octet-stream 让安装器不参与匹配，
 * 再用 chooser 让 ADM / 浏览器等下载器接手。
 *
 * 注意：这种方式**带不了请求头**——夸克 / UC 的游客 Cookie、视频平台的
 * Referer / UA 都由接手的下载器自己带；ADM 支持自定义头，浏览器不行。
 * 实测 DownloadManager（addRequestHeader 方式）在本机全部下载失败，
 * 已弃用，统一回到 view_download。
 */
object SystemDownload {

    /**
     * 解析出的云盘直链。
     */
    fun cloud(context: Context, link: DownloadLink): Long {
        openViewDownload(context, link.downloadUrl)
        return 0L
    }

    /**
     * 解析出的视频媒体。
     */
    fun media(context: Context, media: Media, headers: Map<String, String> = emptyMap()): Long {
        openViewDownload(context, media.url)
        return 0L
    }

    /**
     * 普通直链（APK、主题包、GitHub 资产……）。
     */
    fun file(
        context: Context,
        url: String,
        fileName: String = "",
        subDir: String = "",
    ): Long {
        openViewDownload(context, url)
        return 0L
    }

    /**
     * 把链接交给系统下载：ACTION_VIEW + octet-stream + chooser。
     *
     * [onFallback] 在没有应用能处理时调用，默认是把链接复制到剪贴板。
     */
    fun openViewDownload(
        context: Context,
        url: String,
        onFallback: ((String) -> Unit)? = null,
    ) {
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(url), "application/octet-stream")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(view, "选择下载方式")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(chooser) }.isSuccess) return

        val share = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, url)
        }
        runCatching {
            context.startActivity(
                Intent.createChooser(share, "用哪个应用下载")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure {
            if (onFallback != null) {
                onFallback(url)
            } else {
                copyText(context, url, "下载链接")
                toast(context, "没有应用能处理这个链接，链接已复制")
            }
        }
    }
}
