package com.bacosta.d.box

import android.content.Intent

/**
 * 默认下载器的链接入口（移植自 ADM-COUI 的 `DownloadIntents`，去掉建任务部分——
 * box 一律先进编辑面板，由用户确认后再入队）。
 *
 * 从 VIEW uri、分享文本、HTML 文本或剪贴数据里提取第一个 URL。
 * 文本往往是一句话包着链接（「看看这个 http://… 谢谢」），所以要扫 http(s)，
 * 而不是把整串当链接；裸 `www.` 链接补 https。
 *
 * 也认 `content://` / `file://`：别的 app 拿 DownloadManager 下不了 content URI
 * （报 `Unknown URL content://…`），把链接交给 box 时用本地流复制落盘。
 */
object DownloadIntents {
    private val urlPattern = Regex("""https?://[^\s"'<>，。；、）】]+""", RegexOption.IGNORE_CASE)
    private val bareHostPattern = Regex("""www\.[^\s"'<>，。；、）】]+""", RegexOption.IGNORE_CASE)
    private val localPattern = Regex("""(?:content|file)://[^\s"'<>，。；、）】]+""", RegexOption.IGNORE_CASE)

    fun extractUrl(intent: Intent?): String? {
        if (intent == null) return null
        val candidates = mutableListOf<String>()
        intent.dataString?.let(candidates::add)
        intent.getStringExtra(Intent.EXTRA_TEXT)?.let(candidates::add)
        intent.getStringExtra(Intent.EXTRA_HTML_TEXT)?.let(candidates::add)
        intent.clipData?.let { clip ->
            for (index in 0 until clip.itemCount) {
                clip.getItemAt(index).uri?.let { candidates.add(it.toString()) }
                clip.getItemAt(index).text?.toString()?.let(candidates::add)
            }
        }
        if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
            intent.getStringArrayListExtra(Intent.EXTRA_TEXT)?.forEach(candidates::add)
        }
        candidates.forEach { raw ->
            val direct = raw.trim()
            if (isSupported(direct)) {
                return clean(direct)
            }
            urlPattern.find(raw)?.value?.let { return clean(it) }
            bareHostPattern.find(raw)?.value?.let { return clean("https://$it") }
            localPattern.find(raw)?.value?.let { return clean(it) }
        }
        return null
    }

    /** content:// 与 file:// 是本地来源；http(s) 走网络引擎。 */
    fun isSupported(value: String): Boolean = value.startsWith("http://", true) ||
        value.startsWith("https://", true) ||
        value.startsWith("content://", true) ||
        value.startsWith("file://", true)

    private fun clean(url: String): String {
        var value = url.trim().trimEnd(
            '.', ',', ';', ':', ')', ']', '}', '"', '\'',
            '，', '。', '；', '：', '）', '】', '》',
        )
        if (value.startsWith("HTTP", ignoreCase = true)) {
            value = value.substring(0, 4).lowercase() + value.substring(4)
        }
        return value
    }
}
