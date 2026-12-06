package io.github.prism.ui.hct

import kotlin.math.pow

/**
 * Port of `utils/color_utils.js` from @material/material-color-utilities 0.4.0.
 *
 * ARGB values are plain `Int`s holding `0xAARRGGBB`; opaque colors therefore come
 * back negative, which is what every caller in this package expects.
 */
internal object ColorUtils {

    /** Converts RGB components to `0xAARRGGBB`. */
    fun argbFromRgb(red: Int, green: Int, blue: Int): Int =
        (0xFF shl 24) or ((red and 0xFF) shl 16) or ((green and 0xFF) shl 8) or (blue and 0xFF)

    /** Converts linear RGB components (0.0..100.0 each) to `0xAARRGGBB`. */
    fun argbFromLinrgb(linrgb: DoubleArray): Int {
        val r = delinearized(linrgb[0])
        val g = delinearized(linrgb[1])
        val b = delinearized(linrgb[2])
        return argbFromRgb(r, g, b)
    }

    /** The alpha component of an ARGB color, 0..255. */
    fun alphaFromArgb(argb: Int): Int = (argb shr 24) and 0xFF

    /** The red component of an ARGB color, 0..255. */
    fun redFromArgb(argb: Int): Int = (argb shr 16) and 0xFF

    /** The green component of an ARGB color, 0..255. */
    fun greenFromArgb(argb: Int): Int = (argb shr 8) and 0xFF

    /** The blue component of an ARGB color, 0..255. */
    fun blueFromArgb(argb: Int): Int = argb and 0xFF

    /** Converts XYZ to an ARGB color, clipping into the sRGB gamut. */
    fun argbFromXyz(x: Double, y: Double, z: Double): Int {
        val matrix = HctTables.XYZ_TO_SRGB
        val linearR = matrix[0][0] * x + matrix[0][1] * y + matrix[0][2] * z
        val linearG = matrix[1][0] * x + matrix[1][1] * y + matrix[1][2] * z
        val linearB = matrix[2][0] * x + matrix[2][1] * y + matrix[2][2] * z
        val r = delinearized(linearR)
        val g = delinearized(linearG)
        val b = delinearized(linearB)
        return argbFromRgb(r, g, b)
    }

    /** Converts an ARGB color to XYZ. */
    fun xyzFromArgb(argb: Int): DoubleArray {
        val r = linearized(redFromArgb(argb))
        val g = linearized(greenFromArgb(argb))
        val b = linearized(blueFromArgb(argb))
        return MathUtils.matrixMultiply(doubleArrayOf(r, g, b), HctTables.SRGB_TO_XYZ)
    }

    /** Converts an L* value to a grayscale ARGB color. */
    fun argbFromLstar(lstar: Double): Int {
        val y = yFromLstar(lstar)
        val component = delinearized(y)
        return argbFromRgb(component, component, component)
    }

    /** The L* of an ARGB color. */
    fun lstarFromArgb(argb: Int): Double {
        val y = xyzFromArgb(argb)[1]
        return 116.0 * labF(y / 100.0) - 16.0
    }

    /** Converts L* to Y. */
    fun yFromLstar(lstar: Double): Double = 100.0 * labInvf((lstar + 16.0) / 116.0)

    /** Converts Y to L*. */
    fun lstarFromY(y: Double): Double = labF(y / 100.0) * 116.0 - 16.0

    /** Linearizes an sRGB component, 0..255 to 0.0..100.0. */
    fun linearized(rgbComponent: Int): Double {
        val normalized = rgbComponent / 255.0
        return if (normalized <= 0.040449936) {
            normalized / 12.92 * 100.0
        } else {
            ((normalized + 0.055) / 1.055).pow(2.4) * 100.0
        }
    }

    /** Delinearizes a linear RGB component, 0.0..100.0 to 0..255. */
    fun delinearized(rgbComponent: Double): Int {
        val normalized = rgbComponent / 100.0
        val delinearized = if (normalized <= 0.0031308) {
            normalized * 12.92
        } else {
            1.055 * normalized.pow(1.0 / 2.4) - 0.055
        }
        return MathUtils.clampInt(0, 255, MathUtils.roundJs(delinearized * 255.0))
    }

    /** The standard D65 white point, XYZ. */
    fun whitePointD65(): DoubleArray = HctTables.WHITE_POINT_D65

    private fun labF(t: Double): Double {
        val e = 216.0 / 24389.0
        val kappa = 24389.0 / 27.0
        return if (t > e) {
            t.pow(1.0 / 3.0)
        } else {
            (kappa * t + 16) / 116
        }
    }

    private fun labInvf(ft: Double): Double {
        val e = 216.0 / 24389.0
        val kappa = 24389.0 / 27.0
        val ft3 = ft * ft * ft
        return if (ft3 > e) {
            ft3
        } else {
            (116 * ft - 16) / kappa
        }
    }
}
