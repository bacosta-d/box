/*
 * box 解析层 —— 直链下载。
 *
 * 与 YunX 的下载引擎同思路但更简单：box 只要「把一条直链抓下来」，
 * 不做分片、不做断点续传、不做并发。
 *
 * ★ 为什么不能直接交给系统浏览器：夸克/UC 的直链要带**游客态 Cookie**（`__pugs`）与 Referer
 *   才不会被 CDN 拦下（缺了分别是 412 / 403），视频直链也要各自的 Referer/UA。
 *   系统下载器带不了这些头，所以这里自己下。
 */
package com.bacosta.d.box.parse

import java.io.File
import java.io.IOException
import okhttp3.OkHttpClient
import okhttp3.Request

/** 下载进度回调：已下载字节 / 总字节（总字节为 0 表示未知）。 */
fun interface DownloadProgress {
    fun onProgress(downloaded: Long, total: Long)
}

/**
 * 直链下载器。
 *
 * 用 [ParseHttp.client] 的连接池，避免与解析请求各建一套。
 */
object ParseDownload {

    /**
     * 下载到 [target]。
     *
     * @param headers 该直链真正需要的请求头（Referer / UA / Cookie）。
     */
    fun download(
        target: File,
        url: String,
        headers: Map<String, String> = emptyMap(),
        progress: DownloadProgress? = null,
    ): File {
        target.parentFile?.mkdirs()
        val request = Request.Builder().url(url).apply {
            headers.forEach { (k, v) -> header(k, v) }
        }.build()
        ParseHttp.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("下载失败（HTTP ${response.code}）")
            }
            val total = response.body?.contentLength() ?: 0L
            val body = response.body ?: throw IOException("下载响应没有内容")
            body.byteStream().use { input ->
                target.outputStream().use { out ->
                    val buffer = ByteArray(1 shl 16)
                    var downloaded = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        downloaded += read
                        progress?.onProgress(downloaded, total)
                    }
                }
            }
        }
        return target
    }

    /** 下载云盘直链（带游客态 Cookie 与 Referer）。 */
    fun downloadCloud(
        target: File,
        link: DownloadLink,
        progress: DownloadProgress? = null,
    ): File = download(
        target = target,
        url = link.downloadUrl,
        headers = buildMap {
            if (link.guestCookie.isNotBlank()) put("Cookie", link.guestCookie)
            if (link.referer.isNotBlank()) put("Referer", link.referer)
            put("User-Agent", DESKTOP_UA)
        },
        progress = progress,
    )

    /** 下载一条视频媒体（带该媒体自己的请求头）。 */
    fun downloadMedia(
        target: File,
        media: Media,
        progress: DownloadProgress? = null,
    ): File = download(target, media.url, media.headers, progress)

    /** 桌面 Chrome UA：直链大多按它放行。 */
    private const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/131.0.0.0 Safari/537.36"
}
