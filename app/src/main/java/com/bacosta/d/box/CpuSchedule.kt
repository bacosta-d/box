package com.bacosta.d.box

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import com.bacosta.d.box.core.BoxShell
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * CPU 调度的纯逻辑：读拓扑、套预设、写节点并回读、出厂快照、Uperf 机型库、
 * 开机脚本与守护回写。界面在 [CpuSchedulePage]，这里不依赖 Compose。
 *
 * 移植自 vivo 工具箱的 CPU 调度（Cpu / Gpu / Uperf），节点路径与预设口径保持一致；
 * 守护服务与开机重放复用同一套 [enforce] / [replay]。
 */
internal object CpuSchedule {

    const val BOOT_SCRIPT = "/data/adb/service.d/99-box-cpu.sh"
    const val LOG = "/data/local/tmp/box-cpu.log"
    const val K_PROFILE = "cpu_profile"
    const val K_FACTORY = "cpu_factory"
    const val K_LOCK = "cpu_lock"
    const val K_BOOT = "cpu_boot"
    const val K_GUARD = "cpu_guard"
    private const val PREFS = "box_cpu"

    /** 一个调度域（同一 cpufreq policy 的核心）。 */
    data class Cluster(
        val cpus: String,
        val gov: String,
        val availGov: String,
        val min: Long,
        val max: Long,
        val cur: Long,
        val freqList: LongArray,
        val driver: String,
        val path: String,
    ) {
        val count: Int get() = cpus.trim().split(Regex("\\s+")).size
        fun label(): String {
            val a = cpus.trim().split(Regex("\\s+"))
            return if (a.size <= 1) "核心 ${a.firstOrNull() ?: "0"}" else "核心 ${a.first()}–${a.last()}"
        }
        fun freqRange(): String =
            if (min < 1000 || max < 1000) "未暴露（内核未提供）"
            else "${mhz(min)} – ${mhz(max)} MHz"
    }

    data class Preset(val name: String, val desc: String, val gov: String, val minRatio: Float, val maxRatio: Float)

    val presets = listOf(
        Preset("省电", "频率压到 45%，续航优先", "powersave", 0f, 0.45f),
        Preset("均衡", "系统默认调度，日常最稳", "", 0f, 1f),
        Preset("性能", "schedutil 满频，响应优先", "performance", 0.4f, 1f),
        Preset("满血", "锁定最高频，跑分/游戏", "performance", 1f, 1f),
    )

    data class GpuInfo(
        val dir: String,
        val cur: Long,
        val min: Long,
        val max: Long,
        val gov: String,
        val availGov: String,
        val freqs: LongArray,
    ) {
        val valid: Boolean get() = dir.isNotEmpty()
        fun range(): String = if (min <= 0 || max <= 0) "未暴露" else "${mhz(min)} – ${mhz(max)} MHz"
    }

    data class UperfCluster(val nr: Int, val sweet: Float, val plain: Float, val free: Float, val typical: Float)

    data class UperfProfile(val key: String, val name: String, val clusters: List<UperfCluster>, var source: String = "")

    fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun mhz(khz: Long): String =
        if (khz <= 0) "--" else String.format(Locale.US, "%.0f", khz / 1000f)

    private fun num(s: String?): Long = s?.trim()?.toLongOrNull() ?: 0L

