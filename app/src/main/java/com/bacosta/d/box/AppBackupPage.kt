package com.bacosta.d.box

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxFormat
import com.bacosta.d.box.core.BoxPaths
import com.bacosta.d.box.core.BoxShell
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismCheckbox
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSegmentedControl
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val TS_FMT = "yyyyMMdd-HHmmss"
private const val STAGE_ROOT = "/data/local/tmp/box-backup-stage"
private val PKG_RE = BoxFormat.PACKAGE_RE
private val LEGACY_NAME = Regex("^(.*?)-\\d{8}-\\d{6}\\.tar\\.gz$")
private val DU_LINE = Regex("^(\\d+)\\s+(.+)$")
private val STAT_LINE = Regex("^(\\d+)\\s+(\\d+)\\s+(.+)$")
private val TAR_CODE = Regex("TAR=(\\d+)")
private val DATA_CODE = Regex("DATA=(\\d+)")
private val SIZE_CODE = Regex("SIZE=(\\d+)")
private const val QUOTE_CMD = "__BOX_QUOTE__"

/** 应用列表里的一项。 */
private data class BackupApp(
    val pkg: String,
    val label: String,
    val versionName: String,
    val dataBytes: Long,
)

/** 一份备份归档（tar.gz；新格式内含 meta.json、apk/ 与 data.tar.gz）。 */
private data class BackupArchive(val path: String, val name: String, val bytes: Long, val mtime: Long) {
    /** 旧格式只有 `/data/data/<pkg>` 的 tar.gz，文件名是 `<pkg>-yyyyMMdd-HHmmss.tar.gz`。 */
    val legacyPkg: String?
        get() = LEGACY_NAME.find(name)?.groupValues?.get(1)
            ?.takeIf { PKG_RE.matches(it) }
}

private fun backupDir(context: Context): String =
    BoxPaths.sub(context, "app-backup").also { BoxPaths.ensureDir(it) }

/**
 * 把一段多行 shell 脚本写进 root 下的临时文件再执行，最后删掉。
 *
 * `su -c` 经过多级 shell 解析，脚本里的 `$p` 之类的变量容易在传到 root shell 之前
 * 就被展开成空串（表现为 `tar: empty archive`、备份全是 0 B）。脚本本体用单引号原样
 * 交给 root，不经过外层 shell 的变量替换。
 */
private fun runRootScript(script: String, timeoutMs: Long): String {
    val q = { s: String -> BoxShell.quote(s) }
    val path = "/data/local/tmp/box-backup-script-${System.currentTimeMillis()}-${System.nanoTime()}"
    val w = BoxShell.exec("cat > ${q(path)} <<${QUOTE_CMD}\n$script\n${QUOTE_CMD}", 30_000)
    if (!w.ok) return w.output
    val out = Root.exec("sh ${q(path)}; rm -f ${q(path)}", timeoutMs)
    Root.exec("rm -f ${q(path)}", 30_000)
    return out
}

/** 一条 du 批量收各应用数据目录的大小，避免每个包开一次 su。 */
private fun appDataSizes(pkgs: List<String>): Map<String, Long> {
    if (pkgs.isEmpty()) return emptyMap()
    val cmd = pkgs.joinToString(" ") {
        "du -skx -s /data/data/${BoxShell.quote(it)} 2>/dev/null"
    }
    val sizes = HashMap<String, Long>(pkgs.size)
    Root.exec(cmd, 120_000).lineSequence().forEach { line ->
        val m = DU_LINE.find(line.trim()) ?: return@forEach
        val kb = m.groupValues[1].toLongOrNull() ?: return@forEach
        sizes[m.groupValues[2].trim().substringAfterLast('/')] = kb * 1024
    }
    return sizes
}

