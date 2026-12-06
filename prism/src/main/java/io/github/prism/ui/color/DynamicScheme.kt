package io.github.prism.ui.color

import io.github.prism.ui.hct.Hct
import io.github.prism.ui.hct.TonalPalette

/**
 * Port of `dynamiccolor/dynamic_scheme.js` from @material/material-color-utilities
 * 0.4.0, restricted to the 2021 colour spec.
 *
 * A scheme is the set of values describing the current UI state — the source
 * colour, the variant, whether dark — together with the five tonal palettes the
 * [DynamicColor]s are drawn from.
 *
 * The palettes do not depend on brightness, so a light and a dark scheme of the
 * same seed can share them; that is the point of passing them in rather than
 * having [SchemeContent] and friends build them, and it is why the temperature
 * analysis behind the content variant's tertiary palette only has to run once.
 *
 * @param sourceColorHct the seed colour, in HCT.
 * @param variant the theme the scheme resolves against.
 * @param isDark whether the scheme is a dark one.
 * @param primaryPalette the palette of the accent role.
 * @param secondaryPalette the palette of the supporting role.
 * @param tertiaryPalette the palette of the contrasting role.
 * @param neutralPalette the palette of surfaces and their content.
 * @param neutralVariantPalette the palette of outlines and mid-emphasis content.
 * @param contrastLevel -1.0 is the lowest contrast, 0.0 the default, 0.5 medium
 *   and 1.0 the highest. FlClash's themes always use 0.0.
 */
class DynamicScheme(
    val sourceColorHct: Hct,
    val variant: Variant,
    val isDark: Boolean,
    val primaryPalette: TonalPalette,
    val secondaryPalette: TonalPalette,
    val tertiaryPalette: TonalPalette,
    val neutralPalette: TonalPalette,
    val neutralVariantPalette: TonalPalette,
    val contrastLevel: Double = 0.0,
) {

    /** The seed colour as `0xAARRGGBB`, handy as a cache key. */
    val sourceColorArgb: Int = sourceColorHct.toInt()

    /**
     * The palette of the error role.
     *
     * The 2021 spec does not derive it from the seed: error stays red whatever the
     * theme is, which is the whole point of an error colour.
     */
    val errorPalette: TonalPalette = TonalPalette.of(25.0, 84.0)

    /** [dynamicColor] as `0xAARRGGBB` under this scheme. */
    fun getArgb(dynamicColor: DynamicColor): Int = dynamicColor.getArgb(this)

    /** [dynamicColor] as HCT under this scheme. */
    fun getHct(dynamicColor: DynamicColor): Hct = dynamicColor.getHct(this)

    override fun toString(): String = "Scheme: variant=$variant, mode=" +
        (if (isDark) "dark" else "light") +
        ", contrastLevel=$contrastLevel, seed=$sourceColorHct, specVersion=2021"
}