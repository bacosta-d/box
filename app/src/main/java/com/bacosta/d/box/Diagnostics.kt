package com.bacosta.d.box

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import com.bacosta.d.box.core.BoxFormat
import com.bacosta.d.box.core.BoxShell
import com.bacosta.d.box.dl.DownloadStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 脱敏诊断包：只包含版本、设备和功能状态，不读取登录、解析或数据源配置。 */
object Diagnostics {
    suspend fun create(context: Context): File = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val version = runCatching {
            val info = app.packageManager.getPackageInfo(app.packageName, 0)
            "${info.versionName.orEmpty()} (${info.versionCode})"
        }.getOrDefault("未知")
        val root = runCatching { BoxShell.checkRoot(3_000).isRoot }.getOrDefault(false)
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val out = File(app.cacheDir, "diagnostics/box-$stamp.txt").apply {
            parentFile?.mkdirs()
            writeText(
                buildString {
                    appendLine("box diagnostics")
                    appendLine("time=${Date()}")
                    appendLine("version=$version")
                    appendLine("android=${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT})")
                    appendLine("device=${Build.MANUFACTURER} ${Build.MODEL}")
                    appendLine("root=$root")
                    appendLine("cache=${BoxFormat.bytes(BoxCacheManager.totalBytes(app))}")
                    appendLine("downloads=${DownloadDiagnostics.summary(app)}")
                    appendLine("crashLogs=${runCatching { CrashLogs.list().size }.getOrDefault(-1)}")
                    appendLine()
                    appendLine("privacy=已脱敏：不包含登录信息、解析参数、数据源配置、Cookie 或请求头")
                },
            )
        }
        out
    }

    fun share(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "分享诊断包"))
    }
}

object DownloadDiagnostics {
    fun summary(context: Context): String {
        return runCatching {
            DownloadStore.init(context)
            val items = DownloadStore.items.value
            val active = items.count { it.status.name == "Downloading" || it.status.name == "Queued" }
            val failed = items.count { it.status.name == "Error" }
            "total=${items.size}, active=$active, failed=$failed"
        }.getOrDefault("unavailable")
    }
}
