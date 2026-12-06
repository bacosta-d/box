// Verification harness for the Kotlin HCT port. Compiled together with the port
// (same package, so internal helpers are visible) but lives outside the library
// module; see run.sh.
//
//   kotlin HctCheckKt <cases.txt> > kot.out
package io.github.prism.ui.hct

import java.io.File
import java.util.Locale

private fun f9(x: Double): String = String.format(Locale.ROOT, "%.9f", x) + "|" + x.toString()

private fun i8(n: Int): String = "i:" + (n.toLong() and 0xFFFFFFFFL).toString(16).padStart(8, '0')

private fun t16(x: Double): String = "t:" + x.toRawBits().toULong().toString(16).padStart(16, '0')

fun main(args: Array<String>) {
    val cases = File(args[0]).readLines()
    val out = StringBuilder()
    for (raw in cases) {
        if (raw.isBlank()) continue
        val p = raw.trim().split("\t")
        when (p[0]) {
            "F" -> {
                val argb = p[1].removePrefix("0x").toLong(16).toInt()
                val hct = Hct.fromInt(argb)
                val cam = Cam16.fromInt(argb)
                out.append(
                    listOf(
                        "F", i8(argb), f9(hct.hue), f9(hct.chroma), f9(hct.tone),
                        i8(hct.toInt()),
                        f9(cam.hue), f9(cam.chroma), f9(cam.j), f9(cam.q), f9(cam.m),
                        f9(cam.s), f9(cam.jstar), f9(cam.astar), f9(cam.bstar),
                        i8(cam.toInt()),
                    ).joinToString("\t"),
                ).append('\n')
            }
            "G" -> {
                val h = p[1].toDouble()
                val c = p[2].toDouble()
                val t = p[3].toDouble()
                val hct = Hct.from(h, c, t)
                out.append(
                    listOf(
                        "G", f9(h), f9(c), f9(t),
                        f9(hct.hue), f9(hct.chroma), f9(hct.tone), i8(hct.toInt()),
                    ).joinToString("\t"),
                ).append('\n')
            }
            "X" -> {
                val h = p[1].toDouble()
                val c = p[2].toDouble()
                val t = p[3].toDouble()
                val hct = Hct.from(h, c, t)
                val disliked = DislikeAnalyzer.isDisliked(hct)
                val fixed = DislikeAnalyzer.fixIfDisliked(hct)
                out.append(
                    listOf(
                        "X", f9(h), f9(c), f9(t),
                        if (disliked) "b:1" else "b:0", i8(fixed.toInt()),
                    ).joinToString("\t"),
                ).append('\n')
            }
            "P" -> {
                val hue = p[1].toDouble()
                val chroma = p[2].toDouble()
                val tones = p[3].split(",").map { it.toDouble() }
                val palette = TonalPalette.of(hue, chroma)
                val fields = mutableListOf("P", f9(hue), f9(chroma))
                for (tone in tones) fields.add(i8(palette.get(tone)))
                out.append(fields.joinToString("\t")).append('\n')
            }
            "T" -> {
                val fields = mutableListOf("T")
                for (row in HctTables.SCALED_DISCOUNT_FROM_LINRGB) for (v in row) fields.add(t16(v))
                for (row in HctTables.LINRGB_FROM_SCALED_DISCOUNT) for (v in row) fields.add(t16(v))
                for (v in HctTables.Y_FROM_LINRGB) fields.add(t16(v))
                for (v in HctTables.CRITICAL_PLANES) fields.add(t16(v))
                for (row in HctTables.SRGB_TO_XYZ) for (v in row) fields.add(t16(v))
                for (row in HctTables.XYZ_TO_SRGB) for (v in row) fields.add(t16(v))
                for (v in HctTables.WHITE_POINT_D65) fields.add(t16(v))
                out.append(fields.joinToString("\t")).append('\n')
            }
            else -> error("unknown case: $raw")
        }
    }
    print(out)
}
