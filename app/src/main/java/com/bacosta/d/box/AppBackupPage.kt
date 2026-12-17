package com.bacosta.d.box

import android.content.Context
import android.content.pm.ApplicationInfo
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxFormat
import com.bacosta.d.box.core.BoxPaths
import com.bacosta.d.box.core.BoxShell
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismButtonRow
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSheetHeader
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TS_FMT = "yyyyMMdd-HHmmss"
private val PKG_RE = Regex("^[A-Za-z0-9_.]+$")

/** 一次备份归档（tar.gz）。 */
private data class BackupArchive(val path: String, val name: String, val bytes: Long, val mtime: Long) {
    /** 从 `<包名>-yyyyMMdd-HHmmss.tar.gz` 猜回包名；猜不到就整名去掉后缀。 */
    val guessedPkg: String
        get() = Regex("^(.*?)-\\d{8}-\\d{6}\\.tar\\.gz$").find(name)?.groupValues?.get(1)
            ?: name.removeSuffix(".tar.gz")
}

/** 应用列表里的一项。 */
private data class BackupApp(val pkg: String, val label: String, val dataBytes: Long)

private fun backupDir(context: Context): String =
    BoxPaths.sub(context, "app-backup").also { BoxPaths.ensureDir(it) }

/** 一条 du 批量收各应用数据目录的大小，避免每个包开一次 su。 */
private fun appDataSizes(pkgs: List<String>): Map<String, Long> {
    if (pkgs.isEmpty()) return emptyMap()
    val cmd = pkgs.joinToString(" ") {
        "du -skx -s /data/data/${BoxShell.quote(it)} 2>/dev/null"
    }
    val sizes = HashMap<String, Long>(pkgs.size)
    Root.exec(cmd, 120_000).lineSequence().forEach { line ->
        val m = Regex("^(\\d+)\\s+(.+)$").find(line.trim()) ?: return@forEach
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
        val m = Regex("^(\\d+)\\s+(\\d+)\\s+(.+)$").find(line.trim()) ?: return@mapNotNull null
        val path = m.groupValues[3]
        BackupArchive(
            path = path,
            name = path.substringAfterLast('/'),
            bytes = m.groupValues[1].toLongOrNull() ?: 0L,
            mtime = m.groupValues[2].toLongOrNull() ?: 0L,
        )
    }.sortedByDescending { it.mtime }.toList()
}

/** 打包 `/data/data/<pkg>`：先强停，再 tar.gz 到输出目录，最后回读大小。 */
private fun backupApp(pkg: String, context: Context): String {
    val dir = backupDir(context)
    val ts = SimpleDateFormat(TS_FMT, Locale.US).format(Date())
    val dst = "$dir/$pkg-$ts.tar.gz"
    // -C /data/data 让归档里是 `<pkg>/...`，恢复时直接解到 /data/data 即可。
    // 先 am force-stop：应用还在写数据库时打出来的归档会不一致。
    val out = Root.exec(
        "am force-stop ${BoxShell.quote(pkg)}; " +
            "tar -czf ${BoxShell.quote(dst)} -C /data/data ${BoxShell.quote(pkg)} 2>/dev/null; " +
            "echo TAR=\$?; chmod 644 ${BoxShell.quote(dst)} 2>/dev/null; " +
            "[ -s ${BoxShell.quote(dst)} ] && echo OK",
        600_000,
    )
    return if (out.contains("OK")) {
        val size = Root.exec("stat -c '%s' ${BoxShell.quote(dst)} 2>/dev/null").trim().toLongOrNull() ?: 0L
        "已备份 ${BoxFormat.bytes(size)}"
    } else {
        val code = Regex("TAR=(\\d+)").find(out)?.groupValues?.get(1) ?: "?"
        "备份失败（tar 退出码 $code），可能是空间不足、SELinux 拦截或包名不存在"
    }
}