    /** 批量读每个 cpu 的 cpufreq 节点，一条 root 命令拿完，再按 cpus 聚成调度域。 */
    fun clusters(): List<Cluster> {
        val out = Root.exec(buildString {
            append("for d in /sys/devices/system/cpu/cpu[0-9]*/cpufreq; do ")
            append("[ -d \"\$d\" ] || continue; ")
            append("A=\$(cat \$d/affected_cpus 2>/dev/null); ")
            append("echo \"P|\$d|\$A|\$(cat \$d/scaling_governor 2>/dev/null)|\$(cat \$d/scaling_min_freq 2>/dev/null)|\$(cat \$d/scaling_max_freq 2>/dev/null)|\$(cat \$d/scaling_cur_freq 2>/dev/null)|\$(cat \$d/scaling_driver 2>/dev/null)\"; ")
            append("echo \"G|\$d|\$(cat \$d/scaling_available_governors 2>/dev/null)\"; ")
            append("echo \"F|\$d|\$(cat \$d/scaling_available_frequencies 2>/dev/null)\"; done")
        }, 30_000)
        val map = LinkedHashMap<String, Cluster>()
        var last: Cluster? = null
        for (line in out.lineSequence()) {
            val p = line.split("|")
            when {
                line.startsWith("P|") && p.size >= 8 -> {
                    val path = p[1].trim()
                    var affected = p[2].trim()
                    if (affected.isEmpty()) {
                        affected = path.split("/").getOrNull(5)?.replace("cpu", "") ?: "0"
                    }
                    val cpus = affected.replace(Regex("\\s+"), " ").trim()
                    val c = Cluster(
                        cpus = cpus,
                        gov = p[3].trim(),
                        availGov = "",
                        min = num(p[4]),
                        max = num(p[5]),
                        cur = num(p[6]),
                        freqList = LongArray(0),
                        driver = p[7].trim(),
                        path = path,
                    )
                    last = c
                    map.putIfAbsent(cpus, c)
                }
                line.startsWith("G|") && p.size >= 3 -> {
                    val l = last ?: continue
                    val updated = l.copy(availGov = p[2].trim())
                    last = updated
                    if (map[l.cpus] === l) map[l.cpus] = updated
                }
                line.startsWith("F|") && p.size >= 3 -> {
                    val l = last ?: continue
                    val updated = l.copy(freqList = parseFreqs(p[2]))
                    last = updated
                    if (map[l.cpus] === l) map[l.cpus] = updated
                }
            }
        }
        return map.values.sortedBy { firstCpu(it) }
    }

    private fun firstCpu(c: Cluster): Int =
        c.cpus.trim().split(Regex("\\s+")).firstOrNull()?.toIntOrNull() ?: 0

    private fun parseFreqs(s: String): LongArray =
        s.trim().split(Regex("\\s+")).mapNotNull { it.trim().toLongOrNull()?.takeIf { f -> f > 0 } }
            .sorted().toLongArray()

    fun pickGov(c: Cluster, prefer: String): String {
        if (prefer.isNotEmpty() && c.availGov.contains(prefer)) return prefer
        for (g in listOf("schedutil", "interactive", "ondemand")) {
            if (c.availGov.contains(g)) return g
        }
        return c.gov
    }

    private fun pickFreq(freqs: LongArray, target: Long, fallback: Long): Long {
        if (freqs.isEmpty()) return fallback
        var best = freqs.first()
        for (f in freqs) if (f <= target) best = f
        return best
    }

    /** 按预设比例换算出每簇的新 governor 与频率上下限（频点取可用表里不超过目标的最大值）。 */
    fun applyPreset(list: List<Cluster>, p: Preset): List<Cluster> = list.map { c ->
        val gov = pickGov(c, p.gov)
        val lo = c.freqList.firstOrNull() ?: c.min
        val hi = c.freqList.lastOrNull() ?: c.max
        var mn = pickFreq(c.freqList, ((hi - lo) * p.minRatio).toLong() + lo, lo)
        var mx = pickFreq(c.freqList, ((hi - lo) * p.maxRatio).toLong() + lo, hi)
        if (mn > mx) mn = mx
        c.copy(gov = gov, min = mn, max = mx)
    }

    /**
     * 写入一簇：写 max → min → governor（先改上限再改下限，避免中间态 min > max 被内核拒绝），
     * lock 时最后 chmod 444 让 vendor 服务写不进去。
     */
    fun applyCluster(c: Cluster, gov: String, min: Long, max: Long, lock: Boolean): Boolean {
        if (c.cpus.trim().isEmpty()) return false
        val cpus = c.cpus.trim().split(Regex("\\s+"))
        val sb = StringBuilder()
        var lo = min.takeIf { it > 0 } ?: c.min
        val hi = max.takeIf { it > 0 } ?: c.max
        if (lo > 0 && hi > 0 && lo > hi) lo = hi
        for (cpu in cpus) {
            val b = "/sys/devices/system/cpu/cpu$cpu/cpufreq/"
            sb.append("chmod 644 ${b}scaling_max_freq ${b}scaling_min_freq ${b}scaling_governor 2>/dev/null; ")
            if (hi > 0) sb.append("echo $hi > ${b}scaling_max_freq 2>/dev/null; ")
            if (lo > 0) sb.append("echo $lo > ${b}scaling_min_freq 2>/dev/null; ")
            if (gov.isNotEmpty()) sb.append("echo ${BoxShell.quote(gov)} > ${b}scaling_governor 2>/dev/null; ")
            if (lock) sb.append("chmod 444 ${b}scaling_max_freq ${b}scaling_min_freq ${b}scaling_governor 2>/dev/null; ")
        }
        return BoxShell.exec(sb.toString(), 30_000).ok
    }

