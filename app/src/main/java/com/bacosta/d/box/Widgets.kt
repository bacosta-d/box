package com.bacosta.d.box

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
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
import androidx.compose.runtime.compositionLocalOf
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

/** 面板页是否显示卡片名称；只在面板页的 CompositionLocalProvider 内为 true。 */
val LocalShowCardNames = compositionLocalOf { false }

/** 仪表盘卡片：图标 + 标题（受「显示卡片名称」开关控制），然后自由内容。 */
@Composable
fun DashboardCard(
    title: String,
    icon: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(20.dp),
    /** 内容是否贴边铺满整张卡片（图片卡用）：此时标题自带内边距，内容不再留白。 */
    fullBleed: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalPrismColors.current
    val showName = LocalShowCardNames.current
    PrismCard(
        modifier = modifier,
        padding = if (fullBleed) PaddingValues(0.dp) else padding,
        radius = PrismCorners.md,
    ) {
        if (showName) {
            Row(
                modifier = if (fullBleed) {
                    Modifier.padding(start = 18.dp, end = 18.dp, top = 18.dp)
                } else {
                    Modifier
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                icon()
                Spacer(Modifier.width(10.dp))
                Text(text = title, style = PrismType.Headline, color = colors.onSurface)
            }
            Spacer(Modifier.height(14.dp))
        }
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
            .clip(squircle(PrismCorners.lg))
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
                style = PrismType.Caption2,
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
            style = PrismType.Caption2,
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
    Toast.makeText(context, "已复制$label", Toast.LENGTH_SHORT).show()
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

/** 无背景 toast：一段文字浮在悬浮底栏上方，颜色与普通正文一致。 */
private fun showToast(context: Context, text: String) {
    val density = context.resources.displayMetrics.density
    val view = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
        setTextColor(themeOnSurfaceColor(context))
        // 去系统默认底色
        background = null
        typeface = Typeface.DEFAULT
        setPadding(0, 0, 0, 0)
    }
    Toast(context).apply {
        this.view = view
        duration = Toast.LENGTH_SHORT
        // 抬到悬浮底栏（底部约 108dp）之上
        setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 0, (124 * density).toInt())
        show()
    }
}

/** 按当前设置算出主题的正文色（onSurface），供非 Compose 场景使用。 */
private fun themeOnSurfaceColor(context: Context): Int {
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
    val colors = if (seed != null) {
        PrismSeedColors.of(seed, dark, style, prefs.pureBlack)
    } else {
        PrismSeedColors.of(palette.seed, dark, style, prefs.pureBlack)
    }
    return colors.onSurface.toArgb()
}
