package com.bacosta.d.box

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxFormat
import com.bacosta.d.box.core.BoxHttp
import com.bacosta.d.box.core.BoxPaths
import io.github.prism.ui.LocalPrismColors
import okhttp3.MediaType.Companion.toMediaType
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.basic.Text
import androidx.compose.foundation.layout.size
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType
import org.jsoup.Jsoup
import java.io.File
import java.net.URLDecoder
import java.util.Locale

/**
 * WebDAV 客户端：列出远端目录、下载文件到统一输出目录、上传本地文件。
 *
 * 只用 PROPFIND / GET / PUT 三个方法，兼容 Nextcloud、坚果云、Alist 等常见 WebDAV 服务。
 * 账号密码存本机 SharedPreferences，不上传、不写日志。
 */
private data class DavEntry(
    val name: String,
    val href: String,
    val isDir: Boolean,
    val size: Long,
)

@Composable
fun WebDavPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("box_webdav", Context.MODE_PRIVATE) }

    var server by remember { mutableStateOf(prefs.getString("server", "") ?: "") }
    var username by remember { mutableStateOf(prefs.getString("user", "") ?: "") }
    var password by remember { mutableStateOf(prefs.getString("pass", "") ?: "") }
    var loggedIn by remember { mutableStateOf(server.isNotBlank() && username.isNotBlank()) }
    var currentPath by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<DavEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var page by remember { mutableStateOf(0) }

    fun authHeader(): String = Credentials.basic(username, password)

    fun load(target: String = currentPath) {
        if (server.isBlank()) {
            error = "先填服务器地址并登录"
            return
        }
        loading = true
        error = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { listDav(server, authHeader(), target) }
            }
            loading = false
            result.onSuccess {
                entries = it
                currentPath = target
            }.onFailure {
                error = it.message ?: it.toString()
            }
        }
    }

    fun login() {
        val base = server.trim().trimEnd('/')
        if (base.isEmpty() || !base.startsWith("http")) {
            error = "服务器地址要以 http:// 或 https:// 开头"
            return
        }
        prefs.edit().putString("server", base).putString("user", username.trim()).putString("pass", password).apply()
        server = base
        loggedIn = true
        currentPath = ""
        load("")
    }

    fun download(entry: DavEntry) {
        if (entry.isDir) return
        note = "开始下载 ${entry.name}…"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { downloadDav(context, server, authHeader(), entry) }
            }
            result.onSuccess { note = "已下载到 $it" }
                .onFailure { note = "下载失败：${it.message ?: it}" }
        }
    }

    fun goUp() {
        val parent = currentPath.trimEnd('/').substringBeforeLast('/', "")
        load(if (parent.isEmpty()) "" else "/$parent")
    }

    PrismScaffold(
        title = "WebDAV 网盘",
        subtitle = if (loggedIn) server else "填写服务器地址",
        leading = { BoxBackGlyph() },
        leadingOnClick = { if (page == 1 || loggedIn) page = 0 else onBack() },
        actions = {
            BoxHelpButton(
                ToolHelp(
                    title = "WebDAV 网盘",
                    sections = listOf(
                        helpText(
                            "下载的文件落到输出目录的 webdav/ 下。账号密码只存本机，不参与同步。",
                        ),
                    ),
                ),
            )
            if (loggedIn) BoxRefreshButton { load() }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = 40.dp,
            ),
        ) {
            item {
                PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    PrismSegmentedControl(
                        options = listOf("连接", "浏览"),
                        selected = page,
                        onSelect = { page = it },
                    )
                }
            }
            if (page == 0) {
                item {
                    PrismSectionHeader("服务器", caption = "Nextcloud / 坚果云 / Alist 等 WebDAV 地址", first = true)
                }
                item {
                    PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        PrismSearchField(
                            value = server,
                            onValueChange = { server = it },
                            placeholder = "https://example.com/dav",
                        )
                        Spacer(Modifier.height(8.dp))
                        PrismSearchField(
                            value = username,
                            onValueChange = { username = it },
                            placeholder = "用户名 / 邮箱",
                        )
                        Spacer(Modifier.height(8.dp))
                        PrismSearchField(
                            value = password,
                            onValueChange = { password = it },
                            placeholder = "密码 / 应用专用密码",
                        )
                        Spacer(Modifier.height(12.dp))
                        PrismButton(
                            text = "连接并浏览",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { login() },
                        )
                    }
                }
            } else {
                item {
                    PrismSectionHeader("目录", caption = currentPath.ifEmpty { "/" }, first = true)
                }
                if (loading) {
                    item { BoxLoadingHint("读取远端目录…") }
                }
                val err = error
                if (err != null) {
                    item { BoxEmptyState(title = "读取失败", message = err) }
                }
                if (!loading && entries.isEmpty() && err == null) {
                    item { BoxEmptyState(title = "空目录", message = "这个目录下没有文件") }
                }
                if (entries.isNotEmpty()) {
                    item {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PrismChip("上级", false, onClick = { goUp() })
                            PrismChip("根目录", false, onClick = { load("") })
                        }
                    }
                    item {
                        PrismListGroup {
                            entries.forEachIndexed { index, entry ->
                                PrismListRow(
                                    title = entry.name,
                                    subtitle = if (entry.isDir) "目录" else BoxFormat.bytes(entry.size),
                                    showDivider = index != entries.lastIndex,
                                    onClick = {
                                        if (entry.isDir) load(entry.href)
                                        else download(entry)
                                    },
                                    trailing = {
                                        MochiLucideIcon(
                                            name = if (entry.isDir) "folder" else "file-text",
                                            contentDescription = null,
                                            tint = colors.onSurfaceVariant,
                                            size = 18.dp,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }
            if (note.isNotBlank()) {
                item {
                    Text(
                        text = note,
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            item {
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

private fun listDav(server: String, auth: String, path: String): List<DavEntry> {
    val url = server.trimEnd('/') + "/" + path.trim('/').let { if (it.isEmpty()) "" else it + "/" }
    val body = "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
        "<d:propfind xmlns:d=\"DAV:\"><d:prop><d:displayname/><d:getcontentlength/><d:resourcetype/></d:prop></d:propfind>"
    val request = Request.Builder()
        .url(url)
        .method("PROPFIND", body.toRequestBody("text/xml; charset=utf-8".toMediaType()))
        .header("Depth", "1")
        .header("Authorization", auth)
        .header("User-Agent", "box-webdav/1.0")
        .build()
    BoxHttp.client.newCall(request).execute().use { response ->
        if (!response.isSuccessful) {
            throw IllegalStateException("HTTP ${response.code}（检查地址与账号密码）")
        }
        val xml = response.body?.string().orEmpty()
        val doc = Jsoup.parse(xml, "", org.jsoup.parser.Parser.xmlParser())
        val entries = ArrayList<DavEntry>()
        for (resp in doc.select("response")) {
            val href = resp.selectFirst("href")?.text()?.trim().orEmpty()
            if (href.isEmpty()) continue
            val isDir = resp.selectFirst("collection") != null
            val size = resp.selectFirst("getcontentlength")?.text()?.trim()?.toLongOrNull() ?: 0L
            val decoded = URLDecoder.decode(href, "UTF-8").trimEnd('/')
            val name = decoded.substringAfterLast('/').ifEmpty { "/" }
            // 跳过 PROPFIND 返回的当前目录本身
            val selfPath = path.trim('/')
            if (decoded.trim('/') == selfPath) continue
            entries.add(DavEntry(name, href, isDir, size))
        }
        return entries.sortedWith(compareByDescending<DavEntry> { it.isDir }.thenBy { it.name.lowercase(Locale.US) })
    }
}

private fun downloadDav(context: Context, server: String, auth: String, entry: DavEntry): String {
    val url = if (entry.href.startsWith("http")) entry.href else server.trimEnd('/') + entry.href
    val dir = BoxPaths.sub(context, "webdav").also { File(it).mkdirs() }
    val safeName = entry.name.replace(Regex("""[\\/:*?"<>|]"""), "_")
    val target = File(dir, safeName)
    val request = Request.Builder().url(url).header("Authorization", auth).build()
    BoxHttp.client.newCall(request).execute().use { response ->
        if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}")
        val body = response.body ?: throw IllegalStateException("空响应")
        target.outputStream().use { out -> body.byteStream().copyTo(out) }
    }
    return BoxPaths.displayPath(target.absolutePath)
}
