package com.bacosta.d.box

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bacosta.d.box.core.BoxFormat
import com.bacosta.d.box.share.DuplicateStrategy
import com.bacosta.d.box.share.SaveLocation
import com.bacosta.d.box.share.ShareSaveEngine
import com.bacosta.d.box.share.ShareSaveStore
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSwitch
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class LocationEditorTarget(val existing: SaveLocation?)

/**
 * 工具箱里的「分享保存」配置页：管理保存位置、同名策略、相册通知和最近记录。
 *
 * 真正的入口在系统分享面板（[ShareSaveActivity]）；这一页只负责把「分享后点哪个
 * 位置」这件小事配置好，所以列表保持短、操作都有确认，不在这里塞文件浏览。
 */
@Composable
fun ShareSavePage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    var locations by remember { mutableStateOf(ShareSaveStore.locations(context)) }
    var strategy by remember { mutableStateOf(ShareSaveStore.duplicateStrategy(context)) }
    var scanMedia by remember { mutableStateOf(ShareSaveStore.scanMedia(context)) }
    var history by remember { mutableStateOf(ShareSaveStore.history(context)) }
    var editor by remember { mutableStateOf<LocationEditorTarget?>(null) }
    var editorName by remember { mutableStateOf("") }
    var editorPath by remember { mutableStateOf("") }
    var editorError by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<SaveLocation?>(null) }
    var resetConfirm by remember { mutableStateOf(false) }
    var clearHistoryConfirm by remember { mutableStateOf(false) }

    fun reload() {
        locations = ShareSaveStore.locations(context)
        history = ShareSaveStore.history(context)
    }

    fun openEditor(existing: SaveLocation?) {
        editor = LocationEditorTarget(existing)
        editorName = existing?.name ?: ""
        editorPath = existing?.displayPath ?: ""
        editorError = null
    }

    PrismScaffold(
        title = "分享保存",
        subtitle = "分享菜单里的文件中转站",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = 40.dp,
            ),
        ) {
            item {
                PrismCard(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(40.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.SaveAlt,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "分享 → 保存到工具箱 → 点位置",
                                style = PrismType.Headline,
                                color = colors.onSurface,
                            )
                            Text(
                                text = "文件原样落盘，不改名、不转码；链接会下载内容，文字存成 .txt。",
                                style = PrismType.Footnote,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            item {
                PrismSectionHeader("保存位置", first = true)
                PrismListGroup {
                    if (locations.isEmpty()) {
                        PrismListRow(
                            title = "还没有保存位置",
                            subtitle = "点下面一行添加",
                            leading = { BoxLeadingGlyph(Icons.Rounded.Folder) },
                        )
                    } else {
                        locations.forEach { location ->
                            PrismListRow(
                                title = location.name,
                                subtitle = location.displayPath,
                                leading = { BoxLeadingGlyph(Icons.Rounded.Folder) },
                                showDivider = true,
                                onClick = { openEditor(location) },
                                trailing = {
                                    BoxInlineAction("删除") { deleteTarget = location }
                                },
                            )
                        }
                    }
                    PrismListRow(
                        title = "添加位置",
                        subtitle = "目录要绝对路径，例如 /sdcard/Download/我的收藏",
                        leading = { BoxLeadingGlyph(Icons.Rounded.Add) },
                        showDivider = locations.isNotEmpty(),
                        onClick = { openEditor(null) },
                    )
                    PrismListRow(
                        title = "恢复默认位置",
                        leading = { BoxLeadingGlyph(Icons.Rounded.Restore) },
                        onClick = { resetConfirm = true },
                    )
                }
                PrismListFooter("点一行改名或改路径；「删除」只移除入口，不动目录里的文件。")
            }

            item {
                Spacer(Modifier.height(12.dp))
                PrismSectionHeader("保存规则")
                PrismListGroup {
                    BoxDropdownRow(
                        title = "同名文件",
                        subtitle = "决定保存前怎么处理目录里的同名文件",
                        leading = { BoxLeadingGlyph(Icons.Rounded.Description) },
                        value = strategy.label,
                        options = DuplicateStrategy.entries.map { it.key to it.label },
                        selected = strategy.key,
                        onPick = { key ->
                            strategy = DuplicateStrategy.fromKey(key)
                            ShareSaveStore.setDuplicateStrategy(context, strategy)
                        },
                        showDivider = true,
                    )
                    PrismListRow(
                        title = "保存后通知相册",
                        subtitle = "让相册 / 文件管理器马上看到新文件",
                        leading = { BoxLeadingGlyph(Icons.Rounded.Image) },
                        trailing = {
                            PrismSwitch(
                                checked = scanMedia,
                                onCheckedChange = {
                                    scanMedia = it
                                    ShareSaveStore.setScanMedia(context, it)
                                },
                            )
                        },
                    )
                }
                PrismListFooter("自动改名会在扩展名前加 (1)、(2)；覆盖会替换同名文件；跳过保留原文件。")
            }

            item {
                Spacer(Modifier.height(12.dp))
                PrismSectionHeader("最近保存")
                if (history.isEmpty()) {
                    PrismListGroup {
                        PrismListRow(
                            title = "还没有保存记录",
                            subtitle = "从别的应用分享一次就会出现在这里",
                            leading = { BoxLeadingGlyph(Icons.Rounded.SaveAlt) },
                        )
                    }
                } else {
                    PrismListGroup {
                        history.take(12).forEach { record ->
                            PrismListRow(
                                title = record.name,
                                subtitle = "${record.folder} · ${formatTime(record.time)}" +
                                    if (record.bytes > 0) " · ${BoxFormat.bytes(record.bytes)}" else "",
                                leading = { BoxLeadingGlyph(historyIcon(record.mime)) },
                                trailing = { BoxCopyButton(record.path, "路径") },
                                showDivider = true,
                                onClick = { ShareSaveEngine.openSaved(context, record) },
                            )
                        }
                        PrismListRow(
                            title = "清空记录",
                            leading = { BoxLeadingGlyph(Icons.Rounded.Delete) },
                            onClick = { clearHistoryConfirm = true },
                        )
                    }
                    PrismListFooter("点一条打开文件；「路径」只复制完整路径，不打开。")
                }
            }

            item {
                Spacer(Modifier.height(12.dp))
                PrismSectionHeader("关于")
                PrismListGroup {
                    PrismListRow(
                        title = "分享保存",
                        subtitle = "落盘流程参考 Phone Saver（MIT）",
                        leading = { BoxLeadingGlyph(Icons.Rounded.SaveAlt) },
                        showDivider = true,
                    )
                    PrismListRow(
                        title = "在分享面板里的名字",
                        subtitle = "保存到工具箱",
                        leading = { BoxLeadingGlyph(Icons.Rounded.Folder) },
                        trailing = { BoxTrailingValue("系统分享") },
                    )
                }
                PrismListFooter(
                    "写入公共存储需要「所有文件访问」权限；没有授权时分享页会提示去设置。" +
                        " 源码：github.com/ScreamingHawk/phone-saver",
                )
                Spacer(Modifier.height(40.dp))
            }
        }
    }

    editor?.let { target ->
        PrismModalSheet(
            onDismissRequest = { editor = null },
            skipPartiallyExpanded = true,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .padding(horizontal = 22.dp, vertical = 8.dp),
            ) {
                Text(
                    text = if (target.existing == null) "添加保存位置" else "编辑保存位置",
                    style = PrismType.PageTitle,
                    color = colors.onSurface,
                )
                Spacer(Modifier.height(14.dp))
                Text("名称", style = PrismType.Footnote, color = colors.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                PrismSearchField(
                    value = editorName,
                    onValueChange = { editorName = it; editorError = null },
                    placeholder = "例如 收藏 / 截图 / 工作资料",
                    height = 46.dp,
                )
                Spacer(Modifier.height(12.dp))
                Text("目录", style = PrismType.Footnote, color = colors.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                PrismSearchField(
                    value = editorPath,
                    onValueChange = { editorPath = it; editorError = null },
                    placeholder = "/sdcard/Download/我的收藏",
                    height = 46.dp,
                )
                Spacer(Modifier.height(10.dp))
                PrismListGroup {
                    listOf(
                        "下载" to "/sdcard/Download/box",
                        "图片" to "/sdcard/Pictures/box",
                        "视频" to "/sdcard/Movies/box",
                        "音乐" to "/sdcard/Music/box",
                    ).forEachIndexed { index, preset ->
                        PrismListRow(
                            title = preset.first,
                            trailing = { BoxTrailingValue(preset.second.replace("/sdcard/", "")) },
                            showDivider = index != 3,
                            onClick = {
                                editorPath = preset.second
                                if (editorName.isBlank()) editorName = preset.first
                                editorError = null
                            },
                        )
                    }
                }
                editorError?.let { message ->
                    Spacer(Modifier.height(8.dp))
                    Text(message, style = PrismType.Footnote, color = colors.error)
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrismTonalButton(text = "取消", onClick = { editor = null })
                    PrismButton(
                        text = "保存",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val error = if (target.existing == null) {
                                ShareSaveStore.addLocation(context, editorName, editorPath)
                            } else {
                                ShareSaveStore.updateLocation(
                                    context,
                                    target.existing,
                                    editorName,
                                    editorPath,
                                )
                            }
                            if (error != null) {
                                editorError = error
                            } else {
                                reload()
                                editor = null
                            }
                        },
                    )
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    deleteTarget?.let { location ->
        PrismAlert(
            title = "删除这个保存位置？",
            message = "只会从列表里移除「${location.name}」，不会删除目录里的文件。",
            confirmText = "删除",
            destructive = true,
            onDismiss = { deleteTarget = null },
            onConfirm = {
                ShareSaveStore.removeLocation(context, location)
                deleteTarget = null
                reload()
            },
        )
    }

    if (resetConfirm) {
        PrismAlert(
            title = "恢复默认位置？",
            message = "当前的保存位置会被图片、下载、视频、音乐四个默认目录替换，文件本身不动。",
            confirmText = "恢复",
            onDismiss = { resetConfirm = false },
            onConfirm = {
                ShareSaveStore.resetLocations(context)
                resetConfirm = false
                reload()
            },
        )
    }

    if (clearHistoryConfirm) {
        PrismAlert(
            title = "清空保存记录？",
            message = "只清空这一页的记录，已经保存的文件还在原目录。",
            confirmText = "清空",
            destructive = true,
            onDismiss = { clearHistoryConfirm = false },
            onConfirm = {
                ShareSaveStore.clearHistory(context)
                clearHistoryConfirm = false
                reload()
            },
        )
    }
}

private fun historyIcon(mime: String) = when {
    mime.startsWith("image/") -> Icons.Rounded.Image
    mime.startsWith("video/") -> Icons.Rounded.Movie
    mime.startsWith("audio/") -> Icons.Rounded.Audiotrack
    else -> Icons.Rounded.Description
}

private fun formatTime(time: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(time))
