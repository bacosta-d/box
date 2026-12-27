package com.bacosta.d.box

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import com.bacosta.d.box.core.BoxFormat

/**
 * GitHub 链接解析（移植自 ADM 的 GitHub 解析）。
 *
 * 输入可以是仓库地址、`/releases`、`/releases/tag/<tag>`、`/releases/download/<tag>/<file>`
 * 或 `/archive/...`；输出是该仓库可下载的 release 资产（含自动生成的源码包）。
 *
 * 下载地址可改写成 [MIRROR]（cdn.gh-proxy.org）前缀的镜像地址。
 */
object GitHub {

    const val MIRROR = "https://cdn.gh-proxy.org"

    /** 直连 GitHub 源站（设置里镜像选择为空串）。 */
    const val DIRECT = ""

    /** 一个可选的 GitHub 下载通道。 */
    data class Mirror(val id: String, val label: String) {
        val isDirect: Boolean get() = id == DIRECT
    }

    /** 设置页可选的下载通道：直连 + 多个镜像，由用户按自身网络决定。 */
    val MIRRORS = listOf(
        Mirror(DIRECT, "直连 GitHub"),
        Mirror(MIRROR, "cdn.gh-proxy.org"),
        Mirror("https://gh-proxy.com", "gh-proxy.com"),
        Mirror("https://ghproxy.net", "ghproxy.net"),
        Mirror("https://gh-proxy.org", "gh-proxy.org"),
    )

    private const val API = "https://api.github.com"
    private const val USER_AGENT = com.bacosta.d.box.core.BoxAgents.BOX

    data class Ref(
        val owner: String,
        val repo: String,
        val tag: String? = null,
        val directAsset: String? = null,
        val archive: String? = null,
    ) {
        val fullName: String get() = "$owner/$repo"
    }

    data class Asset(
        val name: String,
        val sizeBytes: Long,
        val url: String,
        val source: Boolean = false,
    )

    data class Release(
        val tag: String,
        val name: String,
        val publishedAt: String?,
        val prerelease: Boolean,
        val assets: List<Asset>,
    )

    fun isGithubUrl(url: String): Boolean = parse(url) != null

    /**
     * 按用户选定的通道改写 release 资产 / 代码包地址。
     *
     * [mirror] 为空串表示直连，原样返回 GitHub 地址；否则加上对应镜像前缀。
     * 已是镜像地址时先还原再改写，避免重复叠加前缀。
     * 非资产链接（仓库页面等）原样返回。
     */
    fun mirrored(url: String, mirror: String = MIRROR): String {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return trimmed
        if (mirror.isBlank()) return unmirrored(trimmed)
        val prefix = mirror.trimEnd('/') + "/"
        if (trimmed.startsWith(prefix, ignoreCase = true)) return trimmed
        val raw = unmirrored(trimmed)
        val ref = parse(raw) ?: return trimmed
        if (ref.directAsset == null && ref.archive == null) return trimmed
        val normalized = if (raw.startsWith("http://", ignoreCase = true)) {
            "https://" + raw.substring("http://".length)
        } else {
            raw
        }
        return "$prefix$normalized"
    }

    /** 把已知镜像地址还原成 GitHub 原地址；非镜像地址原样返回。 */
    fun unmirrored(url: String): String {
        val trimmed = url.trim()
        for (mirror in MIRRORS) {
            if (mirror.isDirect) continue
            val prefix = mirror.id.trimEnd('/') + "/"
            if (!trimmed.startsWith(prefix, ignoreCase = true)) continue
            val rest = trimmed.substring(prefix.length).trimStart('/')
            return if (rest.startsWith("http://", ignoreCase = true) ||
                rest.startsWith("https://", ignoreCase = true)
            ) {
                rest
            } else {
                "https://$rest"
            }
        }
        return trimmed
    }

    fun parse(url: String): Ref? {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return null
        val marker = "github.com/"
        val at = trimmed.indexOf(marker, ignoreCase = true)
        if (at < 0) return null
        if (at > 0 && trimmed[at - 1] != '/') return null
        val rest = trimmed.substring(at + marker.length)
            .substringBefore('#')
            .substringBefore('?')
        val segments = rest.split('/').filter { it.isNotBlank() }
        if (segments.size < 2) return null
        val owner = segments[0]
        val repo = segments[1].removeSuffix(".git")
        if (owner.isBlank() || repo.isBlank()) return null
        if (segments.size == 2) return Ref(owner, repo)
        return when (segments[2].lowercase()) {
            "releases" -> {
                val kind = segments.getOrNull(3)?.lowercase()
                when {
                    kind == null -> Ref(owner, repo)
                    kind == "latest" -> Ref(owner, repo)
                    kind == "tag" && segments.size >= 5 ->
                        Ref(owner, repo, tag = segments.subList(4, segments.size).joinToString("/"))
                    kind == "download" && segments.size >= 6 -> {
                        val file = segments.last()
                        val tag = segments.subList(4, segments.size - 1).joinToString("/")
                        Ref(
                            owner = owner,
                            repo = repo,
                            tag = tag,
                            directAsset = "https://github.com/$owner/$repo/releases/download/$tag/$file",
                        )
                    }
                    else -> Ref(owner, repo)
                }
            }
            "archive" -> Ref(
                owner = owner,
                repo = repo,
                archive = "https://github.com/$owner/$repo/archive/" +
                    segments.subList(3, segments.size).joinToString("/"),
            )
            else -> Ref(owner, repo)
        }
    }

