package com.bacosta.d.box

import android.content.Context
import com.bacosta.d.box.core.BoxShell
import org.json.JSONArray
import org.json.JSONObject

/**
 * 联网控制：按应用（uid）分别限制 Wi-Fi 与移动数据联网。
 *
 * 实现走 iptables 的 owner 模块：
 * - 两个自定义链 `BOX_NET_WIFI` / `BOX_NET_MOBILE`，被拦的 uid 依次 `-j REJECT`，链尾 `-j RETURN`；
 * - 把链分别挂在 Wi-Fi 接口（`wlan0`）与移动数据接口（`rmnet_*`）的 OUTPUT 上，
 *   同一条规则再压一份到 `fw_OUTPUT`（vendor 把带宽统计挪到别处时兜底）；
 * - `-j REJECT` 让被拦的应用立刻拿到「网络不可用」，而不是干等到超时。
 *
 * 只拦该应用自己的 socket，别的应用与系统自身不受影响。
 * iptables 规则重启就没了，[NetControlBootReceiver] 在开机后按保存的配置重放一次。
 */
internal object NetControl {

    /** Wi-Fi 侧接口：热点 / P2P 也走同一块物理网卡，一并算作 Wi-Fi。 */
    const val WIFI_IFACE = "wlan0"

    /** 移动数据侧接口前缀：各平台的数据口都按 `rmnet` 命名。 */
    const val MOBILE_IFACE_PREFIX = "rmnet"

    const val WIFI_CHAIN = "BOX_NET_WIFI"
    const val MOBILE_CHAIN = "BOX_NET_MOBILE"

    /** 规则文件写在 /data/local/tmp：root 与 app 两边都能读，开机重放用。 */
    const val RULE_FILE = "/data/local/tmp/box-net-control.rules"

    /** 同时写 IPv4 与 IPv6：只挡一种，应用还能绕过去。 */
    private val BINARIES = listOf("iptables", "ip6tables")

    private const val PREFS = "box_net_control"
    private const val KEY_RULES = "rules"

    /** 一条限制：某个应用的两个网络侧是否允许。 */
    data class Rule(val uid: Int, val pkg: String, val wifi: Boolean, val mobile: Boolean) {
        val blocked: Boolean get() = !wifi || !mobile
    }

    data class LoadResult(
        val rules: Map<Int, Rule>,
        val root: Boolean,
        val error: String? = null,
    )

    fun prefs(context: Context) = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 读一次当前规则。 */
    fun load(): LoadResult {
        val root = runCatching { BoxShell.checkRoot(20_000).isRoot }.getOrDefault(false)
        if (!root) return LoadResult(emptyMap(), false, "需要 root 才能读写联网规则")
        // 只确保链存在；绝不能在这里 -F，那会把正在生效的限制一口气清空，
        // 导致 apply() 写入后回读成「全部允许」。
        for (chain in listOf(WIFI_CHAIN, MOBILE_CHAIN)) {
            for (bin in BINARIES) {
                BoxShell.exec("$bin -w -N $chain 2>/dev/null", 15_000)
            }
        }
        val wifi = uidRules(WIFI_CHAIN) ?: return LoadResult(emptyMap(), true, "读取 Wi-Fi 规则失败")
        val mobile = uidRules(MOBILE_CHAIN) ?: return LoadResult(emptyMap(), true, "读取移动数据规则失败")
        val rules = (wifi + mobile).associateWith { uid ->
            Rule(uid = uid, pkg = "", wifi = uid !in wifi, mobile = uid !in mobile)
        }
        return LoadResult(rules, true)
    }

    /**
     * 读自定义链里的 uid 集合（IPv4 与 IPv6 取并集：任意一侧还有规则就算被拦）；
     * 两个命令都读不到链时返回 null。
     */
    private fun uidRules(chain: String): Set<Int>? {
        val pattern = Regex("""--uid-owner\s+(\d+)""")
        val uids = linkedSetOf<Int>()
        var readable = false
        for (bin in BINARIES) {
            val out = BoxShell.exec("$bin -w -S $chain 2>&1", 15_000).output
            if (out.contains("No chain/target/match", ignoreCase = true)) continue
            readable = true
            out.lineSequence()
                .filter { it.trimStart().startsWith("-A ") }
                .mapNotNull { pattern.find(it)?.groupValues?.get(1)?.toIntOrNull() }
                .forEach { uids.add(it) }
        }
        return if (readable) uids else null
    }

