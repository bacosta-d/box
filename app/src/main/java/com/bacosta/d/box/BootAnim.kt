package com.bacosta.d.box

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Movie
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 开机动画生成：Elaina-Liv/bootanim-maker 的 Android 原生移植。
 *
 * 产物与上游一致：
 *  - bootanimation.zip：desc.txt + part0/frame_00001.png|jpg，全部 STORED（Android 的
 *    bootanimation 用 mmap 读 zip，压缩条目会读不出来）。
 *  - Magisk / KernelSU 模块 zip：module.prop + META-INF 安装脚本 + 一条挂载路径下的
 *    bootanimation.zip（模块根目录映射到 /）。
 *
 * 素材到帧：网页用 canvas + ImageDecoder / video seek，这里换成 MediaMetadataRetriever（视频）、
 * android.graphics.Movie（GIF）、BitmapFactory（图片序列）。缩放语义与上游一致：铺满 = 等比放大
 * 居中裁切；完整 = 等比缩小补黑边；原尺寸 = 按缩放百分比居中摆放后可再加偏移。
 */
object BootAnimMaker {

    const val MAX_FRAMES = 1200

    // 文件名 / 描述文本的清洗规则：每次导出都要用，正则静态化只编译一次。
    private val ILLEGAL_NAME_CHARS = Regex("[\\\\/:*?\"<>|\\s]+")
    private val MULTI_LINE = Regex("\\s*[\\r\\n]+\\s*")
    private val LINE_BREAK = Regex("\\r?\\n")
    private val WHITESPACE = Regex("\\s+")

    /** 模块 ID 只允许小写字母开头的短标识。 */
    private val MODULE_ID = Regex("^[a-z][a-z0-9._-]{0,63}$")

    /** 统一输出路径下的开机动画目录（根目录在设置里改）。 */
    fun exportDir(root: String): String = com.bacosta.d.box.core.BoxPaths.canonicalize(root).trimEnd('/') + "/bootanim"

    enum class Fit(val label: String) {
        COVER("铺满裁切"),
        CONTAIN("完整显示"),
        NATIVE("原尺寸"),
    }

    enum class Kind(val label: String) {
        VIDEO("视频"),
        GIF("GIF 动图"),
        IMAGES("图片序列"),
    }

    data class Source(val kind: Kind, val uris: List<Uri>)

    data class Spec(
        val width: Int = 1080,
        val height: Int = 2400,
        val fps: Int = 10,
        val jpeg: Boolean = false,
        val quality: Int = 92,
        val fit: Fit = Fit.COVER,
        val scalePercent: Int = 100,
        val offsetX: Int = 0,
        val offsetY: Int = 0,
        val partType: String = "p",
        val loopCount: Int = 0,
        val pause: Int = 0,
        val showProgress: Boolean = false,
    )

    data class Module(
        val id: String = "box_bootanim",
        val name: String = "Box 开机动画",
        val version: String = "1.0",
        val versionCode: Int = 1,
        val author: String = "",
        val description: String = "",
    )

    data class Probe(
        val label: String,
        val durationMs: Long = 0,
        val width: Int = 0,
        val height: Int = 0,
        val count: Int = 0,
    )

    data class MountOption(val key: String, val label: String, val moduleRel: String) {
        val realPath: String get() = "/" + moduleRel
        val dir: String get() = realPath.substringBeforeLast('/')
    }

    /** 生成结果：只有 bootanimation.zip，模块交给「写入模块」页。 */
    data class Built(
        val bootFile: File,
        val frames: Int,
        val size: Long,
        val verify: String,
    )

    /** 本地 bootanimation.zip 的结构信息。 */
    data class BootInfo(
        val width: Int,
        val height: Int,
        val fps: Int,
        val frames: Int,
        val allStored: Boolean,
        val playLine: String,
    ) {
        val label: String
            get() = "$width×$height · $fps fps · $frames 帧" + if (allStored) "" else " · 含压缩条目"
    }

    /** 打包好的模块 zip。 */
    data class Packed(
        val moduleFile: File,
        val size: Long,
        val verify: String,
        val info: BootInfo,
        val mount: MountOption,
    )

