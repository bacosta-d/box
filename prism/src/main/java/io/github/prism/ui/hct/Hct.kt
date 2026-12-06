package io.github.prism.ui.hct

/**
 * Port of `hct/hct.js` from @material/material-color-utilities 0.4.0.
 *
 * HCT: hue from CAM16, chroma from CAM16, tone from L* in L*a*b*.
 *
 * Unlike Y, L* is linear to human perception, which makes tone a good scale for
 * building tonal palettes: a difference of 40 in tone guarantees a contrast ratio
 * of at least 3.0, and 50 guarantees at least 4.5.
 *
 * Instances created from a color ([fromInt]) keep the exact ARGB they came from,
 * so [toInt] round-trips; instances created from HCT coordinates ([from]) keep the
 * coordinates CAM16 reports for the color those coordinates resolve to, which is
 * what the reference implementation's getters return.
 */
class Hct internal constructor(
    /** A number in degrees, 0 <= hue < 360: red, orange, yellow, green, ... */
    val hue: Double,
    /** Informally, colorfulness. Like saturation in HSL, except perceptually accurate. */
    val chroma: Double,
    /** Lightness, 0..100. */
    val tone: Double,
    /** The ARGB this instance was created from, or null when it has to be solved. */
    private val argb: Int?,
) {

    /** The color as `0xAARRGGBB`. */
    fun toInt(): Int = argb ?: HctSolver.solveToInt(hue, chroma, tone)

    override fun toString(): String =
        "HCT(${MathUtils.roundJs(hue)}, ${MathUtils.roundJs(chroma)}, ${MathUtils.roundJs(tone)})"

    companion object {

        /** HCT of an ARGB color, in the default viewing conditions. */
        fun fromInt(argb: Int): Hct {
            val cam = Cam16.fromInt(argb)
            return Hct(cam.hue, cam.chroma, ColorUtils.lstarFromArgb(argb), argb)
        }

        /**
         * The color with the given hue, chroma and tone.
         *
         * Chroma may decrease: it has a different maximum for every hue and tone.
         */
        fun from(hue: Double, chroma: Double, tone: Double): Hct {
            val argb = HctSolver.solveToInt(hue, chroma, tone)
            val cam = Cam16.fromInt(argb)
            return Hct(cam.hue, cam.chroma, ColorUtils.lstarFromArgb(argb), argb)
        }
    }
}
