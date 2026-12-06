package io.github.prism.ui.hct

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Port of `hct/cam16.js` from @material/material-color-utilities 0.4.0.
 *
 * CAM16, a color appearance model: a color is an ARGB value *plus* the conditions
 * it is observed in. Instances also carry CAM16-UCS coordinates (J*, a*, b*).
 */
internal class Cam16(
    val hue: Double,
    val chroma: Double,
    val j: Double,
    val q: Double,
    val m: Double,
    val s: Double,
    val jstar: Double,
    val astar: Double,
    val bstar: Double,
) {

    /** CAM16-UCS distance to [other]. */
    fun distance(other: Cam16): Double {
        val dJ = jstar - other.jstar
        val dA = astar - other.astar
        val dB = bstar - other.bstar
        val dEPrime = sqrt(dJ * dJ + dA * dA + dB * dB)
        return 1.41 * dEPrime.pow(0.63)
    }

    /** ARGB of this color in the default viewing conditions. */
    fun toInt(): Int = viewed(ViewingConditions.DEFAULT)

    /** ARGB of this color as seen in [viewingConditions]. */
    fun viewed(viewingConditions: ViewingConditions): Int {
        val alpha = if (chroma == 0.0 || j == 0.0) {
            0.0
        } else {
            chroma / sqrt(j / 100.0)
        }
        val t = (alpha / (1.64 - 0.29.pow(viewingConditions.n)).pow(0.73)).pow(1.0 / 0.9)
        val hRad = (hue * PI) / 180.0
        val eHue = 0.25 * (cos(hRad + 2.0) + 3.8)
        val ac = viewingConditions.aw *
            (j / 100.0).pow(1.0 / viewingConditions.c / viewingConditions.z)
        val p1 = eHue * (50000.0 / 13.0) * viewingConditions.nc * viewingConditions.ncb
        val p2 = ac / viewingConditions.nbb
        val hSin = sin(hRad)
        val hCos = cos(hRad)
        val gamma = (23.0 * (p2 + 0.305) * t) /
            (23.0 * p1 + 11.0 * t * hCos + 108.0 * t * hSin)
        val a = gamma * hCos
        val b = gamma * hSin
        val rA = (460.0 * p2 + 451.0 * a + 288.0 * b) / 1403.0
        val gA = (460.0 * p2 - 891.0 * a - 261.0 * b) / 1403.0
        val bA = (460.0 * p2 - 220.0 * a - 6300.0 * b) / 1403.0
        val rCBase = max(0.0, (27.13 * abs(rA)) / (400.0 - abs(rA)))
        val rC = MathUtils.signum(rA) * (100.0 / viewingConditions.fl) * rCBase.pow(1.0 / 0.42)
        val gCBase = max(0.0, (27.13 * abs(gA)) / (400.0 - abs(gA)))
        val gC = MathUtils.signum(gA) * (100.0 / viewingConditions.fl) * gCBase.pow(1.0 / 0.42)
        val bCBase = max(0.0, (27.13 * abs(bA)) / (400.0 - abs(bA)))
        val bC = MathUtils.signum(bA) * (100.0 / viewingConditions.fl) * bCBase.pow(1.0 / 0.42)
        val rF = rC / viewingConditions.rgbD[0]
        val gF = gC / viewingConditions.rgbD[1]
        val bF = bC / viewingConditions.rgbD[2]
        val x = 1.86206786 * rF - 1.01125463 * gF + 0.14918677 * bF
        val y = 0.38752654 * rF + 0.62144744 * gF - 0.00897398 * bF
        val z = -0.01584150 * rF - 0.03412294 * gF + 1.04996444 * bF
        return ColorUtils.argbFromXyz(x, y, z)
    }

    /** XYZ of this color as seen in [viewingConditions]. */
    fun xyzInViewingConditions(viewingConditions: ViewingConditions): DoubleArray {
        val alpha = if (chroma == 0.0 || j == 0.0) {
            0.0
        } else {
            chroma / sqrt(j / 100.0)
        }
        val t = (alpha / (1.64 - 0.29.pow(viewingConditions.n)).pow(0.73)).pow(1.0 / 0.9)
        val hRad = hue * PI / 180.0
        val eHue = 0.25 * (cos(hRad + 2.0) + 3.8)
        val ac = viewingConditions.aw *
            (j / 100.0).pow(1.0 / viewingConditions.c / viewingConditions.z)
        val p1 = eHue * (50000.0 / 13.0) * viewingConditions.nc * viewingConditions.ncb
        val p2 = ac / viewingConditions.nbb
        val hSin = sin(hRad)
        val hCos = cos(hRad)
        val gamma = 23.0 * (p2 + 0.305) * t /
            (23.0 * p1 + 11 * t * hCos + 108.0 * t * hSin)
        val a = gamma * hCos
        val b = gamma * hSin
        val rA = (460.0 * p2 + 451.0 * a + 288.0 * b) / 1403.0
        val gA = (460.0 * p2 - 891.0 * a - 261.0 * b) / 1403.0
        val bA = (460.0 * p2 - 220.0 * a - 6300.0 * b) / 1403.0
        val rCBase = max(0.0, (27.13 * abs(rA)) / (400.0 - abs(rA)))
        val rC = MathUtils.signum(rA) * (100.0 / viewingConditions.fl) * rCBase.pow(1.0 / 0.42)
        val gCBase = max(0.0, (27.13 * abs(gA)) / (400.0 - abs(gA)))
        val gC = MathUtils.signum(gA) * (100.0 / viewingConditions.fl) * gCBase.pow(1.0 / 0.42)
        val bCBase = max(0.0, (27.13 * abs(bA)) / (400.0 - abs(bA)))
        val bC = MathUtils.signum(bA) * (100.0 / viewingConditions.fl) * bCBase.pow(1.0 / 0.42)
        val rF = rC / viewingConditions.rgbD[0]
        val gF = gC / viewingConditions.rgbD[1]
        val bF = bC / viewingConditions.rgbD[2]
        val x = 1.86206786 * rF - 1.01125463 * gF + 0.14918677 * bF
        val y = 0.38752654 * rF + 0.62144744 * gF - 0.00897398 * bF
        val z = -0.01584150 * rF - 0.03412294 * gF + 1.04996444 * bF
        return doubleArrayOf(x, y, z)
    }

    companion object {

        /** CAM16 of an ARGB color in the default viewing conditions. */
        fun fromInt(argb: Int): Cam16 =
            fromIntInViewingConditions(argb, ViewingConditions.DEFAULT)

        /** CAM16 of an ARGB color in [viewingConditions]. */
        fun fromIntInViewingConditions(argb: Int, viewingConditions: ViewingConditions): Cam16 {
            val red = (argb and 0x00ff0000) shr 16
            val green = (argb and 0x0000ff00) shr 8
            val blue = argb and 0x000000ff
            val redL = ColorUtils.linearized(red)
            val greenL = ColorUtils.linearized(green)
            val blueL = ColorUtils.linearized(blue)
            val x = 0.41233895 * redL + 0.35762064 * greenL + 0.18051042 * blueL
            val y = 0.2126 * redL + 0.7152 * greenL + 0.0722 * blueL
            val z = 0.01932141 * redL + 0.11916382 * greenL + 0.95034478 * blueL
            val rC = 0.401288 * x + 0.650173 * y - 0.051461 * z
            val gC = -0.250268 * x + 1.204414 * y + 0.045854 * z
            val bC = -0.002079 * x + 0.048952 * y + 0.953127 * z
            val rD = viewingConditions.rgbD[0] * rC
            val gD = viewingConditions.rgbD[1] * gC
            val bD = viewingConditions.rgbD[2] * bC
            val rAF = ((viewingConditions.fl * abs(rD)) / 100.0).pow(0.42)
            val gAF = ((viewingConditions.fl * abs(gD)) / 100.0).pow(0.42)
            val bAF = ((viewingConditions.fl * abs(bD)) / 100.0).pow(0.42)
            val rA = (MathUtils.signum(rD) * 400.0 * rAF) / (rAF + 27.13)
            val gA = (MathUtils.signum(gD) * 400.0 * gAF) / (gAF + 27.13)
            val bA = (MathUtils.signum(bD) * 400.0 * bAF) / (bAF + 27.13)
            val a = (11.0 * rA + -12.0 * gA + bA) / 11.0
            val b = (rA + gA - 2.0 * bA) / 9.0
            val u = (20.0 * rA + 20.0 * gA + 21.0 * bA) / 20.0
            val p2 = (40.0 * rA + 20.0 * gA + bA) / 20.0
            val atan2Value = atan2(b, a)
            val atanDegrees = (atan2Value * 180.0) / PI
            val hue = MathUtils.sanitizeDegreesDouble(atanDegrees)
            val hueRadians = (hue * PI) / 180.0
            val ac = p2 * viewingConditions.nbb
            val j = 100.0 *
                (ac / viewingConditions.aw).pow(viewingConditions.c * viewingConditions.z)
            val q = (4.0 / viewingConditions.c) * sqrt(j / 100.0) *
                (viewingConditions.aw + 4.0) * viewingConditions.fLRoot
            val huePrime = if (hue < 20.14) hue + 360 else hue
            val eHue = 0.25 * (cos((huePrime * PI) / 180.0 + 2.0) + 3.8)
            val p1 = (50000.0 / 13.0) * eHue * viewingConditions.nc * viewingConditions.ncb
            val t = (p1 * sqrt(a * a + b * b)) / (u + 0.305)
            val alpha = t.pow(0.9) *
                (1.64 - 0.29.pow(viewingConditions.n)).pow(0.73)
            val c = alpha * sqrt(j / 100.0)
            val m = c * viewingConditions.fLRoot
            val s = 50.0 *
                sqrt((alpha * viewingConditions.c) / (viewingConditions.aw + 4.0))
            val jstar = ((1.0 + 100.0 * 0.007) * j) / (1.0 + 0.007 * j)
            val mstar = (1.0 / 0.0228) * ln(1.0 + 0.0228 * m)
            val astar = mstar * cos(hueRadians)
            val bstar = mstar * sin(hueRadians)
            return Cam16(hue, c, j, q, m, s, jstar, astar, bstar)
        }

        /** CAM16 from lightness, chroma and hue, default viewing conditions. */
        fun fromJch(j: Double, c: Double, h: Double): Cam16 =
            fromJchInViewingConditions(j, c, h, ViewingConditions.DEFAULT)

        /** CAM16 from lightness J, chroma C and hue h in [viewingConditions]. */
        fun fromJchInViewingConditions(
            j: Double,
            c: Double,
            h: Double,
            viewingConditions: ViewingConditions,
        ): Cam16 {
            val q = (4.0 / viewingConditions.c) * sqrt(j / 100.0) *
                (viewingConditions.aw + 4.0) * viewingConditions.fLRoot
            val m = c * viewingConditions.fLRoot
            val alpha = c / sqrt(j / 100.0)
            val s = 50.0 *
                sqrt((alpha * viewingConditions.c) / (viewingConditions.aw + 4.0))
            val hueRadians = (h * PI) / 180.0
            val jstar = ((1.0 + 100.0 * 0.007) * j) / (1.0 + 0.007 * j)
            val mstar = (1.0 / 0.0228) * ln(1.0 + 0.0228 * m)
            val astar = mstar * cos(hueRadians)
            val bstar = mstar * sin(hueRadians)
            return Cam16(h, c, j, q, m, s, jstar, astar, bstar)
        }

        /** CAM16 from CAM16-UCS coordinates, default viewing conditions. */
        fun fromUcs(jstar: Double, astar: Double, bstar: Double): Cam16 =
            fromUcsInViewingConditions(jstar, astar, bstar, ViewingConditions.DEFAULT)

        /** CAM16 from CAM16-UCS coordinates in [viewingConditions]. */
        fun fromUcsInViewingConditions(
            jstar: Double,
            astar: Double,
            bstar: Double,
            viewingConditions: ViewingConditions,
        ): Cam16 {
            val a = astar
            val b = bstar
            val m = sqrt(a * a + b * b)
            val mConverted = (exp(m * 0.0228) - 1.0) / 0.0228
            val c = mConverted / viewingConditions.fLRoot
            var h = atan2(b, a) * (180.0 / PI)
            if (h < 0.0) {
                h += 360.0
            }
            val j = jstar / (1 - (jstar - 100) * 0.007)
            return fromJchInViewingConditions(j, c, h, viewingConditions)
        }

        /** CAM16 of a color given in XYZ, viewed in [viewingConditions]. */
        fun fromXyzInViewingConditions(
            x: Double,
            y: Double,
            z: Double,
            viewingConditions: ViewingConditions,
        ): Cam16 {
            val rC = 0.401288 * x + 0.650173 * y - 0.051461 * z
            val gC = -0.250268 * x + 1.204414 * y + 0.045854 * z
            val bC = -0.002079 * x + 0.048952 * y + 0.953127 * z
            val rD = viewingConditions.rgbD[0] * rC
            val gD = viewingConditions.rgbD[1] * gC
            val bD = viewingConditions.rgbD[2] * bC
            val rAF = (viewingConditions.fl * abs(rD) / 100.0).pow(0.42)
            val gAF = (viewingConditions.fl * abs(gD) / 100.0).pow(0.42)
            val bAF = (viewingConditions.fl * abs(bD) / 100.0).pow(0.42)
            val rA = MathUtils.signum(rD) * 400.0 * rAF / (rAF + 27.13)
            val gA = MathUtils.signum(gD) * 400.0 * gAF / (gAF + 27.13)
            val bA = MathUtils.signum(bD) * 400.0 * bAF / (bAF + 27.13)
            val a = (11.0 * rA + -12.0 * gA + bA) / 11.0
            val b = (rA + gA - 2.0 * bA) / 9.0
            val u = (20.0 * rA + 20.0 * gA + 21.0 * bA) / 20.0
            val p2 = (40.0 * rA + 20.0 * gA + bA) / 20.0
            val atan2Value = atan2(b, a)
            val atanDegrees = atan2Value * 180.0 / PI
            val hue = if (atanDegrees < 0) {
                atanDegrees + 360.0
            } else if (atanDegrees >= 360) {
                atanDegrees - 360.0
            } else {
                atanDegrees
            }
            val hueRadians = hue * PI / 180.0
            val ac = p2 * viewingConditions.nbb
            val j = 100.0 *
                (ac / viewingConditions.aw).pow(viewingConditions.c * viewingConditions.z)
            val q = (4.0 / viewingConditions.c) * sqrt(j / 100.0) *
                (viewingConditions.aw + 4.0) * viewingConditions.fLRoot
            val huePrime = if (hue < 20.14) hue + 360 else hue
            val eHue = (1.0 / 4.0) * (cos(huePrime * PI / 180.0 + 2.0) + 3.8)
            val p1 = 50000.0 / 13.0 * eHue * viewingConditions.nc * viewingConditions.ncb
            val t = p1 * sqrt(a * a + b * b) / (u + 0.305)
            val alpha = t.pow(0.9) *
                (1.64 - 0.29.pow(viewingConditions.n)).pow(0.73)
            val c = alpha * sqrt(j / 100.0)
            val m = c * viewingConditions.fLRoot
            val s = 50.0 *
                sqrt((alpha * viewingConditions.c) / (viewingConditions.aw + 4.0))
            val jstar = (1.0 + 100.0 * 0.007) * j / (1.0 + 0.007 * j)
            val mstar = ln(1.0 + 0.0228 * m) / 0.0228
            val astar = mstar * cos(hueRadians)
            val bstar = mstar * sin(hueRadians)
            return Cam16(hue, c, j, q, m, s, jstar, astar, bstar)
        }
    }
}