/**
 * 恢复：`tar -xzf <归档> -C /data/data/`，再按当前包的 uid 改属主、
 * `restorecon -R` 修 SELinux 上下文（不改上下文，应用可能因 avc denied 直接闪退）。
 * 成功返回 null。
 */
private fun restoreApp(archivePath: String, pkg: String): String? {
    val cmd = buildString {
        append("am force-stop ").append(BoxShell.quote(pkg)).append("; ")
        append("tar -xzf ").append(BoxShell.quote(archivePath)).append(" -C /data/data/ 2>/dev/null; ")
        append("echo TAR=\$?; ")
        append("u=\$(stat -c %u /data/data/").append(BoxShell.quote(pkg)).append(" 2>/dev/null); ")
        append("if [ -n \"\$u\" ]; then chown -R \$u:\$u /data/data/").append(BoxShell.quote(pkg))
            .append("; fi; ")
        append("restorecon -R /data/data/").append(BoxShell.quote(pkg)).append(" 2>/dev/null; ")
        append("echo DONE")
    }
    val out = Root.exec(cmd, 600_000)
    if (out.contains("TAR=0") && out.contains("DONE")) return null
    val code = Regex("TAR=(\\d+)").find(out)?.groupValues?.get(1) ?: "?"
    return "解压失败（tar 退出码 $code），原数据未被主动删除，但可能已被部分覆盖"
}

/** 只读导出 boot 分区镜像作为备份，不写分区。 */
private fun exportBoot(context: Context): String {
    val dir = backupDir(context)
    val ts = SimpleDateFormat(TS_FMT, Locale.US).format(Date())
    val dst = "$dir/boot-$ts.img"
    val out = Root.exec(
        "if [ ! -e /dev/block/by-name/boot ]; then echo NO_PART; exit 0; fi; " +
            "dd if=/dev/block/by-name/boot of=${BoxShell.quote(dst)} 2>/dev/null; " +
            "echo DD=\$?; chmod 644 ${BoxShell.quote(dst)} 2>/dev/null; " +
            "[ -s ${BoxShell.quote(dst)} ] && echo OK",
        600_000,
    )
    return when {
        out.contains("NO_PART") -> "没有找到 /dev/block/by-name/boot（这台机器分区路径不同）"
        out.contains("OK") -> {
            val size = Root.exec("stat -c '%s' ${BoxShell.quote(dst)} 2>/dev/null").trim().toLongOrNull() ?: 0L
            "已导出 boot 镜像 ${BoxFormat.bytes(size)}"
        }
        else -> {
            val code = Regex("DD=(\\d+)").find(out)?.groupValues?.get(1) ?: "?"
            "导出失败（dd 退出码 $code）"
        }
    }
}

private fun loadThirdPartyApps(context: Context): List<BackupApp> {
    val pm = context.packageManager
    val third = runCatching {
        pm.getInstalledApplications(0).filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
    }.getOrElse { emptyList() }
    val sizes = appDataSizes(third.map { it.packageName })
    return third.map {
        BackupApp(
            pkg = it.packageName,
            label = runCatching { pm.getApplicationLabel(it).toString() }.getOrDefault(it.packageName),
            dataBytes = sizes[it.packageName] ?: 0L,
        )
    }.sortedByDescending { it.dataBytes }
}

private fun formatBackupTime(mtime: Long): String =
    if (mtime <= 0) "时间未知" else SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(mtime * 1000))

/** 正在确认的动作。恢复单独用 sheet，因为要能改目标包名。 */
private sealed interface BackupAction {
    data class Backup(val pkg: String) : BackupAction
    data object ExportBoot : BackupAction
}

/**
 * 应用备份：把 `/data/data/<包名>` 打包成 tar.gz 存到输出目录，恢复时修正属主与
 * SELinux 上下文；另有只读导出 boot 分区作备份。
 *
 * 功能移植自 vivo 工具箱的「应用数据备份」，界面按 box 的 prism 风格重写。
 */
