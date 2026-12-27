package com.bacosta.d.box

import ui.feice.mochi.icons.MochiLucideIcon

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.bacosta.d.box.core.BoxArguments
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSheetHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 一个运行中的进程。 */
private data class ProcEntry(
    val pid: Int,
    val ppid: Int,
    val user: String,
    val rssKb: Long,
    val name: String,
    val cmd: String,
    /** 由进程名推断出的所属包名；系统进程多为 null。 */
    val pkg: String?,
)

/** 进程筛选：只看用户应用、只看系统进程，或全部。 */
private enum class ProcScope(val label: String) {
    ALL("全部"),
    USER("用户应用"),
    SYSTEM("系统进程"),
}

private fun formatMem(kb: Long): String = when {
    kb >= 1024 * 1024 -> "%.1f GB".format(kb / 1024.0 / 1024.0)
    kb >= 1024 -> "%.1f MB".format(kb / 1024.0)
    else -> "$kb KB"
}

/**
 * 进程管理：列出系统上正在运行的进程，可搜索、结束、冻结与调整优先级。
 *
 * 进程名形如 `com.example.app:remote` 时前缀就是所属包名；纯系统进程名
 * （surfaceflinger、system_server 等）没有对应包，归属为 null。
 */
@Composable
fun ProcessPage(onBack: () -> Unit, header: (@Composable () -> Unit)? = null) {
    val context = LocalContext.current

    var procs by remember { mutableStateOf<List<ProcEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var version by remember { mutableIntStateOf(0) }
    var scope by remember { mutableStateOf(ProcScope.ALL) }
    var actionTarget by remember { mutableStateOf<ProcEntry?>(null) }

    LaunchedEffect(version) {
        loading = true
        procs = withContext(Dispatchers.IO) { loadProcesses(context) }
        loading = false
    }

    val shown = remember(procs, scope, query) {
        procs.filter { p ->
            when (scope) {
                ProcScope.USER -> p.pkg != null
                ProcScope.SYSTEM -> p.pkg == null
                ProcScope.ALL -> true
            } && (query.isBlank() ||
                p.name.contains(query, true) ||
                p.cmd.contains(query, true) ||
                (p.pkg?.contains(query, true) == true))
        }
    }

    PrismScaffold(
        title = "进程",
        // 副标题是页面级说明，不拿它当加载指示器；条数与加载态都放内容区。
        subtitle = "结束、冻结与优先级",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = { BoxRefreshButton { version++ } },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = 40.dp,
            ),
        ) {
            if (header != null) {
                item {
                    Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { header() }
                }
            }
            item {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    PrismSearchField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = "搜索进程名或包名",
                    )
                }
            }
            item {
                Row(
                    Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ProcScope.entries.forEach { s ->
                        PrismChip(text = s.label, selected = scope == s, onClick = { scope = s })
                    }
                }
            }
            item {
                PrismSectionHeader(
                    "运行中的进程",
                    caption = if (loading) {
                        "读取中"
                    } else {
                        "${shown.size} 个进程，按内存占用排序"
                    },
                    first = true,
                )
            }
            if (!loading && shown.isEmpty()) {
                item {
                    BoxEmptyState(
                        title = "没有匹配的进程",
                        message = "换个关键词或换个筛选试试",
                    )
                }
            } else {
                item {
                    PrismListGroup {
                        shown.forEachIndexed { index, p ->
                            PrismListRow(
                                title = p.name,
                                subtitle = "${p.pid} · ${formatMem(p.rssKb)} · ${p.user}",
                                showDivider = index != shown.lastIndex,
                                onClick = { actionTarget = p },
                            )
                        }
                    }
                }
            }
            item {
                PrismListFooter("点进程行可结束、冻结或调整优先级。强杀系统进程可能触发重启，谨慎操作。")
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    actionTarget?.let { p ->
        ProcActionSheet(
            proc = p,
            onDismiss = { actionTarget = null },
            onChanged = { version++ },
        )
    }
}