    suspend fun resolve(ref: Ref): List<Release> = withContext(Dispatchers.IO) {
        ref.directAsset?.let { return@withContext listOf(directRelease(ref, it)) }
        ref.archive?.let { return@withContext listOf(archiveRelease(it)) }
        fetchReleases(ref)
    }

    private fun directRelease(ref: Ref, url: String): Release = Release(
        tag = ref.tag.orEmpty().substringAfterLast('/'),
        name = ref.tag.orEmpty(),
        publishedAt = null,
        prerelease = false,
        assets = listOf(Asset(name = fileNameFromUrl(url), sizeBytes = 0L, url = url)),
    )

    private fun archiveRelease(url: String): Release = Release(
        tag = "",
        name = "",
        publishedAt = null,
        prerelease = false,
        assets = listOf(Asset(name = fileNameFromUrl(url), sizeBytes = 0L, url = url, source = true)),
    )

    private fun fetchReleases(ref: Ref): List<Release> {
        val tag = ref.tag
        if (tag != null) {
            val one = getJson("$API/repos/${ref.owner}/${ref.repo}/releases/tags/${encode(tag)}")
            return listOf(parseRelease(ref, one as JSONObject))
        }
        val json = getJson("$API/repos/${ref.owner}/${ref.repo}/releases?per_page=10")
        val array = json as? JSONArray ?: throw IOException("unexpected GitHub response")
        if (array.length() == 0) {
            val branch = runCatching { defaultBranch(ref) }.getOrNull() ?: "main"
            return listOf(sourceOnly(ref, branch))
        }
        return (0 until array.length()).mapNotNull { index ->
            runCatching { parseRelease(ref, array.getJSONObject(index)) }.getOrNull()
        }.ifEmpty { throw IOException("unexpected GitHub response") }
    }

    private fun parseRelease(ref: Ref, json: JSONObject): Release {
        val tag = json.optString("tag_name").ifBlank { json.optString("name") }
        val assets = mutableListOf<Asset>()
        val list = json.optJSONArray("assets")
        if (list != null) {
            for (index in 0 until list.length()) {
                val asset = list.optJSONObject(index) ?: continue
                val url = asset.optString("browser_download_url")
                if (url.isBlank()) continue
                assets += Asset(
                    name = asset.optString("name").ifBlank { fileNameFromUrl(url) },
                    sizeBytes = asset.optLong("size"),
                    url = url,
                )
            }
        }
        if (tag.isNotBlank()) {
            assets += sourceAssets(ref, "/archive/refs/tags/$tag")
        }
        return Release(
            tag = tag,
            name = json.optString("name"),
            publishedAt = json.optString("published_at").ifBlank { null },
            prerelease = json.optBoolean("prerelease"),
            assets = assets,
        )
    }

    private fun sourceOnly(ref: Ref, branch: String): Release {
        val assets = sourceAssets(ref, "/archive/refs/heads/$branch")
        return Release(
            tag = "",
            name = branch,
            publishedAt = null,
            prerelease = false,
            assets = assets,
        )
    }

    private fun sourceAssets(ref: Ref, path: String): List<Asset> {
        val stem = path.substringAfterLast('/').ifBlank { ref.repo }
        return listOf(
            Asset(
                name = "${ref.repo}-$stem.zip",
                sizeBytes = 0L,
                url = "https://github.com/${ref.owner}/${ref.repo}$path.zip",
                source = true,
            ),
            Asset(
                name = "${ref.repo}-$stem.tar.gz",
                sizeBytes = 0L,
                url = "https://github.com/${ref.owner}/${ref.repo}$path.tar.gz",
                source = true,
            ),
        )
    }

    private fun defaultBranch(ref: Ref): String? {
        val json = getJson("$API/repos/${ref.owner}/${ref.repo}") as? JSONObject ?: return null
        return json.optString("default_branch").ifBlank { null }
    }

    private fun getJson(apiUrl: String): Any {
        var lastError: String? = null
        for (candidate in listOf("$MIRROR/$apiUrl", apiUrl)) {
            try {
                val body = read(candidate)
                return if (body.trimStart().startsWith("[")) JSONArray(body) else JSONObject(body)
            } catch (error: Exception) {
                lastError = error.message ?: error.javaClass.simpleName
                Log.i("boxGitHub", "request failed $candidate: $lastError")
            }
        }
        throw IOException(lastError ?: "GitHub request failed")
    }

    /** GitHub 特有的错误文案：404 与限流要说人话。 */
    private fun read(url: String): String = try {
        Net.getText(
            url,
            headers = mapOf("Accept" to "application/vnd.github+json"),
            readTimeoutMs = 20_000,
        )
    } catch (error: IOException) {
        val message = error.message.orEmpty()
        val reason = when {
            message.contains("404") -> "repository or release not found"
            message.contains("rate limit", ignoreCase = true) -> "GitHub API rate limit exceeded"
            else -> message
        }
        throw IOException(reason)
    }

    private fun encode(value: String): String = BoxFormat.urlEncodePath(value)
}

/** 资产名兜底：统一走 [com.bacosta.d.box.core.BoxFiles.fileNameFromUrl]。 */
fun fileNameFromUrl(url: String): String =
    com.bacosta.d.box.core.BoxFiles.fileNameFromUrl(url, fallback = "download")
