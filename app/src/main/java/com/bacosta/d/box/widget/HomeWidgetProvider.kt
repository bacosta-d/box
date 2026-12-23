package com.bacosta.d.box.widget

import android.app.PendingIntent
import android.content.BroadcastReceiver.PendingResult
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import com.bacosta.d.box.BoxPrefs
import com.bacosta.d.box.DashboardWidget
import com.bacosta.d.box.MainActivity
import com.bacosta.d.box.R
import com.bacosta.d.box.ThemeMode
import io.github.prism.ui.PrismColorStyle
import io.github.prism.ui.PrismPalettes
import io.github.prism.ui.PrismTheme
import io.github.prism.ui.isSystemInDarkThemeCompat
import androidx.compose.ui.graphics.Color

/**
 * 桌面小部件入口（4×2 起的液态玻璃卡片）。
 *
 * 桌面宿主只能放 RemoteViews 或列表，不能直接承载任意 Compose 视图；
 * 这里用「隐藏的 ComposeView 渲染成位图 → ImageView RemoteViews」的方式，
 * 保证小部件和面板页卡片是同一套 prism 组件与主题。
 *
 * 操作：
 * - 点击整张卡片 → 打开工具箱对应工具；
 * - 卡片右上角按钮 → 打开 [HomeWidgetConfigActivity] 重新选择内容 / 尺寸 / 样式；
 * - 媒体 / 剪贴板类卡片带独立按钮（上一首 / 播放 / 下一首 / 复制）。
 */
