package com.bacosta.d.box

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.telephony.TelephonyManager
import android.util.DisplayMetrics
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DeviceSnapshot(
    val model: String,
    val marketName: String,
    val brand: String,
    val device: String,
    val hardware: String,
    val androidVersion: String,
    val osVersion: String,
    val slot: String,
    val sdkInt: Int,
    val securityPatch: String,
    val buildId: String,
    val buildType: String,
    val kernel: String,
    val soc: String,
    val abi: String,
    val cores: Int,
    val totalMem: Long,
    val availMem: Long,
    val totalStorage: Long,
    val freeStorage: Long,
    val batteryPercent: Int,
    val batteryTemp: Float,
    val batteryHealth: String,
    val charging: Boolean,
    /** 充电功率（瓦）；未充电或读不到时为 null。 */
    val chargeWatts: Double?,
    val screenWidth: Int,
    val screenHeight: Int,
    val densityDpi: Int,
    val uptimeMs: Long,
    val localIp: String,
    val networkType: String,
    /** 移动运营商名称；读不到为「—」。 */
    val carrier: String,
    /** 当前网络的 DNS 服务器地址，多个逗号分隔；读不到为「—」。 */
    val dnsServers: String,
    val rooted: Boolean,
)

object DeviceInfo {

    // getprop 每行都是 `[key]: [value]`，一次要解析几百行；
    // 正则写成语义常量只编译一次，别在循环里现编。
    private val PROP_LINE = Regex("^\\[(.+?)]: \\[(.*)]$")

    /** 厂商系统版本号，例如 `OS2.0.1.0`。 */
    private val OS_VERSION = Regex("OS(\\d+(?:\\.\\d+){1,3})")

    fun load(context: Context): DeviceSnapshot {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }

