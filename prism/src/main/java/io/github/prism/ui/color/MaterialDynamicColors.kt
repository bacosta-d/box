package io.github.prism.ui.color

import io.github.prism.ui.hct.DislikeAnalyzer
import io.github.prism.ui.hct.Hct
import kotlin.math.abs

/**
 * Port of `dynamiccolor/material_dynamic_colors.js`, with the role definitions
 * from `dynamiccolor/color_spec_2021.js`, from
 * @material/material-color-utilities 0.4.0.
 *
 * Every Material role, as a [DynamicColor] that resolves itself against a
 * [DynamicScheme]. Only the 2021 spec is here, plus the roles this package's
 * callers need: the 2025 spec's fixed-dim colours and its palette key colours are
 * not ported, because the three ported variants never reach that spec.
 *
 * The roles are singletons, which matters for two reasons: they are what the
 * reference implementation's deprecated statics are, and their per-scheme caches
 * are then shared by every caller that asks for the same role.
 */
object MaterialDynamicColors {

    /** Whether [scheme] is a content or fidelity one. */
    private fun isFidelity(scheme: DynamicScheme): Boolean =
        scheme.variant == Variant.FIDELITY || scheme.variant == Variant.CONTENT

    /** Whether [scheme] is a monochrome one. */
    private fun isMonochrome(scheme: DynamicScheme): Boolean =
        scheme.variant == Variant.MONOCHROME

    /**
     * The surface a foreground role has to read against: the brightest one in dark
     * mode, the dimmest in light mode.
     */
    fun highestSurface(scheme: DynamicScheme): DynamicColor =
        if (scheme.isDark) surfaceBright else surfaceDim

    // Surfaces [S]

    /**
     * The surface a screen sits on: T98 in light mode, T6 in dark mode, so that
     * content above it can go both brighter and darker.
     */
    val surface: DynamicColor = DynamicColor(
        name = "surface",
        paletteFn = { it.neutralPalette },
        toneFn = { if (it.isDark) 6.0 else 98.0 },
        isBackground = true,
    )

    /** The dimmest surface of the elevation ladder. */
    val surfaceDim: DynamicColor = DynamicColor(
        name = "surface_dim",
        paletteFn = { it.neutralPalette },
        toneFn = {
            if (it.isDark) 6.0 else ContrastCurve(87.0, 87.0, 80.0, 75.0).get(it.contrastLevel)
        },
        isBackground = true,
    )

    /** The brightest surface of the elevation ladder. */
    val surfaceBright: DynamicColor = DynamicColor(
        name = "surface_bright",
        paletteFn = { it.neutralPalette },
        toneFn = {
            if (it.isDark) ContrastCurve(24.0, 24.0, 29.0, 34.0).get(it.contrastLevel) else 98.0
        },
        isBackground = true,
    )

    /** The surface under everything: T100 in light mode, T4 in dark mode. */
    val surfaceContainerLowest: DynamicColor = DynamicColor(
        name = "surface_container_lowest",
        paletteFn = { it.neutralPalette },
        toneFn = {
            if (it.isDark) ContrastCurve(4.0, 4.0, 2.0, 0.0).get(it.contrastLevel) else 100.0
        },
        isBackground = true,
    )

    /** The first step of the container ladder above the lowest. */
    val surfaceContainerLow: DynamicColor = DynamicColor(
        name = "surface_container_low",
        paletteFn = { it.neutralPalette },
        toneFn = {
            if (it.isDark) {
                ContrastCurve(10.0, 10.0, 11.0, 12.0).get(it.contrastLevel)
            } else {
                ContrastCurve(96.0, 96.0, 96.0, 95.0).get(it.contrastLevel)
            }
        },
        isBackground = true,
    )