    val mounts = listOf(
        MountOption("product", "product · 多数新机型", "system/product/media/bootanimation.zip"),
        MountOption("system", "system · AOSP / 老机型", "system/media/bootanimation.zip"),
        MountOption("my_product", "my_product · 一加 / OPPO", "my_product/media/bootanimation.zip"),
        MountOption("system_ext", "system_ext", "system_ext/media/bootanimation.zip"),
        MountOption("oem", "oem", "oem/media/bootanimation.zip"),
    )

    /** META-INF/com/google/android/update-binary（取自上游 module-template.js）。 */
    private const val UPDATE_BINARY_B64 = "IyEvc2Jpbi9zaAoKIyMjIyMjIyMjIyMjIyMjIyMKIyBJbml0aWFsaXphdGlvbgojIyMjIyMjIyMjIyMjIyMjIwoKdW1hc2sgMDIyCgojIGVjaG8gYmVmb3JlIGxvYWRpbmcgdXRpbF9mdW5jdGlvbnMKdWlfcHJpbnQoKSB7IGVjaG8gIiQxIjsgfQoKcmVxdWlyZV9uZXdfbWFnaXNrKCkgewogIHVpX3ByaW50ICIqKioqKioqKioqKioqKioqKioqKioqKioqKioqKioqIgogIHVpX3ByaW50ICIgUGxlYXNlIGluc3RhbGwgTWFnaXNrIHYyMC40KyEgIgogIHVpX3ByaW50ICIqKioqKioqKioqKioqKioqKioqKioqKioqKioqKioqIgogIGV4aXQgMQp9CgojIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjCiMgTG9hZCB1dGlsX2Z1bmN0aW9ucy5zaAojIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjCgpPVVRGRD0kMgpaSVBGSUxFPSQzCgptb3VudCAvZGF0YSAyPi9kZXYvbnVsbAoKWyAtZiAvZGF0YS9hZGIvbWFnaXNrL3V0aWxfZnVuY3Rpb25zLnNoIF0gfHwgcmVxdWlyZV9uZXdfbWFnaXNrCi4gL2RhdGEvYWRiL21hZ2lzay91dGlsX2Z1bmN0aW9ucy5zaApbICRNQUdJU0tfVkVSX0NPREUgLWx0IDIwNDAwIF0gJiYgcmVxdWlyZV9uZXdfbWFnaXNrCgppbnN0YWxsX21vZHVsZQpleGl0IDAK"

    // ---------------------------------------------------------------- desc / 命名

    fun desc(spec: Spec): String =
        "${spec.width} ${spec.height} ${spec.fps}${if (spec.showProgress) " 1" else ""}\r\n" +
            "${spec.partType} ${spec.loopCount} ${spec.pause} part0\r\n"

    fun frameExt(spec: Spec): String = if (spec.jpeg) "jpg" else "png"

    private fun frameName(index: Int, spec: Spec): String =
        "part0/frame_" + String.format(Locale.US, "%05d", index) + "." + frameExt(spec)

    fun moduleFileName(module: Module, width: Int, height: Int, fps: Int): String {
        val parts = listOf(
            module.name.ifBlank { "Bootanim" },
            module.version.ifBlank { "1.0" },
            "${width}x${height}",
            "${fps}fps",
        )
        return parts.joinToString("_")
            .replace(ILLEGAL_NAME_CHARS, "_")
            .trim('_')
            .ifBlank { "bootanim" } + ".zip"
    }

    fun moduleProp(module: Module, info: BootInfo, mount: MountOption): String {
        val desc = module.description.trim()
            .replace(MULTI_LINE, " ")
            .ifBlank {
                "由 box 开机动画工具生成：${info.frames} 帧 ${info.width}x${info.height} " +
                    "${info.fps}fps 启动动画，覆盖 ${mount.dir}"
            }
        return buildString {
            append("id=").append(module.id).append('\n')
            append("name=").append(module.name).append('\n')
            append("version=").append(module.version).append('\n')
            append("versionCode=").append(module.versionCode).append('\n')
            append("author=").append(module.author).append('\n')
            append("description=").append(desc).append('\n')
        }
    }

    // ---------------------------------------------------------------- 素材探测

