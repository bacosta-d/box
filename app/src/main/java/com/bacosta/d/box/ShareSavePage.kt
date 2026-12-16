package com.bacosta.d.box

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Settings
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
import com.bacosta.d.box.share.ShareSaveEngine
import com.bacosta.d.box.share.ShareSaveStore
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismSwitch
import io.github.prism.ui.PrismType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 工具箱里的「分享保存」配置页。
 *
 * 保存位置不再单独维护：所有分享都落到 box 设置里的统一输出路径，
 * 这一页只展示当前路径、同名策略、相册通知和最近记录。
 */
@Composable
fun ShareSavePage(
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val output = remember { ShareSaveStore.outputFolder(context) }
    var strategy by remember { mutableStateOf(ShareSaveStore.duplicateStrategy(context)) }
    var scanMedia by remember { mutableStateOf(ShareSaveStore.scanMedia(context)) }
    var history by remember { mutableStateOf(ShareSaveStore.history(context)) }
    var clearHistoryConfirm by remember { mutableStateOf(false) }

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
                        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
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
                                text = "分享 → 保存到工具箱 → 点保存",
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
                PrismSectionHeader("输出路径", first = true)
                PrismListGroup {
                    PrismListRow(
                        title = "box 统一输出路径",
                        subtitle = output.displayPath,
                        leading = { BoxLeadingGlyph(Icons.Rounded.Folder) },
                        trailing = { BoxInlineAction("去设置", onOpenSettings) },
                        onClick = onOpenSettings,
                    )
                }
                PrismListFooter(
                    "路径跟随「设置 → 存储 → 输出路径」，下载、壁纸等工具共用同一个根目录。",
                )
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
                Spacer(Modifier.height(40.dp))
            }
        }
    }

    if (clearHistoryConfirm) {
        PrismAlert(
            title = "清空保存记录？",
            message = "只清空这一页的记录，已经保存的文件还在输出目录。",
            confirmText = "清空",
            destructive = true,
            onDismiss = { clearHistoryConfirm = false },
            onConfirm = {
                ShareSaveStore.clearHistory(context)
                history = ShareSaveStore.history(context)
                clearHistoryConfirm = false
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
