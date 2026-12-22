package io.github.prism.ui

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

/**
 * A page: page-level fill, a 50 dp bar that content scrolls under (mochi 的 TitleBar 高度),
 * and the content starting right below that bar.
 *
 * The bar is opaque at page level and fades out over 16 dp underneath itself, so a
 * scrolled row leaves rather than cutting against a straight edge — the design never
 * lifts the bar by colour or shadow.
 *
 * [content] gets the top padding to use as its own `contentPadding`; scrolling content
 * keeps that padding so rows travel under the bar.
 */
@Composable
fun PrismScaffold(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    leadingOnClick: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    titleStyle: TextStyle? = null,
    /** 整页背景；不为空时铺满状态栏与标题栏后面，并把系统栏图标切成浅色。 */
    background: Brush? = null,
    /** 标题栏不再画不透明页面底色，让 [background] 透上来。 */
    transparentBar: Boolean = false,
    /** 标题栏 / 状态栏区域使用的配色（深色渐变上通常传白字方案）。 */
    barColors: PrismColors? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    val colors = LocalPrismColors.current
    val page = PrismSurface.Page.colorOf(colors)
    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val contentTop = statusBar + PrismMetrics.pageToolbarHeight + PrismMetrics.appBarContentGap
    // 有整页背景（深色渐变）时系统栏用浅色图标；普通页面跟随主题明暗。
    val hasBackground = background != null
    val view = LocalView.current
    DisposableEffect(view, hasBackground, colors.dark) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.isAppearanceLightStatusBars = !hasBackground && !colors.dark
        controller?.isAppearanceLightNavigationBars = !hasBackground && !colors.dark
        onDispose {}
    }
    Box(
        modifier
            .fillMaxSize()
            .then(if (background != null) Modifier.background(background) else Modifier.background(page)),
    ) {
        CompositionLocalProvider(LocalPrismSurface provides PrismSurface.Page) {
            content(PaddingValues(top = contentTop))
        }
        Column(Modifier.fillMaxWidth().align(Alignment.TopCenter)) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .then(if (transparentBar) Modifier else Modifier.background(page)),
            ) {
                Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                CompositionLocalProvider(LocalPrismColors provides (barColors ?: colors)) {
                    PrismTopBar(
                        title = title,
                        subtitle = subtitle,
                        leading = leading,
                        leadingOnClick = leadingOnClick,
                        actions = actions,
                        titleStyle = titleStyle,
                    )
                }
            }
            if (!transparentBar) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(PrismMetrics.barFade)
                        .background(
                            Brush.verticalGradient(
                                listOf(page.copy(alpha = 0.9f), Color.Transparent),
                            ),
                        ),
                )
            }
        }
    }
}

/** The bar alone: 50 dp, no elevation, no border, the page's own fill behind it. */
@Composable
fun PrismTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    leadingOnClick: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    titleStyle: TextStyle? = null,
) {
    val colors = LocalPrismColors.current
    Row(
        modifier
            .fillMaxWidth()
            .height(PrismMetrics.pageToolbarHeight)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            PrismBarButton(onClick = { leadingOnClick?.invoke() }) { leading() }
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = titleStyle ?: PrismType.PageTitle,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = PrismType.Footnote,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = actions,
        )
    }
}

/** A bar button: 44 × 44, a 24 dp glyph in `onSurface`; pressed it grows like mochi 的栏按钮. */
@Composable
fun PrismBarButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = LocalPrismColors.current
    PrismPressSurface(
        shape = CircleShape,
        modifier = modifier.size(PrismMetrics.barButton),
        delay = false,
        pressScale = 1.08f,
        onClick = onClick,
    ) {
        CompositionLocalProvider(LocalPrismColors provides colors) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
        }
    }
}

/** Fills [content] at an explicit surface level and scopes nested levels to it. */
@Composable
fun PrismSurfaceBox(
    level: PrismSurface,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = LocalPrismColors.current
    Box(modifier.background(level.colorOf(colors))) {
        CompositionLocalProvider(LocalPrismSurface provides level) { content() }
    }
}

/**
 * A search field, mochi 的 SearchBar：36 dp pill, `onSurface` 8% fill, an 18 dp
 * magnifier leading, and an 18 dp circular clear button in a 32 dp slot at its end.
 */
@Composable
fun PrismSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "搜索",
    height: Dp = PrismMetrics.searchField,
    enabled: Boolean = true,
    /** 输入框与占位文字的字形；默认正文，需要更轻时可传 [PrismType.BodyLight]。 */
    textStyle: TextStyle = PrismType.Body,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    /** 显式底色；为空时用 `onSurface` 8%（mochi 的字段填充）。 */
    fill: Color? = null,
) {
    val colors = LocalPrismColors.current
    val fieldFill = fill ?: colors.onSurface.copy(alpha = 0.08f)
    // 放大镜与胶囊左缘的间距随高度收缩：(height − 18) / 2，36 高时是 9。
    val glyphPad = (height - 18.dp) / 2
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(fieldFill)
            .padding(start = glyphPad, end = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PrismGlyphs.Search(color = colors.onSurfaceVariant, size = 18.dp)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = textStyle,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    enabled = enabled,
                    singleLine = true,
                    textStyle = textStyle.copy(color = colors.onSurface),
                    cursorBrush = SolidColor(colors.primary),
                    keyboardOptions = keyboardOptions,
                    keyboardActions = keyboardActions,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (value.isNotEmpty()) {
                // 清除按钮：32 dp 槽位里一枚 18 dp 圆（iOS 的 clear button）。
                Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                    PrismPressSurface(
                        shape = CircleShape,
                        modifier = Modifier.size(18.dp),
                        fill = colors.onSurface.copy(alpha = 0.25f),
                        delay = false,
                        onClick = { onValueChange("") },
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            PrismGlyphs.Close(color = Color.White, size = 10.dp)
                        }
                    }
                }
            }
        }
    }
}
