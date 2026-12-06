package io.github.prism.ui.color

import io.github.prism.ui.hct.DislikeAnalyzer
import io.github.prism.ui.hct.Hct
import io.github.prism.ui.hct.MathUtils
import io.github.prism.ui.hct.TonalPalette

/**
 * Port of `scheme/scheme_content.js` from @material/material-color-utilities 0.4.0.
 *
 * The scheme that puts the seed colour itself in the primary container: the
 * primary container keeps the seed's tone, so it looks the same in light and dark
 * mode, and the primary role is derived from it by contrast.
 *
 * The tertiary container is the seed's analogue — a sixth of the way round the
 * temperature wheel — so it relates to the seed without repeating it.
 */
object SchemeContent {

    /**
     * The content scheme of [sourceColorHct], in light or dark mode, at the default
     * contrast level.
     */
    fun of(sourceColorHct: Hct, isDark: Boolean): DynamicScheme = DynamicScheme(
        sourceColorHct = sourceColorHct,
        variant = Variant.CONTENT,
        isDark = isDark,
        primaryPalette = TonalPalette.of(sourceColorHct.hue, sourceColorHct.chroma),
        secondaryPalette = TonalPalette.of(
            sourceColorHct.hue,
            maxOf(sourceColorHct.chroma - 32.0, sourceColorHct.chroma * 0.5),
        ),
        tertiaryPalette = TonalPalette.fromHct(
            DislikeAnalyzer.fixIfDisliked(
                TemperatureCache(sourceColorHct).analogous(count = 3, divisions = 6)[2],
            ),
        ),
        neutralPalette = TonalPalette.of(sourceColorHct.hue, sourceColorHct.chroma / 8.0),
        neutralVariantPalette = TonalPalette.of(
            sourceColorHct.hue,
            (sourceColorHct.chroma / 8.0) + 4.0,
        ),
    )
}

/**
 * Port of `scheme/scheme_tonal_spot.js` from @material/material-color-utilities
 * 0.4.0.
 *
 * The scheme that keeps the seed's hue but gives up its chroma: every palette is
 * a fixed, modest chroma, so a loud seed still yields a quiet theme. The tertiary
 * hue sits 60 degrees away, which reads as a sibling rather than a clash.
 */
object SchemeTonalSpot {

    /**
     * The tonal spot scheme of [sourceColorHct], in light or dark mode, at the
     * default contrast level.
     */
    fun of(sourceColorHct: Hct, isDark: Boolean): DynamicScheme = DynamicScheme(
        sourceColorHct = sourceColorHct,
        variant = Variant.TONAL_SPOT,
        isDark = isDark,
        primaryPalette = TonalPalette.of(sourceColorHct.hue, 36.0),
        secondaryPalette = TonalPalette.of(sourceColorHct.hue, 16.0),
        tertiaryPalette = TonalPalette.of(
            MathUtils.sanitizeDegreesDouble(sourceColorHct.hue + 60.0),
            24.0,
        ),
        neutralPalette = TonalPalette.of(sourceColorHct.hue, 6.0),
        neutralVariantPalette = TonalPalette.of(sourceColorHct.hue, 8.0),
    )
}

/**
 * Port of `scheme/scheme_monochrome.js` from @material/material-color-utilities
 * 0.4.0.
 *
 * The scheme with no colour at all: every palette is chroma zero, so the theme is
 * grey and only tone carries meaning.
 */
object SchemeMonochrome {

    /**
     * The monochrome scheme of [sourceColorHct], in light or dark mode, at the
     * default contrast level.
     */
    fun of(sourceColorHct: Hct, isDark: Boolean): DynamicScheme = DynamicScheme(
        sourceColorHct = sourceColorHct,
        variant = Variant.MONOCHROME,
        isDark = isDark,
        primaryPalette = TonalPalette.of(sourceColorHct.hue, 0.0),
        secondaryPalette = TonalPalette.of(sourceColorHct.hue, 0.0),
        tertiaryPalette = TonalPalette.of(sourceColorHct.hue, 0.0),
        neutralPalette = TonalPalette.of(sourceColorHct.hue, 0.0),
        neutralVariantPalette = TonalPalette.of(sourceColorHct.hue, 0.0),
    )
}