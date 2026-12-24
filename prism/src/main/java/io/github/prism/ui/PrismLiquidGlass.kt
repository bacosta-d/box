package io.github.prism.ui

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.layer.CompositingStrategy as LayerCompositingStrategy
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toSize
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/*
 * prism 的液态玻璃渲染：直接移植自 feice11/mochi-compose 的 Glass 引擎
 * （Apache-2.0，见 THIRD_PARTY_NOTICES）：
 *
 *  - LiquidRecipe.kt      → 配方（样式 / 深浅 / 短边 → 面色矩阵、模糊、折射、渗色、投影、高光）
 *  - LiquidShaders.kt     → AGSL 着色器（LIQUID_DOWN / LIQUID_FACE / LIQUID_FINISH）
 *  - LiquidNode.kt        → 渲染管线（背景录制、13 点下采样金字塔、面色层、收尾层）
 *
 * 以前 prism 只有 mochi 的「fallback 纯色玻璃」（一块半透明色 + 高光描边），Dock 和按钮的
 * 质感都因此不对。现在照着 mochi 的 GlassBody 走同一套配方和着色器：背景取真实内容，
 * 8pt 模糊、超圆连续圆角、内折射、面色矩阵、边缘渗色、描边高光、环形阴影、投影。
 *
 * Android 13+ 用 RuntimeShader；低版本退回 mochi 的 fallback 色（[PrismGlassStyle.fallbackOf]）。
 */

// ---------------------------------------------------------------------------
// 配方（mochi LiquidRecipe.kt）
// ---------------------------------------------------------------------------

private typealias Matrix34 = FloatArray

/** 一块玻璃这一帧的配方，字段对应 mochi 的 LiquidRecipe。长度单位 pt（dp）。 */
internal data class PrismGlassRecipe(
    val clear: Boolean,
    val dark: Boolean,
    val innerAmt: Float,
    val innerInvH: Float,
    val outerAmt: Float,
    val outerInvH: Float,
    val refrOpacity: Float,
    val blurPt: Float,
    val blurAlpha: FloatArray,
    val blurDist: FloatArray,
    val bleedAmt: Float,
    val bleedInvH: Float,
    val bleedBlurPt: Float,
    val bleedOpacity: Float,
    val bleedDarken: FloatArray,
    val bleed: Matrix34,
    val shadowRadius: Float,
    val shadowOpacity: Float,
    val ringOpacity: Float,
    val bfEnabled: Float,
    val bfRadiusPt: Float,
    val bfDarken: Float,
    val bfLighten: Float,
    val bfNormal: Float,
    val face: Matrix34,
    val lumaComp: Float,
    val clampLimit: Float,
    val kfSpread: Float,
    val kfAmount: Float,
    val kfBias: Float,
    val highlight: Float,
    val darkAmount: Float = if (dark) 1f else 0f,
) {
    val highlightMatrix: Matrix34 get() = if (highlight == 2f) HighlightClear else HighlightRegular
    val highlightOval: Float get() = if (highlight == 2f) 0f else 0.5f
    val tintGrow: Float get() = 0.5f * (1f - darkAmount)
    val reach: Float get() = if (shadowOpacity > 0f || ringOpacity > 0f) ShadowOffsetY + 2f * max(shadowRadius, RingRadius) + 2f else 2f

    companion object {
        const val ShadowOffsetY = 8f
        const val ShadowFaceOpacity = 0.3f
        const val RingRadius = 5f
        const val RingStroke = 4f
    }
}

private val FaceRegularDark =
    floatArrayOf(1.23633f, -0.2146f, -0.02156f, 0.125f, -0.06378f, 1.08594f, -0.02168f, 0.125f, -0.06384f, -0.21448f, 1.27832f, 0.125f)
private val BleedRegularDark =
    floatArrayOf(0.86719f, -0.44702f, -0.04504f, 0.125f, -0.13281f, 0.55322f, -0.04514f, 0.125f, -0.13293f, -0.44702f, 0.95508f, 0.125f)
private val FaceRegularLight =
    floatArrayOf(0.86328f, -0.32617f, -0.03284f, 0.52002f, -0.09692f, 0.63379f, -0.03296f, 0.52002f, -0.09698f, -0.32617f, 0.92725f, 0.52002f)
private val BleedRegularLight =
    floatArrayOf(0.96631f, -0.78662f, -0.07935f, 0.8999f, -0.23389f, 0.41333f, -0.07947f, 0.8999f, -0.23389f, -0.78662f, 1.12012f, 0.8999f)

private fun saturateMatrix(s: Float, k: Float, o: Float): Matrix34 {
    val w = floatArrayOf(0.2126f, 0.7152f, 0.0722f)
    val m = FloatArray(12)
    for (i in 0..2) {
        for (j in 0..2) m[i * 4 + j] = k * (w[j] * (1f - s) + if (i == j) s else 0f)
        m[i * 4 + 3] = o
    }
    return m
}

private val FaceThickLight = saturateMatrix(1.8f, 0.25f * 1.1f, 0.75f * 0.96f)
private val FaceThickDark = saturateMatrix(1.5f, 0.3f, 32f / 255f)
private val FaceFrostedLight = saturateMatrix(1.80f, 0.48f, 0.53f)
private val FaceFrostedThickLight = saturateMatrix(1.85f, 0.36f, 0.65f)
private val FaceFrostedDark = saturateMatrix(1.80f, 0.44f, 0.10f)
private val FaceFrostedThickDark = saturateMatrix(1.80f, 0.34f, 0.12f)

private fun frostedThickFactor(h: Float, thick: Float): Float = ((h - 56f) / 48f).coerceIn(0f, 1f) * thick.coerceIn(0f, 1f)

private val HighlightClear =
    floatArrayOf(1.3193f, -0.047791f, -0.0046997f, 0.19995f, -0.014198f, 1.2852f, -0.0047989f, 0.19995f, -0.014198f, -0.047607f, 1.3281f, 0.19995f)
private val HighlightRegular =
    floatArrayOf(1.1201f, -0.18945f, -0.018997f, 0.14709f, -0.056305f, 0.9873f, -0.019104f, 0.14709f, -0.056305f, -0.18933f, 1.1572f, 0.14709f)
private val BlurAlphaFrosted = floatArrayOf(1f, 0f, 0f, 0f)
private val BleedDarkenDark = floatArrayOf(-1f, 1f)
private val BleedDarkenLight = floatArrayOf(1f, 0f)

/** 网页版 recipe(style, dark, h)：[h] 是玻璃短边（pt）。 */
private fun liquidRecipe(style: PrismGlassStyle, dark: Boolean, h: Float, thick: Float = 1f): PrismGlassRecipe {
    val regular = regularRecipe(dark, h)
    if (style == PrismGlassStyle.Frosted) {
        val ft = frostedThickFactor(h, thick)
        val baseFace = if (dark) FaceFrostedDark else FaceFrostedLight
        val thickFace = if (dark) FaceFrostedThickDark else FaceFrostedThickLight
        val face = when {
            ft <= 0f -> baseFace
            ft >= 1f -> thickFace
            else -> FloatArray(12) { baseFace[it] + (thickFace[it] - baseFace[it]) * ft }
        }
        return regular.copy(
            innerAmt = 0f,
            outerAmt = 0f,
            refrOpacity = 0f,
            blurPt = 22f + 8f * ft,
            blurAlpha = BlurAlphaFrosted,
            bleedAmt = 0f,
            bleedBlurPt = 0f,
            bleedOpacity = 0f,
            ringOpacity = 0f,
            bfEnabled = 0f,
            bfRadiusPt = 0f,
            bfDarken = 0f,
            bfLighten = 0f,
            bfNormal = 0f,
            face = face,
            lumaComp = if (dark) 0.16f else 0f,
            clampLimit = 1f,
            kfAmount = 0f,
            kfBias = 0f,
        )
    }
    if (style == PrismGlassStyle.Thick) {
        val t = thick.coerceIn(0f, 1f)
        val face = if (dark) FaceThickDark else FaceThickLight
        if (t >= 1f) return regular.copy(blurPt = 16f, face = face)
        return regular.copy(blurPt = 8f + 8f * t, face = FloatArray(12) { regular.face[it] + (face[it] - regular.face[it]) * t })
    }
    return regular
}

private fun liquidRecipe(style: PrismGlassStyle, darkAmount: Float, h: Float, thick: Float = 1f): PrismGlassRecipe {
    val d = darkAmount.coerceIn(0f, 1f)
    if (d <= 0.001f) return liquidRecipe(style, false, h, thick)
    if (d >= 0.999f) return liquidRecipe(style, true, h, thick)
    val a0 = ((h - 64f) / 120f).coerceIn(0f, 0.8f)
    val full = h > 64f
    val frosted = style == PrismGlassStyle.Frosted
    val isThick = style == PrismGlassStyle.Thick
    val t = if (isThick) thick.coerceIn(0f, 1f) else 0f
    val ft = if (frosted) frostedThickFactor(h, thick) else 0f
    val lightBleedOpacity = 0.625f * a0
    val bleedOpacity = if (!full || frosted) 0f else lightBleedOpacity + (a0 - lightBleedOpacity) * d
    val bleedDarken = FloatArray(2) { BleedDarkenLight[it] + (BleedDarkenDark[it] - BleedDarkenLight[it]) * d }
    val bleed = FloatArray(12) { BleedRegularLight[it] + (BleedRegularDark[it] - BleedRegularLight[it]) * d }
    val shadowOpacity = if (!full) {
        0f
    } else {
        val shLight = (0.1f + (h - 80f) * 0.00375f).coerceIn(0f, 0.4f)
        val shDark = (0.1333f + (h - 80f) * 0.0058333f).coerceIn(0f, 0.6f)
        shLight + (shDark - shLight) * d
    }
    val face = when {
        frosted -> FloatArray(12) { i ->
            val fl = when {
                ft <= 0f -> FaceFrostedLight[i]
                ft >= 1f -> FaceFrostedThickLight[i]
                else -> FaceFrostedLight[i] + (FaceFrostedThickLight[i] - FaceFrostedLight[i]) * ft
            }
            val fd = when {
                ft <= 0f -> FaceFrostedDark[i]
                ft >= 1f -> FaceFrostedThickDark[i]
                else -> FaceFrostedDark[i] + (FaceFrostedThickDark[i] - FaceFrostedDark[i]) * ft
            }
            fl + (fd - fl) * d
        }

        isThick -> FloatArray(12) { i ->
            val fl = if (t >= 1f) FaceThickLight[i] else FaceRegularLight[i] + (FaceThickLight[i] - FaceRegularLight[i]) * t
            val fd = if (t >= 1f) FaceThickDark[i] else FaceRegularDark[i] + (FaceThickDark[i] - FaceRegularDark[i]) * t
            fl + (fd - fl) * d
        }

        else -> FloatArray(12) { i -> FaceRegularLight[i] + (FaceRegularDark[i] - FaceRegularLight[i]) * d }
    }
    val darkLumaComp = (0.4f + (h - 64f) / 160f).coerceIn(0.4f, 0.65f)
    return PrismGlassRecipe(
        clear = false,
        dark = d >= 0.5f,
        innerAmt = if (frosted) 0f else -min(h / 2f, 60f),
        innerInvH = 1f / min(20f, h / 4f),
        outerAmt = if (frosted) 0f else max(h / 4f, 16f),
        outerInvH = 1f / max(h / 5f, 16f),
        refrOpacity = if (frosted) 0f else 0.6f,
        blurPt = when {
            frosted -> 22f + 8f * ft
            isThick -> 8f + 8f * t
            else -> 8f
        },
        blurAlpha = if (frosted) BlurAlphaFrosted else floatArrayOf(a0, a0 / 2f, a0 / 2f - 0.5f, -0.5f),
        blurDist = floatArrayOf(-h / 2f, -1f, 0f, 0f),
        bleedAmt = if (frosted) 0f else 0.35f * h,
        bleedInvH = 1f / (0.35f * h),
        bleedBlurPt = if (frosted) 0f else 0.28f * h,
        bleedOpacity = bleedOpacity,
        bleedDarken = bleedDarken,
        bleed = bleed,
        shadowRadius = ((5f * h - 224f) / 24f).coerceIn(1f, 24f),
        shadowOpacity = shadowOpacity,
        ringOpacity = if (full && !frosted) 0.06f else 0f,
        bfEnabled = if (frosted) 0f else 1f,
        bfRadiusPt = if (frosted) 0f else 12.79688f,
        bfDarken = if (frosted) 0f else 0.8999f * d,
        bfLighten = if (frosted) 0f else 0.8999f * (1f - d),
        bfNormal = if (frosted) 0f else 0.5f,
        face = face,
        lumaComp = if (frosted) 0.16f * d else 0.06f + (darkLumaComp - 0.06f) * d,
        clampLimit = if (frosted) 1f else 1.03106f + (1.12993f - 1.03106f) * d,
        kfSpread = -0.27563f + (0.25879f - (-0.27563f)) * d,
        kfAmount = if (frosted) 0f else 0.5f,
        kfBias = if (frosted) 0f else -0.25f,
        highlight = 1f,
        darkAmount = d,
    )
}

