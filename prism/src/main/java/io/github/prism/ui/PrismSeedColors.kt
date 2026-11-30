package io.github.prism.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * How the seed is read into a scheme — `ColorStyle` in `prism_ui/lib/color.dart`.
 *
 * - [Vivid]: the seed is the accent, the surfaces are near gray (chroma ≤ 3). The default.
 * - [Tinted]: the same accent, but every surface takes the seed's hue at a sixth of its
 *   chroma, capped at 10, so the whole page is washed with it.
 * - [Soft]: Material's tonal-spot reading — the accent is muted (chroma ≤ 36), surfaces
 *   stay near gray.
 * - [Monochrome]: no chroma at all; the accent is a tone, surfaces are gray.
 */
enum class PrismColorStyle { Vivid, Tinted, Soft, Monochrome }

/**
 * Builds a scheme from any seed, at runtime.
 *
 * The design's own generator (`tools/palette.mjs`, HCT via material-color-utilities) is
 * the reference for the four bundled palettes; this is the same recipe computed on the
 * device, where only CIE Lab is available (no CAM16). Tone is L\* in both, and a neutral
 * at chroma ≤ 3 reads the same either way, so surfaces land where the design puts them
 * (94 / 98 / 90 light, 6 / 15 / 21 / 27 dark) and only the small hue cast differs a
 * little. Accents keep the seed's chroma and just take the clamped tone.
 */
object PrismSeedColors {

    private const val SURFACE_CHROMA = 3.0
    private const val PAPER_CHROMA = 1.5
    private const val PRIMARY_CONTAINER_CHROMA = 48.0
    private const val STATUS_CONTAINER_CHROMA = 16.0
    private const val DARK_ON_SURFACE_TONE = 97.0
    private const val TINT_DIVISOR = 6.0
    private const val MAX_TINT_CHROMA = 10.0
    private const val MONO_ACCENT_TONE = 40.0