    /**
     * 写入某个 uid 的联网能力，并把链挂到当前网卡上。
     *
     * @return 失败原因；null 表示写成功并回读一致。
     */
    fun apply(context: Context, uid: Int, pkg: String, wifi: Boolean, mobile: Boolean): String? {
        val script = buildString {
            append("${BINARIES.joinToString("; ") { "$it -w -N $WIFI_CHAIN 2>/dev/null" }}; ")
            append("${BINARIES.joinToString("; ") { "$it -w -N $MOBILE_CHAIN 2>/dev/null" }}; ")
            // 先删掉这个 uid 的旧规则，再按新状态补，保证同一 uid 只留一份。
            for (chain in listOf(WIFI_CHAIN, MOBILE_CHAIN)) {
                for (bin in BINARIES) {
                    append("$bin -w -D $chain -m owner --uid-owner $uid -j REJECT 2>/dev/null; ")
                }
            }
            if (!wifi) {
                for (bin in BINARIES) append("$bin -w -A $WIFI_CHAIN -m owner --uid-owner $uid -j REJECT; ")
            }
            if (!mobile) {
                for (bin in BINARIES) append("$bin -w -A $MOBILE_CHAIN -m owner --uid-owner $uid -j REJECT; ")
            }
            append(hookScript())
            append("echo OK")
        }
        val out = BoxShell.exec(script, 30_000)
        if (!out.output.contains("OK")) {
            return out.error ?: out.output.lineSequence().firstOrNull { it.isNotBlank() }?.take(140) ?: "写入失败"
        }
        // 回读：链里这个 uid 的状态要与刚写的一致（有些 ROM 会拒绝 owner 模块）。
        val readBack = load()
        if (readBack.error != null) return readBack.error
        val state = readBack.rules[uid]
        val nowWifi = state?.wifi ?: true
        val nowMobile = state?.mobile ?: true
        if (nowWifi != wifi || nowMobile != mobile) {
            return "写入后回读不一致（Wi-Fi ${if (nowWifi) "允许" else "禁止"}，移动数据 ${if (nowMobile) "允许" else "禁止"}）"
        }
        val rules = readSaved(context).toMutableMap()
        val next = Rule(uid, pkg, wifi, mobile)
        if (next.blocked) rules[uid] = next else rules.remove(uid)
        save(context, rules.values)
        return null
    }

    /** 卸载规则但保留把链挂回网卡的补挂（换网 / 开机后调用）。 */
    fun refresh(): String? {
        val out = BoxShell.exec(hookScript() + "echo OK", 30_000)
        return if (out.output.contains("OK")) null else (out.error ?: "挂载规则失败")
    }

    /** 清空全部限制。 */
    fun clearAll(context: Context): String? {
        val script = buildString {
            for (chain in listOf(WIFI_CHAIN, MOBILE_CHAIN)) {
                for (bin in BINARIES) append("$bin -w -F $chain 2>/dev/null; ")
            }
            append("echo OK")
        }
        val out = BoxShell.exec(script, 30_000)
        save(context, emptyList())
        return if (out.output.contains("OK")) null else (out.error ?: "清空失败")
    }

    /** 保存配置：app 侧一份（页面重开可直接用），root 侧一份（开机重放读它）。 */
    fun save(context: Context, rules: Collection<Rule>) {
        val blocked = rules.filter { it.blocked }
        val json = JSONArray()
        blocked.forEach {
            json.put(
                JSONObject()
                    .put("uid", it.uid)
                    .put("pkg", it.pkg)
                    .put("wifi", it.wifi)
                    .put("mobile", it.mobile),
            )
        }
        prefs(context).edit().putString(KEY_RULES, json.toString()).apply()
        val body = blocked.joinToString("\n") { "${it.uid}|${it.pkg}|${it.wifi}|${it.mobile}" }
        val quoted = body.replace("'", "'\\''")
        BoxShell.exec("printf '%s' '$quoted' > $RULE_FILE", 15_000)
    }

    /** 读保存的配置：先读 root 侧规则文件，没有就退回 app 侧。 */
    fun readSaved(context: Context): Map<Int, Rule> {
        val fromFile = readRuleFile()
        if (fromFile.isNotEmpty()) return fromFile
        val raw = prefs(context).getString(KEY_RULES, null) ?: return emptyMap()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val uid = o.optInt("uid", -1)
                if (uid < 0) null else uid to Rule(
                    uid = uid,
                    pkg = o.optString("pkg"),
                    wifi = o.optBoolean("wifi", true),
                    mobile = o.optBoolean("mobile", true),
                )
            }.toMap()
        }.getOrDefault(emptyMap())
    }

    private fun readRuleFile(): Map<Int, Rule> {
        val out = BoxShell.exec("cat $RULE_FILE 2>/dev/null", 10_000).output
        if (out.isBlank()) return emptyMap()
        return out.lineSequence().mapNotNull { line ->
            val parts = line.trim().split('|')
            if (parts.size < 4) return@mapNotNull null
            val uid = parts[0].toIntOrNull() ?: return@mapNotNull null
            uid to Rule(
                uid = uid,
                pkg = parts[1],
                wifi = parts[2].toBooleanStrictOrNull() ?: true,
                mobile = parts[3].toBooleanStrictOrNull() ?: true,
            )
        }.toMap()
    }

    /** 把两个链挂到当前存在的接口上；[apply] 与开机重放共用。 */
    private fun hookScript(): String = buildString {
        append("for ifc in \$(")
        append("ip -o link show 2>/dev/null | awk -F': ' '{print \$2}' | cut -d'@' -f1); do ")
        append("case \"\$ifc\" in ")
        append("$WIFI_IFACE) chain=$WIFI_CHAIN ;; ")
        append("${MOBILE_IFACE_PREFIX}_*) chain=$MOBILE_CHAIN ;; ")
        append("*) continue ;; esac; ")
        append("for bin in ${BINARIES.joinToString(" ")}; do ")
        append("for parent in OUTPUT fw_OUTPUT; do ")
        append("\$bin -w -C \$parent -o \$ifc -j \$chain 2>/dev/null || ")
        append("\$bin -w -A \$parent -o \$ifc -j \$chain 2>/dev/null; ")
        append("done; done; done; ")
    }
}
