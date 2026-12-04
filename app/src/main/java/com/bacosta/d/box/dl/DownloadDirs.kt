package com.bacosta.d.box.dl

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import java.io.File

/**
 * 下载落盘目录解析。移植自 ADM-COUI 的 `DownloadDirs`，简化为 box 的约定：
 *
 * - 默认落在统一产物目录 `/sdcard/Download/box/dl/`（[BoxDirs.boxDl]）；
 * - 解析直链的子分类（cloud / video）作为默认子目录传入；
 * - 目标是公共目录时通过 MediaStore 发布（见 [MediaStoreSink]），
 *   应用私有目录直接写。
 */
object DownloadDirs {

    private const val PUBLIC_PREFIX = "/storage/emulated/0/"

    /** App 专属外部存储根（`Android/data/<pkg>/files`）。 */
    fun appRoot(context: Context): File =
        context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.parentFile
            ?: context.filesDir

    /** box 统一下载目录（公共下载/box/dl）。
     *
     * ★ 必须用 `/storage/emulated/0` 的规范路径，不能用 `/sdcard`：
     *   `File.absolutePath` 不解析符号链接，`/sdcard/...` 传给 MediaStoreSink
     *   后 removePrefix("/storage/emulated/0") 不生效，RELATIVE_PATH 会变成
     *   非法的 "sdcard/…"，MediaStore 行建不起来，之后 FileOpener 就查不到。
     */
    fun boxDl(subDir: String = ""): String {
        val base = "/storage/emulated/0/Download/box/dl"
        return if (subDir.isBlank()) base else "$base/${subDir.trim('/')}"
    }

    /** 默认下载目录。 */
    fun default(context: Context): String = boxDl() + "/"

    private fun ensureDir(file: File): Boolean =
        file.isDirectory || runCatching { file.mkdirs() || file.isDirectory }.getOrDefault(false)

    /** 当前生效的下载目录（绝对路径，带尾斜杠，已创建）。 */
    fun current(context: Context, subDir: String = ""): String {
        val base = if (subDir.isBlank()) boxDl() else boxDl(subDir)
        val file = File(base)
        if (ensureDir(file)) return base.trimEnd('/') + "/"
        val fallback = default(context)
        ensureDir(File(fallback))
        return fallback
    }

    fun isPublicPath(context: Context, path: String): Boolean =
        runCatching {
            if (!path.startsWith(PUBLIC_PREFIX)) {
                val first = path.trimStart('/').substringBefore('/')
                return first in MediaStoreSink.PUBLIC_FOLDERS.map { it.first }
            }
            val appPath = appRoot(context).absolutePath
            !path.startsWith(appPath)
        }.getOrDefault(false)

    /** 存储的目录值转成新任务的绝对文件路径。 */
    fun resolvePath(context: Context, folder: String, fileName: String): String {
        val base = if (folder.startsWith("/")) folder else default(context)
        return File(base.trimEnd('/'), fileName).absolutePath
    }

    /** 引擎是否需要旧的写存储权限（box 的 minSdk ≥ 26，Q 以下才要）。 */
    fun needsLegacyPermission(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
}