class HomeWidgetProvider : AppWidgetProvider() {

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        // 启动器绑定第一个小部件时：若配置页是通过工具页「新建」保存的预设，套用到新 id 上
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, HomeWidgetProvider::class.java))
        ids.forEach { id -> applyPresetIfAny(context, id) }
        // 首次添加时部分启动器只发 onEnabled 不立刻发 onUpdate，这里补一次渲染
        ids.forEach { id -> HomeWidgetRenderer.render(context, manager, id) }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { id ->
            applyPresetIfAny(context, id)
            // 先用上次渲染好的缓存位图立即下发（远程进程也能直接读，不依赖主进程存活），
            // 再异步重新渲染最新内容，避免添加瞬间空白、也避免渲染失败时永久空白。
            HomeWidgetRenderer.applyCached(context, manager, id)
            HomeWidgetRenderer.render(context, manager, id)
        }
    }

    private fun applyPresetIfAny(context: Context, id: Int) {
        val prefs = context.applicationContext.getSharedPreferences("box_widgets", Context.MODE_PRIVATE)
        if (!prefs.contains("widget_${com.bacosta.d.box.HomeWidgetConfigActivity.PRESET_ID}")) return
        // 预设只是「这次新建」用的模板：目标 id 已有自己的配置时不覆盖；
        // 预设保留，方便连续添加多个小部件时都能套用。
        if (prefs.contains("widget_$id")) return
        val preset = HomeWidgetStore.load(context, com.bacosta.d.box.HomeWidgetConfigActivity.PRESET_ID)
        HomeWidgetStore.save(context, id, preset)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: android.os.Bundle,
    ) {
        HomeWidgetRenderer.render(context, manager, appWidgetId)
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        ids.forEach { HomeWidgetStore.delete(context, it) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        try {
            handleReceive(context, intent)
        } catch (e: Throwable) {
            android.util.Log.e("HomeWidget", "onReceive failed: ${intent.action}", e)
        }
    }

    private fun handleReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_PREV -> dispatchMedia(context, intent, "prev", goAsync())
            ACTION_PLAY -> dispatchMedia(context, intent, "play", goAsync())
            ACTION_NEXT -> dispatchMedia(context, intent, "next", goAsync())
            ACTION_COPY -> dispatchCopy(context, intent)
            ACTION_RENDER_DONE -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    HomeWidgetRenderer.applyCached(context, AppWidgetManager.getInstance(context), id)
                }
            }
            ACTION_OPEN, ACTION_OPEN_TOOL -> openApp(context, intent)
            ACTION_CONFIG -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    val i = Intent(context, com.bacosta.d.box.HomeWidgetConfigActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                    }
                    context.startActivity(i)
                }
            }
            else -> {
                super.onReceive(context, intent)
                return
            }
        }
        // 自己处理过的广播直接返回，不再交给 AppWidgetProvider 默认分支
    }

    companion object {
        const val ACTION_OPEN = "com.bacosta.d.box.widget.OPEN"
        const val ACTION_OPEN_TOOL = "com.bacosta.d.box.widget.OPEN_TOOL"
        const val ACTION_CONFIG = "com.bacosta.d.box.widget.CONFIG"
        const val ACTION_PREV = "com.bacosta.d.box.widget.PREV"
        const val ACTION_PLAY = "com.bacosta.d.box.widget.PLAY"
        const val ACTION_NEXT = "com.bacosta.d.box.widget.NEXT"
        const val ACTION_COPY = "com.bacosta.d.box.widget.COPY"

        /** 渲染完成的位图落盘后发出的广播：通知已放置的小部件更新。 */
        const val ACTION_RENDER_DONE = "com.bacosta.d.box.widget.RENDER_DONE"

        /** 整张卡片点开时进入的工具名（工具箱里按标题打开）；null 表示只打开面板页。 */
        fun toolOf(card: DashboardWidget): String? = when (card) {
            DashboardWidget.STATUS, DashboardWidget.CPU -> null
            DashboardWidget.PARSE -> null
            DashboardWidget.FAVORITES -> null
            DashboardWidget.BING -> "壁纸图库"
            DashboardWidget.MUSIC -> "音乐"
            DashboardWidget.RSS -> "rss订阅"
            DashboardWidget.NOTES -> "Markdown 笔记"
            DashboardWidget.CLIP -> "剪贴板与文本"
            DashboardWidget.PRIVACY -> "权限与 AppOps"
            DashboardWidget.AUTOMATION -> "自动化规则"
        }

        private fun openApp(context: Context, intent: Intent) {
            val card = intent.getStringExtra(EXTRA_CARD)?.let { DashboardWidget.fromId(it) }
            val target = toolOf(card ?: DashboardWidget.STATUS)
            val i = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                if (target != null) {
                    putExtra(EXTRA_OPEN_TOOL, target)
                } else {
                    putExtra(EXTRA_OPEN_TOOL, "")
                    putExtra(EXTRA_OPEN_PARSE, card == DashboardWidget.PARSE)
                }
            }
            context.startActivity(i)
        }

        private fun dispatchMedia(
            context: Context,
            intent: Intent,
            op: String,
            pending: PendingResult,
        ) {
            Thread {
                try {
                    com.bacosta.d.box.widget.HomeWidgetActions.media(context, op)
                } catch (_: Throwable) {
                } finally {
                    pending.finish()
                }
            }.start()
        }

        private fun dispatchCopy(context: Context, intent: Intent) {
            val text = intent.getStringExtra(EXTRA_TEXT).orEmpty()
            if (text.isNotEmpty()) {
                runCatching {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                    cm?.setPrimaryClip(android.content.ClipData.newPlainText("box", text))
                }
            }
        }

        const val EXTRA_CARD = "card"
        const val EXTRA_TEXT = "text"
        const val EXTRA_OPEN_TOOL = "open_tool"
        const val EXTRA_OPEN_PARSE = "open_parse"
    }
}

object HomeWidgetRenderer {

