package io.github.prism.ui.hct

/**
 * Port of `dislike/dislike_analyzer.js` from @material/material-color-utilities 0.4.0.
 *
 * Checks and fixes universally disliked colors. Color preference studies report a
 * universal distaste for dark yellow-greens, correlated with a distaste for
 * biological waste and rotting food (Palmer and Schloss, 2010).
 */
object DislikeAnalyzer {

    /**
     * Whether [color] is disliked: a dark yellow-green that is not neutral.
     *
     * Hue, chroma and tone are rounded before the verdict, so the thresholds are
     * whole numbers and the answer is stable across nearby colors.
     */
    fun isDisliked(color: Hct): Boolean {
        val huePasses = MathUtils.roundJs(color.hue) >= 90.0 &&
            MathUtils.roundJs(color.hue) <= 111.0
        val chromaPasses = MathUtils.roundJs(color.chroma) > 16.0
        val tonePasses = MathUtils.roundJs(color.tone) < 65.0
        return huePasses && chromaPasses && tonePasses
    }

    /** [color] lightened to tone 70 if it is disliked, otherwise [color] unchanged. */
    fun fixIfDisliked(color: Hct): Hct =
        if (isDisliked(color)) Hct.from(color.hue, color.chroma, 70.0) else color
}