private fun regularRecipe(dark: Boolean, h: Float): PrismGlassRecipe {
    val a0 = ((h - 64f) / 120f).coerceIn(0f, 0.8f)
    val full = h > 64f
    return PrismGlassRecipe(
        clear = false, dark = dark,
        innerAmt = -min(h / 2f, 60f), innerInvH = 1f / min(20f, h / 4f),
        outerAmt = max(h / 4f, 16f), outerInvH = 1f / max(h / 5f, 16f), refrOpacity = 0.6f,
        blurPt = 8f, blurAlpha = floatArrayOf(a0, a0 / 2f, a0 / 2f - 0.5f, -0.5f), blurDist = floatArrayOf(-h / 2f, -1f, 0f, 0f),
        bleedAmt = 0.35f * h, bleedInvH = 1f / (0.35f * h), bleedBlurPt = 0.28f * h,
        bleedOpacity = if (full) (if (dark) a0 else 0.625f * a0) else 0f,
        bleedDarken = if (dark) BleedDarkenDark else BleedDarkenLight,
        bleed = if (dark) BleedRegularDark else BleedRegularLight,
        shadowRadius = ((5f * h - 224f) / 24f).coerceIn(1f, 24f),
        shadowOpacity = if (!full) {
            0f
        } else if (dark) {
            (0.1333f + (h - 80f) * 0.0058333f).coerceIn(0f, 0.6f)
        } else {
            (0.1f + (h - 80f) * 0.00375f).coerceIn(0f, 0.4f)
        },
        ringOpacity = if (full) 0.06f else 0f,
        bfEnabled = 1f, bfRadiusPt = 12.79688f, bfDarken = if (dark) 0.8999f else 0f, bfLighten = if (dark) 0f else 0.8999f, bfNormal = 0.5f,
        face = if (dark) FaceRegularDark else FaceRegularLight,
        lumaComp = if (dark) (0.4f + (h - 64f) / 160f).coerceIn(0.4f, 0.65f) else 0.06f,
        clampLimit = if (dark) 1.12993f else 1.03106f,
        kfSpread = if (dark) 0.25879f else -0.27563f, kfAmount = 0.5f, kfBias = -0.25f, highlight = 1f,
    )
}

/** mochi tintMatrix：染色色 → 按背后亮度插值的 vibrantColorMatrix。 */
private fun liquidTintMatrix(r: Float, g: Float, b: Float, darkVariant: Boolean): Matrix34 {
    val mx = max(r, max(g, b))
    val mn = min(r, min(g, b))
    val l = (mx + mn) / 2f
    if (mx - mn < 3.4527e-4f) {
        val cb = l + (1f - l) * 0.8f
        val cd = 0.2f * l
        val k = 0.25f / cb / (1f - cd)
        val o = (1f - (1f - 0.75f * l) / cb) / (1f - cd)
        return floatArrayOf(k, 0f, 0f, o, 0f, k, 0f, o, 0f, 0f, k, o)
    }
    val d = mx - mn
    val s = if (l > 0.5f) d / (2f - mx - mn) else d / (mx + mn)
    var h = when (mx) {
        r -> (g - b) / d + (if (g < b) 6f else 0f)
        g -> (b - r) / d + 2f
        else -> (r - g) / d + 4f
    }
    h /= 6f
    val c = floatArrayOf(r, g, b)
    val a: FloatArray
    val bb: FloatArray
    val b0: Float
    val b1: Float
    if (darkVariant) {
        a = c
        bb = hsl(h, 0.95f * s, 1.1f * l)
        b0 = 0.15f
        b1 = 0.75f
    } else {
        a = hsl(h, 1.2f * s, 0.6f * l)
        bb = c
        b0 = 0.15f
        b1 = 1f
    }
    val w = floatArrayOf(0.2126f, 0.7152f, 0.0722f)
    val out = FloatArray(12)
    for (i in 0..2) {
        val k = (bb[i] - a[i]) / (b1 - b0)
        out[i * 4] = k * w[0]
        out[i * 4 + 1] = k * w[1]
        out[i * 4 + 2] = k * w[2]
        out[i * 4 + 3] = a[i] - k * b0
    }
    return out
}

private fun hsl(h: Float, s: Float, l: Float): FloatArray {
    val q = if (l < 0.5f) l * (1f + s) else l + s - l * s
    val p = 2f * l - q
    fun f(t0: Float): Float {
        val t = t0 - floor(t0)
        val v = when {
            t < 1f / 6f -> p + (q - p) * 6f * t
            t < 0.5f -> q
            t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
            else -> p
        }
        return v.coerceIn(0f, 1f)
    }
    return floatArrayOf(f(h + 1f / 3f), f(h), f(h - 1f / 3f))
}

/** 超圆连续圆角的系数：r 放大到 R = 1.5287 r 后的曲线。返回 (r, kx, ky)。 */
private fun cornerKInto(halfW: Float, halfH: Float, r: Float, out: FloatArray, offset: Int) {
    if (r <= 0f) {
        out[offset] = 0.01f
        out[offset + 1] = 1f
        out[offset + 2] = 1f
        return
    }
    val big = r * 1.5286649465560913f
    val den = big - r
    out[offset] = r
    out[offset + 1] = ((big - halfW) / den).coerceIn(0f, 1f)
    out[offset + 2] = ((big - halfH) / den).coerceIn(0f, 1f)
}

private fun lodForRadius(r: Float): Float = if (r <= 0f) 0f else max(0f, log2(if (r < 2f) r * 0.5f + 1f else r))

// ---------------------------------------------------------------------------
// AGSL（mochi LiquidShaders.kt，逐字移植）
// ---------------------------------------------------------------------------

private const val LIQUID_MAX_ELEMENTS = 12
private const val LIQUID_MAX_LOD = 9

private const val LIQUID_DOWN_AGSL = """
uniform shader content;
uniform float2 uValid;
float4 s(float2 c, float2 off) { return float4(content.eval(clamp(c + off, float2(0.5), uValid))); }
half4 main(float2 c) {
    float4 r = s(c, float2(0.0)) * 0.10546875
        + (s(c, float2(-1.0, 0.0)) + s(c, float2(1.0, 0.0)) + s(c, float2(0.0, -1.0)) + s(c, float2(0.0, 1.0))) * 0.0902099609375
        + (s(c, float2(-1.0, -1.0)) + s(c, float2(-1.0, 1.0)) + s(c, float2(1.0, -1.0)) + s(c, float2(1.0, 1.0))) * 0.07708740234375
        + (s(c, float2(-2.0, 0.0)) + s(c, float2(2.0, 0.0)) + s(c, float2(0.0, -2.0)) + s(c, float2(0.0, 2.0))) * 0.05633544921875;
    r.rgb *= step(float3(1e-4), abs(r.rgb));
    return half4(r);
}
"""

private const val LIQUID_GEOM_AGSL = """
uniform float uCount;
uniform float4 uEl[12];
uniform float4 uElR[12];
uniform float4 uFace0;
uniform float4 uFace1;
uniform float4 uFace2;
uniform float uLumaComp;

float3 supercircle(float2 p, float2 b, float r, float2 k) {
    r = abs(r);
    float R = r * 1.5286649465560913;
    float rr = mix(R, r, max(k.x, k.y));
    float2 q = p - b + rr;
    float2 u = abs(max(float2(0.0), (p - b + R) / R));
    float L = length(u);
    float umax = max(u.x, u.y);
    float umin = min(u.x, u.y);
    float t = umax == 0.0 ? 0.0 : clamp(umin / umax, 0.0, 1.0);
    float poly = (((-0.9260540008544922 * t + 3.1560099124908447) * t - 3.6412200927734375) * t + 1.268030047416687) * t + 0.2685309946537018;
    float s1 = L + 1.0 - 1.0 / (1.0 - t * t * clamp(L, 0.0, 1.0) * poly);
    float2 wv = max(float2(0.0), u * 1.5286649465560913 - 0.5286650061607361);
    float s2 = length(wv) * 0.6541655659675598 + 0.3458344340324402;
    float sg = (u.y > u.x) ? 1.0 : -1.0;
    float sel = clamp(0.5 - sg + sg * t, 0.0, 1.0);
    float f = mix(mix(s1, s2, k.x), mix(s1, s2, k.y), sel) - 1.0;
    float2 m = max(float2(0.0), q);
    float mm = dot(m, m);
    float2 n = (mm > 0.0 && m.x + m.y > 0.0) ? m * inversesqrt(mm) : (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0));
    return float3(min(max(q.x, q.y), 0.0) + R * f, n);
}
float smin(float a, float b, float k) {
    if (k <= 0.0) return min(a, b);
    float h = max(k - abs(a - b), 0.0) / k;
    return min(a, b) - h * h * k * 0.25;
}
float groupD(float2 P) {
    float d = 1e5;
    for (int i = 0; i < 12; i++) {
        if (float(i) >= uCount) break;
        float e = supercircle(abs(P - uEl[i].xy), uEl[i].zw, uElR[i].x, uElR[i].yz).x;
        d = i == 0 ? e : smin(d, e, uElR[i].w);
    }
    return d;
}
float sdfAt(float2 P) { return groupD(P); }
float3 faceMatrix(float3 c) {
    float3 x = c;
    if (uLumaComp > 0.0) {
        float L = dot(float3(0.212646484375, 0.71533203125, 0.07220458984375), c);
        float k = clamp(1.0 - L * uLumaComp, 0.0, 1.0);
        x = mix(float3(k * L), k * c, (1.0 - k) * 0.300048828125 + 1.0);
    }
    return float3(dot(x, uFace0.xyz), dot(x, uFace1.xyz), dot(x, uFace2.xyz)) + float3(uFace0.w, uFace1.w, uFace2.w);
}
float2 shapeAt(float2 P, out float d, float maxGradDist) {
    if (uCount < 1.5) {
        float2 p = P - uEl[0].xy;
        float3 sc = supercircle(abs(p), uEl[0].zw, uElR[0].x, uElR[0].yz);
        d = sc.x;
        return normalize(sc.yz * float2(p.x >= 0.0 ? 1.0 : -1.0, p.y >= 0.0 ? 1.0 : -1.0));
    }
    d = groupD(P);
    if (d > maxGradDist) return float2(1.0, 0.0);
    float2 g = float2(
        groupD(P + float2(0.25, 0.0)) - groupD(P - float2(0.25, 0.0)),
        groupD(P + float2(0.0, 0.25)) - groupD(P - float2(0.0, 0.25))
    );
    float g2 = dot(g, g);
    float2 n = g2 > 0.0 ? g * inversesqrt(g2) : float2(1.0, 0.0);
    d /= clamp(sqrt(g2) * 2.0, 0.35, 1.0);
    return n;
}
"""

