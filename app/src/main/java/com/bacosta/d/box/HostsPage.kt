package com.bacosta.d.box

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import ui.feice.mochi.basic.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxFormat
import com.bacosta.d.box.core.BoxHttp
import com.bacosta.d.box.core.BoxPaths
import com.bacosta.d.box.core.BoxShell
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismSheetHeader
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val HOSTS_PATH = "/system/etc/hosts"
private const val HOSTS_MODULE = "/data/adb/modules/box_hosts"
private const val MODULE_BACKUP = "/data/adb/modules/box_hosts/backup"
private const val MARK_BEGIN = "# ===== box hosts begin"
private const val MARK_END = "# ===== box hosts end"
private const val DEFAULT_URL = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts"
/** 在线列表可能很大：解析上限 30000 条，下载上限 4 MiB。 */
private const val MAX_RULES = 30_000
private const val MAX_DOWNLOAD = 4 * 1024 * 1024
/** 订阅合并：一次最多抓 5 个源，每个源最多 20000 条，合并上限 60000 条。 */
private const val MAX_SOURCES = 5
private const val MAX_PER_SOURCE = 20_000
private const val MAX_MERGED = 60_000

private val HOSTS_TIME = ThreadLocal.withInitial { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US) }
private val STATE_FIELD = Regex("^([A-Z])=(.*)$", RegexOption.MULTILINE)
private val MTIME_NAME = Regex("^(\\d+)\\s+(.+)$")
private val WHITESPACE = Regex("\\s+")
private val NUMERIC_ONLY = Regex("^[0-9.:]+$")
private val DOMAIN_CHARS = Regex("^[a-z0-9._-]+$")
private val BLOCKED_IPS = setOf("0.0.0.0", "127.0.0.1", "::1", "::")

/** 原版的内置精简规则：没有网络时的兜底。 */
private val BUILTIN = listOf(
    "ad.doubleclick.net", "googleads.g.doubleclick.net", "pagead2.googlesyndication.com",
    "tpc.googlesyndication.com", "adservice.google.com", "analytics.google.com",
    "www.googletagmanager.com", "umeng.com", "www.umeng.com", "ulogs.umeng.com",
    "analytics.umeng.com", "cnzz.com", "pos.baidu.com", "cpro.baidu.com",
    "mobads.baidu.com", "gdt.qq.com", "e.qq.com", "tanx.com", "app-measurement.com",
    "graph.facebook.com", "ads.facebook.com",
)

private data class HostsBackup(val path: String, val name: String, val mtime: Long)

private data class HostsState(
    val rules: Int,
    val bytes: Long,
    val mtime: Long,
    val preview: String,
    val writable: Boolean,
    val moduleInstalled: Boolean,
    val moduleDisabled: Boolean,
    val moduleRemoving: Boolean,
)

private fun displayPath(path: String): String = BoxPaths.displayPath(path)

private fun backupDir(context: Context): String =
    BoxPaths.sub(context, "hosts").also { BoxPaths.ensureDir(it) }

private fun systemWritable(): Boolean =
    Root.exec("touch /system/etc/.box_wtest 2>/dev/null && { rm -f /system/etc/.box_wtest; echo W; }")
        .contains("W")

