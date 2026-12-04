package com.bacosta.d.box

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.URL

/**
 * 应用自更新：查 GitHub Releases → 比对版本 → 把下载交给系统。
 *
 * 版本号比较用 `versionCode`（整数）而不是 `versionName`（字符串），
 * 因为字符串比较会认为 "1.10" < "1.9"。取 release 版本号有两个来源，
 * 按可靠度依次尝试：
 * 1. APK 资产名里的版本号，例如 `box-1.2.7.apk`
 * 2. release 的 tag 或 name，例如 `v1.2.7`
 *
 * 下载和安装都交给系统：本应用不申请安装权限，
 * 只把 APK 链接交给系统下载器 / 浏览器，下载完由用户自己确认安装。
 */
object AppUpdate {

    private const val API = "https://api.github.com"
    private const val USER_AGENT = "box/1.0"

    /** 仓库坐标；换仓库改这里。 */
    const val OWNER = "bacosta-d"
    const val REPO = "box"

    /** 检查结果。 */
    sealed interface Result {
        /** 已是最新。 */
        data class UpToDate(val current: String) : Result

        /** 有新版本。 */
        data class Available(
            val versionName: String,
            val sizeBytes: Long,
            val notes: String,
            val apkUrl: String,
            val releaseUrl: String,
        ) : Result

        /** 检查失败。 */
        data class Failed(val reason: String) : Result
    }

    /**
     * 检查是否有新版本。
     *
     * 版本比较用 `versionName` 按数字分段比（不是 versionCode）：
     * GitHub Releases 不暴露 APK 的 versionCode，拿不到就无从比起，
     * 硬把 "1.10" 折成整数还会和包里的 versionCode 对不上。
     * 约定：APK 资产名带版本号，例如 `box-1.2.7.apk`，
     * 找不到就从 tag 里取，例如 `v1.2.7`。
     */
    suspend fun check(context: Context): Result = withContext(Dispatchers.IO) {
        val installed = installedInfo(context)
        val release = runCatching { fetchLatestRelease() }.getOrElse { error ->
            Log.w("boxUpdate", "fetch failed", error)
            return@withContext Result.Failed(error.message ?: "无法连接 GitHub")
        }

        val tag = release.optString("tag_name").ifBlank { release.optString("name") }
        val assets = release.optJSONArray("assets") ?: org.json.JSONArray()
        val apk = (0 until assets.length())
            .mapNotNull { assets.optJSONObject(it) }
            .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) }

        if (apk == null) {
            return@withContext Result.Failed("最新版没有 APK 资产")
        }

        val apkName = apk.optString("name")
        val remoteName = versionFromAssetName(apkName) ?: versionFromTag(tag)
        if (remoteName == null) {
            return@withContext Result.Failed("无法解析最新版本号")
        }

        if (compareVersions(remoteName, installed.versionName) <= 0) {
            return@withContext Result.UpToDate(installed.versionName)
        }

        Result.Available(
            versionName = remoteName,
            sizeBytes = apk.optLong("size"),
            notes = release.optString("body"),
            apkUrl = apk.optString("browser_download_url"),
            releaseUrl = release.optString("html_url"),
        )
    }

    /**
     * 把 APK 链接交给系统下载。
     *
     * 链接以 .apk 结尾时，系统安装器会注册 VIEW + http/https 过滤器；
     * 这里显式声明 octet-stream 让安装器不参与匹配，
     * 再用 chooser 让浏览器 / ADM 等接手下。
     */
    fun openDownload(context: Context, apkUrl: String) {
        openDownloadWithSystem(context, apkUrl)
    }

    /** 打开 release 页面。 */
    fun openRelease(context: Context, releaseUrl: String) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(releaseUrl))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure { toast(context, "没有应用能打开这个链接") }
    }

    private data class Installed(val versionName: String)

    private fun installedInfo(context: Context): Installed {
        val pm = context.packageManager
        val info: PackageInfo = if (android.os.Build.VERSION.SDK_INT >= 33) {
            pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, 0)
        }
        return Installed(info.versionName.orEmpty())
    }

    private fun fetchLatestRelease(): JSONObject = Net.getJson(
        "$API/repos/$OWNER/$REPO/releases/latest",
        headers = mapOf("Accept" to "application/vnd.github+json"),
        readTimeoutMs = 20_000,
    )

    /** 从资产名里取版本号，例如 `box-1.2.7.apk` → `1.2.7`。 */
    private fun versionFromAssetName(name: String): String? {
        val stem = name.substringBeforeLast('.').ifBlank { return null }
        val match = Regex("(\\d+(?:\\.\\d+)+)").find(stem) ?: return null
        return match.groupValues[1]
    }

    /** 从 tag 或 name 里取版本号，例如 `v1.2.7` → `1.2.7`。 */
    private fun versionFromTag(tag: String): String? {
        val match = Regex("(\\d+(?:\\.\\d+)+)").find(tag) ?: return null
        return match.groupValues[1]
    }

    /**
     * 按数字分段比较两个版本号。
     * 返回正数表示 a 更新，负数表示 a 更旧，0 表示相同。
     * "1.10" > "1.9"，不能直接比字符串。
     */
    private fun compareVersions(a: String, b: String): Int {
        val left = versionParts(a)
        val right = versionParts(b)
        for (index in 0 until maxOf(left.size, right.size)) {
            val l = left.getOrElse(index) { 0 }
            val r = right.getOrElse(index) { 0 }
            if (l != r) return l - r
        }
        return 0
    }

    /** 把版本号拆成数字段：`1.2.7-beta` → [1, 2, 7]。 */
    private fun versionParts(version: String): List<Int> {
        val core = version.trim().removePrefix("v").substringBefore('-').substringBefore('+')
        return core.split('.').map { it.toIntOrNull() ?: 0 }
    }
}
