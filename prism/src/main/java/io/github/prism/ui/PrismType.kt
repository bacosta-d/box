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
 *
 * 字号参考 vivo 工具箱：页面大标题 26~34、顶栏标题 20、列表标题 15、
 * 正文 14、说明 12、元信息 10~11；整体比 iOS 原始刻度收一档，信息更紧凑。
 */
object PrismType {
    val Display = style(34, 40, FontWeight.Medium)
    val LargeTitle = style(28, 34, FontWeight.Medium)
    val Title1 = style(26, 32, FontWeight.Medium)
    val PageTitle = style(20, 26, FontWeight.Medium)
    val Title2 = style(18, 24)
    val Title3 = style(16, 22)
    val Headline = style(15, 21, FontWeight.Medium)
    val Body = style(14, 20)
    val BodyLight = style(14, 20, FontWeight.Normal)
    val Callout = style(14, 20)
    val Subheadline = style(13, 18)
    val Footnote = style(12, 17)
    val Caption1 = style(11, 15)
    val Caption2 = style(10, 14)

    /** 分组标题：13/18 Medium，对应 vivo 工具箱的分区标题。 */
    val SectionTitle = style(13, 18, FontWeight.Medium)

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
