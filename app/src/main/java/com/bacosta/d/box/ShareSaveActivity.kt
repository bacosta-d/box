package com.bacosta.d.box

import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bacosta.d.box.core.BoxFormat
import com.bacosta.d.box.share.DuplicateStrategy
import com.bacosta.d.box.share.SaveLocation
import com.bacosta.d.box.share.SaveOutcome
import com.bacosta.d.box.share.ShareItem
import com.bacosta.d.box.share.ShareKind
import com.bacosta.d.box.share.SharePayload
import com.bacosta.d.box.share.SharePayloadReader
import com.bacosta.d.box.share.ShareSaveEngine
import com.bacosta.d.box.share.ShareSaveStore
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismColorStyle
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismPalettes
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismTheme
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import io.github.prism.ui.isSystemInDarkThemeCompat
import kotlinx.coroutines.launch

/**
 * 分享菜单的落点。
 *
 * 单独一个 Activity，而不是让 MainActivity 再解析一次 SEND：分享面板点进来时
 * 只需要展示「待保存的东西 + 位置列表」，点一下位置就结束，不把整个工具箱的
 * 四个 tab、Dock 和后台任务都拉起来。主题仍然沿用 BoxPrefs，视觉与主界面一致。
 */
class ShareSaveActivity : ComponentActivity() {

