package io.github.prism.ui.color

import io.github.prism.ui.hct.Hct
import io.github.prism.ui.hct.MathUtils
import io.github.prism.ui.hct.TonalPalette
import kotlin.math.abs

/**
 * Port of `dynamiccolor/dynamic_color.js` from @material/material-color-utilities
 * 0.4.0, for the 2021 colour spec.
 *
 * A dynamic colour is a role whose tone is not a constant but a function of the
 * scheme: the palette supplies hue and chroma, then the contrast curve against
 * its background, the tone delta pair against a sibling role and the awkward zone
 * from T50 to T59 decide the tone.
 *
 * The 2025 spec — `chromaMultiplier`, the rewritten tone delta algorithm and the
 * fixed-dim exceptions — is deliberately absent. [DynamicScheme] has no spec
 * version to choose, and the reference implementation resolves content and
 * monochrome schemes to 2021 whatever it is given, so every role here reads the
 * 2021 definitions.
 *
 * @param name the role name, used to identify this colour inside a
 *   [ToneDeltaPair]. Defaults to empty, like the reference implementation.
 * @param paletteFn the palette the colour is drawn from. A palette rather than a
 *   hue and chroma, so that contrast adjustments keep the intended chroma.
 * @param toneFn the tone asked for under a scheme, before any adjustment.
 * @param isBackground whether this colour is a background, with some other
 *   colour as its foreground.
 * @param background the background of this colour, if it has one.
 * @param secondBackground a second background, if it has one: the fixed roles sit
 *   on both a T90 and a T80 surface at once.
 * @param contrastCurve how the contrast against the background should behave
 *   across contrast levels. Required whenever [background] is given.
 * @param toneDeltaPair a tone delta constraint against a sibling role. One of the
 *   two roles must be this colour.
 */