private const val LIQUID_COMMON_AGSL = LIQUID_GEOM_AGSL + """
uniform shader content;
uniform float2 uLane0;
uniform float2 uValid;
uniform float2 uBackSize;
uniform float2 uBackOrigin;
uniform float uBackScale;
uniform float uMaxLod;
uniform float4 uCap;
uniform float uCapOn;
uniform float4 uUnderTint;

float3 toStraight(float4 v) {
    float3 r = v.rgb * step(float3(1e-4), abs(v.rgb));
    return r / max(v.a, 1e-4);
}
float3 applyUnderTint(float3 c) {
    return uUnderTint.a > 0.0 ? mix(c, uUnderTint.rgb, uUnderTint.a) : c;
}
float lodFor(float r) { return max(0.0, log2(r < 2.0 ? r * 0.5 + 1.0 : r)); }
float4 levelS(float2 t0, float L, float s) {
    float2 sz = uBackSize * s;
    float2 ct = min(t0, uValid);
    float2 p = clamp(ct * s, float2(0.5), sz - 0.5);
    float2 base = L < 0.5
        ? uLane0
        : float2(uLane0.x + uBackSize.x * (1.0 - 2.0 * s) + 2.0 * (L - 1.0), uLane0.y + uBackSize.y + 2.0);
    return float4(content.eval(base + p));
}
float4 level(float2 t0, float L) {
    return levelS(t0, L, exp2(-L));
}
float4 sampleB(float2 t0, float lod) {
    if (uCapOn > 0.0) {
        float ht = exp2(lod);
        t0 = clamp(t0, uCap.xy + ht, max(uCap.xy + ht, uCap.zw - ht));
    }
    lod = clamp(lod, 0.0, uMaxLod);
    float l = floor(lod);
    float f = lod - l;
    float s = exp2(-l);
    float4 a = levelS(t0, l, s);
    if (f < 0.001) return a;
    return mix(a, levelS(t0, l + 1.0, s * 0.5), f);
}
float bevel(float amt, float invH, float d) {
    float t = clamp(invH * -d, 0.0, 1.0);
    return amt - clamp(sqrt((2.0 - t) * t), 0.0, 1.0) * amt;
}
float ramp(float x, float a, float b) { return b == a ? step(a, x) : clamp((x - a) / (b - a), 0.0, 1.0); }
"""

private const val LIQUID_FACE_AGSL = LIQUID_COMMON_AGSL + """
uniform float uFaceRes;
uniform float2 uFaceOrigin;
uniform float uFaceW;
uniform float uFaceH;
uniform float uInnerAmt;
uniform float uInnerInvH;
uniform float uOuterAmt;
uniform float uOuterInvH;
uniform float uRefrOpacity;
uniform float uBlurRadius;
uniform float4 uBlurAlpha;
uniform float4 uBlurDist;
uniform float uBleedAmt;
uniform float uBleedInvH;
uniform float4 uBleedLod;
uniform float uBleedOpacity;
uniform float2 uBleedDarken;
uniform float4 uBleed0;
uniform float4 uBleed1;
uniform float4 uBleed2;
uniform float4 uBF;
uniform float4 uBFLod;
uniform float uBFEnabled;

float blurAt(float x) {
    return uBlurAlpha.x - (uBlurAlpha.y * ramp(x, uBlurDist.x, uBlurDist.y) + uBlurAlpha.z * ramp(x, uBlurDist.y, uBlurDist.z) + uBlurAlpha.w * ramp(x, uBlurDist.z, uBlurDist.w));
}
float4 samplePrecomp(float2 t0, float4 lodInfo, float rawLod) {
    if (uCapOn > 0.0) {
        float ht = exp2(rawLod);
        t0 = clamp(t0, uCap.xy + ht, max(uCap.xy + ht, uCap.zw - ht));
    }
    float4 a = levelS(t0, lodInfo.x, lodInfo.z);
    if (lodInfo.y < 0.001) return a;
    return mix(a, levelS(t0, lodInfo.x + 1.0, lodInfo.w), lodInfo.y);
}

half4 main(float2 coord) {
    if (coord.x >= uFaceW || coord.y >= uFaceH) return half4(0.0);
    float2 P = coord / uFaceRes + uFaceOrigin;
    float d;
    float2 n = shapeAt(P, d, 2.5);
    if (d > 2.5) return half4(0.0);
    float2 uv = (P - uBackOrigin) * uBackScale;
    float2 dispN = n * uBackScale;
    float disp = bevel(uInnerAmt, uInnerInvH, d);
    float3 c = applyUnderTint(toStraight(sampleB(uv + disp * dispN, lodFor(uBlurRadius * blurAt(disp + d)))));
    if (uBFEnabled > 0.5) {
        float2 off = float2(uBF.x);
        float bfRawLod = uBF.x * 4.0;
        float3 bf = applyUnderTint(toStraight((samplePrecomp(uv + off, uBFLod, bfRawLod) + samplePrecomp(uv - off, uBFLod, bfRawLod)) * 0.5));
        float3 r3 = uBF.y * min(c, bf) + uBF.z * max(c, bf) + (1.0 - uBF.y - uBF.z) * c;
        c = mix(r3, bf, uBF.w);
    }
    if (uRefrOpacity > 0.0 && d > -1.0) {
        float disp2 = bevel(uOuterAmt, uOuterInvH, d);
        float4 s2 = sampleB(uv + disp2 * dispN, lodFor(uBlurRadius * blurAt(disp2 + d)));
        float3 c2 = s2.rgb * step(float3(1e-4), abs(s2.rgb));
        if (uUnderTint.a > 0.0) {
            c2 = mix(c2, uUnderTint.rgb, uUnderTint.a);
        }
        c = mix(c, c2, ramp(d, -1.0, 0.0) * uRefrOpacity);
    }
    c = faceMatrix(c);
    if (uBleedOpacity > 0.0 && d < 1.0) {
        float bd = bevel(uBleedAmt, uBleedInvH, d);
        float3 b = applyUnderTint(toStraight(samplePrecomp(uv + bd * dispN, uBleedLod, uBleedLod.x + uBleedLod.y)));
        float3 bc = float3(dot(b, uBleed0.xyz), dot(b, uBleed1.xyz), dot(b, uBleed2.xyz)) + float3(uBleed0.w, uBleed1.w, uBleed2.w);
        float f = ramp(d, 1.0, 0.0);
        float L = clamp(dot(c, float3(0.2125, 0.7154, 0.0721)), 0.0, 1.0);
        float k = uBleedDarken.x * L + uBleedDarken.y;
        float w = k * k * f;
        w = w * w * uBleedOpacity;
        c = mix(c, bc, w);
    }
    return half4(half3(c), half(1.0));
}
"""

private const val LIQUID_FINISH_OPTICS_AGSL = """
float4 applyLiquidTint(float4 res, float3 dst, float tA, float4 tm0, float4 tm1, float4 tm2) {
    float3 v = clamp(
        float3(dot(dst, tm0.xyz), dot(dst, tm1.xyz), dot(dst, tm2.xyz)) + float3(tm0.w, tm1.w, tm2.w),
        0.0,
        1.0
    );
    return float4(tA * v + (1.0 - tA) * res.rgb, tA + (1.0 - tA) * res.a);
}
float4 applyLiquidPress(float4 res, float3 dst, float ci, float2 P, float4 pr, float prS) {
    float3 v = clamp(
        float3(
            dot(dst, float3(1.1575, -0.1431, -0.0144)),
            dot(dst, float3(-0.0425, 1.057, -0.0145)),
            dot(dst, float3(-0.0426, -0.143, 1.1856))
        ) + 0.05,
        0.0,
        1.0
    );
    float ab = pr.x * ci;
    res = float4(ab * v + (1.0 - ab) * res.rgb, ab + (1.0 - ab) * res.a);
    float2 dg = (P - pr.zw) / prS;
    float ag = pr.y * 0.33 * exp(-0.5 * dot(dg, dg)) * ci;
    return float4(float3(ag) + (1.0 - ag) * res.rgb, ag + (1.0 - ag) * res.a);
}
float4 applyLiquidHighlight2(float4 res, float3 dst, float H, float4 hlm0, float4 hlm1, float4 hlm2) {
    float3 v = clamp(
        1.0864 * (float3(dot(dst, hlm0.xyz), dot(dst, hlm1.xyz), dot(dst, hlm2.xyz)) + float3(hlm0.w, hlm1.w, hlm2.w)),
        -0.75,
        1.0859375
    );
    return H <= 1.0
        ? float4(H * v + (1.0 - H) * res.rgb, H + (1.0 - H) * res.a)
        : float4(clamp(mix(dst, v, H), 0.0, 1.0), 1.0);
}
float4 finalizeLiquidOutput(float4 res) {
    return clamp(res, 0.0, 1.0);
}
float3 frostedFace(float3 s) {
    float3 c = clamp(s, 0.0, 1.0);
    float isDark = clamp((0.45 - uFace0.w) * 3.0, 0.0, 1.0);
    if (isDark > 0.001) {
        c = c / (1.0 + 0.32 * isDark * c);
    } else {
        float luma = dot(c, float3(0.2126, 0.7152, 0.0722));
        float shadowLift = (1.0 - smoothstep(0.0, 0.35, luma)) * 0.06;
        c = c + shadowLift * (1.0 - min(c, float3(1.0)));
    }
    float3 fm = min(faceMatrix(c), float3(1.0));
    float3 lo = max(0.06 - fm, float3(0.0));
    fm = max(fm, float3(0.06)) - 0.06 * (lo / (0.06 + lo));
    return fm;
}
float4 applyFrostedHairline(float4 res, float cov, float d, float2 n, float fw, float densityVal) {
    if (cov <= 1e-4) return res;
    float strokePt = max(0.65, 1.0 / max(densityVal, 0.5));
    float X = -d;
    float aaInner = clamp((strokePt - X) / fw + 0.5, 0.0, 1.0);
    if (aaInner <= 1e-4) return res;
    float topFactor = clamp(0.5 - 0.5 * n.y, 0.0, 1.0);
    float darkFactor = clamp((0.72 - uFace0.w) / 0.58, 0.0, 1.0);
    float lightRim = mix(0.22, 0.52, topFactor);
    float darkRim = mix(0.07, 0.16, topFactor);
    float rimAlpha = aaInner * mix(lightRim, darkRim, darkFactor);
    float rimPeak = 1.0;
    res.rgb = mix(res.rgb, float3(rimPeak * res.a), rimAlpha);
    return res;
}
"""

