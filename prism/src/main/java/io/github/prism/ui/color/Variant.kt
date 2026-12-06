package io.github.prism.ui.color

/**
 * Port of `dynamiccolor/variant.js` from @material/material-color-utilities 0.4.0.
 *
 * The theme a [DynamicScheme] resolves against. Only [CONTENT], [TONAL_SPOT] and
 * [MONOCHROME] are wired up in this package; the rest are carried over so the
 * names line up with the reference library and [DynamicScheme.variant] can be
 * compared and logged.
 */
enum class Variant {
    MONOCHROME,
    NEUTRAL,
    TONAL_SPOT,
    VIBRANT,
    EXPRESSIVE,
    FIDELITY,
    CONTENT,
    RAINBOW,
    FRUIT_SALAD,
    ;

    companion object {

        /**
         * The Dart spelling of [CONTENT], for call sites ported from
         * `prism_ui/lib/hct/dynamic_scheme.dart`.
         */
        val content: Variant get() = CONTENT

        /** The Dart spelling of [TONAL_SPOT]. */
        val tonalSpot: Variant get() = TONAL_SPOT

        /** The Dart spelling of [MONOCHROME]. */
        val monochrome: Variant get() = MONOCHROME
    }
}
