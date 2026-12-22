package com.bacosta.d.box

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.prism.ui.LocalPrismColors
import io.github.prism.ui.LocalPrismSurface
import io.github.prism.ui.PrismColorStyle
import io.github.prism.ui.PrismCard
import io.github.prism.ui.PrismCorners
import io.github.prism.ui.PrismPalettes
import io.github.prism.ui.PrismSeedColors
import io.github.prism.ui.PrismType
import io.github.prism.ui.squircle

/** 页面内容底部留出浮动 Dock 的高度。 */
fun withDockBottom(padding: PaddingValues): PaddingValues =
    PaddingValues(top = padding.calculateTopPadding(), bottom = 108.dp)

/** 状态词：颜色只落在文字和小底色上，不整块铺主色。 */
@Composable
fun StatusPill(text: String, tint: Color, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(tint))
        Spacer(Modifier.width(6.dp))
        Text(text = text, style = PrismType.FootnoteEmphasized, color = tint, maxLines = 1)
    }
}

/** 仪表盘卡片：只有内容，不显示标题行。 */
@Composable
fun DashboardCard(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(20.dp),
    /** 内容是否贴边铺满整张卡片（图片卡用）：此时内容不再留白。 */
    fullBleed: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    PrismCard(
        modifier = modifier,
        padding = if (fullBleed) PaddingValues(0.dp) else padding,
        radius = PrismCorners.card,
    ) {
        content()
    }
}

/** 卡片里的小数据块，取「卡片下一层」的填充。 */
@Composable
fun StatBlock(
    title: String,
    value: String,
    modifier: Modifier = Modifier,
    caption: String? = null,
    fraction: Float? = null,
) {
    val colors = LocalPrismColors.current
    val fill = LocalPrismSurface.current.next.colorOf(colors)
    Column(
        modifier
            // 卡片内数据块：mochi 的内层 12dp 连续圆角。
            .clip(squircle(PrismCorners.md))
            .background(fill)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(text = title, style = PrismType.Footnote, color = colors.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Text(
            text = value,
            style = PrismType.Headline,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (caption != null) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = caption,
                style = PrismType.Caption1,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (fraction != null) {
            Spacer(Modifier.height(10.dp))
            Meter(fraction.coerceIn(0f, 1f))
        }
    }
}

/** 单值进度条：实现与配色统一在 prism 里（[io.github.prism.ui.PrismMeter]）。 */
@Composable
fun Meter(fraction: Float, height: Int = 6) {
    io.github.prism.ui.PrismMeter(fraction = fraction, height = height.dp)
}

/** 标签在上、值在下的两列数据。 */
@Composable
fun KeyValue(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    /** 内容在分配的列宽内水平居中（状态卡的三列概览用），默认左对齐。 */
    centered: Boolean = false,
) {
    val colors = LocalPrismColors.current
    Column(
        modifier,
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Text(
            text = label,
            style = PrismType.Caption1,
            color = colors.onSurfaceVariant,
            textAlign = if (centered) TextAlign.Center else null,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = PrismType.FootnoteEmphasized,
            color = colors.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = if (centered) TextAlign.Center else null,
        )
    }
}

/** 卡片内的一行：左标签、右数值。 */
@Composable
fun MetricLine(label: String, value: String, modifier: Modifier = Modifier) {
    val colors = LocalPrismColors.current
    Row(
        modifier.fillMaxWidth().padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, style = PrismType.Footnote, color = colors.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = PrismType.FootnoteEmphasized,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

fun copyText(context: Context, text: String, label: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    toast(context, "已复制$label")
}

fun toast(context: Context, text: String) {
    // 后台线程（如 applyRule 的 IO 协程）直接 toast 会崩，切回主线程
    if (Looper.myLooper() == Looper.getMainLooper()) {
        showToast(context, text)
    } else {
        Handler(Looper.getMainLooper()).post {
            showToast(context.applicationContext, text)
        }
    }
}

/**
 * 悬浮 toast：圆角胶囊底色 + 正文，位置在悬浮 Dock 上方 10dp。
 *
 * 底部偏移 = 导航栏高度 + Dock 下边距(21dp) + Dock 高度(62dp) + 10dp；
 * 系统 toast 在底部重力下的 y 偏移是相对底部的向上位移。
 */
private fun showToast(context: Context, text: String) {
    val density = context.resources.displayMetrics.density
    val navBar = runCatching {
        val res = context.resources
        val id = res.getIdentifier("navigation_bar_height", "dimen", "android")
        if (id > 0) res.getDimensionPixelSize(id) else 0
    }.getOrDefault(0)
    val bg = GradientDrawable().apply {
        setColor(themeFloatingColor(context))
        cornerRadius = 20f * density
        setStroke((1f * density).toInt().coerceAtLeast(1), themeStrokeColor(context))
    }
    val view = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
        setTextColor(themeOnSurfaceColor(context))
        background = bg
        elevation = 6f * density
        typeface = Typeface.DEFAULT
        val padH = (14f * density).toInt()
        val padV = (8f * density).toInt()
        setPadding(padH, padV, padH, padV)
        maxLines = 3
    }
    val offset = (navBar + (21 + 62 + 10) * density).toInt()
    Toast(context).apply {
        this.view = view
        duration = Toast.LENGTH_SHORT
        setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 0, offset)
        show()
    }
}

/** 按当前主题取浮层底色（与 prism 的 floating 表面一致），供非 Compose 场景使用。 */
private fun themeFloatingColor(context: Context): Int {
    val colors = themeColors(context)
    return (if (colors.dark) colors.surfaceContainerHigh else colors.surfaceBright).toArgb()
}

/** 按当前主题取描边色（onSurface 14%），供非 Compose 场景使用。 */
private fun themeStrokeColor(context: Context): Int =
    themeColors(context).onSurface.copy(alpha = 0.14f).toArgb()

/** 按当前设置算出主题的正文色（onSurface），供非 Compose 场景使用。 */
private fun themeOnSurfaceColor(context: Context): Int {
    return themeColors(context).onSurface.toArgb()
}

/** 按当前设置算出主题配色，供非 Compose 场景使用。 */
private fun themeColors(context: Context): io.github.prism.ui.PrismColors {
    val prefs = BoxPrefs(context)
    val systemDark = (context.resources.configuration.uiMode and
        Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    val dark = when (prefs.themeMode) {
        ThemeMode.System -> systemDark
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val palette = PrismPalettes.all[prefs.paletteIndex.coerceIn(0, PrismPalettes.all.lastIndex)]
    val style = PrismColorStyle.entries[prefs.colorStyle.coerceIn(0, PrismColorStyle.entries.lastIndex)]
    val seed = prefs.customSeed.takeIf { it != 0 }?.let { androidx.compose.ui.graphics.Color(it) }
    return if (seed != null) {
        PrismSeedColors.of(seed, dark, style, prefs.pureBlack)
    } else {
        PrismSeedColors.of(palette.seed, dark, style, prefs.pureBlack)
    }
}
