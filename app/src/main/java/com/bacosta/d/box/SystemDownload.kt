package com.bacosta.d.box

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import com.bacosta.d.box.parse.DownloadLink
import com.bacosta.d.box.parse.Media

/**
 * 全 App 唯一的下载出口：交给**系统下载器**（[DownloadManager]），App 不内建下载。
 *
 * 为什么是系统下载器而不是浏览器 / chooser：
 * - 解析直链（夸克 / UC / 视频平台）要带**专属请求头**——游客 Cookie（`__pugs`）、
 *   Referer、UA。浏览器带不了这些头，[DownloadManager.Request.addRequestHeader] 可以；
 * - 系统下载器自带断点续传、后台保活与完成通知，不占 App 进程；
 * - 普通 APK / 压缩包直链虽然不需要头，也统一走这里，
 *   让「下载」在全 App 只有**一种**行为：进系统下载器，落到 公共下载/box/<分类>/。
 */
object SystemDownload {

    /** 系统下载器的根目录（相对公共下载目录），各业务用自己的子目录。 */
    private const val ROOT_DIR = "box"

    /** 桌面 Chrome UA：直链大多按它放行。 */
    private const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/131.0.0.0 Safari/537.36"

    /**
     * 解析出的云盘直链：带上平台下发的游客 Cookie 与 Referer。
     * 夸克 / UC 缺 Cookie 分别 412 / 403。
     */
    fun cloud(context: Context, link: DownloadLink): Long = enqueue(
        context = context,
        url = link.downloadUrl,
        fileName = link.filename.ifBlank { link.fid.ifBlank { "download" } },
        subDir = "cloud",
        headers = buildMap {
            if (link.guestCookie.isNotBlank()) put("Cookie", link.guestCookie)
            if (link.referer.isNotBlank()) put("Referer", link.referer)
            put("User-Agent", DESKTOP_UA)
        },
    )

    /**
     * 解析出的视频媒体：带上平台自己的 Referer / UA / Cookie；
     * 平台没给 UA 时用桌面 Chrome UA。
     */
    fun media(context: Context, media: Media, headers: Map<String, String> = emptyMap()): Long {
        val requestHeaders = buildMap {
            putAll(headers)
            putAll(media.headers)
            if (!containsKey("User-Agent")) put("User-Agent", DESKTOP_UA)
        }
        return enqueue(
            context = context,
            url = media.url,
            fileName = media.fileName.ifBlank { "media" },
            subDir = "video",
            headers = requestHeaders,
        )
    }

    /**
     * 普通直链（APK、主题包、GitHub 资产……）：无需请求头，
     * 文件名缺省时从 URL 路径取。
     */
    fun file(
        context: Context,
        url: String,
        fileName: String = "",
        subDir: String = "",
    ): Long = enqueue(
        context = context,
        url = url,
        fileName = fileName.ifBlank {
            url.substringBefore('?').substringAfterLast('/').ifBlank { "download" }
        },
        subDir = subDir,
        headers = emptyMap(),
    )

    /**
     * 投递一个下载任务到系统下载器。
     *
     * 文件名里的非法字符要换掉 —— [DownloadManager] 遇到带 `/` 的名字会直接失败。
     */
    private fun enqueue(
        context: Context,
        url: String,
        fileName: String,
        subDir: String,
        headers: Map<String, String>,
    ): Long {
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val request = DownloadManager.Request(Uri.parse(url)).apply {
            setTitle(fileName)
            setDescription("box 下载")
            setNotificationVisibility(
                DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED,
            )
            setDestinationInExternalPublicDir(
                Environment.DIRECTORY_DOWNLOADS,
                if (subDir.isBlank()) "$ROOT_DIR/${sanitizeFileName(fileName)}" else "$ROOT_DIR/$subDir/${sanitizeFileName(fileName)}",
            )
            // 直链大多需要 Referer / UA / Cookie
            headers.forEach { (key, value) ->
                if (value.isNotBlank()) addRequestHeader(key, value)
            }
        }
        return manager.enqueue(request)
    }

    /** 文件名清洗：去掉路径分隔符与控制字符。 */
    private fun sanitizeFileName(name: String): String {
        val cleaned = name.replace(Regex("""[\\/:*?"<>|\x00-\x1f]"""), "_").trim().take(120)
        return cleaned.ifBlank { "download" }
    }
}
