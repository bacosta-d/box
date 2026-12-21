package com.bacosta.d.box.core

import android.content.Context
import android.os.Environment
import java.io.File

/**
 * box 全 App 统一的产物路径规则。
 *
 * 以前每个工具各写各的路径，结果出现两类问题：
 *
 * 1. **路径重复**：下载器把「绝对路径」当成「子目录名」再拼一次，
 *    于是文件落到 `/sdcard/Download/box/dl/sdcard/Download/box/dl/cloud/…`。
 *    根因是拼接方没区分「绝对路径」与「相对子目录名」。
 * 2. **各算各的**：局域网模块、下载器、主题、商店各自算一遍输出目录，
 *    跟设置里的「输出路径」也对不上。
 *
 * 这里给出唯一一套规则：
 * - 根目录来自设置（`output_dir`），默认 `/sdcard/Download/box`；
 * - 子目录一律相对根目录拼接，**绝对路径原样使用，绝不二次拼接**；
 * - 落到公共目录时统一用 `/storage/emulated/0` 规范路径，
 *   因为 MediaStore 的 `RELATIVE_PATH` 只认这个前缀，
 *   `/sdcard/...` 传进去会变成非法的 `sdcard/...`。
 */
object BoxPaths {

    /** 默认输出根目录。 */
    const val DEFAULT_OUTPUT_DIR = "/sdcard/Download/box"

    /** 公共存储的规范前缀。 */
    const val PUBLIC_PREFIX = "/storage/emulated/0"

    /** 公共存储的规范根（带尾斜杠）。 */
    const val PUBLIC_ROOT = "$PUBLIC_PREFIX/"

    /** 设置里的输出根目录（SharedPreferences 键与 app 侧一致）。 */
    private const val PREFS_NAME = "box_settings"
    private const val KEY_OUTPUT_DIR = "output_dir"

    /**
     * 当前生效的输出根目录。
     *
     * 优先读设置里的 `output_dir`；没设过就用 [DEFAULT_OUTPUT_DIR]。
     * 用户可能填 `/sdcard/...`，这里统一换成规范路径，
     * 免得下游拼出 `/sdcard` 前缀的非法 `RELATIVE_PATH`。
     */
    fun outputRoot(context: Context): String {
        val saved = runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_OUTPUT_DIR, null)
                ?.trim()
        }.getOrNull().orEmpty()
        val raw = if (saved.startsWith("/") && saved.length > 1) saved.trimEnd('/') else DEFAULT_OUTPUT_DIR
        return canonicalize(raw)
    }

    /**
     * 把 `/sdcard/...` 换成 `/storage/emulated/0/...`。
     *
     * 只换前缀，不做符号链接解析——`File.canonicalFile` 要碰文件系统，
     * 而这里要的是**字符串层面**的规范路径（MediaStore 只认这个前缀）。
     */
    fun canonicalize(path: String): String {
        val trimmed = path.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        return when {
            trimmed == "/sdcard" -> PUBLIC_ROOT.trimEnd('/')
            trimmed.startsWith("/sdcard/") -> PUBLIC_ROOT + trimmed.removePrefix("/sdcard/")
            trimmed == "/storage/self/primary" -> PUBLIC_ROOT.trimEnd('/')
            trimmed.startsWith("/storage/self/primary/") ->
                PUBLIC_ROOT + trimmed.removePrefix("/storage/self/primary/")
            else -> trimmed
        }
    }

    /** 展示用路径：把规范公共存储前缀写回用户熟悉的 `/sdcard`。 */
    fun displayPath(path: String): String =
        if (path == PUBLIC_PREFIX) "/sdcard"
        else if (path.startsWith(PUBLIC_ROOT)) "/sdcard/" + path.removePrefix(PUBLIC_ROOT)
        else path

    /**
     * 把「根目录 + 子目录」拼成一个规范绝对路径。
     *
     * ★ [subDir] 传绝对路径时**原样返回**，绝不二次拼接——
     *   这正是旧版路径重复（`dl/sdcard/Download/box/dl/…`）的根因。
     */
    fun resolve(context: Context, subDir: String = ""): String {
        val sub = subDir.trim().trimEnd('/')
        if (sub.startsWith("/")) return canonicalize(sub)
        val root = outputRoot(context)
        return if (sub.isEmpty()) root else "$root/${sub.trim('/')}"
    }

    /** 输出根目录下的子目录，例如 `resolve(context, "bootanim")`。 */
    fun sub(context: Context, name: String): String = resolve(context, name)

    /**
     * 解析出绝对文件路径。
     *
     * [folder] 是绝对路径就用它，否则当作根目录下的相对子目录。
     */
    fun file(context: Context, folder: String, fileName: String): String =
        File(resolve(context, folder), fileName).absolutePath

    /** 建目录并返回它；建不出来返回 null。 */
    fun ensureDir(path: String): File? {
        val file = File(path)
        if (file.isDirectory) return file
        return runCatching { if (file.mkdirs() || file.isDirectory) file else null }.getOrNull()
    }

    /**
     * 路径是否在公共存储里（且不在应用私有目录）。
     *
     * 公共目录的产物要通过 MediaStore 发布，否则文件管理器看不到。
     */
    fun isPublicPath(context: Context, path: String): Boolean {
        val normalized = canonicalize(path)
        val appRoot = runCatching {
            context.getExternalFilesDir(null)?.absoluteFile?.parentFile?.absolutePath
        }.getOrNull()
        if (appRoot != null && normalized.startsWith(appRoot)) return false
        return normalized.startsWith(PUBLIC_ROOT)
    }

    /**
     * 公共存储的规范根（`/storage/emulated/0`），用于 MediaStore 的 `RELATIVE_PATH` 计算。
     */
    fun publicRoot(): String = Environment.getExternalStoragePublicDirectory("").absolutePath
}