    /** The default container: cards, sheets, the body of most panels. */
    val surfaceContainer: DynamicColor = DynamicColor(
        name = "surface_container",
        paletteFn = { it.neutralPalette },
        toneFn = {
            if (it.isDark) {
                ContrastCurve(12.0, 12.0, 16.0, 20.0).get(it.contrastLevel)
            } else {
                ContrastCurve(94.0, 94.0, 92.0, 90.0).get(it.contrastLevel)
            }
        },
        isBackground = true,
    )

    /** A container above the default one, for content lifted off a card. */
    val surfaceContainerHigh: DynamicColor = DynamicColor(
        name = "surface_container_high",
        paletteFn = { it.neutralPalette },
        toneFn = {
            if (it.isDark) {
                ContrastCurve(17.0, 17.0, 21.0, 25.0).get(it.contrastLevel)
            } else {
                ContrastCurve(92.0, 92.0, 88.0, 85.0).get(it.contrastLevel)
            }
        },
        isBackground = true,
    )

    /** The highest container, for transient content: menus, dialogs, tooltips. */
    val surfaceContainerHighest: DynamicColor = DynamicColor(
        name = "surface_container_highest",
        paletteFn = { it.neutralPalette },
        toneFn = {
            if (it.isDark) {
                ContrastCurve(22.0, 22.0, 26.0, 30.0).get(it.contrastLevel)
            } else {
                ContrastCurve(90.0, 90.0, 84.0, 80.0).get(it.contrastLevel)
            }
        },
        isBackground = true,
    )

    /** Content on [surface]: T90 in dark mode, T10 in light mode. */
    val onSurface: DynamicColor = DynamicColor(
        name = "on_surface",
        paletteFn = { it.neutralPalette },
        toneFn = { if (it.isDark) 90.0 else 10.0 },
        background = { highestSurface(it) },
        contrastCurve = { ContrastCurve(4.5, 7.0, 11.0, 21.0) },
    )

    /** Content one step quieter than [onSurface]: labels, captions. */
    val onSurfaceVariant: DynamicColor = DynamicColor(
        name = "on_surface_variant",
        paletteFn = { it.neutralVariantPalette },
        toneFn = { if (it.isDark) 80.0 else 30.0 },
        background = { highestSurface(it) },
        contrastCurve = { ContrastCurve(3.0, 4.5, 7.0, 11.0) },
    )

    /**
     * The surface that replaces [surface] where the theme inverts: snackbars,
     * tooltips over a dark app. It is a background, and it has no background of its
     * own, so it never moves with contrast.
     */
    val inverseSurface: DynamicColor = DynamicColor(
        name = "inverse_surface",
        paletteFn = { it.neutralPalette },
        toneFn = { if (it.isDark) 90.0 else 20.0 },
        isBackground = true,
    )

    /** Content on [inverseSurface]. */
    val inverseOnSurface: DynamicColor = DynamicColor(
        name = "inverse_on_surface",
        paletteFn = { it.neutralPalette },
        toneFn = { if (it.isDark) 20.0 else 95.0 },
        background = { inverseSurface },
        contrastCurve = { ContrastCurve(4.5, 7.0, 11.0, 21.0) },
    )

    /** The border of a control that must be found: text fields, chips, dividers. */
    val outline: DynamicColor = DynamicColor(
        name = "outline",
        paletteFn = { it.neutralVariantPalette },
        toneFn = { if (it.isDark) 60.0 else 50.0 },
        background = { highestSurface(it) },
        contrastCurve = { ContrastCurve(1.5, 3.0, 4.5, 7.0) },
    )

    /** A quieter border, for decoration rather than for finding a control. */
    val outlineVariant: DynamicColor = DynamicColor(
        name = "outline_variant",
        paletteFn = { it.neutralVariantPalette },
        toneFn = { if (it.isDark) 30.0 else 80.0 },
        background = { highestSurface(it) },
        contrastCurve = { ContrastCurve(1.0, 1.0, 3.0, 4.5) },
    )

