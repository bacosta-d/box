package com.bacosta.d.box

import android.content.Context
import com.bacosta.d.box.parse.DownloadLink
import com.bacosta.d.box.parse.Media
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 解析结果的落盘。
 *
 * 下载本身在 `:parse` 模块里（要带各平台要求的请求头），这里负责把下好的文件
 * 从应用私有目录挪到公共目录 —— 私有目录里的文件相册与文件管理器看不到。
 */
object ParseDownload {

    /** 下载一个云盘直链并发布到 [destDir]。 */
    suspend fun downloadCloud(
        context: Context,
        link: DownloadLink,
        destDir: String,
        progress: (Long, Long) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        val work = File(context.cacheDir, "parse-dl").apply { mkdirs() }
        val name = sanitizeFileName(link.filename.ifBlank { link.fid }.ifBlank { "download" })
        val local = com.bacosta.d.box.parse.ParseDownload.downloadCloud(
            target = File(work, name),
            link = link,
            progress = { done, total -> progress(done, total) },
        )
        publish(context, local, destDir)
    }

    /** 下载一条视频媒体并发布到 [destDir]。 */
    suspend fun downloadMedia(
        context: Context,
        media: Media,
        destDir: String,
        progress: (Long, Long) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        val work = File(context.cacheDir, "parse-dl").apply { mkdirs() }
        val name = sanitizeFileName(media.fileName.ifBlank { "media" })
        val local = com.bacosta.d.box.parse.ParseDownload.downloadMedia(
            target = File(work, name),
            media = media,
            progress = { done, total -> progress(done, total) },
        )
        publish(context, local, destDir)
    }

    /**
     * 把下好的文件挪到公共目录。
     *
     * 用 root 拷一份到共享目录，并 chown 1023 让其它应用能读。
     */
    private fun publish(context: Context, file: File, destDir: String): String {
        val target = "$destDir/${file.name}"
        val script = buildString {
            append("mkdir -p ").append(quote(destDir)).append(" && ")
            append("cp -f ").append(quote(file.absolutePath)).append(' ')
                .append(quote(target)).append(" && ")
            append("chown 1023:1023 ").append(quote(target))
                .append(" && chmod 644 ").append(quote(target))
            append(" && echo OK")
        }
        val out = Root.exec(script, 120_000)
        if (out.lineSequence().none { it.trim() == "OK" }) {
            throw IOException(
                "写入 $destDir 失败：" +
                    (Root.lastError ?: out.trim().take(200).ifBlank { "root 未授权" }),
            )
        }
        return target
    }

    /** 文件名清洗：去掉路径分隔符与控制字符。 */
    private fun sanitizeFileName(name: String): String {
        val cleaned = name.replace(Regex("""[\\/:*?"<>|\x00-\x1f]"""), "_").trim().take(120)
        return cleaned.ifBlank { "download" }
    }

    /** shell 引号。 */
    private fun quote(s: String): String = "'" + s.replace("'", "'\\''") + "'"
}
