package com.bacosta.d.box.novel

import android.util.Base64
import com.bacosta.d.box.core.BoxHttp
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.UUID

/**
 * 内置的在线朗读引擎。
 *
 * MiMoTTS：Xiaomi MiMo-V2.5-TTS，`POST https://api.xiaomimimo.com/v1/chat/completions`
 *         响应 JSON 的 choices[0].message.audio.data 是 base64 音频。
 * SeedTTS：火山引擎豆包 Seed TTS V3，`POST /api/v3/tts/unidirectional`
 *         流式返回若干 JSON 行，每行 data 是 base64 音频，拼接后播放。
 *
 * API key 只保存在本机 NovelStore 的 SharedPreferences 里，不会写到日志或上传到第三方。
 */
object NovelTts {

    private val client = BoxHttp.withTimeouts(connectMs = 15_000, readMs = 90_000, writeMs = 30_000)

    fun synthesize(provider: Int, apiKey: String, voice: String, text: String): ByteArray? {
        if (apiKey.isBlank() || text.isBlank()) return null
        return when (provider) {
            1 -> mimo(apiKey, voice, text)
            2 -> seed(apiKey, voice, text)
            else -> null
        }
    }

    private fun mimo(apiKey: String, voice: String, text: String): ByteArray? = runCatching {
        val json = JSONObject()
            .put("model", "mimo-v2.5-tts")
            .put(
                "messages",
                org.json.JSONArray()
                    .put(JSONObject().put("role", "user").put("content", "自然、清晰，适合小说朗读"))
                    .put(JSONObject().put("role", "assistant").put("content", text)),
            )
            .put(
                "audio",
                JSONObject().put("format", "mp3").put("voice", voice.ifBlank { "mimo_default" }),
            )
        val req = Request.Builder()
            .url("https://api.xiaomimimo.com/v1/chat/completions")
            .header("api-key", apiKey)
            .post(json.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        client.newCall(req).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) return null
            // 正常返回 JSON；个别兼容网关可能直接回音频字节
            if (body.trimStart().startsWith("{")) {
                val obj = JSONObject(body)
                val data = obj.getJSONArray("choices").getJSONObject(0)
                    .getJSONObject("message").getJSONObject("audio").optString("data")
                if (data.isNotBlank()) Base64.decode(data, Base64.DEFAULT) else null
            } else {
                body.toByteArray(Charsets.UTF_8).takeIf { it.isNotEmpty() }
            }
        }
    }.getOrNull()

    private fun seed(apiKey: String, voice: String, text: String): ByteArray? = runCatching {
        val params = JSONObject()
            .put("text", text)
            .put("speaker", voice.ifBlank { "zh_female_vv_uranus_bigtts" })
            .put(
                "audio_params",
                JSONObject().put("format", "mp3").put("sample_rate", 24000).put("speech_rate", 0),
            )
        val json = JSONObject().put("req_params", params)
        val req = Request.Builder()
            .url("https://openspeech.bytedance.com/api/v3/tts/unidirectional")
            .header("X-Api-Key", apiKey)
            .header("X-Api-Resource-Id", "seed-tts-2.0")
            .header("X-Api-Request-Id", UUID.randomUUID().toString())
            .post(json.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        val out = ByteArrayOutputStream()
        client.newCall(req).execute().use { response ->
            if (!response.isSuccessful) return null
            val source = response.body?.source() ?: return null
            source.use { input ->
                while (!input.exhausted()) {
                    val line = input.readUtf8Line() ?: break
                    val trimmed = line.trim()
                    if (trimmed.isEmpty() || !trimmed.startsWith("{")) continue
                    val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: continue
                    val code = obj.optInt("code", 0)
                    val data = obj.optString("data")
                    if (data.isNotBlank()) out.write(Base64.decode(data, Base64.DEFAULT))
                    if (code != 0 && code != 20000000) {
                        val message = obj.optString("message", "SeedTTS 合成失败（code=$code）")
                        return@runCatching null
                    }
                }
            }
        }
        out.toByteArray().takeIf { it.isNotEmpty() }
    }.getOrNull()
}