    /** The colour of a drop shadow. T0 whatever the theme is. */
    val shadow: DynamicColor = DynamicColor(
        name = "shadow",
        paletteFn = { it.neutralPalette },
        toneFn = { 0.0 },
    )

    /** The colour a scrim is drawn in, behind modals. T0 whatever the theme is. */
    val scrim: DynamicColor = DynamicColor(
        name = "scrim",
        paletteFn = { it.neutralPalette },
        toneFn = { 0.0 },
    )

    // Primary [P]

    /**
     * The accent: T80 in dark mode and T40 in light mode, or the ends of the range
     * in monochrome, where only tone can carry emphasis.
     *
     * It is the nearer role of a pair with [primaryContainer], so the two keep 10
     * tones between them and never both sit in the awkward zone.
     */
    val primary: DynamicColor = DynamicColor(
        name = "primary",
        paletteFn = { it.primaryPalette },
        toneFn = {
            if (isMonochrome(it)) {
                if (it.isDark) 100.0 else 0.0
            } else {
                if (it.isDark) 80.0 else 40.0
            }
        },
        isBackground = true,
        background = { highestSurface(it) },
        contrastCurve = { ContrastCurve(3.0, 4.5, 7.0, 7.0) },
        toneDeltaPair = { ToneDeltaPair(primaryContainer, primary, 10.0, TonePolarity.NEARER, false) },
    )

    /** Content on [primary]. */
    val onPrimary: DynamicColor = DynamicColor(
        name = "on_primary",
        paletteFn = { it.primaryPalette },
        toneFn = {
            if (isMonochrome(it)) {
                if (it.isDark) 10.0 else 90.0
            } else {
                if (it.isDark) 20.0 else 100.0
            }
        },
        background = { primary },
        contrastCurve = { ContrastCurve(4.5, 7.0, 11.0, 21.0) },
    )

    /**
     * A filled accent surface that carries [onPrimaryContainer].
     *
     * In content and fidelity schemes it is the seed colour's own tone, which is
     * what makes those schemes look like the seed rather than like a theme built
     * from it.
     */
    val primaryContainer: DynamicColor = DynamicColor(
        name = "primary_container",
        paletteFn = { it.primaryPalette },
        toneFn = {
            if (isFidelity(it)) {
                it.sourceColorHct.tone
            } else if (isMonochrome(it)) {
                if (it.isDark) 85.0 else 25.0
            } else {
                if (it.isDark) 30.0 else 90.0
            }
        },
        isBackground = true,
        background = { highestSurface(it) },
        contrastCurve = { ContrastCurve(1.0, 1.0, 3.0, 4.5) },
        toneDeltaPair = { ToneDeltaPair(primaryContainer, primary, 10.0, TonePolarity.NEARER, false) },
    )

    /** Content on [primaryContainer]. */
    val onPrimaryContainer: DynamicColor = DynamicColor(
        name = "on_primary_container",
        paletteFn = { it.primaryPalette },
        toneFn = {
            if (isFidelity(it)) {
                DynamicColor.foregroundTone(primaryContainer.tone(it), 4.5)
            } else if (isMonochrome(it)) {
                if (it.isDark) 0.0 else 100.0
            } else {
                if (it.isDark) 90.0 else 30.0
            }
        },
        background = { primaryContainer },
        contrastCurve = { ContrastCurve(3.0, 4.5, 7.0, 11.0) },
    )

    /** [primary] as it should look on [inverseSurface]. */
    val inversePrimary: DynamicColor = DynamicColor(
        name = "inverse_primary",
        paletteFn = { it.primaryPalette },
        toneFn = { if (it.isDark) 40.0 else 80.0 },
        background = { inverseSurface },
        contrastCurve = { ContrastCurve(3.0, 4.5, 7.0, 7.0) },
    )

    // Primary Fixed [PF]

