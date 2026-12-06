// Verification harness for the Kotlin dynamic colour port. Compiled together with
// the port and the HCT port (same package/module, so internal helpers are
// visible) but lives outside the library module; see run.sh.
//
//   kotlin ColorCheckKt > kot.out
//
// Prints the role grid as "<seed> <variant> <mode> <role> 0xAARRGGBB", then the
// two paths the grid cannot reach: palette key colours, and tone 99 of a yellow
// palette.
package io.github.prism.ui.color

import io.github.prism.ui.hct.Hct
import io.github.prism.ui.hct.TonalPalette

/** The roles printed, in this order, by both this harness and ref.mjs. */
private val ROLES: List<Pair<String, DynamicColor>> = listOf(
    "primary" to MaterialDynamicColors.primary,
    "onPrimary" to MaterialDynamicColors.onPrimary,
    "primaryContainer" to MaterialDynamicColors.primaryContainer,
    "onPrimaryContainer" to MaterialDynamicColors.onPrimaryContainer,
    "primaryFixed" to MaterialDynamicColors.primaryFixed,
    "primaryFixedDim" to MaterialDynamicColors.primaryFixedDim,
    "onPrimaryFixed" to MaterialDynamicColors.onPrimaryFixed,
    "onPrimaryFixedVariant" to MaterialDynamicColors.onPrimaryFixedVariant,
    "secondary" to MaterialDynamicColors.secondary,
    "onSecondary" to MaterialDynamicColors.onSecondary,
    "secondaryContainer" to MaterialDynamicColors.secondaryContainer,
    "onSecondaryContainer" to MaterialDynamicColors.onSecondaryContainer,
    "secondaryFixed" to MaterialDynamicColors.secondaryFixed,
    "secondaryFixedDim" to MaterialDynamicColors.secondaryFixedDim,
    "onSecondaryFixed" to MaterialDynamicColors.onSecondaryFixed,
    "onSecondaryFixedVariant" to MaterialDynamicColors.onSecondaryFixedVariant,
    "tertiary" to MaterialDynamicColors.tertiary,
    "onTertiary" to MaterialDynamicColors.onTertiary,
    "tertiaryContainer" to MaterialDynamicColors.tertiaryContainer,
    "onTertiaryContainer" to MaterialDynamicColors.onTertiaryContainer,
    "tertiaryFixed" to MaterialDynamicColors.tertiaryFixed,
    "tertiaryFixedDim" to MaterialDynamicColors.tertiaryFixedDim,
    "onTertiaryFixed" to MaterialDynamicColors.onTertiaryFixed,
    "onTertiaryFixedVariant" to MaterialDynamicColors.onTertiaryFixedVariant,
    "error" to MaterialDynamicColors.error,
    "onError" to MaterialDynamicColors.onError,
    "errorContainer" to MaterialDynamicColors.errorContainer,
    "onErrorContainer" to MaterialDynamicColors.onErrorContainer,
    "outline" to MaterialDynamicColors.outline,
    "outlineVariant" to MaterialDynamicColors.outlineVariant,
    "onSurface" to MaterialDynamicColors.onSurface,
    "onSurfaceVariant" to MaterialDynamicColors.onSurfaceVariant,
    "inverseSurface" to MaterialDynamicColors.inverseSurface,
    "inverseOnSurface" to MaterialDynamicColors.inverseOnSurface,
    "inversePrimary" to MaterialDynamicColors.inversePrimary,
    "shadow" to MaterialDynamicColors.shadow,
    "scrim" to MaterialDynamicColors.scrim,
    "surface" to MaterialDynamicColors.surface,
    "surfaceBright" to MaterialDynamicColors.surfaceBright,
    "surfaceDim" to MaterialDynamicColors.surfaceDim,
    "surfaceContainerLowest" to MaterialDynamicColors.surfaceContainerLowest,
    "surfaceContainerLow" to MaterialDynamicColors.surfaceContainerLow,
    "surfaceContainer" to MaterialDynamicColors.surfaceContainer,
    "surfaceContainerHigh" to MaterialDynamicColors.surfaceContainerHigh,
    "surfaceContainerHighest" to MaterialDynamicColors.surfaceContainerHighest,
)

