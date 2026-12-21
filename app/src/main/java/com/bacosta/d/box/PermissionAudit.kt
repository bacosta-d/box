package com.bacosta.d.box

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.bacosta.d.box.core.BoxShell

/** 敏感权限与 AppOps 审计：读取用系统 API，撤销 / 切换走 root 的 pm 与 cmd appops。 */
object PermissionAudit {

    /** 权限短名 → 中文说明（只收隐私相关权限）。 */
    val RISKY_PERMISSIONS: Map<String, String> = mapOf(
        "CAMERA" to "相机",
        "RECORD_AUDIO" to "麦克风",
        "ACCESS_FINE_LOCATION" to "精确位置",
        "ACCESS_COARSE_LOCATION" to "大致位置",
        "ACCESS_BACKGROUND_LOCATION" to "后台定位",
        "READ_CONTACTS" to "读取通讯录",
        "WRITE_CONTACTS" to "修改通讯录",
        "READ_SMS" to "读取短信",
        "RECEIVE_SMS" to "接收短信",
        "SEND_SMS" to "发送短信",
        "READ_CALL_LOG" to "读取通话记录",
        "WRITE_CALL_LOG" to "修改通话记录",
        "READ_PHONE_STATE" to "读取电话状态",
        "READ_PHONE_NUMBERS" to "读取本机号码",
        "CALL_PHONE" to "拨打电话",
        "ANSWER_PHONE_CALLS" to "接听电话",
        "READ_CALENDAR" to "读取日历",
        "WRITE_CALENDAR" to "修改日历",
        "BODY_SENSORS" to "身体传感器",
        "ACTIVITY_RECOGNITION" to "身体活动",
        "POST_NOTIFICATIONS" to "发送通知",
        "READ_EXTERNAL_STORAGE" to "读取存储",
        "WRITE_EXTERNAL_STORAGE" to "写入存储",
        "READ_MEDIA_IMAGES" to "读取图片",
        "READ_MEDIA_VIDEO" to "读取视频",
        "READ_MEDIA_AUDIO" to "读取音频",
        "READ_MEDIA_VISUAL_USER_SELECTED" to "部分照片",
        "ACCESS_MEDIA_LOCATION" to "照片位置",
        "BLUETOOTH_SCAN" to "蓝牙扫描",
        "BLUETOOTH_CONNECT" to "蓝牙连接",
        "NEARBY_WIFI_DEVICES" to "附近 WiFi",
        "RECEIVE_MMS" to "接收彩信",
    )

    /** 高风险 AppOps（输出里常见的大写名）。 */
    val RISKY_APPOPS: Map<String, String> = mapOf(
        "READ_CLIPBOARD" to "读取剪贴板",
        "WRITE_CLIPBOARD" to "写入剪贴板",
        "SYSTEM_ALERT_WINDOW" to "悬浮窗",
        "RUN_IN_BACKGROUND" to "后台运行",
        "RUN_ANY_IN_BACKGROUND" to "后台运行",
        "GET_USAGE_STATS" to "读取使用情况",
        "REQUEST_INSTALL_PACKAGES" to "安装应用",
        "ACTIVATE_VPN" to "VPN",
        "BOOT_COMPLETED" to "开机启动",
        "START_FOREGROUND" to "前台服务",
        "FINE_LOCATION" to "精确位置",
        "COARSE_LOCATION" to "大致位置",
        "READ_CONTACTS" to "读取通讯录",
        "READ_CALL_LOG" to "读取通话记录",
        "READ_SMS" to "读取短信",
        "CAMERA" to "相机",
        "RECORD_AUDIO" to "麦克风",
        "POST_NOTIFICATION" to "发送通知",
    )

    data class PermEntry(val permission: String, val shortName: String, val label: String, val granted: Boolean)
    data class AppAudit(val packageName: String, val label: String, val perms: List<PermEntry>) {
        val grantedCount: Int get() = perms.count { it.granted }
        val requestedCount: Int get() = perms.size
    }
    data class AppOpEntry(val op: String, val label: String, val mode: String) {
        val allowed: Boolean get() = mode == "allow" || mode == "foreground"
    }

