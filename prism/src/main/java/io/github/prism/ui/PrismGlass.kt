package io.github.prism.ui

import android.graphics.RectF
import android.os.Build
import android.graphics.RuntimeShader
import android.graphics.RenderEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp

/**
 * prism's liquid glass, the way `prism_ui/lib/liquid_glass.dart` does it with an AGSL
 * fragment shader: the backdrop is **refracted** at the glass's edge, blurred a little,
 * its saturation lifted, then tinted and given a specular rim and a hairline.
 *
 * Compose has no backdrop sampler, so the host draws the page into a layer the shader
 * can read (`RenderEffect.createRuntimeShaderEffect(…, "content")`): everything outside
 * the glass rect passes through untouched, everything under it is bent toward the rim
 * the way a thick lens does. Needs API 33; below that the glass falls back to
 * [PrismGlassSurface]'s tint + rim, which is the same look without the refraction.
 */
private const val GLASS_AGSL = """
uniform shader content;
uniform float4 rect;        // x0, y0, x1, y1 in layer pixels
uniform float radius;
uniform float refraction;   // edge displacement, px
uniform float bevel;        // width of the lensing band, px
uniform float blurAmount;   // px
uniform float4 tint;        // rgba 0..1
uniform float saturation;
uniform float rim;
uniform float hairline;

float sdRoundRect(float2 p, float2 halfSize, float r) {
    float2 q = abs(p) - halfSize + float2(r);
    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 fragCoord) {
    half4 base = content.eval(fragCoord);
    float2 center = (rect.xy + rect.zw) * 0.5;
    float2 halfSize = (rect.zw - rect.xy) * 0.5;
    float d = sdRoundRect(fragCoord - center, halfSize, radius);
    if (d > 1.5) {
        return base;
    }
    // Inside the glass: bend the backdrop toward the rim, the way a beveled lens does.
    float2 dir = normalize(fragCoord - center + float2(0.0001));
    float band = smoothstep(0.0, bevel, -d);          // 1 at the rim, 0 well inside
    float2 shift = dir * refraction * (1.0 - band) * step(d, 0.0);
    float3 acc = float3(0.0);
    acc += content.eval(fragCoord + shift).rgb;
    acc += content.eval(fragCoord + shift + float2(blurAmount, 0.0)).rgb;
    acc += content.eval(fragCoord + shift - float2(blurAmount, 0.0)).rgb;
    acc += content.eval(fragCoord + shift + float2(0.0, blurAmount)).rgb;
    acc += content.eval(fragCoord + shift - float2(0.0, blurAmount)).rgb;
    acc /= 5.0;
    // Liquid glass keeps the colours behind it vivid.
    float luma = dot(acc, float3(0.2126, 0.7152, 0.0722));
    acc = mix(float3(luma), acc, saturation);
    acc = mix(acc, tint.rgb, tint.a);
    // A specular line along the top rim, and a hairline around the whole shape.
    float fromTop = clamp((fragCoord.y - rect.y) / max(halfSize.y, 1.0), 0.0, 1.0);
    acc += rim * (1.0 - band) * (1.0 - fromTop) * 0.6;
    float edge = 1.0 - smoothstep(0.0, 1.5, abs(d));
    acc = mix(acc, float3(1.0), hairline * edge * 0.6);
    float a = smoothstep(1.5, -1.5, d);
    return half4(acc * a + base.rgb * (1.0 - a), max(a, base.a));
}
"""

/** The numbers FlClash's glass is fitted with, in dp where a length. */
object PrismGlassStyle {
    val refraction = 14.dp
    val bevel = 14.dp
    const val blurAmount = 1.6f
    const val saturation = 1.8f
    const val rim = 0.32f
    const val hairline = 0.30f

    fun tintOf(colors: PrismColors): Color =
        if (colors.dark) colors.surface.copy(alpha = 0.52f) else colors.surfaceBright.copy(alpha = 0.34f)
}

/** True where the refraction shader can run (API 33+). */
val isGlassSupported: Boolean
    get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/**
 * A glass surface without refraction: tint, a 1 dp rim and a sheen. Use it where the
 * backdrop is not something the host can hand over as a layer (a dialog), or below
 * API 33. It reads as glass over busy content, it just does not bend it.
 */
@Composable
fun PrismGlassSurface(
    shape: Shape,
    modifier: Modifier = Modifier,
    colors: PrismColors = LocalPrismColors.current,
    content: @Composable () -> Unit,
) {
    val rimColor = Color.White.copy(alpha = if (colors.dark) 0.18f else 0.45f)
    Box(
        modifier
            .clip(shape)
            .background(PrismGlassStyle.tintOf(colors))
            .background(
                Brush.verticalGradient(
                    listOf(rimColor.copy(alpha = rimColor.alpha * 0.7f), Color.Transparent),
                ),
            ),
    ) {
        content()
    }
}

/**
 * A page with a liquid-glass [dock] floating over it.
 *
 * The page is drawn into a layer the shader reads, so what sits under the dock bends
 * and blurs at its rim; the dock's own glyphs and labels are drawn *after* that layer,
 * so they stay crisp. The dock's rect is measured, not guessed.
 *
 * Below API 33 this degrades to [PrismGlassSurface]: the dock is still tinted glass, the
 * page behind it just is not refracted.
 */
@Composable
fun PrismGlassDockHost(
    items: List<PrismDockItem>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = LocalPrismColors.current
    var layerOrigin by remember { mutableStateOf(Offset.Zero) }
    var dockRect by remember { mutableStateOf<RectF?>(null) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val shader = remember { if (isGlassSupported) RuntimeShader(GLASS_AGSL) else null }
    val effect = remember { mutableStateOf<android.graphics.RenderEffect?>(null) }

    SideEffect {
        val s = shader ?: return@SideEffect
        val rect = dockRect ?: return@SideEffect
        s.setFloatUniform("rect", rect.left, rect.top, rect.right, rect.bottom)
        s.setFloatUniform("radius", rect.height() / 2f)
        s.setFloatUniform("refraction", with(density) { PrismGlassStyle.refraction.toPx() })
        s.setFloatUniform("bevel", with(density) { PrismGlassStyle.bevel.toPx() })
        s.setFloatUniform("blurAmount", PrismGlassStyle.blurAmount)
        val tint = PrismGlassStyle.tintOf(colors)
        s.setFloatUniform(
            "tint",
            tint.red,
            tint.green,
            tint.blue,
            tint.alpha,
        )
        s.setFloatUniform("saturation", PrismGlassStyle.saturation)
        s.setFloatUniform("rim", PrismGlassStyle.rim)
        s.setFloatUniform("hairline", PrismGlassStyle.hairline)
        effect.value = RenderEffect.createRuntimeShaderEffect(s, "content")
    }

    Box(modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { layerOrigin = it.positionInRoot() }
                .graphicsLayer {
                    val e = effect.value
                    if (e != null) renderEffect = e.asComposeRenderEffect()
                },
        ) {
            content()
        }
        PrismDock(
            items = items,
            selected = selected,
            onSelect = onSelect,
            glass = true,
            transparent = false,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .onGloballyPositioned { coords ->
                    val root = coords.positionInRoot()
                    dockRect = RectF(
                        root.x - layerOrigin.x,
                        root.y - layerOrigin.y,
                        root.x - layerOrigin.x + coords.size.width,
                        root.y - layerOrigin.y + coords.size.height,
                    )
                },
        )
    }
}
