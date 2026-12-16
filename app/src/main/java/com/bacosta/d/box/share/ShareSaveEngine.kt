package com.bacosta.d.box.share

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.core.content.FileProvider
import com.bacosta.d.box.copyText
import com.bacosta.d.box.core.BoxAgents
import com.bacosta.d.box.core.BoxFiles
import com.bacosta.d.box.core.BoxFormat
import com.bacosta.d.box.core.BoxHttp
import com.bacosta.d.box.core.BoxPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URLDecoder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale

/**
 * 把一次分享落到选定的目录。
 *
 * 关键取舍：
 * - 先写同目录的 `.part` 临时文件，再原子替换；失败不会留下半截文件。
 * - 文件流直接拷贝，不整份读进内存；链接下载同样流式写盘。
 * - 同名策略在落盘前决定，和 Phone Saver 的「覆盖 / 跳过 / 自动改名」一致。
 * - 保存完成后按设置调用 MediaScanner，让相册 / 文件管理器马上看到。
 */
object ShareSaveEngine {

    private val controlChars = Regex("[\\p{Cntrl}]")
    private const val MAX_NAME = 120
    private const val BUFFER = 64 * 1024

    suspend fun save(
        context: Context,
        payload: SharePayload,
        folder: SaveLocation,
        strategy: DuplicateStrategy,
        scanMedia: Boolean,
    ): SaveOutcome = withContext(Dispatchers.IO) {
        val destination = BoxPaths.ensureDir(BoxPaths.canonicalize(folder.path))
            ?: return@withContext SaveOutcome(
                folder = folder,
                saved = emptyList(),
                skipped = emptyList(),
                errors = listOf("建不了目录：${folder.displayPath}"),
            )
        val reserved = mutableSetOf<String>()
        val saved = mutableListOf<SavedFile>()
        val skipped = mutableListOf<SkippedFile>()
        val errors = mutableListOf<String>()

        payload.items.forEach { item ->
            runCatching {
                saveItem(context, item, destination, strategy, reserved, scanMedia)
            }.onSuccess { result ->
                result.file?.let(saved::add)
                result.skipped?.let(skipped::add)
            }.onFailure { error ->
                errors += "${item.name}：${error.shareMessage()}"
            }
        }

        if (payload.items.isEmpty()) {
            runCatching {
                if (payload.downloadUrl != null) {
                    saveUrl(
                        context = context,
                        url = payload.downloadUrl,
                        preferredName = payload.subject,
                        folder = destination,
                        strategy = strategy,
                        reserved = reserved,
                        scanMedia = scanMedia,
                    )
                } else {
                    saveText(
                        context = context,
                        text = payload.text ?: payload.downloadUrl.orEmpty(),
                        subject = payload.subject,
                        folder = destination,
                        strategy = strategy,
                        reserved = reserved,
                        scanMedia = scanMedia,
                    )
                }
            }.onSuccess { result ->
                result.file?.let(saved::add)
                result.skipped?.let(skipped::add)
            }.onFailure { error ->
                errors += error.shareMessage()
            }
        }

        if (saved.isNotEmpty()) {
            ShareSaveStore.markUsed(context, folder)
            ShareSaveStore.addHistory(context, folder, saved)
        }
        SaveOutcome(folder, saved, skipped, errors)
    }

    private data class ItemResult(
        val file: SavedFile? = null,
        val skipped: SkippedFile? = null,
    )