        val dataDir = Environment.getDataDirectory()
        val stat = StatFs(dataDir.absolutePath)
        val totalStorage = stat.blockCountLong * stat.blockSizeLong
        val freeStorage = stat.availableBlocksLong * stat.blockSizeLong

        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val batteryIntent = context.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
        )
        val percent = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            .takeIf { it in 1..100 }
            ?: batteryLevel(batteryIntent)
        val temp = (batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val health = batteryIntent?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1) ?: -1
        val plugged = (batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val isCharging = plugged || status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val charge = ChargePower.read(context)

        val dm: DisplayMetrics = context.resources.displayMetrics
        val (w, h) = screenSize(context, dm)

        val props = readProps()
        return DeviceSnapshot(
            model = Build.MODEL,
            marketName = props["ro.product.marketname"]
                ?: props["ro.product.odm.marketname"]
                ?: props["ro.vendor.product.marketname"]
                ?: Build.MODEL,
            brand = Build.BRAND,
            device = Build.DEVICE,
            hardware = Build.HARDWARE,
            androidVersion = Build.VERSION.RELEASE,
            osVersion = osLabel(props),
            slot = slotLabel(props),
            sdkInt = Build.VERSION.SDK_INT,
            securityPatch = Build.VERSION.SECURITY_PATCH ?: "—",
            buildId = Build.DISPLAY ?: Build.ID,
            buildType = Build.TYPE,
            kernel = kernelVersion(),
            soc = if (Build.VERSION.SDK_INT >= 31) {
                Build.SOC_MODEL ?: Build.HARDWARE
            } else {
                Build.HARDWARE
            },
            abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "—",
            cores = Runtime.getRuntime().availableProcessors(),
            totalMem = mi.totalMem,
            availMem = mi.availMem,
            totalStorage = totalStorage,
            freeStorage = freeStorage,
            batteryPercent = percent,
            batteryTemp = temp,
            batteryHealth = healthLabel(health),
            charging = isCharging,
            chargeWatts = charge.displayWatts,
            screenWidth = w,
            screenHeight = h,
            densityDpi = dm.densityDpi,
            uptimeMs = SystemClock.elapsedRealtime(),
            localIp = localIp(),
            networkType = networkType(context),
            carrier = carrierName(context, props),
            dnsServers = dnsServers(context),
            rooted = Root.check(),
        )
    }

    /** 部分设备刷新时不想每次都等 root 授权检测，单独取。 */
    fun rootOnly(): Boolean = Root.check()

    /** 单独取内存，供页面实时刷新（普通权限即可）。 */
    fun memoryOnly(context: Context): MemSnapshot {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        return MemSnapshot(mi.totalMem, mi.availMem)
    }

    /** 功率保留一位小数，太小或读数抖动时按 0 处理。 */
    private fun roundWatts(w: Double): Double? =
        if (w.isFinite() && w > 0.05) String.format(Locale.US, "%.1f", w).toDouble() else null

    private fun batteryLevel(i: Intent?): Int {
        val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        return if (level >= 0 && scale > 0) level * 100 / scale else -1
    }

    private fun healthLabel(h: Int): String = when (h) {
        BatteryManager.BATTERY_HEALTH_GOOD -> "良好"
        BatteryManager.BATTERY_HEALTH_OVERHEAT -> "过热"
        BatteryManager.BATTERY_HEALTH_DEAD -> "失效"
        BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "过压"
        BatteryManager.BATTERY_HEALTH_COLD -> "过冷"
        BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "未知故障"
        else -> "未知"
    }

    private fun screenSize(context: Context, dm: DisplayMetrics): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= 30) {
            runCatching {
                val wm = context.getSystemService(Context.WINDOW_SERVICE)
                    as android.view.WindowManager
                val b = wm.currentWindowMetrics.bounds
                if (b.width() > 0 && b.height() > 0) return b.width() to b.height()
            }
        }
        return dm.widthPixels to dm.heightPixels
    }

    fun kernelVersion(): String {
        val fromProc = runCatching {
            File("/proc/version").readText().trim()
        }.getOrNull()
        return fromProc?.takeIf { it.isNotBlank() }
            ?: (System.getProperty("os.version") ?: "—")
    }

    /**
     * 读属性用独立的 getprop 进程，不依赖 root：
     * 市场名、HyperOS 版本这些在普通应用权限下也能读到。
     */
    private fun readProps(): Map<String, String> = try {
        val p = ProcessBuilder("/system/bin/getprop").redirectErrorStream(true).start()
        val text = p.inputStream.bufferedReader().use { it.readText() }
        p.waitFor()
        text.lineSequence().mapNotNull { line ->
            val m = PROP_LINE.find(line) ?: return@mapNotNull null
            m.groupValues[1] to m.groupValues[2]
        }.toMap()
    } catch (t: Throwable) {
        emptyMap()
    }

    /** 当前活跃槽位（保留 ro.boot.slot_suffix 的下划线，如 _a；单槽设备返回「单槽」）。 */
    private fun slotLabel(props: Map<String, String>): String {
        val suffix = props["ro.boot.slot_suffix"]?.trim().orEmpty()
        if (suffix.isNotBlank()) return suffix
        val slot = props["ro.boot.slot"]?.trim().orEmpty()
        if (slot.isNotBlank()) return if (slot.startsWith("_")) slot else "_$slot"
        return "单槽"
    }

    /** 厂商自己的系统版本，例如 HyperOS 4.0.6.0；识别不出时退回 Android 版本。 */
    private fun osLabel(props: Map<String, String>): String {
        val incremental = props["ro.mi.os.version.incremental"]
            ?: props["ro.build.version.incremental"]
            ?: ""
        OS_VERSION.find(incremental)?.let {
            return "HyperOS ${it.groupValues[1]}"
        }
        val osName = props["ro.mi.os.version.name"].orEmpty()
        if (osName.startsWith("OS") && osName.length > 2) return "HyperOS ${osName.removePrefix("OS")}"
        val miui = props["ro.miui.ui.version.name"].orEmpty()
        if (miui.isNotBlank()) return "MIUI $miui"
        return "Android ${Build.VERSION.RELEASE}"
    }

    fun localIp(): String = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
            .flatMap { runCatching { it.inetAddresses.toList() }.getOrDefault(emptyList()) }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { !it.isLoopbackAddress }
            ?.hostAddress ?: "—"
    } catch (t: Throwable) {
        "—"
    }

    fun networkType(context: Context): String {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val net = cm.activeNetwork ?: return "未连接"
            val caps = cm.getNetworkCapabilities(net) ?: return "未连接"
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "移动网络"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "以太网"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
                else -> "其他"
            }
        } catch (t: Throwable) {
            "未知"
        }
    }

    /** 移动运营商：优先取 TelephonyManager 的注册网络名，读不到再退回 SIM 运算符属性。 */
    private fun carrierName(context: Context, props: Map<String, String>): String {
        val fromTelephony = runCatching {
            (context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager)
                ?.networkOperatorName?.trim().orEmpty()
        }.getOrDefault("")
        if (fromTelephony.isNotBlank()) return fromTelephony
        val fromProp = props["gsm.sim.operator.alpha"]?.trim().orEmpty()
        return fromProp.ifBlank { "—" }
    }

    /** 当前活跃网络的 DNS 服务器地址，多个逗号分隔；读不到返回「—」。 */
    private fun dnsServers(context: Context): String = try {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return "—"
        val list = cm.getLinkProperties(network)?.dnsServers
            ?.mapNotNull { it.hostAddress }
            ?.filter { it.isNotBlank() }
        if (list.isNullOrEmpty()) "—" else list.joinToString(", ")
    } catch (t: Throwable) {
        "—"
    }
}

