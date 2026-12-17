package io.github.prism.ui

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Apple's iOS Dynamic Type scale at its default size, one dp per point, plus the two
 * steps prism adds: [Display] for a dashboard figure and [PageTitle] for an app bar.
 *
 * Rules that hold everywhere (`prism_ui/lib/typography.dart`):
 *  - `letterSpacing` is always 0;
 *  - `lineHeight` is the leading the scale gives, not a multiple of the size;
 *  - a size below 20 takes the body font, 20 and up the display font;
 *  - never a bare `fontSize` or `fontWeight` at a call site, always one of these.
 *
 * 字重参考 vivo 工具箱：只用系统 sans-serif 的 Regular（400）与 Medium（500）
 * 两级，正文 / 说明用 Regular，标题 / 数值 / 按钮等强调文字用 Medium；
 * 不使用 Light / SemiBold / Bold，避免中文笔画过粗。
 */
object PrismType {
    val Display = style(40, 44, FontWeight.Medium)
    val LargeTitle = style(34, 41, FontWeight.Medium)
    val Title1 = style(28, 34, FontWeight.Medium)
    val PageTitle = style(24, 30, FontWeight.Medium)
    val Title2 = style(22, 28)
    val Title3 = style(20, 25)
    val Headline = style(17, 22, FontWeight.Medium)
    val Body = style(17, 22)
    val BodyLight = style(17, 22, FontWeight.Normal)
    val Callout = style(16, 21)
    val Subheadline = style(15, 20)
    val Footnote = style(13, 18)
    val Caption1 = style(12, 16)
    val Caption2 = style(11, 13)

    /** The emphasized weight a style takes where it marks something: titles, buttons, chips. */
    val BodyEmphasized = Body.copy(fontWeight = FontWeight.Medium)
    val SubheadlineEmphasized = Subheadline.copy(fontWeight = FontWeight.Medium)
    val FootnoteEmphasized = Footnote.copy(fontWeight = FontWeight.Medium)
    val Caption1Emphasized = Caption1.copy(fontWeight = FontWeight.Medium)
    val Caption2Emphasized = Caption2.copy(fontWeight = FontWeight.Medium)

    /** A style sized to the shape it marks, such as a letter inside an icon. */
    fun custom(size: Int, leading: Int, weight: FontWeight = FontWeight.Normal) =
        style(size, leading, weight)

    /** Maps the scale onto Material's slots so stock components inherit it. */
    fun typography(): Typography = Typography(
        displayLarge = Display,
        displayMedium = LargeTitle,
        displaySmall = Title1,
        headlineLarge = PageTitle,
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
    )

    private fun style(size: Int, leading: Int, weight: FontWeight = FontWeight.Normal) =
        TextStyle(
            fontSize = size.sp,
            lineHeight = leading.sp,
            fontWeight = weight,
            letterSpacing = 0.sp,
        )
}