private const val LIQUID_FINISH_AGSL = LIQUID_COMMON_AGSL + LIQUID_FINISH_OPTICS_AGSL + """
uniform float uDensity;
uniform float2 uFinishOrigin;
uniform float uFinishW;
uniform float uFinishH;
uniform float uFaceX;
uniform float uFaceRes;
uniform float2 uFaceOrigin;
uniform float uFaceOn;
uniform float uShInvR;
uniform float uShOpacity;
uniform float uRingOpacity;
uniform float uKFSpread;
uniform float uKFAmount;
uniform float uKFBias;
uniform float uFaceMatOn;
uniform float uClampLimit;
uniform float uHL;
uniform float4 uHLM0;
uniform float4 uHLM1;
uniform float4 uHLM2;
uniform float uHLOval;
uniform float uTintA;
uniform float uTintGrow;
uniform float uTintOn[12];
uniform float4 uTM0;
uniform float4 uTM1;
uniform float4 uTM2;
uniform float4 uPr;
uniform float uPrS;
uniform float uPrIdx;
uniform float4 uPrEl;
uniform float4 uPrElR;
uniform float uFade;
uniform float uSolidOn;
uniform float4 uSolid;
uniform float3 uSolidBg;

float erfp(float x) {
    float s = clamp(x * 0.25 + 0.5, 0.0, 1.0) * 4.0 - 2.0;
    float s2 = s * s;
    return (((0.0029544830322265625 * s2 - 0.034454345703125) * s2 + 0.168212890625) * s2 - 0.560546875) * s + 0.5;
}
float tintGrad(float x) {
    float t = clamp(x * 0.1, 0.0, 1.0);
    float num = (((-0.3899049 * t - 1.4769287) * t + 4.4646204) * t - 3.5882349) * t + 1.0;
    float den = (((3.7781107 * t - 8.4076027) * t + 8.8032015) * t - 4.5733695) * t + 1.0;
    return clamp((1.0 - t) * num / den, 0.0, 1.0);
}
float3 page(float2 uv) {
    if (uSolidOn > 0.5) return uSolidBg;
    float2 maxCoord = max(float2(0.5), min(uValid, uBackSize - 0.5));
    float2 p = clamp(uv, float2(0.5), maxCoord);
    return applyUnderTint(toStraight(float4(content.eval(uLane0 + p))));
}

half4 main(float2 coord) {
    if (coord.x >= uFinishW || coord.y >= uFinishH) return half4(0.0);
    float2 P = coord / uDensity + uFinishOrigin;
    float d;
    float2 n = shapeAt(P, d, 1.5 + 2.0 / max(uDensity, 0.25));
    float fw = max((abs(n.x) + abs(n.y)) / uDensity, 1e-4);
    float cov = clamp(0.5 - d / fw, 0.0, 1.0);
    float2 uv = (P - uBackOrigin) * uBackScale;

    bool isFrosted = uFaceOn < 0.5 && uSolidOn < 0.5;
    float hl = 0.0;
    if (!isFrosted) {
        float eo = -0.5 + d;
        if (!(eo >= fw * 0.5 || cov >= 1.0)) {
            float w = (1.0 - cov) * clamp(-eo / fw + 0.5, 0.0, 1.0);
            float invS = 1.0 / max(1.0 - uKFSpread, 1e-4);
            float dd = n.x;
            float2 vv = clamp((float2(dd, -dd) - uKFSpread) * invS, 0.0, 1.0) * w;
            float2 r = vv / max(1.0 + uKFAmount * (1.0 - vv), float2(1e-4));
            hl = r.x + r.y;
        }
    }
    bool hasShiftD = false;
    float shiftD = 0.0;
    float ring = 0.0;
    if (uRingOpacity > 0.0 && cov > 0.0 && d > -22.0) {
        shiftD = sdfAt(P - float2(0.0, 8.0));
        hasShiftD = true;
        float invR = 1.0 / 5.0;
        float a1 = invR * shiftD;
        float a2 = a1 + 4.0 * invR;
        ring = clamp(erfp(a1 * 0.7071067690849304) - erfp(a2 * 0.7071067690849304), 0.0, 1.0) * cov * uRingOpacity;
    }
    float tA = 0.0;
    if (uTintA > 0.0) {
        float tintClip = clamp(0.5 - (d - uTintGrow) / fw, 0.0, 1.0);
        if (tintClip > 0.0) {
            float dt = d;
            if (uCount > 1.5) {
                dt = 1e5;
                for (int i = 0; i < 12; i++) {
                    if (float(i) >= uCount) break;
                    if (uTintOn[i] > 0.5) dt = dt > 9e4 ? supercircle(abs(P - uEl[i].xy), uEl[i].zw, uElR[i].x, uElR[i].yz).x : smin(dt, supercircle(abs(P - uEl[i].xy), uEl[i].zw, uElR[i].x, uElR[i].yz).x, uElR[i].w);
                }
            }
            tA = uTintA * tintClip * tintGrad(dt);
        }
    }
    float4 shadow = float4(0.0);
    if (cov < 1.0) {
        float amt = 0.0;
        if (uShOpacity > 0.0) {
            if (!hasShiftD) shiftD = sdfAt(P - float2(0.0, 8.0));
            amt = uShOpacity * erfp(uShInvR * shiftD);
        }
        if (cov <= 0.0 && amt < 1e-6 && hl < 1e-6 && ring < 1e-6 && tA < 1e-6) return half4(0.0);
        shadow = float4(0.0, 0.0, 0.0, 0.3 * amt);
    }

    bool hasPageSample = false;
    float3 pageSample = float3(0.0);
    float4 res = float4(0.0);
    if (cov > 0.0) {
        if (uSolidOn > 0.5) {
            res = uSolid;
        } else if (uFaceOn < 0.5) {
            pageSample = page(uv);
            hasPageSample = true;
            res = float4(frostedFace(pageSample), 1.0);
        } else {
            float2 fp = (P - uFaceOrigin) * uFaceRes + float2(uFaceX, 0.0);
            res = float4(float3(content.eval(fp).rgb), 1.0);
        }
    }
    res = mix(shadow, res, cov);
    res = res * (1.0 - ring) + float4(0.0, 0.0, 0.0, ring);
    if (hl > 1e-6) {
        float3 base = res.rgb;
        float a = res.a;
        float3 bgS = float3(0.0);
        if (a < 1.0) {
            if (!hasPageSample) {
                pageSample = page(uv);
                hasPageSample = true;
            }
            float3 s = pageSample;
            float3 s2 = s;
            if (uFaceMatOn > 0.0) {
                float3 f2 = faceMatrix(s);
                f2 = uKFBias < 0.0 ? min(f2, s) : max(f2, s);
                s2 = mix(s, f2, hl);
            }
            base = s2 * (1.0 - a) + base;
            bgS = s;
        }
        float3 base2 = (uKFBias * hl * (3.0 - 2.0 * base) + 1.0) * base;
        float na = (1.0 - a) * hl + a;
        res = float4(base2 - (1.0 - na) * bgS, na);
    }
    if (uClampLimit > 0.0) {
        float3 u = clamp(res.rgb / max(res.a, 1e-4), -0.75, uClampLimit);
        res.rgb = u * res.a;
    }
    if (tA > 0.0) {
        float3 dst = res.rgb;
        if (res.a < 0.9999) {
            if (!hasPageSample) {
                pageSample = page(uv);
                hasPageSample = true;
            }
            dst += (1.0 - res.a) * pageSample;
        }
        res = applyLiquidTint(res, dst, tA, uTM0, uTM1, uTM2);
    }
    if (uPrIdx >= 0.0) {
        float ci = uCount < 1.5 ? cov : clamp(0.5 - supercircle(abs(P - uPrEl.xy), uPrEl.zw, uPrElR.x, uPrElR.yz).x / fw, 0.0, 1.0);
        if (ci > 0.0) {
            float3 dst = res.rgb;
            if (res.a < 0.9999) {
                if (!hasPageSample) {
                    pageSample = page(uv);
                    hasPageSample = true;
                }
                dst += (1.0 - res.a) * pageSample;
            }
            res = applyLiquidPress(res, dst, ci, P, uPr, uPrS);
        }
    }
    if (isFrosted) {
        if (d > -3.0) {
            res = applyFrostedHairline(res, cov, d, n, fw, uDensity);
        }
    } else if (uHL > 0.0 && d > -10.0) {
        float dh = d;
        float2 nh = n;
        if (uCount < 1.5 && uHLOval > 0.0) {
            float2 p = P - uEl[0].xy;
            float2 b = uEl[0].zw;
            float2 ov = float2(p.x, b.x * p.y / max(b.y, 1e-4));
            float2 ovN = dot(ov, ov) > 1e-8 ? normalize(ov) : nh;
            nh = normalize(mix(nh, ovN, uHLOval));
        }
        float X = -dh;
        float fwX = max((abs(nh.x) + abs(nh.y)) / uDensity, 1e-4);
        float c = nh.y;
        float aa = clamp(X / fwX + 0.5, 0.0, 1.0);
        float s1 = clamp(X, 0.0, 1.0);
        float s8 = clamp(X / 8.0, 0.0, 1.0);
        float pk = aa * ((s1 < 1.0 ? 0.25 : 0.0) + 0.75 * (1.0 - s1)) * clamp((1.0 - X) / fwX + 0.5, 0.0, 1.0);
        float pd = aa * (1.0 - s8) * clamp((8.0 - X) / fwX + 0.5, 0.0, 1.0);
        float K = pk * clamp((c - 0.13049) / 0.86951, 0.0, 1.0);
        float F = pk * clamp((-c - 0.13049) / 0.86951, 0.0, 1.0);
        float DK = pd * clamp((c - 0.59326) / 0.40674, 0.0, 1.0);
        float DF = pd * clamp((-c - 0.59326) / 0.40674, 0.0, 1.0);
        float H = X < -5.0 ? 0.0 : K + F + DK / (1.0 + 11.336 * (1.0 - DK)) + DF / (1.0 + 11.336 * (1.0 - DF));
        if (H > 1e-4) {
            float3 dst = res.rgb;
            if (res.a < 0.9999) {
                if (!hasPageSample) {
                    pageSample = page(uv);
                    hasPageSample = true;
                }
                dst += (1.0 - res.a) * pageSample;
            }
            res = applyLiquidHighlight2(res, dst, H, uHLM0, uHLM1, uHLM2);
        }
    }
    res = finalizeLiquidOutput(res);
    if (uFaceOn < 0.5 && cov > 0.0) {
        float ign = fract(52.9829189 * fract(dot(coord, float2(0.06711056, 0.00583715)))) - 0.5;
        res.rgb = clamp(res.rgb + (ign / 255.0) * res.a, float3(0.0), max(float3(res.a), res.rgb));
    }
    return half4(res * uFade);
}
"""

// ---------------------------------------------------------------------------
// 渲染管线（mochi LiquidNode.kt 的 Android / RuntimeShader 路径）
// ---------------------------------------------------------------------------

private const val BACK_SCALE = 0.5f
private const val FACE_RESOLUTION = 2.0f
private const val FACE_PAD_PT = 2.5f

/** RuntimeShader 只在 Android 13+ 的硬件画布上可用；其余情况走 fallback。 */
internal val prismLiquidGlassSupported: Boolean
    get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/** 当前绘制目标是不是硬件加速画布（软件 Bitmap 画布上不能建 RuntimeShader）。 */
private fun DrawScope.canDrawLiquidShader(): Boolean =
    prismLiquidGlassSupported && drawContext.canvas.nativeCanvas.isHardwareAccelerated

/** 软件画布上画 glass 的纯色 fallback。 */
private fun DrawScope.drawGlassFallback(shape: Shape, color: Color) {
    if (color.alpha > 0f) {
        val outline = shape.createOutline(size, layoutDirection, this)
        drawOutline(outline, color = color)
    }
}

/** 一块玻璃的画布描述：形状（相对玻璃节点左上角，pt，着色器坐标系）+ 颜色。 */
@Stable
internal class PrismGlassFrame {
    var shape: Shape? = null
    var fallbackColor: Color? = null
    var shapeCount = 0
        private set
    var cx = 0f; private set
    var cy = 0f; private set
    var hw = 0f; private set
    var hh = 0f; private set
    var radius = 0f; private set
    var darkAmount = 0f
    var density = 1f
    var alpha = 1f
    var tint: Color? = null
    var pressOn = false
    var pressB = 0f
    var pressG = 0f
    var pressX = 0f
    var pressY = 0f
    var pressSigma = 1f

