package com.bacosta.d.box.dl

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import ui.feice.mochi.basic.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.LocalPrismSurface
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismGlyphs
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismTonalButton
import io.github.prism.ui.PrismType
import io.github.prism.ui.squircle
import io.github.prism.ui.PrismSheetHeader
import androidx.compose.foundation.layout.Box

/**
 * 新建 / 编辑一条下载——底部面板（ADM 编辑器的移植精简版）。
 *
 * 面板里是：标题、链接与文件名、目录 / 类型两行、高级折叠（完整路径 / UA），
 * 最底下一对按钮。文件名与类型跟着链接自动推导，手动改过就不再覆盖。
 */
@Composable
fun DownloadEditor(
    existing: DownloadItem?,
    initialUrl: String?,
    onSave: (DownloadItem) -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    var link by rememberSaveable { mutableStateOf(existing?.url ?: initialUrl.orEmpty()) }
    var autoName by rememberSaveable {
        mutableStateOf(initialUrl?.let(::fileNameFromUrl).orEmpty())
    }
    var name by rememberSaveable { mutableStateOf(existing?.name ?: autoName) }
    var nameManual by rememberSaveable { mutableStateOf(false) }
    var kindManual by rememberSaveable { mutableStateOf(false) }
    // 保存目录统一走 box 的输出路径，不给用户挑。
    // 之前这一行在组合体里：DownloadDirs.current 会 mkdirs（一次文件系统调用），
    // 每次重组都要重做一遍。记住它就好。
    val defaultFolder = remember { DownloadDirs.current(context) }
    val folder = defaultFolder
    var kindIndex by rememberSaveable {
        mutableStateOf(existing?.kind?.ordinal ?: kindForName(autoName).ordinal)
    }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var path by rememberSaveable { mutableStateOf(existing?.path ?: "") }
    var userAgent by rememberSaveable { mutableStateOf("") }
    // 线程数 / 分片大小：0 = 跟随全局设置（设置 → 下载器）
    var threads by rememberSaveable { mutableStateOf(existing?.threads ?: 0) }
    var chunkBytes by rememberSaveable { mutableStateOf(existing?.chunkBytes ?: 0L) }
    val kind = FileKind.entries[kindIndex]

    // 名字和类型跟着链接走，用户手动编辑后就不再覆盖
    LaunchedEffect(link) {
        val derived = fileNameFromUrl(link)
        if (!nameManual || name.isBlank() || name == autoName) {
            name = derived
            autoName = derived
        }
        if (!kindManual) {
            kindIndex = kindForName(derived).ordinal
        }
    }

    fun buildItem(): DownloadItem {
        val cleanName = name.ifBlank { fileNameFromUrl(link) }
        val resolvedKind = if (kindManual) kind else kindForName(cleanName)
        val fullPath = path.ifBlank { folder + cleanName }
        return (existing ?: DownloadItem(
            id = System.currentTimeMillis(),
            name = cleanName,
            url = link.trim(),
            path = fullPath,
            sizeBytes = 0L,
            downloadedBytes = 0L,
            status = DownloadStatus.Queued,
            kind = resolvedKind,
        )).copy(
            name = cleanName,
            url = link.trim(),
            path = fullPath,
            kind = resolvedKind,
            status = DownloadStatus.Queued,
            speedBps = 0L,
            headers = existing?.headers ?: if (userAgent.isNotBlank()) mapOf("User-Agent" to userAgent) else emptyMap(),
            threads = threads,
            chunkBytes = chunkBytes,
        )
    }

    PrismModalSheet(onDismissRequest = onCancel, skipPartiallyExpanded = true) {
        SheetTitleCompat(
            text = "编辑下载",
            subtitle = if (existing == null) "新建任务" else existing.name,
        )
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            PrismListGroup {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    FieldLabelCompat("链接")
                    BoxField(
                        value = link,
                        onValueChange = { link = it },
                        placeholder = "https:// 或 content://",
                        imeAction = ImeAction.Next,
                    )
                    Spacer(Modifier.height(12.dp))
                    FieldLabelCompat("文件名")
                    BoxField(
                        value = name,
                        onValueChange = {
                            name = it
                            nameManual = it.isNotBlank()
                        },
                        placeholder = "文件名",
                    )
                }
                EditorArrow(
                    title = "类型",
                    summary = kind.label,
                    onClick = {
                        kindIndex = (kindIndex + 1) % FileKind.entries.size
                        kindManual = true
                    },
                )
                EditorArrow(
                    title = "高级（路径、UA、线程、分片）",
                    summary = "完整路径、自定义 User-Agent、线程数、分片大小",
                    onClick = { advanced = !advanced },
                    last = !advanced,
                )
            }

            if (advanced) {
                PrismListGroup {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        FieldLabelCompat("完整路径")
                        BoxField(
                            value = path,
                            onValueChange = { path = it },
                            placeholder = "留空则用上面的目录",
                        )
                        Spacer(Modifier.height(12.dp))
                        FieldLabelCompat("User-Agent")
                        BoxField(
                            value = userAgent,
                            onValueChange = { userAgent = it },
                            placeholder = "留空用默认（桌面 Chrome）",
                        )
                        Spacer(Modifier.height(12.dp))
                        FieldLabelCompat("下载线程数")
                        BoxField(
                            value = if (threads > 0) threads.toString() else "",
                            onValueChange = {
                                threads = it.trim().toIntOrNull()?.let { n ->
                                    (((n.coerceIn(8, 128) + 4) / 8) * 8).coerceIn(8, 128)
                                } ?: 0
                            },
                            placeholder = "跟随全局设置",
                        )
                        Spacer(Modifier.height(12.dp))
                        FieldLabelCompat("分片大小")
                        BoxField(
                            value = if (chunkBytes > 0L) "${chunkBytes / 1024 / 1024} MiB" else "",
                            onValueChange = {
                                val mib = it.trim().removeSuffix("MiB").trim().toIntOrNull()
                                chunkBytes = if (mib == null) 0L else mib.coerceIn(1, 64).toLong() * 1024 * 1024
                            },
                            placeholder = "跟随全局设置（MiB）",
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PrismTonalButton(text = "取消", onClick = onCancel)
            Spacer(Modifier.weight(1f))
            PrismButton(
                text = "开始",
                onClick = { onSave(buildItem()) },
                enabled = link.isNotBlank(),
            )
        }
    }
}

@Composable
private fun SheetTitleCompat(text: String, subtitle: String? = null) {
    val colors = LocalPrismColors.current
    PrismSheetHeader(title = text, subtitle = subtitle)
}

/** 输入框：比所在层深一级的底，12 圆角，无边框（ADM 的 PrismField）。 */
@Composable
private fun BoxField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "",
    modifier: Modifier = Modifier,
    imeAction: ImeAction = ImeAction.Done,
) {
    val colors = LocalPrismColors.current
    val level = LocalPrismSurface.current.next
    Box(
        modifier
            .fillMaxWidth()
            .clip(squircle(12.dp))
            .background(level.colorOf(colors))
            .padding(horizontal = 14.dp, vertical = 13.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) {
            Text(
                text = placeholder,
                style = PrismType.Body,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = PrismType.Body.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(imeAction = imeAction),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 输入框上的一行标签。 */
@Composable
private fun FieldLabelCompat(text: String) {
    val colors = LocalPrismColors.current
    Text(
        text = text,
        style = PrismType.Footnote,
        color = colors.onSurfaceVariant,
        modifier = Modifier.padding(start = 2.dp, bottom = 6.dp),
    )
}

/** 打开/展开另一行的行。 */
@Composable
private fun EditorArrow(
    title: String,
    summary: String? = null,
    onClick: () -> Unit,
    last: Boolean = false,
) {
    val colors = LocalPrismColors.current
    PrismListRow(
        title = title,
        subtitle = summary,
        showDivider = !last,
        onClick = onClick,
        trailing = {
            PrismGlyphs.Chevron(color = colors.onSurfaceVariant, size = 16.dp)
        },
    )
}
