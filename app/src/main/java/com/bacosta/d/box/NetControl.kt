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
 *
 * 性能约定：一次改动只做 **两次** root 调用（写链 + 回读，存盘算在写链里）。
 * 之前一次 apply 要拉起十来次 su（写链 1 次、回读 6 次、读文件 1 次、写文件 1 次），
 * 点一个按钮要等一秒多，界面像没反应。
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

    /** iptables 锁最多等 5 秒：锁被别人占着就快速失败，别把界面吊死。 */
    private const val WAIT = 5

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

    /**
     * 读一次当前规则：一次 root 调用把「规则文件 + 两个链」一起拿回来。
     *
     * 链里的 uid 是权威（真正被拦的是谁），规则文件只用来补包名。
     */
    fun load(context: Context): LoadResult {
        val root = runCatching { BoxShell.checkRoot(20_000).isRoot }.getOrDefault(false)
        if (!root) return LoadResult(emptyMap(), false, "需要 root 才能读写联网规则")
        val out = BoxShell.exec(readScript(), 20_000)
        if (out.timedOut) return LoadResult(emptyMap(), true, out.error)
        val wifi = uidsOf(out.output, "WIFI4", "WIFI6")
        val mobile = uidsOf(out.output, "MOBILE4", "MOBILE6")
        if (wifi == null || mobile == null) return LoadResult(emptyMap(), true, "读取防火墙规则失败")
        val saved = savedFrom(out.output).ifEmpty { prefsRules(context) }
        return LoadResult(merge(wifi, mobile, saved), true)
    }

    /**
     * 写入某个 uid 的联网能力，并把链挂到当前网卡上。
     *
     * @return 失败原因；null 表示写成功并回读一致。
     */
    fun apply(context: Context, uid: Int, pkg: String, wifi: Boolean, mobile: Boolean): String? {
        val script = buildString {
            // 先把旧的规则文件读回来：回读后要把所有被拦的 uid 一起存回去，
            // 少存一条别的应用的限制就白做了。
            append("echo '@@FILE'; cat $RULE_FILE 2>/dev/null; ")
            append(chainSetup())
            // 先删掉这个 uid 的旧规则，再按新状态补，保证同一 uid 只留一份。
            for (chain in listOf(WIFI_CHAIN, MOBILE_CHAIN)) {
                for (bin in BINARIES) {
                    append("$bin -w $WAIT -D $chain -m owner --uid-owner $uid -j REJECT 2>/dev/null; ")
                }
            }
            if (!wifi) {
                for (bin in BINARIES) append("$bin -w $WAIT -A $WIFI_CHAIN -m owner --uid-owner $uid -j REJECT; ")
            }
            if (!mobile) {
                for (bin in BINARIES) append("$bin -w $WAIT -A $MOBILE_CHAIN -m owner --uid-owner $uid -j REJECT; ")
            }
            append(hookScript())
            append(readChains())
            append("echo '@@OK'")
        }
        val out = BoxShell.exec(script, 30_000)
        if (out.timedOut) return out.error
        if (!out.output.contains("@@OK")) {
            // 脚本没跑到最后：把真正像报错的那行捞出来（iptables 的错误行带版本号前缀）。
            val reason = out.output.lineSequence()
                .firstOrNull { line ->
                    val t = line.trim()
                    t.isNotEmpty() &&
                        !t.startsWith("@@") &&
                        (t.contains("iptables v") || t.contains("error") || t.contains("Error"))
                }
                ?.take(140)
            return out.error ?: reason ?: "写入失败"
        }
        // 回读：链里这个 uid 的状态要与刚写的一致（有些 ROM 会拒绝 owner 模块）。
        val wifiUids = uidsOf(out.output, "WIFI4", "WIFI6")
        val mobileUids = uidsOf(out.output, "MOBILE4", "MOBILE6")
        if (wifiUids == null || mobileUids == null) return "写入后回读失败"
        val nowWifi = uid !in wifiUids
        val nowMobile = uid !in mobileUids
        if (nowWifi != wifi || nowMobile != mobile) {
            return "写入后回读不一致（Wi-Fi ${if (nowWifi) "允许" else "禁止"}，移动数据 ${if (nowMobile) "允许" else "禁止"}）"
        }
        // 保存：链里所有被拦的 uid 都写回配置（包名从旧文件/缓存里补）。
        val saved = savedFrom(out.output).ifEmpty { prefsRules(context) }
        val merged = merge(wifiUids, mobileUids, saved).toMutableMap()
        merged[uid] = Rule(uid, pkg, wifi, mobile)
        save(context, merged.values.filter { it.blocked })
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
                for (bin in BINARIES) append("$bin -w $WAIT -F $chain 2>/dev/null; ")
            }
            append("printf '' > $RULE_FILE; ")
            append("echo OK")
        }
        val out = BoxShell.exec(script, 30_000)
        save(context, emptyList())
        return if (out.output.contains("OK")) null else (out.error ?: "清空失败")
    }

    /**
     * 保存配置：app 侧一份（页面重开可直接用），root 侧一份（开机重放读它）。
     */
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
        return prefsRules(context)
    }

    /** app 侧缓存的那份配置。 */
    private fun prefsRules(context: Context): Map<Int, Rule> {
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

    /** 链里被拦的 uid 集合 → 规则表；包名从 [saved] 里补。 */
    private fun merge(wifi: Set<Int>, mobile: Set<Int>, saved: Map<Int, Rule>): Map<Int, Rule> {
        val out = LinkedHashMap<Int, Rule>()
        (wifi + mobile).forEach { uid ->
            val known = saved[uid]
            out[uid] = Rule(
                uid = uid,
                pkg = known?.pkg ?: "",
                wifi = uid !in wifi,
                mobile = uid !in mobile,
            )
        }
        return out
    }

    /** 确保两个自定义链存在（只 `-N`，绝不能 `-F`，那会把生效中的限制清空）。 */
    private fun chainSetup(): String = buildString {
        for (bin in BINARIES) {
            append("$bin -w $WAIT -N $WIFI_CHAIN 2>/dev/null; ")
            append("$bin -w $WAIT -N $MOBILE_CHAIN 2>/dev/null; ")
        }
    }

    /** 回读两个链：IPv4 与 IPv6 分开打印，好判断是哪一侧读不到。 */
    private fun readChains(): String = buildString {
        append("echo '@@WIFI4'; iptables -w $WAIT -S $WIFI_CHAIN 2>&1; ")
        append("echo '@@WIFI6'; ip6tables -w $WAIT -S $WIFI_CHAIN 2>&1; ")
        append("echo '@@MOBILE4'; iptables -w $WAIT -S $MOBILE_CHAIN 2>&1; ")
        append("echo '@@MOBILE6'; ip6tables -w $WAIT -S $MOBILE_CHAIN 2>&1; ")
    }

    /** 读规则：一次 root 调用把文件与两个链都读回来。 */
    private fun readScript(): String = buildString {
        append("echo '@@FILE'; cat $RULE_FILE 2>/dev/null; ")
        append(chainSetup())
        append(readChains())
        append("echo '@@OK'")
    }

    /**
     * 从输出里取某一段（`@@TAG` 到下一个 `@@` 之间的内容）。
     *
     * 脚本里用 `echo '@@TAG'` 分段；切分后每段自己带着标签名，取「以标签名开头」的那一段。
     */
    private fun sectionOf(output: String, tag: String): String? {
        val marker = "@@$tag"
        var index = output.indexOf(marker)
        if (index < 0) return null
        index += marker.length
        val end = output.indexOf("@@", index)
        val body = if (end < 0) output.substring(index) else output.substring(index, end)
        return body.trim('\n')
    }

    /**
     * 取某几段里 `--uid-owner` 的 uid 并集。
     *
     * 有一段读不到（没有 IPv6 之类）就跳过那一段；一段都读不到才返回 null。
     */
    private fun uidsOf(output: String, vararg tags: String): Set<Int>? {
        val pattern = Regex("""--uid-owner\s+(\d+)""")
        val uids = linkedSetOf<Int>()
        var readable = false
        for (tag in tags) {
            val section = sectionOf(output, tag) ?: continue
            // iptables 出错时第一行是 "iptables v1.8.11 (legacy): ..."，这一侧读不到。
            if (section.contains("iptables v", ignoreCase = true)) continue
            readable = true
            pattern.findAll(section).forEach { m ->
                m.groupValues[1].toIntOrNull()?.let { if (it > 0) uids.add(it) }
            }
        }
        return if (readable) uids else null
    }

    /** 从输出里解析旧规则文件（`@@FILE` 段）。 */
    private fun savedFrom(output: String): Map<Int, Rule> {
        val section = sectionOf(output, "FILE") ?: return emptyMap()
        return section.lineSequence().mapNotNull { line ->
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
        append("\$bin -w $WAIT -C \$parent -o \$ifc -j \$chain 2>/dev/null || ")
        append("\$bin -w $WAIT -A \$parent -o \$ifc -j \$chain 2>/dev/null; ")
        append("done; done; done; ")
    }
}
