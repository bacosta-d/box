package com.bacosta.d.box.sim

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import com.bacosta.d.box.RootBridge
import org.json.JSONObject
import java.util.Locale

/** A SIM card's public telephony state, read only after READ_PHONE_STATE is granted. */
data class SimCardInfo(
    val slot: Int,
    val subId: Int,
    val carrier: String,
    val countryIso: String,
    val operatorNumeric: String,
    val defaultData: Boolean,
    val ready: Boolean,
)

object CountryPresets {
    data class CountryInfo(val code: String, val name: String)

    private val isoRegex = Regex("[a-z]{2}")
    private val numericRegex = Regex("[0-9]{3,6}")

    private val definitions = listOf(
        CountryInfo("CN", "中国"),
        CountryInfo("HK", "中国香港"),
        CountryInfo("MO", "中国澳门"),
        CountryInfo("TW", "中国台湾"),
        CountryInfo("JP", "日本"),
        CountryInfo("KR", "韩国"),
        CountryInfo("US", "美国"),
        CountryInfo("GB", "英国"),
        CountryInfo("DE", "德国"),
        CountryInfo("FR", "法国"),
        CountryInfo("IT", "意大利"),
        CountryInfo("ES", "西班牙"),
        CountryInfo("PT", "葡萄牙"),
        CountryInfo("RU", "俄罗斯"),
        CountryInfo("IN", "印度"),
        CountryInfo("AU", "澳大利亚"),
        CountryInfo("NZ", "新西兰"),
        CountryInfo("SG", "新加坡"),
        CountryInfo("MY", "马来西亚"),
        CountryInfo("TH", "泰国"),
        CountryInfo("VN", "越南"),
        CountryInfo("ID", "印度尼西亚"),
        CountryInfo("PH", "菲律宾"),
        CountryInfo("CA", "加拿大"),
        CountryInfo("MX", "墨西哥"),
        CountryInfo("BR", "巴西"),
        CountryInfo("AR", "阿根廷"),
        CountryInfo("ZA", "南非"),
    )

    val countries: List<CountryInfo> = definitions.sortedBy { it.name }

    private val namesByCode: Map<String, String> =
        definitions.associate { it.code to it.name }

    fun nameOf(code: String): String =
        namesByCode[code.trim().uppercase(Locale.ROOT)] ?: code.uppercase(Locale.ROOT)

    fun normalizeIso(value: String?): String? =
        value?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.matches(isoRegex) }

    fun normalizeNumeric(value: String?): String? =
        value?.takeIf { it.matches(numericRegex) }
}

/**
 * Reads public SIM state and coordinates transient CarrierConfig country writes with snapshots.
 * The bridge call runs as root; the actual write happens inside the registered instrumentation.
 */
object SimCountry {
    private const val PREFS = "sim_country_override_v1"
    private const val ISO_PREFIX = "iso_"
    private const val NUMERIC_PREFIX = "numeric_"
    private val LOCK = Any()

    @SuppressLint("MissingPermission")
    fun cards(context: Context): List<SimCardInfo> {
        val subscriptions = context.getSystemService(SubscriptionManager::class.java)
            ?.activeSubscriptionInfoList
            .orEmpty()
        val telephony = context.getSystemService(TelephonyManager::class.java)
            ?: return emptyList()
        val defaultDataSubId = SubscriptionManager.getDefaultDataSubscriptionId()
        return subscriptions.mapNotNull { info ->
            runCatching {
                val subId = info.subscriptionId
                if (!SubscriptionManager.isValidSubscriptionId(subId) || info.simSlotIndex < 0) {
                    return@runCatching null
                }
                val phone = telephony.createForSubscriptionId(subId)
                SimCardInfo(
                    slot = info.simSlotIndex + 1,
                    subId = subId,
                    carrier = info.carrierName?.toString().orEmpty()
                        .ifEmpty { phone.networkOperatorName.orEmpty() },
                    countryIso = phone.simCountryIso.orEmpty().uppercase(Locale.ROOT),
                    operatorNumeric = phone.simOperator.orEmpty(),
                    defaultData = subId == defaultDataSubId,
                    ready = phone.simState == TelephonyManager.SIM_STATE_READY,
                )
            }.getOrNull()
        }.sortedBy { it.slot }
    }

    private data class Snapshot(
        val isoKey: String,
        val numericKey: String,
        val iso: String?,
        val numeric: String?,
    )

    fun restoreTarget(context: Context, card: SimCardInfo): String? {
        if (CountryPresets.normalizeNumeric(card.operatorNumeric) == null) return null
        val snapshot = readSnapshot(context, card.subId)
        if (snapshot.numeric != card.operatorNumeric) return null
        return resolveRestoreIso(card.operatorNumeric, snapshot.iso)
    }

