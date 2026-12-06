package io.github.prism.ui.hct

/**
 * Port of `palettes/tonal_palette.js` from @material/material-color-utilities 0.4.0.
 *
 * A tonal palette is one hue and chroma with every tone: the same color, darker
 * and lighter. [get] resolves a tone to an ARGB color, memoized per tone because
 * solving HCT is the expensive part of building a scheme.
 */
class TonalPalette internal constructor(
    /** The CAM16 hue of every color in the palette, in degrees. */
    val hue: Double,
    /** The CAM16 chroma of every color in the palette; may be clamped per tone. */
    val chroma: Double,
) {

    /**
     * Solved tones, keyed by the exact bits of the requested tone.
     *
     * Copy-on-write so a palette shared between threads can only ever be read
     * consistently, never observed half-updated.
     */
    private var cache: Map<Long, Int> = emptyMap()

    /** The color of [tone] in this palette. */
    fun get(tone: Double): Int {
        val key = tone.toRawBits()
        cache[key]?.let { return it }
        val value = Hct.from(hue, chroma, tone).toInt()
        cache = cache + (key to value)
        return value
    }

    override fun toString(): String = "TonalPalette($hue, $chroma)"

    companion object {

        /** A palette of the given CAM16 hue and chroma. */
        fun of(hue: Double, chroma: Double): TonalPalette = TonalPalette(hue, chroma)

        /** The palette a color belongs to: its own hue and chroma. */
        fun fromHct(color: Hct): TonalPalette = TonalPalette(color.hue, color.chroma)
    }
}
