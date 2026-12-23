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
        ids.forEach {
            HomeWidgetStore.delete(context, it)
            runCatching { java.io.File(java.io.File(context.applicationContext.filesDir, "widget-cache"), "widget_$it.png").delete() }
        }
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
    private fun cacheFile(context: Context, id: Int): java.io.File {
        val dir = java.io.File(context.applicationContext.filesDir, "widget-cache").apply { mkdirs() }
        return java.io.File(dir, "widget_$id.png")
    }

    /** 用缓存位图更新小部件；缓存不存在返回 false。 */
    fun applyCached(context: Context, manager: AppWidgetManager, id: Int): Boolean {
        val file = cacheFile(context, id)
        if (!file.isFile) return false
        return runCatching {
            val bitmap = android.graphics.BitmapFactory.decodeFile(file.absolutePath) ?: return false
            val config = HomeWidgetStore.load(context, id)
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
        // 启动器给的是 dp；取不到就按配置的列 / 行换算（1 列≈70dp，1 行≈56dp）
        val wDp = (if (minW > 0) minW else maxW).takeIf { it > 0 } ?: (config.cols * 70)
        val hDp = (if (minH > 0) minH else maxH).takeIf { it > 0 } ?: (config.rows * 56)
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
