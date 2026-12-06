package io.github.prism.ui.color

import io.github.prism.ui.hct.ColorUtils
import io.github.prism.ui.hct.Hct
import io.github.prism.ui.hct.MathUtils
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * The part of `temperature/temperature_cache.js` from
 * @material/material-color-utilities 0.4.0 that [SchemeContent] needs: the
 * analogous colours of the seed, which become its tertiary palette.
 *
 * Colour temperature is the cool-warm axis art has always used to pick harmonious
 * colours; it is what makes a green tertiary sit well next to a blue primary
 * instead of clashing with it.
 *
 * Deliberately not carried over: `complement`, `hctsByTemp` as a list and the
 * sorted temperature map. Nothing in the three ported variants reads them, and
 * they cost a sort over 362 colours.
 */
internal class TemperatureCache(private val input: Hct) {

    /**
     * HCT for every integer hue at the input's chroma and tone, hue 0 to 360.
     *
     * 361 entries, not 360: the reference walks up to and including 360 so that a
     * wrap around the wheel has somewhere to land.
     */
    private val hctsByHue: List<Hct> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        (0..360).map { Hct.from(it.toDouble(), input.chroma, input.tone) }
    }

    /**
     * Raw temperature of every colour above, plus the input itself.
     *
     * Keyed by identity, exactly like the reference's `Map`, whose keys are
     * object identities: [Hct] does not override `equals`.
     */
    private val tempsByHct: Map<Hct, Double> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        (hctsByHue + input).associateWith { rawTemperature(it) }
    }

    /** The ends of the temperature range over [tempsByHct]. */
    private val coldestTemperature: Double by lazy(LazyThreadSafetyMode.PUBLICATION) {
        tempsByHct.values.min()
    }

    private val warmestTemperature: Double by lazy(LazyThreadSafetyMode.PUBLICATION) {
        tempsByHct.values.max()
    }

    /**
     * [count] colours with differing hues, equidistant in temperature, the input
     * first.
     *
     * In art this is a set of 5 colours on a colour wheel split into 12 sections;
     * [divisions] and [count] are separate so either can be asked for. Behaviour
     * for 0 of either is undefined. When [divisions] < [count] colours repeat.
     */
    fun analogous(count: Int = 5, divisions: Int = 12): List<Hct> {
        val startHue = MathUtils.roundJs(input.hue)
        val startHct = hctsByHue[startHue]
        var lastTemp = relativeTemperature(startHct)
        val allColors = ArrayList<Hct>(divisions)
        allColors.add(startHct)

        var absoluteTotalTempDelta = 0.0
        for (i in 0 until 360) {
            val hue = sanitizeDegreesInt(startHue + i)
            val temp = relativeTemperature(hctsByHue[hue])
            val tempDelta = abs(temp - lastTemp)
            lastTemp = temp
            absoluteTotalTempDelta += tempDelta
        }

        var hueAddend = 1
        val tempStep = absoluteTotalTempDelta / divisions
        var totalTempDelta = 0.0
        lastTemp = relativeTemperature(startHct)
        while (allColors.size < divisions) {
            val hue = sanitizeDegreesInt(startHue + hueAddend)
            val hct = hctsByHue[hue]
            val temp = relativeTemperature(hct)
            totalTempDelta += abs(temp - lastTemp)
            val desiredTotalTempDeltaForIndex = allColors.size * tempStep
            var indexSatisfied = totalTempDelta >= desiredTotalTempDeltaForIndex
            var indexAddend = 1
            // Keep adding this hue while its temperature is still insufficient.
            // That is what makes white and black, which have no analogues at T100
            // and T0, simply get added to the answer until the array is full.
            while (indexSatisfied && allColors.size < divisions) {
                allColors.add(hct)
                val desiredForIndex = (allColors.size + indexAddend) * tempStep
                indexSatisfied = totalTempDelta >= desiredForIndex
                indexAddend++
            }
            lastTemp = temp
            hueAddend++
            if (hueAddend > 360) {
                while (allColors.size < divisions) {
                    allColors.add(hct)
                }
                break
            }
        }

        val answers = ArrayList<Hct>(count)
        answers.add(input)
        // First, generate analogues counter-clockwise from the input.
        val increaseHueCount = (count - 1) / 2
        for (i in 1..increaseHueCount) {
            var index = -i
            while (index < 0) {
                index = allColors.size + index
            }
            if (index >= allColors.size) {
                index %= allColors.size
            }
            answers.add(0, allColors[index])
        }
        // Second, generate analogues clockwise from the input.
        val decreaseHueCount = count - increaseHueCount - 1
        for (i in 1..decreaseHueCount) {
            var index = i
            while (index < 0) {
                index = allColors.size + index
            }
            if (index >= allColors.size) {
                index %= allColors.size
            }
            answers.add(allColors[index])
        }
        return answers
    }

    /**
     * The temperature of [hct] relative to every colour at the input's chroma and
     * tone: 0 is the coldest, 1 the warmest.
     *
     * Answers 0.5 when the range is empty, which happens at T0 and T100 where only
     * one colour exists.
     */
    private fun relativeTemperature(hct: Hct): Double {
        val range = warmestTemperature - coldestTemperature
        val differenceFromColdest = temperatureOf(hct) - coldestTemperature
        if (range == 0.0) {
            return 0.5
        }
        return differenceFromColdest / range
    }

    /**
     * The raw temperature of [hct].
     *
     * [hct] is always one of [hctsByHue] or [input] in the reference, so the
     * fallback below is unreachable; it exists so a miss cannot throw.
     */
    private fun temperatureOf(hct: Hct): Double = tempsByHct[hct] ?: rawTemperature(hct)

    companion object {

        /** A degree measure between 0 (inclusive) and 360 (exclusive). */
        private fun sanitizeDegreesInt(degrees: Int): Int {
            var sanitized = degrees % 360
            if (sanitized < 0) {
                sanitized += 360
            }
            return sanitized
        }

        /**
         * A value representing the cool-warm factor of a colour: below 0 is cool,
         * above 0 is warm.
         *
         * Colour science has researched emotion and harmony, which art uses to
         * pick analogous and complementary colours; see Li-Chen Ou's chapter 19 in
         * Handbook of Color Psychology (2015), and Josef Albers' Interaction of
         * Color, chapters 19 and 21. This is Ou, Woodcock and Wright's algorithm,
         * which works in L*a*b* / LCH.
         */
        fun rawTemperature(color: Hct): Double {
            val lab = labFromArgb(color.toInt())
            val hue = MathUtils.sanitizeDegreesDouble(
                atan2(lab[2], lab[1]) * 180.0 / PI,
            )
            val chroma = sqrt((lab[1] * lab[1]) + (lab[2] * lab[2]))
            return -0.5 +
                0.02 * chroma.pow(1.07) *
                cos(MathUtils.sanitizeDegreesDouble(hue - 50.0) * PI / 180.0)
        }

        /**
         * L*a*b* of an ARGB colour, in the default viewing conditions.
         *
         * The HCT port kept `lstarFromArgb` but not the full L*a*b* conversion, so
         * this repeats the reference's own arithmetic: sRGB to linear RGB, then
         * the sRGB-to-XYZ matrix and the L*a*b* companding curve.
         */
        private fun labFromArgb(argb: Int): DoubleArray {
            val xyz = ColorUtils.xyzFromArgb(argb)
            val whitePoint = ColorUtils.whitePointD65()
            val fx = labF(xyz[0] / whitePoint[0])
            val fy = labF(xyz[1] / whitePoint[1])
            val fz = labF(xyz[2] / whitePoint[2])
            return doubleArrayOf(
                116.0 * fy - 16.0,
                500.0 * (fx - fy),
                200.0 * (fy - fz),
            )
        }

        /** The L*a*b* companding curve. */
        private fun labF(t: Double): Double {
            val e = 216.0 / 24389.0
            val kappa = 24389.0 / 27.0
            return if (t > e) t.pow(1.0 / 3.0) else (kappa * t + 16.0) / 116.0
        }
    }
}