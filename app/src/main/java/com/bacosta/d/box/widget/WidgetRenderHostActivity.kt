package com.bacosta.d.box.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import com.bacosta.d.box.DashboardWidget

/**
 * 没有悬浮窗权限时用来承载离屏 ComposeView 的临时透明宿主：
 * 窗口只有 1px、不接收触摸、不进最近任务，画完位图立刻 finish。
 */
class WidgetRenderHostActivity : Activity() {

    override fun onDestroy() {
        HomeWidgetRenderer.clearPendingHost(intent?.getIntExtra(EXTRA_ID, AppWidgetManager.INVALID_APPWIDGET_ID) ?: AppWidgetManager.INVALID_APPWIDGET_ID)
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
            setLayout(1, 1)
        }
        val id = intent.getIntExtra(EXTRA_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val w = intent.getIntExtra(EXTRA_W, 0)
        val h = intent.getIntExtra(EXTRA_H, 0)
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID || w <= 0 || h <= 0) {
            HomeWidgetRenderer.clearPendingHost(id)
            finish()
            return
        }
        val card = DashboardWidget.entries.firstOrNull { it.id == intent.getStringExtra(EXTRA_CARD) }
            ?: DashboardWidget.RSS
        val config = HomeWidgetConfig(
            card = card,
            cols = intent.getIntExtra(EXTRA_COLS, 4),
            rows = intent.getIntExtra(EXTRA_ROWS, 2),
            glass = intent.getBooleanExtra(EXTRA_GLASS, true),
            radiusDp = intent.getIntExtra(EXTRA_RADIUS, 24),
        )
        val view: ComposeView = HomeWidgetRenderer.buildComposeViewForHost(this, config, w, h)
        val root = FrameLayout(this)
        root.addView(view, FrameLayout.LayoutParams(w, h))
        setContentView(root)
        val manager = AppWidgetManager.getInstance(this)
        val ctx: Context = applicationContext
        // 等真正 attach 到窗口、拿到 WindowRecomposer 之后再开始 measure / draw
        root.viewTreeObserver.addOnWindowAttachListener(object : android.view.ViewTreeObserver.OnWindowAttachListener {
            override fun onWindowAttached() {
                root.viewTreeObserver.removeOnWindowAttachListener(this)
                root.post {
                    runCatching {
                        HomeWidgetRenderer.renderInto(view, manager, ctx, id, config, w, h) {
                            HomeWidgetRenderer.clearPendingHost(id)
                            runCatching { finish() }
                        }
                    }.onFailure { e ->
                        android.util.Log.e("HomeWidget", "host render failed", e)
                        HomeWidgetRenderer.clearPendingHost(id)
                        runCatching { finish() }
                    }
                }
            }
            override fun onWindowDetached() = Unit
        })
        // 保险：3 秒内没画完也强制结束，避免透明宿主滞留
        root.postDelayed({
            if (!isFinishing) {
                android.util.Log.w("HomeWidget", "host activity timeout")
                HomeWidgetRenderer.clearPendingHost(id)
                runCatching { finish() }
            }
        }, 3000)
    }

    companion object {
        const val EXTRA_ID = "id"
        const val EXTRA_W = "w"
        const val EXTRA_H = "h"
        const val EXTRA_CARD = "card"
        const val EXTRA_COLS = "cols"
        const val EXTRA_ROWS = "rows"
        const val EXTRA_GLASS = "glass"
        const val EXTRA_RADIUS = "radius"
    }
}