private fun listBackups(context: Context): List<BackupArchive> {
    val dir = backupDir(context)
    val out = Root.exec(
        "find ${BoxShell.quote(dir)} -maxdepth 1 -type f -name '*.tar.gz' " +
            "-exec stat -c '%s %Y %n' {} + 2>/dev/null",
        30_000,
    )
    return out.lineSequence().mapNotNull { line ->
        val m = STAT_LINE.find(line.trim()) ?: return@mapNotNull null
        val path = m.groupValues[3]
        BackupArchive(
            path = path,
            name = path.substringAfterLast('/'),
            bytes = m.groupValues[1].toLongOrNull() ?: 0L,
            mtime = m.groupValues[2].toLongOrNull() ?: 0L,
        )
    }.sortedByDescending { it.mtime }.toList()
}

private fun loadThirdPartyApps(context: Context): List<BackupApp> {
    val pm = context.packageManager
    val third = runCatching {
        pm.getInstalledApplications(0).filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
    }.getOrElse { emptyList() }
    val sizes = appDataSizes(third.map { it.packageName })
    return third.map {
        val info = runCatching { pm.getPackageInfo(it.packageName, 0) }.getOrNull()
        BackupApp(
            pkg = it.packageName,
            label = runCatching { pm.getApplicationLabel(it).toString() }.getOrDefault(it.packageName),
            versionName = info?.versionName.orEmpty(),
            dataBytes = sizes[it.packageName] ?: 0L,
        )
    }.sortedByDescending { it.dataBytes }
}

/**
 * 打包一个应用：APK（含 split）放进 `apk/`，`/data/data/<pkg>` 打成 `data.tar.gz`，
 * 连同 `meta.json` 整体 tar.gz 到输出目录。先强停应用避免归档不一致。
 */
private fun backupApp(context: Context, app: BackupApp): String {
    val q = { s: String -> BoxShell.quote(s) }
    val ts = BoxFormat.timestamp(TS_FMT)
    val dst = "${backupDir(context)}/$ts-${app.pkg}.tar.gz"
    val stage = "$STAGE_ROOT-${app.pkg}-${System.currentTimeMillis()}"
    val meta = JSONObject().apply {
        put("format", 1)
        put("package", app.pkg)
        put("label", app.label)
        put("versionName", app.versionName)
        put("createdAt", System.currentTimeMillis())
    }.toString()
    val cmd = buildString {
        append("rm -rf ${q(stage)}; mkdir -p ${q("$stage/apk")}; ")
        append("am force-stop ${q(app.pkg)}; ")
        append("pm path ${q(app.pkg)} | sed 's/^package://' > ${q("$stage/paths.txt")}; ")
        append("if [ ! -s ${q("$stage/paths.txt")} ]; then echo ERR_NO_APK; rm -rf ${q(stage)}; exit 0; fi; ")
        append("first=1; while read -r path; do [ -n \"\$path\" ] || continue; ")
        append("if [ \$first -eq 1 ]; then cp \"\$path\" ${q("$stage/apk/base.apk")}; first=0; ")
        append("else cp \"\$path\" ${q("$stage/apk/")}\"\$(basename \"\$path\")\"; fi; ")
        append("done < ${q("$stage/paths.txt")}; rm -f ${q("$stage/paths.txt")}; ")
        append("printf '%s' ${q(meta)} > ${q("$stage/meta.json")}; ")
        append("if [ -d ${q("/data/data/${app.pkg}")} ]; then ")
        append("tar -czf ${q("$stage/data.tar.gz")} -C /data/data ${q(app.pkg)}; echo DATA=\$?; ")
        append("else echo DATA=none; fi; ")
        append("tar -czf ${q(dst)} -C ${q(stage)} . 2>/dev/null; echo TAR=\$?; ")
        append("chmod 644 ${q(dst)} 2>/dev/null; rm -rf ${q(stage)}; ")

        append("[ -s ${q(dst)} ] && echo OK; echo SIZE=\$(stat -c '%s' ${q(dst)} 2>/dev/null || echo 0)")
    }
    val out = runRootScript(cmd, 900_000)
    val dataCode = DATA_CODE.find(out)?.groupValues?.get(1)
    return when {
        out.contains("ERR_NO_APK") -> "失败：没有找到安装包路径"
        out.contains("TAR=0") && out.contains("OK") -> {
            val size = SIZE_CODE.find(out)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            if (size <= 0L) "失败：归档写入后大小为 0"
            else if (dataCode != null && dataCode != "0") "失败：应用数据打包失败（tar 退出码 $dataCode）"
            else "已备份 ${BoxFormat.bytes(size)}"
        }
        else -> {
            val code = TAR_CODE.find(out)?.groupValues?.get(1) ?: "?"
            "失败：归档失败（tar 退出码 $code），可能是空间不足"
        }
    }
}

