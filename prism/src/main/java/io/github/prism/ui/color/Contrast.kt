package io.github.prism.ui.color

import io.github.prism.ui.hct.ColorUtils
import kotlin.math.abs

/**
 * Port of `contrast/contrast.js` from @material/material-color-utilities 0.4.0.
 *
 * Contrast ratio is calculated from XYZ's Y. When linearized to match human
 * perception, Y becomes HCT's tone and L*a*b*'s L*; informally, this is the
 * lightness of a colour. Every method here speaks in tones, T in HCT.
 */
object Contrast {

    /**
     * The contrast ratio of two tones, which ranges from 1 to 21.
     *
     * Tones outside 0 to 100 are clamped, exactly like the reference
     * implementation.
     */
    fun ratioOfTones(toneA: Double, toneB: Double): Double {
        val a = toneA.coerceIn(0.0, 100.0)
        val b = toneB.coerceIn(0.0, 100.0)
        return ratioOfYs(ColorUtils.yFromLstar(a), ColorUtils.yFromLstar(b))
    }

    /** The contrast ratio of two luminance values. */
    fun ratioOfYs(y1: Double, y2: Double): Double {
        // Not max/min: the reference compares with `===` and swaps only then, and
        // carrying that over keeps equal-Y behaviour identical.
        val lighter = if (y1 > y2) y1 else y2
        val darker = if (lighter == y2) y1 else y2
        return (lighter + 5.0) / (darker + 5.0)
    }

    /**
     * The tone at or above [tone] that reaches [ratio] against it, or -1 when
     * [tone] cannot reach [ratio] by going lighter.
     */
    fun lighter(tone: Double, ratio: Double): Double {
        if (tone < 0.0 || tone > 100.0) {
            return -1.0
        }
        val darkY = ColorUtils.yFromLstar(tone)
        val lightY = ratio * (darkY + 5.0) - 5.0
        val realContrast = ratioOfYs(lightY, darkY)
        val delta = abs(realContrast - ratio)
        if (realContrast < ratio && delta > 0.04) {
            return -1.0
        }
        // Gamut mapping needs a range of tones, so darken slightly to keep the
        // ratio once the colour has been squeezed into sRGB.
        val returnValue = ColorUtils.lstarFromY(lightY) + 0.4
        if (returnValue < 0.0 || returnValue > 100.0) {
            return -1.0
        }
        return returnValue
    }

    /**
     * The tone at or below [tone] that reaches [ratio] against it, or -1 when
     * [tone] cannot reach [ratio] by going darker.
     */
    fun darker(tone: Double, ratio: Double): Double {
        if (tone < 0.0 || tone > 100.0) {
            return -1.0
        }
        val lightY = ColorUtils.yFromLstar(tone)
        val darkY = ((lightY + 5.0) / ratio) - 5.0
        val realContrast = ratioOfYs(lightY, darkY)
        val delta = abs(realContrast - ratio)
        if (realContrast < ratio && delta > 0.04) {
            return -1.0
        }
        val returnValue = ColorUtils.lstarFromY(darkY) - 0.4
        if (returnValue < 0.0 || returnValue > 100.0) {
            return -1.0
        }
        return returnValue
    }

    /**
     * [lighter], but falling back to 100 when the ratio cannot be reached there.
     *
     * Unsafe in the sense that the answer is always a valid tone, yet may still
     * fall short of [ratio]: nothing is lighter than T100.
     */
    fun lighterUnsafe(tone: Double, ratio: Double): Double {
        val lighterSafe = lighter(tone, ratio)
        return if (lighterSafe < 0.0) 100.0 else lighterSafe
    }

    /**
     * [darker], but falling back to 0 when the ratio cannot be reached there.
     *
     * Unsafe in the sense that the answer is always a valid tone, yet may still
     * fall short of [ratio]: nothing is darker than T0.
     */
    fun darkerUnsafe(tone: Double, ratio: Double): Double {
        val darkerSafe = darker(tone, ratio)
        return if (darkerSafe < 0.0) 0.0 else darkerSafe
    }
}