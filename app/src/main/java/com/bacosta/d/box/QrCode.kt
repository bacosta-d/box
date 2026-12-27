package com.bacosta.d.box

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.bacosta.d.box.core.BoxPaths
import com.bacosta.d.box.core.BoxShell
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 文本 / 链接二维码：只做生成（zxing core，不引入 CameraX / ML Kit）。
 * 保存先按设置里的输出目录走 root 落盘，失败再退回系统相册，和截图套壳同一套做法。
 */
object QrCode {

    fun encode(text: String, size: Int = 720): Bitmap? {
        if (text.isBlank()) return null
        val hints = mapOf(
            EncodeHintType.MARGIN to 2,
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.CHARACTER_SET to "UTF-8",
        )
        val matrix = runCatching {
            QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
        }.getOrNull() ?: return null
        val width = matrix.width
        val height = matrix.height
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val offset = y * width
            for (x in 0 until width) {
                pixels[offset + x] = if (matrix[x, y]) Color.BLACK else Color.WHITE
            }
        }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, width, 0, 0, width, height)
        }
    }

    /** 从图片识别二维码 / 条形码（相册来源）。 */
    fun decode(context: Context, uri: android.net.Uri): String? {
        return runCatching {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                android.graphics.BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
            while (maxSide / sample > 1600) sample *= 2
            val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
            val bitmap = context.contentResolver.openInputStream(uri)?.use {
                android.graphics.BitmapFactory.decodeStream(it, null, opts)
            } ?: return null
            try {
                val pixels = IntArray(bitmap.width * bitmap.height)
                bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                val source = com.google.zxing.RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
                val binarizer = com.google.zxing.common.HybridBinarizer(source)
                com.google.zxing.MultiFormatReader().decode(
                    com.google.zxing.BinaryBitmap(binarizer),
                    mapOf(
                        com.google.zxing.DecodeHintType.TRY_HARDER to true,
                        com.google.zxing.DecodeHintType.CHARACTER_SET to "UTF-8",
                    ),
                ).text
            } finally {
                bitmap.recycle()
            }
        }.getOrNull()
    }

    /** 保存 PNG，返回给提示用的位置说明；失败返回 null。 */
    fun savePng(context: Context, bitmap: Bitmap, dir: String): String? {
        val name = "qr_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.png"
        val tmp = File(context.cacheDir, name)
        val written = runCatching {
            tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }.isSuccess
        if (written) {
            val target = "$dir/$name"
            val out = Root.exec(
                "mkdir -p ${BoxShell.quote(dir)} && cp -f ${BoxShell.quote(tmp.absolutePath)} " +
                    "${BoxShell.quote(target)} && chown 1023:1023 ${BoxShell.quote(target)} && " +
                    "chmod 644 ${BoxShell.quote(target)} && echo OK",
                30_000,
            )
            tmp.delete()
            if (out.lineSequence().any { it.trim() == "OK" }) {
                com.bacosta.d.box.ui.MediaIndexer.scanImage(context, target)
                return BoxPaths.displayPath(target)
            }
        } else {
            tmp.delete()
        }
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/自用工具箱")
            }
            val uri = runCatching {
                context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            }.getOrNull() ?: return null
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri)?.use {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                } ?: false
            }.getOrDefault(false)
            return if (ok) "相册/自用工具箱/$name" else null
        }
        return runCatching {
            val albumDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                "自用工具箱",
            ).apply { mkdirs() }
            val file = File(albumDir, name)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            BoxPaths.displayPath(file.absolutePath)
        }.getOrNull()
    }
}
