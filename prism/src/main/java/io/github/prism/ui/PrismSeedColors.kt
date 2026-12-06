package io.github.prism.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import io.github.prism.ui.hct.Hct
import kotlin.math.abs

/**
 * How the seed is read into a scheme — `ColorStyle` in `prism_ui/lib/color.dart`.
 *
 * - [Vivid]: the seed is the accent, the surfaces are near gray. The default.
 * - [Tinted]: the same accent, but every surface takes the seed's hue at a sixth of
 *   its chroma, capped at 10, so the whole page is washed with it.
 * - [Soft]: Material's tonal-spot reading — the accent gives up most of its chroma.
 * - [Monochrome]: no chroma at all; the accent is a gray.
 */
enum class PrismColorStyle { Vivid, Tinted, Soft, Monochrome }

/**
 * Builds a scheme from any seed, at runtime, exactly as FlClash does.
 *
 * The arithmetic is the ported Material Color Utilities HCT + dynamic color layer
 * (`io.github.prism.ui.hct` / `io.github.prism.ui.color`), and [PrismScheme] applies
 * `seededColorScheme`'s own overrides on top. Seeds therefore need no trade-off
 * against the bundled `PrismPalettes.kt`: a custom colour, a wallpaper colour or an
 * eyedropper result lands where `tools/palette.mjs` would put it.
 */
object PrismSeedColors {

    /**
     * The scheme for [seed], for the four styles FlClash ships.
     *
     * @param pureBlack dark only: the page goes to #000 and every level above it drops
     *   by the page's own tone.
     */
    fun of(
        seed: Color,
        dark: Boolean,
        style: PrismColorStyle = PrismColorStyle.Vivid,
        pureBlack: Boolean = false,
    ): PrismColors = PrismScheme.of(seed, dark, style, pureBlack)

    /** The seed a platform dynamic colour would give, with its chroma reduced by [amount]. */
    fun tintSeed(seed: Color, amount: Double): Color {
        val hct = Hct.fromInt(seed.toArgb())
        return Color(Hct.from(hct.hue, hct.chroma * amount, hct.tone).toInt())
    }
}

/** The HCT tone (L*) of a colour, 0..100. */
fun Color.luminanceTone(): Double = Hct.fromInt(toArgb()).tone

/** Distance between two tones, for tests that pin the recipe. */
internal fun toneGap(a: Color, b: Color): Double = abs(a.luminanceTone() - b.luminanceTone())

/** The CAM16 chroma of a colour — 0 for any gray. */
internal fun chromaOf(color: Color): Double = Hct.fromInt(color.toArgb()).chroma

/**
 * The swatches a "custom accent" picker draws: one colour every 20° around the HCT
 * hue circle at a mid chroma and tone, plus the four neutrals.
 */
object PrismSeeds {

    /** Hue 0..340 step 20 at chroma 48 / tone 50, then gray, black, white and a soft tint. */
    fun swatches(): List<Color> {
        val hues = (0 until 360 step 20).map { hue ->
            Color(Hct.from(hue.toDouble(), 48.0, 50.0).toInt())
        }
        return hues + listOf(
            Color(Hct.from(0.0, 0.0, 45.0).toInt()),
            Color(Hct.from(0.0, 0.0, 15.0).toInt()),
            Color(Hct.from(0.0, 0.0, 100.0).toInt()),
            Color(Hct.from(220.0, 16.0, 80.0).toInt()),
        )
    }
}
