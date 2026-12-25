package com.bacosta.d.box.dl

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.bacosta.d.box.copyText
import com.bacosta.d.box.core.BoxPaths
import com.bacosta.d.box.core.BoxFiles
import com.bacosta.d.box.toast
import java.io.File

/**
 * 用注册的 MIME 类型打开完成的下载。
 * 移植自 ADM-COUI 的 `FileOpener.kt`（去掉 I18n 与 PackageInstaller 回落，APK 直接 VIEW
 * 交给系统安装器）。私有文件走 FileProvider；公共文件回查 MediaStore URI，免存储权限。
 */
object FileOpener {

    /** 与写入 MediaStore 时的 MIME 同源，见 [BoxFiles.mimeOf]。 */
    fun mimeOf(fileName: String): String = BoxFiles.mimeOf(fileName)

    /** 已存在下载的 content URI（FileProvider 或 MediaStore），不存在返回 null。 */
    fun uriFor(context: Context, item: DownloadItem): Uri? {
        val file = File(item.path)
        if (!file.exists()) return null
        return if (DownloadDirs.isPublicPath(context, item.path)) {
            // MediaStore 行可能不存在（旧版本写的、pending 残留被清等），
            // 回查失败就回落 FileProvider——box 有 MANAGE_EXTERNAL_STORAGE，
            // 直读公共文件没问题。
            publicUri(context, file)
                ?: runCatching {
                    FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        file,
                    )
                }.getOrNull()
        } else {
            runCatching {
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file,
                )
            }.getOrNull()
        }
    }

    /**
     * 返回是否成功拉起了界面。
     *
     * 未知类型（octet-stream，系统 MimeTypeMap 查不到扩展名）**直接转文件所在
     * 目录**——不先弹 VIEW 选择器：安装器等应用声明接手 octet-stream，
     * 选择器里根本不会有文件管理器（真机实测）。已知名型才走 VIEW，
     * 拉不起再回落目录。
     */
    fun open(context: Context, item: DownloadItem): Boolean {
        if (mimeOf(item.name) == "application/octet-stream") {
            openFolder(context, item)
            return true
        }
        if (item.name.endsWith(".apk", ignoreCase = true)) {
            if (installApk(context, item)) return true
            toast(context, "请在系统设置里允许本应用安装未知应用")
            return true
        }
        val uri = uriFor(context, item) ?: return false
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, mimeOf(item.name))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val opened = runCatching { context.startActivity(intent); true }.getOrDefault(false)
        if (opened) return true
        openFolder(context, item)
        return true
    }

    /**
     * 用 DocumentsUI 的目录 URI 打开文件所在文件夹；打不开（没有文件管理器）
     * 就把文件完整路径复制到剪贴板（copyText 自带 toast）。
     */
    private fun openFolder(context: Context, item: DownloadItem) {
        val file = File(item.path)
        val folder = file.parentFile
        if (folder == null || !folder.exists()) {
            copyText(context, file.absolutePath, "文件路径")
            return
        }
        if (DownloadDirs.isPublicPath(context, item.path)) {
            val relative = BoxPaths.canonicalize(folder.absolutePath)
                .removePrefix(BoxPaths.PUBLIC_PREFIX)
                .trim('/')
            val documentId = "primary:$relative"
            val uri = DocumentsContract.buildDocumentUri(
                "com.android.externalstorage.documents",
                documentId,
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
        copyText(context, file.absolutePath, "文件路径")
    }

    /**
     * 安装 APK：「安装未知应用」没授权时先跳到系统的授权页，授权后回来再点一次即可安装；
     * 已授权则直接调起系统安装界面（PackageInstaller）。
     */
    private fun installApk(context: Context, item: DownloadItem): Boolean {
        val uri = uriFor(context, item) ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val pm = context.packageManager
            if (!pm.canRequestPackageInstalls()) {
                val settings = Intent(
                    android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                return runCatching { context.startActivity(settings); true }.getOrDefault(false)
            }
        }
        // FileProvider / MediaStore 的 content URI 在 targetSdk 30+ 下不能直接给安装器，
        // 用 FileProvider 给的 URI 也常被 MIUI 安装器拒绝，所以统一走 PackageInstaller。
        val session = runCatching {
            val pi = context.packageManager.packageInstaller
            val params = android.content.pm.PackageInstaller.SessionParams(
                android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL,
            )
            params.setRequireUserAction(android.content.pm.PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            val sessionId = pi.createSession(params)
            pi.openSession(sessionId).use { s ->
                context.contentResolver.openInputStream(uri)?.use { input ->
                    s.openWrite("apk", 0, -1).use { output ->
                        input.copyTo(output)
                        s.fsync(output)
                    }
                }
                val done = android.app.PendingIntent.getBroadcast(
                    context,
                    0,
                    Intent("com.bacosta.d.box.INSTALL_DONE").setPackage(context.packageName),
                    android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
                ).intentSender
                val receiver = object : android.content.BroadcastReceiver() {
                    override fun onReceive(ctx: Context, intent: Intent) {
                        runCatching { ctx.unregisterReceiver(this) }
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.registerReceiver(receiver, android.content.IntentFilter("com.bacosta.d.box.INSTALL_DONE"),
                        Context.RECEIVER_NOT_EXPORTED)
                } else {
                    context.registerReceiver(receiver, android.content.IntentFilter("com.bacosta.d.box.INSTALL_DONE"))
                }
                s.commit(done)
            }
            true
        }.getOrDefault(false)
        if (session) return true
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent); true }.getOrDefault(false)
    }

    private fun publicUri(context: Context, file: File): Uri? {
        val name = file.name
        val parent = BoxPaths.canonicalize(file.parentFile?.absolutePath ?: return null)
        val relative = parent.removePrefix(BoxPaths.PUBLIC_PREFIX).trim('/') + "/"
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Files.getContentUri("external")
        }
        val projection = arrayOf(MediaStore.MediaColumns._ID)
        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?"
        } else {
            "${MediaStore.MediaColumns.DATA}=?"
        }
        val args = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf(name, relative)
        } else {
            arrayOf(file.absolutePath)
        }
        return runCatching {
            context.contentResolver.query(collection, projection, selection, args, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    ContentUris.withAppendedId(collection, cursor.getLong(0))
                } else {
                    null
                }
            }
        }.getOrNull()
    }
}
