package com.bacosta.d.box

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismGlyphs
import io.github.prism.ui.PrismListFooter
import io.github.prism.ui.PrismListGroup
import io.github.prism.ui.PrismListRow
import io.github.prism.ui.PrismModalSheet
import io.github.prism.ui.PrismScaffold
import io.github.prism.ui.PrismSearchField
import io.github.prism.ui.PrismSectionHeader
import io.github.prism.ui.PrismType
import io.github.prism.ui.PrismValueRow
import kotlinx.coroutines.launch

@Composable
fun GitHubPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()

    var url by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var repo by remember { mutableStateOf<String?>(null) }
    var releases by remember { mutableStateOf<List<GitHub.Release>>(emptyList()) }
    var selected by remember { mutableIntStateOf(0) }
    var showVersions by remember { mutableStateOf(false) }

    fun resolve() {
        val ref = GitHub.parse(url)
        if (ref == null) {
            error = "不是有效的 GitHub 链接"
            repo = null
            releases = emptyList()
            return
        }
        scope.launch {
            loading = true
            error = null
            releases = emptyList()
            repo = ref.fullName
            selected = 0
            runCatching { GitHub.resolve(ref) }
                .onSuccess { releases = it }
                .onFailure { error = it.message ?: it.toString() }
            loading = false
        }
    }

    PrismScaffold(
        title = "GitHub 解析",
        subtitle = repo ?: "release 资产与镜像",
        leading = { PrismGlyphs.Chevron(color = colors.onSurface, pointingRight = false) },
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
                Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    PrismSearchField(
                        value = url,
                        onValueChange = { url = it },
                        placeholder = "github.com/owner/repo 或 release 链接",
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        PrismButton(
                            text = if (loading) "解析中…" else "解析",
                            onClick = { resolve() },
                            enabled = url.isNotBlank() && !loading,
                        )
                    }
                }
            }

            if (error != null) {
                item {
                    PrismSectionHeader("解析失败", first = true)
                    PrismListGroup {
                        PrismListRow(title = error!!, subtitle = "检查链接，或稍后再试（镜像偶尔会 5xx）")
                    }
                }
            }

            val release = releases.getOrNull(selected)
            if (release != null) {
                item {
                    PrismSectionHeader("版本", first = true)
                    PrismListGroup {
                        PrismValueRow(
                            title = "当前版本",
                            value = release.tag.ifBlank { release.name }.ifBlank { "—" },
                            showDivider = true,
                            onClick = { if (releases.size > 1) showVersions = true },
                        )
                        PrismValueRow(
                            title = "仓库主页",
                            value = repo ?: "",
                            onClick = {
                                repo?.let { full ->
                                    runCatching {
                                        context.startActivity(
                                            Intent(
                                                Intent.ACTION_VIEW,
                                                Uri.parse("https://github.com/$full"),
                                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    }
                                }
                            },
                        )
                    }
                }

                item {
                    PrismSectionHeader("下载", caption = "${release.assets.size} 个文件")
                    PrismListGroup {
                        release.assets.forEachIndexed { index, asset ->
                            PrismListRow(
                                title = asset.name,
                                subtitle = buildString {
                                    append(if (asset.sizeBytes > 0) asset.sizeBytes.formatBytes() else "—")
                                    if (asset.source) append(" · 源码包")
                                },
                                showDivider = index != release.assets.lastIndex,
                                onClick = {
                                    openWithSystem(context, asset)
                                },
                                trailing = {
                                    Text(
                                        text = "复制",
                                        style = PrismType.Caption2,
                                        color = colors.primary,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable {
                                                copyText(
                                                    context,
                                                    GitHub.mirrored(asset.url),
                                                    "镜像链接",
                                                )
                                            }
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                },
                            )
                        }
                    }
                    PrismListFooter("点一条会弹出下载方式（浏览器 / ADM 等），不会直接进安装器；右侧「复制」只复制地址。")
                    Spacer(Modifier.height(24.dp))
                }
            } else if (!loading && error == null) {
                item {
                    PrismSectionHeader("说明", first = true)
                    PrismListGroup {
                        PrismListRow(
                            title = "支持哪些链接",
                            subtitle = "仓库、/releases、/releases/tag/x、/releases/download/x/file、/archive/…",
                        )
                    }
                    PrismListFooter("解析走 GitHub API，失败时自动改走 cdn.gh-proxy.org 镜像。")
                }
            }
        }
    }

    if (showVersions) {
        PrismModalSheet(
            onDismissRequest = { showVersions = false },
            skipPartiallyExpanded = true,
        ) {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    text = "选择版本",
                    style = PrismType.PageTitle,
                    color = colors.onSurface,
                    modifier = Modifier.padding(start = 22.dp, top = 4.dp, bottom = 10.dp),
                )
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                    item {
                        PrismListGroup {
                            releases.forEachIndexed { index, item ->
                                PrismListRow(
                                    title = item.tag.ifBlank { item.name }.ifBlank { "—" },
                                    subtitle = buildString {
                                        append(item.publishedAt?.take(10) ?: "—")
                                        if (item.prerelease) append(" · 预发布")
                                    },
                                    showDivider = index != releases.lastIndex,
                                    onClick = {
                                        selected = index
                                        showVersions = false
                                    },
                                    trailing = if (index == selected) {
                                        {
                                            Icon(
                                                Icons.Rounded.Check,
                                                contentDescription = null,
                                                tint = colors.primary,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

/**
 * 把镜像地址交给系统应用下载。
 *
 * 链接以 .apk 结尾时，系统的安装器会注册 VIEW + http/https 过滤器，
 * 裸 ACTION_VIEW 会被直接路由到安装器；这里显式声明 octet-stream，
 * 让安装器不参与匹配，再用 chooser 让浏览器 / ADM 等接手下。
 */
private fun openWithSystem(context: Context, asset: GitHub.Asset) {
    val url = GitHub.mirrored(asset.url)
    val view = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(Uri.parse(url), "application/octet-stream")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val chooser = Intent.createChooser(view, "选择下载方式")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (runCatching { context.startActivity(chooser) }.isSuccess) return

    val share = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, url)
    }
    runCatching {
        context.startActivity(
            Intent.createChooser(share, "用哪个应用下载")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }.onFailure { toast(context, "没有应用能处理这个链接") }
}