    /** [primaryContainer] that does not change with mode: T90 in both. */
    val primaryFixed: DynamicColor = DynamicColor(
        name = "primary_fixed",
        paletteFn = { it.primaryPalette },
        toneFn = { if (isMonochrome(it)) 40.0 else 90.0 },
        isBackground = true,
        background = { highestSurface(it) },
        contrastCurve = { ContrastCurve(1.0, 1.0, 3.0, 4.5) },
        toneDeltaPair = {
            ToneDeltaPair(primaryFixed, primaryFixedDim, 10.0, TonePolarity.LIGHTER, true)
        },
    )

    /** [primaryFixed] one step darker: T80 in both modes. */
    val primaryFixedDim: DynamicColor = DynamicColor(
        name = "primary_fixed_dim",
        paletteFn = { it.primaryPalette },
        toneFn = { if (isMonochrome(it)) 30.0 else 80.0 },
        isBackground = true,
        background = { highestSurface(it) },
        contrastCurve = { ContrastCurve(1.0, 1.0, 3.0, 4.5) },
        toneDeltaPair = {
            ToneDeltaPair(primaryFixed, primaryFixedDim, 10.0, TonePolarity.LIGHTER, true)
        },
    )

    /** Content on either fixed primary surface. */
    val onPrimaryFixed: DynamicColor = DynamicColor(
        name = "on_primary_fixed",
        paletteFn = { it.primaryPalette },
        toneFn = { if (isMonochrome(it)) 100.0 else 10.0 },
        background = { primaryFixedDim },
        secondBackground = { primaryFixed },
        contrastCurve = { ContrastCurve(4.5, 7.0, 11.0, 21.0) },
    )

    /** Quieter content on either fixed primary surface. */
    val onPrimaryFixedVariant: DynamicColor = DynamicColor(
        name = "on_primary_fixed_variant",
        paletteFn = { it.primaryPalette },
        toneFn = { if (isMonochrome(it)) 90.0 else 30.0 },
        background = { primaryFixedDim },
        secondBackground = { primaryFixed },
        contrastCurve = { ContrastCurve(3.0, 4.5, 7.0, 11.0) },
    )

    // Secondary [Q]

    /** The supporting accent: like [primary], at half the chroma. */
    val secondary: DynamicColor = DynamicColor(
        name = "secondary",
        paletteFn = { it.secondaryPalette },
        toneFn = { if (it.isDark) 80.0 else 40.0 },
        isBackground = true,
        background = { highestSurface(it) },
        contrastCurve = { ContrastCurve(3.0, 4.5, 7.0, 7.0) },
        toneDeltaPair = {
            ToneDeltaPair(secondaryContainer, secondary, 10.0, TonePolarity.NEARER, false)
        },
    )

    /** Content on [secondary]. */
    val onSecondary: DynamicColor = DynamicColor(
        name = "on_secondary",
        paletteFn = { it.secondaryPalette },
        toneFn = {
            if (isMonochrome(it)) {
                if (it.isDark) 10.0 else 100.0
            } else {
                if (it.isDark) 20.0 else 100.0
            }
        },
        background = { secondary },
        contrastCurve = { ContrastCurve(4.5, 7.0, 11.0, 21.0) },
    )

    /**
     * A filled secondary surface.
     *
     * In content and fidelity schemes the tone is pushed towards the palette's
     * requested chroma, searching up or down until the container is as saturated as
     * the seed asked for.
     */
    val secondaryContainer: DynamicColor = DynamicColor(
        name = "secondary_container",
        paletteFn = { it.secondaryPalette },
        toneFn = {
            val initialTone = if (it.isDark) 30.0 else 90.0
            if (isMonochrome(it)) {
                if (it.isDark) 30.0 else 85.0
            } else if (!isFidelity(it)) {
                initialTone
            } else {
                findDesiredChromaByTone(
                    it.secondaryPalette.hue,
                    it.secondaryPalette.chroma,
                    initialTone,
                    byDecreasingTone = !it.isDark,
                )
            }
        },
        isBackground = true,
        background = { highestSurface(it) },
        contrastCurve = { ContrastCurve(1.0, 1.0, 3.0, 4.5) },
        toneDeltaPair = {
            ToneDeltaPair(secondaryContainer, secondary, 10.0, TonePolarity.NEARER, false)
        },
    )

