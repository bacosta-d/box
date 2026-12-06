package io.github.prism.ui.color

/**
 * Port of `dynamiccolor/tone_delta_pair.js` and `dynamiccolor/contrast_curve.js`
 * from @material/material-color-utilities 0.4.0.
 */

/**
 * Which of the two tones in a [ToneDeltaPair] is the nearer one.
 *
 * The polarity is an adjective that describes [ToneDeltaPair.roleA] compared to
 * [ToneDeltaPair.roleB]. `ToneDeltaPair(A, B, 15, LIGHTER)` states that A should
 * be at least 15 lighter than B.
 */
enum class TonePolarity {

    /**
     * A sits nearer to the background trend than B, whichever direction that is:
     * darker in light mode, lighter in dark mode.
     */
    NEARER,

    /** A is the lighter of the two, in both modes. */
    LIGHTER,

    /** A is the darker of the two, in both modes. */
    DARKER,
}

/**
 * How strictly a [ToneDeltaPair] has to be fulfilled.
 *
 * The 2021 colour spec, which is all this package implements, only ever uses
 * [EXACT]; [NEARER] and [FARTHER] are carried over for the 2025 spec that is not
 * ported here.
 */
enum class ToneDeltaConstraint {
    EXACT,
    NEARER,
    FARTHER,
}

/**
 * Documents a constraint between two [DynamicColor]s, in which their tones must
 * keep a certain distance from each other.
 *
 * Prefer a [DynamicColor] with a background; this is for the special cases when
 * designers want tonal distance, literally contrast, between two colours that
 * have no background/foreground relationship or contrast guarantee.
 *
 * @property roleA the first role in the pair.
 * @property roleB the second role in the pair.
 * @property delta the required difference between the tones, as an absolute
 *   value; negative values have undefined behaviour.
 * @property polarity the relation between the tones of [roleA] and [roleB].
 * @property stayTogether whether the two roles must stay on the same side of the
 *   "awkward zone", T50 to T59. Needed for the fixed roles, where one role has
 *   two backgrounds.
 * @property constraint how to fulfil the tone delta pair constraint.
 */
class ToneDeltaPair(
    val roleA: DynamicColor,
    val roleB: DynamicColor,
    val delta: Double,
    val polarity: TonePolarity,
    val stayTogether: Boolean,
    val constraint: ToneDeltaConstraint = ToneDeltaConstraint.EXACT,
)

/**
 * A contrast requirement that moves with the contrast level.
 *
 * The four values are the requirements at contrast levels -1.0, 0.0, 0.5 and
 * 1.0; [get] interpolates between them.
 *
 * @property low the value at contrast level -1.0.
 * @property normal the value at contrast level 0.0.
 * @property medium the value at contrast level 0.5.
 * @property high the value at contrast level 1.0.
 */
class ContrastCurve(
    val low: Double,
    val normal: Double,
    val medium: Double,
    val high: Double,
) {

    /**
     * The requirement at [contrastLevel]: 0.0 is the default, -1.0 the lowest and
     * 1.0 the highest. For contrast ratios, a number between 1.0 and 21.0.
     */
    fun get(contrastLevel: Double): Double = when {
        contrastLevel <= -1.0 -> low
        contrastLevel < 0.0 -> lerp(low, normal, (contrastLevel - (-1.0)) / 1.0)
        contrastLevel < 0.5 -> lerp(normal, medium, (contrastLevel - 0.0) / 0.5)
        contrastLevel < 1.0 -> lerp(medium, high, (contrastLevel - 0.5) / 0.5)
        else -> high
    }

    /** JavaScript's `math_utils.lerp`: [start] at amount 0, [stop] at amount 1. */
    private fun lerp(start: Double, stop: Double, amount: Double): Double =
        (1.0 - amount) * start + amount * stop
}