private data class RestoreOutcome(val ok: Boolean, val message: String)

/** 删除备份归档，返回失败信息（空表示全部删掉）。只允许删备份目录里的 .tar.gz。 */
private fun deleteArchives(archives: List<BackupArchive>, dir: String): String? {
    val safe = archives.filter { it.path.startsWith("$dir/") && it.name.endsWith(".tar.gz") && !it.name.contains('/') }
    if (safe.isEmpty()) return "没有可删除的备份"
    val q = { s: String -> BoxShell.quote(s) }
    val cmd = buildString {
        append("rc=0; ")
        safe.forEach { a ->
            append("rm -f ${q(a.path)} || rc=1; ")
        }
        append("for f in ")
        safe.forEach { a -> append("${q(a.path)} ") }
        append("; do [ -e \"\$f\" ] && rc=1; done; echo RC=\$rc")
    }
    val out = runRootScript(cmd, 60_000)
    val rc = Regex("RC=(\\d+)").find(out)?.groupValues?.get(1)
    return when {
        rc == "0" -> null
        Root.lastError != null -> Root.lastError
        else -> "删除失败（退出码 ${rc ?: "?"}）"
    }
}

/** 解压数据到 /data/data、按当前 uid 改属主并修正 SELinux 上下文。返回 DATA 退出码（无数据时为 null）。 */
private fun extractData(q: (String) -> String, dataTar: String, pkg: String, stage: String): Pair<String?, String> {
    val cmd = buildString {
        append("am force-stop ${q(pkg)}; ")
        append("if [ -f ${q(dataTar)} ]; then ")
        append("tar -xzf ${q(dataTar)} -C /data/data 2>/dev/null; echo DATA=\$?; ")
        append("u=\$(stat -c %u ${q("/data/data/$pkg")} 2>/dev/null); ")
        append("if [ -n \"\$u\" ]; then chown -R \"\$u:\$u\" ${q("/data/data/$pkg")} 2>/dev/null; fi; ")
        append("restorecon -R ${q("/data/data/$pkg")} 2>/dev/null; ")
        append("else echo DATA=none; fi; ")
        if (stage.isNotEmpty()) append("rm -rf ${q(stage)}")
    }
    val out = runRootScript(cmd, 900_000)
    return DATA_CODE.find(out)?.groupValues?.get(1) to out
}

/**
 * 恢复：解出归档，用 `pm install -r -d -t` 安装 APK（含 split），
 * 再解压 `data.tar.gz` 到 `/data/data`，按当前 uid 改属主并用 restorecon 修正 SELinux 上下文。
 * 旧格式（只有数据的 `<pkg>-时间.tar.gz`）直接解压到 /data/data。
 */
