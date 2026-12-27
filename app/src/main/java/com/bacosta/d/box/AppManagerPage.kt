package com.bacosta.d.box

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import ui.feice.mochi.basic.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismChip
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import io.github.prism.ui.PrismSheetHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.bacosta.d.box.core.BoxFormat
import com.bacosta.d.box.core.BoxArguments
import com.bacosta.d.box.core.BoxPaths
import com.bacosta.d.box.core.BoxShell
import java.io.File
import java.security.MessageDigest

/** 一次渲染多少行；「显示更多」每次再加这么多。 */
private const val PAGE = 100

private data class AppEntry(
    val pkg: String,
    val label: String,
    val system: Boolean,
    val enabled: Boolean,
    val installed: Boolean,
    val suspended: Boolean = false,
)

private enum class AppAction(val label: String) {
    Uninstall("卸载"),
    Disable("禁用"),
    Enable("启用"),
    Clear("清除数据"),
    Restore("恢复"),
    Suspend("冻结"),
    Unsuspend("解冻"),
}

private val filters = listOf("全部", "用户", "系统", "已禁用", "可恢复")

@Composable
fun AppManagerPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableIntStateOf(0) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<AppEntry?>(null) }
    var confirm by remember { mutableStateOf<Pair<AppEntry, AppAction>?>(null) }
    var inspect by remember { mutableStateOf<AppEntry?>(null) }
    // 应用列表可能有几百个，分批渲染。
    var limit by remember { mutableIntStateOf(PAGE) }

    LaunchedEffect(refreshKey) {
        loading = true
        apps = withContext(Dispatchers.IO) { loadApps(context) }
        loading = false
    }

    // 搜索或筛选变化时回到第一页
    LaunchedEffect(query, filter) { limit = PAGE }

    val shown = remember(apps, query, filter) {
        apps.filter { app ->
            val hit = when (filter) {
                1 -> !app.system
                2 -> app.system && app.installed
                3 -> !app.enabled && app.installed
                4 -> !app.installed
                else -> true
            }
            hit && (query.isBlank() ||
                app.label.contains(query, true) ||
                app.pkg.contains(query, true))
        }
    }

    fun execute(app: AppEntry, action: AppAction) {
        scope.launch {
            val cmd = when (action) {
                AppAction.Uninstall -> "pm uninstall --user 0 ${app.pkg}"
                AppAction.Disable -> "pm disable-user --user 0 ${app.pkg}"
                AppAction.Enable -> "pm enable ${app.pkg}"
                AppAction.Clear -> "pm clear ${app.pkg}"
                AppAction.Restore -> "cmd package install-existing --user 0 ${app.pkg}"
                AppAction.Suspend -> "pm suspend --user 0 ${app.pkg}"
                AppAction.Unsuspend -> "pm unsuspend --user 0 ${app.pkg}"
            }
            val out = withContext(Dispatchers.IO) {
                Root.exec(cmd, 25000).trim().ifEmpty { "无输出" }
            }
            toast(context, "${action.label}：${out.take(80)}")
            refreshKey++
        }
    }

    fun exportApk(app: AppEntry) {
        scope.launch {
            val message = withContext(Dispatchers.IO) { exportInstalledApk(context, app) }
            toast(context, message)
        }
    }

    PrismScaffold(
        title = "应用管理",
        subtitle = when {
            loading -> "读取中…"
            else -> "${apps.size} 个应用"
        },
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxRefreshButton { refreshKey++ }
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
                Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    PrismSearchField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = "搜索应用名或包名",
                    )
                }
            }
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    filters.forEachIndexed { index, name ->
                        PrismChip(
                            text = name,
                            selected = filter == index,
                            onClick = { filter = index },
                        )
                    }
                }
            }
            item {
                PrismSectionHeader(
                    "应用",
                    caption = if (loading) "读取中" else "共 ${shown.size} 个",
                    first = true,
                )
            }
            if (!loading && shown.isEmpty()) {
                item {
                    BoxEmptyState(
                        title = "没有匹配的应用",
                        message = "换个关键词或筛选条件",
                    )
                }
            }
            // 应用可能有几百个，整份列表放在一张分组卡里；
            // 分批渲染，避免一次创建全部节点。
            item {
                val visible = shown.take(limit)
                PrismListGroup {
                    visible.forEachIndexed { index, app ->
                        AppRow(
                            app = app,
                            showDivider = index != visible.lastIndex,
                            onClick = { selected = app },
                        )
                    }
                }
            }
            if (shown.size > limit) {
                item {
                    Spacer(Modifier.height(12.dp))
                    PrismButton(
                        text = "显示更多（还有 ${shown.size - limit} 个）",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        onClick = { limit += PAGE },
                    )
                }
            }
            item {
                PrismListFooter(
                    "卸载走的是「为当前用户移除」，系统应用也能一键恢复；" +
                        "禁用是 pm disable-user，浅灰应用在重启后仍保持禁用。",
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    val current = selected
    if (current != null) {
        AppActionSheet(
            app = current,
            onDismiss = { selected = null },
            onAction = { action ->
                selected = null
                when (action) {
                    AppAction.Uninstall, AppAction.Clear, AppAction.Disable ->
                        confirm = current to action
                    else -> execute(current, action)
                }
            },
            onExport = {
                selected = null
                exportApk(current)
            },
            onInspect = {
                selected = null
                inspect = current
            },
            onOpenInfo = {
                selected = null
                runCatching {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:${current.pkg}"),
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            },
        )
    }

    val inspecting = inspect
    if (inspecting != null) {
        AppInspectSheet(app = inspecting, onDismiss = { inspect = null })
    }

    val pending = confirm
    if (pending != null) {
        val (app, action) = pending
        PrismAlert(
            title = "${action.label} ${app.label}？",
            message = when (action) {
                AppAction.Uninstall -> "会为当前用户移除这个应用（系统应用也能用「恢复」回来），数据保留。"
                AppAction.Disable -> "禁用后该应用不会运行，也不会出现在桌面；可以随时启用。"
                else -> "会清除该应用的全部数据，不可撤销。"
            },
            confirmText = action.label,
            destructive = true,
            onConfirm = {
                confirm = null
                execute(app, action)
            },
            onDismiss = { confirm = null },
        )
    }
}

@Composable
private fun AppRow(app: AppEntry, showDivider: Boolean = false, onClick: () -> Unit) {
    val colors = LocalPrismColors.current
    val status = when {
        !app.installed -> "可恢复"
        app.suspended -> "已冻结"
        !app.enabled -> "已禁用"
        app.system -> "系统"
        else -> "用户"
    }
    PrismListRow(
        title = app.label,
        subtitle = app.pkg,
        onClick = onClick,
        showDivider = showDivider,
        leading = { AppIcon(app.pkg) },
        trailing = {
            Text(
                text = status,
                style = PrismType.Caption2,
                color = when (status) {
                    "可恢复" -> colors.success
                    "已禁用", "已冻结" -> colors.warning
                    else -> colors.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
    )
}

@Composable
private fun AppIcon(pkg: String) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val bitmap = remember(pkg) {
        runCatching {
            context.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap()
        }.getOrNull()
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(8.dp)),
        )
    } else {
        Box(
            Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.onSurface.copy(alpha = 0.1f)),
        )
    }
}

@Composable
private fun AppActionSheet(
    app: AppEntry,
    onDismiss: () -> Unit,
    onAction: (AppAction) -> Unit,
    onExport: () -> Unit,
    onInspect: () -> Unit,
    onOpenInfo: () -> Unit,
) {
    val colors = LocalPrismColors.current
    PrismModalSheet(
        onDismissRequest = onDismiss,
        skipPartiallyExpanded = true,
    ) {
        Column(Modifier.fillMaxWidth()) {
            PrismSheetHeader(
                title = app.label,
                subtitle = app.pkg,
                leadingSlot = { AppIcon(app.pkg) },
            )
            PrismListGroup {
                if (!app.installed) {
                    PrismListRow(
                        title = "恢复应用",
                        subtitle = "重新为当前用户安装（cmd package install-existing）",
                        showDivider = true,
                        onClick = { onAction(AppAction.Restore) },
                    )
                }
                if (app.installed) {
                    if (app.suspended) {
                        PrismListRow(
                            title = "解冻",
                            subtitle = "pm unsuspend --user 0，恢复图标与运行",
                            showDivider = true,
                            onClick = { onAction(AppAction.Unsuspend) },
                        )
                    } else {
                        PrismListRow(
                            title = "冻结",
                            subtitle = "pm suspend --user 0，图标变灰、后台不再运行",
                            showDivider = true,
                            onClick = { onAction(AppAction.Suspend) },
                        )
                    }
                    PrismListRow(
                        title = "导出安装包",
                        subtitle = "复制 base.apk 与 split 到输出目录的 apk/",
                        showDivider = true,
                        onClick = onExport,
                    )
                    PrismListRow(
                        title = "签名与权限",
                        subtitle = "看签名指纹、目标 SDK 与危险权限",
                        showDivider = true,
                        onClick = onInspect,
                    )
                    if (app.enabled) {
                        PrismListRow(
                            title = "禁用",
                            subtitle = "pm disable-user --user 0",
                            showDivider = true,
                            onClick = { onAction(AppAction.Disable) },
                        )
                    } else {
                        PrismListRow(
                            title = "启用",
                            subtitle = "pm enable",
                            showDivider = true,
                            onClick = { onAction(AppAction.Enable) },
                        )
                    }
                    PrismListRow(
                        title = "卸载（当前用户）",
                        subtitle = if (app.system) "系统应用也能通过「恢复」装回来" else "pm uninstall --user 0",
                        showDivider = true,
                        onClick = { onAction(AppAction.Uninstall) },
                    )
                    PrismListRow(
                        title = "清除数据",
                        subtitle = "pm clear，不可撤销",
                        showDivider = true,
                        onClick = { onAction(AppAction.Clear) },
                    )
                }
                PrismListRow(
                    title = "应用信息",
                    subtitle = "打开系统的应用详情页",
                    onClick = onOpenInfo,
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/**
 * 文件名里不能出现的字符（含空白）。
 *
 * 之前这里每次导出都新建一个 [Regex]，导出多个应用时是逐个编译。
 * 提到顶层只编译一次。
 */
private val UNSAFE_APK_NAME = Regex("""[\\/:*?"<>|\s]""")

/** 导出已安装的 base.apk 与 split，放进输出目录的 apk/ 下。 */
private fun exportInstalledApk(context: Context, app: AppEntry): String {
    val pkg = BoxArguments.packageName(app.pkg) ?: return "包名不合法，已取消"
    val paths = Root.exec("pm path $pkg", 15_000)
        .lineSequence()
        .map { it.trim().removePrefix("package:") }
        .filter { it.isNotEmpty() }
        .toList()
    if (paths.isEmpty()) return "没有找到 ${app.pkg} 的安装包路径"

    val dir = File(BoxPaths.outputRoot(context), "apk").apply { mkdirs() }
    val safe = app.label.replace(UNSAFE_APK_NAME, "_").take(40).ifEmpty { app.pkg }
    var exported = 0
    paths.forEachIndexed { index, source ->
        val name = if (index == 0) "$safe.apk" else "$safe-${source.substringAfterLast('/')}"
        val target = File(dir, name)
        val out = Root.exec(
            "cp ${BoxShell.quote(source)} ${BoxShell.quote(target.absolutePath)} && echo copied",
            20_000,
        )
        if (out.contains("copied")) exported++
    }
    return if (exported > 0) "已导出 $exported 个 APK 到 ${dir.absolutePath}" else "导出失败（root 未授权？）"
}

private data class AppInspect(
    val sha256: String?,
    val certChain: List<String>,
    val minSdk: Int,
    val targetSdk: Int,
    val permissions: List<String>,
    val dangerous: List<String>,
    val exported: List<String>,
)

private fun loadInspect(context: Context, pkg: String): AppInspect {
    val pm = context.packageManager
    val signers: List<ByteArray> = runCatching {
        val info = if (Build.VERSION.SDK_INT >= 28) {
            pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
        }
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT >= 28) {
            val si = info.signingInfo
            // 有签名历史时按「当前签名 + 历史签名」顺序给出证书链，便于核对升级来源。
            (si?.apkContentsSigners?.toList().orEmpty() +
                si?.signingCertificateHistory?.toList().orEmpty()).distinctBy { it.toByteArray().contentHashCode() }
        } else {
            info.signatures?.toList().orEmpty()
        }
    }.getOrDefault(emptyList()).map { it.toByteArray() }
    val certChain = signers.map { bytes ->
        BoxFormat.hex(MessageDigest.getInstance("SHA-256").digest(bytes), upper = true, separator = ":")
    }
    val digest = certChain.firstOrNull()

    val appInfo = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()
    val permissions = runCatching {
        pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)
            .requestedPermissions?.toList().orEmpty()
    }.getOrDefault(emptyList())
    val dangerous = permissions.filter { name ->
        runCatching {
            val level = pm.getPermissionInfo(name, 0).protectionLevel
            (level and 0xf) == PermissionInfo.PROTECTION_DANGEROUS
        }.getOrDefault(false)
    }
    val exported = runCatching {
        val pkgInfo = pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES or PackageManager.GET_RECEIVERS or
            PackageManager.GET_SERVICES or PackageManager.GET_PROVIDERS)
        buildList {
            pkgInfo.activities?.forEach { if (it.exported) add("Activity  ${it.name}") }
            pkgInfo.receivers?.forEach { if (it.exported) add("Receiver  ${it.name}") }
            pkgInfo.services?.forEach { if (it.exported) add("Service   ${it.name}") }
            pkgInfo.providers?.forEach { if (it.exported) add("Provider  ${it.name}") }
        }.take(120)
    }.getOrDefault(emptyList())
    return AppInspect(
        sha256 = digest,
        certChain = certChain,
        minSdk = appInfo?.minSdkVersion ?: 0,
        targetSdk = appInfo?.targetSdkVersion ?: 0,
        permissions = permissions,
        dangerous = dangerous,
        exported = exported,
    )
}

@Composable
private fun AppInspectSheet(app: AppEntry, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val data by produceState<AppInspect?>(initialValue = null, app.pkg) {
        value = withContext(Dispatchers.IO) { loadInspect(context, app.pkg) }
    }

    PrismModalSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        Column(Modifier.fillMaxWidth()) {
            PrismSheetHeader(
                title = "签名与权限",
                subtitle = app.pkg,
                leadingSlot = { AppIcon(app.pkg) },
            )
            val inspect = data
            if (inspect == null) {
                BoxLoadingHint("读取安装信息…")
            } else {
                PrismCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Text(
                        text = inspect.sha256 ?: "签名读取失败",
                        style = PrismType.Caption2,
                        color = colors.onSurface,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "签名 SHA-256",
                        style = PrismType.Caption2,
                        color = colors.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    PrismTonalButton(
                        text = "复制指纹",
                        onClick = {
                            val fp = inspect.sha256.orEmpty()
                            if (fp.isNotEmpty()) copyText(context, fp, "签名指纹")
                        },
                    )
                    if (inspect.certChain.size > 1) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "签名历史 ${inspect.certChain.size} 个证书",
                            style = PrismType.Caption2,
                            color = colors.onSurfaceVariant,
                        )
                        inspect.certChain.drop(1).forEach { fp ->
                            Text(
                                text = fp,
                                style = PrismType.Caption2,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                PrismListGroup {
                    PrismListRow(
                        title = "目标 SDK",
                        subtitle = if (inspect.targetSdk > 0) "${inspect.targetSdk}" else "未知",
                        showDivider = true,
                    )
                    PrismListRow(
                        title = "最低 SDK",
                        subtitle = if (inspect.minSdk > 0) "${inspect.minSdk}" else "未知",
                        showDivider = true,
                    )
                    PrismListRow(
                        title = "申请的权限",
                        subtitle = "共 ${inspect.permissions.size} 个，其中危险权限 ${inspect.dangerous.size} 个",
                        showDivider = true,
                    )
                    PrismListRow(
                        title = "导出的组件",
                        subtitle = if (inspect.exported.isEmpty()) "没有 exported 组件"
                        else "共 ${inspect.exported.size} 个（Activity / Receiver / Service / Provider）",
                    )
                }
                if (inspect.exported.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    PrismSectionHeader("exported 组件", caption = "其他应用可调用的入口")
                    PrismListGroup {
                        inspect.exported.forEachIndexed { index, name ->
                            PrismListRow(
                                title = name.substringAfterLast('.').ifBlank { name },
                                subtitle = name,
                                showDivider = index != inspect.exported.lastIndex,
                            )
                        }
                    }
                }
                if (inspect.dangerous.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    PrismSectionHeader("危险权限", caption = "${inspect.dangerous.size} 个")
                    PrismListGroup {
                        inspect.dangerous.forEachIndexed { index, name ->
                            PrismListRow(
                                title = name.substringAfterLast('.'),
                                subtitle = name,
                                showDivider = index != inspect.dangerous.lastIndex,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

private fun loadApps(context: Context): List<AppEntry> {
    val pm = context.packageManager
    val installed = runCatching { pm.getInstalledPackages(0) }.getOrDefault(emptyList())
    val list = ArrayList<AppEntry>(installed.size)
    for (info in installed) {
        val ai = info.applicationInfo ?: continue
        val label = runCatching { pm.getApplicationLabel(ai).toString() }
            .getOrDefault(info.packageName)
        list.add(
            AppEntry(
                pkg = info.packageName,
                label = label,
                system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                enabled = ai.enabled,
                installed = true,
                suspended = (ai.flags and ApplicationInfo.FLAG_SUSPENDED) != 0,
            ),
        )
    }

    val known = list.mapTo(HashSet()) { it.pkg }
    val removable = runCatching {
        val out = Root.exec("pm list packages -u", 20000)
        out.lineSequence()
            .map { it.trim().removePrefix("package:") }
            .filter { it.isNotEmpty() }
            .filter { it !in known }
            .toList()
    }.getOrDefault(emptyList())
    for (pkg in removable.distinct()) {
        list.add(
            AppEntry(
                pkg = pkg,
                label = pkg,
                system = true,
                enabled = false,
                installed = false,
            ),
        )
    }

    return list.sortedWith(compareBy({ !it.installed }, { !it.system }, { it.label.lowercase() }))
}

/** 读取应用安装包大小，列表里暂时不用，但保留给后续详情页。 */
private fun apkSize(context: Context, pkg: String): Long = runCatching {
    val ai = context.packageManager.getApplicationInfo(pkg, 0)
    File(ai.sourceDir).length()
}.getOrDefault(0L)
