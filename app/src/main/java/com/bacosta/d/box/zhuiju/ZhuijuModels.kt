package com.bacosta.d.box.zhuiju

import android.content.Context
import com.bacosta.d.box.Net
import com.bacosta.d.box.core.BoxAgents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Awesome Zhuiju Free 的离线数据模型。
 *
 * 数据来自 https://github.com/laoma528/awesome-zhuiju-free （CC BY 4.0）。
 * 应用只做导航：保存资源名称、简介、评分、风险和检测状态，不抓取视频流、
 * 不转码、不下载影视文件。第三方站点的版权、广告和隐私风险由用户自行判断。
 */

enum class ZhuijuCategory(val key: String, val label: String) {
    ONLINE_VIDEO("online_video", "在线影视"),
    VIDEO_APP("video_app", "影视 APP"),
    CLOUD_SEARCH("cloud_search", "网盘搜索"),
    MAGNET_SEARCH("magnet_search", "磁力 BT"),
    SUBTITLES("subtitles", "字幕资源"),
    PLAYER("player", "TVBox 空壳"),
    SUBSCRIPTION("subscription", "直播订阅"),
    TVBOX_CONFIG("tvbox_config", "影视仓接口"),
    OPEN_SOURCE("open_source", "开源项目"),
    OTHER("other", "其他"),
    ;

    companion object {
        fun from(key: String): ZhuijuCategory =
            entries.firstOrNull { it.key == key } ?: OTHER
    }
}

data class ZhuijuScores(
    val more: Double,
    val speed: Double,
    val clean: Double,
    val stable: Double,
    val ease: Double,
) {
    val average: Double
        get() = (more + speed + clean + stable + ease) / 5.0
}

data class ZhuijuRisks(
    val copyright: String,
    val safety: String,
    val privacy: String,
    val payment: String,
) {
    fun label(key: String): String = when (key) {
        "low" -> "低"
        "medium" -> "中"
        "high" -> "高"
        else -> "未知"
    }
}

data class ZhuijuVerification(
    val status: String,
    val lastChecked: String,
    val method: String,
    val notes: String,
) {
    val methodLabel: String
        get() = when (method) {
            "manual" -> "人工"
            "automated" -> "自动"
            "mixed" -> "人工 + 自动"
            else -> method
        }

    val label: String
        get() = when (status) {
            "recommended" -> "推荐"
            "verified" -> "已验证"
            "caution" -> "谨慎"
            "temporarily_unavailable" -> "暂时失效"
            "removed" -> "已下架"
            else -> "待验证"
        }
}

data class ZhuijuGithub(
    val fullName: String,
    val stars: Int,
    val pushedAt: String,
)

data class ZhuijuAvailability(
    val status: String,
    val httpStatus: Int?,
    val finalUrl: String?,
    val checkedAt: String,
    val error: String?,
) {
    val label: String
        get() = when (status) {
            "reachable" -> "可访问"
            "restricted" -> "访问受限"
            "unreachable" -> "打不开"
            else -> "未检测"
        }
}

data class ZhuijuResource(
    val id: String,
    val name: String,
    val url: String,
    val linkUrl: String?,
    val category: ZhuijuCategory,
    val summary: String,
    val summaryShort: String,
    val tags: List<String>,
    val platforms: List<String>,
    val requiresLogin: Boolean,
    val freeLevel: String,
    val regions: List<String>,
    val scores: ZhuijuScores,
    val risks: ZhuijuRisks,
    val verification: ZhuijuVerification,
    val featured: Boolean,
    val featuredOrder: Int?,
    val github: ZhuijuGithub?,
    val availability: ZhuijuAvailability?,
) {
    /** 主按钮打开地址：`link_url` 优先，TVBox 配置则保留配置地址单独复制。 */
    val primaryUrl: String
        get() = linkUrl?.takeIf { it.startsWith("http") } ?: url

    val isConfig: Boolean
        get() = category == ZhuijuCategory.TVBOX_CONFIG ||
            (category == ZhuijuCategory.SUBSCRIPTION && !url.contains("github.com"))

    val freeLabel: String
        get() = when (freeLevel) {
            "free" -> "免费"
            "mostly_free" -> "大多免费"
            "partly_free" -> "部分免费"
            "paid" -> "付费"
            else -> "收费未知"
        }

    val availabilityLabel: String
        get() = availability?.label ?: verification.label

    /** 有 availability 就用检测状态；否则退回人工验证状态。 */
    val statusKey: String
        get() = availability?.status ?: verification.status
}