class DynamicColor(
    val name: String = "",
    private val paletteFn: (DynamicScheme) -> TonalPalette,
    private val toneFn: (DynamicScheme) -> Double,
    val isBackground: Boolean = false,
    val background: ((DynamicScheme) -> DynamicColor?)? = null,
    val secondBackground: ((DynamicScheme) -> DynamicColor?)? = null,
    val contrastCurve: ((DynamicScheme) -> ContrastCurve?)? = null,
    val toneDeltaPair: ((DynamicScheme) -> ToneDeltaPair?)? = null,
) {

    init {
        require(background != null || secondBackground == null) {
            "Color $name has secondBackground defined, but background is not defined."
        }
        require(background != null || contrastCurve == null) {
            "Color $name has contrastCurve defined, but background is not defined."
        }
        require(background == null || contrastCurve != null) {
            "Color $name has background defined, but contrastCurve is not defined."
        }
    }

    /**
     * Solved colours, keyed by scheme identity.
     *
     * Copy-on-write, so a colour shared between two schemes can only be read
     * consistently; capped the way the reference caps it, because a caller that
     * keeps minting schemes would otherwise grow this without bound.
     */
    private var cache: Map<DynamicScheme, Hct> = emptyMap()

    /** The palette this colour draws from under [scheme]. */
    fun palette(scheme: DynamicScheme): TonalPalette = paletteFn(scheme)

    /**
     * The tone this colour asks for under [scheme], before contrast and tone delta
     * adjustment. The adjusted tone is [getTone].
     */
    fun tone(scheme: DynamicScheme): Double = toneFn(scheme)

    /** This colour as `0xAARRGGBB` under [scheme]. */
    fun getArgb(scheme: DynamicScheme): Int = getHct(scheme).toInt()

    /** This colour as HCT under [scheme]. */
    fun getHct(scheme: DynamicScheme): Hct {
        cache[scheme]?.let { return it }
        val palette = palette(scheme)
        val answer = Hct.fromInt(PaletteTones.argbOf(palette, getTone(scheme)))
        if (cache.size > 4) {
            cache = emptyMap()
        }
        cache = cache + (scheme to answer)
        return answer
    }

    /**
     * This colour's tone under [scheme], after contrast and tone delta adjustment.
     *
     * Three cases, in the order the reference tries them: a tone delta pair, a
     * single background, then two backgrounds.
     */
    fun getTone(scheme: DynamicScheme): Double {
        val decreasingContrast = scheme.contrastLevel < 0.0
        val pair = toneDeltaPair?.invoke(scheme)

        // Case 1: a pair of colours that must keep a tonal distance.
        if (pair != null) {
            val delta = pair.delta
            val stayTogether = pair.stayTogether
            val aIsNearer = pair.polarity == TonePolarity.NEARER ||
                (pair.polarity == TonePolarity.LIGHTER && !scheme.isDark) ||
                (pair.polarity == TonePolarity.DARKER && scheme.isDark)
            val nearer = if (aIsNearer) pair.roleA else pair.roleB
            val farther = if (aIsNearer) pair.roleB else pair.roleA
            val amNearer = name == nearer.name
            val expansionDir = if (scheme.isDark) 1.0 else -1.0

            // The pair's roles are read through their *requested* tone, not their
            // adjusted one: that is what stops the two roles recursing into each
            // other's constraints.
            var nTone = nearer.tone(scheme)
            var fTone = farther.tone(scheme)

            // 1st round: solve each to its minimum, when a background and both
            // contrast curves are defined.
            val backgroundFn = background
            val nearerCurveFn = nearer.contrastCurve
            val fartherCurveFn = farther.contrastCurve
            if (backgroundFn != null && nearerCurveFn != null && fartherCurveFn != null) {
                val bg = backgroundFn(scheme)
                val nCurve = nearerCurveFn(scheme)
                val fCurve = fartherCurveFn(scheme)
                if (bg != null && nCurve != null && fCurve != null) {
                    val bgTone = bg.getTone(scheme)
                    val nContrast = nCurve.get(scheme.contrastLevel)
                    val fContrast = fCurve.get(scheme.contrastLevel)
                    // A role that already clears its curve is left alone.
                    if (Contrast.ratioOfTones(bgTone, nTone) < nContrast) {
                        nTone = foregroundTone(bgTone, nContrast)
                    }
                    if (Contrast.ratioOfTones(bgTone, fTone) < fContrast) {
                        fTone = foregroundTone(bgTone, fContrast)
                    }
                    if (decreasingContrast) {
                        // Below normal contrast, settle for the bare minimum that
                        // still satisfies the curve.
                        nTone = foregroundTone(bgTone, nContrast)
                        fTone = foregroundTone(bgTone, fContrast)
                    }
                }
            }

            if ((fTone - nTone) * expansionDir < delta) {
                // 2nd round: push the farther role out, if contrast still allows.
                fTone = (nTone + delta * expansionDir).coerceIn(0.0, 100.0)
                if ((fTone - nTone) * expansionDir < delta) {
                    // 3rd round: pull the nearer role in instead.
                    nTone = (fTone - delta * expansionDir).coerceIn(0.0, 100.0)
                }
            }

            // Keep out of the awkward zone, where a tone reads as neither light
            // nor dark and a pair can end up straddling it.
            if (nTone >= 50.0 && nTone < 60.0) {
                if (expansionDir > 0.0) {
                    nTone = 60.0
                    fTone = maxOf(fTone, nTone + delta * expansionDir)
                } else {
                    nTone = 49.0
                    fTone = minOf(fTone, nTone + delta * expansionDir)
                }
            } else if (fTone >= 50.0 && fTone < 60.0) {
                if (stayTogether) {
                    if (expansionDir > 0.0) {
                        nTone = 60.0
                        fTone = maxOf(fTone, nTone + delta * expansionDir)
                    } else {
                        nTone = 49.0
                        fTone = minOf(fTone, nTone + delta * expansionDir)
                    }
                } else if (expansionDir > 0.0) {
                    fTone = 60.0
                } else {
                    fTone = 49.0
                }
            }

            return if (amNearer) nTone else fTone
        }

        // Case 2: no contrast pair, just solve for itself.
        var answer = tone(scheme)
        val curveFn = contrastCurve
        val bg = if (curveFn != null) background?.invoke(scheme) else null
        val curve = if (bg != null) curveFn?.invoke(scheme) else null
        if (bg == null || curve == null) {
            // Colours without a background are not adjusted.
            return answer
        }
        val bgTone = bg.getTone(scheme)
        val desiredRatio = curve.get(scheme.contrastLevel)
        if (Contrast.ratioOfTones(bgTone, answer) < desiredRatio) {
            answer = foregroundTone(bgTone, desiredRatio)
        }
        if (decreasingContrast) {
            answer = foregroundTone(bgTone, desiredRatio)
        }
        if (isBackground && answer >= 50.0 && answer < 60.0) {
            answer = if (Contrast.ratioOfTones(49.0, bgTone) >= desiredRatio) 49.0 else 60.0
        }

        val second = secondBackground?.invoke(scheme)
        if (second == null) {
            return answer
        }

        // Case 3: two backgrounds. The tone has to read against both, so it ends
        // up on whichever side the two backgrounds agree on.
        val bgTone1 = bg.getTone(scheme)
        val bgTone2 = second.getTone(scheme)
        val upper = maxOf(bgTone1, bgTone2)
        val lower = minOf(bgTone1, bgTone2)
        if (Contrast.ratioOfTones(upper, answer) >= desiredRatio &&
            Contrast.ratioOfTones(lower, answer) >= desiredRatio
        ) {
            return answer
        }
        // The darkest light tone that satisfies the ratio, or -1.
        val lightOption = Contrast.lighter(upper, desiredRatio)
        // The lightest dark tone that satisfies the ratio, or -1.
        val darkOption = Contrast.darker(lower, desiredRatio)
        val availables = ArrayList<Double>(2)
        if (lightOption != -1.0) availables.add(lightOption)
        if (darkOption != -1.0) availables.add(darkOption)
        val prefersLight = tonePrefersLightForeground(bgTone1) ||
            tonePrefersLightForeground(bgTone2)
        if (prefersLight) {
            return if (lightOption < 0.0) 100.0 else lightOption
        }
        if (availables.size == 1) {
            return availables[0]
        }
        return if (darkOption < 0.0) 0.0 else darkOption
    }

    override fun toString(): String = "DynamicColor($name)"

    companion object {

        /**
         * The reference implementation's `fromPalette`: a colour defined by a
         * palette and a tone, where the tone falls back to the background's tone.
         */
        fun fromPalette(
            name: String = "",
            palette: (DynamicScheme) -> TonalPalette,
            tone: ((DynamicScheme) -> Double)? = null,
            isBackground: Boolean = false,
            background: ((DynamicScheme) -> DynamicColor?)? = null,
            secondBackground: ((DynamicScheme) -> DynamicColor?)? = null,
            contrastCurve: ((DynamicScheme) -> ContrastCurve?)? = null,
            toneDeltaPair: ((DynamicScheme) -> ToneDeltaPair?)? = null,
        ): DynamicColor = DynamicColor(
            name = name,
            paletteFn = palette,
            toneFn = tone ?: getInitialToneFromBackground(background),
            isBackground = isBackground,
            background = background,
            secondBackground = secondBackground,
            contrastCurve = contrastCurve,
            toneDeltaPair = toneDeltaPair,
        )

        /** The tone of [background], or 50 when there is none. */
        fun getInitialToneFromBackground(
            background: ((DynamicScheme) -> DynamicColor?)?,
        ): (DynamicScheme) -> Double = { scheme -> background?.invoke(scheme)?.getTone(scheme) ?: 50.0 }

        /**
         * The foreground tone that reaches [ratio] against [bgTone] while sitting
         * on the side people expect that foreground on.
         *
         * People prefer light foregrounds on roughly T60 to T70; Andrew Somers'
         * APCA research says the same. That preference decides which candidate
         * wins when both fall short of [ratio].
         */
        fun foregroundTone(bgTone: Double, ratio: Double): Double {
            val lighterTone = Contrast.lighterUnsafe(bgTone, ratio)
            val darkerTone = Contrast.darkerUnsafe(bgTone, ratio)
            val lighterRatio = Contrast.ratioOfTones(lighterTone, bgTone)
            val darkerRatio = Contrast.ratioOfTones(darkerTone, bgTone)
            return if (tonePrefersLightForeground(bgTone)) {
                // Handles the case where the initial ratio is already high, say 13,
                // and the ratio asked for is that high, so neither candidate clears
                // it. Tonal spot's on-primary-container flipped to black between
                // high and max contrast in light mode exactly this way.
                val negligibleDifference = abs(lighterRatio - darkerRatio) < 0.1 &&
                    lighterRatio < ratio && darkerRatio < ratio
                if (lighterRatio >= ratio || lighterRatio >= darkerRatio || negligibleDifference) {
                    lighterTone
                } else {
                    darkerTone
                }
            } else {
                if (darkerRatio >= ratio || darkerRatio >= lighterRatio) darkerTone else lighterTone
            }
        }

        /**
         * Whether [tone] wants a light foreground.
         *
         * T60 is the boundary that keeps the jump down to T49 as small as
         * possible. Dark monochrome's tertiary container asks for exactly T60 and
         * must not be nudged, so 60 counts as dark here.
         */
        fun tonePrefersLightForeground(tone: Double): Boolean = MathUtils.roundJs(tone) < 60

        /** Whether [tone] can reach a contrast ratio of 4.5 against white. */
        fun toneAllowsLightForeground(tone: Double): Boolean = MathUtils.roundJs(tone) <= 49

        /** [tone], adjusted so white has 4.5 contrast when it is close to that. */
        fun enableLightForeground(tone: Double): Double =
            if (tonePrefersLightForeground(tone) && !toneAllowsLightForeground(tone)) 49.0 else tone
    }
}