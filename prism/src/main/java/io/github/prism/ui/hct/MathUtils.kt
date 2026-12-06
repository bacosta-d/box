package io.github.prism.ui.hct

import kotlin.math.floor

/**
 * Port of `utils/math_utils.js` from @material/material-color-utilities 0.4.0.
 *
 * Only the helpers the HCT pipeline needs are carried over. Every function keeps
 * the JavaScript control flow and arithmetic order so results stay bit-identical
 * where the platform libm allows it.
 */
internal object MathUtils {

    /**
     * The signum function: 1 if [num] > 0, -1 if [num] < 0, 0 if [num] == 0.
     *
     * Returned as a Double because every caller multiplies it into a Double
     * expression, exactly like the JS `number` result.
     */
    fun signum(num: Double): Double = if (num < 0.0) -1.0 else if (num == 0.0) 0.0 else 1.0

    /** Linear interpolation; returns [start] at amount 0 and [stop] at amount 1. */
    fun lerp(start: Double, stop: Double, amount: Double): Double =
        (1.0 - amount) * start + amount * stop

    /** Clamps an integer between two integers. */
    fun clampInt(min: Int, max: Int, input: Int): Int =
        if (input < min) min else if (input > max) max else input

    /** Sanitizes a degree measure to 0 (inclusive) to 360 (exclusive). */
    fun sanitizeDegreesDouble(degrees: Double): Double {
        var sanitized = degrees % 360.0
        if (sanitized < 0) {
            sanitized += 360.0
        }
        return sanitized
    }

    /** Multiplies a 1x3 row vector with a 3x3 matrix. */
    fun matrixMultiply(row: DoubleArray, matrix: Array<DoubleArray>): DoubleArray {
        val a = row[0] * matrix[0][0] + row[1] * matrix[0][1] + row[2] * matrix[0][2]
        val b = row[0] * matrix[1][0] + row[1] * matrix[1][1] + row[2] * matrix[1][2]
        val c = row[0] * matrix[2][0] + row[1] * matrix[2][1] + row[2] * matrix[2][2]
        return doubleArrayOf(a, b, c)
    }

    /**
     * JavaScript `Math.round`: the closest integer, ties toward positive infinity.
     *
     * `kotlin.math.round` rounds ties to even and `Math.round`/`floor(x + 0.5)`
     * differs from the ECMAScript definition for values just below a half
     * (0.49999999999999994), so the comparison is done on the fractional part,
     * which is exact for the magnitudes used here.
     */
    fun roundJs(x: Double): Int {
        val base = floor(x)
        return if (x - base < 0.5) base.toInt() else (base + 1.0).toInt()
    }
}