    fun displayName(context: Context, uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "素材"

    fun probe(context: Context, source: Source): Probe = when (source.kind) {
        Kind.VIDEO -> probeVideo(context, source.uris.first())
        Kind.GIF -> probeGif(context, source.uris.first())
        Kind.IMAGES -> Probe(
            label = "${source.uris.size} 张图片 · ${displayName(context, source.uris.first())}",
            count = source.uris.size,
        )
    }

    private fun probeVideo(context: Context, uri: Uri): Probe {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, uri)
            val duration = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            var width = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            var height = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            val rotation = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            if (rotation == 90 || rotation == 270) {
                val swap = width; width = height; height = swap
            }
            return Probe(displayName(context, uri), duration, width, height)
        } finally {
            runCatching { mmr.release() }
        }
    }

    @Suppress("DEPRECATION")
    private fun probeGif(context: Context, uri: Uri): Probe {
        val movie = decodeMovie(context, uri)
        val duration = movie.duration().takeIf { it > 0 }
            ?: throw IOException("这个 GIF 读不到时长（可能只有一帧）")
        return Probe(displayName(context, uri), duration.toLong(), movie.width(), movie.height())
    }

    @Suppress("DEPRECATION")
    private fun decodeMovie(context: Context, uri: Uri): Movie {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IOException("读不到文件：${displayName(context, uri)}")
        return Movie.decodeByteArray(bytes, 0, bytes.size)
            ?: throw IOException("这个 GIF 解不开：${displayName(context, uri)}")
    }

    /** 帧数 = 时长 × FPS（图片序列等于张数），和上游一致。 */
    fun plannedFrames(probe: Probe, spec: Spec, kind: Kind): Int =
        if (kind == Kind.IMAGES) {
            probe.count
        } else {
            max(1, (probe.durationMs / 1000.0 * spec.fps).roundToInt())
        }

    // ---------------------------------------------------------------- 成品首帧预览

    fun previewFrame(context: Context, source: Source, spec: Spec): Bitmap {
        val target = Bitmap.createBitmap(spec.width, spec.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(target)
        canvas.drawColor(Color.BLACK)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG or Paint.ANTI_ALIAS_FLAG)
        when (source.kind) {
            Kind.VIDEO -> {
                val mmr = MediaMetadataRetriever()
                try {
                    mmr.setDataSource(context, source.uris.first())
                    val frame = mmr.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST)
                        ?: throw IOException("取不到首帧")
                    drawInto(canvas, paint, frame, spec)
                    frame.recycle()
                } finally {
                    runCatching { mmr.release() }
                }
            }
            Kind.GIF -> {
                val movie = decodeMovie(context, source.uris.first())
                movie.setTime(0)
                drawMovieInto(canvas, movie, spec)
            }
            Kind.IMAGES -> {
                val uri = source.uris.sortedWith(naturalOrder(context)).first()
                val frame = decodeImage(context, uri)
                drawInto(canvas, paint, frame, spec)
                frame.recycle()
            }
        }
        return target
    }

    // ---------------------------------------------------------------- 主流程

    fun buildBoot(
        context: Context,
        source: Source,
        spec: Spec,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): Built {
        if (spec.width !in 16..4320 || spec.height !in 16..4320) throw IOException("分辨率需在 16–4320 之间")
        if (spec.fps !in 1..30) throw IOException("FPS 需在 1–30 之间")
        if (spec.loopCount !in 0..9999) throw IOException("播放遍数需在 0–9999 之间")
        if (spec.pause !in 0..999) throw IOException("循环间停顿需在 0–999 之间")

        val probe = probe(context, source)
        val total = plannedFrames(probe, spec, source.kind)
        if (total <= 0) throw IOException("素材里没有可用的帧")
        if (total > MAX_FRAMES) {
            throw IOException(
                "按 ${spec.fps} FPS 需要 $total 帧，超过上限 $MAX_FRAMES 帧（体积会失控）；请降低 FPS 或裁短素材",
            )
        }

        onProgress(0.02f, "准备素材（$total 帧）")
        val work = File(context.cacheDir, "bootanim-work").apply {
            deleteRecursively()
            mkdirs()
        }
        val boot = File(work, "bootanimation.zip")
        val frame = Bitmap.createBitmap(spec.width, spec.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(frame)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG or Paint.ANTI_ALIAS_FLAG)
        var written = 0

        try {
            FileOutputStream(boot).use { fos ->
                ZipOutputStream(BufferedOutputStream(fos, 1 shl 20)).use { zip ->
                    putStored(zip, "desc.txt", desc(spec).toByteArray(Charsets.UTF_8))
                    putStored(zip, "part0/", ByteArray(0))
                    eachFrame(context, source, spec, total) { index, src ->
                        canvas.drawColor(Color.BLACK)
                        drawInto(canvas, paint, src, spec)
                        putStored(zip, frameName(index + 1, spec), compress(frame, spec))
                        written++
                        onProgress(0.03f + 0.82f * written / total, "写入第 $written / $total 帧")
                    }
                }
            }
        } finally {
            frame.recycle()
        }
        if (written == 0) throw IOException("没有取到任何帧")

        onProgress(0.9f, "校验 bootanimation.zip")
        val bootVerify = verifyBoot(boot, spec, written)

        onProgress(1f, "完成")
        return Built(bootFile = boot, frames = written, size = boot.length(), verify = bootVerify)
    }

    /** 逐帧产出：sink 拿到的 Bitmap 由调用方使用，方法返回后即可回收。 */
    private fun eachFrame(
        context: Context,
        source: Source,
        spec: Spec,
        total: Int,
        sink: (Int, Bitmap) -> Unit,
    ) {
        when (source.kind) {
            Kind.VIDEO -> videoFrames(context, source, spec, total, sink)
            Kind.GIF -> gifFrames(context, source, spec, total, sink)
            Kind.IMAGES -> imageFrames(context, source, sink)
        }
    }

    private fun videoFrames(
        context: Context,
        source: Source,
        spec: Spec,
        total: Int,
        sink: (Int, Bitmap) -> Unit,
    ) {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, source.uris.first())
            for (i in 0 until total) {
                val timeUs = i * 1_000_000L / spec.fps
                val frame = mmr.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST) ?: continue
                try {
                    sink(i, frame)
                } finally {
                    frame.recycle()
                }
            }
        } finally {
            runCatching { mmr.release() }
        }
    }

    @Suppress("DEPRECATION")
    private fun gifFrames(
        context: Context,
        source: Source,
        spec: Spec,
        total: Int,
        sink: (Int, Bitmap) -> Unit,
    ) {
        val movie = decodeMovie(context, source.uris.first())
        val duration = movie.duration().takeIf { it > 0 }
            ?: throw IOException("这个 GIF 读不到时长")
        val src = Bitmap.createBitmap(
            max(1, movie.width()),
            max(1, movie.height()),
            Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(src)
        try {
            for (i in 0 until total) {
                val t = (i * 1000L / spec.fps) % duration
                movie.setTime(t.toInt())
                canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                movie.draw(canvas, 0f, 0f)
                sink(i, src)
            }
        } finally {
            src.recycle()
        }
    }

    private fun imageFrames(context: Context, source: Source, sink: (Int, Bitmap) -> Unit) {
        val ordered = source.uris.sortedWith(naturalOrder(context))
        ordered.forEachIndexed { index, uri ->
            val bitmap = decodeImage(context, uri)
            try {
                sink(index, bitmap)
            } finally {
                bitmap.recycle()
            }
        }
    }

    /** 文件名自然排序：00/01、1/2/10、frame_9/frame_10 都符合直觉。 */
    private fun naturalOrder(context: Context): Comparator<Uri> = Comparator { a, b ->
        naturalCompare(displayName(context, a), displayName(context, b))
    }

    private fun naturalCompare(a: String, b: String): Int {
        val token = Regex("\\d+|\\D+")
        val left = token.findAll(a).map { it.value }.toList()
        val right = token.findAll(b).map { it.value }.toList()
        for (i in 0 until min(left.size, right.size)) {
            val x = left[i]
            val y = right[i]
            val nx = x.toLongOrNull()
            val ny = y.toLongOrNull()
            val cmp = if (nx != null && ny != null) nx.compareTo(ny) else x.compareTo(y)
            if (cmp != 0) return cmp
        }
        return left.size.compareTo(right.size)
    }

    private fun decodeImage(context: Context, uri: Uri): Bitmap =
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            ?: throw IOException("读不到图片：${displayName(context, uri)}")

    private fun drawInto(canvas: Canvas, paint: Paint, src: Bitmap, spec: Spec) {
        val w = spec.width.toFloat()
        val h = spec.height.toFloat()
        val sw = src.width.toFloat()
        val sh = src.height.toFloat()
        if (sw <= 0f || sh <= 0f) return
        val scale = when (spec.fit) {
            Fit.CONTAIN -> min(w / sw, h / sh)
            Fit.COVER -> max(w / sw, h / sh)
            Fit.NATIVE -> spec.scalePercent.coerceIn(1, 1000) / 100f
        }
        val dw = sw * scale
        val dh = sh * scale
        val offsetX = if (spec.fit == Fit.NATIVE) spec.offsetX.toFloat() else 0f
        val offsetY = if (spec.fit == Fit.NATIVE) spec.offsetY.toFloat() else 0f
        val left = (w - dw) / 2f + offsetX
        val top = (h - dh) / 2f + offsetY
        canvas.drawBitmap(src, Rect(0, 0, src.width, src.height), RectF(left, top, left + dw, top + dh), paint)
    }

    @Suppress("DEPRECATION")
    private fun drawMovieInto(canvas: Canvas, movie: Movie, spec: Spec) {
        val w = spec.width.toFloat()
        val h = spec.height.toFloat()
        val sw = max(1, movie.width()).toFloat()
        val sh = max(1, movie.height()).toFloat()
        val scale = when (spec.fit) {
            Fit.CONTAIN -> min(w / sw, h / sh)
            Fit.COVER -> max(w / sw, h / sh)
            Fit.NATIVE -> spec.scalePercent.coerceIn(1, 1000) / 100f
        }
        val dw = sw * scale
        val dh = sh * scale
        val left = (w - dw) / 2f + if (spec.fit == Fit.NATIVE) spec.offsetX.toFloat() else 0f
        val top = (h - dh) / 2f + if (spec.fit == Fit.NATIVE) spec.offsetY.toFloat() else 0f
        canvas.save()
        canvas.translate(left, top)
        canvas.scale(scale, scale)
        movie.draw(canvas, 0f, 0f)
        canvas.restore()
    }

    private fun compress(bitmap: Bitmap, spec: Spec): ByteArray {
        val out = ByteArrayOutputStream(1 shl 19)
        if (spec.jpeg) {
            bitmap.compress(Bitmap.CompressFormat.JPEG, spec.quality.coerceIn(30, 100), out)
        } else {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return out.toByteArray()
    }

    // ---------------------------------------------------------------- zip 写入

    private fun putStored(zip: ZipOutputStream, name: String, bytes: ByteArray) {
        val crc = CRC32().apply { update(bytes) }
        val entry = ZipEntry(name).apply {
            method = ZipEntry.STORED
            size = bytes.size.toLong()
            compressedSize = bytes.size.toLong()
            this.crc = crc.value
        }
        zip.putNextEntry(entry)
        zip.write(bytes)
        zip.closeEntry()
    }

    private fun putStoredFile(zip: ZipOutputStream, name: String, file: File) {
        val crc = CRC32()
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                crc.update(buffer, 0, read)
            }
        }
        val entry = ZipEntry(name).apply {
            method = ZipEntry.STORED
            size = file.length()
            compressedSize = file.length()
            this.crc = crc.value
        }
        zip.putNextEntry(entry)
        file.inputStream().buffered().use { it.copyTo(zip, 1 shl 16) }
        zip.closeEntry()
    }

    private fun buildModuleZip(
        out: File,
        boot: File,
        module: Module,
        info: BootInfo,
        mount: MountOption,
    ) {
        FileOutputStream(out).use { fos ->
            ZipOutputStream(BufferedOutputStream(fos, 1 shl 16)).use { zip ->
                putStored(
                    zip,
                    "META-INF/com/google/android/update-binary",
                    Base64.decode(UPDATE_BINARY_B64, Base64.DEFAULT),
                )
                putStored(zip, "META-INF/com/google/android/updater-script", "#MAGISK".toByteArray())
                putStored(zip, "module.prop", moduleProp(module, info, mount).toByteArray(Charsets.UTF_8))
                putStoredFile(zip, mount.moduleRel, boot)
            }
        }
    }

    // ---------------------------------------------------------------- 自校验

    private fun verifyBoot(boot: File, spec: Spec, frames: Int): String = runCatching {
        ZipFile(boot).use { zip ->
            val descEntry = zip.getEntry("desc.txt") ?: return@use "异常：缺少 desc.txt"
            val descText = zip.getInputStream(descEntry).use { it.readBytes().toString(Charsets.UTF_8) }
            if (descText != desc(spec)) return@use "异常：desc.txt 与预期不一致"
            var count = 0
            var compressed = 0
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (!entry.name.startsWith("part0/frame_")) continue
                count++
                if (entry.method != ZipEntry.STORED) compressed++
            }
            when {
                count != frames -> "异常：帧数 $count ≠ $frames"
                compressed > 0 -> "异常：$compressed 个帧被压缩了"
                else -> "通过：$count 帧全部 STORE · desc.txt 逐字节一致"
            }
        }
    }.getOrElse { "自检失败：${it.message}" }

    private fun verifyModule(moduleFile: File, mount: MountOption): String = runCatching {
        ZipFile(moduleFile).use { zip ->
            val missing = ArrayList<String>()
            listOf("module.prop", "META-INF/com/google/android/update-binary", mount.moduleRel)
                .forEach { if (zip.getEntry(it) == null) missing.add(it) }
            if (missing.isEmpty()) {
                "通过：module.prop + 安装脚本 + ${mount.moduleRel}"
            } else {
                "缺少 ${missing.joinToString(", ")}"
            }
        }
    }.getOrElse { "自检失败：${it.message}" }

    // ---------------------------------------------------------------- 外来 zip

    /** 读本地 bootanimation.zip：解析 desc.txt 的头两行，统计 part0 帧数与是否全 STORE。 */
    fun inspectBoot(file: File): BootInfo {
        if (!file.isFile || file.length() == 0L) throw IOException("文件不存在或为空")
        return runCatching {
            ZipFile(file).use { zip ->
                val descEntry = zip.getEntry("desc.txt")
                    ?: throw IOException("这不是 bootanimation.zip：缺少 desc.txt")
                val text = zip.getInputStream(descEntry).use { it.readBytes().toString(Charsets.UTF_8) }
                val lines = text.split(LINE_BREAK).map { it.trim() }.filter { it.isNotEmpty() }
                val head = lines.firstOrNull()?.split(WHITESPACE) ?: throw IOException("desc.txt 是空的")
                val width = head.getOrNull(0)?.toIntOrNull() ?: throw IOException("desc.txt 第一行缺宽度")
                val height = head.getOrNull(1)?.toIntOrNull() ?: throw IOException("desc.txt 第一行缺高度")
                val fps = head.getOrNull(2)?.toIntOrNull() ?: throw IOException("desc.txt 第一行缺 FPS")
                var frames = 0
                var compressed = 0
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory || !entry.name.startsWith("part0/")) continue
                    frames++
                    if (entry.method != ZipEntry.STORED) compressed++
                }
                if (frames == 0) throw IOException("part0 里没有帧图片")
                BootInfo(
                    width = width,
                    height = height,
                    fps = fps,
                    frames = frames,
                    allStored = compressed == 0,
                    playLine = lines.getOrNull(1) ?: "p 0 0 part0",
                )
            }
        }.getOrElse { error ->
            if (error is IOException) throw error
            throw IOException("读不了这个 zip：${error.message ?: error}")
        }
    }

    /** 把任意本地 bootanimation.zip 包成模块 zip（帧仍然 STORE，路径按所选挂载点）。 */
    fun packModule(
        context: Context,
        bootFile: File,
        module: Module,
        mount: MountOption,
    ): Packed {
        if (!MODULE_ID.matches(module.id)) {
            throw IOException("模块 ID 需以小写字母开头，只能含小写字母 / 数字 / . _ -，最长 64 位")
        }
        if (module.name.isBlank()) throw IOException("模块显示名称不能为空")
        if (module.version.isBlank()) throw IOException("版本号不能为空")
        if (module.versionCode < 1) throw IOException("versionCode 需为 1–2147483647 的整数")
        val info = inspectBoot(bootFile)
        val work = File(context.cacheDir, "bootanim-module-work").apply {
            deleteRecursively()
            mkdirs()
        }
        val out = File(work, moduleFileName(module, info.width, info.height, info.fps))
        buildModuleZip(out, bootFile, module, info, mount)
        return Packed(
            moduleFile = out,
            size = out.length(),
            verify = verifyModule(out, mount),
            info = info,
            mount = mount,
        )
    }

    // ---------------------------------------------------------------- 落盘 / 安装

    fun humanSize(bytes: Long): String = when {
        bytes >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", bytes / 1073741824.0)
        bytes >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
        bytes >= 1024 -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }

    /** 复制到公共目录（root 写文件系统，chown 1023 让相册 / 文件管理器可见）。 */
    fun publish(files: List<File>, destDir: String): String {
        if (files.isEmpty()) return ""
        val script = buildString {
            append("mkdir -p ").append(quote(destDir)).append(" && ")
            files.forEach { file ->
                append("cp -f ").append(quote(file.absolutePath)).append(' ')
                    .append(quote("$destDir/${file.name}")).append(" && ")
            }
            files.forEach { file ->
                val target = quote("$destDir/${file.name}")
                append("chown 1023:1023 ").append(target).append(" && chmod 644 ").append(target).append(" && ")
            }
            append("echo OK")
        }
        val out = Root.exec(script, 300_000)
        val ok = out.lineSequence().any { it.trim() == "OK" }
        if (!ok) {
            throw IOException(
                "写入 $destDir 失败：" + (Root.lastError ?: out.trim().take(200).ifBlank { "root 未授权" }),
            )
        }
        return destDir
    }

    /** 把模块 zip 解到 /data/adb/modules/<id>，Magisk / KernelSU 重启后生效。 */
    fun installModule(context: Context, moduleFile: File, id: String): String {
        val tmp = File(context.cacheDir, "bootanim-module").apply {
            deleteRecursively()
            mkdirs()
        }
        ZipFile(moduleFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val target = File(tmp, entry.name)
                if (entry.isDirectory) {
                    target.mkdirs()
                    continue
                }
                target.parentFile?.mkdirs()
                zip.getInputStream(entry).use { input ->
                    FileOutputStream(target).use { output -> input.copyTo(output, 1 shl 16) }
                }
            }
        }
        val dest = "/data/adb/modules/$id"
        val out = Root.exec(
            "rm -rf ${quote(dest)} && mkdir -p ${quote(dest)} && " +
                "cp -rf ${quote("${tmp.absolutePath}/.")} ${quote("$dest/")} && " +
                "chmod -R 755 ${quote(dest)} && " +
                // /data/adb 下新建的文件默认是 adb_data_file 标签，surfaceflinger 读不了，
                // 开机时会回退成 Android 默认动画；这里统一改成 system_file。
                "(chcon -R u:object_r:system_file:s0 ${quote("$dest/system")} 2>/dev/null || true) && " +
                "ls ${quote(dest)}",
            120_000,
        )
        if (!out.contains("module.prop")) {
            throw IOException("安装失败：" + (Root.lastError ?: out.trim().take(200).ifBlank { "root 未授权" }))
        }
        tmp.deleteRecursively()
        return dest
    }

    /** HyperOS / MIUI 主题开机动画目录，系统会优先读这里。 */
    const val THEME_BOOTS_DIR = "/data/system/theme/boots"

    /**
     * 把 zip 放进 HyperOS 的主题开机动画目录。
     * 目录与文件沿用 theme 目录的属主和 theme_data_file 标签，重启后由系统读取。
     */
    fun installThemeAnimation(bootFile: File): String {
        val dir = THEME_BOOTS_DIR
        val target = "$dir/bootanimation.zip"
        val out = Root.exec(
            "mkdir -p " + quote(dir) + " && " +
                "cp -f " + quote(bootFile.absolutePath) + " " + quote(target) + " && " +
                "( owner=\$(stat -c '%u:%g' /data/system/theme 2>/dev/null); " +
                "if [ -n \"\$owner\" ]; then chown \"\$owner\" " + quote(dir) + " " + quote(target) + "; fi ) && " +
                "chmod 775 " + quote(dir) + " && chmod 644 " + quote(target) + " && " +
                "(chcon u:object_r:theme_data_file:s0 " + quote(dir) + " " + quote(target) + " 2>/dev/null || true) && " +
                "echo BOX_OK",
            120_000,
        )
        if (!out.contains("BOX_OK")) {
            throw IOException("写入失败：" + (Root.lastError ?: out.trim().take(200).ifBlank { "root 未授权" }))
        }
        return target
    }

    /** 本机真实存在的 bootanimation.zip（root 探测，避免 File 权限误判）。 */
    fun detectMountKeys(): Set<String> {
        val script = mounts.joinToString(" ; ") { option -> "[ -f ${option.realPath} ] && echo ${option.key}" }
        val out = Root.exec(script, 20_000)
        return out.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    private fun quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
