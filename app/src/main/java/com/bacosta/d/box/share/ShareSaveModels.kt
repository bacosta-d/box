package com.bacosta.d.box.share

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.text.Html
import android.webkit.MimeTypeMap
import com.bacosta.d.box.DownloadIntents
import com.bacosta.d.box.core.BoxFiles
import com.bacosta.d.box.core.BoxFormat
import java.util.Locale

/**
 * 分享保存的数据模型。
 *
 * 落盘规则参考 Phone Saver（ScreamingHawk/phone-saver，MIT）：
 * 从 ACTION_SEND / ACTION_SEND_MULTIPLE 里取文件流，按内容解析器给的文件名保存；
 * 没有流时把文本或链接内容存成文件。这里把原项目的 Java/XML 界面换成 Compose，
 * 并接上 box 的路径与文件规则。
 */

enum class DuplicateStrategy(val key: String, val label: String, val note: String) {
    RENAME("rename", "自动改名", "同名文件后加 (1)、(2)"),
    OVERWRITE("overwrite", "覆盖", "替换目录里的同名文件"),
    SKIP("skip", "跳过", "保留原文件，本次不保存"),
    ;

    companion object {
        fun fromKey(key: String?): DuplicateStrategy =
            entries.firstOrNull { it.key == key } ?: RENAME
    }
}

data class SaveLocation(
    val id: String,
    val name: String,
    val path: String,
) {
    /** 列表里展示的短路径，保留 /sdcard 前缀，避免整行都是 /storage/emulated/0。 */
    val displayPath: String
        get() = path.replace("/storage/emulated/0/", "/sdcard/")
}

enum class ShareKind { IMAGE, VIDEO, AUDIO, TEXT, LINK, FILE }

data class ShareItem(
    val uri: Uri?,
    val name: String,
    val mime: String,
    val size: Long,
    val kind: ShareKind,
)

data class SharePayload(
    val items: List<ShareItem>,
    val text: String?,
    val html: String?,
    val subject: String?,
    /** 整段分享文字正好是一个 http(s) 地址时，点位置会直接下载它。 */
    val downloadUrl: String?,
    /** 文字里能捞出来的第一个链接，只用于「交给下载中心」。 */
    val detectedUrl: String?,
) {
    val isEmpty: Boolean get() = items.isEmpty() && text.isNullOrBlank() && html.isNullOrBlank()

    val totalSize: Long get() = items.sumOf { it.size.coerceAtLeast(0L) }

    val title: String
        get() = when {
            items.size == 1 -> items.first().name
            items.size > 1 -> "${items.size} 个文件"
            !text.isNullOrBlank() -> if (downloadUrl != null) "链接" else "分享文本"
            else -> "没有内容"
        }

    val subtitle: String
        get() = when {
            isEmpty -> "没有可保存的内容"
            items.isNotEmpty() -> buildString {
                append("${items.size} 项")
                if (totalSize > 0) append(" · ${BoxFormat.bytes(totalSize)}")
            }
            downloadUrl != null -> "点保存位置会下载链接内容"
            else -> "会保存成 .txt 文本"
        }
}

data class SavedFile(
    val name: String,
    val path: String,
    val bytes: Long,
    val mime: String,
)

data class SkippedFile(val name: String, val reason: String)

data class SaveOutcome(
    val folder: SaveLocation,
    val saved: List<SavedFile>,
    val skipped: List<SkippedFile>,
    val errors: List<String>,
) {
    val ok: Boolean get() = saved.isNotEmpty()
}

data class SaveRecord(
    val name: String,
    val path: String,
    val folder: String,
    val bytes: Long,
    val mime: String,
    val time: Long,
)

object SharePayloadReader {
    private val exactUrl = Regex("""^https?://\S+$""", RegexOption.IGNORE_CASE)