    private fun shortName(permission: String): String = permission.substringAfterLast('.')

    /** 已安装且有桌面入口的应用里，请求过敏感权限的全部返回（按已授权数量降序）。 */
    fun scan(context: Context): List<AppAudit> {
        val pm = context.packageManager
        val launcherPkgs = runCatching {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pm.queryIntentActivities(intent, 0).map { it.activityInfo.packageName }.toSet()
        }.getOrDefault(emptySet())
        val self = context.packageName
        return launcherPkgs.filter { it != self }.mapNotNull { pkg ->
            val info = runCatching { pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS) }.getOrNull()
                ?: return@mapNotNull null
            val requested = info.requestedPermissions ?: return@mapNotNull null
            val flags = info.requestedPermissionsFlags ?: IntArray(requested.size)
            val entries = requested.mapIndexedNotNull { index, perm ->
                val short = shortName(perm)
                val label = RISKY_PERMISSIONS[short] ?: return@mapIndexedNotNull null
                val granted = index < flags.size &&
                    (flags[index] and android.content.pm.PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0
                PermEntry(perm, short, label, granted)
            }
            if (entries.isEmpty()) return@mapNotNull null
            val label = runCatching {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            }.getOrDefault(pkg)
            AppAudit(pkg, label, entries.sortedByDescending { it.granted })
        }.sortedWith(compareByDescending<AppAudit> { it.grantedCount }.thenBy { it.label.lowercase() })
    }

    /** 汇总：已授权敏感权限总次数、涉及应用数、风险最高的几个应用。 */
    data class Summary(val grantedTotal: Int, val appsWithGrant: Int, val topApps: List<AppAudit>)

    fun summarize(apps: List<AppAudit>): Summary {
        val granted = apps.filter { it.grantedCount > 0 }
        return Summary(
            grantedTotal = granted.sumOf { it.grantedCount },
            appsWithGrant = granted.size,
            topApps = granted.sortedByDescending { it.grantedCount }.take(3),
        )
    }

    private fun commandOk(cmd: String, timeoutMs: Long = 15_000): Boolean {
        val result = BoxShell.exec(cmd, timeoutMs)
        if (!result.ok) return false
        val out = result.output
        return !out.contains("Error", ignoreCase = true) && !out.contains("Exception", ignoreCase = true)
    }

    fun revoke(pkg: String, permission: String): Boolean =
        commandOk("pm revoke ${BoxShell.quote(pkg)} ${BoxShell.quote(permission)}")

    fun grant(pkg: String, permission: String): Boolean =
        commandOk("pm grant ${BoxShell.quote(pkg)} ${BoxShell.quote(permission)}")

    private val OP_LINE = Regex("""^\s*(?:android:)?([A-Za-z0-9_]+):\s*([a-z]+)""")
    private val CAMEL_BOUNDARY = Regex("""([a-z0-9])([A-Z])""")

    /** 读取某应用的 AppOps；只返回风险列表里的项。 */
    fun appOps(pkg: String): List<AppOpEntry> {
        val result = BoxShell.exec("cmd appops get ${BoxShell.quote(pkg)} 2>/dev/null", 20_000)
        if (!result.ok) return emptyList()
        return result.output.lineSequence().mapNotNull { line ->
            val m = OP_LINE.find(line) ?: return@mapNotNull null
            val raw = m.groupValues[1]
            val op = CAMEL_BOUNDARY.replace(raw, "$1_$2").uppercase()
            val label = RISKY_APPOPS[op] ?: return@mapNotNull null
            AppOpEntry(op, label, m.groupValues[2].lowercase())
        }.distinctBy { it.op }.sortedBy { it.label }.toList()
    }

    /** 把 AppOps 设为 ignore（拒绝）或 allow。 */
    fun setAppOp(pkg: String, op: String, allow: Boolean): Boolean {
        val mode = if (allow) "allow" else "ignore"
        return commandOk("cmd appops set ${BoxShell.quote(pkg)} ${BoxShell.quote(op)} $mode 2>&1")
    }
}
