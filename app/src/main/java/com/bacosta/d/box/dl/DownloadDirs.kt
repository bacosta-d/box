package com.bacosta.d.box.dl

import android.content.Context
import android.os.Build
import android.os.Environment
import com.bacosta.d.box.core.BoxPaths
import java.io.File

/**
 * 下载落盘目录解析。规则统一由 [BoxPaths] 提供。
 *
 * - 根目录跟随设置里的「输出路径」（默认 `/sdcard/Download/box`）；
 * - 下载产物落在它下面的 `dl/` 子目录里；
 * - 解析直链的子分类（cloud / video）作为 `dl` 下的相对子目录传入；
 * - 目标是公共目录时通过 MediaStore 发布（见 [MediaStoreSink]），应用私有目录直接写。
 *
 * ★ [subDir] 传绝对路径时**原样使用**，传相对名才拼到根目录下。
 *   旧版这里无条件拼接，导致 `SystemDownload` 传进来的绝对路径被嵌套成
 *   `…/box/dl/sdcard/Download/box/dl/cloud/…`（路径重复）。
 */
object DownloadDirs {

    /** 下载产物在输出根目录下的子目录名。 */
    const val DL_SUB = "dl"

    /** App 专属外部存储根（`Android/data/<pkg>/files`）。 */
    fun appRoot(context: Context): File =
        context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.parentFile
            ?: context.filesDir

    /**
     * box 统一下载目录（`<输出根>/dl`）。
     *
     * ★ 必须用 `/storage/emulated/0` 的规范路径，不能用 `/sdcard`：
     *   `File.absolutePath` 不解析符号链接，`/sdcard/...` 传给 MediaStoreSink
     *   后 removePrefix("/storage/emulated/0") 不生效，RELATIVE_PATH 会变成
     *   非法的 "sdcard/…"，MediaStore 行建不起来，之后 FileOpener 就查不到。
     *
     * @param subDir 相对子目录名（如 `cloud`），或绝对路径（原样使用）。
     */
    fun boxDl(context: Context, subDir: String = ""): String {
        val base = BoxPaths.resolve(context, dlSub(subDir))
        return BoxPaths.canonicalize(base)
    }

    /** 默认下载目录（带尾斜杠）。 */
    fun default(context: Context): String = boxDl(context).trimEnd('/') + "/"

    /**
     * 当前生效的下载目录（绝对路径，带尾斜杠，已创建）。
     *
     * @param subDir 相对子目录名（如 `cloud`），或绝对路径（原样使用）。
     */
    fun current(context: Context, subDir: String = ""): String {
        val path = BoxPaths.canonicalize(BoxPaths.resolve(context, dlSub(subDir)))
        if (BoxPaths.ensureDir(path) != null) return path.trimEnd('/') + "/"
        val fallback = BoxPaths.canonicalize(BoxPaths.resolve(context, DL_SUB)).trimEnd('/') + "/"
        BoxPaths.ensureDir(fallback)
        return fallback
    }

    /**
     * 把子目录参数归一：相对名挂到 `dl` 下面，绝对路径原样保留。
     *
     * 绝对路径原样保留是关键——旧版正是在这里把绝对路径又拼了一次。
     */
    private fun dlSub(subDir: String): String {
        val raw = subDir.trim()
        if (raw.isEmpty()) return DL_SUB
        // 绝对路径原样保留（注意要在 trim('/') 之前判断，否则前导斜杠已被去掉）
        if (raw.startsWith("/")) return raw
        val sub = raw.trim('/')
        return "$DL_SUB/$sub"
    }

    fun isPublicPath(context: Context, path: String): Boolean =
        BoxPaths.isPublicPath(context, path)

    /**
     * 修掉旧版写坏的嵌套路径。
     *
     * 旧版把绝对路径当子目录名再拼一次，落盘路径成了
     * `<根>/dl/sdcard/Download/box/dl/cloud/x.apk` 这种套娃。
     * 这里把路径里重复出现的「下载根」片段折叠掉，还原成正常的一层。
     *
     * @return 修好的路径；本来就正常则原样返回。
     */
    fun repairNested(context: Context, path: String): String {
        if (path.isBlank()) return path
        val canonical = BoxPaths.canonicalize(path)
        val dlRoot = BoxPaths.canonicalize(BoxPaths.resolve(context, DL_SUB))
        val first = canonical.indexOf("$dlRoot/")
        if (first < 0) return path
        val tail = canonical.substring(first + dlRoot.length + 1)
        val legacyPrefixes = listOf(
            "sdcard/Download/box/dl/",
            "storage/emulated/0/Download/box/dl/",
            "Download/box/dl/",
        )
        val nestedTail = legacyPrefixes.firstNotNullOfOrNull { prefix ->
            tail.takeIf { it.startsWith(prefix) }?.removePrefix(prefix)
        } ?: run {
            val second = canonical.indexOf("$dlRoot/", first + dlRoot.length + 1)
            if (second < 0) return path
            canonical.substring(second + dlRoot.length + 1)
        }
        if (nestedTail.isBlank()) return path
        return "$dlRoot/$nestedTail"
    }

    /** 存储的目录值转成新任务的绝对文件路径。 */
    fun resolvePath(context: Context, folder: String, fileName: String): String =
        BoxPaths.file(context, folder, fileName)

    /** 引擎是否需要旧的写存储权限（box 的 minSdk ≥ 26，Q 以下才要）。 */
    fun needsLegacyPermission(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
}
