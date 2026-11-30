package com.bacosta.d.box

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** 以 root 执行命令 */
object Root {

    @Volatile
    var lastError: String? = null

    private val su: String = listOf("/system/bin/su", "/system/xbin/su", "su")
        .firstOrNull { it == "su" || java.io.File(it).exists() } ?: "su"

    fun exec(cmd: String, timeoutMs: Long = 30000): String {
        return try {
            val p = ProcessBuilder(su, "-c", cmd).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().use { it.readText() }
            if (!p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                p.destroy()
                lastError = "命令超时（root 授权弹窗还没点？）"
                return ""
            }
            out
        } catch (e: Throwable) {
            lastError = "无法执行 " + su + "：" + e
            android.util.Log.w("defapp", "exec failed", e)
            ""
        }
    }

    fun check(): Boolean {
        lastError = null
        val out = try {
            exec("id -u", 60000)
        } catch (e: Throwable) {
            ""
        }
        if (out.isBlank()) {
            if (lastError == null) lastError = "root 没有返回结果"
            return false
        }
        return out.lineSequence().map { it.trim() }.lastOrNull { it.isNotEmpty() } == "0"
    }
}

/** 调用 root 桥接（同进程 app_process） */
class RootBridge(private val apkPath: String) {

    fun call(req: JSONObject): JSONObject {
        val token = Base64.encodeToString(req.toString().toByteArray(), Base64.NO_WRAP)
        val cmd = "CLASSPATH='$apkPath' app_process /system/bin --nice-name=defapp_bridge " +
                "com.bacosta.d.box.Bridge '$token'"
        val out = Root.exec(cmd)
        val line = out.lineSequence().map { it.trim() }.lastOrNull { it.startsWith("{") }
            ?: throw IllegalStateException("桥接没有返回（root 是否已授权？）：" + out.take(160))
        return JSONObject(line)
    }

    fun ok(req: JSONObject): JSONObject {
        val res = call(req)
        if (!res.optBoolean("ok")) throw IllegalStateException(res.optString("error", "未知错误"))
        return res
    }

    fun records(): List<PrefRecord> {
        val res = ok(JSONObject().put("op", "list"))
        val arr: JSONArray = res.optJSONArray("records") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            PrefRecord(
                action = o.optString("action"),
                types = o.optJSONArray("types").toStringList(),
                schemes = o.optJSONArray("schemes").toStringList(),
                categories = o.optJSONArray("categories").toStringList(),
                component = o.optString("component"),
                pkg = o.optString("pkg"),
            )
        }
    }

    fun apply(
        action: String,
        type: String?,
        data: String?,
        schemes: List<String>,
        categories: List<String>,
        target: String,
    ) {
        val req = JSONObject()
            .put("op", "apply")
            .put("action", action)
            .put("type", type ?: JSONObject.NULL)
            .put("data", data ?: JSONObject.NULL)
            .put("target", target)
            .put("userId", 0)
            .put("schemes", JSONArray(schemes))
            .put("categories", JSONArray(categories))
        ok(req)
    }

    fun clear(pkg: String) {
        ok(JSONObject().put("op", "clear").put("pkg", pkg))
    }
}

private fun JSONArray?.toStringList(): List<String> {
    if (this == null) return emptyList()
    return (0 until length()).map { optString(it) }.filter { it.isNotEmpty() }
}

data class PrefRecord(
    val action: String,
    val types: List<String>,
    val schemes: List<String>,
    val categories: List<String>,
    val component: String,
    val pkg: String,
)

data class PickItem(val id: String, val label: String, val sub: String = "")

object Apps {

    private const val MATCH_DEFAULT_ONLY = 0x00010000

    fun intentFor(action: String, type: String?, data: String?, categories: List<String>): Intent {
        val i = Intent(action)
        categories.forEach { i.addCategory(it) }
        when {
            data != null && type != null -> i.setDataAndType(Uri.parse(data), type)
            data != null -> i.data = Uri.parse(data)
            type != null -> i.type = type
        }
        return i
    }

    fun candidates(
        pm: PackageManager,
        action: String,
        type: String?,
        data: String?,
        categories: List<String>,
    ): List<PickItem> {
        val i = intentFor(action, type, data, categories)
        val ris = try {
            pm.queryIntentActivities(i, MATCH_DEFAULT_ONLY)
        } catch (e: Throwable) {
            emptyList()
        }
        return ris.map {
            PickItem(
                id = it.activityInfo.packageName + "/" + it.activityInfo.name,
                label = it.loadLabel(pm).toString(),
                sub = it.activityInfo.packageName,
            )
        }.distinctBy { it.id }.sortedBy { it.label.lowercase() }
    }

    fun installedApps(pm: PackageManager): List<PickItem> {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val ris = try {
            pm.queryIntentActivities(i, 0)
        } catch (e: Throwable) {
            emptyList()
        }
        val self = "com.bacosta.d.box"
        return ris.map {
            PickItem(
                id = it.activityInfo.packageName,
                label = it.loadLabel(pm).toString(),
                sub = it.activityInfo.packageName,
            )
        }.filter { !it.sub.startsWith(self) }.distinctBy { it.id }.sortedBy { it.label.lowercase() }
    }

    fun labelOf(pm: PackageManager, pkg: String): String = try {
        pm.getApplicationInfo(pkg, 0).let { pm.getApplicationLabel(it).toString() }
    } catch (e: Throwable) {
        pkg
    }

    fun labelOfComponent(pm: PackageManager, component: String): String {
        val pkg = component.substringBefore('/')
        return labelOf(pm, pkg)
    }
}

object Roles {

    /** 本机真实存在的角色（HyperOS 会裁掉一部分 AOSP 角色，必须动态探测） */
    fun supported(): Set<String> {
        val out = Root.exec("dumpsys role 2>/dev/null | grep -o 'name=android.app.role.[A-Z_]*' | sort -u")
        return out.lineSequence()
            .map { it.trim().removePrefix("name=") }
            .filter { it.startsWith("android.app.role.") }
            .toSet()
    }

    fun holders(roles: List<String>): Map<String, String?> {
        if (roles.isEmpty()) return emptyMap()
        val script = buildString {
            append("for r in")
            roles.forEach { append(' ').append(it) }
            append("; do echo \"##\$r\"; cmd role get-role-holders \$r; done")
        }
        val out = Root.exec(script)
        val map = LinkedHashMap<String, String?>()
        var current: String? = null
        out.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.startsWith("##")) {
                current = line.removePrefix("##")
                map[current!!] = null
            } else if (line.isNotEmpty() && current != null && map[current] == null) {
                map[current!!] = line.substringBefore(' ')
            }
        }
        return map
    }

    /** 设置角色并读回校验，失败时抛异常（避免“点了没反应”却提示成功） */
    fun set(role: String, pkg: String): String {
        Root.exec("cmd role add-role-holder $role $pkg")
        if (holders(listOf(role))[role] == pkg) return "ok"
        Root.exec("cmd role set-bypassing-role-qualification true")
        Root.exec("cmd role add-role-holder $role $pkg")
        Root.exec("cmd role set-bypassing-role-qualification false")
        if (holders(listOf(role))[role] == pkg) return "ok-bypass"
        throw IllegalStateException("系统没有接受这个角色：该角色在本机不存在，或应用没有声明对应能力")
    }
}