    fun of(
        seed: Color,
        dark: Boolean,
        style: PrismColorStyle = PrismColorStyle.Vivid,
        pureBlack: Boolean = false,
    ): PrismColors {
        val lab = Lab.fromArgb(seed.toArgb())
        // HCT tone is L*, and that is what the tone clamps below are written in.
        val seedTone = lab.l
        val accentTone = if (dark) {
            (seedTone + 3.0).coerceIn(50.0, 75.0)
        } else {
            seedTone.coerceIn(35.0, 60.0)
        }
        val seedChroma = hypot(lab.a, lab.b)
        val hue = atan2(lab.b, lab.a)

        fun tone(t: Double, chroma: Double) = Lab(t, chroma * cos(hue), chroma * sin(hue)).toArgb()

        val accent = when (style) {
            PrismColorStyle.Vivid, PrismColorStyle.Tinted -> {
                if (abs(accentTone - seedTone) < 0.01) seed.toArgb() else tone(accentTone, seedChroma)
            }
            PrismColorStyle.Soft -> tone(dark.let { if (it) 80.0 else 40.0 }, seedChroma.coerceAtMost(36.0))
            PrismColorStyle.Monochrome -> {
                Lab(if (dark) 80.0 else MONO_ACCENT_TONE, 0.0, 0.0).toArgb()
            }
        }
        val onAccent = if (style == PrismColorStyle.Monochrome) {
            Lab(if (dark) 20.0 else 100.0, 0.0, 0.0).toArgb()
        } else if (accentTone <= 60.0) {
            0xFFFFFFFF.toInt()
        } else {
            tone(10.0, seedChroma.coerceAtMost(PRIMARY_CONTAINER_CHROMA))
        }

        val surfaceChroma = when (style) {
            PrismColorStyle.Monochrome -> 0.0
            PrismColorStyle.Tinted -> (seedChroma / TINT_DIVISOR).coerceIn(0.0, MAX_TINT_CHROMA)
            else -> SURFACE_CHROMA
        }
        val paperChroma = when (style) {
            PrismColorStyle.Monochrome -> 0.0
            PrismColorStyle.Tinted -> surfaceChroma.coerceAtMost(MAX_TINT_CHROMA) * 0.5
            else -> PAPER_CHROMA
        }
        fun surface(t: Double, chroma: Double = surfaceChroma) = tone(t, chroma)

        // Pure black: the page goes to #000 and every level above it drops by the page's tone.
        val shift = if (dark && pureBlack) 6.0 else 0.0
        fun darkTone(t: Double) = (t - shift).coerceAtLeast(0.0)

        val secondaryChroma = when (style) {
            PrismColorStyle.Monochrome -> 0.0
            PrismColorStyle.Soft -> 16.0
            else -> (seedChroma * 0.5).coerceAtLeast(seedChroma - 32.0).coerceAtLeast(0.0)
        }
        val tertiaryHue = hue + Math.toRadians(60.0)

        fun secondary(t: Double) = Lab(t, secondaryChroma * cos(hue), secondaryChroma * sin(hue)).toArgb()

        fun tertiary(t: Double) = Lab(
            t,
            seedChroma * cos(tertiaryHue),
            seedChroma * sin(tertiaryHue),
        ).toArgb()

        return PrismColors(
            dark = dark,
            primary = Color(accent),
            onPrimary = Color(onAccent),
            primaryContainer = Color(tone(if (dark) 30.0 else 90.0, seedChroma.coerceAtMost(PRIMARY_CONTAINER_CHROMA))),
            onPrimaryContainer = Color(tone(if (dark) 90.0 else 30.0, seedChroma.coerceAtMost(PRIMARY_CONTAINER_CHROMA))),
            secondary = Color(secondary(if (dark) 80.0 else 40.0)),
            onSecondary = Color(secondary(if (dark) 20.0 else 100.0)),
            secondaryContainer = Color(secondary(if (dark) 30.0 else 90.0)),
            onSecondaryContainer = Color(secondary(if (dark) 90.0 else 10.0)),
            tertiary = Color(tertiary(if (dark) 80.0 else 40.0)),
            onTertiary = Color(tertiary(if (dark) 20.0 else 100.0)),
            surface = Color(if (dark) surface(darkTone(6.0)) else surface(98.0, paperChroma)),
            surfaceDim = Color(if (dark) surface(darkTone(6.0)) else surface(87.0)),
            surfaceBright = Color(if (dark) surface(darkTone(24.0)) else surface(98.0, paperChroma)),
            surfaceContainerLowest = Color(if (dark) surface(darkTone(4.0)) else surface(100.0)),
            surfaceContainerLow = Color(if (dark) surface(darkTone(10.0)) else surface(96.0)),
            surfaceContainer = Color(if (dark) surface(darkTone(15.0)) else surface(94.0)),
            surfaceContainerHigh = Color(if (dark) surface(darkTone(21.0)) else surface(92.0)),
            surfaceContainerHighest = Color(if (dark) surface(darkTone(27.0)) else surface(90.0)),
            onSurface = Color(tone(if (dark) DARK_ON_SURFACE_TONE else 10.0, seedChroma / 8.0)),
            onSurfaceVariant = Color(tone(if (dark) 80.0 else 30.0, seedChroma / 8.0 + 4.0)),
            outline = Color(tone(if (dark) 60.0 else 50.0, seedChroma / 8.0 + 4.0)),
            outlineVariant = Color(tone(if (dark) 30.0 else 80.0, 4.0)),
            // Error, success and warning ignore the seed: fixed palettes, like Material's error.
            error = Color(if (dark) 0xFFFFB4AB.toInt() else 0xFFBA1A1A.toInt()),
            onError = Color(if (dark) 0xFF690005.toInt() else 0xFFFFFFFF.toInt()),
            errorContainer = Color(if (dark) 0xFF93000A.toInt() else 0xFFFFDAD6.toInt()),
            onErrorContainer = Color(if (dark) 0xFFFFDAD6.toInt() else 0xFF410002.toInt()),
            success = Color(if (dark) 0xFF78DC77.toInt() else 0xFF006E1C.toInt()),
            onSuccess = Color(if (dark) 0xFF00390A.toInt() else 0xFFFFFFFF.toInt()),
            successContainer = Color(if (dark) 0xFF005313.toInt() else 0xFFD5E8CF.toInt()),
            onSuccessContainer = Color(if (dark) 0xFF94F990.toInt() else 0xFF005313.toInt()),
            warning = Color(if (dark) 0xFFFFB870.toInt() else 0xFF8B5000.toInt()),
            onWarning = Color(if (dark) 0xFF4A2800.toInt() else 0xFFFFFFFF.toInt()),
            warningContainer = Color(if (dark) 0xFF59422C.toInt() else 0xFFFFDCBE.toInt()),
            onWarningContainer = Color(if (dark) 0xFFFFDCBE.toInt() else 0xFF693C00.toInt()),
            destructive = Color(if (dark) 0xFFFF4245.toInt() else 0xFFFF383C.toInt()),
            scrim = if (dark) Color(0x7A000000) else Color(0x33000000),
        )
    }

