package io.github.prism.ui.color

import io.github.prism.ui.hct.Hct
import io.github.prism.ui.hct.MathUtils
import io.github.prism.ui.hct.TonalPalette
import kotlin.math.abs

/**
 * Port of `palettes/tonal_palette.js` from @material/material-color-utilities
 * 0.4.0.
 *
 * A tonal palette is one hue and chroma with every tone: the same colour, darker
 * and lighter, plus the key colour the reference solves for it. The HCT side
 * lives in [io.github.prism.ui.hct.TonalPalette]; this class adds what that port
 * leaves out — the lazily solved [keyColor] and the yellow exception at T99 — so
 * the HCT package stays untouched.
 *
 * @param hue the CAM16 hue of every colour in the palette, in degrees.
 * @param chroma the CAM16 chroma of every colour in the palette; may be clamped
 *   per tone by gamut mapping.
 * @param keyColorOverride the key colour, when the palette was built from a
 *   colour that already has one.
 */
class CoreTonalPalette(
    val hue: Double,
    val chroma: Double,
    private val keyColorOverride: Hct? = null,
) {

    /**
     * A colour that represents the hue and chroma of the whole palette: the first
     * tone from T50 that reaches the requested chroma.
     *
     * Solved on first use, because it costs a binary search over tones and no
     * colour role needs it.
     */
    val keyColor: Hct by lazy(LazyThreadSafetyMode.PUBLICATION) {
        keyColorOverride ?: KeyColor(hue, chroma).create()
    }

    /** Solved tones, keyed by the exact bits of the requested tone. */
    private var cache: Map<Long, Int> = emptyMap()

    /** The colour of [tone] in this palette, as `0xAARRGGBB`. */
    fun tone(tone: Double): Int {
        val key = tone.toRawBits()
        cache[key]?.let { return it }
        val value = PaletteTones.argb(hue, chroma, tone)
        cache = cache + (key to value)
        return value
    }

    /** The colour of [tone] in this palette, as HCT. */
    fun getHct(tone: Double): Hct = Hct.fromInt(tone(tone))

    override fun toString(): String = "CoreTonalPalette($hue, $chroma)"

    companion object {

        /** The palette of [argb]: its own hue and chroma, and itself as key. */
        fun fromInt(argb: Int): CoreTonalPalette = fromHct(Hct.fromInt(argb))

        /** The palette a colour belongs to: its own hue and chroma. */
        fun fromHct(hct: Hct): CoreTonalPalette =
            CoreTonalPalette(hct.hue, hct.chroma, hct)

        /** A palette of the given CAM16 hue and chroma, key colour solved lazily. */
        fun fromHueAndChroma(hue: Double, chroma: Double): CoreTonalPalette =
            CoreTonalPalette(hue, chroma)
    }
}

/**
 * The tone rules of `palettes/tonal_palette.js`, over a bare hue and chroma.
 *
 * Shared by [CoreTonalPalette] and [DynamicColor], which holds
 * [io.github.prism.ui.hct.TonalPalette]s rather than [CoreTonalPalette]s.
 */
internal object PaletteTones {

    /** The chroma the key colour search asks for, large enough to always clamp. */
    private const val MAX_CHROMA_VALUE = 200.0

    /** Whether [hue] is in the yellow band, 105 to 125 degrees. */
    fun isYellow(hue: Double): Boolean = hue >= 105.0 && hue < 125.0

    /**
     * The colour of [tone] at [hue] and [chroma].
     *
     * T99 of a yellow palette is the average of T98 and T100: HCT solves T99 to a
     * darker colour than both, which reads as a step backwards next to T100.
     */
    fun argb(hue: Double, chroma: Double, tone: Double): Int {
        if (tone == 99.0 && isYellow(hue)) {
            return averageArgb(argb(hue, chroma, 98.0), argb(hue, chroma, 100.0))
        }
        return Hct.from(hue, chroma, tone).toInt()
    }

    /**
     * The colour of [tone] in [palette], with the same yellow exception.
     *
     * Goes through the palette's own memoization, because solving HCT is the
     * expensive part of building a scheme and every role asks for its palette twice
     * (once as a colour, once as a cache entry).
     */
    fun argbOf(palette: TonalPalette, tone: Double): Int =
        if (tone == 99.0 && isYellow(palette.hue)) {
            averageArgb(palette.get(98.0), palette.get(100.0))
        } else {
            palette.get(tone)
        }

    /** The per-channel average of two colours, rounded the way JavaScript does. */
    fun averageArgb(argb1: Int, argb2: Int): Int {
        val red1 = (argb1 shr 16) and 0xFF
        val green1 = (argb1 shr 8) and 0xFF
        val blue1 = argb1 and 0xFF
        val red2 = (argb2 shr 16) and 0xFF
        val green2 = (argb2 shr 8) and 0xFF
        val blue2 = argb2 and 0xFF
        val red = MathUtils.roundJs((red1 + red2) / 2.0)
        val green = MathUtils.roundJs((green1 + green2) / 2.0)
        val blue = MathUtils.roundJs((blue1 + blue2) / 2.0)
        return (0xFF shl 24) or ((red and 255) shl 16) or ((green and 255) shl 8) or (blue and 255)
    }

    /** The largest chroma a tone can hold at [hue], found by asking HCT to clamp. */
    fun maxChroma(hue: Double, tone: Double): Double =
        Hct.from(hue, MAX_CHROMA_VALUE, tone).chroma
}

/**
 * The key colour of a palette: the first tone, starting from T50, that matches the
 * requested hue and chroma.
 */
internal class KeyColor(private val hue: Double, private val requestedChroma: Double) {

    /** Tones already searched, so the binary search solves each tone once. */
    private val chromaCache = HashMap<Double, Double>()

    /**
     * The key colour: the tone closest to the T50 pivot that still reaches
     * [requestedChroma].
     *
     * T50 is the pivot because it has the most chroma available on average, so it
     * is the most likely to have a direct answer.
     */
    fun create(): Hct {
        val pivotTone = 50
        val toneStepSize = 1
        // Accept values slightly under the requested chroma.
        val epsilon = 0.01
        var lowerTone = 0
        var upperTone = 100
        while (lowerTone < upperTone) {
            val midTone = (lowerTone + upperTone) / 2
            val isAscending = maxChroma(midTone) < maxChroma(midTone + toneStepSize)
            val sufficientChroma = maxChroma(midTone) >= requestedChroma - epsilon
            if (sufficientChroma) {
                // Either range holds the answer; search the one nearer the pivot.
                if (abs(lowerTone - pivotTone) <
                    abs(upperTone - pivotTone)
                ) {
                    upperTone = midTone
                } else {
                    if (lowerTone == midTone) {
                        return Hct.from(hue, requestedChroma, lowerTone.toDouble())
                    }
                    lowerTone = midTone
                }
            } else if (isAscending) {
                // Follow the direction of the chroma peak.
                lowerTone = midTone + toneStepSize
            } else {
                // Keep midTone: it may be the peak.
                upperTone = midTone
            }
        }
        return Hct.from(hue, requestedChroma, lowerTone.toDouble())
    }

    /** The largest chroma [tone] can hold at this hue, memoized. */
    private fun maxChroma(tone: Int): Double = chromaCache.getOrPut(tone.toDouble()) {
        PaletteTones.maxChroma(hue, tone.toDouble())
    }
}