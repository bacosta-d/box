package com.bacosta.d.box

import com.bacosta.d.box.core.BoxHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/**
 * GitHub 商店的翻译通道：OpenAI 兼容的 chat/completions。
 *
 * 默认 DeepSeek，可切 GitHub Models 或自定义兼容端点；key 只存本机 BoxPrefs，
 * 不写日志、不上传第三方。简介直接翻，README 保留 Markdown 结构并限制长度以控成本。
 */
object GitHubStoreTranslate {

    enum class Provider(
        val id: String,
        val label: String,
        val endpoint: String,
        val model: String,
    ) {
        DEEPSEEK("deepseek", "DeepSeek", "https://api.deepseek.com/chat/completions", "deepseek-chat"),
        GITHUB("github", "GitHub Models", "https://models.inference.ai.azure.com/chat/completions", "gpt-4o-mini"),
        CUSTOM("custom", "自定义", "", "");

        companion object {
            fun fromId(id: String?): Provider = entries.firstOrNull { it.id == id } ?: DEEPSEEK
        }
    }

    data class Config(
        val provider: Provider,
        val key: String,
        val endpoint: String = "",
        val model: String = "",
    ) {
        val effectiveEndpoint: String
            get() = if (provider == Provider.CUSTOM) endpoint.trim() else provider.endpoint
        val effectiveModel: String
            get() = if (provider == Provider.CUSTOM) model.trim().ifBlank { "gpt-4o-mini" } else provider.model
        val ready: Boolean
            get() = key.trim().length > 8 && effectiveEndpoint.isNotBlank()
    }

    private val client = BoxHttp.withTimeouts(connectMs = 15_000, readMs = 120_000, writeMs = 30_000)

    /** README 最多翻前 12000 字符，按 2400 字符分段，避免单请求过长。 */
    private const val MAX_CHUNK = 2400
    private const val MAX_README = 12_000

    suspend fun translate(text: String, config: Config, markdown: Boolean = false): String =
        withContext(Dispatchers.IO) {
            if (!config.ready || text.isBlank()) return@withContext ""
            val source = if (markdown && text.length > MAX_README) text.take(MAX_README) else text
            val out = StringBuilder()
            for (chunk in source.chunked(MAX_CHUNK)) {
                val part = request(chunk, config, markdown)
                if (part.isBlank()) throw IOException("翻译接口返回空内容，请检查密钥与额度")
                if (out.isNotEmpty()) out.append('\n')
                out.append(part)
            }
            out.toString()
        }

    private fun request(chunk: String, config: Config, markdown: Boolean): String {
        val instruction = if (markdown) {
            "把下面的 Markdown 翻译成简体中文。保留 #、```、**、-、[]() 等标记，代码块里的代码不要翻译，只翻译自然语言文字。只输出译文，不要解释。"
        } else {
            "把下面的文字翻译成简体中文。只输出译文，不要解释。"
        }
        val payload = JSONObject()
            .put("model", config.effectiveModel)
            .put(
                "messages",
                JSONArray()
                    .put(JSONObject().put("role", "system").put("content", instruction))
                    .put(JSONObject().put("role", "user").put("content", chunk)),
            )
            .put("temperature", 0.2)
            .toString()
        val request = Request.Builder()
            .url(config.effectiveEndpoint)
            .header("Authorization", "Bearer ${config.key.trim()}")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = runCatching { JSONObject(body).optString("message") }
                    .getOrNull().orEmpty()
                throw IOException("翻译失败（HTTP ${response.code}）${message.take(120)}")
            }
            val content = JSONObject(body).optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                .orEmpty()
            return content.trim()
        }
    }
}
