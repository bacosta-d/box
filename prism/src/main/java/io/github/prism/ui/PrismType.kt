package io.github.prism.ui

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.unit.sp
import ui.feice.mochi.theme.MochiTextStyles

/**
 * Apple's iOS Dynamic Type scale at its default size, one dp per point, plus the two
 * steps prism adds: [Display] for a dashboard figure and [PageTitle] for an app bar.
 *
 * 取值按 mochi-compose（github.com/feice11/mochi-compose，Apache-2.0）的
 * `MochiTextStyles` 对齐回 iOS 原始刻度：largeTitle 34/41 Bold、navTitle 17/22 SemiBold、
 * body 17/22 Regular、subhead 15/20、footnote 13/18、caption1 12/16、caption2 11/13。
 *
 * Rules that hold everywhere (`prism_ui/lib/typography.dart`):
 *  - `letterSpacing` is always 0;
 *  - `lineHeight` is the leading the scale gives, not a multiple of the size;
 *  - a size below 20 takes the body font, 20 and up the display font;
 *  - never a bare `fontSize` or `fontWeight` at a call site, always one of these.
 *
 * 字重只用 iOS 的三级：正文 / 说明 Regular，强调（emphasized）Medium，
 * 标题 / 顶栏 / 分组标题 SemiBold，大标题 Bold——不再回避 SemiBold / Bold，
 * 和 mochi 的 iOS 排版保持一致；中文在 13~17sp 的 SemiBold 不会糊成一团。
 */
object PrismType {
    private val CenterLineHeightStyle =
        LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

    val Display = style(34, 41, FontWeight.Bold, motion = TextMotion.Animated)
    val LargeTitle = style(34, 41, FontWeight.Bold, motion = TextMotion.Animated)
    val Title1 = style(28, 34, FontWeight.Bold)
    val PageTitle = style(17, 22, FontWeight.SemiBold)
    val Title2 = style(22, 28, FontWeight.SemiBold)
    val Title3 = style(20, 25, FontWeight.SemiBold)
    val Headline = style(17, 22, FontWeight.SemiBold)
    val Body = style(17, 22)
    val BodyLight = style(17, 22, FontWeight.Normal)
    val Callout = style(16, 21)
    val Subheadline = style(15, 20)
    val Footnote = style(13, 18)
    val Caption1 = style(12, 16)
    val Caption2 = style(11, 13)

    /** 分组标题：17/22 SemiBold 次要色（mochi 的 MochiListSectionHeader 用 navTitle）。 */
    val SectionTitle = style(17, 22, FontWeight.SemiBold)

    /** The emphasized weight a style takes where it marks something: titles, buttons, chips.
     *  mochi 的 `emphasized()`：同字号升一档（Regular → Medium）。 */
    val BodyEmphasized = Body.copy(fontWeight = FontWeight.Medium)
    val SubheadlineEmphasized = Subheadline.copy(fontWeight = FontWeight.Medium)
    val FootnoteEmphasized = Footnote.copy(fontWeight = FontWeight.Medium)
    val Caption1Emphasized = Caption1.copy(fontWeight = FontWeight.Medium)
    val Caption2Emphasized = Caption2.copy(fontWeight = FontWeight.Medium)

    /** A style sized to the shape it marks, such as a letter inside an icon. */
    fun custom(size: Int, leading: Int, weight: FontWeight = FontWeight.Normal) =
        style(size, leading, weight)

    /** Maps the scale onto mochi's slots so mochi components inherit prism's type scale. */
    fun typography(): MochiTextStyles = MochiTextStyles(
        displayLarge = Display,
        displayMedium = LargeTitle,
        displaySmall = Title1,
        headlineLarge = Title1,
        headlineMedium = Title2,
        headlineSmall = Title3,
        titleLarge = Title2,
        titleMedium = Headline,
        titleSmall = Subheadline,
        bodyLarge = Body,
        bodyMedium = Subheadline,
        bodySmall = Footnote,
        labelLarge = SubheadlineEmphasized,
        labelMedium = Caption1Emphasized,
        labelSmall = Caption2,
        largeTitle = LargeTitle,
        navTitle = PageTitle,
        body = Body,
        subhead = Subheadline,
        footnote = Footnote,
    )

    private fun style(
        size: Int,
        leading: Int,
        weight: FontWeight = FontWeight.Normal,
        motion: TextMotion = TextMotion.Static,
    ) = TextStyle(
        fontSize = size.sp,
        lineHeight = leading.sp,
        fontWeight = weight,
        letterSpacing = 0.sp,
        lineHeightStyle = CenterLineHeightStyle,
        textMotion = motion,
    )
}
