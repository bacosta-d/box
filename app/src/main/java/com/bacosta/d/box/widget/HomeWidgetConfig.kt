package com.bacosta.d.box.widget

import android.appwidget.AppWidgetManager
import android.os.Build
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.bacosta.d.box.DashboardWidget
import com.bacosta.d.box.R
import org.json.JSONObject

/**
 * 桌面小部件的配置：每个 appWidgetId 对应「一张面板卡片」。
 *
 * 持久化在独立 SharedPreferences（`box_widgets`），键为 `widget_<id>`，
 * 值为 JSON：`{"card":"status","cols":4,"rows":2,"glass":true,"radius":28}`。
 */
data class HomeWidgetConfig(
    val card: DashboardWidget = DashboardWidget.STATUS,
    val cols: Int = 4,
    val rows: Int = 2,
    val glass: Boolean = true,
    val radiusDp: Int = 26,
)

object HomeWidgetStore {

    private const val PREFS = "box_widgets"

    /** 可选尺寸范围（以 1 格为步进，实际桌面网格仍由启动器决定）。 */
    const val MIN_SPAN = 2
    const val MAX_SPAN = 8

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun key(id: Int) = "widget_$id"

    fun load(context: Context, id: Int): HomeWidgetConfig {
        val raw = prefs(context).getString(key(id), null) ?: return HomeWidgetConfig()
        return runCatching {
            val o = JSONObject(raw)
            HomeWidgetConfig(
                card = DashboardWidget.fromId(o.optString("card"))
                    ?: DashboardWidget.STATUS,
                cols = o.optInt("cols", 4).coerceIn(MIN_SPAN, MAX_SPAN),
                rows = o.optInt("rows", 2).coerceIn(MIN_SPAN, MAX_SPAN),
                glass = o.optBoolean("glass", true),
                radiusDp = o.optInt("radius", 26).coerceIn(8, 48),
            )
        }.getOrDefault(HomeWidgetConfig())
    }

    fun save(context: Context, id: Int, config: HomeWidgetConfig) {
        val o = JSONObject()
            .put("card", config.card.id)
            .put("cols", config.cols.coerceIn(MIN_SPAN, MAX_SPAN))
            .put("rows", config.rows.coerceIn(MIN_SPAN, MAX_SPAN))
            .put("glass", config.glass)
            .put("radius", config.radiusDp.coerceIn(8, 48))
        prefs(context).edit().putString(key(id), o.toString()).apply()
    }

    fun delete(context: Context, id: Int) {
        prefs(context).edit().remove(key(id)).apply()
        runCatching { java.io.File(java.io.File(context.applicationContext.filesDir, "widget-cache"), "widget_$id.png").delete() }
    }

    /** 所有已放置的小部件 id。 */
    fun ids(context: Context): List<Int> {
        val manager = AppWidgetManager.getInstance(context)
        return manager.getAppWidgetIds(ComponentName(context, HomeWidgetProvider::class.java)).toList()
    }

    /** 移除指定小部件：调用系统 AppWidgetService 把它从桌面撤掉，并清掉它的配置。 */
    fun remove(context: Context, id: Int) {
        runCatching {
            val sm = Class.forName("android.os.ServiceManager")
            val binder = sm.getMethod("getService", String::class.java)
                .invoke(null, "appwidget") as? android.os.IBinder
            if (binder != null) {
                val service = Class.forName("android.appwidget.IAppWidgetService\$Stub")
                    .getMethod("asInterface", android.os.IBinder::class.java)
                    .invoke(null, binder)
                service?.javaClass?.getMethod("removeAppWidget", Int::class.javaPrimitiveType)
                    ?.invoke(service, id)
            }
        }.onFailure { e ->
            android.util.Log.w("HomeWidget", "removeAppWidget failed", e)
        }
        delete(context, id)
    }

    /** 通知启动器刷新所有小部件。 */
    fun refreshAll(context: Context) {
        val ids = ids(context)
        if (ids.isEmpty()) return
        val intent = Intent(context, HomeWidgetProvider::class.java).apply {
            action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids.toIntArray())
        }
        context.sendBroadcast(intent)
    }

    /** 通知启动器刷新指定小部件。 */
    fun refresh(context: Context, id: Int) {
        val intent = Intent(context, HomeWidgetProvider::class.java).apply {
            action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, intArrayOf(id))
        }
        context.sendBroadcast(intent)
    }

    /**
     * 添加桌面小部件：走系统标准的置顶请求，由启动器弹出确认框；
     * 确认后启动器会回调 onEnabled/onUpdate，新 id 套用 HomeWidgetConfigActivity.PRESET_ID 预设并渲染。
     * 支持重复调用，每次添加一个小部件（各自独立的 appWidgetId）。
     */
    fun isPinSupported(context: Context): Boolean {
        val manager = AppWidgetManager.getInstance(context)
        return android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
            manager.isRequestPinAppWidgetSupported
    }

    fun requestPin(context: Context, config: HomeWidgetConfig): Boolean {
        if (!isPinSupported(context)) return false
        save(context, com.bacosta.d.box.HomeWidgetConfigActivity.PRESET_ID, config)
        val manager = AppWidgetManager.getInstance(context)
        val provider = ComponentName(context, HomeWidgetProvider::class.java)
        return runCatching { manager.requestPinAppWidget(provider, null, null) }.getOrDefault(false)
    }

    /** 卡片标题（设置页 / 桌面预览用）。 */
    fun titleOf(card: DashboardWidget): String = card.title

    /** 小部件在桌面上的实际网格跨度（5.x 起可从 options 读），读不到返回 null。 */
    fun spanOf(context: Context, id: Int): Pair<Int, Int>? {
        if (Build.VERSION.SDK_INT < 31) return null
        val manager = AppWidgetManager.getInstance(context)
        val opts = runCatching { manager.getAppWidgetOptions(id) }.getOrNull() ?: return null
        val w = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
        val h = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        if (w <= 0 || h <= 0) return null
        // 按常见启动器一格约 70dp 宽 / 56dp 高换算
        val cols = ((w + 16) / 70).coerceIn(MIN_SPAN, MAX_SPAN)
        val rows = ((h + 16) / 56).coerceIn(MIN_SPAN, MAX_SPAN)
        return cols to rows
    }
}
