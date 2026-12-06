package io.github.prism.ui.hct

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Port of `hct/hct_solver.js` from @material/material-color-utilities 0.4.0.
 *
 * Solves the HCT equation: finds the sRGB color with a given hue, chroma and L*.
 * The fast path inverts CAM16 directly and Newton-iterates on Y; when the answer
 * lies outside the gamut the request is satisfied on the gamut boundary by
 * bisecting the polygon where the Y plane cuts the linear RGB cube.
 */
internal object HctSolver {

    private val SCALED_DISCOUNT_FROM_LINRGB: Array<DoubleArray> =
        HctTables.SCALED_DISCOUNT_FROM_LINRGB
    private val LINRGB_FROM_SCALED_DISCOUNT: Array<DoubleArray> =
        HctTables.LINRGB_FROM_SCALED_DISCOUNT
    private val Y_FROM_LINRGB: DoubleArray = HctTables.Y_FROM_LINRGB
    private val CRITICAL_PLANES: DoubleArray = HctTables.CRITICAL_PLANES

    /** Sanitizes a small enough angle in radians to a coterminal angle in 0..2pi. */
    fun sanitizeRadians(angle: Double): Double = (angle + PI * 8) % (PI * 2)

    /** Delinearizes a linear RGB component, 0.0..100.0 to 0.0..255.0. */
    fun trueDelinearized(rgbComponent: Double): Double {
        val normalized = rgbComponent / 100.0
        val delinearized = if (normalized <= 0.0031308) {
            normalized * 12.92
        } else {
            1.055 * normalized.pow(1.0 / 2.4) - 0.055
        }
        return delinearized * 255.0
    }

    /** The chromatic adaptation function, sign-preserving. */
    fun chromaticAdaptation(component: Double): Double {
        val af = abs(component).pow(0.42)
        return MathUtils.signum(component) * 400.0 * af / (af + 27.13)
    }

    /** The hue of a linear RGB color in CAM16, in radians. */
    fun hueOf(linrgb: DoubleArray): Double {
        val scaledDiscount = MathUtils.matrixMultiply(linrgb, SCALED_DISCOUNT_FROM_LINRGB)
        val rA = chromaticAdaptation(scaledDiscount[0])
        val gA = chromaticAdaptation(scaledDiscount[1])
        val bA = chromaticAdaptation(scaledDiscount[2])
        // redness-greenness
        val a = (11.0 * rA + -12.0 * gA + bA) / 11.0
        // yellowness-blueness
        val b = (rA + gA - 2.0 * bA) / 9.0
        return atan2(b, a)
    }

    /** Whether [a], [b], [c] appear in that cyclic order on the hue circle. */
    fun areInCyclicOrder(a: Double, b: Double, c: Double): Boolean {
        val deltaAB = sanitizeRadians(b - a)
        val deltaAC = sanitizeRadians(c - a)
        return deltaAB < deltaAC
    }

    /** Solves the lerp equation: a t such that lerp(source, target, t) = mid. */
    fun intercept(source: Double, mid: Double, target: Double): Double =
        (mid - source) / (target - source)

    /** Linear interpolation between two points in linear RGB. */
    fun lerpPoint(source: DoubleArray, t: Double, target: DoubleArray): DoubleArray =
        doubleArrayOf(
            source[0] + (target[0] - source[0]) * t,
            source[1] + (target[1] - source[1]) * t,
            source[2] + (target[2] - source[2]) * t,
        )

    /**
     * The point of segment [source]..[target] whose [axis] coordinate is [coordinate].
     *
     * @param axis 0 for R, 1 for G, 2 for B.
     */
    fun setCoordinate(
        source: DoubleArray,
        coordinate: Double,
        target: DoubleArray,
        axis: Int,
    ): DoubleArray {
        val t = intercept(source[axis], coordinate, target[axis])
        return lerpPoint(source, t, target)
    }

    /** Whether [x] is inside the cube, on all three axes. */
    fun isBounded(x: Double): Boolean = 0.0 <= x && x <= 100.0

