package com.bacosta.d.box

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.bacosta.d.box.sim.CountryPresets
import com.bacosta.d.box.sim.SimCardInfo
import com.bacosta.d.box.sim.SimCountry
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.PrismAlert
import io.github.prism.ui.PrismButton
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismChip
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
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private data class PendingCountryAction(
    val card: SimCardInfo,
    val target: String,
    val restore: Boolean,
    val title: String,
    val message: String,
    val confirmText: String,
) {
    companion object {
        fun apply(card: SimCardInfo, target: String): PendingCountryAction {
            val country = countryText(target)
            return PendingCountryAction(
                card = card,
                target = target,
                restore = false,
                title = "应用 SIM 国家码？",
                message = "将卡槽 ${card.slot} 的报告国家码改为 $country。\n\n" +
                    "这是临时 CarrierConfig 改写，重启后恢复；首次应用会保存原值。可能短暂影响运营商服务。",
                confirmText = "应用",
            )
        }

        fun restore(card: SimCardInfo, target: String): PendingCountryAction {
            return PendingCountryAction(
                card = card,
                target = target,
                restore = true,
                title = "还原 SIM 国家码？",
                message = "将卡槽 ${card.slot} 的报告国家码还原为 ${countryText(target)}。",
                confirmText = "还原",
            )
        }
    }
}