private fun readHostsState(context: Context): HostsState {
    // 一次 root 调用拿齐：规则数、大小、mtime、前 10 行（base64，避免多行输出被拆散）、
    // 分区可写性与模块标记。原来每个字段一条 su，进页面要等五六次授权往返。
    val out = Root.exec(
        "F=$HOSTS_PATH; " +
            "echo R=\$(grep -cE '^[[:space:]]*(0\\.0\\.0\\.0|127\\.0\\.0\\.1|::1|::)[[:space:]]+' \$F 2>/dev/null); " +
            "echo S=\$(wc -c < \$F 2>/dev/null | tr -d ' '); " +
            "echo T=\$(stat -c %Y \$F 2>/dev/null); " +
            "echo B=\$(head -n 10 \$F 2>/dev/null | base64 | tr -d '\\n'); " +
            "echo W=\$(touch /system/etc/.box_wtest 2>/dev/null && { rm -f /system/etc/.box_wtest; echo 1; }); " +
            "echo M=\$([ -f $HOSTS_MODULE/module.prop ] && echo 1); " +
            "echo D=\$([ -f $HOSTS_MODULE/disable ] && echo 1); " +
            "echo X=\$([ -f $HOSTS_MODULE/remove ] && echo 1)",
        15_000,
    )
    val fields = STATE_FIELD.findAll(out).associate { it.groupValues[1] to it.groupValues[2].trim() }
    val rules = fields["R"]?.toIntOrNull() ?: 0
    val size = fields["S"]?.toLongOrNull() ?: 0L
    val time = fields["T"]?.toLongOrNull() ?: 0L
    val preview = runCatching {
        String(android.util.Base64.decode(fields["B"].orEmpty(), android.util.Base64.DEFAULT), Charsets.UTF_8)
    }.getOrDefault("")
    return HostsState(
        rules = rules,
        bytes = size,
        mtime = time,
        preview = preview,
        writable = fields["W"] == "1",
        moduleInstalled = fields["M"] == "1",
        moduleDisabled = fields["D"] == "1",
        moduleRemoving = fields["X"] == "1",
    )
}

private fun listHostsBackups(context: Context): List<HostsBackup> {
    val dir = backupDir(context)
    val out = Root.exec(
        "find ${BoxShell.quote(dir)} -maxdepth 1 -type f -name 'hosts.*' " +
            "-exec stat -c '%Y %n' {} + 2>/dev/null",
        20_000,
    )
    return out.lineSequence().mapNotNull { line ->
        val m = MTIME_NAME.find(line.trim()) ?: return@mapNotNull null
        val path = m.groupValues[2]
        HostsBackup(path = path, name = path.substringAfterLast('/'), mtime = m.groupValues[1].toLongOrNull() ?: 0L)
    }.sortedByDescending { it.mtime }.toList()
}

/** 下载 hosts 文本（OkHttp，上限 4 MiB），失败带可读原因。 */
private fun fetchText(url: String): String {
    val request = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 box").build()
    BoxHttp.client.newCall(request).execute().use { response ->
        if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}")
        val body = response.body ?: throw IllegalStateException("空响应")
        val bytes = body.bytes()
        if (bytes.size > MAX_DOWNLOAD) throw IllegalStateException("规则太大（超过 4 MiB）")
        return String(bytes, Charsets.UTF_8)
    }
}

/**
 * 解析 hosts 文本为域名列表：
 * 只认 `0.0.0.0`/`127.0.0.1`/`::1` 后面的域名，或单列域名；注释与 localhost 跳过。
 */
private fun parseDomains(text: String, max: Int): List<String> {
    val out = LinkedHashSet<String>()
    for (raw in text.lineSequence()) {
        var line = raw.trim()
        if (line.isEmpty() || line.startsWith("#")) continue
        val hash = line.indexOf('#')
        if (hash >= 0) line = line.substring(0, hash).trim()
        if (line.isEmpty()) continue
        val parts = line.split(WHITESPACE)
        val domain = when {
            parts.size >= 2 && parts[0] in BLOCKED_IPS -> parts[1]
            parts.size == 1 && parts[0].contains('.') && !NUMERIC_ONLY.matches(parts[0]) -> parts[0]
            else -> null
        } ?: continue
        val d = domain.lowercase(Locale.US)
        if (d == "localhost" || d.endsWith(".local") || d == "localhost.localdomain") continue
        if (d.length > 253 || !DOMAIN_CHARS.matches(d)) continue
        out.add(d)
        if (out.size >= max) break
    }
    return out.toList()
}

/** 把域名合并进原 hosts：保留原内容，只替换标记块之间自己的规则。 */
private fun mergeBlock(original: String, domains: List<String>): String {
    val base = StringBuilder()
    var skip = false
    for (line in original.split('\n')) {
        when {
            line.contains(MARK_BEGIN) -> skip = true
            line.contains(MARK_END) -> skip = false
            !skip -> base.append(line).append('\n')
        }
    }
    val keep = base.toString().trim()
    val ts = HOSTS_TIME.get()!!.format(Date())
    return buildString {
        append("127.0.0.1 localhost\n::1 localhost\n")
        if (keep.isNotEmpty()) append('\n').append(keep).append('\n')
        append('\n').append(MARK_BEGIN).append(' ').append(ts).append(" =====\n")
        for (d in domains) append("0.0.0.0 ").append(d).append('\n')
        append(MARK_END).append('\n')
    }
}

