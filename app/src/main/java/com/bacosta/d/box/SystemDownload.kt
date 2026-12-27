package com.bacosta.d.box

import com.bacosta.d.box.core.BoxFiles
import android.content.Context
import com.bacosta.d.box.dl.DownloadDirs
import com.bacosta.d.box.dl.DownloadStore
import com.bacosta.d.box.parse.DownloadLink
import com.bacosta.d.box.parse.Media
import com.bacosta.d.box.dl.DownloadIntegrity

/**
 * 全 App 唯一的下载出口：交给**自建下载器**（`dl` 包，移植自 ADM-COUI 引擎）。
 *
 * 下载器自带：4 MiB 分片多线程（默认 8 线程）、Range 断点续传、并发排队、
 * Content-Disposition / 重定向真名探测（解决「识别不到文件名」）、
 * 每任务请求头（解决夸克 / UC 游客 Cookie、视频平台 Referer 的 CDN 403）。
 * 落盘到 公共下载/box/dl/<分类>/，MediaStore 发布，文件管理器可见。
 * 任务列表与进度在「下载中心」页查看。
 *
 * 历史方案（都已弃用）：
 * - DownloadManager：本机 downloads provider 运行时未发布，enqueue 必失败；
 * - ACTION_VIEW 外发：ADM 拿不到请求头（夸克 403），文件名只能猜 URL。
 */
object SystemDownload {

    /**
     * 下载产物的分类子目录（都落在 `<输出根>/dl/` 下面）。
     *
     * 分类是为了不让几十个文件堆在一个目录里；值是**相对**名，
     * 由 [com.bacosta.d.box.dl.DownloadDirs] 拼到下载根下。
     */
    object Sub {
        const val CLOUD = "cloud"
        const val VIDEO = "video"
        const val APPS = "apps"
        const val THEMES = "themes"
        const val GITHUB = "github"
        const val UPDATE = "update"
        const val MUSIC = "music"
        const val PODCAST = "podcast"
    }

    /**
     * 解析出的云盘直链：带平台下发的游客 Cookie 与 Referer。
     */
    fun cloud(context: Context, link: DownloadLink): Long = enqueue(
        context = context,
        url = link.downloadUrl,
        fileName = link.filename.ifBlank { link.fid.ifBlank { "download" } },
        subDir = Sub.CLOUD,
        headers = buildMap {
            if (link.guestCookie.isNotBlank()) put("Cookie", link.guestCookie)
            if (link.referer.isNotBlank()) put("Referer", link.referer)
            // 各平台直链有专属请求头（迅雷 App UA、UC Sec-Ch-Ua、115 中转 Cookie…），
            // 缺了会被 CDN 限速／拒绝；对齐 YunX buildDownloadHeaders。
            if (link.userAgent.isNotBlank()) put("User-Agent", link.userAgent)
            link.extraHeaders.forEach { (key, value) -> if (value.isNotBlank()) put(key, value) }
        },
    )

    /**
     * 解析出的视频媒体：带平台自己的 Referer / UA / Cookie。
     */
    fun media(context: Context, media: Media, headers: Map<String, String> = emptyMap()): Long = enqueue(
        context = context,
        url = media.url,
        fileName = media.fileName.ifBlank { "media" },
        subDir = Sub.VIDEO,
        headers = media.headers + headers,
    )

    /**
     * 普通直链（APK、主题包、GitHub 资产……）。
     */
    fun file(
        context: Context,
        url: String,
        fileName: String = "",
        subDir: String = "",
        integrity: UpdateIntegrity? = null,
    ): Long = enqueue(
        context = context,
        url = url,
        fileName = fileName.ifBlank { BoxFiles.fileNameFromUrl(url, fallback = "download") },
        subDir = subDir,
        integrity = integrity?.let {
            DownloadIntegrity(
                sha256 = it.sha256,
                packageName = it.packageName,
                versionName = it.versionName,
            )
        },
    )

    /**
     * 建任务并入队。文件名只是初始值，引擎探测到 Content-Disposition
     * 或重定向真名后会自动修正。
     *
     * @param subDir **相对**子目录名（如 `cloud`），不要传绝对路径。
     *   绝对路径会被 [DownloadDirs] 当成相对名再拼一次，产出
     *   `…/dl/sdcard/Download/box/dl/cloud/…` 这种嵌套路径。
     */
    private fun enqueue(
        context: Context,
        url: String,
        fileName: String,
        subDir: String,
        headers: Map<String, String> = emptyMap(),
        integrity: DownloadIntegrity? = null,
    ): Long {
        DownloadStore.init(context)
        return DownloadStore.enqueue(
            context = context,
            url = url,
            fileName = sanitize(fileName),
            subDir = subDir,
            headers = headers,
            integrity = integrity,
        )
    }

    private fun sanitize(name: String): String = BoxFiles.sanitizeName(name)
}