    private fun saveItem(
        context: Context,
        item: ShareItem,
        folder: File,
        strategy: DuplicateStrategy,
        reserved: MutableSet<String>,
        scanMedia: Boolean,
    ): ItemResult {
        val uri = item.uri ?: throw IOException("没有可读取的文件")
        val mime = item.mime.takeIf { it.isNotBlank() && '*' !in it }
            ?: BoxFiles.mimeOf(item.name)
        val decision = decideTarget(folder, item.name, mime, strategy, reserved)
        decision.skipped?.let { return ItemResult(skipped = it) }
        val target = decision.file ?: throw IOException(decision.error ?: "无法确定文件名")

        if (uri.scheme == "file") {
            val source = runCatching { File(uri.path ?: "").canonicalFile }.getOrNull()
            if (source != null && source.absolutePath == target.canonicalFile.absolutePath) {
                throw IOException("不能把文件覆盖到它自己")
            }
        }
        val bytes = copyToFile(context, uri, target)
        reserved += target.name.lowercase(Locale.US)
        if (scanMedia) scan(context, target, mime)
        return ItemResult(
            file = SavedFile(target.name, target.absolutePath, bytes, mime),
        )
    }

    private fun saveText(
        context: Context,
        text: String,
        subject: String?,
        folder: File,
        strategy: DuplicateStrategy,
        reserved: MutableSet<String>,
        scanMedia: Boolean,
    ): ItemResult {
        if (text.isBlank()) throw IOException("没有可保存的文字")
        val raw = subject
            ?.takeIf { it.isNotBlank() && !it.startsWith("http", true) }
            ?.let { BoxFiles.sanitizeName(it, MAX_NAME) }
            ?.let { clean -> clean.substringBeforeLast('.', clean) }
            ?.takeIf { it.isNotBlank() }
            ?: "分享文本-${BoxFormat.timestamp()}"
        val name = cleanName("$raw.txt")
        val decision = decideTarget(folder, name, "text/plain", strategy, reserved)
        decision.skipped?.let { return ItemResult(skipped = it) }
        val target = decision.file ?: throw IOException(decision.error ?: "无法确定文件名")
        val payload = text.toByteArray(Charsets.UTF_8)
        val bytes = writeStream(target) { output ->
            output.write(payload)
            payload.size.toLong()
        }
        reserved += target.name.lowercase(Locale.US)
        if (scanMedia) scan(context, target, "text/plain")
        return ItemResult(
            file = SavedFile(target.name, target.absolutePath, bytes, "text/plain"),
        )
    }