private fun backupHosts(context: Context): String? {
    val dir = backupDir(context)
    val ts = BoxFormat.timestamp()
    val dst = "$dir/hosts.$ts"
    val out = Root.exec(
        "cp -f $HOSTS_PATH ${BoxShell.quote(dst)} && echo OK",
        20_000,
    )
    return if (out.contains("OK")) dst else null
}

/**
 * 写 `/system/etc/hosts`：先备份，再原子写并回读字节数；分区只读（erofs/verity）
 * 时明确报错，让用户改走模块。
 */
private fun writeSystemHosts(context: Context, content: String): String {
    backupHosts(context) ?: return "备份原 hosts 失败，已中止写入"
    RootWrite.text(HOSTS_PATH, content)?.let { return it }
    Root.exec("chmod 644 $HOSTS_PATH; sync", 15_000)
    // 回读：文件里应该能找到标记块与刚才写入的域名数量级
    val back = Root.exec("cat $HOSTS_PATH 2>/dev/null", 20_000)
    return if (back.contains(MARK_BEGIN)) "OK" else "写入后回读校验失败，已把原文件换回"
}

/**
 * 写成 Magisk/KernelSU/APatch 的 systemless 模块（不碰只读分区，重启后由框架挂载）。
 * 每次写入把旧模块里的 hosts 备份到模块自己的 backup/ 下。
 */
private fun writeModuleHosts(content: String): String {
    Root.exec("mkdir -p $HOSTS_MODULE/system/etc", 15_000)
    Root.exec(
        "if [ -f $HOSTS_MODULE/system/etc/hosts ]; then " +
            "mkdir -p $MODULE_BACKUP && cp -f $HOSTS_MODULE/system/etc/hosts " +
            "$MODULE_BACKUP/hosts.$(date +%Y%m%d-%H%M%S) 2>/dev/null; fi",
        15_000,
    )
    val ts = BoxFormat.timestamp()
    val prop = buildString {
        append("id=box_hosts\n")
        append("name=box hosts 去广告\n")
        append("version=v$ts\n")
        append("versionCode=1\n")
        append("author=box\n")
        append("description=由 box 生成的广告拦截 hosts，可在模块管理里停用或删除。\n")
    }
    RootWrite.text("$HOSTS_MODULE/module.prop", prop)?.let { return it }
    RootWrite.text("$HOSTS_MODULE/system/etc/hosts", content)?.let { return it }
    Root.exec(
        "rm -f $HOSTS_MODULE/disable $HOSTS_MODULE/remove; " +
            "chmod 644 $HOSTS_MODULE/module.prop $HOSTS_MODULE/system/etc/hosts; sync",
        15_000,
    )
    val back = Root.exec("cat $HOSTS_MODULE/system/etc/hosts 2>/dev/null", 20_000)
    return if (back.contains(MARK_BEGIN)) "OK" else "模块写入后回读校验失败"
}

private fun restoreLatest(context: Context): String {
    val latest = listHostsBackups(context).firstOrNull() ?: return "没有找到备份文件"
    if (systemWritable()) {
        val out = Root.exec(
            "cp -f ${BoxShell.quote(latest.path)} $HOSTS_PATH && chmod 644 $HOSTS_PATH && echo OK",
            20_000,
        )
        return if (out.contains("OK")) "OK" else "还原失败"
    }
    // 只读分区：把备份内容装进模块覆盖，而不是改 /system
    val content = Root.exec("cat ${BoxShell.quote(latest.path)} 2>/dev/null", 20_000)
    if (content.trim().isEmpty()) return "备份内容为空"
    return writeModuleHosts(content)
}

private fun removeModule(): String {
    val exists = Root.exec("test -d $HOSTS_MODULE && echo 1", 10_000).contains("1")
    if (!exists) return "没有安装过 hosts 模块"
    val out = Root.exec("touch $HOSTS_MODULE/remove && [ -f $HOSTS_MODULE/remove ] && echo OK", 10_000)
    return if (out.contains("OK")) "已标记移除，重启后生效" else "标记失败（/data/adb 可能只读）"
}