private fun restoreArchive(archive: BackupArchive): RestoreOutcome {
    val q = { s: String -> BoxShell.quote(s) }
    val stage = "$STAGE_ROOT-${System.nanoTime()}"
    val unpack = Root.exec(
        "rm -rf ${q(stage)}; mkdir -p ${q(stage)}; " +
            "tar -xzf ${q(archive.path)} -C ${q(stage)} 2>/dev/null; echo TAR=\$?; " +
            "[ -f ${q("$stage/meta.json")} ] && echo META",
        120_000,
    )
    if (!unpack.contains("META")) {
        Root.exec("rm -rf ${q(stage)}", 30_000)
        val legacy = archive.legacyPkg
        if (legacy != null) {
            val (code, _) = extractData(q, archive.path, legacy, "")
            return if (code == null || code == "0") {
                RestoreOutcome(true, "旧格式备份：已恢复数据（未含 APK）")
            } else {
                RestoreOutcome(false, "数据解压失败（tar 退出码 $code）")
            }
        }
        val code = TAR_CODE.find(unpack)?.groupValues?.get(1) ?: "?"
        return RestoreOutcome(false, "不是有效的备份归档（tar 退出码 $code）")
    }
    val metaText = Root.exec("cat ${q("$stage/meta.json")}", 30_000)
    val pkg = runCatching { JSONObject(metaText).optString("package") }.getOrDefault("")
    if (!PKG_RE.matches(pkg)) {
        Root.exec("rm -rf ${q(stage)}", 30_000)
        return RestoreOutcome(false, "归档缺少有效的包名")
    }

    val apkCount = Root.exec("ls ${q("$stage/apk/")}*.apk 2>/dev/null | wc -l", 30_000).trim().toIntOrNull() ?: 0
    if (apkCount > 0) {
        val install = Root.exec(
            "cd ${q("$stage/apk")} && pm install -r -d -t --user 0 *.apk 2>&1; echo INSTALL_RC=\$?",
            300_000,
        )
        val ok = install.contains("Success") && install.contains("INSTALL_RC=0")
        if (!ok) {
            val tail = install.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }
                .lastOrNull { !it.startsWith("INSTALL_RC=") } ?: "未知错误"
            Root.exec("rm -rf ${q(stage)}", 30_000)
            return RestoreOutcome(false, "安装 APK 失败：${tail.take(120)}")
        }
    }

    val (dataCode, _) = extractData(q, "$stage/data.tar.gz", pkg, stage)
    if (dataCode != null && dataCode != "0") {
        return RestoreOutcome(false, "数据解压失败（tar 退出码 $dataCode），应用可能只恢复了安装包")
    }
    val parts = buildList {
        if (apkCount > 0) add("已安装 $apkCount 个 APK")
        add(if (dataCode == null) "未包含应用数据" else "已恢复数据")
    }
    return RestoreOutcome(true, parts.joinToString("，"))
}

private fun formatBackupTime(mtime: Long): String = BoxFormat.shortTimeSeconds(mtime)

private fun displayBackupDir(context: Context): String = BoxPaths.displayPath(backupDir(context))

/**
 * 应用备份：把应用 APK（含 split）与 `/data/data/<包名>` 一起打成 tar.gz 存到输出目录；
 * 支持单个与批量备份、恢复。恢复时先安装 APK，再恢复数据并修正属主与 SELinux 上下文。
 */