    fun apply(context: Context, apkPath: String, card: SimCardInfo, countryIso: String): String =
        synchronized(LOCK) {
            val target = requireIso(countryIso)
            val phone = phoneFor(context, card.subId)
            val numeric = requireNumeric(phone.simOperator)
            val current = requireIso(phone.simCountryIso)
            val snapshot = readSnapshot(context, card.subId)
            if ((snapshot.iso == null) != (snapshot.numeric == null)) {
                throw IllegalStateException("国家码还原快照不完整")
            }
            if (snapshot.numeric != null && snapshot.numeric != numeric) {
                throw IllegalStateException("SIM 卡已变化，不能覆盖旧卡的国家码快照")
            }
            if (snapshot.iso == null) {
                val original = resolveRestoreIso(numeric, current)
                    ?: throw IllegalStateException("无法确定这张 SIM 的原始国家码")
                val prefs = preferences(context)
                if (!prefs.edit()
                        .putString(snapshot.isoKey, original)
                        .putString(snapshot.numericKey, numeric)
                        .commit()
                ) {
                    throw IllegalStateException("无法保存国家码快照")
                }
            }
            writeAndVerify(context, apkPath, "apply", card.subId, target, numeric, phone)
        }

    fun restore(context: Context, apkPath: String, card: SimCardInfo): String =
        synchronized(LOCK) {
            val phone = phoneFor(context, card.subId)
            val numeric = requireNumeric(phone.simOperator)
            val snapshot = readSnapshot(context, card.subId)
            if (snapshot.iso == null || snapshot.numeric == null) {
                throw IllegalStateException("这张 SIM 没有可用的国家码快照")
            }
            if (snapshot.numeric != numeric) {
                throw IllegalStateException("SIM 卡已变化，拒绝还原另一张卡的国家码")
            }
            val target = resolveRestoreIso(numeric, snapshot.iso)
                ?: throw IllegalStateException("无法确定这张 SIM 的原始国家码")
            val message = writeAndVerify(context, apkPath, "restore", card.subId, target, numeric, phone)
            val prefs = preferences(context)
            if (!prefs.edit()
                    .remove(snapshot.isoKey)
                    .remove(snapshot.numericKey)
                    .commit()
            ) {
                throw IllegalStateException("国家码已还原，但本地快照清理失败")
            }
            message
        }

    private fun preferences(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun readSnapshot(context: Context, subId: Int): Snapshot {
        val isoKey = ISO_PREFIX + subId
        val numericKey = NUMERIC_PREFIX + subId
        val prefs = preferences(context)
        return Snapshot(isoKey, numericKey, prefs.getString(isoKey, null), prefs.getString(numericKey, null))
    }

    private fun writeAndVerify(
        context: Context,
        apkPath: String,
        action: String,
        subId: Int,
        target: String,
        numeric: String,
        phone: TelephonyManager,
    ): String {
        val message = bridge(context, apkPath, action, subId, target, numeric)
        verifyReportedCountry(phone, target)
        return message
    }

    private fun bridge(
        context: Context,
        apkPath: String,
        action: String,
        subId: Int,
        countryIso: String,
        numeric: String,
    ): String {
        val result = RootBridge(apkPath).ok(
            JSONObject()
                .put("op", "sim-country")
                .put("action", action)
                .put("sub_id", subId)
                .put("country_iso", countryIso)
                .put("expected_operator_numeric", numeric),
            40_000,
        )
        return result.optString("message")
    }

    private fun verifyReportedCountry(phone: TelephonyManager, expected: String) {
        for (attempt in 0 until 8) {
            if (expected.equals(phone.simCountryIso, ignoreCase = true)) return
            Thread.sleep(250)
        }
        throw IllegalStateException(
            "国家码写入命令已返回，但 SIM 报告的国家码没有变成 ${expected.uppercase(Locale.ROOT)}；快照已保留",
        )
    }

    private fun phoneFor(context: Context, subId: Int): TelephonyManager {
        val manager = context.getSystemService(TelephonyManager::class.java)
            ?: throw IllegalStateException("TelephonyManager 不可用")
        return manager.createForSubscriptionId(subId)
    }

    private fun requireIso(value: String?): String =
        CountryPresets.normalizeIso(value)
            ?: throw IllegalArgumentException("国家码必须是两个字母")

    private fun requireNumeric(value: String?): String =
        CountryPresets.normalizeNumeric(value)
            ?: throw IllegalStateException("读取不到 SIM 运营商代码")

    /** MCC 460 is physical mainland China regardless of a reported override. */
    private fun resolveRestoreIso(numeric: String, savedIso: String?): String? {
        val mcc = requireNumeric(numeric).take(3)
        if (mcc == "460") return "cn"
        return CountryPresets.normalizeIso(savedIso)
    }
}