    fun setRect(left: Float, top: Float, right: Float, bottom: Float, corner: Float) {
        cx = (left + right) * 0.5f
        cy = (top + bottom) * 0.5f
        hw = max(0.5f, (right - left) * 0.5f)
        hh = max(0.5f, (bottom - top) * 0.5f)
        radius = corner.coerceIn(0f, min(hw, hh))
        shapeCount = 1
    }
}

private class LiquidFrame(
    val el: FloatArray = FloatArray(LIQUID_MAX_ELEMENTS * 4),
    val er: FloatArray = FloatArray(LIQUID_MAX_ELEMENTS * 4),
    val tintOn: FloatArray = FloatArray(LIQUID_MAX_ELEMENTS),
) {
    var count = 0
}

private class ShaderHolder(private val source: String) {
    private var shader: RuntimeShader? = null
    private val floats = HashMap<String, FloatArray>()
    private val arrays = HashMap<String, FloatArray>()

    /** 着色器编译失败时标记为不可用，后续走 fallback，而不是在绘制里反复抛异常崩溃。 */
    private var broken = false

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun get(): RuntimeShader? {
        if (broken) return null
        shader?.let { return it }
        return try {
            RuntimeShader(source).also { shader = it }
        } catch (_: Throwable) {
            broken = true
            null
        }
    }

    private fun apply(name: String, values: FloatArray) {
        val sh = get() ?: return
        try {
            sh.setFloatUniform(name, values)
        } catch (_: Throwable) {
            broken = true
        }
    }

    fun set1(name: String, v: Float) {
        val arr = floats.getOrPut(name) { FloatArray(1) }
        arr[0] = v
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) apply(name, arr)
    }

    fun set2(name: String, a: Float, b: Float) {
        val arr = floats.getOrPut(name) { FloatArray(2) }
        arr[0] = a; arr[1] = b
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) apply(name, arr)
    }

    fun set3(name: String, a: Float, b: Float, c: Float) {
        val arr = floats.getOrPut(name) { FloatArray(3) }
        arr[0] = a; arr[1] = b; arr[2] = c
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) apply(name, arr)
    }

    fun set4(name: String, a: Float, b: Float, c: Float, d: Float) {
        val arr = floats.getOrPut(name) { FloatArray(4) }
        arr[0] = a; arr[1] = b; arr[2] = c; arr[3] = d
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) apply(name, arr)
    }

    fun setArray(name: String, values: FloatArray) {
        arrays[name] = values
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) apply(name, values)
    }

    fun setMatrix(name: String, m: FloatArray) {
        // 着色器里的矩阵 uniform 都是展开成三行 float4：uFace0/1/2、uBleed0/1/2、uHLM0/1/2、uTM0/1/2。
        // 调用时传的是基名（"uFace"），这里补上 0/1/2 后缀。
        set4("${name}0", m[0], m[1], m[2], m[3])
        set4("${name}1", m[4], m[5], m[6], m[7])
        set4("${name}2", m[8], m[9], m[10], m[11])
    }

    fun renderEffect(child: String): androidx.compose.ui.graphics.RenderEffect? {
        val sh = get() ?: return null
        return try {
            android.graphics.RenderEffect.createRuntimeShaderEffect(sh, child).asComposeRenderEffect()
        } catch (_: Throwable) {
            broken = true
            null
        }
    }

}

private object GlassShaders {
    private val down = ThreadLocal.withInitial { ShaderHolder(LIQUID_DOWN_AGSL) }
    private val face = ThreadLocal.withInitial { ShaderHolder(LIQUID_FACE_AGSL) }
    private val finish = ThreadLocal.withInitial { ShaderHolder(LIQUID_FINISH_AGSL) }
    fun down(): ShaderHolder = down.get()
    fun face(): ShaderHolder = face.get()
    fun finish(): ShaderHolder = finish.get()
}

private class PyramidLayer(
    val layer: GraphicsLayer,
    var validX: Float = -1f,
    var validY: Float = -1f,
    var recorded: Boolean = false,
    var w: Int = 0,
    var h: Int = 0,
)

private fun alignUp(v: Int, align: Int): Int = ((v + align - 1) / align) * align

/**
 * 一块玻璃的渲染状态：背景录制层 + 13 点下采样金字塔（各级 Offscreen 层挂 LIQUID_DOWN 着色器）
 * + 面色层（LIQUID_FACE）+ 收尾层（LIQUID_FINISH），跨帧复用。
 *
 * 与 mochi 的 LiquidGlassNode 同一套流程：背景录制在节点坐标系（原点对齐网格），
 * 2 行紧凑金字塔排进面色层的输入，收尾层读面色层 + 金字塔原样取样（l0）。
 */
internal class PrismLiquidGlassRenderer {
    private var bgLayer: GraphicsLayer? = null
    private var bgOriginX = 0f
    private var bgOriginY = 0f
    private var bgW = 0
    private var bgH = 0
    private var bgValidW = 0f
    private var bgValidH = 0f
    private var bgBs = 0f
    private var bgMaxLod = 0
    private var bgRecorded = false
    private var bgDirty = true

    private val levels = arrayOfNulls<PyramidLayer>(LIQUID_MAX_LOD + 1)

    private var faceLayer: GraphicsLayer? = null
    private var faceW = 0
    private var faceH = 0
    private var faceAtlasW = 0
    private var faceAtlasH = 0
    private var faceEffectKey = 0
    private var faceRecorded = false

    private var finishLayer: GraphicsLayer? = null
    private var finishW = 0
    private var finishH = 0
    private var finishEffectKey = 0
    private var finishRecorded = false
    private var lastFaceKey = 0

    private val frame = LiquidFrame()
    private var recipeCache: PrismGlassRecipe? = null
    private var recipeKey = 0
    private var tintMatrixCacheKey = 0
    private var tintMatrixCache: Matrix34 = FloatArray(12)

    private fun recipe(style: PrismGlassStyle, darkAmount: Float, h: Float): PrismGlassRecipe {
        val key = style.ordinal * 31 + (darkAmount * 1000f).roundToInt() * 131 + (h * 10f).roundToInt() * 7
        recipeCache?.let { if (recipeKey == key) return it }
        return liquidRecipe(style, darkAmount, h).also { recipeCache = it; recipeKey = key }
    }

    private fun tintMatrix(tint: Color, dark: Boolean): Matrix34 {
        val key = tint.hashCode() * 2 + if (dark) 1 else 0
        if (tintMatrixCacheKey == key) return tintMatrixCache
        return liquidTintMatrix(tint.red, tint.green, tint.blue, dark).also {
            tintMatrixCache = it
            tintMatrixCacheKey = key
        }
    }

    /** 玻璃的形状（节点内 px）变了、或节点离开屏幕时调用：下一帧重录背景与各级层。 */
    fun invalidate() {
        bgDirty = true
    }

    /** 节点离开组合时释放所有离屏图层，避免滑页 / 弹窗反复创建后显存泄漏。 */
    fun release(ctx: GraphicsContext) {
        bgLayer?.let { runCatching { ctx.releaseGraphicsLayer(it) } }
        bgLayer = null
        for (i in levels.indices) {
            levels[i]?.let { l -> runCatching { ctx.releaseGraphicsLayer(l.layer) } }
            levels[i] = null
        }
        faceLayer?.let { runCatching { ctx.releaseGraphicsLayer(it) } }
        faceLayer = null
        finishLayer?.let { runCatching { ctx.releaseGraphicsLayer(it) } }
        finishLayer = null
        bgRecorded = false
        bgDirty = true
        faceRecorded = false
        finishRecorded = false
        faceEffectKey = 0
        finishEffectKey = 0
        lastFaceKey = 0
    }