    fun render(context: Context, manager: AppWidgetManager, id: Int) {
        val config = HomeWidgetStore.load(context, id)
        val size = measureSize(context, manager, id, config)
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            scheduleRender(context, manager, id, config, size.first, size.second)
        } else {
            // ComposeView 必须在主线程创建与组合
            main.post { scheduleRender(context, manager, id, config, size.first, size.second) }
        }
    }

    /**
     * 离屏渲染小部件位图：交给 [WidgetRenderHostActivity] 这个透明 1px 宿主完成。
     *
     * ComposeView 必须挂到带 LifecycleOwner 的窗口上才能拿到 WindowRecomposer
     * （Compose 1.12 否则会抛 IllegalStateException: Cannot locate windowRecomposer
     * 或 ViewTreeLifecycleOwner not found），宿主 Activity 天然满足这些条件。
     */
    private fun scheduleRender(
        context: Context,
        manager: AppWidgetManager,
        id: Int,
        config: HomeWidgetConfig,
        w: Int,
        h: Int,
    ) {
        // 悬浮窗在 MIUI 默认没有权限，浮层方案走不通；统一用临时透明 Activity 当宿主：
        // 它自带完整的 LifecycleOwner / SavedStateRegistryOwner / WindowRecomposer，
        // 也不受后台启动 Activity 限制（启动器回调属于前台可见状态）。
        renderWithHostActivity(context.applicationContext, manager, id, config, w, h)
    }

    private val pendingHostIds = java.util.Collections.synchronizedSet(mutableSetOf<Int>())

    private fun renderWithHostActivity(
        app: Context,
        manager: AppWidgetManager,
        id: Int,
        config: HomeWidgetConfig,
        w: Int,
        h: Int,
    ) {
        if (!pendingHostIds.add(id)) return
        val intent = Intent(app, WidgetRenderHostActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION or
                    Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS or
                    Intent.FLAG_ACTIVITY_MULTIPLE_TASK,
            )
            putExtra(WidgetRenderHostActivity.EXTRA_ID, id)
            putExtra(WidgetRenderHostActivity.EXTRA_W, w)
            putExtra(WidgetRenderHostActivity.EXTRA_H, h)
            putExtra(WidgetRenderHostActivity.EXTRA_CARD, config.card.id)
            putExtra(WidgetRenderHostActivity.EXTRA_COLS, config.cols)
            putExtra(WidgetRenderHostActivity.EXTRA_ROWS, config.rows)
            putExtra(WidgetRenderHostActivity.EXTRA_GLASS, config.glass)
            putExtra(WidgetRenderHostActivity.EXTRA_RADIUS, config.radiusDp)
        }
        runCatching { app.startActivity(intent) }.onFailure { e ->
            pendingHostIds.remove(id)
            android.util.Log.e("HomeWidget", "host activity failed", e)
        }
    }

    internal fun clearPendingHost(id: Int) {
        pendingHostIds.remove(id)
    }

    /** 小部件位图缓存文件：放应用 files 目录，桌面远程进程（同一 uid）可直接读。 */
    private fun cacheFile(context: Context, id: Int, config: HomeWidgetConfig? = null): java.io.File {
        val dir = java.io.File(context.applicationContext.filesDir, "widget-cache").apply { mkdirs() }
        val cfg = config ?: HomeWidgetStore.load(context, id)
        // 文件名带配置指纹：改了卡片 / 尺寸 / 样式后旧缓存自动失效，不会显示上一次的图
        val sig = "${cfg.card.id}_${cfg.cols}x${cfg.rows}_${if (cfg.glass) "g" else "s"}_${cfg.radiusDp}"
        return java.io.File(dir, "widget_${id}_$sig.png")
    }

    /** 用缓存位图更新小部件；缓存不存在返回 false。 */
    fun applyCached(context: Context, manager: AppWidgetManager, id: Int): Boolean {
        val config = HomeWidgetStore.load(context, id)
        val file = cacheFile(context, id, config)
        if (!file.isFile) return false
        return runCatching {
            val bitmap = android.graphics.BitmapFactory.decodeFile(file.absolutePath) ?: return false
            manager.updateAppWidget(id, buildViews(context, id, config, bitmap))
            true
        }.getOrDefault(false)
    }

    internal fun renderInto(view: ComposeView, manager: AppWidgetManager, context: Context, id: Int, config: HomeWidgetConfig, w: Int, h: Int, onDone: () -> Unit) {
        val widthSpec = View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.TRANSPARENT)
        var attempts = 0
        val frameCallback = object : android.view.Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                runCatching {
                    view.measure(widthSpec, heightSpec)
                    view.layout(0, 0, w, h)
                }
                if (view.childCount > 0 || attempts >= 2) {
                    runCatching {
                        bitmap.eraseColor(android.graphics.Color.TRANSPARENT)
                        view.draw(android.graphics.Canvas(bitmap))
                    }.onFailure { e -> android.util.Log.e("HomeWidget", "compose draw failed", e) }
                    // 组合没画出任何像素（内容为空 / 组合还没跑完）时，用矢量占位兜底，
                    // 至少保证桌面上不是一片空白，同时保留卡片配色与标题。
                    if (bitmap.isBlank()) {
                        runCatching { drawFallback(context, config, w, h, bitmap) }
                            .onFailure { e -> android.util.Log.e("HomeWidget", "fallback draw failed", e) }
                    }
                    runCatching {
                        // 先落盘缓存（远程进程可直接读），再本地更新 + 通知其他进程
                        runCatching {
                            java.io.FileOutputStream(cacheFile(context, id)).use { out ->
                                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
                            }
                        }
                        manager.updateAppWidget(id, buildViews(context, id, config, bitmap))
                        runCatching {
                            context.sendBroadcast(
                                Intent(context, HomeWidgetProvider::class.java).apply {
                                    action = HomeWidgetProvider.ACTION_RENDER_DONE
                                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                                },
                            )
                        }
                    }.onFailure { e -> android.util.Log.e("HomeWidget", "render failed", e) }
                    onDone()
                } else {
                    attempts++
                    android.view.Choreographer.getInstance().postFrameCallback(this)
                }
            }
        }
        android.view.Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    internal fun buildComposeViewForHost(context: Context, config: HomeWidgetConfig, w: Int, h: Int): ComposeView =
        buildComposeView(context, config, w, h)

    /**
     * 小部件在桌面上的实际尺寸（像素）。
     * 配置里写了 cols/rows（4×2 等）时按它换算；启动器给的实际格子更大/更小时，
     * 优先尊重桌面真实尺寸（用户长按拖动改大小时能自适应）。
     */
    private fun measureSize(
        context: Context,
        manager: AppWidgetManager,
        id: Int,
        config: HomeWidgetConfig,
    ): Pair<Int, Int> {
        val opts = runCatching { manager.getAppWidgetOptions(id) }.getOrNull()
        val minW = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
        val minH = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) ?: 0
        val maxW = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0) ?: 0
        val maxH = opts?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0) ?: 0
        val density = context.resources.displayMetrics.density
        // 按用户在配置页选的列 / 行换算（1 列≈70dp，1 行≈56dp）。
        // 启动器 options 只作日志参考：部分启动器（如 MIUI）给的最小/最大尺寸不准，
        // 用它覆盖会让「设置 4×2」被渲染成 5×3 的布局比例。
        val wDp = (config.cols * 70).toFloat()
        val hDp = (config.rows * 56).toFloat()
        if (minW > 0 || minH > 0) {
            android.util.Log.d(
                "HomeWidget",
                "measureSize id=$id config=${config.cols}x${config.rows} launcher=${minW}x${minH}/${maxW}x${maxH}",
            )
        }
        return (wDp * density).toInt().coerceAtLeast(1) to (hDp * density).toInt().coerceAtLeast(1)
    }

    /** 按当前主题构建离屏 ComposeView（卡片内容就是面板页卡片本身）。 */
    private fun buildComposeView(
        context: Context,
        config: HomeWidgetConfig,
        w: Int,
        h: Int,
    ): ComposeView {
        val prefs = BoxPrefs(context)
        val dark = when (prefs.themeMode) {
            ThemeMode.System -> isDark(context)
            ThemeMode.Light -> false
            ThemeMode.Dark -> true
        }
        val palette = PrismPalettes.all[prefs.paletteIndex.coerceIn(0, PrismPalettes.all.lastIndex)]
        val seed = prefs.customSeed.takeIf { it != 0 }?.let { Color(it) }
        val style = PrismColorStyle.entries[prefs.colorStyle.coerceIn(0, PrismColorStyle.entries.lastIndex)]
        val view = ComposeView(context)
        view.setContent {
            PrismTheme(
                palette = palette,
                dark = dark,
                pureBlack = prefs.pureBlack,
                seed = seed,
                style = style,
            ) {
                WidgetCardContent(
                    config = config,
                    widthPx = w,
                    heightPx = h,
                )
            }
        }
        return view
    }

    /** 位图是否完全透明（没画出内容）。 */
    private fun Bitmap.isBlank(): Boolean {
        // 只抽样中心与四角附近，避免大位图全量扫描
        val pts = listOf(
            width / 2 to height / 2,
            width / 4 to height / 4,
            width * 3 / 4 to height * 3 / 4,
            width / 2 to height / 4,
            width / 2 to height * 3 / 4,
        )
        return pts.all { (x, y) -> getPixel(x.coerceIn(0, width - 1), y.coerceIn(0, height - 1)) ushr 24 == 0 }
    }

    /**
     * 矢量兜底：直接按主题给卡片画渐变底 + 标题 + 圆角，不依赖 Compose 组合，
     * 保证小部件位图一定有可读内容。
     */
    private fun drawFallback(
        context: Context,
        config: HomeWidgetConfig,
        w: Int,
        h: Int,
        bitmap: Bitmap,
    ) {
        val canvas = android.graphics.Canvas(bitmap)
        canvas.drawColor(android.graphics.Color.TRANSPARENT)
        val prefs = BoxPrefs(context)
        val dark = when (prefs.themeMode) {
            ThemeMode.System -> isDark(context)
            ThemeMode.Light -> false
            ThemeMode.Dark -> true
        }
        val seedArgb = when (config.card) {
            DashboardWidget.STATUS -> 0xFF5B8DEF.toInt()
            DashboardWidget.CPU -> 0xFFE8663C.toInt()
            DashboardWidget.PARSE -> 0xFF8A55D6.toInt()
            DashboardWidget.FAVORITES -> 0xFFE8A23C.toInt()
            DashboardWidget.BING -> 0xFF2C9C74.toInt()
            DashboardWidget.MUSIC -> 0xFFE0457B.toInt()
            DashboardWidget.RSS -> 0xFFE86A2C.toInt()
            DashboardWidget.NOTES -> 0xFF2C9C74.toInt()
            DashboardWidget.CLIP -> 0xFF3578E5.toInt()
            DashboardWidget.PRIVACY -> 0xFF6857D9.toInt()
            DashboardWidget.AUTOMATION -> 0xFF8A55D6.toInt()
        }
        val colors = intArrayOf(
            0xFF18171D.toInt(),
            blend(seedArgb, 0xFF18171D.toInt(), if (dark) 0.72f else 0.62f),
            seedArgb,
        )
        val radius = config.radiusDp * context.resources.displayMetrics.density
        val rect = android.graphics.RectF(0f, 0f, w.toFloat(), h.toFloat())
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        if (config.glass) {
            // 玻璃模式：半透明底 + 亮边
            paint.color = if (dark) 0xB818171D.toInt() else 0xD1FFFFFF.toInt()
            canvas.drawRoundRect(rect, radius, radius, paint)
            paint.style = android.graphics.Paint.Style.STROKE
            paint.strokeWidth = context.resources.displayMetrics.density
            paint.color = if (dark) 0x29FFFFFF else 0x6BFFFFFF
            canvas.drawRoundRect(rect, radius, radius, paint)
            paint.style = android.graphics.Paint.Style.FILL
        } else {
            paint.shader = android.graphics.LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(), colors, null, android.graphics.Shader.TileMode.CLAMP,
            )
            canvas.drawRoundRect(rect, radius, radius, paint)
        }
        // 标题
        val density = context.resources.displayMetrics.density
        paint.shader = null
        paint.color = if (config.glass && !dark) 0xFF1C1B1F.toInt() else android.graphics.Color.WHITE
        paint.textSize = 16f * density
        paint.isFakeBoldText = true
        paint.textAlign = android.graphics.Paint.Align.LEFT
        val pad = 16f * density
        val baseline = h / 2f - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText(config.card.title, pad, baseline, paint)
        paint.isFakeBoldText = false
        paint.textSize = 12f * density
        paint.color = if (config.glass && !dark) 0x991C1B1F.toInt() else 0xC7FFFFFF.toInt()
        canvas.drawText("点按打开 · 右上角编辑", pad, baseline + 20f * density, paint)
    }

    private fun blend(fg: Int, bg: Int, alpha: Float): Int {
        val a = alpha.coerceIn(0f, 1f)
        val r = (android.graphics.Color.red(fg) * a + android.graphics.Color.red(bg) * (1 - a)).toInt()
        val g = (android.graphics.Color.green(fg) * a + android.graphics.Color.green(bg) * (1 - a)).toInt()
        val b = (android.graphics.Color.blue(fg) * a + android.graphics.Color.blue(bg) * (1 - a)).toInt()
        return android.graphics.Color.rgb(r, g, b)
    }

    private fun isDark(context: Context): Boolean =
        (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

    private fun buildViews(
        context: Context,
        id: Int,
        config: HomeWidgetConfig,
        bitmap: Bitmap,
        views: RemoteViews = RemoteViews(context.packageName, R.layout.home_widget),
    ): RemoteViews {
        views.setImageViewBitmap(R.id.widget_image, bitmap)

        val openIntent = Intent(context, HomeWidgetProvider::class.java).apply {
            action = HomeWidgetProvider.ACTION_OPEN
            putExtra(HomeWidgetProvider.EXTRA_CARD, config.card.id)
            data = android.net.Uri.parse("boxwidget://open/$id")
        }
        views.setOnClickPendingIntent(
            R.id.widget_image,
            PendingIntent.getBroadcast(
                context,
                id,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        )

        // 编辑角标不画在卡片上（不遮挡内容），保留右上角一小块透明区域用于打开配置
        val configIntent = Intent(context, HomeWidgetProvider::class.java).apply {
            action = HomeWidgetProvider.ACTION_CONFIG
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            data = android.net.Uri.parse("boxwidget://config/$id")
        }
        views.setOnClickPendingIntent(
            R.id.widget_edit,
            PendingIntent.getBroadcast(
                context,
                id + 1000,
                configIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        )

        // 媒体卡片的三个控制按钮
        val showControls = config.card == DashboardWidget.MUSIC
        val controlIds = listOf(R.id.widget_prev, R.id.widget_play, R.id.widget_next)
        controlIds.forEach { viewId ->
            views.setViewVisibility(viewId, if (showControls) View.VISIBLE else View.GONE)
        }
        if (showControls) {
            val prev = Intent(context, HomeWidgetProvider::class.java).apply {
                action = HomeWidgetProvider.ACTION_PREV
                data = android.net.Uri.parse("boxwidget://prev/$id")
            }
            val play = Intent(context, HomeWidgetProvider::class.java).apply {
                action = HomeWidgetProvider.ACTION_PLAY
                data = android.net.Uri.parse("boxwidget://play/$id")
            }
            val next = Intent(context, HomeWidgetProvider::class.java).apply {
                action = HomeWidgetProvider.ACTION_NEXT
                data = android.net.Uri.parse("boxwidget://next/$id")
            }
            views.setOnClickPendingIntent(
                R.id.widget_prev,
                PendingIntent.getBroadcast(context, id + 2000, prev, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
            )
            views.setOnClickPendingIntent(
                R.id.widget_play,
                PendingIntent.getBroadcast(context, id + 3000, play, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
            )
            views.setOnClickPendingIntent(
                R.id.widget_next,
                PendingIntent.getBroadcast(context, id + 4000, next, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
            )
        }
        return views
    }
}

/** 后台执行小部件按钮对应的播放器 / 剪贴板动作。 */
object HomeWidgetActions {
    fun media(context: Context, op: String) {
        com.bacosta.d.box.music.MusicPlayer.init(context)
        com.bacosta.d.box.podcast.PodcastPlayer.init(context)
        com.bacosta.d.box.radio.RadioPlayer.init(context)
        when (op) {
            "play" -> com.bacosta.d.box.AppPlayer.togglePlayPause()
            "next" -> com.bacosta.d.box.AppPlayer.next()
            "prev" -> com.bacosta.d.box.AppPlayer.previous()
        }
    }
}