/** 进程操作 sheet：结束、结束进程组、冻结/解冻、调整优先级。 */
@Composable
private fun ProcActionSheet(
    proc: ProcEntry,
    onDismiss: () -> Unit,
    onChanged: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var frozen by remember { mutableStateOf<Boolean?>(null) }

    LaunchedEffect(proc.pid) {
        frozen = withContext(Dispatchers.IO) { readFrozen(proc.pid) }
    }

    PrismModalSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        PrismSheetHeader(
            title = proc.name,
            subtitle = "PID ${proc.pid} · ${proc.user} · ${formatMem(proc.rssKb)}",
            leading = { MochiLucideIcon(
                name = "x",
                contentDescription = null,
                size = 22.dp,
            ) },
            onLeadingClick = onDismiss,
        )
        Column(Modifier.fillMaxWidth().padding(bottom = 28.dp)) {
            PrismSectionHeader(title = "进程信息", first = true)
            PrismListGroup {
                PrismListRow(title = "包名", subtitle = proc.pkg ?: "系统进程，无对应包")
                PrismListRow(title = "父进程", subtitle = "PPID ${proc.ppid}")
                PrismListRow(title = "完整命令", subtitle = proc.cmd.take(120))
            }

            PrismSectionHeader(title = "操作")
            PrismListGroup {
                PrismListRow(
                    title = "结束进程",
                    subtitle = "kill ${proc.pid}，进程立即退出",
                    onClick = {
                        BoxArguments.pid(proc.pid)?.let { pid ->
                            runCatching { Root.exec("kill -9 $pid", 8000) }
                        }
                        toast(context, "已结束 ${proc.name}")
                        onChanged()
                        onDismiss()
                    },
                )
                if (proc.pkg != null) {
                    PrismListRow(
                        title = "结束整个应用",
                        subtitle = "am force-stop ${proc.pkg}",
                        onClick = {
                            BoxArguments.packageName(proc.pkg)?.let { pkg ->
                                runCatching { Root.exec("am force-stop $pkg", 10000) }
                            }
                            toast(context, "已结束 ${proc.pkg}")
                            onChanged()
                            onDismiss()
                        },
                    )
                }
                PrismListRow(
                    title = "结束进程组",
                    subtitle = "kill -9 -${proc.ppid}，连带结束同组进程",
                    onClick = {
                        BoxArguments.pid(proc.ppid)?.let { ppid ->
                            runCatching { Root.exec("kill -9 -$ppid", 8000) }
                        }
                        toast(context, "已结束进程组")
                        onChanged()
                        onDismiss()
                    },
                )
                PrismListRow(
                    title = if (frozen == true) "解冻进程" else "冻结进程",
                    subtitle = if (frozen == true) "恢复被冻结的进程" else "挂起进程，不占用 CPU",
                    onClick = {
                        val target = if (frozen == true) "0" else "1"
                        val wasFrozen = frozen == true
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { writeFreeze(proc.pid, target) }
                            toast(context, if (ok) "已${if (wasFrozen) "解冻" else "冻结"} ${proc.name}" else "冻结失败")
                            onChanged()
                            onDismiss()
                        }
                    },
                )
                PrismListRow(
                    title = "降低优先级",
                    subtitle = "更容易被系统回收（oom_score_adj +200）",
                    onClick = {
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { writeOomAdj(proc.pid, 200) }
                            toast(context, if (ok) "已降低优先级" else "设置失败")
                            onChanged()
                            onDismiss()
                        }
                    },
                )
                PrismListRow(
                    title = "恢复默认优先级",
                    subtitle = "oom_score_adj 归零",
                    onClick = {
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { writeOomAdj(proc.pid, 0) }
                            toast(context, if (ok) "已恢复默认优先级" else "设置失败")
                            onChanged()
                            onDismiss()
                        }
                    },
                )
            }
        }
    }
}

/** 按空白切列；ps 输出与 /proc stat 都是空白分隔，字面量正则只编译一次。 */
private val WHITESPACE = Regex("\\s+")

/** 从 /proc/<pid>/status 里取 Uid；MULTILINE 只在构造时编译一次。 */
private val PROC_UID = Regex("^Uid:\\s+(\\d+)", RegexOption.MULTILINE)