    /** 在节点自己的绘制里画玻璃；调用方在 `drawContent()` 之前调用，先画玻璃面，再画节点内容。 */
    fun draw(
        scope: DrawScope,
        ctx: GraphicsContext,
        density: Density,
        layoutDirection: LayoutDirection,
        state: PrismGlassFrame,
        style: PrismGlassStyle,
        source: PrismBackdrop?,
        glassRoot: LayoutCoordinates?,
    ) {
        if (!scope.canDrawLiquidShader()) return
        if (state.shapeCount < 1) return
        val dens = density.density
        val alpha = state.alpha.coerceIn(0f, 1f)
        if (alpha <= 0.002f) return
        if (!(state.hw > 0f) || !(state.hh > 0f) || state.hw.isNaN() || state.hh.isNaN()) return

        // 着色器坐标系单位是 pt（dp）
        val hMin = (min(state.hw, state.hh) * 2f / dens).coerceAtLeast(1f)
        val recipe = recipe(style, state.darkAmount, hMin)
        val reach = recipe.reach
        packShapes(state)

        val x0 = state.cx - state.hw
        val y0 = state.cy - state.hh
        val x1 = state.cx + state.hw
        val y1 = state.cy + state.hh
        val reachPx = reach * dens
        val fx0 = (x0 - reachPx) / dens
        val fy0 = (y0 - reachPx) / dens
        val finW = ceil(x1 - x0 + reachPx * 2f).toInt().coerceAtLeast(1)
        val finH = ceil(y1 - y0 + reachPx * 2f).toInt().coerceAtLeast(1)

        val bs = dens * BACK_SCALE
        // 取样范围：形状外包 + 配方需要往外看的最远距离（外折射、渗色、模糊半径）
        val hasBleed = recipe.bleedOpacity > 0.001f
        val disp = max(if (recipe.refrOpacity > 0.001f) recipe.outerAmt else 0f, if (hasBleed) recipe.bleedAmt else 0f)
        val blur = max(recipe.blurPt, max(if (hasBleed) recipe.bleedBlurPt else 0f, if (recipe.bfEnabled > 0.5f) recipe.bfRadiusPt else 0f))
        val margin = max(disp, 0f) + blur + 2f
        val rawOriginX = (x0 / dens) - margin
        val rawOriginY = (y0 / dens) - margin
        val rawEndX = (x1 / dens) + margin
        val rawEndY = (y1 / dens) + margin
        val rawW = ceil((rawEndX - rawOriginX) * bs).toInt().coerceAtLeast(2)
        val rawH = ceil((rawEndY - rawOriginY) * bs).toInt().coerceAtLeast(2)
        val maxLod = min(LIQUID_MAX_LOD, max(1, floor(log2(min(rawW, rawH).toFloat())).toInt()))
        val align = 1 shl maxLod
        val grid = align / bs
        val originX = floor(rawOriginX / grid) * grid
        val originY = floor(rawOriginY / grid) * grid
        val validW = floor((rawEndX - originX) * bs).coerceAtLeast(1f)
        val validH = floor((rawEndY - originY) * bs).coerceAtLeast(1f)
        val bw = alignUp(ceil(validW).toInt().coerceAtLeast(1), align)
        val bh = alignUp(ceil(validH).toInt().coerceAtLeast(1), align)

        // 1. 背景录制：把来源图层按 1/2 分辨率录进 bgLayer（网格对齐）。
        // 形状在网格对齐的窗口里移动时不用重录（mochi 的 reuseWindow）：只有窗口覆盖不了新范围、
        // 来源内容变了（bgDirty）、分辨率或方向变了才重录。
        val winCovers = bgRecorded && bgBs == bs &&
            bgOriginX <= rawOriginX && bgOriginY <= rawOriginY &&
            bgOriginX + bgW / bs >= rawEndX && bgOriginY + bgH / bs >= rawEndY &&
            (bgW / bs - (rawEndX - rawOriginX)) <= 48f &&
            (bgH / bs - (rawEndY - rawOriginY)) <= 48f &&
            bgMaxLod == maxLod
        if (bgDirty || !winCovers) {
            val bg = bgLayer ?: ctx.createGraphicsLayer().also { bgLayer = it }
            if (bg.compositingStrategy != LayerCompositingStrategy.Offscreen) {
                bg.compositingStrategy = LayerCompositingStrategy.Offscreen
            }
            bg.clip = true
            bg.recordClipped(density, layoutDirection, IntSize(bw, bh)) {
                scale(bs / dens, bs / dens, Offset.Zero) {
                    translate(-originX * dens, -originY * dens) {
                        if (source != null) drawBackdrop(source, glassRoot)
                    }
                }
            }
            bgW = bw; bgH = bh; bgOriginX = originX; bgOriginY = originY; bgBs = bs
            bgValidW = validW; bgValidH = validH; bgMaxLod = maxLod
            bgRecorded = true
            bgDirty = false
            // 背景重录后，金字塔与面色层都要跟着重建
            for (i in 0..LIQUID_MAX_LOD) levels[i]?.recorded = false
            faceRecorded = false
            finishRecorded = false
        }
        // 实际使用的背景窗口（可能比本次形状范围大）
        val winW = bgW
        val winH = bgH
        val winOriginX = bgOriginX
        val winOriginY = bgOriginY
        val winValidW = bgValidW.coerceAtLeast(1f).coerceAtMost(winW.toFloat())
        val winValidH = bgValidH.coerceAtLeast(1f).coerceAtMost(winH.toFloat())

        // 2. 13 点下采样金字塔：每级是一张 Offscreen 图层 + LIQUID_DOWN 着色器
        val l0 = levels[0] ?: PyramidLayer(ctx.createGraphicsLayer().also {
            it.clip = true
            it.compositingStrategy = LayerCompositingStrategy.Offscreen
        }).also { levels[0] = it }
        val bg = bgLayer
        if (!l0.recorded || l0.w != winW || l0.h != winH) {
            l0.layer.recordClipped(density, layoutDirection, IntSize(winW, winH)) {
                if (bg != null) drawLayer(bg)
            }
            l0.recorded = true
            l0.w = winW; l0.h = winH
            for (i in 1..maxLod) levels[i]?.recorded = false
        }
        for (i in 1..maxLod) {
            val lw = winW shr i
            val lh = winH shr i
            if (lw < 1 || lh < 1) break
            val pl = levels[i] ?: PyramidLayer(ctx.createGraphicsLayer().also {
                it.clip = true
                it.compositingStrategy = LayerCompositingStrategy.Offscreen
            }).also { levels[i] = it }
            val vx = if (i == 1 && winValidW < winW) max(0.5f, floor(winValidW * 0.5f) - 0.5f) else max(0.5f, lw - 0.5f)
            val vy = if (i == 1 && winValidH < winH) max(0.5f, floor(winValidH * 0.5f) - 0.5f) else max(0.5f, lh - 0.5f)
            if (pl.validX != vx || pl.validY != vy) {
                val sh = GlassShaders.down()
                sh.set2("uValid", vx, vy)
                val eff = sh.renderEffect("content")
                if (eff == null) {
                    fallbackGlass(scope, state)
                    return
                }
                pl.layer.renderEffect = eff
                pl.validX = vx; pl.validY = vy
            }
            if (!pl.recorded || pl.w != lw || pl.h != lh) {
                val prev = levels[i - 1]!!
                pl.layer.recordClipped(density, layoutDirection, IntSize(lw, lh)) {
                    scale(0.5f, 0.5f, Offset.Zero) { drawLayer(prev.layer) }
                }
                pl.recorded = true
                pl.w = lw; pl.h = lh
                // 这一级变了，上面各级都要重建
                for (j in i + 1..maxLod) levels[j]?.recorded = false
            }
        }

        // 3. 面色层：输入 = 2 行紧凑金字塔（l0 在 (0,0)，l1..lN 横排在 (x, bh+2)）。
        // 着色器的输出区是 faceOutW×faceOutH，所以图层尺寸取 max(图集, 面色输出)。
        val atlasW = max(winW, winW - (winW shr maxLod) + 2 * (maxLod - 1))
        val atlasH = winH + 2 + (winH shr 1)
        val faceRes = FACE_RESOLUTION
        val faceOriginX = (x0 / dens) - FACE_PAD_PT
        val faceOriginY = (y0 / dens) - FACE_PAD_PT
        val faceOutW = ceil(((x1 - x0) / dens + FACE_PAD_PT * 2f) * faceRes).toInt().coerceAtLeast(1)
        val faceOutH = ceil(((y1 - y0) / dens + FACE_PAD_PT * 2f) * faceRes).toInt().coerceAtLeast(1)
        val faceLayerW = max(atlasW, faceOutW)
        val faceLayerH = max(atlasH, faceOutH)

        val fl = faceLayer ?: ctx.createGraphicsLayer().also {
            it.clip = true
            it.compositingStrategy = LayerCompositingStrategy.Offscreen
            faceLayer = it
        }
        if (fl.compositingStrategy != LayerCompositingStrategy.Offscreen) {
            fl.compositingStrategy = LayerCompositingStrategy.Offscreen
        }
        var faceChanged = false
        if (!faceRecorded || faceW != faceLayerW || faceH != faceLayerH || faceAtlasW != atlasW || faceAtlasH != atlasH) {
            fl.clip = true
            fl.recordClipped(density, layoutDirection, IntSize(faceLayerW, faceLayerH)) {
                var rowX = 0
                for (i in 1..maxLod) {
                    val pl = levels[i] ?: break
                    translate(rowX.toFloat(), (winH + 2).toFloat()) {
                        drawLayer(pl.layer)
                    }
                    rowX += (winW shr i) + 2
                }
                drawLayer(l0.layer)
            }
            faceW = faceLayerW; faceH = faceLayerH; faceAtlasW = atlasW; faceAtlasH = atlasH
            faceRecorded = true
            finishRecorded = false
            faceChanged = true
        }

        val faceKey = listOf(
            recipe.hashCode(), faceOutW, faceOutH, winW, winH, maxLod, (bs * 100).toInt(),
            atlasW, atlasH, (winValidW * 10).toInt(), (winValidH * 10).toInt(),
            (winOriginX * 100).toInt(), (winOriginY * 100).toInt(), (dens * 100).toInt(),
        ).hashCode()
        if (faceKey != faceEffectKey) {
            val sh = GlassShaders.face()
            applyCommon(sh, state, winW, winH, winValidW, winValidH, winOriginX, winOriginY, bs, maxLod)
            sh.set1("uFaceRes", faceRes)
            sh.set2("uFaceOrigin", faceOriginX, faceOriginY)
            sh.set1("uFaceW", faceOutW.toFloat())
            sh.set1("uFaceH", faceOutH.toFloat())
            sh.setMatrix("uFace", recipe.face)
            sh.set1("uLumaComp", recipe.lumaComp)
            applyFaceOptics(sh, recipe, bs, maxLod)
            val eff = sh.renderEffect("content")
            if (eff == null) {
                fallbackGlass(scope, state)
                return
            }
            fl.renderEffect = eff
            faceEffectKey = faceKey
        }

        // 4. 收尾层：输入 = 面色层（左上角，faceOutW×faceOutH）+ 裁切到形状附近的 l0 局部区域
        // （mochi 的 pageCrop，而不是整张 winW×winH），输出每 pt 1 像素，实际可见区为 finW×finH。
        val pagePadPt = 2f
        val rawPx0 = floor((x0 / dens - pagePadPt - winOriginX) * bs).toInt()
        val rawPy0 = floor((y0 / dens - pagePadPt - winOriginY) * bs).toInt()
        val rawPx1 = ceil((x1 / dens + pagePadPt - winOriginX) * bs).toInt()
        val rawPy1 = ceil((y1 / dens + pagePadPt - winOriginY) * bs).toInt()
        val pagePx0 = rawPx0.coerceIn(0, max(0, winW - 1))
        val pagePy0 = rawPy0.coerceIn(0, max(0, winH - 1))
        val pagePx1 = rawPx1.coerceIn(pagePx0 + 1, winW)
        val pagePy1 = rawPy1.coerceIn(pagePy0 + 1, winH)
        val pageW = pagePx1 - pagePx0
        val pageH = pagePy1 - pagePy0
        val pageOriginX = winOriginX + pagePx0 / bs
        val pageOriginY = winOriginY + pagePy0 / bs
        val pageValidW = (winValidW - pagePx0).coerceIn(1f, pageW.toFloat())
        val pageValidH = (winValidH - pagePy0).coerceIn(1f, pageH.toFloat())

        // 面色 (faceOutW×faceOutH) 在 (0,0)，局部 pageCrop 按面积择优横排或竖排。
        val horizW = max(finW, faceOutW + 2 + pageW)
        val horizH = max(finH, max(faceOutH, pageH))
        val vertW = max(finW, max(faceOutW, pageW))
        val vertH = max(finH, faceOutH + 2 + pageH)
        val useHoriz = horizW.toLong() * horizH <= vertW.toLong() * vertH
        val lane0X = if (useHoriz) faceOutW + 2f else 0f
        val lane0Y = if (useHoriz) 0f else faceOutH + 2f
        val outLayerW = if (useHoriz) horizW else vertW
        val outLayerH = if (useHoriz) horizH else vertH
        val out = finishLayer ?: ctx.createGraphicsLayer().also {
            it.clip = true
            it.compositingStrategy = LayerCompositingStrategy.Offscreen
            finishLayer = it
        }
        if (out.compositingStrategy != LayerCompositingStrategy.Offscreen) {
            out.compositingStrategy = LayerCompositingStrategy.Offscreen
        }
        val outW = finW
        val outH = finH
        if (!finishRecorded || finishW != outLayerW || finishH != outLayerH || faceChanged || lastFaceKey != faceKey) {
            out.clip = true
            out.recordClipped(density, layoutDirection, IntSize(outLayerW, outLayerH)) {
                clipRect(0f, 0f, faceOutW.toFloat(), faceOutH.toFloat()) {
                    drawLayer(fl)
                }
                translate(lane0X, lane0Y) {
                    clipRect(0f, 0f, pageW.toFloat(), pageH.toFloat()) {
                        translate(-pagePx0.toFloat(), -pagePy0.toFloat()) {
                            drawLayer(l0.layer)
                        }
                    }
                }
            }
            finishW = outLayerW; finishH = outLayerH
            finishRecorded = true
            lastFaceKey = faceKey
        }

        val tint = state.tint
        val finishKey = listOf(
            faceKey, outW, outH, pageW, pageH, pagePx0, pagePy0, lane0X, lane0Y,
            (fx0 * 10).toInt(), (fy0 * 10).toInt(), alpha, tint, recipe.hashCode(),
            state.pressOn, (state.pressB * 100).toInt(), (state.pressG * 100).toInt(),
            (state.pressX * 10).toInt(), (state.pressY * 10).toInt(), (state.pressSigma * 10).toInt(),
            state.darkAmount, state.density, frame.el[0], frame.el[1], frame.el[2], frame.el[3], frame.er[0], frame.er[1], frame.er[2],
        ).hashCode()
        if (finishKey != finishEffectKey) {
            val sh = GlassShaders.finish()
            applyCommon(sh, state, pageW, pageH, pageValidW, pageValidH, pageOriginX, pageOriginY, bs, 0, lane0X, lane0Y)
            sh.set1("uDensity", dens)
            sh.set2("uFinishOrigin", fx0, fy0)
            sh.set1("uFinishW", outW.toFloat())
            sh.set1("uFinishH", outH.toFloat())
            sh.setMatrix("uFace", recipe.face)
            sh.set1("uLumaComp", recipe.lumaComp)
            sh.set1("uFaceX", 0f)
            sh.set1("uFaceRes", faceRes)
            sh.set2("uFaceOrigin", faceOriginX, faceOriginY)
            sh.set1("uFaceOn", 1f)
            sh.set1("uSolidOn", 0f)
            sh.set4("uSolid", 0f, 0f, 0f, 0f)
            sh.set3("uSolidBg", 0f, 0f, 0f)
            sh.set1("uShInvR", 1f / recipe.shadowRadius)
            sh.set1("uShOpacity", recipe.shadowOpacity)
            sh.set1("uRingOpacity", recipe.ringOpacity)
            sh.set1("uKFSpread", recipe.kfSpread)
            sh.set1("uKFAmount", recipe.kfAmount)
            sh.set1("uKFBias", recipe.kfBias)
            sh.set1("uFaceMatOn", 1f)
            sh.set1("uClampLimit", recipe.clampLimit)
            sh.set1("uHL", recipe.highlight)
            sh.setMatrix("uHLM", recipe.highlightMatrix)
            sh.set1("uHLOval", recipe.highlightOval)
            if (tint != null && tint.alpha > 0f) {
                sh.set1("uTintA", tint.alpha)
                sh.setMatrix("uTM", tintMatrix(tint, recipe.darkAmount >= 0.5f))
            } else {
                sh.set1("uTintA", 0f)
                sh.setMatrix("uTM", FloatArray(12))
            }
            sh.set1("uTintGrow", recipe.tintGrow)
            frame.tintOn.fill(0f)
            frame.tintOn[0] = 1f
            sh.setArray("uTintOn", frame.tintOn)
            if (state.pressOn && state.pressB + state.pressG > 1e-4f) {
                sh.set4("uPr", state.pressB, state.pressG, state.pressX, state.pressY)
                sh.set1("uPrS", state.pressSigma.coerceAtLeast(0.01f))
                sh.set1("uPrIdx", 0f)
                sh.set4("uPrEl", frame.el[0], frame.el[1], frame.el[2], frame.el[3])
                sh.set4("uPrElR", frame.er[0], frame.er[1], frame.er[2], 0f)
            } else {
                sh.set4("uPr", 0f, 0f, 0f, 0f)
                sh.set1("uPrS", 1f)
                sh.set1("uPrIdx", -1f)
                sh.set4("uPrEl", 0f, 0f, 0f, 0f)
                sh.set4("uPrElR", 0f, 0f, 0f, 0f)
            }
            sh.set1("uFade", alpha)
            val eff = sh.renderEffect("content")
            if (eff == null) {
                fallbackGlass(scope, state)
                return
            }
            out.renderEffect = eff
            finishEffectKey = finishKey
        }

        // 5. 画到节点上：收尾层按 (fx0, fy0) 平移后贴上，只画 visible 的 finW×finH
        scope.translate(fx0 * dens, fy0 * dens) {
            scope.clipRect(0f, 0f, outW.toFloat(), outH.toFloat()) { drawLayer(out) }
        }
    }