    fun unlock(c: Cluster) {
        if (c.cpus.trim().isEmpty()) return
        val sb = StringBuilder()
        for (cpu in c.cpus.trim().split(Regex("\\s+"))) {
            val b = "/sys/devices/system/cpu/cpu$cpu/cpufreq/"
            sb.append("chmod 644 ${b}scaling_max_freq ${b}scaling_min_freq ${b}scaling_governor 2>/dev/null; ")
        }
        Root.exec(sb.toString(), 15_000)
    }

    // ---------------------------------------------------------------- 配置持久化

    private fun encode(list: List<Cluster>): String =
        list.joinToString("\n") { c ->
            "${c.cpus.trim().replace(" ", ",")}|${c.gov}|${c.min}|${c.max}"
        }

    private fun decode(text: String): List<Cluster> =
        text.split("\n").mapNotNull { line ->
            val p = line.split("|")
            if (p.size < 4) return@mapNotNull null
            val cpus = p[0].trim().replace(",", " ")
            Cluster(cpus, p[1].trim(), "", num(p[2]), num(p[3]), 0, LongArray(0), "", "")
        }

    fun saveProfile(context: Context, list: List<Cluster>) {
        prefs(context).edit().putString(K_PROFILE, encode(list)).apply()
    }

    fun profileText(context: Context): String = prefs(context).getString(K_PROFILE, "").orEmpty()

    fun hasProfile(context: Context): Boolean = profileText(context).trim().isNotEmpty()

    /** 出厂快照只在第一次采集时写入：之后用户再怎么改，都还能回到最初的系统值。 */
    fun snapshotFactoryIfMissing(context: Context, list: List<Cluster>) {
        if (list.isEmpty() || prefs(context).getString(K_FACTORY, "").orEmpty().trim().isNotEmpty()) return
        prefs(context).edit().putString(K_FACTORY, encode(list)).apply()
    }

    fun hasFactory(context: Context): Boolean = prefs(context).getString(K_FACTORY, "").orEmpty().trim().isNotEmpty()

    fun factoryText(context: Context): String = prefs(context).getString(K_FACTORY, "").orEmpty()

    fun replay(context: Context, profile: String, lock: Boolean): Int {
        if (profile.trim().isEmpty()) return 0
        var ok = 0
        for (cl in decode(profile)) {
            if (applyCluster(cl, cl.gov, cl.min, cl.max, lock)) ok++
        }
        return ok
    }

    fun enforce(context: Context): Int =
        replay(context, profileText(context), prefs(context).getBoolean(K_LOCK, false))

    /** 当前 governor 与已保存配置对比：返回「是否一致 / 是否被改回 / 尚未配置」。 */
    fun driftOf(context: Context, c: Cluster): String? {
        for (line in profileText(context).split("\n")) {
            val p = line.split("|")
            if (p.size < 4) continue
            if (p[0].replace(",", " ").trim() != c.cpus.trim()) continue
            val want = p[1].trim()
            return when {
                want.isEmpty() -> "沿用系统默认"
                want == c.gov -> "与配置一致"
                else -> "已被系统改回（配置为 $want）"
            }
        }
        return "尚未保存配置"
    }

    // ---------------------------------------------------------------- GPU

    private val GPU_DIRS = listOf(
        "/sys/class/kgsl/kgsl-3d0/devfreq",
        "/sys/class/devfreq/gpufreq",
        "/sys/class/devfreq/5000000.mali",
        "/sys/class/devfreq/13000000.mali",
        "/sys/class/devfreq/mali",
        "/sys/kernel/gpu",
    )

    fun readGpu(): GpuInfo {
        for (dir in GPU_DIRS) {
            val cur = readText("$dir/cur_freq")
            val max = readText("$dir/max_freq")
            if (cur.isNotEmpty() || max.isNotEmpty()) {
                return GpuInfo(
                    dir = dir,
                    cur = num(cur),
                    min = num(readText("$dir/min_freq")),
                    max = num(max),
                    gov = readText("$dir/governor"),
                    availGov = readText("$dir/available_governors"),
                    freqs = parseFreqs(readText("$dir/available_frequencies")),
                )
            }
        }
        return GpuInfo("", 0, 0, 0, "", "", LongArray(0))
    }