    /**
     * The [n]th (0-based, 0..11) possible vertex of the polygon where the y plane
     * cuts the linear RGB cube, or [-1, -1, -1] when that vertex is outside the cube.
     */
    fun nthVertex(y: Double, n: Int): DoubleArray {
        val kR = Y_FROM_LINRGB[0]
        val kG = Y_FROM_LINRGB[1]
        val kB = Y_FROM_LINRGB[2]
        val coordA = if (n % 4 <= 1) 0.0 else 100.0
        val coordB = if (n % 2 == 0) 0.0 else 100.0
        return if (n < 4) {
            val g = coordA
            val b = coordB
            val r = (y - g * kG - b * kB) / kR
            if (isBounded(r)) doubleArrayOf(r, g, b) else doubleArrayOf(-1.0, -1.0, -1.0)
        } else if (n < 8) {
            val b = coordA
            val r = coordB
            val g = (y - r * kR - b * kB) / kG
            if (isBounded(g)) doubleArrayOf(r, g, b) else doubleArrayOf(-1.0, -1.0, -1.0)
        } else {
            val r = coordA
            val g = coordB
            val b = (y - r * kR - g * kG) / kB
            if (isBounded(b)) doubleArrayOf(r, g, b) else doubleArrayOf(-1.0, -1.0, -1.0)
        }
    }

    /**
     * Finds the segment of the y-plane polygon that contains [targetHue].
     *
     * @return Two linear RGB coordinates, the endpoints of that segment.
     */
    fun bisectToSegment(y: Double, targetHue: Double): Array<DoubleArray> {
        var left = doubleArrayOf(-1.0, -1.0, -1.0)
        var right = left
        var leftHue = 0.0
        var rightHue = 0.0
        var initialized = false
        var uncut = true
        for (n in 0 until 12) {
            val mid = nthVertex(y, n)
            if (mid[0] < 0) {
                continue
            }
            val midHue = hueOf(mid)
            if (!initialized) {
                left = mid
                right = mid
                leftHue = midHue
                rightHue = midHue
                initialized = true
                continue
            }
            if (uncut || areInCyclicOrder(leftHue, midHue, rightHue)) {
                uncut = false
                if (areInCyclicOrder(leftHue, targetHue, midHue)) {
                    right = mid
                    rightHue = midHue
                } else {
                    left = mid
                    leftHue = midHue
                }
            }
        }
        return arrayOf(left, right)
    }

    /** The midpoint of [a] and [b], in linear RGB. */
    fun midpoint(a: DoubleArray, b: DoubleArray): DoubleArray = doubleArrayOf(
        (a[0] + b[0]) / 2,
        (a[1] + b[1]) / 2,
        (a[2] + b[2]) / 2,
    )

    /** The largest critical plane below [x]. */
    fun criticalPlaneBelow(x: Double): Int = floor(x - 0.5).toInt()

    /** The smallest critical plane above [x]. */
    fun criticalPlaneAbove(x: Double): Int = ceil(x - 0.5).toInt()

    /**
     * Finds a color with the given Y and hue on the boundary of the cube.
     *
     * @return The desired color, in linear RGB coordinates.
     */
    fun bisectToLimit(y: Double, targetHue: Double): DoubleArray {
        val segment = bisectToSegment(y, targetHue)
        var left = segment[0]
        var leftHue = hueOf(left)
        var right = segment[1]
        for (axis in 0 until 3) {
            if (left[axis] != right[axis]) {
                var lPlane = -1
                var rPlane = 255
                if (left[axis] < right[axis]) {
                    lPlane = criticalPlaneBelow(trueDelinearized(left[axis]))
                    rPlane = criticalPlaneAbove(trueDelinearized(right[axis]))
                } else {
                    lPlane = criticalPlaneAbove(trueDelinearized(left[axis]))
                    rPlane = criticalPlaneBelow(trueDelinearized(right[axis]))
                }
                for (i in 0 until 8) {
                    if (abs((rPlane - lPlane).toDouble()) <= 1) {
                        break
                    } else {
                        val mPlane = floor((lPlane + rPlane) / 2.0).toInt()
                        val midPlaneCoordinate = CRITICAL_PLANES[mPlane]
                        val mid = setCoordinate(left, midPlaneCoordinate, right, axis)
                        val midHue = hueOf(mid)
                        if (areInCyclicOrder(leftHue, targetHue, midHue)) {
                            right = mid
                            rPlane = mPlane
                        } else {
                            left = mid
                            leftHue = midHue
                            lPlane = mPlane
                        }
                    }
                }
            }
        }
        return midpoint(left, right)
    }

    /** The inverse of [chromaticAdaptation]. */
    fun inverseChromaticAdaptation(adapted: Double): Double {
        val adaptedAbs = abs(adapted)
        val base = max(0.0, 27.13 * adaptedAbs / (400.0 - adaptedAbs))
        return MathUtils.signum(adapted) * base.pow(1.0 / 0.42)
    }