    /** 着色器不可用时退回纯色玻璃，避免空白或崩溃。 */
    private fun fallbackGlass(scope: DrawScope, state: PrismGlassFrame) {
        val color = state.fallbackColor ?: return
        val shape = state.shape ?: CircleShape
        scope.drawGlassFallback(shape, color)
    }

    private fun packShapes(state: PrismGlassFrame) {
        val f = frame
        f.el.fill(0f)
        f.er.fill(0f)
        f.count = 1
        val d = state.density
        val cx = state.cx / d
        val cy = state.cy / d
        val hw = state.hw / d
        val hh = state.hh / d
        val r = state.radius / d
        f.el[0] = cx
        f.el[1] = cy
        f.el[2] = hw
        f.el[3] = hh
        cornerKInto(hw, hh, min(r, min(hw, hh)), f.er, 0)
        f.er[3] = 0f
    }

    private fun applyCommon(
        sh: ShaderHolder,
        state: PrismGlassFrame,
        bw: Int,
        bh: Int,
        validW: Float,
        validH: Float,
        originX: Float,
        originY: Float,
        bs: Float,
        maxLod: Int,
        lane0X: Float = 0f,
        lane0Y: Float = 0f,
    ) {
        sh.set1("uCount", frame.count.toFloat())
        sh.setArray("uEl", frame.el)
        sh.setArray("uElR", frame.er)
        sh.set2("uLane0", lane0X, lane0Y)
        sh.set2("uValid", min(bw - 0.5f, max(0.5f, floor(validW) - 0.5f)), min(bh - 0.5f, max(0.5f, floor(validH) - 0.5f)))
        sh.set2("uBackSize", bw.toFloat(), bh.toFloat())
        sh.set2("uBackOrigin", originX, originY)
        sh.set1("uBackScale", bs)
        sh.set1("uMaxLod", maxLod.toFloat())
        sh.set4("uCap", 0f, 0f, 0f, 0f)
        sh.set1("uCapOn", 0f)
        sh.set4("uUnderTint", 0f, 0f, 0f, 0f)
    }

    private fun applyFaceOptics(sh: ShaderHolder, r: PrismGlassRecipe, bs: Float, maxLod: Int) {
        sh.set1("uInnerAmt", r.innerAmt)
        sh.set1("uInnerInvH", r.innerInvH)
        sh.set1("uOuterAmt", r.outerAmt)
        sh.set1("uOuterInvH", r.outerInvH)
        sh.set1("uRefrOpacity", r.refrOpacity)
        sh.set1("uBlurRadius", r.blurPt * bs)
        sh.set4("uBlurAlpha", r.blurAlpha[0], r.blurAlpha[1], r.blurAlpha[2], r.blurAlpha[3])
        sh.set4("uBlurDist", r.blurDist[0], r.blurDist[1], r.blurDist[2], r.blurDist[3])
        sh.set1("uBleedAmt", r.bleedAmt)
        sh.set1("uBleedInvH", r.bleedInvH)
        val maxLodF = maxLod.toFloat()
        val bleedRawLod = lodForRadius(r.bleedBlurPt * bs)
        val bleedLod = bleedRawLod.coerceIn(0f, maxLodF)
        val bleedL0 = floor(bleedLod)
        val bleedS0 = 2f.pow(-bleedL0)
        sh.set4("uBleedLod", bleedL0, bleedLod - bleedL0, bleedS0, bleedS0 * 0.5f)
        sh.set1("uBleedOpacity", r.bleedOpacity)
        sh.set2("uBleedDarken", r.bleedDarken[0], r.bleedDarken[1])
        sh.setMatrix("uBleed", r.bleed)
        val bfRawLod = lodForRadius(r.bfRadiusPt * bs)
        val bfLod = bfRawLod.coerceIn(0f, maxLodF)
        val bfL0 = floor(bfLod)
        val bfS0 = 2f.pow(-bfL0)
        sh.set4("uBF", bfRawLod * 0.25f, r.bfDarken, r.bfLighten, r.bfNormal)
        sh.set4("uBFLod", bfL0, bfLod - bfL0, bfS0, bfS0 * 0.5f)
        sh.set1("uBFEnabled", r.bfEnabled)
    }
}

// ---------------------------------------------------------------------------
// 背景来源（mochi 的 MochiBackdrop 精简版）
// ---------------------------------------------------------------------------

/**
 * 玻璃取样的背景来源：一块被录制到 GraphicsLayer 的页面内容。
 *
 * 用法（和 mochi 的 MochiBackdrop 一样）：
 * ```
 * val backdrop = rememberPrismBackdrop()
 * Box {
 *     PageContent(Modifier.prismBackdropSource(backdrop))
 *     CompositionLocalProvider(LocalPrismBackdrop provides backdrop) {
 *         GlassButton(...)   // 玻璃是来源的兄弟，画在它上面
 *     }
 * }
 * ```
 *
 * 玻璃节点在绘制时把来源图层按「来源坐标 → 玻璃节点坐标」的偏移贴进自己的背景录制层，
 * 再跑金字塔 / 面色 / 收尾着色器。没有来源时玻璃退回 mochi 的 fallback 纯色。
 */
@Stable
class PrismBackdrop internal constructor(
    /** 录进来源的底色（页面底色）；补在不透明背景上，模糊后透明处不会露出未模糊的内容。 */
    internal val background: () -> Color,
    internal val solidColor: (() -> Color)? = null,
) {
    internal var layer: GraphicsLayer? = null
    internal var coordinates: LayoutCoordinates? = null
    internal val dependents = ArrayList<PrismLiquidGlassNode>()

    /** 来源内容重录的版本号；玻璃据此判断是否需要重录背景层。 */
    internal var epoch: Int = 0

    internal fun invalidate() {
        epoch++
    }
}

/**
 * 页面背景来源。[background] 应等于页面底色（默认取当前主题的页面色），会垫在录制的来源下面。
 */
@Composable
fun rememberPrismBackdrop(background: Color? = null): PrismBackdrop {
    val colors = LocalPrismColors.current
    val bg by rememberUpdatedState(background ?: PrismSurface.Page.colorOf(colors))
    return remember { PrismBackdrop(background = { bg }) }
}

/**
 * 纯色画布来源（mochi 的 `rememberSolidBackdrop`）：正文按钮不能取样包含它自己的页面，
 * 所以用页面底色作画布，仍然走完整的液态玻璃配方（面色矩阵、折射、高光、投影），只是没有背景模糊。
 */
@Composable
internal fun rememberPrismSolidBackdrop(color: () -> Color): PrismBackdrop {
    val c = rememberUpdatedState(color)
    return remember { PrismBackdrop(background = { Color.Unspecified }, solidColor = { c.value() }) }
}

/** 玻璃背后的内容来源；没有提供时玻璃退回 mochi 的 fallback 纯色。 */
val LocalPrismBackdrop: ProvidableCompositionLocal<PrismBackdrop?> = compositionLocalOf { null }

/** 把这块内容录进 [backdrop] 的图层，供玻璃取样；玻璃必须画在它外面（兄弟节点）。 */
fun Modifier.prismBackdropSource(backdrop: PrismBackdrop): Modifier =
    this.graphicsLayer().then(PrismBackdropSourceElement(backdrop))

private data class PrismBackdropSourceElement(val backdrop: PrismBackdrop) : ModifierNodeElement<PrismBackdropSourceNode>() {
    override fun create(): PrismBackdropSourceNode = PrismBackdropSourceNode(backdrop)
    override fun update(node: PrismBackdropSourceNode) { node.updateBackdrop(backdrop) }
    override fun InspectorInfo.inspectableProperties() { name = "prismBackdropSource" }
}

private class PrismBackdropSourceNode(
    var backdrop: PrismBackdrop,
) : Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {
    private var layer: GraphicsLayer? = null
    private var coordinates: LayoutCoordinates? = null

    override fun onAttach() {
        backdrop.layer = layer
        backdrop.coordinates = coordinates
    }

    override fun onDetach() {
        if (backdrop.layer === layer) backdrop.layer = null
        if (backdrop.coordinates === coordinates) backdrop.coordinates = null
        layer?.let { l ->
            runCatching { requireGraphicsContext().releaseGraphicsLayer(l) }
        }
        layer = null
    }

    fun updateBackdrop(next: PrismBackdrop) {
        if (next === backdrop) return
        if (backdrop.layer === layer) backdrop.layer = null
        if (backdrop.coordinates === coordinates) backdrop.coordinates = null
        backdrop = next
        next.layer = layer
        next.coordinates = coordinates
        next.invalidate()
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        this.coordinates = coordinates
        backdrop.coordinates = coordinates
    }

    override fun ContentDrawScope.draw() {
        // 软件画布上不能录离屏图层；直接画内容，玻璃节点会走 fallback。
        if (!canDrawLiquidShader()) {
            this@draw.drawContent()
            return
        }
        try {
            val ctx = requireGraphicsContext()
            val l = layer ?: ctx.createGraphicsLayer().also {
                it.clip = true
                it.compositingStrategy = LayerCompositingStrategy.Offscreen
                layer = it
                backdrop.layer = it
            }
            val w = ceil(size.width).toInt().coerceAtLeast(1)
            val h = ceil(size.height).toInt().coerceAtLeast(1)
            // 每次绘制都重录：内容滚动 / 动画时玻璃才能跟着变。录制本身是一次离屏绘制，
            // 只有来源内容被重绘时才会发生（Compose 按需重绘）。
            // 用 DrawScope.record 保留当前 DrawScope 的绘制上下文，drawContent() 才会落到这张图层里。
            recordClipped(l, IntSize(w, h)) {
                this@draw.drawContent()
            }
            backdrop.invalidate()
            for (i in backdrop.dependents.indices.reversed()) {
                val dep = backdrop.dependents[i]
                if (dep.isAttached) dep.invalidateDraw() else backdrop.dependents.removeAt(i)
            }
            drawLayer(l)
        } catch (_: Throwable) {
            this@draw.drawContent()
        }
    }
}