    /** Content on [secondaryContainer]. */
    val onSecondaryContainer: DynamicColor = DynamicColor(
        name = "on_secondary_container",
        paletteFn = { it.secondaryPalette },
        toneFn = {
            if (isMonochrome(it)) {
                if (it.isDark) 90.0 else 10.0
            } else if (!isFidelity(it)) {
                if (it.isDark) 90.0 else 30.0
            } else {
                DynamicColor.foregroundTone(secondaryContainer.tone(it), 4.5)
            }
        },
        background = { secondaryContainer },
        contrastCurve = { ContrastCurve(3.0, 4.5, 7.0, 11.0) },
    )

    // Secondary Fixed [QF]

    /** [secondaryContainer] that does not change with mode. */
    val secondaryFixed: DynamicColor = DynamicColor(
        name = "secondary_fixed",
        paletteFn = { it.secondaryPalette },
        toneFn = { if (isMonochrome(it)) 80.0 else 90.0 },
        isBackground = true,
        background = { highestSurface(it) },
        contrastCurve = { ContrastCurve(1.0, 1.0, 3.0, 4.5) },
        toneDeltaPair = {
            ToneDeltaPair(secondaryFixed, secondaryFixedDim, 10.0, TonePolarity.LIGHTER, true)
        },
    )

    /** [secondaryFixed] one step darker. */
    val secondaryFixedDim: DynamicColor = DynamicColor(
        name = "secondary_fixed_dim",
        paletteFn = { it.secondaryPalette },
        toneFn = { if (isMonochrome(it)) 70.0 else 80.0 },
        isBackground = true,
        background = { highestSurface(it) },
        contrastCurve = { ContrastCurve(1.0, 1.0, 3.0, 4.5) },
        toneDeltaPair = {
            ToneDeltaPair(secondaryFixed, secondaryFixedDim, 10.0, TonePolarity.LIGHTER, true)
        },
    )

    /** Content on either fixed secondary surface. T10 in every variant. */
    val onSecondaryFixed: DynamicColor = DynamicColor(
        name = "on_secondary_fixed",
        paletteFn = { it.secondaryPalette },
        toneFn = { 10.0 },
        background = { secondaryFixedDim },
        secondBackground = { secondaryFixed },
        contrastCurve = { ContrastCurve(4.5, 7.0, 11.0, 21.0) },
    )

    /** Quieter content on either fixed secondary surface. */
    val onSecondaryFixedVariant: DynamicColor = DynamicColor(
        name = "on_secondary_fixed_variant",
        paletteFn = { it.secondaryPalette },
        toneFn = { if (isMonochrome(it)) 25.0 else 30.0 },
        background = { secondaryFixedDim },
        secondBackground = { secondaryFixed },
        contrastCurve = { ContrastCurve(3.0, 4.5, 7.0, 11.0) },
    )

    // Tertiary [T]

    /** The contrasting accent: a hue that relates to the seed without repeating it. */
    val tertiary: DynamicColor = DynamicColor(
        name = "tertiary",
        paletteFn = { it.tertiaryPalette },
        toneFn = {
            if (isMonochrome(it)) {
                if (it.isDark) 90.0 else 25.0
            } else {
                if (it.isDark) 80.0 else 40.0
            }
        },
        isBackground = true,
        background = { highestSurface(it) },
        contrastCurve = { ContrastCurve(3.0, 4.5, 7.0, 7.0) },
        toneDeltaPair = {
            ToneDeltaPair(tertiaryContainer, tertiary, 10.0, TonePolarity.NEARER, false)
        },
    )