    fun setGpuMax(khz: Long): String? {
        val info = readGpu()
        if (!info.valid) return "没有找到 GPU 频率节点。"
        val path = "${info.dir}/max_freq"
        Root.exec("echo $khz > ${BoxShell.quote(path)} 2>/dev/null", 10_000)
        val back = readText(path)
        return if (num(back) == khz) null else "写入后回读是 ${back.ifEmpty { "空" }}，节点拒绝了这次写入。"
    }

    fun setGpuGovernor(gov: String): String? {
        val info = readGpu()
        if (!info.valid) return "没有找到 GPU 节点。"
        val path = "${info.dir}/governor"
        Root.exec("echo ${BoxShell.quote(gov)} > ${BoxShell.quote(path)} 2>/dev/null", 10_000)
        val back = readText(path)
        return if (back.trim() == gov) null else "写入后回读是 ${back.ifEmpty { "空" }}，调速器未能切换。"
    }

    private fun readText(path: String): String {
        val direct = runCatching { java.io.File(path).readText().trim() }.getOrNull()
        if (!direct.isNullOrEmpty()) return direct
        return Root.exec("cat ${BoxShell.quote(path)} 2>/dev/null", 8_000).trim()
    }

    // ---------------------------------------------------------------- Uperf 机型库

    private var uperfLoaded = false
    private var uperfHit: UperfProfile? = null
    private var uperfDiag = ""
    private val uperfAll = HashMap<String, UperfProfile>()
    private val uperfSimple: Map<String, String> by lazy {
        UPERF_SIMPLE_RAW.split(",").mapNotNull { kv ->
            val i = kv.indexOf('=')
            if (i > 0) kv.substring(0, i).lowercase(Locale.ROOT) to kv.substring(i + 1) else null
        }.toMap()
    }

    private fun loadUperf(context: Context) {
        if (uperfLoaded) return
        uperfLoaded = true
        runCatching {
            val text = context.applicationContext.assets.open("uperf_socs.json")
                .bufferedReader().use { it.readText() }
            val root = JSONObject(text)
            val it = root.keys()
            while (it.hasNext()) {
                val k = it.next()
                val o = root.optJSONObject(k) ?: continue
                val cl = o.optJSONArray("cl") ?: continue
                val arr = ArrayList<UperfCluster>(cl.length())
                for (i in 0 until cl.length()) {
                    val a = cl.optJSONArray(i) ?: continue
                    if (a.length() < 6) continue
                    arr.add(
                        UperfCluster(
                            nr = a.optInt(0),
                            sweet = a.optDouble(3).toFloat(),
                            plain = a.optDouble(4).toFloat(),
                            free = a.optDouble(5).toFloat(),
                            typical = a.optDouble(2).toFloat(),
                        ),
                    )
                }
                if (arr.isNotEmpty()) uperfAll[k] = UperfProfile(k, o.optString("n", k), arr)
            }
        }.onFailure { uperfDiag = "机型库读取失败 ${it.javaClass.simpleName}" }
    }

    fun uperfSize(): Int = uperfAll.size

    fun uperfWhy(context: Context): String {
        detectUperf(context)
        return uperfDiag.ifEmpty { "没有匹配到芯片平台" }
    }

    fun detectUperf(context: Context): UperfProfile? {
        if (uperfHit != null) return uperfHit
        loadUperf(context)
        fun clean(s: String?): String = s?.trim()?.takeIf { it.isNotEmpty() && it != "-" } ?: ""
        val platform = clean(getProp("ro.board.platform"))
        val board = clean(getProp("ro.product.board"))
        val cands = listOf(
            platform.lowercase(Locale.ROOT), platform, board, board.lowercase(Locale.ROOT),
            clean(getProp("ro.boot.hardware")).lowercase(Locale.ROOT),
            clean(getProp("ro.hardware")).lowercase(Locale.ROOT),
        )
        for (cand in cands.distinct()) {
            if (cand.isEmpty()) continue
            val key = mapTarget(cand) ?: continue
            val p = uperfAll[key]
            if (p != null) {
                val copy = p.copy(source = "ro.board.platform=${platform.ifEmpty { "-" }}")
                uperfHit = copy
                return copy
            }
            uperfDiag = "平台 $cand 对应 $key，但机型库里没有这份配置"
        }
        if (uperfDiag.isEmpty()) {
            val soc = clean(getProp("ro.soc.model"))
            uperfDiag = "ro.board.platform=${platform.ifEmpty { "-" }}" + if (soc.isEmpty()) "" else " · ro.soc.model=$soc"
        }
        return null
    }