data class ZhuijuSnapshot(
    val resources: List<ZhuijuResource>,
    val updatedAt: String,
    val availabilityAt: String?,
    val origin: String,
) {
    val subtitle: String
        get() = buildString {
            append("${resources.size} 个资源")
            if (updatedAt.isNotBlank()) append(" · $updatedAt")
        }
}

object ZhuijuRepository {
    private const val ASSET_DIR = "zhuiju"
    private const val CACHE_DIR = "zhuiju"
    private const val RESOURCES_FILE = "resources.json"
    private const val AVAILABILITY_FILE = "availability.json"

    private val resourceUrls = listOf(
        "https://raw.githubusercontent.com/laoma528/awesome-zhuiju-free/main/resources/resources.json",
        "https://cdn.jsdelivr.net/gh/laoma528/awesome-zhuiju-free@main/resources/resources.json",
    )
    private val availabilityUrls = listOf(
        "https://raw.githubusercontent.com/laoma528/awesome-zhuiju-free/main/reports/availability.json",
        "https://cdn.jsdelivr.net/gh/laoma528/awesome-zhuiju-free@main/reports/availability.json",
    )

    suspend fun load(context: Context): ZhuijuSnapshot = withContext(Dispatchers.IO) {
        val cachedResources = readCache(context, RESOURCES_FILE)
        val cachedAvailability = readCache(context, AVAILABILITY_FILE)
        val assetResources = readAsset(context, RESOURCES_FILE)
        val assetAvailability = readAsset(context, AVAILABILITY_FILE)
        val candidates = listOf(
            Triple(cachedResources, cachedAvailability ?: assetAvailability, "缓存"),
            Triple(assetResources, assetAvailability, "内置"),
        )
        var last: Throwable? = null
        candidates.forEach { (resources, availability, origin) ->
            if (resources == null) return@forEach
            val parsed = runCatching { parse(resources, availability, origin) }
                .onFailure { last = it }
                .getOrNull()
            if (parsed != null && parsed.resources.isNotEmpty()) return@withContext parsed
        }
        throw IOException("影视资源数据缺失：${last?.message ?: "内置文件为空"}")
    }

    suspend fun refresh(context: Context): ZhuijuSnapshot = withContext(Dispatchers.IO) {
        val resourceText = fetchFirst(resourceUrls, "资源列表")
        val freshAvailability = fetchFirstOrNull(availabilityUrls)
        val availabilityText = freshAvailability
            ?: readCache(context, AVAILABILITY_FILE)
            ?: readAsset(context, AVAILABILITY_FILE)
        val snapshot = parse(resourceText, availabilityText, "在线")
        if (snapshot.resources.isEmpty()) throw IOException("资源列表为空")
        saveCache(context, RESOURCES_FILE, resourceText)
        if (freshAvailability != null) saveCache(context, AVAILABILITY_FILE, freshAvailability)
        return@withContext snapshot
    }

    private data class AvailabilityData(
        val items: Map<String, ZhuijuAvailability>,
        val generatedAt: String?,
    )

    private fun parse(
        resourcesJson: String,
        availabilityJson: String?,
        origin: String,
    ): ZhuijuSnapshot {
        val root = JSONObject(resourcesJson)
        val availability = parseAvailability(availabilityJson)
        val list = root.optJSONArray("resources") ?: JSONArray()
        val resources = buildList {
            for (index in 0 until list.length()) {
                val obj = list.optJSONObject(index) ?: continue
                runCatching { parseResource(obj, availability.items) }.getOrNull()?.let(::add)
            }
        }
        return ZhuijuSnapshot(
            resources = resources,
            updatedAt = root.optString("updated_at"),
            availabilityAt = availability.generatedAt,
            origin = origin,
        )
    }

