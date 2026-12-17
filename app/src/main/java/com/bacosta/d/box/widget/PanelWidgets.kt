package com.bacosta.d.box.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import android.widget.RemoteViews
import com.bacosta.d.box.BoxPrefs
import com.bacosta.d.box.CpuLoad
import com.bacosta.d.box.DashboardWidget
import com.bacosta.d.box.MainActivity
import com.bacosta.d.box.R
import com.bacosta.d.box.ToolShortcuts
import com.bacosta.d.box.formatBytes

private const val ACTION_REFRESH = "com.bacosta.d.box.action.REFRESH_WIDGET"

/**
 * 面板卡片的系统小部件。
 *
 * 每张卡片一个 AppWidgetProvider，用户从系统小部件选择器里挑。
 * RemoteViews 只做一张轻量快照：状态/负载会刷新，收藏直接列出工具，
 * 解析/必应/音乐给出入口；不试图在桌面重画整张 Compose 卡片。
 */
abstract class PanelWidgetProvider : AppWidgetProvider() {
    abstract val card: DashboardWidget

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        appWidgetIds.forEach { id ->
            runCatching { appWidgetManager.updateAppWidget(id, build(context, id)) }
        }
    }

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == ACTION_REFRESH) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, this::class.java))
            ids.forEach { id ->
                runCatching { manager.updateAppWidget(id, build(context, id)) }
            }
            return
        }
        super.onReceive(context, intent)
    }

    private fun build(context: Context, appWidgetId: Int): RemoteViews = when (card) {
        DashboardWidget.FAVORITES -> favoritesViews(context)
        else -> genericViews(context, appWidgetId)
    }

    private fun genericViews(context: Context, appWidgetId: Int): RemoteViews {
        val data = when (card) {
            DashboardWidget.STATUS -> statusData(context)
            DashboardWidget.CPU -> cpuData()
            DashboardWidget.PARSE -> PanelData(
                title = "万能解析",
                kicker = "PANEL · 解析",
                lines = listOf(
                    "粘贴 GitHub / 网盘 / 视频链接",
                    "进入面板后按回车解析",
                    "结果交给下载中心选择",
                ),
                action = "打开面板",
                tool = null,
            )
            DashboardWidget.BING -> PanelData(
                title = "每日必应",
                kicker = "PANEL · 壁纸",
                lines = listOf("今天的必应壁纸", "可看大图或设为桌面", "点击进入壁纸图库"),
                action = "打开壁纸图库",
                tool = "壁纸图库",
            )
            DashboardWidget.MUSIC -> PanelData(
                title = "音乐",
                kicker = "PANEL · 音频",
                lines = listOf("音乐 / 播客 / 电台", "后台播放与媒体通知", "点击进入音乐工具"),
                action = "打开音乐",
                tool = "音乐",
            )
            DashboardWidget.FAVORITES -> error("handled by favoritesViews")
        }
        val views = RemoteViews(context.packageName, R.layout.widget_panel)
        views.setTextViewText(R.id.widget_kicker, data.kicker)
        views.setTextViewText(R.id.widget_title, data.title)
        views.setTextViewText(R.id.widget_line1, data.lines.getOrElse(0) { "" })
        views.setTextViewText(R.id.widget_line2, data.lines.getOrElse(1) { "" })
        views.setTextViewText(R.id.widget_line3, data.lines.getOrElse(2) { "" })
        views.setTextViewText(R.id.widget_action, data.action)
        views.setOnClickPendingIntent(
            R.id.widget_root,
            openPendingIntent(context, data.tool, requestCode = 1000 + appWidgetId),
        )
        views.setOnClickPendingIntent(
            R.id.widget_action,
            openPendingIntent(context, data.tool, requestCode = 2000 + appWidgetId),
        )
        views.setOnClickPendingIntent(
            R.id.widget_refresh,
            refreshPendingIntent(context, requestCode = 3000 + appWidgetId),
        )
        return views
    }

    private fun favoritesViews(context: Context): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_favorites)
        views.setTextViewText(R.id.widget_kicker, "PANEL · 收藏")
        views.setTextViewText(R.id.widget_title, "工具收藏")
        views.setOnClickPendingIntent(
            R.id.widget_root,
            openPendingIntent(context, null, requestCode = 4100),
        )
        views.setOnClickPendingIntent(
            R.id.widget_refresh,
            refreshPendingIntent(context, requestCode = 4101),
        )
        views.setOnClickPendingIntent(
            R.id.widget_action,
            openPendingIntent(context, null, requestCode = 4102),
        )

        val favorites = BoxPrefs(context).favoriteTools.toList().take(4)
        val rowIds = listOf(
            R.id.widget_fav_1,
            R.id.widget_fav_2,
            R.id.widget_fav_3,
            R.id.widget_fav_4,
        )
        rowIds.forEachIndexed { index, id ->
            val tool = favorites.getOrNull(index)
            if (tool == null) {
                views.setViewVisibility(id, android.view.View.GONE)
            } else {
                views.setViewVisibility(id, android.view.View.VISIBLE)
                views.setTextViewText(id, tool)
                views.setOnClickPendingIntent(
                    id,
                    openPendingIntent(context, tool, requestCode = 4200 + index),
                )
            }
        }
        if (favorites.isEmpty()) {
            views.setViewVisibility(R.id.widget_fav_1, android.view.View.VISIBLE)
            views.setTextViewText(R.id.widget_fav_1, "还没有收藏")
            views.setOnClickPendingIntent(
                R.id.widget_fav_1,
                openPendingIntent(context, null, requestCode = 4201),
            )
        }
        views.setTextViewText(R.id.widget_action, "打开工具箱")
        return views
    }

    private fun openPendingIntent(context: Context, tool: String?, requestCode: Int): PendingIntent {
        val intent = if (tool != null) {
            ToolShortcuts.intentFor(context, tool)
        } else {
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun refreshPendingIntent(context: Context, requestCode: Int): PendingIntent {
        val intent = Intent(context, this::class.java).setAction(ACTION_REFRESH)
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

private data class PanelData(
    val title: String,
    val kicker: String,
    val lines: List<String>,
    val action: String,
    val tool: String?,
)

private fun statusData(context: Context): PanelData {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
    val mem = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    val stat = StatFs(Environment.getDataDirectory().path)
    val freeStorage = stat.availableBlocksLong * stat.blockSizeLong
    val battery = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
    val percent = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    return PanelData(
        title = "状态",
        kicker = "PANEL · 状态",
        lines = listOf(
            Build.MODEL,
            "内存 ${mem.availMem.formatBytes()} / ${mem.totalMem.formatBytes()}",
            "存储 ${freeStorage.formatBytes()} 可用 · 电量 ${percent.coerceAtLeast(0)}%",
        ),
        action = "打开面板",
        tool = null,
    )
}

private fun cpuData(): PanelData {
    val cores = CpuLoad.read(Runtime.getRuntime().availableProcessors())
    val avg = cores.map { it.mhz }.average().toInt().coerceAtLeast(0)
    val max = cores.maxOfOrNull { it.mhz } ?: 0
    return PanelData(
        title = "实时负载",
        kicker = "PANEL · CPU",
        lines = listOf(
            if (cores.isEmpty()) "暂无频率数据" else "${cores.size} 核 · 平均 $avg MHz",
            if (cores.isEmpty()) "需要可读的 cpufreq 节点" else "最高 $max MHz",
            cores.take(8).joinToString(" · ") { "${it.index}:${it.mhz}" }.ifBlank { "—" },
        ),
        action = "打开面板",
        tool = null,
    )
}

/** 系统小部件改收藏后，让收藏小部件马上刷新。 */
object PanelWidgets {
    private val providers = listOf(
        StatusWidgetProvider::class.java,
        CpuWidgetProvider::class.java,
        ParseWidgetProvider::class.java,
        FavoritesWidgetProvider::class.java,
        BingWidgetProvider::class.java,
        MusicWidgetProvider::class.java,
    )

    fun refreshAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        providers.forEach { provider ->
            val ids = manager.getAppWidgetIds(ComponentName(context, provider))
            if (ids.isNotEmpty()) {
                context.sendBroadcast(Intent(context, provider).setAction(ACTION_REFRESH))
            }
        }
    }
}

class StatusWidgetProvider : PanelWidgetProvider() {
    override val card = DashboardWidget.STATUS
}

class CpuWidgetProvider : PanelWidgetProvider() {
    override val card = DashboardWidget.CPU
}

class ParseWidgetProvider : PanelWidgetProvider() {
    override val card = DashboardWidget.PARSE
}

class FavoritesWidgetProvider : PanelWidgetProvider() {
    override val card = DashboardWidget.FAVORITES
}

class BingWidgetProvider : PanelWidgetProvider() {
    override val card = DashboardWidget.BING
}

class MusicWidgetProvider : PanelWidgetProvider() {
    override val card = DashboardWidget.MUSIC
}