@Composable
fun AppBackupPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var pkg by remember { mutableStateOf("") }
    var apps by remember { mutableStateOf<List<BackupApp>>(emptyList()) }
    var archives by remember { mutableStateOf<List<BackupArchive>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var reload by remember { mutableIntStateOf(0) }
    var picker by remember { mutableStateOf(false) }
    var manual by remember { mutableStateOf(false) }
    var action by remember { mutableStateOf<BackupAction?>(null) }
    var restoring by remember { mutableStateOf<BackupArchive?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(reload) {
        loading = true
        val (list, files) = withContext(Dispatchers.IO) {
            loadThirdPartyApps(context) to listBackups(context)
        }
        apps = list
        archives = files
        loading = false
    }

    fun run(label: String, work: () -> String) {
        busy = label
        scope.launch {
            val msg = withContext(Dispatchers.IO) {
                runCatching(work).getOrElse { "失败：${it.message ?: it}" }
            }
            busy = null
            toast(context, msg.take(180))
            reload++
        }
    }

    PrismScaffold(
        title = "应用备份",
        subtitle = busy ?: "/data/data 打包 · 恢复与 SELinux 修正",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = { BoxRefreshButton { reload++ } },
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
                    Text("选择应用", style = PrismType.FootnoteEmphasized, color = colors.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = pkg.ifEmpty { "未选择应用" },
                        style = PrismType.Headline.copy(fontFamily = FontFamily.Monospace),
                        color = if (pkg.isEmpty()) colors.onSurfaceVariant else colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(12.dp))
                    PrismButtonRow {
                        PrismButton(
                            text = "从应用列表选",
                            modifier = Modifier.weight(1f),
                            onClick = { picker = true },
                        )
                        PrismTonalButton(
                            text = "手动输入",
                            modifier = Modifier.weight(1f),
                            onClick = { manual = true },
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    PrismButton(
                        text = "备份该应用数据",
                        enabled = pkg.isNotEmpty() && busy == null,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { action = BackupAction.Backup(pkg) },
                    )
                    Spacer(Modifier.height(8.dp))
                    PrismTonalButton(
                        text = "只读导出 boot 分区",
                        enabled = busy == null,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { action = BackupAction.ExportBoot },
                    )
                }
            }

            item {
                PrismSectionHeader(
                    "已有备份",
                    caption = if (loading) "读取中…" else "${archives.size} 份 · ${displayBackupDir(context)}",
                    first = true,
                )
            }
            if (!loading && archives.isEmpty()) {
                item {
                    BoxEmptyState(
                        title = "还没有备份",
                        message = "选一个应用，点「备份该应用数据」",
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
                                trailing = {
                                    PrismTonalButton(
                                        text = "恢复",
                                        onClick = { restoring = archive },
                                    )
                                },
                            )
                        }
                    }
                }
            }

            item {
                PrismListFooter(
                    "备份会先强制停止应用再打包，只含内部数据（/data/data），不含图片等外部目录。" +
                        "恢复会覆盖当前数据并修正属主与 SELinux 上下文；跨 Android 大版本恢复可能不兼容，" +
                        "仍闪退时去系统设置里清除该应用数据。",
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (picker) {
        AppPickerSheet(
            apps = apps,
            onDismiss = { picker = false },
            onPick = {
                pkg = it.pkg
                picker = false
            },
        )
    }

    if (manual) {
        PkgInputSheet(
            title = "输入包名",
            subtitle = "例如 com.example.app",
            initial = pkg,
            onDismiss = { manual = false },
            onConfirm = { pkg = it; manual = false },
        )
    }

    restoring?.let { archive ->
        RestoreSheet(
            archive = archive,
            onDismiss = { restoring = null },
            onConfirm = { target ->
                restoring = null
                run("正在恢复 $target…") { restoreApp(archive.path, target) ?: "已恢复，重启应用后生效" }
            },
        )
    }

    when (val pending = action) {
        is BackupAction.Backup -> PrismAlert(
            title = "备份 ${pending.pkg} ？",
            message = "将强制停止该应用，把 /data/data/${pending.pkg} 打包到 ${displayBackupDir(context)}。\n" +
                "备份期间应用不可用，仅包含内部数据。",
            confirmText = "备份",
            onConfirm = {
                action = null
                run("正在打包 ${pending.pkg}…") { backupApp(pending.pkg, context) }
            },
            onDismiss = { action = null },
        )
        BackupAction.ExportBoot -> PrismAlert(
            title = "导出 boot 分区？",
            message = "只读 dd 出 /dev/block/by-name/boot 到 ${displayBackupDir(context)}，不会写分区。",
            confirmText = "导出",
            onConfirm = {
                action = null
                run("正在导出 boot 分区…") { exportBoot(context) }
            },
            onDismiss = { action = null },
        )
        null -> Unit
    }
}

private fun displayBackupDir(context: Context): String =
    backupDir(context).replaceFirst("/storage/emulated/0", "/sdcard")

@Composable
private fun AppPickerSheet(
    apps: List<BackupApp>,
    onDismiss: () -> Unit,
    onPick: (BackupApp) -> Unit,
) {
    val colors = LocalPrismColors.current
    var query by remember { mutableStateOf("") }
    val shown = apps.filter {
        query.isBlank() || it.label.contains(query, true) || it.pkg.contains(query, true)
    }
    PrismModalSheet(onDismissRequest = onDismiss) {
        PrismSheetHeader(title = "选择应用", subtitle = "${apps.size} 个第三方应用")
        Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            PrismSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = "搜索应用名或包名",
            )
        }
        LazyColumn(Modifier.fillMaxWidth()) {
            items(shown) { app ->
                PrismListRow(
                    title = app.label,
                    subtitle = app.pkg,
                    trailing = {
                        Text(
                            text = BoxFormat.bytes(app.dataBytes),
                            style = PrismType.FootnoteEmphasized,
                            color = colors.onSurface,
                            maxLines = 1,
                        )
                    },
                    onClick = { onPick(app) },
                )
            }
        }
    }
}