    private fun parseResource(
        obj: JSONObject,
        availability: Map<String, ZhuijuAvailability>,
    ): ZhuijuResource? {
        val id = obj.optString("id").trim()
        val name = obj.optString("name").trim()
        val url = obj.optString("url").trim()
        if (id.isBlank() || name.isBlank() || url.isBlank()) return null

        val access = obj.optJSONObject("access") ?: JSONObject()
        val scores = obj.optJSONObject("scores") ?: JSONObject()
        val risks = obj.optJSONObject("risks") ?: JSONObject()
        val verification = obj.optJSONObject("verification") ?: JSONObject()
        val github = obj.optJSONObject("github")

        return ZhuijuResource(
            id = id,
            name = name,
            url = url,
            linkUrl = obj.optText("link_url")?.takeIf { it.startsWith("http") },
            category = ZhuijuCategory.from(obj.optString("category")),
            summary = clean(obj.optString("summary")),
            summaryShort = clean(obj.optString("summary_short")).ifBlank { clean(obj.optString("summary")) },
            tags = obj.stringList("tags"),
            platforms = obj.stringList("platforms"),
            requiresLogin = access.optBoolean("requires_login", false),
            freeLevel = access.optString("free_level", "unknown"),
            regions = access.stringList("regions"),
            scores = ZhuijuScores(
                more = scores.optDouble("more", 3.0),
                speed = scores.optDouble("speed", 3.0),
                clean = scores.optDouble("clean", 3.0),
                stable = scores.optDouble("stable", 3.0),
                ease = scores.optDouble("ease", 3.0),
            ),
            risks = ZhuijuRisks(
                copyright = risks.optString("copyright", "unknown"),
                safety = risks.optString("safety", "unknown"),
                privacy = risks.optString("privacy", "unknown"),
                payment = risks.optString("payment", "unknown"),
            ),
            verification = ZhuijuVerification(
                status = verification.optString("status", "pending"),
                lastChecked = verification.optString("last_checked"),
                method = verification.optString("method", "manual"),
                notes = clean(verification.optString("notes")),
            ),
            featured = obj.optBoolean("featured", false),
            featuredOrder = if (obj.has("featured_order") && !obj.isNull("featured_order")) {
                obj.optInt("featured_order")
            } else {
                null
            },
            github = github?.let {
                ZhuijuGithub(
                    fullName = it.optString("full_name"),
                    stars = it.optInt("stars"),
                    pushedAt = it.optString("pushed_at"),
                )
            },
            availability = availability[id],
        )
    }

    private fun parseAvailability(json: String?): AvailabilityData {
        if (json.isNullOrBlank()) return AvailabilityData(emptyMap(), null)
        val root = runCatching { JSONObject(json) }.getOrNull()
            ?: return AvailabilityData(emptyMap(), null)
        val generatedAt = root.optString("generated_at").take(10).takeIf { it.isNotBlank() }
        val array = root.optJSONArray("results") ?: return AvailabilityData(emptyMap(), generatedAt)
        val map = linkedMapOf<String, ZhuijuAvailability>()
        for (index in 0 until array.length()) {
            val obj = array.optJSONObject(index) ?: continue
            val id = obj.optString("resource_id").trim()
            if (id.isBlank()) continue
            map[id] = ZhuijuAvailability(
                status = obj.optString("status", "unknown"),
                httpStatus = if (obj.has("http_status") && !obj.isNull("http_status")) {
                    obj.optInt("http_status")
                } else {
                    null
                },
                finalUrl = obj.optText("final_url")?.takeIf { it.startsWith("http") },
                checkedAt = obj.optString("checked_at"),
                error = obj.optText("error"),
            )
        }
        return AvailabilityData(map, generatedAt)
    }

    private fun JSONObject.stringList(key: String): List<String> {
        val array = optJSONArray(key) ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                array.optString(index).trim().takeIf { it.isNotEmpty() }?.let(::add)
            }
        }
    }

    private fun JSONObject.optText(key: String): String? =
        optString(key).trim().takeIf { it.isNotBlank() && it != "null" }

    private fun clean(text: String): String = text.replace("`", "").trim()

    private fun readAsset(context: Context, name: String): String? =
        runCatching {
            context.assets.open("$ASSET_DIR/$name").bufferedReader().use { it.readText() }
        }.getOrNull()

    private fun cacheFile(context: Context, name: String): File =
        File(File(context.filesDir, CACHE_DIR).apply { mkdirs() }, name)

    private fun readCache(context: Context, name: String): String? =
        runCatching { cacheFile(context, name).takeIf { it.isFile }?.readText() }.getOrNull()

    private fun saveCache(context: Context, name: String, text: String) {
        runCatching {
            val file = cacheFile(context, name)
            val temp = File(file.parentFile, ".${file.name}.tmp")
            temp.writeText(text)
            if (!temp.renameTo(file)) {
                temp.copyTo(file, overwrite = true)
                temp.delete()
            }
        }
    }

    private fun fetchFirst(urls: List<String>, what: String): String {
        var last: Throwable? = null
        urls.forEach { url ->
            runCatching { fetch(url) }.onSuccess { return it }.onFailure { last = it }
        }
        throw IOException("$what 更新失败：${last?.message ?: "网络不可用"}")
    }

    private fun fetchFirstOrNull(urls: List<String>): String? {
        urls.forEach { url ->
            runCatching { fetch(url) }.onSuccess { return it }
        }
        return null
    }

    private fun fetch(url: String): String =
        Net.getText(
            url = url,
            userAgent = BoxAgents.CHROME_DESKTOP,
            connectTimeoutMs = 15_000,
            readTimeoutMs = 30_000,
        )
}