    private fun getProp(key: String): String =
        Root.exec("getprop $key 2>/dev/null", 8_000).trim()

    private fun mapTarget(t: String): String? {
        if (t.isEmpty()) return null
        val k = t.lowercase(Locale.ROOT)
        uperfSimple[k]?.let { return it }
        fun maxFreq(cpu: Int): Long = num(readText("/sys/devices/system/cpu/cpu$cpu/cpufreq/cpuinfo_max_freq"))
        fun socModel(): String = getProp("ro.soc.model").lowercase(Locale.ROOT).trim()
        fun machine(): String = readText("/sys/devices/soc0/machine").lowercase(Locale.ROOT).trim()
        fun socId(): String =
            readText("/sys/devices/soc0/soc_id").ifEmpty { readText("/sys/devices/system/soc/soc0/id") }.trim()
        return when (k) {
            "pineapple" -> when (socModel()) {
                "sm8650" -> "sdm8g3"
                "sm8650q" -> "sdm8g3q"
                else -> "sdm7+g3"
            }
            "kalama" -> if (maxFreq(7) > 3_300_000) "sdm8cxg2" else "sdm8g2"
            "taro" -> when (machine()) {
                "cape", "capep", "ukee", "ukeep" -> "sdm8g1+"
                "waipio", "waipiop" -> "sdm8g1"
                else -> "sdm7g1"
            }
            "lahaina", "shima", "yupik" -> when {
                maxFreq(7) > 2_600_000 -> "sdm888"
                maxFreq(4) > 2_300_000 -> "sdm778"
                else -> "sdm780"
            }
            "sm6150" -> when (socId()) {
                "365", "366" -> "sdm730"
                "355", "369" -> "sdm675"
                else -> null
            }
            "lito" -> if (maxFreq(7) > 2_300_000) "sdm765" else "sdm750"
            "sun" -> if (socModel() == "sm8735") "sdm8sg4" else "sdm8e"
            "canoe" -> if (socModel() == "sm8845") "sdm8g5" else "sdm8eg5"
            "art", "pebble", "hawi", "maili" -> if (socModel() == "sm8975") "sdm8ee6" else "sdm8e6"
            "rk30sdk" -> if (java.io.File("/sys/devices/system/cpu/cpu7").exists()) "rk3588" else "rk356"
            else -> null
        }
    }

    fun uperfTitle(p: UperfProfile?): String =
        if (p == null) "未收录"
        else if (p.name.isEmpty() || p.name.equals(p.key, true)) p.key else "${p.name}（${p.key}）"

    fun uperfAligned(p: UperfProfile?, list: List<Cluster>): Boolean {
        if (p == null || list.isEmpty() || p.clusters.size != list.size) return false
        return p.clusters.indices.all { p.clusters[it].nr == list[it].count }
    }

    /** 返回 [甜点, 普通, 空闲, 典型]（GHz）；对不上返回 null，宁可不套也不写错频点。 */
    fun uperfRec(p: UperfProfile?, list: List<Cluster>, idx: Int): FloatArray? {
        if (!uperfAligned(p, list) || idx !in list.indices) return null
        val c = p!!.clusters[idx]
        return floatArrayOf(c.sweet, c.plain, c.free, c.typical)
    }

    fun ghzKhz(ghz: Float): Long = Math.round(ghz * 1_000_000.0)

    fun khzGhz(g: Float): String =
        if (g <= 0f) "--"
        else if (Math.abs(g - Math.round(g)) < 0.005f) "${Math.round(g)}GHz"
        else String.format(Locale.US, "%.1fGHz", g)

    /** Uperf 模块或守护进程是否在跑：会和本页写入的调度互相覆盖，要提前警告。 */
    fun uperfConflict(): String {
        val out = Root.exec(
            "( [ -d /data/adb/modules/uperf ] || [ -d /data/adb/modules_update/uperf ] ) && echo __UPERF_MOD__; " +
                "[ -f /data/powercfg.sh ] && echo __UPERF_POWERCFG__; " +
                "{ ps -A 2>/dev/null || ps -ef 2>/dev/null || ps 2>/dev/null; }; true",
            20_000,
        )
        val installed = out.contains("__UPERF_MOD__") || out.contains("__UPERF_POWERCFG__")
        val running = !installed && out.lineSequence().any { line ->
            val tokens = line.trim().split(Regex("\\s+"))
            tokens.any { it == "uperf" || it.endsWith("/bin/uperf") || it.endsWith("/uperf") }
        }
        if (!installed && !running) return ""
        val what = when {
            installed && running -> "检测到 Uperf 模块，守护进程正在运行"
            installed -> "检测到 Uperf 模块"
            else -> "检测到 Uperf 守护进程正在运行"
        }
        return "$what：它会持续接管调度器与频率，和本应用写入的调度互相覆盖，建议只保留一套。"
    }