    private lateinit var prefs: BoxPrefs
    private var payload by mutableStateOf(SharePayloadReader.empty())
    private var hasStorageAccess by mutableStateOf(true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = BoxPrefs(this)
        applyWindowBackground()
        enableEdgeToEdge()
        payload = readPayload(intent)
        hasStorageAccess = ShareSaveEngine.hasStorageAccess(this)
        setContent {
            val dark = when (prefs.themeMode) {
                ThemeMode.System -> isSystemInDarkThemeCompat()
                ThemeMode.Light -> false
                ThemeMode.Dark -> true
            }
            PrismTheme(
                palette = PrismPalettes.all[prefs.paletteIndex.coerceIn(0, PrismPalettes.all.lastIndex)],
                dark = dark,
                pureBlack = prefs.pureBlack,
                seed = prefs.customSeed.takeIf { it != 0 }?.let { Color(it) },
                style = PrismColorStyle.entries[prefs.colorStyle.coerceIn(0, 3)],
            ) {
                ShareSaveScreen(
                    payload = payload,
                    hasStorageAccess = hasStorageAccess,
                    onClose = { finish() },
                    onRequestAccess = { ShareSaveEngine.requestStorageAccess(this) },
                    onManageLocations = ::openLocationManager,
                    onOpenDownloads = ::openDownloads,
                    onSaved = {
                        setResult(RESULT_OK)
                        finish()
                    },
                    onStorageAccessChanged = {
                        hasStorageAccess = ShareSaveEngine.hasStorageAccess(this)
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        payload = readPayload(intent)
        hasStorageAccess = ShareSaveEngine.hasStorageAccess(this)
    }

    override fun onResume() {
        super.onResume()
        if (::prefs.isInitialized) {
            hasStorageAccess = ShareSaveEngine.hasStorageAccess(this)
        }
    }

    private fun applyWindowBackground() {
        val night = (resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val dark = when (prefs.themeMode) {
            ThemeMode.System -> night
            ThemeMode.Light -> false
            ThemeMode.Dark -> true
        }
        window.setBackgroundDrawable(
            ColorDrawable(if (dark) 0xFF111114.toInt() else 0xFFF6F6F8.toInt()),
        )
    }

    private fun readPayload(intent: Intent?): SharePayload =
        runCatching { SharePayloadReader.read(this, intent) }
            .getOrDefault(SharePayloadReader.empty())

    private fun openLocationManager() {
        MainActivity.pendingOpenTool = "分享保存"
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
        finish()
    }

    private fun openDownloads(url: String) {
        MainActivity.pendingEditorUrl = url
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
        finish()
    }
}

private data class ShareAlert(
    val title: String,
    val message: String,
    val finishOnConfirm: Boolean = false,
)

@Composable
private fun ShareSaveScreen(
    payload: SharePayload,
    hasStorageAccess: Boolean,
    onClose: () -> Unit,
    onRequestAccess: () -> Unit,
    onManageLocations: () -> Unit,
    onOpenDownloads: (String) -> Unit,
    onSaved: () -> Unit,
    onStorageAccessChanged: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    val locations = remember { ShareSaveStore.locations(context) }
    val strategy = remember { ShareSaveStore.duplicateStrategy(context) }
    val scanMedia = remember { ShareSaveStore.scanMedia(context) }
    val lastLocationId = remember { ShareSaveStore.lastLocationId(context) }
    var busy by remember { mutableStateOf(false) }
    var alert by remember { mutableStateOf<ShareAlert?>(null) }

    fun saveTo(folder: SaveLocation) {
        if (busy) return
        if (payload.isEmpty) {
            toast(context, "这次分享没有可保存的内容")
            return
        }
        if (!hasStorageAccess) {
            onRequestAccess()
            return
        }
        busy = true
        scope.launch {
            val outcome = runCatching {
                ShareSaveEngine.save(
                    context = context,
                    payload = payload,
                    folder = folder,
                    strategy = strategy,
                    scanMedia = scanMedia,
                )
            }.getOrElse { error ->
                SaveOutcome(
                    folder = folder,
                    saved = emptyList(),
                    skipped = emptyList(),
                    errors = listOf(error.message ?: error::class.java.simpleName),
                )
            }
            busy = false
            when {
                outcome.saved.isNotEmpty() && outcome.errors.isEmpty() && outcome.skipped.isEmpty() -> {
                    toast(
                        context,
                        if (outcome.saved.size == 1) {
                            "已保存到「${folder.name}」"
                        } else {
                            "已保存 ${outcome.saved.size} 个文件到「${folder.name}」"
                        },
                    )
                    onSaved()
                }
                outcome.saved.isNotEmpty() -> {
                    alert = ShareAlert(
                        title = "部分保存成功",
                        message = saveReport(outcome),
                        finishOnConfirm = true,
                    )
                }
                else -> {
                    alert = ShareAlert(
                        title = if (outcome.skipped.isNotEmpty()) "没有保存" else "保存失败",
                        message = saveReport(outcome),
                    )
                }
            }
        }
    }

    PrismScaffold(
        title = "保存到…",
        subtitle = payload.subtitle,
        leading = {
            Icon(
                Icons.Rounded.Close,
                contentDescription = "关闭",
                tint = colors.onSurface,
                modifier = Modifier.size(22.dp),
            )
        },
        leadingOnClick = onClose,
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = 32.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item {
                SharePreview(payload)
                Spacer(Modifier.height(8.dp))
            }

            if (payload.isEmpty) {
                item {
                    PrismCard(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = "这次分享没有带文件或文字",
                            style = PrismType.Headline,
                            color = colors.onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "回到原来的应用重新分享一次；也可以先检查保存位置。",
                            style = PrismType.Subheadline,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }

            if (!hasStorageAccess) {
                item {
                    PrismCard(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = "需要「所有文件访问」权限",
                            style = PrismType.Headline,
                            color = colors.onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "要把文件写进相册、下载、电影这些公共目录，先给工具箱存储权限。",
                            style = PrismType.Subheadline,
                            color = colors.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PrismTonalButton(text = "重新检查", onClick = onStorageAccessChanged)
                            PrismButton(text = "去授权", onClick = onRequestAccess)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }

            item {
                PrismSectionHeader("保存位置", first = true)
                if (locations.isEmpty()) {
                    PrismListGroup {
                        PrismListRow(
                            title = "还没有保存位置",
                            subtitle = "先添加一个目录，分享时才能一键落盘",
                            leading = { BoxLeadingGlyph(Icons.Rounded.Folder) },
                            onClick = onManageLocations,
                        )
                    }
                } else {
                    PrismListGroup {
                        locations.forEachIndexed { index, folder ->
                            PrismListRow(
                                title = folder.name,
                                subtitle = folder.displayPath,
                                leading = { BoxLeadingGlyph(Icons.Rounded.Folder) },
                                trailing = {
                                    if (folder.id == lastLocationId) {
                                        BoxTrailingValue("最近")
                                    }
                                },
                                showDivider = index != locations.lastIndex,
                                onClick = { saveTo(folder) },
                            )
                        }
                    }
                }
                PrismListFooter(
                    "点一个位置立即保存 · 同名文件${strategy.label} · " +
                        if (scanMedia) "保存后通知相册" else "不通知相册",
                )
            }

            if (payload.downloadUrl != null || payload.detectedUrl != null) {
                item {
                    Spacer(Modifier.height(10.dp))
                    PrismSectionHeader("链接")
                    PrismListGroup {
                        PrismListRow(
                            title = "交给下载中心",
                            subtitle = payload.downloadUrl ?: payload.detectedUrl,
                            leading = { BoxLeadingGlyph(Icons.Rounded.Link) },
                            trailing = {
                                Icon(
                                    Icons.Rounded.Download,
                                    contentDescription = null,
                                    tint = colors.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            },
                            onClick = {
                                payload.detectedUrl?.let(onOpenDownloads)
                            },
                        )
                    }
                    PrismListFooter(
                        if (payload.downloadUrl != null) {
                            "点上面的保存位置会直接下载；交给下载中心可以多线程续传。"
                        } else {
                            "文字里夹着链接，默认只保存文字；需要下载就交给下载中心。"
                        },
                    )
                }
            }

            item {
                Spacer(Modifier.height(14.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PrismTonalButton(
                        text = "管理保存位置",
                        modifier = Modifier.weight(1f),
                        onClick = onManageLocations,
                    )
                    if (payload.detectedUrl != null) {
                        PrismTonalButton(
                            text = "下载中心",
                            onClick = { onOpenDownloads(payload.detectedUrl) },
                        )
                    }
                }
            }
        }
    }

    if (busy) {
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
            ),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 48.dp),
                contentAlignment = Alignment.Center,
            ) {
                PrismCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            color = colors.primary,
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "正在保存…",
                                style = PrismType.Headline,
                                color = colors.onSurface,
                            )
                            Text(
                                text = "文件会直接写入所选目录",
                                style = PrismType.Footnote,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    alert?.let { current ->
        PrismAlert(
            title = current.title,
            message = current.message,
            confirmText = if (current.finishOnConfirm) "完成" else "好",
            dismissText = null,
            onDismiss = { alert = null },
            onConfirm = {
                alert = null
                if (current.finishOnConfirm) onSaved()
            },
        )
    }
}

@Composable
private fun SharePreview(payload: SharePayload) {
    val colors = LocalPrismColors.current
    PrismCard(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(42.dp)
                    .background(colors.primary.copy(alpha = 0.12f), io.github.prism.ui.squircle(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (payload.items.size > 1) Icons.Rounded.Description
                    else payload.items.firstOrNull()?.let(::kindIcon)
                        ?: if (payload.downloadUrl != null) Icons.Rounded.Link else Icons.Rounded.SaveAlt,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = payload.title,
                    style = PrismType.Headline,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = payload.subtitle,
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }

        if (payload.items.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            payload.items.take(4).forEach { item ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        kindIcon(item),
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = item.name,
                        style = PrismType.Subheadline,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (item.size > 0) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = BoxFormat.bytes(item.size),
                            style = PrismType.Caption1,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
            if (payload.items.size > 4) {
                Text(
                    text = "还有 ${payload.items.size - 4} 个文件",
                    style = PrismType.Caption1,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(start = 24.dp, top = 2.dp),
                )
            }
        }

        payload.text?.takeIf { it.isNotBlank() }?.let { text ->
            Spacer(Modifier.height(10.dp))
            Text(
                text = text,
                style = PrismType.Subheadline,
                color = colors.onSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun kindIcon(item: ShareItem): ImageVector = when (item.kind) {
    ShareKind.IMAGE -> Icons.Rounded.Image
    ShareKind.VIDEO -> Icons.Rounded.Movie
    ShareKind.AUDIO -> Icons.Rounded.Audiotrack
    ShareKind.TEXT -> Icons.Rounded.Description
    ShareKind.LINK -> Icons.Rounded.Link
    ShareKind.FILE -> Icons.Rounded.Description
}

private fun saveReport(outcome: SaveOutcome): String {
    val lines = mutableListOf<String>()
    if (outcome.saved.isNotEmpty()) {
        lines += "已保存 ${outcome.saved.size} 个文件到「${outcome.folder.name}」"
        outcome.saved.take(3).forEach { lines += "· ${it.name}" }
        if (outcome.saved.size > 3) lines += "· 还有 ${outcome.saved.size - 3} 个"
    }
    outcome.skipped.forEach { lines += "跳过 ${it.name}：${it.reason}" }
    outcome.errors.take(4).forEach { lines += it }
    if (outcome.errors.size > 4) lines += "还有 ${outcome.errors.size - 4} 条错误"
    return lines.joinToString("\n").ifBlank { "没有可保存的内容" }
}