/** The seeds both harnesses run. */
private val SEEDS: List<Int> = listOf(
    0xFF007AFF.toInt(),
    0xFFCB30E0.toInt(),
    0xFFFF5722.toInt(),
    0xFF4CAF50.toInt(),
)

/** The schemes both harnesses build, per seed. */
private val VARIANTS: List<String> = listOf("content", "tonalSpot", "monochrome")

/** The palettes whose key colour both harnesses print, per seed and variant. */
private val PALETTES: List<String> = listOf(
    "primary", "secondary", "tertiary", "neutral", "neutralVariant",
)

/** Tone 99 of a yellow palette and of a non-yellow one, at a fixed chroma. */
private val YELLOW_CASES: List<Pair<String, Double>> = listOf(
    "yellow" to 110.0,
    "nonYellow" to 80.0,
)

private fun scheme(variant: String, seed: Hct, isDark: Boolean): DynamicScheme =
    when (variant) {
        "content" -> SchemeContent.of(seed, isDark)
        "tonalSpot" -> SchemeTonalSpot.of(seed, isDark)
        "monochrome" -> SchemeMonochrome.of(seed, isDark)
        else -> error("unknown variant $variant")
    }

private fun palette(scheme: DynamicScheme, name: String): TonalPalette = when (name) {
    "primary" -> scheme.primaryPalette
    "secondary" -> scheme.secondaryPalette
    "tertiary" -> scheme.tertiaryPalette
    "neutral" -> scheme.neutralPalette
    "neutralVariant" -> scheme.neutralVariantPalette
    else -> error("unknown palette $name")
}

private fun hex(argb: Int): String =
    "0x" + (argb.toLong() and 0xFFFFFFFFL).toString(16).uppercase().padStart(8, '0')

fun main() {
    val out = StringBuilder()
    for (seed in SEEDS) {
        val hct = Hct.fromInt(seed)
        for (variant in VARIANTS) {
            for (isDark in listOf(false, true)) {
                val scheme = scheme(variant, hct, isDark)
                val mode = if (isDark) "dark" else "light"
                for ((roleName, role) in ROLES) {
                    out.append(hex(seed)).append(' ').append(variant).append(' ')
                        .append(mode).append(' ').append(roleName).append(' ')
                        .append(hex(role.getArgb(scheme))).append('\n')
                }
            }
        }
    }

    // Key colours: the lazily solved colour behind each palette. Nothing in the
    // role grid reads it, so it gets its own lines.
    for (seed in SEEDS) {
        val hct = Hct.fromInt(seed)
        for (variant in VARIANTS) {
            val scheme = scheme(variant, hct, isDark = false)
            for (name in PALETTES) {
                val source = palette(scheme, name)
                val keyColor = CoreTonalPalette.fromHueAndChroma(source.hue, source.chroma).keyColor
                out.append("KEY ").append(hex(seed)).append(' ').append(variant).append(' ')
                    .append(name).append(' ').append(hex(keyColor.toInt())).append('\n')
            }
        }
    }

    // T99 of a yellow palette is the average of T98 and T100 rather than a solved
    // tone, and no role asks for T99, so it needs its own lines too.
    for ((label, hue) in YELLOW_CASES) {
        val palette = CoreTonalPalette.fromHueAndChroma(hue, 40.0)
        out.append("T99 ").append(label).append(' ')
            .append(hex(palette.tone(99.0))).append(' ')
            .append(hex(palette.tone(98.0))).append(' ')
            .append(hex(palette.tone(100.0))).append('\n')
    }

    print(out)
}