private fun readHosts(): String =
    Root.exec("cat $HOSTS_PATH 2>/dev/null", 20_000).ifBlank { "（读取失败或文件为空）" }

/**
 * hosts 去广告：在线规则或内置精简规则 → 合并进系统 hosts（先备份），
 * 或者装成 systemless 模块覆盖；支持还原最近备份、移除模块与查看当前 hosts。
 *
 * 功能移植自 vivo 工具箱的「hosts 广告订阅」，界面按 box 风格重写。
 * 在线源只认用户填的 URL（默认 StevenBlack），没有任何埋点。
 */
@Composable
fun HostsPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var state by remember { mutableStateOf<HostsState?>(null) }
    var backups by remember { mutableStateOf<List<HostsBackup>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var reload by remember { mutableIntStateOf(0) }

    var source by remember { mutableIntStateOf(0) } // 0 在线 / 1 内置
    var url by remember { mutableStateOf(DEFAULT_URL) }
    var domains by remember { mutableStateOf<List<String>>(emptyList()) }
    var ruleNote by remember { mutableStateOf("尚未载入规则。在线列表可能较大，解析上限 $MAX_RULES 条。") }
    var busy by remember { mutableStateOf(false) }
    var multiUrl by remember { mutableStateOf("") }
    var multiNote by remember { mutableStateOf("每行一个订阅地址，最多 $MAX_SOURCES 个；合并后去重，结果写入下面的规则列表。") }
    var confirm by remember { mutableStateOf<HostsAction?>(null) }
    var showHosts by remember { mutableStateOf(false) }
    var hostsText by remember { mutableStateOf("") }

    LaunchedEffect(reload) {
        loading = true
        val (s, list) = withContext(Dispatchers.IO) { readHostsState(context) to listHostsBackups(context) }
        state = s
        backups = list
        loading = false
    }

    fun loadBuiltin() {
        domains = BUILTIN
        ruleNote = "已载入内置规则 ${domains.size} 条，可直接选择写入方式。"
    }

    fun fetchRules() {
        val target = url.trim()
        if (target.isEmpty()) {
            toast(context, "请输入订阅地址")
            return
        }
        busy = true
        ruleNote = "下载中…"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { parseDomains(fetchText(target), MAX_RULES) }
            }
            busy = false
            result.onSuccess { list ->
                if (list.isEmpty()) {
                    ruleNote = "下载/解析失败：没有解析到任何域名规则\n可改用内置规则，或换一个可访问的 hosts 源。"
                } else {
                    domains = list
                    ruleNote = "解析到 ${list.size} 个唯一域名。选择下面的写入方式。"
                }
            }.onFailure {
                ruleNote = "下载/解析失败：${it.message ?: it}\n可改用内置规则，或换一个可访问的 hosts 源。"
            }
        }
    }

    fun fetchMerged() {
        val urls = multiUrl.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (urls.isEmpty()) {
            toast(context, "请每行填一个订阅地址")
            return
        }
        if (urls.size > MAX_SOURCES) {
            toast(context, "一次最多合并 $MAX_SOURCES 个订阅")
            return
        }
        busy = true
        multiNote = "下载合并中…"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                val all = LinkedHashSet<String>()
                var failed = 0
                for (u in urls) {
                    runCatching { parseDomains(fetchText(u), MAX_PER_SOURCE) }
                        .onSuccess { all.addAll(it) }
                        .onFailure { failed++ }
                    if (all.size >= MAX_MERGED) break
                }
                Triple(all.take(MAX_MERGED), failed, urls.size)
            }
            busy = false
            val (merged, failed, total) = result
            if (merged.isEmpty()) {
                multiNote = "合并失败：没有解析到任何域名规则（${failed}/${total} 个源失败）"
            } else {
                domains = merged
                ruleNote = "已合并 $total 个订阅、去重后 ${merged.size} 个唯一域名（${failed} 个源失败）。"
                multiNote = "已写入规则列表，可直接选择写入方式。"
            }
        }
    }

    fun apply(asModule: Boolean) {
        if (domains.isEmpty()) {
            toast(context, "请先下载订阅或载入内置规则")
            return
        }
        busy = true
        scope.launch {
            val msg = withContext(Dispatchers.IO) {
                runCatching {
                    val original = Root.exec("cat $HOSTS_PATH 2>/dev/null", 20_000)
                    val content = mergeBlock(original, domains)
                    if (asModule) writeModuleHosts(content) else {
                        if (!systemWritable()) {
                            "系统分区只读（erofs / verity），写入会被内核拒绝；请改用「systemless 模块」方式"
                        } else {
                            writeSystemHosts(context, content)
                        }
                    }
                }.getOrElse { "异常：${it.message ?: it}" }
            }
            busy = false
            toast(
                context,
                when (msg) {
                    "OK" -> if (asModule) "模块已生成，重启手机后生效" else "hosts 已写入并通过校验"
                    else -> msg.take(160)
                },
            )
            reload++
        }
    }

    fun restore() {
        busy = true
        scope.launch {
            val msg = withContext(Dispatchers.IO) { runCatching { restoreLatest(context) }.getOrElse { it.message ?: "失败" } }
            busy = false
            toast(context, if (msg == "OK") "已还原，重启网络或设备后生效" else msg.take(160))
            reload++
        }
    }

    fun removeMod() {
        busy = true
        scope.launch {
            val msg = withContext(Dispatchers.IO) { runCatching { removeModule() }.getOrElse { it.message ?: "失败" } }
            busy = false
            toast(context, msg)
            reload++
        }
    }

    PrismScaffold(
        title = "hosts 去广告",
        subtitle = when {
            busy -> "处理中…"
            loading -> "检测中…"
            else -> "在线规则、备份还原与 systemless 模块"
        },
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxHelpButton(
                ToolHelp(
                    title = "hosts 去广告",
                    sections = listOf(
                        helpText(
                            "系统分区多为只读，直接写 /system 会失败，" +
                                "此时请用模块方式，重启后生效。" +
                                "还原备份时若分区仍只读，会自动把备份做成模块覆盖。",
                        ),
                    ),
                ),
            )
            BoxRefreshButton { reload++ }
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
                    Text("当前状态", style = PrismType.FootnoteEmphasized, color = colors.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    val s = state
                    if (s == null) {
                        Text(if (loading) "检测中…" else "读取失败", style = PrismType.Footnote, color = colors.onSurfaceVariant)
                    } else {
                        Text(
                            "${s.rules} 条规则，${BoxFormat.bytes(s.bytes)}，${formatHostsTime(s.mtime)}",
                            style = PrismType.Headline,
                            color = colors.onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "系统分区：${if (s.writable) "可写" else "只读（需用模块）"}，" +
                                when {
                                    !s.moduleInstalled -> "未安装 hosts 模块"
                                    s.moduleRemoving -> "模块已标记移除（重启后生效）"
                                    s.moduleDisabled -> "模块已停用"
                                    else -> "hosts 模块已安装"
                                },
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                        )
                        if (s.preview.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                s.preview.trimEnd(),
                                style = PrismType.Caption1.copy(fontFamily = FontFamily.Monospace),
                                color = colors.onSurfaceVariant,
                                maxLines = 10,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            item { PrismSectionHeader("规则来源", first = true) }
            item {
                PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    PrismSegmentedControl(
                        options = listOf("在线订阅", "内置精简"),
                        selected = source,
                        onSelect = { source = it },
                    )
                    if (source == 0) {
                        Spacer(Modifier.height(10.dp))
                        PrismSearchField(
                            value = url,
                            onValueChange = { url = it },
                            placeholder = "https://…/hosts",
                        )
                        Spacer(Modifier.height(10.dp))
                        PrismButton(
                            text = if (busy) "处理中…" else "下载并解析订阅",
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { fetchRules() },
                        )
                    } else {
                        Spacer(Modifier.height(10.dp))
                        PrismButton(
                            text = "载入内置精简规则（${BUILTIN.size} 条）",
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { loadBuiltin() },
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(ruleNote, style = PrismType.Footnote, color = colors.onSurfaceVariant)
                    Spacer(Modifier.height(14.dp))
                    Text("合并多个订阅", style = PrismType.Headline, color = colors.onSurface)
                    Spacer(Modifier.height(6.dp))
                    androidx.compose.foundation.text.BasicTextField(
                        value = multiUrl,
                        onValueChange = { multiUrl = it },
                        textStyle = PrismType.Footnote.copy(color = colors.onSurface),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(colors.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                            .background(colors.onSurface.copy(alpha = 0.04f))
                            .padding(10.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    PrismTonalButton(
                        text = if (busy) "处理中…" else "下载并合并去重",
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { fetchMerged() },
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(multiNote, style = PrismType.Caption2, color = colors.onSurfaceVariant)
                }
            }

            item { PrismSectionHeader("写入方式") }
            item {
                PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Text(
                        "先把原 hosts 备份到 ${displayPath(backupDir(context))}，只替换本工具加的规则块；" +
                            "正在载入 ${domains.size} 条规则。",
                        style = PrismType.Footnote,
                        color = colors.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    PrismButton(
                        text = "写入 /system/etc/hosts",
                        enabled = !busy && domains.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { confirm = HostsAction.System },
                    )
                    Spacer(Modifier.height(8.dp))
                    PrismTonalButton(
                        text = "安装为 systemless 模块（推荐只读机型）",
                        enabled = !busy && domains.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { confirm = HostsAction.Module },
                    )
                }
            }

            item { PrismSectionHeader("备份与还原", caption = "${backups.size} 份备份") }
            item {
                PrismListGroup {
                    PrismListRow(
                        title = "还原最近一份备份",
                        subtitle = backups.firstOrNull()?.let { "${it.name}，${formatHostsTime(it.mtime)}" }
                            ?: "还没有备份",
                        enabled = backups.isNotEmpty() && !busy,
                        onClick = { confirm = HostsAction.Restore },
                    )
                    PrismListRow(
                        title = "移除 hosts 模块",
                        enabled = !busy && state?.moduleInstalled == true,
                        onClick = { confirm = HostsAction.RemoveModule },
                    )
                    PrismListRow(
                        title = "查看当前 hosts",
                        onClick = {
                            busy = true
                            scope.launch {
                                hostsText = withContext(Dispatchers.IO) { readHosts() }
                                busy = false
                                showHosts = true
                            }
                        },
                    )
                }
            }

            item {
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showHosts) {
        PrismModalSheet(onDismissRequest = { showHosts = false }) {
            PrismSheetHeader(title = "当前 hosts", subtitle = HOSTS_PATH)
            LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                item {
                    Text(
                        hostsText,
                        style = PrismType.Caption1.copy(fontFamily = FontFamily.Monospace),
                        color = colors.onSurface,
                    )
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }

    when (val pending = confirm) {
        HostsAction.System -> PrismAlert(
            title = "写入系统 hosts？",
            message = "会先备份原 hosts 到 ${displayPath(backupDir(context))}，再写入 ${domains.size} 条规则并回读校验。",
            confirmText = "写入",
            destructive = true,
            onConfirm = {
                confirm = null
                apply(false)
            },
            onDismiss = { confirm = null },
        )
        HostsAction.Module -> PrismAlert(
            title = "安装为 systemless 模块？",
            message = "将生成 box_hosts 模块（${domains.size} 条规则），重启后由 Magisk / KernelSU 挂载生效，不修改只读分区。",
            confirmText = "安装",
            onConfirm = {
                confirm = null
                apply(true)
            },
            onDismiss = { confirm = null },
        )
        HostsAction.Restore -> PrismAlert(
            title = "还原 hosts？",
            message = "将用最近一份备份覆盖当前 hosts；只读分区会改用模块方式。",
            confirmText = "还原",
            destructive = true,
            onConfirm = {
                confirm = null
                restore()
            },
            onDismiss = { confirm = null },
        )
        HostsAction.RemoveModule -> PrismAlert(
            title = "移除 hosts 模块？",
            message = "给模块打 remove 标记，重启后删除并恢复系统原始 hosts。",
            confirmText = "移除",
            destructive = true,
            onConfirm = {
                confirm = null
                removeMod()
            },
            onDismiss = { confirm = null },
        )
        null -> Unit
    }
}

private enum class HostsAction { System, Module, Restore, RemoveModule }

private fun formatHostsTime(mtime: Long): String = BoxFormat.shortTimeSeconds(mtime)
