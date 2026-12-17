package com.bacosta.d.box.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.bacosta.d.box.BoxPrefs
import com.bacosta.d.box.CpuLoad
import com.bacosta.d.box.CpuCoreFreq
import com.bacosta.d.box.DashboardWidget
import com.bacosta.d.box.MainActivity
import com.bacosta.d.box.R
import com.bacosta.d.box.ThemeMode
import com.bacosta.d.box.ToolShortcuts
import com.bacosta.d.box.formatBytes
import io.github.prism.ui.PrismColorStyle
import io.github.prism.ui.PrismColors
import io.github.prism.ui.PrismPalettes
import io.github.prism.ui.PrismSeedColors

private const val ACTION_REFRESH = "com.bacosta.d.box.action.REFRESH_WIDGET"

/**
 * 面板卡片的系统小部件。
 *
 * 外观取面板卡片同一套逻辑：Prism 的主题色、Card 层底色、16dp 圆角、
 * 标题与数值的字阶；状态卡保持 3×2 状态格，负载卡画同款频谱，
 * 收藏卡用 2×2 工具入口。RemoteViews 不是 Compose，不能逐像素复用，
 * 但不再另起一套深色样式。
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
        DashboardWidget.STATUS -> statusViews(context, appWidgetId)
        DashboardWidget.CPU -> cpuViews(context, appWidgetId)
        DashboardWidget.FAVORITES -> favoritesViews(context, appWidgetId)
        else -> genericViews(context, appWidgetId)
    }

    private fun genericViews(context: Context, appWidgetId: Int): RemoteViews {
        val data = when (card) {
            DashboardWidget.PARSE -> PanelData(
                title = "万能解析",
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
                lines = listOf("今天的必应壁纸", "可看大图或设为桌面", "点击进入壁纸图库"),
                action = "打开壁纸图库",
                tool = "壁纸图库",
            )
            DashboardWidget.MUSIC -> PanelData(
                title = "音乐",
                lines = listOf("音乐 / 播客 / 电台", "后台播放与媒体通知", "点击进入音乐工具"),
                action = "打开音乐",
                tool = "音乐",
            )
            else -> error("not a generic card")
        }
        val views = RemoteViews(context.packageName, R.layout.widget_panel)
        val style = widgetStyle(context)
        applyCommon(views, style)
        views.setViewVisibility(R.id.widget_kicker, View.GONE)
        views.setTextViewText(R.id.widget_title, data.title)
        views.setTextViewText(R.id.widget_line1, data.lines.getOrElse(0) { "" })
        views.setTextViewText(R.id.widget_line2, data.lines.getOrElse(1) { "" })
        views.setTextViewText(R.id.widget_line3, data.lines.getOrElse(2) { "" })
        views.setTextColor(R.id.widget_line1, style.colors.onSurfaceVariant.toArgb())
        views.setTextColor(R.id.widget_line2, style.colors.onSurfaceVariant.toArgb())
        views.setTextColor(R.id.widget_line3, style.colors.onSurfaceVariant.toArgb())
        views.setTextColor(R.id.widget_action, style.colors.primary.toArgb())
        views.setInt(R.id.widget_action, "setBackgroundResource", style.buttonRes)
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

    private fun statusViews(context: Context, appWidgetId: Int): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_status)
        val style = widgetStyle(context)
        applyCommon(views, style)
        views.setTextViewText(R.id.widget_title, "状态")
        val status = statusData(context)
        val labelIds = listOf(
            R.id.status_label_1, R.id.status_label_2, R.id.status_label_3,
            R.id.status_label_4, R.id.status_label_5, R.id.status_label_6,
        )
        val valueIds = listOf(
            R.id.status_value_1, R.id.status_value_2, R.id.status_value_3,
            R.id.status_value_4, R.id.status_value_5, R.id.status_value_6,
        )
        labelIds.forEachIndexed { index, id ->
            views.setTextViewText(id, status.getOrNull(index)?.first.orEmpty())
            views.setTextColor(id, style.colors.onSurfaceVariant.toArgb())
        }
        valueIds.forEachIndexed { index, id ->
            views.setTextViewText(id, status.getOrNull(index)?.second.orEmpty())
            views.setTextColor(id, style.colors.onSurface.toArgb())
        }
        val ruleIds = listOf(
            R.id.status_rule_1, R.id.status_rule_2, R.id.status_rule_3, R.id.status_rule_4,
        )
        ruleIds.forEach { id ->
            views.setInt(
                id,
                "setBackgroundColor",
                style.colors.outlineVariant.copy(alpha = 0.5f).toArgb(),
            )
        }
        views.setOnClickPendingIntent(
            R.id.widget_root,
            openPendingIntent(context, null, requestCode = 1000 + appWidgetId),
        )
        views.setOnClickPendingIntent(
            R.id.widget_refresh,
            refreshPendingIntent(context, requestCode = 3000 + appWidgetId),
        )
        return views
    }

    private fun cpuViews(context: Context, appWidgetId: Int): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_cpu)
        val style = widgetStyle(context)
        applyCommon(views, style)
        views.setTextViewText(R.id.widget_title, "实时负载")
        val cores = CpuLoad.read(Runtime.getRuntime().availableProcessors())
        val avg = cores.map { it.mhz }.average().toInt().coerceAtLeast(0)
        views.setTextViewText(
            R.id.widget_cpu_label,
            if (cores.isEmpty()) "暂无频率数据" else "${cores.size} 核 · 平均 $avg MHz",
        )
        views.setTextColor(R.id.widget_cpu_label, style.colors.onSurfaceVariant.toArgb())
        views.setImageViewBitmap(
            R.id.widget_cpu_chart,
            cpuBitmap(cores, style.colors),
        )
        views.setOnClickPendingIntent(
            R.id.widget_root,
            openPendingIntent(context, null, requestCode = 1000 + appWidgetId),
        )
        views.setOnClickPendingIntent(
            R.id.widget_refresh,
            refreshPendingIntent(context, requestCode = 3000 + appWidgetId),
        )
        return views
    }

    private fun favoritesViews(context: Context, appWidgetId: Int): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_favorites)
        val style = widgetStyle(context)
        applyCommon(views, style)
        views.setTextViewText(R.id.widget_title, "工具收藏")
        views.setTextViewText(R.id.widget_action, "打开工具箱")
        views.setTextColor(R.id.widget_action, style.colors.primary.toArgb())
        views.setInt(R.id.widget_action, "setBackgroundResource", style.buttonRes)
        views.setOnClickPendingIntent(
            R.id.widget_root,
            openPendingIntent(context, null, requestCode = 1000 + appWidgetId),
        )
        views.setOnClickPendingIntent(
            R.id.widget_refresh,
            refreshPendingIntent(context, requestCode = 3000 + appWidgetId),
        )
        views.setOnClickPendingIntent(
            R.id.widget_action,
            openPendingIntent(context, null, requestCode = 2000 + appWidgetId),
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
                views.setViewVisibility(id, View.GONE)
            } else {
                views.setViewVisibility(id, View.VISIBLE)
                views.setTextViewText(id, tool)
                views.setTextColor(id, style.colors.onSurface.toArgb())
                views.setInt(id, "setBackgroundResource", style.buttonRes)
                views.setOnClickPendingIntent(
                    id,
                    openPendingIntent(context, tool, requestCode = 4200 + index),
                )
            }
        }
        if (favorites.isEmpty()) {
            views.setViewVisibility(R.id.widget_fav_1, View.VISIBLE)
            views.setTextViewText(R.id.widget_fav_1, "还没有收藏")
            views.setTextColor(R.id.widget_fav_1, style.colors.onSurfaceVariant.toArgb())
            views.setInt(R.id.widget_fav_1, "setBackgroundResource", style.buttonRes)
            views.setOnClickPendingIntent(
                R.id.widget_fav_1,
                openPendingIntent(context, null, requestCode = 4201),
            )
        }
        return views
    }

    private fun applyCommon(views: RemoteViews, style: WidgetStyle) {
        views.setInt(R.id.widget_root, "setBackgroundResource", style.cardRes)
        views.setTextColor(R.id.widget_title, style.colors.onSurface.toArgb())
        views.setTextColor(R.id.widget_refresh, style.colors.onSurfaceVariant.toArgb())
        views.setInt(R.id.widget_refresh, "setBackgroundResource", style.buttonRes)
    }

    private fun openPendingIntent(context: Context, tool: String?, requestCode: Int): PendingIntent {
        val intent = if (tool != null) {
            ToolShortcuts.launchIntentFor(context, tool)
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
    val lines: List<String>,
    val action: String,
    val tool: String?,
)

private data class WidgetStyle(
    val colors: PrismColors,
    val cardRes: Int,
    val buttonRes: Int,
)

private fun widgetStyle(context: Context): WidgetStyle {
    val prefs = BoxPrefs(context)
    val night = (context.resources.configuration.uiMode and
        Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    val dark = when (prefs.themeMode) {
        ThemeMode.System -> night
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val palette = PrismPalettes.all[prefs.paletteIndex.coerceIn(0, PrismPalettes.all.lastIndex)]
    val seed = if (prefs.customSeed != 0) Color(prefs.customSeed) else palette.seed
    val colors = PrismSeedColors.of(
        seed = seed,
        dark = dark,
        style = PrismColorStyle.entries[prefs.colorStyle.coerceIn(0, 3)],
        pureBlack = prefs.pureBlack,
    )
    return WidgetStyle(
        colors = colors,
        cardRes = if (dark) R.drawable.widget_bg_dark else R.drawable.widget_bg_light,
        buttonRes = if (dark) R.drawable.widget_button_bg_dark else R.drawable.widget_button_bg_light,
    )
}

private fun statusData(context: Context): List<Pair<String, String>> {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
    val mem = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    val stat = StatFs(Environment.getDataDirectory().path)
    val freeStorage = stat.availableBlocksLong * stat.blockSizeLong
    val battery = context.registerReceiver(
        null,
        IntentFilter(Intent.ACTION_BATTERY_CHANGED),
    )
    val temp = (battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
    val status = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
    val plugged = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    val charging = plugged || status == BatteryManager.BATTERY_STATUS_CHARGING ||
        status == BatteryManager.BATTERY_STATUS_FULL
    return listOf(
        "Root 状态" to "—",
        "活跃槽" to "—",
        "内存" to mem.availMem.formatBytes(),
        "存储" to freeStorage.formatBytes(),
        "电池温度" to String.format(java.util.Locale.US, "%.1f ℃", temp),
        "充电功率" to if (charging) "充电中" else "未充电",
    )
}

private fun cpuBitmap(cores: List<CpuCoreFreq>, colors: PrismColors): Bitmap {
    val width = 720
    val height = 260
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    if (cores.isEmpty()) return bitmap
    val canvas = Canvas(bitmap)
    val topMhz = cores.maxOfOrNull { it.maxMhz } ?: 0
    val fractions = cores.map { core ->
        if (topMhz > 0) (core.mhz.toFloat() / topMhz).coerceIn(0.08f, 1f) else 0.08f
    }
    val coreCount = cores.size.coerceAtLeast(1)
    val barsPerCore = (24 / coreCount).coerceAtLeast(1)
    val totalBars = barsPerCore * coreCount
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val lit = colors.primary.toArgb()
    val dim = colors.primary.copy(alpha = 0.12f).toArgb()
    val midY = height / 2f
    val rows = 13
    val gap = 3f
    val cellH = (midY - gap * (rows + 1)) / rows
    val barW = width.toFloat() / totalBars
    val cellW = (barW - 1f).coerceAtLeast(1f)

    for (i in 0 until totalBars) {
        val fraction = fractions[i / barsPerCore]
        val litRows = (fraction * rows).toInt().coerceIn(1, rows)
        val x = i * barW + (barW - cellW) / 2f
        for (r in 0 until rows) {
            paint.color = if (r < litRows) lit else dim
            val top = midY - gap - (r + 1) * cellH - r * gap
            canvas.drawRect(x, top, x + cellW, top + cellH, paint)
        }
        for (r in 0 until rows) {
            val top = midY + gap + r * (cellH + gap)
            val base = if (r < litRows) lit else dim
            paint.color = base
            paint.alpha = (255 * (0.42f * (1f - r.toFloat() / rows)).coerceIn(0.05f, 0.42f)).toInt()
            canvas.drawRect(x, top, x + cellW, top + cellH, paint)
        }
    }
    paint.alpha = 255
    return bitmap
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