    private fun saveUrl(
        context: Context,
        url: String,
        preferredName: String?,
        folder: File,
        strategy: DuplicateStrategy,
        reserved: MutableSet<String>,
        scanMedia: Boolean,
    ): ItemResult {
        val parsed = runCatching { Uri.parse(url) }.getOrNull()
        if (parsed == null || (parsed.scheme != "http" && parsed.scheme != "https")) {
            throw IOException("只支持 http / https 链接")
        }
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", BoxAgents.CHROME_MOBILE)
            .header("Accept", "*/*")
            .build()
        BoxHttp.withTimeouts(
            connectMs = 20_000,
            readMs = 60_000,
            writeMs = 60_000,
        ).newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("链接返回 HTTP ${response.code}")
            }
            val body = response.body ?: throw IOException("链接没有内容")
            val mime = response.header("Content-Type")
                ?.substringBefore(';')
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: BoxFiles.mimeOf(parsed.lastPathSegment ?: "")
            val fromDisposition = fileNameFromDisposition(
                response.header("Content-Disposition"),
            )
            val fromUrl = BoxFiles.fileNameFromUrl(response.request.url.toString(), "链接文件")
            val base = fromDisposition
                ?: preferredName?.takeIf {
                    it.isNotBlank() && !it.startsWith("http", true) &&
                        it.substringAfterLast('.', "").isNotBlank()
                }?.let { BoxFiles.sanitizeName(it, MAX_NAME) }
                ?: fromUrl
            val name = withExtension(BoxFiles.sanitizeName(base, MAX_NAME), mime, "bin")
            val decision = decideTarget(folder, name, mime, strategy, reserved)
            decision.skipped?.let { return ItemResult(skipped = it) }
            val target = decision.file ?: throw IOException(decision.error ?: "无法确定文件名")
            val bytes = writeStream(target) { output ->
                body.byteStream().use { input ->
                    input.copyTo(output, BUFFER)
                }
            }
            reserved += target.name.lowercase(Locale.US)
            if (scanMedia) scan(context, target, mime)
            return ItemResult(
                file = SavedFile(target.name, target.absolutePath, bytes, mime),
            )
        }
    }

    private data class TargetDecision(
        val file: File? = null,
        val skipped: SkippedFile? = null,
        val error: String? = null,
    )

    private fun decideTarget(
        folder: File,
        rawName: String,
        mime: String,
        strategy: DuplicateStrategy,
        reserved: Set<String>,
    ): TargetDecision {
        val name = cleanName(BoxFiles.sanitizeName(rawName, MAX_NAME))
        var target = File(folder, name)
        val usedInBatch = name.lowercase(Locale.US) in reserved
        if (!usedInBatch && !target.exists()) {
            return TargetDecision(file = target)
        }
        if (usedInBatch) {
            target = uniqueTarget(folder, name, reserved)
            return TargetDecision(file = target)
        }
        return when (strategy) {
            DuplicateStrategy.RENAME -> TargetDecision(file = uniqueTarget(folder, name, reserved))
            DuplicateStrategy.OVERWRITE -> {
                if (target.isDirectory) {
                    TargetDecision(error = "同名目录已存在：$name")
                } else {
                    TargetDecision(file = target)
                }
            }
            DuplicateStrategy.SKIP -> TargetDecision(
                skipped = SkippedFile(name, "同名文件已存在"),
            )
        }
    }

    private fun uniqueTarget(folder: File, name: String, reserved: Set<String>): File {
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var index = 1
        while (index < 10_000) {
            val candidate = "$base ($index)$ext"
            val file = File(folder, candidate)
            if (!file.exists() && candidate.lowercase(Locale.US) !in reserved) return file
            index++
        }
        throw IOException("同名文件太多，换一个目录或先清理一下")
    }

    private fun withExtension(name: String, mime: String, fallbackExt: String): String {
        if (name.substringAfterLast('.', "").isNotBlank()) return name
        val ext = runCatching {
            android.webkit.MimeTypeMap.getSingleton()
                .getExtensionFromMimeType(mime.substringBefore(';'))
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: fallbackExt
        return "$name.$ext"
    }

    private fun cleanName(name: String): String =
        controlChars.replace(name, "")
            .trim()
            .trim('.')
            .ifBlank { "分享文件-${BoxFormat.timestamp()}" }
            .let { limitBytes(it, 180) }

    /**
     * 按 UTF-8 字节数截断，保留扩展名。
     *
     * `/sdcard` 的 FUSE 底层仍是 ext4，单个文件名上限 255 字节；中文一个字
     * 三字节，按「字符数」截断会在长中文标题上直接 ENAMETOOLONG。
     */
    private fun limitBytes(name: String, maxBytes: Int): String {
        if (name.toByteArray(Charsets.UTF_8).size <= maxBytes) return name
        val dot = name.lastIndexOf('.')
        val ext = if (dot > 0 && name.length - dot <= 12) name.substring(dot) else ""
        val base = if (ext.isNotEmpty()) name.substring(0, dot) else name
        val budget = maxBytes - ext.toByteArray(Charsets.UTF_8).size
        val builder = StringBuilder()
        var used = 0
        for (char in base) {
            val size = char.toString().toByteArray(Charsets.UTF_8).size
            if (used + size > budget) break
            builder.append(char)
            used += size
        }
        val trimmed = builder.toString().trim().trim('.')
        return (trimmed.ifBlank { "分享文件" } + ext)
    }

    private fun copyToFile(context: Context, uri: Uri, target: File): Long {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("打不开分享的文件")
        input.use { stream ->
            return writeStream(target) { output ->
                stream.copyTo(output, BUFFER)
            }
        }
    }

    /** 写临时文件并原子替换；返回实际写入字节数。 */
    private fun writeStream(target: File, writer: (BufferedOutputStream) -> Long): Long {
        val parent = target.parentFile ?: throw IOException("目标目录不存在")
        if (!parent.isDirectory && !parent.mkdirs()) {
            throw IOException("建不了目录：${parent.absolutePath}")
        }
        val temp = File(parent, ".${target.name}.${System.nanoTime()}.part")
        var bytes = 0L
        try {
            BufferedOutputStream(FileOutputStream(temp), BUFFER).use { output ->
                bytes = writer(output)
                output.flush()
            }
            if (target.exists() && target.isDirectory) {
                throw IOException("同名目录已存在：${target.name}")
            }
            runCatching {
                Files.move(
                    temp.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }.getOrElse {
                // 少数 fuse / 外置存储不支持 NIO 的原子替换，退回普通流拷贝。
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            return if (bytes > 0) bytes else target.length()
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    private fun scan(context: Context, file: File, mime: String) {
        if (!BoxPaths.isPublicPath(context, file.absolutePath)) return
        runCatching {
            MediaScannerConnection.scanFile(
                context,
                arrayOf(file.absolutePath),
                arrayOf(mime.ifBlank { BoxFiles.mimeOf(file.name) }),
                null,
            )
        }
    }

    private fun fileNameFromDisposition(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val encoded = Regex("""filename\*\s*=\s*(?:UTF-8|utf-8)''([^;]+)""")
            .find(header)?.groupValues?.getOrNull(1)
        if (!encoded.isNullOrBlank()) {
            return runCatching { URLDecoder.decode(encoded, "UTF-8") }.getOrNull()
        }
        val quoted = Regex("""filename\s*=\s*"([^"]+)"""")
            .find(header)?.groupValues?.getOrNull(1)
        if (!quoted.isNullOrBlank()) return quoted
        return Regex("""filename\s*=\s*([^;]+)""")
            .find(header)?.groupValues?.getOrNull(1)?.trim()?.trim('"')
    }

    private fun Throwable.shareMessage(): String =
        message?.takeIf { it.isNotBlank() } ?: this::class.java.simpleName

    // ------------------------------------------------------------ 权限 / 打开

    fun hasStorageAccess(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Environment.isExternalStorageManager()
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return true
        return context.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    fun requestStorageAccess(activity: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val app = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${activity.packageName}"),
            )
            val opened = runCatching { activity.startActivity(app); true }.getOrDefault(false)
            if (!opened) {
                runCatching {
                    activity.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                }
            }
        } else {
            runCatching {
                activity.requestPermissions(
                    arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE),
                    1001,
                )
            }
        }
    }

    /** 打开刚保存的文件；没有应用能接手时退到所在目录，再不行复制路径。 */
    fun openSaved(context: Context, record: SaveRecord): Boolean {
        val file = File(record.path)
        if (!file.exists()) {
            copyText(context, record.path, "文件路径")
            return false
        }
        val mime = record.mime.ifBlank { BoxFiles.mimeOf(file.name) }
        val uri = runCatching {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file,
            )
        }.getOrNull()
        if (uri != null) {
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(intent); true }.getOrDefault(false)) {
                return true
            }
        }
        openFolder(context, file, record.path)
        return true
    }

    private fun openFolder(context: Context, file: File, fallbackPath: String) {
        val folder = file.parentFile
        if (folder == null || !folder.exists()) {
            copyText(context, fallbackPath, "文件路径")
            return
        }
        if (BoxPaths.isPublicPath(context, folder.absolutePath)) {
            val relative = BoxPaths.canonicalize(folder.absolutePath)
                .removePrefix(BoxPaths.PUBLIC_PREFIX)
                .trim('/')
            val uri = DocumentsContract.buildDocumentUri(
                "com.android.externalstorage.documents",
                "primary:$relative",
            )
            val opened = runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, DocumentsContract.Document.MIME_TYPE_DIR)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                true
            }.getOrDefault(false)
            if (opened) return
        }
        copyText(context, fallbackPath, "文件路径")
    }
}
