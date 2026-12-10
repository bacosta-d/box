package com.bacosta.d.box.mail

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.bacosta.d.box.core.BoxHttp
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Mail.tm 临时邮箱 API。
 *
 * 逻辑取自 jjjyu1940/-app 的 index.html（纯前端 Mail.tm Web Client）：
 * 取域名 → 随机生成地址与密码 → 建账户 → 换 token → 轮询 messages → 读正文 → 销毁账户。
 */
object TempMailApi {
    private const val BASE = "https://api.mail.tm"

    // 与全 App 共用同一套连接池（见 BoxHttp），不另起一套。
    private val client = BoxHttp.withTimeouts(
        connectMs = 10_000,
        readMs = 10_000,
        writeMs = 10_000,
    )
    private val jsonType = "application/json".toMediaType()

    // 邮件正文转纯文本：每次收信都要跑，正则静态化只编译一次。
    private val SCRIPT_STYLE = Regex(
        "<(script|style)[^>]*>.*?</\\1>",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )
    private val TAG = Regex("<[^>]+>")

    data class Session(
        val address: String,
        val password: String,
        val accountId: String,
        val token: String,
    )

    data class Mail(
        val id: String,
        val fromName: String,
        val fromAddress: String,
        val subject: String,
        val preview: String,
        val createdAt: String,
        val seen: Boolean,
        val body: String = "",
    )

    class ApiException(message: String) : Exception(message)

    suspend fun domains(): List<String> = withContext(Dispatchers.IO) {
        val root = get("$BASE/domains")
        val members = root.optJSONArray("hydra:member") ?: JSONArray()
        (0 until members.length()).mapNotNull { members.optJSONObject(it)?.optString("domain")?.takeIf { s -> s.isNotBlank() } }
    }

    suspend fun createSession(): Session = withContext(Dispatchers.IO) {
        val available = domains()
        if (available.isEmpty()) throw ApiException("没有可用域名")
        val domain = available.random()
        val address = randomString(10, "abcdefghijklmnopqrstuvwxyz0123456789") + "@" + domain
        val password = "pwd_" + randomString(8, "abcdefghijklmnopqrstuvwxyz0123456789")

        val created = postJson(
            "$BASE/accounts",
            JSONObject().put("address", address).put("password", password).toString(),
        )
        val accountId = created.optString("id")
        val realAddress = created.optString("address").ifBlank { address }
        if (accountId.isBlank()) throw ApiException("创建账户失败")

        var token: String? = null
        repeat(3) { attempt ->
            val body = runCatching {
                postJson(
                    "$BASE/token",
                    JSONObject().put("address", realAddress).put("password", password).toString(),
                )
            }.getOrNull()
            token = body?.optString("token")?.takeIf { it.isNotBlank() }
            if (token != null) return@repeat
            if (attempt < 2) Thread.sleep(500)
        }
        Session(realAddress, password, accountId, token ?: throw ApiException("令牌获取失败"))
    }

    suspend fun refreshToken(address: String, password: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            postJson(
                "$BASE/token",
                JSONObject().put("address", address).put("password", password).toString(),
            ).optString("token").takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    suspend fun messages(token: String): List<Mail> = withContext(Dispatchers.IO) {
        val root = get("$BASE/messages", token)
        val members = root.optJSONArray("hydra:member") ?: JSONArray()
        (0 until members.length()).mapNotNull { index ->
            members.optJSONObject(index)?.toMail()
        }
    }

    suspend fun message(token: String, id: String): Mail? = withContext(Dispatchers.IO) {
        runCatching { get("$BASE/messages/${encodePath(id)}", token).toMail(withBody = true) }.getOrNull()
    }

    suspend fun deleteAccount(session: Session): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url("$BASE/accounts/${encodePath(session.accountId)}")
                .header("Authorization", "Bearer ${session.token}")
                .delete()
                .build()
            client.newCall(request).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    private fun JSONObject.toMail(withBody: Boolean = false): Mail {
        val from = optJSONObject("from")
        val body = if (withBody) {
            val text = optString("text").trim()
            if (text.isNotEmpty()) text
            else (optJSONArray("html")?.let { array ->
                (0 until array.length()).mapNotNull { array.optString(it) }.joinToString("\n\n")
            } ?: "").let(::stripHtml).ifBlank { "(无内容)" }
        } else ""
        return Mail(
            id = optString("id"),
            fromName = from?.optString("name")?.takeIf { it.isNotBlank() }
                ?: from?.optString("address")?.substringBefore('@') ?: "未知",
            fromAddress = from?.optString("address") ?: "unknown",
            subject = optString("subject").ifBlank { "(无主题)" },
            preview = optString("preview").ifBlank { optString("intro") },
            createdAt = optString("createdAt"),
            seen = optBoolean("seen"),
            body = body,
        )
    }

    private fun stripHtml(html: String): String = html
        .replace(SCRIPT_STYLE, "")
        .replace(TAG, "")
        .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&amp;", "&").replace("&quot;", "\"").trim()

    private fun get(url: String, token: String? = null): JSONObject {
        val builder = Request.Builder().url(url)
        if (token != null) builder.header("Authorization", "Bearer $token")
        client.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                if (response.code == 401) throw ApiException("会话已过期")
                throw ApiException("请求失败 ${response.code}")
            }
            return JSONObject(text)
        }
    }

    private fun postJson(url: String, body: String): JSONObject {
        val request = Request.Builder()
            .url(url)
            .post(body.toRequestBody(jsonType))
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val desc = runCatching { JSONObject(text).optString("hydra:description") }.getOrNull()
                throw ApiException(desc?.takeIf { it.isNotBlank() } ?: "请求失败 ${response.code}")
            }
            return JSONObject(text)
        }
    }

    private fun randomString(length: Int, alphabet: String): String =
        (1..length).map { alphabet.random() }.joinToString("")

    private fun encodePath(value: String): String = value.replace("/", "%2F").replace("?", "%3F")

    /** 会话保存在应用私有目录，重启 box 后仍能回到原邮箱。 */
    class Store(context: Context) {
        private val prefs = context.applicationContext
            .getSharedPreferences("box_temp_mail", Context.MODE_PRIVATE)

        var session: Session?
            get() {
                val address = prefs.getString("address", null) ?: return null
                val password = prefs.getString("password", null) ?: return null
                val accountId = prefs.getString("account_id", null) ?: return null
                val token = prefs.getString("token", null) ?: return null
                return Session(address, password, accountId, token)
            }
            set(value) {
                if (value == null) {
                    prefs.edit().clear().apply()
                } else {
                    prefs.edit()
                        .putString("address", value.address)
                        .putString("password", value.password)
                        .putString("account_id", value.accountId)
                        .putString("token", value.token)
                        .apply()
                }
            }

        fun updateToken(token: String) {
            prefs.edit().putString("token", token).apply()
        }
    }
}
