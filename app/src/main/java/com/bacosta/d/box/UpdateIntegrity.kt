package com.bacosta.d.box

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.security.MessageDigest

/**
 * Release 资产的完整性元数据。
 *
 * GitHub API 的 digest 字段格式为 `sha256:<hex>`。旧版 release 可能没有该字段，
 * 此时拒绝自动下载，避免镜像或代理返回未知内容后仍被当作更新包。
 */
data class UpdateIntegrity(
    val sha256: String,
    val packageName: String = "",
    val versionName: String = "",
)

object UpdateVerifier {
    private val HEX_64 = Regex("^[0-9a-f]{64}$")

    fun parseDigest(value: String?): String? {
        val raw = value?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val normalized = raw.substringAfter(':', raw).lowercase()
        return normalized.takeIf(HEX_64::matches)
    }

    fun sha256(file: File): String? = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    fun matchesDigest(file: File, expectedSha256: String?): Boolean {
        val expected = parseDigest(expectedSha256) ?: return false
        return sha256(file) == expected
    }

    fun validateApk(
        context: Context,
        file: File,
        expectedSha256: String,
        expectedPackage: String,
        expectedVersion: String,
    ): String? {
        if (!file.isFile || file.length() <= 0L) return "下载的更新包为空"
        if (!matchesDigest(file, expectedSha256)) return "更新包 SHA-256 校验失败"
        val archive = runCatching { inspectApk(context, file) }.getOrNull()
            ?: return "更新包无法解析"
        if (archive.packageName != expectedPackage) {
            return "更新包包名不匹配：${archive.packageName.ifBlank { "未知" }}"
        }
        if (expectedVersion.isNotBlank() && archive.versionName != expectedVersion) {
            return "更新包版本不匹配：${archive.versionName.ifBlank { "未知" }}"
        }
        if (!archive.sameSigner) return "更新包签名与当前应用不一致"
        return null
    }

    private data class ArchiveInfo(
        val packageName: String,
        val versionName: String,
        val sameSigner: Boolean,
    )

    private fun inspectApk(context: Context, file: File): ArchiveInfo? {
        val pm = context.packageManager
        val archive: PackageInfo = if (Build.VERSION.SDK_INT >= 28) {
            pm.getPackageArchiveInfo(
                file.absolutePath,
                PackageManager.GET_SIGNING_CERTIFICATES,
            )
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_SIGNATURES)
        } ?: return null

        val installed: PackageInfo = if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
            )
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        }
        val archiveSigner = if (Build.VERSION.SDK_INT >= 28) signerDigest(archive) else null
        val installedSigner = if (Build.VERSION.SDK_INT >= 28) signerDigest(installed) else null
        return ArchiveInfo(
            packageName = archive.packageName.orEmpty(),
            versionName = archive.versionName.orEmpty(),
            sameSigner = Build.VERSION.SDK_INT < 28 ||
                (archiveSigner != null && archiveSigner == installedSigner),
        )
    }

    private fun signerDigest(info: PackageInfo): String? {
        @Suppress("DEPRECATION")
        val bytes = if (Build.VERSION.SDK_INT >= 28) {
            info.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
        } else {
            info.signatures?.firstOrNull()?.toByteArray()
        } ?: return null
        return MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
    }
}
