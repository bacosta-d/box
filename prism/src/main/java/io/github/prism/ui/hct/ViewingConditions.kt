package io.github.prism.ui.hct

import kotlin.math.PI
import kotlin.math.cbrt
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Port of `hct/viewing_conditions.js` from @material/material-color-utilities 0.4.0.
 *
 * Caches the intermediate values of the CAM16 conversion that depend only on how
 * the color is observed.
 */
internal class ViewingConditions(
    val n: Double,
    val aw: Double,
    val nbb: Double,
    val ncb: Double,
    val c: Double,
    val nc: Double,
    val rgbD: DoubleArray,
    val fl: Double,
    val fLRoot: Double,
    val z: Double,
) {

    companion object {

        /** sRGB-like viewing conditions, the JS `ViewingConditions.DEFAULT`. */
        val DEFAULT: ViewingConditions = make()

        /**
         * Builds viewing conditions from physically meaningful parameters.
         *
         * @param whitePoint white point in XYZ; defaults to D65.
         * @param adaptingLuminance luminance of the adapting field; defaults to 200 lux.
         * @param backgroundLstar L* of the area surrounding the color.
         * @param surround 0 is pitch dark, 2.0 means no difference between the
         *     lighting on the color and around it.
         * @param discountingIlluminant whether the eye accounts for the tint of the
         *     ambient lighting.
         */
        fun make(
            whitePoint: DoubleArray = ColorUtils.whitePointD65(),
            adaptingLuminance: Double = (200.0 / PI) * ColorUtils.yFromLstar(50.0) / 100.0,
            backgroundLstar: Double = 50.0,
            surround: Double = 2.0,
            discountingIlluminant: Boolean = false,
        ): ViewingConditions {
            val xyz = whitePoint
            val rW = xyz[0] * 0.401288 + xyz[1] * 0.650173 + xyz[2] * -0.051461
            val gW = xyz[0] * -0.250268 + xyz[1] * 1.204414 + xyz[2] * 0.045854
            val bW = xyz[0] * -0.002079 + xyz[1] * 0.048952 + xyz[2] * 0.953127
            val f = 0.8 + surround / 10.0
            val c = if (f >= 0.9) {
                MathUtils.lerp(0.59, 0.69, (f - 0.9) * 10.0)
            } else {
                MathUtils.lerp(0.525, 0.59, (f - 0.8) * 10.0)
            }
            var d = if (discountingIlluminant) {
                1.0
            } else {
                f * (1.0 - (1.0 / 3.6) * exp((-adaptingLuminance - 42.0) / 92.0))
            }
            d = if (d > 1.0) 1.0 else if (d < 0.0) 0.0 else d
            val nc = f
            val rgbD = doubleArrayOf(
                d * (100.0 / rW) + 1.0 - d,
                d * (100.0 / gW) + 1.0 - d,
                d * (100.0 / bW) + 1.0 - d,
            )
            val k = 1.0 / (5.0 * adaptingLuminance + 1.0)
            val k4 = k * k * k * k
            val k4F = 1.0 - k4
            val fl = k4 * adaptingLuminance +
                0.1 * k4F * k4F * cbrt(5.0 * adaptingLuminance)
            val n = ColorUtils.yFromLstar(backgroundLstar) / whitePoint[1]
            val z = 1.48 + sqrt(n)
            val nbb = 0.725 / n.pow(0.2)
            val ncb = nbb
            val rgbAFactors = doubleArrayOf(
                ((fl * rgbD[0] * rW) / 100.0).pow(0.42),
                ((fl * rgbD[1] * gW) / 100.0).pow(0.42),
                ((fl * rgbD[2] * bW) / 100.0).pow(0.42),
            )
            val rgbA = doubleArrayOf(
                (400.0 * rgbAFactors[0]) / (rgbAFactors[0] + 27.13),
                (400.0 * rgbAFactors[1]) / (rgbAFactors[1] + 27.13),
                (400.0 * rgbAFactors[2]) / (rgbAFactors[2] + 27.13),
            )
            val aw = (2.0 * rgbA[0] + rgbA[1] + 0.05 * rgbA[2]) * nbb
            return ViewingConditions(
                n = n,
                aw = aw,
                nbb = nbb,
                ncb = ncb,
                c = c,
                nc = nc,
                rgbD = rgbD,
                fl = fl,
                fLRoot = fl.pow(0.25),
                z = z,
            )
        }
    }
}