@Composable
fun SimCountryPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext }
    val colors = LocalPrismColors.current
    val scope = rememberCoroutineScope()
    val apkPath = remember { context.applicationInfo.sourceDir }

    var cards by remember { mutableStateOf<List<SimCardInfo>>(emptyList()) }
    var targets by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    val hasPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) ==
        PackageManager.PERMISSION_GRANTED
    var loading by remember { mutableStateOf(true) }
    var rootReady by remember { mutableStateOf<Boolean?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var report by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var picker by remember { mutableStateOf<SimCardInfo?>(null) }
    var pending by remember { mutableStateOf<PendingCountryAction?>(null) }
    var customIso by remember { mutableStateOf("") }
    val rootCheckNeeded = rootReady != true

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) reload++ else loading = false
    }

    LaunchedEffect(Unit) {
        if (!hasPermission) {
            permissionLauncher.launch(Manifest.permission.READ_PHONE_STATE)
        }
    }

    LaunchedEffect(reload, hasPermission) {
        if (!hasPermission) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        loadError = null
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                coroutineScope {
                    val list = async { SimCountry.cards(appContext) }
                    val root = async { if (rootCheckNeeded) Root.check() else null }
                    list.await() to root.await()
                }
            }
        }
        loaded.onSuccess { (list, root) ->
            cards = list
            if (root != null) rootReady = root
            val validSubIds = list.map { it.subId }.toSet()
            val initialTargets = buildMap {
                targets.forEach { (subId, value) ->
                    if (subId in validSubIds) put(subId, value)
                }
                list.forEach { card ->
                    if (!containsKey(card.subId)) {
                        CountryPresets.normalizeIso(card.countryIso)?.let { put(card.subId, it) }
                    }
                }
            }
            targets = initialTargets
        }.onFailure {
            loadError = it.message ?: it.toString()
        }
        loading = false
    }

    fun runAction(action: PendingCountryAction) {
        if (busy != null) return
        scope.launch {
            busy = if (action.restore) "正在还原国家码…" else "正在写入国家码…"
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    if (action.restore) {
                        SimCountry.restore(appContext, apkPath, action.card)
                    } else {
                        SimCountry.apply(appContext, apkPath, action.card, action.target)
                    }
                }
            }
            busy = null
            result.onSuccess {
                report = true to it
                reload++
            }.onFailure {
                report = false to (it.message ?: it.toString())
            }
        }
    }

    PrismScaffold(
        title = "SIM 国家码",
        subtitle = busy ?: "临时改写，重启后恢复",
        leading = { BoxBackGlyph() },
        leadingOnClick = onBack,
        actions = {
            BoxHelpButton(
                ToolHelp(
                    title = "SIM 国家码",
                    sections = listOf(
                        helpText(
                            "只改写当前订阅，不改 SIM 卡本身，重启后自动恢复。写入前会保存原值，可随时还原。" +
                                "部分运营商服务（如 IMS / VoLTE）可能短暂受影响。",
                        ),
                    ),
                ),
            )
            BoxRefreshButton { if (busy == null) reload++ }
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
                PrismCard(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(
                        "临时改写 SIM 报告的国家/地区",
                        style = PrismType.Headline,
                        color = colors.onSurface,
                    )
                }
            }

            rootReady?.let { ready ->
                if (!ready) {
                    item {
                        ReportCard(
                            ok = false,
                            text = "未取得 root。读取 SIM 卡不需要 root，但写入和还原需要。授权 root 后点右上角刷新。",
                        )
                    }
                }
            }

            report?.let { (ok, text) ->
                item { ReportCard(ok = ok, text = text) }
            }
            loadError?.let { text ->
                item { ReportCard(ok = false, text = text) }
            }

            when {
                !hasPermission -> item {
                    PrismCard(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text("需要电话权限", style = PrismType.Headline, color = colors.onSurface)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "用于读取双卡槽、运营商代码和当前国家码。收不到授权时，请到系统设置里允许「电话」权限。",
                            style = PrismType.Footnote,
                            color = colors.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(12.dp))
                        PrismButton(
                            text = "请求授权",
                            onClick = {
                                permissionLauncher.launch(Manifest.permission.READ_PHONE_STATE)
                            },
                        )
                    }
                }

                loading -> item { BoxLoadingHint("正在读取 SIM 卡…") }

                cards.isEmpty() -> item {
                    BoxEmptyState(
                        title = "没有可用的 SIM 卡",
                        message = "请确认已插卡、SIM 已就绪，并已授权电话权限",
                    )
                }

                else -> items(cards, key = { "sim-${it.subId}" }) { card ->
                    val target = targets[card.subId].orEmpty()
                    val restoreTarget = SimCountry.restoreTarget(appContext, card)
                    val canWrite = rootReady == true && card.ready &&
                        CountryPresets.normalizeNumeric(card.operatorNumeric) != null && busy == null

                    Column(Modifier.fillMaxWidth()) {
                        PrismSectionHeader(
                            title = "卡槽 ${card.slot}",
                            caption = buildString {
                                append("subId=").append(card.subId)
                                if (card.defaultData) append("，默认数据卡")
                                if (!card.ready) append("，SIM 未就绪")
                            },
                            modifier = Modifier.padding(top = 12.dp),
                        )
                        PrismListGroup {
                            PrismListRow(
                                title = "当前报告",
                                subtitle = "系统报告的国家/地区",
                                trailing = {
                                    Text(
                                        text = countryText(card.countryIso),
                                        style = PrismType.SubheadlineEmphasized,
                                        color = colors.onSurface,
                                    )
                                },
                                showDivider = true,
                            )
                            PrismListRow(
                                title = "运营商",
                                subtitle = card.operatorNumeric.ifBlank { "代码不可用" },
                                trailing = {
                                    Text(
                                        text = card.carrier.ifBlank { "未知" },
                                        style = PrismType.Footnote,
                                        color = colors.onSurfaceVariant,
                                    )
                                },
                                showDivider = true,
                            )
                            PrismListRow(
                                title = "目标国家/地区",
                                subtitle = "点这里选择，应用后立即生效",
                                trailing = {
                                    PrismChip(
                                        text = target.ifBlank { "选择" }
                                            .let { code -> countryText(code) },
                                        selected = target.isNotBlank(),
                                        onClick = { picker = card },
                                    )
                                },
                                showDivider = true,
                            )
                            PrismListRow(
                                title = "可还原为",
                                subtitle = if (restoreTarget == null) {
                                    "首次应用时会保存当前值"
                                } else {
                                    "使用本机保存的 SIM 快照"
                                },
                                trailing = {
                                    Text(
                                        text = restoreTarget?.let { countryText(it) } ?: "无",
                                        style = PrismType.Footnote,
                                        color = colors.onSurfaceVariant,
                                    )
                                },
                            )
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PrismTonalButton(
                                text = "还原",
                                enabled = canWrite && restoreTarget != null,
                                onClick = {
                                    pending = PendingCountryAction.restore(card, restoreTarget.orEmpty())
                                },
                            )
                            PrismButton(
                                text = if (busy != null) "处理中…" else "应用国家码",
                                enabled = canWrite && CountryPresets.normalizeIso(target) != null,
                                onClick = {
                                    pending = PendingCountryAction.apply(card, target)
                                },
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }
    }

    val pickerCard = picker
    if (pickerCard != null) {
        val selected = targets[pickerCard.subId].orEmpty()
        PrismModalSheet(
            onDismissRequest = {
                picker = null
                customIso = ""
            },
        ) {
            PrismSheetHeader(
                title = "选择国家/地区",
                subtitle = "卡槽 ${pickerCard.slot}，当前 ${countryText(pickerCard.countryIso)}",
            )
            LazyColumn(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
                    .padding(horizontal = 16.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                item {
                    PrismSearchField(
                        value = customIso,
                        onValueChange = { input ->
                            customIso = input.filter { it.isLetter() }
                                .take(2)
                                .uppercase(Locale.ROOT)
                        },
                        placeholder = "自定义两位代码，如 JP",
                    )
                    Spacer(Modifier.height(8.dp))
                    PrismButton(
                        text = "使用 $customIso",
                        enabled = CountryPresets.normalizeIso(customIso) != null,
                        onClick = {
                            targets = targets + (
                                pickerCard.subId to CountryPresets.normalizeIso(customIso).orEmpty()
                                )
                            picker = null
                            customIso = ""
                        },
                    )
                    Spacer(Modifier.height(14.dp))
                }
                items(CountryPresets.countries, key = { it.code }) { country ->
                    PrismListRow(
                        title = country.name,
                        subtitle = country.code,
                        trailing = {
                            if (selected.equals(country.code, ignoreCase = true)) {
                                Text(
                                    text = "已选",
                                    style = PrismType.Footnote,
                                    color = colors.primary,
                                )
                            }
                        },
                        showDivider = true,
                        onClick = {
                            targets = targets + (
                                pickerCard.subId to CountryPresets.normalizeIso(country.code).orEmpty()
                                )
                            picker = null
                            customIso = ""
                        },
                    )
                }
            }
        }
    }

    pending?.let { action ->
        PrismAlert(
            title = action.title,
            message = action.message,
            confirmText = action.confirmText,
            onConfirm = {
                pending = null
                runAction(action)
            },
            onDismiss = { pending = null },
        )
    }
}

@Composable
private fun ReportCard(ok: Boolean, text: String) {
    val colors = LocalPrismColors.current
    PrismCard(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        fill = if (ok) colors.successContainer else colors.errorContainer,
    ) {
        Text(
            text = text,
            style = PrismType.Footnote,
            color = if (ok) colors.onSuccessContainer else colors.onErrorContainer,
        )
    }
}

private fun countryText(code: String): String {
    val normalized = code.trim().uppercase(Locale.ROOT)
    if (normalized.isEmpty()) return "未知"
    return if (CountryPresets.normalizeIso(normalized) != null) {
        "${CountryPresets.nameOf(normalized)} · $normalized"
    } else {
        normalized
    }
}