    /** The seed a platform dynamic colour would give, so a wallpaper-tinted app can follow it. */
    fun tintSeed(seed: Color, amount: Double): Color {
        val lab = Lab.fromArgb(seed.toArgb())
        return Color(Lab(lab.l, lab.a * amount, lab.b * amount).toArgb())
    }
}

/** CIE Lab (D65) — the one perceptual space Compose can reach without a colour library. */
private data class Lab(val l: Double, val a: Double, val b: Double) {

    fun toArgb(): Int {
        val fy = (l + 16.0) / 116.0
        val fx = fy + a / 500.0
        val fz = fy - b / 200.0
        fun inv(t: Double): Double {
            val t3 = t * t * t
            return if (t3 > 0.008856) t3 else (t - 16.0 / 116.0) / 7.787
        }
        val x = 0.95047 * inv(fx)
        val y = inv(fy)
        val z = 1.08883 * inv(fz)
        val r = 3.2406 * x - 1.5372 * y - 0.4986 * z
        val g = -0.9689 * x + 1.8758 * y + 0.0415 * z
        val bl = 0.0557 * x - 0.2040 * y + 1.0570 * z
        fun gamma(c: Double): Double {
            val v = c.coerceIn(0.0, 1.0)
            return if (v <= 0.0031308) 12.92 * v else 1.055 * v.pow(1.0 / 2.4) - 0.055
        }
        val ri = (gamma(r) * 255.0).toInt().coerceIn(0, 255)
        val gi = (gamma(g) * 255.0).toInt().coerceIn(0, 255)
        val bi = (gamma(bl) * 255.0).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
    }

    companion object {
        fun fromArgb(argb: Int): Lab {
            fun lin(c: Int): Double {
                val v = c / 255.0
                return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
            }
            val r = lin((argb shr 16) and 0xFF)
            val g = lin((argb shr 8) and 0xFF)
            val b = lin(argb and 0xFF)
            val x = (0.4124 * r + 0.3576 * g + 0.1805 * b) / 0.95047
            val y = 0.2126 * r + 0.7152 * g + 0.0722 * b
            val z = (0.0193 * r + 0.1192 * g + 0.9505 * b) / 1.08883
            fun f(t: Double): Double =
                if (t > 0.008856) t.pow(1.0 / 3.0) else (7.787 * t + 16.0 / 116.0)
            val fx = f(x)
            val fy = f(y)
            val fz = f(z)
            return Lab(
                l = 116.0 * fy - 16.0,
                a = 500.0 * (fx - fy),
                b = 200.0 * (fy - fz),
            )
        }
    }
}

/** Convenience: the seed the platform's dynamic colour hands a Material scheme. */
fun Color.luminanceTone(): Double = Lab.fromArgb(this.toArgb()).l

/** Distance between two tones, for tests that pin the recipe. */
internal fun toneGap(a: Color, b: Color): Double = abs(Lab.fromArgb(a.toArgb()).l - Lab.fromArgb(b.toArgb()).l)

/** A rough chroma read, used by the style tests. */
internal fun chromaOf(color: Color): Double {
    val lab = Lab.fromArgb(color.toArgb())
    return sqrt(lab.a * lab.a + lab.b * lab.b)
}