    /** Content on [tertiary]. */
    val onTertiary: DynamicColor = DynamicColor(
        name = "on_tertiary",
        paletteFn = { it.tertiaryPalette },
        toneFn = {
            if (isMonochrome(it)) {
                if (it.isDark) 10.0 else 90.0
            } else {
                if (it.isDark) 20.0 else 100.0
            }
        },
        background = { tertiary },
        contrastCurve = { ContrastCurve(4.5, 7.0, 11.0, 21.0) },
    )

    /**
     * A filled tertiary surface.
     *
     * In content and fidelity schemes its tone is the seed's tone, unless the
     * resulting colour is a dark yellow-green: that reads as spoiled, so
     * [DislikeAnalyzer] lightens it.
     */
    val tertiaryContainer: DynamicColor = DynamicColor(
        name = "tertiary_container",
        paletteFn = { it.tertiaryPalette },
        toneFn = {
            if (isMonochrome(it)) {
                if (it.isDark) 60.0 else 49.0
            } else if (!isFidelity(it)) {
                if (it.isDark) 30.0 else 90.0
            } else {
                val proposedHct = Hct.fromInt(it.tertiaryPalette.get(it.sourceColorHct.tone))
                DislikeAnalyzer.fixIfDisliked(proposedHct).tone
            }
        },
        isBackground = true,
        background = { highestSurface(it) },
        contrastCurve = { ContrastCurve(1.0, 1.0, 3.0, 4.5) },
        toneDeltaPair = {
            ToneDeltaPair(tertiaryContainer, tertiary, 10.0, TonePolarity.NEARER, false)
        },
    )

    /** Content on [tertiaryContainer]. */
    val onTertiaryContainer: DynamicColor = DynamicColor(
        name = "on_tertiary_container",
        paletteFn = { it.tertiaryPalette },
        toneFn = {
            if (isMonochrome(it)) {
                if (it.isDark) 0.0 else 100.0
            } else if (!isFidelity(it)) {
                if (it.isDark) 90.0 else 30.0
            } else {
                DynamicColor.foregroundTone(tertiaryContainer.tone(it), 4.5)
            }
        },
        background = { tertiaryContainer },
        contrastCurve = { ContrastCurve(3.0, 4.5, 7.0, 11.0) },
    )

    // Tertiary Fixed [TF]

    /** [tertiaryContainer] that does not change with mode. */
    val tertiaryFixed: DynamicColor = DynamicColor(
        name = "tertiary_fixed",
        paletteFn = { it.tertiaryPalette },
        toneFn = { if (isMonochrome(it)) 40.0 else 90.0 },
        isBackground = true,
        background = { highestSurface(it) },
        contrastCurve = { ContrastCurve(1.0, 1.0, 3.0, 4.5) },
        toneDeltaPair = {
            ToneDeltaPair(tertiaryFixed, tertiaryFixedDim, 10.0, TonePolarity.LIGHTER, true)
        },
    )

    /** [tertiaryFixed] one step darker. */
    val tertiaryFixedDim: DynamicColor = DynamicColor(
        name = "tertiary_fixed_dim",
        paletteFn = { it.tertiaryPalette },
        toneFn = { if (isMonochrome(it)) 30.0 else 80.0 },
        isBackground = true,
        background = { highestSurface(it) },
        contrastCurve = { ContrastCurve(1.0, 1.0, 3.0, 4.5) },
        toneDeltaPair = {
            ToneDeltaPair(tertiaryFixed, tertiaryFixedDim, 10.0, TonePolarity.LIGHTER, true)
        },
    )

    /** Content on either fixed tertiary surface. */
    val onTertiaryFixed: DynamicColor = DynamicColor(
        name = "on_tertiary_fixed",
        paletteFn = { it.tertiaryPalette },
        toneFn = { if (isMonochrome(it)) 100.0 else 10.0 },
        background = { tertiaryFixedDim },
        secondBackground = { tertiaryFixed },
        contrastCurve = { ContrastCurve(4.5, 7.0, 11.0, 21.0) },
    )