    @Suppress("DEPRECATION")
    fun read(context: Context, intent: Intent?): SharePayload {
        if (intent == null) return empty()
        val uris = linkedSetOf<Uri>()
        when (intent.action) {
            Intent.ACTION_SEND -> streamUris(intent).forEach(uris::add)
            Intent.ACTION_SEND_MULTIPLE -> streamUris(intent).forEach(uris::add)
            Intent.ACTION_VIEW -> intent.data?.let(uris::add)
        }

        val clipTexts = mutableListOf<String>()
        val clipHtml = mutableListOf<String>()
        intent.clipData?.let { clip ->
            for (index in 0 until clip.itemCount) {
                val item = clip.getItemAt(index)
                item.uri?.let(uris::add)
                item.text?.toString()?.takeIf { it.isNotBlank() }?.let(clipTexts::add)
                item.htmlText?.takeIf { it.isNotBlank() }?.let(clipHtml::add)
            }
        }

        val text = runCatching { intent.getStringExtra(Intent.EXTRA_TEXT) }
            .getOrNull()?.takeIf { it.isNotBlank() }
            ?: clipTexts.firstOrNull()
        val html = runCatching { intent.getStringExtra(Intent.EXTRA_HTML_TEXT) }
            .getOrNull()?.takeIf { it.isNotBlank() }
            ?: clipHtml.firstOrNull()
        val subject = runCatching { intent.getStringExtra(Intent.EXTRA_SUBJECT) }
            .getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
        val plain = text ?: html?.let { runCatching { Html.fromHtml(it, Html.FROM_HTML_MODE_LEGACY).toString() }.getOrNull() }
            ?.trim()?.takeIf { it.isNotEmpty() }
        val exact = plain?.trim()?.takeIf { exactUrl.matches(it) }
        val detected = if (exact != null) exact else DownloadIntents.extractUrl(intent)

        val items = uris.map { uri ->
            val resolver = context.contentResolver
            val mime = runCatching { resolver.getType(uri) }.getOrNull()
                ?.substringBefore(';')
                ?.takeIf { it.isNotBlank() }
                ?: intent.type?.substringBefore(';').orEmpty()
            val rawName = queryName(context, uri)
                ?: uri.lastPathSegment?.substringAfterLast('/')
                ?: "分享文件"
            val safeName = withExtension(BoxFiles.sanitizeName(rawName, maxLen = 120), mime)
            val safeMime = mime.takeIf { it.isNotBlank() && '*' !in it }
                ?: BoxFiles.mimeOf(safeName)
            ShareItem(
                uri = uri,
                name = safeName,
                mime = safeMime,
                size = querySize(context, uri),
                kind = kindOf(safeMime),
            )
        }

        if (items.isEmpty() && plain.isNullOrBlank()) return empty()
        return SharePayload(
            items = items,
            text = plain,
            html = html,
            subject = subject,
            downloadUrl = exact,
            detectedUrl = detected,
        )
    }

    fun empty(): SharePayload =
        SharePayload(emptyList(), null, null, null, null, null)

    @Suppress("DEPRECATION")
    private fun streamUris(intent: Intent): List<Uri> {
        val single = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
        }.getOrNull()
        val multiple = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
            }
        }.getOrNull()
        return buildList {
            single?.let(::add)
            multiple?.let(::addAll)
        }
    }

    private fun queryName(context: Context, uri: Uri): String? {
        if (uri.scheme == "file") return uri.lastPathSegment
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
                } else {
                    null
                }
            }
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun querySize(context: Context, uri: Uri): Long {
        if (uri.scheme == "file") {
            return runCatching { java.io.File(uri.path ?: "").length() }.getOrDefault(0L)
        }
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else 0L
            }
        }.getOrNull() ?: 0L
    }

    private fun kindOf(mime: String): ShareKind = when {
        mime.startsWith("image/") -> ShareKind.IMAGE
        mime.startsWith("video/") -> ShareKind.VIDEO
        mime.startsWith("audio/") -> ShareKind.AUDIO
        mime.startsWith("text/") -> ShareKind.TEXT
        else -> ShareKind.FILE
    }

    /**
     * 文件名没有可用扩展名时按 MIME 补一个。
     *
     * Phone Saver 用的是 `MimeTypeMap.hasExtension`，HTML、JSON 这类常见扩展名
     * 不在表里也会被补一遍，反而变成 `page.html.html`。这里只判断「有没有点」，
     * 有扩展名就尊重原文件名。
     */
    private fun withExtension(name: String, mime: String): String {
        val clean = name.trim().ifBlank { "分享文件" }
        if (clean.substringAfterLast('.', "").isNotBlank()) return clean
        val ext = runCatching {
            MimeTypeMap.getSingleton().getExtensionFromMimeType(mime.substringBefore(';'))
        }.getOrNull()
        return if (ext.isNullOrBlank()) clean else "$clean.${ext.lowercase(Locale.US)}"
    }
}
