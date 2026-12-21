package com.bacosta.d.box

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.IBinder
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * 以 root 身份运行的桥接入口：通过 app_process 调用，直接访问隐藏的 IPackageManager。
 * 只使用反射，避免编译期隐藏 API 依赖。
 */
object Bridge {

    private var cachedIpm: Any? = null

    @JvmStatic
    fun main(args: Array<String>) {
        val sb = StringBuilder()
        try {
            exemptHiddenApi()
            val req = JSONObject(String(Base64.decode(args[0], Base64.NO_WRAP), Charsets.UTF_8))
            sb.append(dispatch(req).toString())
        } catch (t: Throwable) {
            sb.append(JSONObject().put("ok", false).put("error", t.toString()).toString())
        }
        println(sb)
        System.out.flush()
        System.exit(0)
    }

    private fun dispatch(req: JSONObject): JSONObject {
        return when (val op = req.optString("op")) {
            "list" -> JSONObject().put("ok", true).put("records", listRecords())
            "apply" -> apply(req)
            "clear" -> clear(req)
            "sim-country" -> com.bacosta.d.box.sim.SimCountryBridge.run(req)
            else -> JSONObject().put("ok", false).put("error", "unknown op $op")
        }
    }

    private fun listRecords(): JSONArray {
        val ipm = ipm()
        val filters = ArrayList<IntentFilter>()
        val comps = ArrayList<ComponentName>()
        val m = method(ipm, "getPreferredActivities", 3)
        m.invoke(ipm, filters, comps, null)
        val arr = JSONArray()
        for (i in filters.indices) {
            val f = filters[i]
            val o = JSONObject()
            o.put("action", if (f.countActions() > 0) f.getAction(0) else "")
            val types = ArrayList<String>()
            for (k in 0 until f.countDataTypes()) types.add(f.getDataType(k) ?: "")
            o.put("types", JSONArray(types))
            val schemes = ArrayList<String>()
            for (k in 0 until f.countDataSchemes()) schemes.add(f.getDataScheme(k) ?: "")
            o.put("schemes", JSONArray(schemes))
            val cats = ArrayList<String>()
            for (k in 0 until f.countCategories()) cats.add(f.getCategory(k) ?: "")
            o.put("categories", JSONArray(cats))
            val c = comps.getOrNull(i)
            o.put("component", c?.flattenToShortString() ?: "")
            o.put("pkg", c?.packageName ?: "")
            arr.put(o)
        }
        return arr
    }

    private fun clear(req: JSONObject): JSONObject {
        val ipm = ipm()
        val pkg = req.getString("pkg")
        method(ipm, "clearPackagePreferredActivities", 1).invoke(ipm, pkg)
        return JSONObject().put("ok", true)
    }

    private fun apply(req: JSONObject): JSONObject {
        val ipm = ipm()
        val userId = req.optInt("userId", 0)
        val action = req.getString("action")
        val type = if (req.isNull("type")) null else req.optString("type").ifEmpty { null }
        val data = if (req.isNull("data")) null else req.optString("data").ifEmpty { null }
        val target = ComponentName.unflattenFromString(req.getString("target"))
            ?: throw IllegalArgumentException("bad target")

        val categories = ArrayList<String>()
        req.optJSONArray("categories")?.let { a ->
            for (i in 0 until a.length()) categories.add(a.getString(i))
        }
        if (categories.isEmpty()) categories.add(Intent.CATEGORY_DEFAULT)
        val schemes = ArrayList<String>()
        req.optJSONArray("schemes")?.let { a ->
            for (i in 0 until a.length()) schemes.add(a.getString(i))
        }

        val intent = Intent(action)
        categories.forEach { intent.addCategory(it) }
        when {
            data != null && type != null -> intent.setDataAndType(Uri.parse(data), type)
            data != null -> intent.data = Uri.parse(data)
            type != null -> intent.type = type
        }

        val query = queryActivities(intent, type, userId)
        val set = ArrayList<ComponentName>()
        var best = 0
        for (ri in query) {
            val ai = field(ri, "activityInfo") ?: continue
            val pkg = field(ai, "packageName") as? String ?: continue
            val cls = field(ai, "name") as? String ?: continue
            set.add(ComponentName(pkg, cls))
            val m = (field(ri, "match") as? Int) ?: 0
            if (m > best) best = m
        }
        if (set.isEmpty()) {
            return JSONObject().put("ok", false).put("error", "没有应用能处理这个动作")
        }
        if (set.none { it.packageName == target.packageName && it.className == target.className }) {
            return JSONObject().put("ok", false)
                .put("error", "该应用没有声明能处理这种请求，系统不会采用它")
        }

        val filter = IntentFilter()
        filter.addAction(action)
        categories.forEach { filter.addCategory(it) }
        if (type != null) filter.addDataType(type)
        schemes.forEach { filter.addDataScheme(it) }

        val mask = matchCategoryMask()
        val cat = best and mask
        method(ipm, "addPreferredActivity", 6)
            .invoke(ipm, filter, cat, set.toTypedArray(), target, userId, true)

        return JSONObject().put("ok", true)
            .put("count", set.size)
            .put("match", "0x" + Integer.toHexString(cat))
    }

    private fun queryActivities(intent: Intent, type: String?, userId: Int): List<Any> {
        val ipm = ipm()
        val slice = method(ipm, "queryIntentActivities", 4)
            .invoke(ipm, intent, type, 0x00010000L /* MATCH_DEFAULT_ONLY */, userId) ?: return emptyList()
        val list = slice.javaClass.getMethod("getList").invoke(slice) as? List<*> ?: return emptyList()
        return list.filterNotNull()
    }

    private fun matchCategoryMask(): Int {
        return try {
            val f: Field = IntentFilter::class.java.getField("MATCH_CATEGORY_MASK")
            f.getInt(null)
        } catch (t: Throwable) {
            0x000fffff
        }
    }

    private fun field(o: Any, name: String): Any? = try {
        o.javaClass.getField(name).get(o)
    } catch (t: Throwable) {
        null
    }

    private fun method(target: Any, name: String, count: Int): Method =
        target.javaClass.methods.firstOrNull { it.name == name && it.parameterTypes.size == count }
            ?: throw IllegalStateException("系统接口不存在: $name/$count")

    private fun ipm(): Any {
        cachedIpm?.let { return it }
        val sm = Class.forName("android.os.ServiceManager")
        val binder = sm.getMethod("getService", String::class.java).invoke(null, "package") as IBinder
        val stub = Class.forName("android.content.pm.IPackageManager\$Stub")
        val o = stub.getMethod("asInterface", IBinder::class.java).invoke(null, binder)
            ?: throw IllegalStateException("拿不到 package 服务")
        cachedIpm = o
        return o
    }

    private fun exemptHiddenApi() {
        try {
            val vr = Class.forName("dalvik.system.VMRuntime")
            val rt = vr.getMethod("getRuntime").invoke(null)
            vr.getMethod("setHiddenApiExemptions", Array<String>::class.java)
                .invoke(rt, arrayOf("L"))
        } catch (_: Throwable) {
        }
    }
}