    /** Quieter content on either fixed tertiary surface. */
    val onTertiaryFixedVariant: DynamicColor = DynamicColor(
        name = "on_tertiary_fixed_variant",
        paletteFn = { it.tertiaryPalette },
        toneFn = { if (isMonochrome(it)) 90.0 else 30.0 },
        background = { tertiaryFixedDim },
        secondBackground = { tertiaryFixed },
        contrastCurve = { ContrastCurve(3.0, 4.5, 7.0, 11.0) },
    )

    // Error [E]

    /** The error accent. Red in every theme, because error has to keep meaning. */
    val error: DynamicColor = DynamicColor(
        name = "error",
        paletteFn = { it.errorPalette },
        toneFn = { if (it.isDark) 80.0 else 40.0 },
        isBackground = true,
        background = { highestSurface(it) },
        contrastCurve = { ContrastCurve(3.0, 4.5, 7.0, 7.0) },
        toneDeltaPair = { ToneDeltaPair(errorContainer, error, 10.0, TonePolarity.NEARER, false) },
    )

    /** Content on [error]. */
    val onError: DynamicColor = DynamicColor(
        name = "on_error",
        paletteFn = { it.errorPalette },
        toneFn = { if (it.isDark) 20.0 else 100.0 },
        background = { error },
        contrastCurve = { ContrastCurve(4.5, 7.0, 11.0, 21.0) },
    )

    /** A filled error surface. */
    val errorContainer: DynamicColor = DynamicColor(
        name = "error_container",
        paletteFn = { it.errorPalette },
        toneFn = { if (it.isDark) 30.0 else 90.0 },
        isBackground = true,
        background = { highestSurface(it) },
        contrastCurve = { ContrastCurve(1.0, 1.0, 3.0, 4.5) },
        toneDeltaPair = { ToneDeltaPair(errorContainer, error, 10.0, TonePolarity.NEARER, false) },
    )

    /** Content on [errorContainer]. */
    val onErrorContainer: DynamicColor = DynamicColor(
        name = "on_error_container",
        paletteFn = { it.errorPalette },
        toneFn = {
            if (isMonochrome(it)) {
                if (it.isDark) 90.0 else 10.0
            } else {
                if (it.isDark) 90.0 else 30.0
            }
        },
        background = { errorContainer },
        contrastCurve = { ContrastCurve(3.0, 4.5, 7.0, 11.0) },
    )

    /**
     * The tone nearest [tone] whose colour reaches [chroma], searching one tone at
     * a time in the direction the seed asked for.
     *
     * HCT cannot hold a requested chroma at every tone, so a container that should
     * look saturated has to find the tone where the palette's chroma actually
     * survives.
     */
    private fun findDesiredChromaByTone(
        hue: Double,
        chroma: Double,
        tone: Double,
        byDecreasingTone: Boolean,
    ): Double {
        var answer = tone
        var closestToChroma = Hct.from(hue, chroma, tone)
        if (closestToChroma.chroma < chroma) {
            var chromaPeak = closestToChroma.chroma
            while (closestToChroma.chroma < chroma) {
                answer += if (byDecreasingTone) -1.0 else 1.0
                val potentialSolution = Hct.from(hue, chroma, answer)
                if (chromaPeak > potentialSolution.chroma) {
                    break
                }
                if (abs(potentialSolution.chroma - chroma) < 0.4) {
                    break
                }
                val potentialDelta = abs(potentialSolution.chroma - chroma)
                val currentDelta = abs(closestToChroma.chroma - chroma)
                if (potentialDelta < currentDelta) {
                    closestToChroma = potentialSolution
                }
                chromaPeak = maxOf(chromaPeak, potentialSolution.chroma)
            }
        }
        return answer
    }
}