/** 输入包名的小 sheet；包名只允许字母、数字、下划线和点。 */
@Composable
private fun PkgInputSheet(
    title: String,
    subtitle: String,
    initial: String,
    confirmText: String = "确定",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var input by remember { mutableStateOf(initial) }
    PrismModalSheet(onDismissRequest = onDismiss) {
        PrismSheetHeader(title = title, subtitle = subtitle)
        Column(Modifier.padding(horizontal = 16.dp)) {
            PrismSearchField(
                value = input,
                onValueChange = { input = it },
                placeholder = "com.example.app",
            )
            Spacer(Modifier.height(12.dp))
            PrismButton(
                text = confirmText,
                enabled = PKG_RE.matches(input.trim()),
                modifier = Modifier.fillMaxWidth(),
                onClick = { onConfirm(input.trim()) },
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun RestoreSheet(
    archive: BackupArchive,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var input by remember(archive.path) { mutableStateOf(archive.guessedPkg) }
    val valid = PKG_RE.matches(input.trim())
    PrismModalSheet(onDismissRequest = onDismiss) {
        PrismSheetHeader(title = "恢复备份", subtitle = archive.name)
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text(
                "恢复到哪个包？",
                style = PrismType.SubheadlineEmphasized,
                color = LocalPrismColors.current.onSurface,
            )
            Spacer(Modifier.height(6.dp))
            PrismSearchField(
                value = input,
                onValueChange = { input = it },
                placeholder = "com.example.app",
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "会覆盖该应用当前数据并强制停止它；完成后自动修正属主与 SELinux 上下文。" +
                    "跨 Android 大版本恢复可能不兼容，仍闪退时去系统设置里清除该应用数据。",
                style = PrismType.Footnote,
                color = LocalPrismColors.current.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            PrismButton(
                text = "恢复",
                enabled = valid,
                modifier = Modifier.fillMaxWidth(),
                onClick = { onConfirm(input.trim()) },
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}