    // ---------------------------------------------------------------- 持久化（开机脚本 / 守护）

    fun magiskAvailable(): Boolean =
        Root.exec(
            "if [ -d /data/adb/magisk ] || [ -d /data/adb/ksu ] || [ -d /data/adb/ap ]; then echo FOUND; " +
                "elif (magisk -v 2>/dev/null || ksud -V 2>/dev/null || apd -V 2>/dev/null) | grep -qiE 'magisk|kernelsu|apatch'; then echo FOUND; fi",
            15_000,
        ).contains("FOUND")

    fun bootScriptInstalled(): Boolean =
        Root.exec("[ -f $BOOT_SCRIPT ] && echo 1", 8_000).contains("1")

    /** 生成开机脚本：多次重放（8/20/45/90/180 秒），因为开机早期 vendor 服务还会再改一次。 */
    fun scriptText(context: Context): String {
        val profile = profileText(context)
        val lock = prefs(context).getBoolean(K_LOCK, false)
        val body = profile.split("\n").mapNotNull { line ->
            val p = line.split("|")
            if (p.size < 4) return@mapNotNull null
            "  ap ${p[0].trim().replace(",", " ")} ${BoxShell.quote(p[1].trim())} ${p[2].trim()} ${p[3].trim()}"
        }.joinToString("\n")
        return buildString {
            append("#!/system/bin/sh\n")
            append("# 由 box 生成 —— CPU 调度开机固定；删除本文件即取消开机自动应用\n")
            append("LOG=$LOG\n\n")
            append("ap() {\n")
            append("  CPUS=\"\$1\"; GOV=\"\$2\"; MIN=\"\$3\"; MAX=\"\$4\"\n")
            append("  for c in \$CPUS; do\n")
            append("    d=/sys/devices/system/cpu/cpu\$c/cpufreq\n")
            append("    [ -d \"\$d\" ] || continue\n")
            append("    chmod 644 \$d/scaling_max_freq \$d/scaling_min_freq \$d/scaling_governor 2>/dev/null\n")
            append("    [ \"\$MAX\" != \"0\" ] && echo \$MAX > \$d/scaling_max_freq 2>/dev/null\n")
            append("    [ \"\$MIN\" != \"0\" ] && echo \$MIN > \$d/scaling_min_freq 2>/dev/null\n")
            append("    [ -n \"\$GOV\" ] && echo \$GOV > \$d/scaling_governor 2>/dev/null\n")
            if (lock) append("    chmod 444 \$d/scaling_max_freq \$d/scaling_min_freq \$d/scaling_governor 2>/dev/null\n")
            append("  done\n")
            append("}\n\n")
            append("apply() {\n")
            append(body.ifEmpty { "  :" })
            append("\n}\n\n")
            append("for t in 8 20 45 90 180; do\n")
            append("  sleep \$t\n")
            append("  apply\n")
            append("  echo \"[\$(date)] apply @\${t}s\" >> \$LOG\n")
            append("done\n")
        }
    }

    fun installBootScript(context: Context): String? {
        if (!hasProfile(context)) return "还没有保存过 CPU 配置"
        if (!magiskAvailable()) return "未检测到 /data/adb（需要 Magisk / KernelSU / APatch）"
        Root.exec("mkdir -p /data/adb/service.d", 10_000)
        RootWrite.text(BOOT_SCRIPT, scriptText(context))?.let { return it }
        Root.exec("chmod 755 $BOOT_SCRIPT 2>/dev/null", 10_000)
        prefs(context).edit().putBoolean(K_BOOT, true).apply()
        return null
    }

    fun removeBootScript(): Boolean =
        Root.exec("rm -f $BOOT_SCRIPT", 10_000).let { !bootScriptInstalled() }

    fun bootLog(): String = Root.exec("tail -n 20 $LOG 2>/dev/null", 10_000)

    // ---------------------------------------------------------------- 诊断

    fun androidSdk(): Int = Build.VERSION.SDK_INT
}