private fun GraphicsLayer.recordClipped(density: Density, layoutDirection: LayoutDirection, size: IntSize, block: DrawScope.() -> Unit) {
    setRectOutline(size = size.toSize())
    record(density, layoutDirection, size, block)
}

private fun DrawScope.recordClipped(layer: GraphicsLayer, size: IntSize, block: DrawScope.() -> Unit) {
    layer.setRectOutline(size = size.toSize())
    layer.record(size, block)
}

/** 在玻璃节点自己的背景层里画出来源：纯色画布直接铺满；图层来源按坐标偏移贴进来。 */
private fun DrawScope.drawBackdrop(source: PrismBackdrop, glassRoot: LayoutCoordinates?) {
    val solid = source.solidColor
    if (solid != null) {
        val c = solid()
        if (c.alpha > 0f) drawRect(c, topLeft = Offset(-1e5f, -1e5f), size = Size(2e5f, 2e5f))
        return
    }
    val bg = source.background()
    if (bg != Color.Unspecified && bg.alpha > 0f) {
        drawRect(bg, topLeft = Offset(-1e5f, -1e5f), size = Size(2e5f, 2e5f))
    }
    val l = source.layer ?: return
    if (l.size.width <= 0 || l.size.height <= 0) return
    val coords = source.coordinates ?: return
    var dx = 0f
    var dy = 0f
    if (glassRoot != null && glassRoot.isAttached && coords.isAttached) {
        // 来源左上角在玻璃节点坐标系里的位置：录进玻璃的背景层时，来源从那里开始画。
        val p = glassRoot.localPositionOf(coords, Offset.Zero)
        dx = p.x
        dy = p.y
    }
    translate(dx, dy) {
        drawLayer(l)
    }
}

// ---------------------------------------------------------------------------
// Compose 接入
// ---------------------------------------------------------------------------

/** 一块液态玻璃的渲染状态（背景层、金字塔、面色层、收尾层都挂在里面，跨帧复用）。 */
@Stable
internal class PrismLiquidGlassState {
    internal val frame = PrismGlassFrame()
    internal val renderer = PrismLiquidGlassRenderer()
}

internal fun Modifier.prismLiquidGlass(
    state: PrismLiquidGlassState,
    style: PrismGlassStyle,
    darkAmount: () -> Float,
    tint: () -> Color?,
    alpha: () -> Float,
    shape: Shape,
    source: PrismBackdrop?,
    fallback: () -> Color,
): Modifier = this then PrismLiquidGlassElement(state, style, darkAmount, tint, alpha, shape, source, fallback)

internal data class PrismLiquidGlassElement(
    val state: PrismLiquidGlassState,
    val style: PrismGlassStyle,
    val darkAmount: () -> Float,
    val tint: () -> Color?,
    val alpha: () -> Float,
    val shape: Shape,
    val source: PrismBackdrop?,
    val fallback: () -> Color,
) : ModifierNodeElement<PrismLiquidGlassNode>() {
    override fun create(): PrismLiquidGlassNode =
        PrismLiquidGlassNode(state, style, darkAmount, tint, alpha, shape, source, fallback)

    override fun update(node: PrismLiquidGlassNode) {
        node.style = style
        node.darkAmount = darkAmount
        node.tint = tint
        node.alpha = alpha
        node.shape = shape
        node.updateSource(source)
        node.fallback = fallback
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "prismLiquidGlass"
        properties["style"] = style
    }
}

/**
 * 玻璃节点：先在 `renderer.draw` 里画玻璃面（含投影 / 环形阴影 / 边缘高光），
 * 再 `drawContent()` 把节点内容盖在玻璃上。
 */
internal class PrismLiquidGlassNode(
    val state: PrismLiquidGlassState,
    var style: PrismGlassStyle,
    var darkAmount: () -> Float,
    var tint: () -> Color?,
    var alpha: () -> Float,
    var shape: Shape,
    var source: PrismBackdrop?,
    var fallback: () -> Color,
) : Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {
    private var lastW = 0f
    private var lastH = 0f
    private var lastShape: Shape? = null
    private var lastCorner = 0f
    private var lastSourceEpoch = -1
    private var lastSource: PrismBackdrop? = null
    private var coordinates: LayoutCoordinates? = null
    private var lastSourceOffset: Offset? = null
    private var lastLayoutOffset: Offset? = null

    override fun onAttach() {
        source?.dependents?.add(this)
    }

    override fun onDetach() {
        source?.dependents?.remove(this)
        val ctx = runCatching { requireGraphicsContext() }.getOrNull()
        if (ctx != null) state.renderer.release(ctx)
    }

    fun updateSource(newSource: PrismBackdrop?) {
        if (newSource === source) return
        source?.dependents?.remove(this)
        source = newSource
        newSource?.dependents?.add(this)
        lastLayoutOffset = null
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        this.coordinates = coordinates
        val src = source?.takeIf { it.solidColor == null } ?: return
        val sc = src.coordinates ?: return
        if (!coordinates.isAttached || !sc.isAttached) return
        val p = coordinates.localPositionOf(sc, Offset.Zero)
        if (p != lastLayoutOffset) {
            lastLayoutOffset = p
            state.renderer.invalidate()
        }
    }

    override fun ContentDrawScope.draw() {
        val w = size.width
        val h = size.height
        val outline = shape.createOutline(size, layoutDirection, this)
        val corner: Float = when (outline) {
            is androidx.compose.ui.graphics.Outline.Rounded -> {
                val r = outline.roundRect
                val a: Float = r.topLeftCornerRadius.x
                val b: Float = r.topRightCornerRadius.x
                val c: Float = r.bottomLeftCornerRadius.x
                val e: Float = r.bottomRightCornerRadius.x
                kotlin.math.min(kotlin.math.min(a, b), kotlin.math.min(c, e))
            }
            is androidx.compose.ui.graphics.Outline.Rectangle -> 0f
            else -> min(w, h) * 0.5f
        }
        val frame = state.frame
        val d: Density = this@draw
        frame.density = d.density
        frame.shape = shape
        frame.setRect(0f, 0f, w, h, corner)
        frame.darkAmount = darkAmount().coerceIn(0f, 1f)
        frame.alpha = alpha()
        frame.tint = tint()
        frame.fallbackColor = fallback()
        val srcEpoch = source?.epoch ?: -1
        val src = source
        val gcoords = coordinates
        // 软件画布 / 来源还没录好图层时先画 fallback 玻璃，来源录好后下一帧自动切到液态玻璃。
        if (!canDrawLiquidShader() || src == null || (src.solidColor == null && src.layer == null)) {
            drawGlassFallback(shape, fallback())
            this@draw.drawContent()
            return
        }
        // 来源相对玻璃的偏移变了就重录背景（玻璃移动、来源移动都走这里）；纯色画布不需要坐标。
        var offX = 0f
        var offY = 0f
        if (src.solidColor == null && gcoords != null && gcoords.isAttached && src.coordinates != null && src.coordinates!!.isAttached) {
            val p = gcoords.localPositionOf(src.coordinates!!, Offset.Zero)
            offX = p.x; offY = p.y
        }
        if (src.solidColor == null && Offset(offX, offY) != lastSourceOffset) {
            lastSourceOffset = Offset(offX, offY)
            state.renderer.invalidate()
        }
        if (w != lastW || h != lastH || corner != lastCorner || shape != lastShape || src != lastSource || srcEpoch != lastSourceEpoch) {
            lastW = w; lastH = h; lastCorner = corner; lastShape = shape
            lastSource = src; lastSourceEpoch = srcEpoch
            state.renderer.invalidate()
        }
        try {
            val ctx = requireGraphicsContext()
            state.renderer.draw(this, ctx, d, layoutDirection, frame, style, src, gcoords)
        } catch (_: Throwable) {
            // 任何绘制期异常都不能让整个 App 崩溃：退回纯色玻璃，下一帧仍可重试。
            drawGlassFallback(shape, fallback())
        }
        this@draw.drawContent()
    }
}

/**
 * prism 的液态玻璃容器：mochi-compose 的 Glass 引擎（配方 + AGSL 着色器 + 13 点金字塔背景模糊）。
 *
 * [shape] 决定轮廓（圆角矩形 / 胶囊 / 圆），玻璃短边决定配方档位（8 pt 模糊、面色矩阵、折射、渗色、
 * 高光描边、投影）。玻璃取的是 [LocalPrismBackdrop]（或显式 [backdrop]）里的页面图层，所以玻璃必须
 * 和来源是兄弟节点、画在它上面。
 *
 * [tint] 做 mochi 的 vibrantColorMatrix 染色（不改明暗）；[darkAmount] 是 0..1 的深浅混合（默认跟主题）。
 * Android 13 以下没有 RuntimeShader，或没有背景来源时，退回 [PrismGlassStyle.fallbackOf] 纯色玻璃。
 */
@Composable
internal fun PrismLiquidGlassBox(
    modifier: Modifier = Modifier,
    style: PrismGlassStyle = PrismGlassStyle.Regular,
    shape: Shape = CircleShape,
    darkAmount: (() -> Float)? = null,
    tint: Color? = null,
    alpha: Float = 1f,
    backdrop: PrismBackdrop? = LocalPrismBackdrop.current,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = LocalPrismColors.current
    val solidBackdrop = rememberPrismSolidBackdrop { colors.surface }
    val effectiveBackdrop = backdrop ?: solidBackdrop
    val fallbackColor = remember(colors, style, alpha) {
        val c = PrismGlassStyle.fallbackOf(colors, thick = style == PrismGlassStyle.Thick)
        if (alpha < 1f) c.copy(alpha = c.alpha * alpha) else c
    }
    val useShader = prismLiquidGlassSupported
    if (!useShader) {
        Box(
            modifier
                .graphicsLayer {
                    if (alpha < 1f) this.alpha = alpha
                }
                .background(fallbackColor, shape),
            contentAlignment = contentAlignment,
            content = content,
        )
        return
    }
    val state = remember { PrismLiquidGlassState() }
    val themeDark = if (colors.dark) 1f else 0f
    val dark by rememberUpdatedState(darkAmount ?: { themeDark })
    // 和 mochi 的 GlassBody 一样：玻璃是铺满父容器的背景 Spacer（先画），内容 Box 在它上面；
    // 玻璃节点自身不画内容，所以 draw() 里只调 renderer.draw，不再 drawContent。
    Box(modifier.graphicsLayer(), propagateMinConstraints = true) {
        Box(
            Modifier
                .matchParentSize()
                .prismLiquidGlass(
                    state = state,
                    style = style,
                    darkAmount = { dark() },
                    tint = { tint },
                    alpha = { alpha },
                    shape = shape,
                    source = effectiveBackdrop,
                    fallback = { fallbackColor },
                ),
        )
        Box(contentAlignment = contentAlignment, content = content)
    }
}