    /**
     * Finds a color with the given hue, chroma and Y, or 0 if it is not in gamut.
     */
    fun findResultByJ(hueRadians: Double, chroma: Double, y: Double): Int {
        // Initial estimate of j.
        var j = sqrt(y) * 11.0
        // ===========================================================
        // Operations inlined from Cam16 to avoid repeated calculation
        // ===========================================================
        val viewingConditions = ViewingConditions.DEFAULT
        val tInnerCoeff =
            1 / (1.64 - 0.29.pow(viewingConditions.n)).pow(0.73)
        val eHue = 0.25 * (cos(hueRadians + 2.0) + 3.8)
        val p1 = eHue * (50000.0 / 13.0) * viewingConditions.nc * viewingConditions.ncb
        val hSin = sin(hueRadians)
        val hCos = cos(hueRadians)
        for (iterationRound in 0 until 5) {
            // ===========================================================
            // Operations inlined from Cam16 to avoid repeated calculation
            // ===========================================================
            val jNormalized = j / 100.0
            val alpha = if (chroma == 0.0 || j == 0.0) 0.0 else chroma / sqrt(jNormalized)
            val t = (alpha * tInnerCoeff).pow(1.0 / 0.9)
            val ac = viewingConditions.aw *
                jNormalized.pow(1.0 / viewingConditions.c / viewingConditions.z)
            val p2 = ac / viewingConditions.nbb
            val gamma = 23.0 * (p2 + 0.305) * t /
                (23.0 * p1 + 11 * t * hCos + 108.0 * t * hSin)
            val a = gamma * hCos
            val b = gamma * hSin
            val rA = (460.0 * p2 + 451.0 * a + 288.0 * b) / 1403.0
            val gA = (460.0 * p2 - 891.0 * a - 261.0 * b) / 1403.0
            val bA = (460.0 * p2 - 220.0 * a - 6300.0 * b) / 1403.0
            val rCScaled = inverseChromaticAdaptation(rA)
            val gCScaled = inverseChromaticAdaptation(gA)
            val bCScaled = inverseChromaticAdaptation(bA)
            val linrgb = MathUtils.matrixMultiply(
                doubleArrayOf(rCScaled, gCScaled, bCScaled),
                LINRGB_FROM_SCALED_DISCOUNT,
            )
            // ===========================================================
            // Operations inlined from Cam16 to avoid repeated calculation
            // ===========================================================
            if (linrgb[0] < 0 || linrgb[1] < 0 || linrgb[2] < 0) {
                return 0
            }
            val kR = Y_FROM_LINRGB[0]
            val kG = Y_FROM_LINRGB[1]
            val kB = Y_FROM_LINRGB[2]
            val fnj = kR * linrgb[0] + kG * linrgb[1] + kB * linrgb[2]
            if (fnj <= 0) {
                return 0
            }
            if (iterationRound == 4 || abs(fnj - y) < 0.002) {
                if (linrgb[0] > 100.01 || linrgb[1] > 100.01 || linrgb[2] > 100.01) {
                    return 0
                }
                return ColorUtils.argbFromLinrgb(linrgb)
            }
            // Iterates with Newton method,
            // Using 2 * fn(j) / j as the approximation of fn'(j)
            j = j - (fnj - y) * j / (2 * fnj)
        }
        return 0
    }

    /**
     * Finds an sRGB color with the given hue, chroma and L*, if possible.
     *
     * @return `0xAARRGGBB`. The color has sufficiently close hue, chroma and L* to
     *     the requested values if possible; otherwise the hue and L* are
     *     sufficiently close and chroma is maximized.
     */
    fun solveToInt(hueDegrees: Double, chroma: Double, lstar: Double): Int {
        if (chroma < 0.0001 || lstar < 0.0001 || lstar > 99.9999) {
            return ColorUtils.argbFromLstar(lstar)
        }
        val sanitizedHueDegrees = MathUtils.sanitizeDegreesDouble(hueDegrees)
        val hueRadians = sanitizedHueDegrees / 180 * PI
        val y = ColorUtils.yFromLstar(lstar)
        val exactAnswer = findResultByJ(hueRadians, chroma, y)
        if (exactAnswer != 0) {
            return exactAnswer
        }
        val linrgb = bisectToLimit(y, hueRadians)
        return ColorUtils.argbFromLinrgb(linrgb)
    }
}
