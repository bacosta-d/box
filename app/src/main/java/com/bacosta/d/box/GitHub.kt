package com.bacosta.d.box

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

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

    private const val API = "https://api.github.com"
    private const val USER_AGENT = "box/1.0"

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

    /** 把 release 资产 / 代码包地址改写成镜像地址；仓库页面和其它链接原样返回。 */
    fun mirrored(url: String): String {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return trimmed
        if (trimmed.startsWith(MIRROR, ignoreCase = true)) return trimmed
        val ref = parse(trimmed) ?: return trimmed
        if (ref.directAsset == null && ref.archive == null) return trimmed
        val normalized = if (trimmed.startsWith("http://", ignoreCase = true)) {
            "https://" + trimmed.substring("http://".length)
        } else {
            trimmed
        }
        return "$MIRROR/$normalized"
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

    private fun read(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            requestMethod = "GET"
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("Accept-Encoding", "identity")
        }
        return try {
            val code = connection.responseCode
            if (code !in 200..299) {
                val body = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val reason = when {
                    code == 404 -> "repository or release not found"
                    code == 403 && body.contains("rate limit", ignoreCase = true) ->
                        "GitHub API rate limit exceeded"
                    body.contains("\"message\"") -> {
                        runCatching { JSONObject(body).optString("message") }.getOrNull().orEmpty()
                    }
                    else -> ""
                }
                throw IOException(if (reason.isBlank()) "HTTP $code" else "HTTP $code · $reason")
            }
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20").replace("%2F", "/")
}

fun fileNameFromUrl(url: String): String {
    val clean = url.substringBefore('?').substringBefore('#')
    val name = clean.substringAfterLast('/')
    return if (name.isBlank()) "download" else name
}