@Composable
fun AppBackupPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var tab by remember { mutableIntStateOf(0) }
    var apps by remember { mutableStateOf<List<BackupApp>>(emptyList()) }
    var archives by remember { mutableStateOf<List<BackupArchive>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var reload by remember { mutableIntStateOf(0) }
    var selectedApps by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedArchives by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pendingBackup by remember { mutableStateOf<List<BackupApp>?>(null) }
    var pendingRestore by remember { mutableStateOf<List<BackupArchive>?>(null) }
    var pendingDelete by remember { mutableStateOf<List<BackupArchive>?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var report by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(reload) {
        loading = true
        val (list, files) = withContext(Dispatchers.IO) {
            loadThirdPartyApps(context) to listBackups(context)
        }
        apps = list
        archives = files
        selectedApps = selectedApps.intersect(list.map { it.pkg }.toSet())
        selectedArchives = selectedArchives.intersect(files.map { it.path }.toSet())
        loading = false
    }

    fun runBackup(targets: List<BackupApp>) {
        if (targets.isEmpty() || busy != null) return
        scope.launch {
            val failures = mutableListOf<String>()
            targets.forEachIndexed { i, app ->
                busy = "正在备份 ${i + 1}/${targets.size}：${app.label}"
                val msg = withContext(Dispatchers.IO) {
                    runCatching { backupApp(context, app) }.getOrElse { "失败：${it.message ?: it}" }
                }
                if (!msg.startsWith("已备份")) failures.add("${app.label}：$msg")
            }
            busy = null
            selectedApps = emptySet()
            val ok = targets.size - failures.size
            report = buildString {
                append("备份完成：成功 $ok 个")
                if (failures.isNotEmpty()) {
                    append("，失败 ${failures.size} 个\n")
                    append(failures.take(5).joinToString("\n"))
                }
            }
            toast(context, "已备份 $ok/${targets.size} 个应用")
            reload++
        }
    }

    fun runRestore(targets: List<BackupArchive>) {
        if (targets.isEmpty() || busy != null) return
        scope.launch {
            val failures = mutableListOf<String>()
            targets.forEachIndexed { i, archive ->
                busy = "正在恢复 ${i + 1}/${targets.size}：${archive.name}"
                val outcome = withContext(Dispatchers.IO) {
                    runCatching { restoreArchive(archive) }.getOrElse {
                        RestoreOutcome(false, it.message ?: "未知错误")
                    }
                }
                if (!outcome.ok) failures.add("${archive.name}：${outcome.message}")
            }
            busy = null
            selectedArchives = emptySet()
            val ok = targets.size - failures.size
            report = buildString {
                append("恢复完成：成功 $ok 个")
                if (failures.isNotEmpty()) {
                    append("，失败 ${failures.size} 个\n")
                    append(failures.take(5).joinToString("\n"))
                }
            }
            toast(context, "已恢复 $ok/${targets.size} 个备份")
            reload++
        }
    }

    fun runDelete(targets: List<BackupArchive>) {
        if (targets.isEmpty() || busy != null) return
        scope.launch {
            busy = "正在删除 ${targets.size} 份备份"
            val dir = withContext(Dispatchers.IO) { backupDir(context) }
            val err = withContext(Dispatchers.IO) {
                runCatching { deleteArchives(targets, dir) }.getOrElse { it.message ?: "未知错误" }
            }
            busy = null
            selectedArchives = emptySet()
            if (err == null) {
                report = "已删除 ${targets.size} 份备份"
                toast(context, "已删除 ${targets.size} 份备份")
            } else {
                report = "删除失败：$err"
                toast(context, "删除失败：$err")
            }
            reload++
        }
    }

    val chosenApps = remember(apps, selectedApps) { apps.filter { it.pkg in selectedApps } }
    val chosenArchives = remember(archives, selectedArchives) {
        archives.filter { it.path in selectedArchives }
    }

    PrismScaffold(
        title = "应用备份",
        subtitle = busy ?: "APK 与应用数据，支持单个或批量",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxHelpButton(
                ToolHelp(
                    title = "应用备份",
                    sections = listOf(
                        helpText(
                            "备份内容：安装包与 /data/data 内部数据，存到输出目录的 backup/ 下。" +
                                "备份前会强制停止应用；不包含 /sdcard/Android/data 下的外部目录。",
                        ),
                        helpText(
                            "恢复时同样会强制停止应用。跨 Android 大版本恢复可能不兼容，" +
                                "仍闪退时去系统设置里清除该应用数据。",
                        ),
                    ),
                ),
            )
            BoxRefreshButton { if (busy == null) reload++ }
        },
    ) { padding ->
        BoxSwipeTabs(
            options = listOf("应用", "备份文件"),
            selected = tab,
            onSelect = { tab = it },
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding() + 4.dp),
            pageModifier = Modifier.fillMaxSize(),
        ) { page ->
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 40.dp),
            ) {
            report?.let { text ->
                item {
                    PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Text(text, style = PrismType.Footnote, color = colors.onSurfaceVariant)
                    }
                }
            }

                if (page == 0) {
                item {
                    PrismSectionHeader(
                        "应用",
                        caption = when {
                            loading -> "读取中…"
                            selectedApps.isEmpty() -> "点一下选中，可批量备份"
                            else -> "已选 ${chosenApps.size} 个应用，${BoxFormat.bytes(chosenApps.sumOf { it.dataBytes })}"
                        },
                        first = true,
                        trailing = {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (selectedApps.isEmpty()) {
                                    PrismChip(
                                        text = "全选",
                                        selected = false,
                                        onClick = { selectedApps = apps.map { it.pkg }.toSet() },
                                    )
                                } else {
                                    PrismChip(
                                        text = "取消",
                                        selected = true,
                                        onClick = { selectedApps = emptySet() },
                                    )
                                }
                                PrismTonalButton(
                                    text = if (selectedApps.isEmpty()) "备份全部" else "备份",
                                    enabled = busy == null && apps.isNotEmpty(),
                                    compact = true,
                                    onClick = {
                                        pendingBackup = if (selectedApps.isEmpty()) apps else chosenApps
                                    },
                                )
                            }
                        },
                    )
                }
                if (loading) {
                    item { BoxLoadingHint("正在读取应用列表…") }
                } else if (apps.isEmpty()) {
                    item {
                        BoxEmptyState(
                            title = "没有第三方应用",
                            message = "列表只显示已安装的第三方应用",
                        )
                    }
                } else {
                    item {
                        PrismListGroup {
                            apps.forEachIndexed { index, app ->
                                PrismListRow(
                                    title = app.label,
                                    subtitle = if (app.versionName.isNotEmpty()) {
                                        "${app.pkg} · ${app.versionName}"
                                    } else app.pkg,
                                    showDivider = index != apps.lastIndex,
                                    enabled = busy == null,
                                    leading = {
                                        PrismCheckbox(
                                            checked = app.pkg in selectedApps,
                                            onCheckedChange = {
                                                selectedApps = if (app.pkg in selectedApps) {
                                                    selectedApps - app.pkg
                                                } else {
                                                    selectedApps + app.pkg
                                                }
                                            },
                                            enabled = busy == null,
                                        )
                                    },
                                    trailing = {
                                        Text(
                                            text = BoxFormat.bytes(app.dataBytes),
                                            style = PrismType.FootnoteEmphasized,
                                            color = colors.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            softWrap = false,
                                        )
                                    },
                                    onClick = {
                                        if (busy == null) {
                                            selectedApps = if (app.pkg in selectedApps) {
                                                selectedApps - app.pkg
                                            } else {
                                                selectedApps + app.pkg
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                    item {
                        Spacer(Modifier.height(16.dp))
                    }
                }
                }
                if (page == 1) {
                item {
                    PrismSectionHeader(
                        "已有备份",
                        caption = if (loading) "读取中…" else "${archives.size} 份备份，${displayBackupDir(context)}",
                        first = true,
                        trailing = {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (selectedArchives.isEmpty()) {
                                    PrismChip(
                                        text = "全选",
                                        selected = false,
                                        onClick = { selectedArchives = archives.map { it.path }.toSet() },
                                    )
                                } else {
                                    PrismChip(
                                        text = "取消",
                                        selected = true,
                                        onClick = { selectedArchives = emptySet() },
                                    )
                                }
                                PrismTonalButton(
                                    text = if (selectedArchives.isEmpty()) "恢复全部" else "恢复",
                                    enabled = busy == null && archives.isNotEmpty(),
                                    compact = true,
                                    onClick = {
                                        pendingRestore = if (selectedArchives.isEmpty()) archives else chosenArchives
                                    },
                                )
                                if (selectedArchives.isNotEmpty()) {
                                    PrismTonalButton(
                                        text = "删除",
                                        enabled = busy == null,
                                        compact = true,
                                        onClick = { pendingDelete = chosenArchives },
                                    )
                                }
                            }
                        },
                    )
                }
                if (!loading && archives.isEmpty()) {
                    item {
                        BoxEmptyState(
                            title = "还没有备份",
                            message = "在「应用」页选择应用并点备份",
                        )
                    }
                } else {
                    item {
                        PrismListGroup {
                            archives.forEachIndexed { index, archive ->
                                PrismListRow(
                                    title = archive.name,
                                    subtitle = "${BoxFormat.bytes(archive.bytes)} · ${formatBackupTime(archive.mtime)}",
                                    showDivider = index != archives.lastIndex,
                                    enabled = busy == null,
                                    leading = {
                                        PrismCheckbox(
                                            checked = archive.path in selectedArchives,
                                            onCheckedChange = {
                                                selectedArchives = if (archive.path in selectedArchives) {
                                                    selectedArchives - archive.path
                                                } else {
                                                    selectedArchives + archive.path
                                                }
                                            },
                                            enabled = busy == null,
                                        )
                                    },
                                    trailing = {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            PrismTonalButton(
                                                text = "恢复",
                                                enabled = busy == null,
                                                compact = true,
                                                onClick = { pendingRestore = listOf(archive) },
                                            )
                                            PrismChip(
                                                text = "删除",
                                                selected = false,
                                                enabled = busy == null,
                                                onClick = { if (busy == null) pendingDelete = listOf(archive) },
                                            )
                                        }
                                    },
                                    onClick = {
                                        if (busy == null) {
                                            selectedArchives = if (archive.path in selectedArchives) {
                                                selectedArchives - archive.path
                                            } else {
                                                selectedArchives + archive.path
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
                item {
                    Spacer(Modifier.height(12.dp))
                }
                }
            }
        }
    }

    pendingBackup?.let { targets ->
        val bytes = targets.sumOf { it.dataBytes }
        val names = targets.take(3).joinToString("、") { it.label } +
            if (targets.size > 3) " 等 ${targets.size} 个应用" else ""
        PrismAlert(
            title = if (targets.size == 1) "备份 ${targets[0].label}？" else "备份 ${targets.size} 个应用？",
            message = "$names\n将强制停止应用，把 APK 与内部数据打包到 ${displayBackupDir(context)}，" +
                "约 ${BoxFormat.bytes(bytes)} 数据。\n备份期间应用不可用。",
            confirmText = "备份",
            onConfirm = {
                pendingBackup = null
                runBackup(targets)
            },
            onDismiss = { pendingBackup = null },
        )
    }

    pendingRestore?.let { targets ->
        val names = targets.take(3).joinToString("、") { it.name } +
            if (targets.size > 3) " 等 ${targets.size} 份" else ""
        PrismAlert(
            title = if (targets.size == 1) "恢复 ${targets[0].name}？" else "恢复 ${targets.size} 份备份？",
            message = "$names\n将安装备份的 APK 并覆盖对应应用的当前数据，应用会被强制停止。" +
                "跨 Android 大版本恢复可能不兼容。",
            confirmText = "恢复",
            destructive = true,
            onConfirm = {
                pendingRestore = null
                runRestore(targets)
            },
            onDismiss = { pendingRestore = null },
        )
    }

    pendingDelete?.let { targets ->
        val names = targets.take(3).joinToString("、") { it.name } +
            if (targets.size > 3) " 等 ${targets.size} 份" else ""
        val bytes = targets.sumOf { it.bytes }
        PrismAlert(
            title = if (targets.size == 1) "删除 ${targets[0].name}？" else "删除 ${targets.size} 份备份？",
            message = "$names\n将永久删除 ${BoxFormat.bytes(bytes)} 的备份文件，删除后无法恢复。",
            confirmText = "删除",
            destructive = true,
            onConfirm = {
                pendingDelete = null
                runDelete(targets)
            },
            onDismiss = { pendingDelete = null },
        )
    }

}