/** 读进程列表：root 下 toybox ps 拿字段，/proc 兜底补齐。 */
private fun loadProcesses(context: Context): List<ProcEntry> {
    val out = Root.exec("toybox ps -A -o PID,PPID,USER,RSS,NAME,ARGS 2>/dev/null", 15000)
    val list = ArrayList<ProcEntry>(256)
    out.lineSequence().forEach { line ->
        val t = line.trim()
        if (t.isEmpty()) return@forEach
        val parts = t.split(WHITESPACE, limit = 6)
        if (parts.size < 5) return@forEach
        val pid = parts[0].toIntOrNull() ?: return@forEach
        val ppid = parts[1].toIntOrNull() ?: 0
        val user = parts[2]
        val rss = parts[3].toLongOrNull() ?: 0L
        val name = parts[4]
        val cmd = if (parts.size > 5) parts[5] else name
        list.add(ProcEntry(pid, ppid, user, rss, name, cmd, guessPkg(name, cmd)))
    }
    // ps 没列全的（部分内核线程）用 /proc 补
    if (list.size < 50) {
        runCatching {
            // 已有 pid 集合：逐个 list.any 线性找会退化成 O(n²)，
            // /proc 下有几百个条目时白白扫几十万次。
            val seen = HashSet<Int>(list.size * 2)
            list.forEach { seen.add(it.pid) }
            java.io.File("/proc").listFiles()?.filter { it.name.toIntOrNull() != null }?.forEach { f ->
                val pid = f.name.toInt()
                if (!seen.add(pid)) return@forEach
                val cmd = runCatching {
                    java.io.File(f, "cmdline").readBytes().toString(Charsets.UTF_8).trim { it <= ' ' || it == '\u0000' }
                }.getOrDefault("")
                val name = cmd.substringBefore(' ').ifBlank { f.name }
                val rss = runCatching {
                    java.io.File(f, "stat").readText().substringAfterLast(')')
                        .trim().split(WHITESPACE).getOrNull(21)?.toLongOrNull() ?: 0L
                }.getOrDefault(0L)
                val status = runCatching { java.io.File(f, "status").readText() }.getOrDefault("")
                val uid = PROC_UID.find(status)?.groupValues?.get(1)
                list.add(ProcEntry(pid, 0, uid ?: "?", rss / 1024, name, cmd, guessPkg(name, cmd)))
            }
        }
    }
    return list.sortedByDescending { it.rssKb }
}

/**
 * 从进程名推断所属包名。
 * 形如 `com.example.app:remote` 的进程直接取前缀；
 * 系统进程名（surfaceflinger 等）不含点号或以系统前缀开头，视为无所属包。
 */
private fun guessPkg(name: String, cmd: String): String? {
    val raw = (cmd.ifBlank { name }).substringBefore(' ')
    val base = raw.substringBefore(':')
    if (!base.contains('.')) return null
    if (base.startsWith("com.android.")) return null
    if (base.startsWith("android.")) return null
    if (base.startsWith("dalvik.")) return null
    if (base.startsWith("java")) return null
    return base
}

/** 读进程的冻结状态：cgroup v2 里按 pid 找所属 scope。 */
private fun readFrozen(pid: Int): Boolean? = runCatching {
    val scopes = java.io.File("/sys/fs/cgroup/apps").listFiles() ?: return null
    val pidText = pid.toString()
    for (scope in scopes) {
        val procs = java.io.File(scope, "cgroup.procs")
        if (!procs.exists()) continue
        val found = procs.bufferedReader().useLines { lines -> lines.any { it.trim() == pidText } }
        if (found) {
            val freeze = java.io.File(scope, "cgroup.freeze")
            if (!freeze.exists()) return null
            return freeze.readText().trim() == "1"
        }
    }
    null
}.getOrNull()

/** 写 cgroup.freeze：1 冻结，0 解冻。 */
private fun writeFreeze(pid: Int, value: String): Boolean = runCatching {
    val scopes = java.io.File("/sys/fs/cgroup/apps").listFiles() ?: return false
    for (scope in scopes) {
        val procs = java.io.File(scope, "cgroup.procs")
        if (!procs.exists()) continue
        if (procs.readText().lineSequence().any { it.trim() == pid.toString() }) {
            val freeze = java.io.File(scope, "cgroup.freeze")
            if (!freeze.exists()) return false
            freeze.writeText(value)
            return true
        }
    }
    false
}.getOrDefault(false)

private fun writeOomAdj(pid: Int, value: Int): Boolean = runCatching {
    java.io.File("/proc/$pid/oom_score_adj").writeText(value.toString())
    true
}.getOrDefault(false)