fun Long.formatBytes(): String {
    if (this <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var v = this.toDouble()
    var i = 0
    while (v >= 1024 && i < units.lastIndex) {
        v /= 1024
        i++
    }
    return if (i == 0) "${this} B" else String.format(Locale.US, "%.1f %s", v, units[i])
}

fun Long.formatTime(): String =
    SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(Date(this))

/** 实时内存（字节）。 */
data class MemSnapshot(val total: Long, val avail: Long)

/** 单个 CPU 核心的实时频率（MHz）。 */
/** 按空白切列（root 读回的 CPU 频率行）；文件级常量，CpuLoad 也要用。 */
private val WHITESPACE = Regex("\\s+")

data class CpuCoreFreq(val index: Int, val mhz: Int, val maxMhz: Int)

/**
 * CPU 实时频率：优先直接读 sysfs，读不到再走 root 批量读取。
 *
 * cpuinfo_max_freq（每核最高频率）是开机后恒定的，缓存一次即可；
 * 之前每秒连它一起读，8 核就是每秒 8 次无意义的文件 IO。
 */
object CpuLoad {

    /** 核心号 → 最高频率(MHz)。恒定值，只读一次。 */
    private val maxCache = mutableMapOf<Int, Int>()

    /** 上一次的结果；频率没变时复用同一实例，避免每秒分配 8 个对象 + 新 List。 */
    private var last: List<CpuCoreFreq> = emptyList()

    private fun maxMHz(i: Int): Int = maxCache.getOrPut(i) {
        (readKhz("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq") ?: 0) / 1000
    }

    fun read(cores: Int): List<CpuCoreFreq> {
        if (cores <= 0) return emptyList()

        // 普通权限下部分设备可直接读 sysfs，先走这条快路径；这里只读会变的当前频率。
        val direct = (0 until cores).mapNotNull { i ->
            val cur = readKhz("/sys/devices/system/cpu/cpu$i/cpufreq/scaling_cur_freq")
            if (cur != null) {
                CpuCoreFreq(i, cur / 1000, maxMHz(i))
            } else {
                null
            }
        }
        val result = if (direct.size == cores) direct else readViaRoot(cores)
        // 内容没变就复用旧实例：Compose 看到同一个 List 引用可直接跳过重组。
        return if (result == last) last else result.also { last = it }
    }

    private fun readViaRoot(cores: Int): List<CpuCoreFreq> {
        // 权限不足时一次性用 root 读出所有核心，避免逐核启动 su。
        val cmd = buildString {
            append("for i in \$(seq 0 ").append(cores - 1).append("); do ")
            append("c=\$(cat /sys/devices/system/cpu/cpu\$i/cpufreq/scaling_cur_freq 2>/dev/null || echo 0); ")
            append("m=\$(cat /sys/devices/system/cpu/cpu\$i/cpufreq/cpuinfo_max_freq 2>/dev/null || echo 0); ")
            append("echo \"\$i \$c \$m\"; done")
        }
        val out = Root.exec(cmd, 15000)
        return out.lineSequence().mapNotNull { line ->
            val p = line.trim().split(WHITESPACE)
            if (p.size >= 3) {
                val idx = p[0].toIntOrNull() ?: return@mapNotNull null
                val cur = p[1].toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
                val max = p[2].toIntOrNull() ?: 0
                maxCache[idx] = max / 1000   // 回填缓存，后续快路径可直接用
                CpuCoreFreq(idx, cur / 1000, max / 1000)
            } else {
                null
            }
        }.toList()
    }

    private fun readKhz(path: String): Int? =
        runCatching { File(path).readText().trim().toIntOrNull() }.getOrNull()
}
