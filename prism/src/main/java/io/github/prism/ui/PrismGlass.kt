package io.github.prism.ui

import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * prism's liquid glass: the backdrop under the dock is blurred, its saturation and
 * brightness adjusted, then veiled, rimmed, and given a top highlight — using the
 * default parameters of the in-app Glass Dock tool (`GlassDockPage` -> `DockParams`).
 *
 * Compose has no backdrop sampler, so the host draws the page into a layer the shader
 * can read (`RenderEffect.createRuntimeShaderEffect(…, "content")`): everything outside
 * the dock rect passes through untouched, everything under it is frosted with the same
 * look the wallpaper dock exports. Needs API 33; below that the glass falls back to a
 * tinted glass dock without the blur.
 */
private const val GLASS_AGSL = """
uniform shader content;
uniform float4 rect;        // x0, y0, x1, y1 in layer pixels
uniform float radius;
uniform float blurRadius;   // px, scaled like the wallpaper dock tool (10 at 1280 wide)
uniform float veilTop;
uniform float veilBot;
uniform float darken;
uniform float saturation;
uniform float rim;
uniform float rimWidth;     // px
uniform float spec;
uniform float shadow;       // 0..1 drop shadow strength (0.45 default)
uniform float shadowBlur;   // px, blur of the drop shadow (26 at 1280 wide)

float sdRoundRect(float2 p, float2 halfSize, float r) {
    float2 q = abs(p) - halfSize + float2(r);
    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 fragCoord) {
    half4 base = content.eval(fragCoord);
    float2 center = (rect.xy + rect.zw) * 0.5;
    float2 halfSize = (rect.zw - rect.xy) * 0.5;
    float d = sdRoundRect(fragCoord - center, halfSize, radius);

    // Drop shadow under the capsule (the tool's shadow: offset down, blurred).
    float2 shadowCenter = center + float2(0.0, shadowBlur * 0.35);
    float shadowD = sdRoundRect(fragCoord - shadowCenter, halfSize, radius);
    float shadowMask = (1.0 - smoothstep(-shadowBlur * 0.2, shadowBlur, shadowD + shadowBlur * 0.8)) * shadow;
    base.rgb *= (1.0 - shadowMask);

    if (d > 1.5) {
        return base;
    }
    float mask = smoothstep(1.5, -1.5, d);
    if (mask <= 0.0) {
        return base;
    }

    // 13-tap gaussian-ish blur of the backdrop behind the glass.
    float r = max(blurRadius, 0.0);
    float2 dx = float2(r, 0.0);
    float2 dy = float2(0.0, r);
    float2 hd = float2(r * 0.5, 0.0);
    float2 vd = float2(0.0, r * 0.5);
    float2 dd = float2(r * 0.353553, r * 0.353553);
    float3 acc = content.eval(fragCoord).rgb * 0.180;
    acc += (content.eval(fragCoord + hd).rgb + content.eval(fragCoord - hd).rgb
          + content.eval(fragCoord + vd).rgb + content.eval(fragCoord - vd).rgb) * 0.112;
    acc += (content.eval(fragCoord + dd).rgb + content.eval(fragCoord - dd).rgb
          + content.eval(fragCoord + float2(dd.x, -dd.y)).rgb
          + content.eval(fragCoord + float2(-dd.x, dd.y)).rgb) * 0.068;
    acc += (content.eval(fragCoord + dx).rgb + content.eval(fragCoord - dx).rgb
          + content.eval(fragCoord + dy).rgb + content.eval(fragCoord - dy).rgb) * 0.025;

    // saturate(saturation) then brightness(darken), same matrix as the tool.
    float luma = dot(acc, float3(0.213, 0.715, 0.072));
    float3 color = mix(float3(luma), acc, saturation) * darken;

    float fromTop = clamp((fragCoord.y - rect.y) / max(rect.w - rect.y, 1.0), 0.0, 1.0);
    // Vertical white veil, top -> bottom.
    color = mix(color, float3(1.0), mix(veilTop, veilBot, fromTop));

    // Inner stroke: brighter at the top, fading to 22% at the bottom.
    float inner = max(-d, 0.0);
    float rimMask = 1.0 - smoothstep(0.0, max(rimWidth, 1.0), inner);
    color = mix(color, float3(1.0), rim * mix(1.0, 0.22, fromTop) * rimMask);

    // Top highlight strip: 2.6% of the dock height, like the tool's specular bar.
    float specHeight = max((rect.w - rect.y) * 0.026, 1.0);
    float specMask = clamp(1.0 - (fragCoord.y - rect.y) / specHeight, 0.0, 1.0);
    color = mix(color, float3(1.0), spec * specMask);

    return half4(color * mask + base.rgb * (1.0 - mask), max(mask, base.a));
}
"""

/** 玻璃参数，对齐 mochi-compose 的 `MochiGlass`（Regular 8pt 模糊；fallback 色同源）。 */
object PrismGlassStyle {
    const val blur = 8f
    const val veilTop = 0.035f
    const val veilBot = 0.020f
    const val darken = 0.98f
    const val saturation = 1.24f
    const val rim = 0.18f
    const val spec = 0.30f
    const val shadow = 0.45f

    /** 不支持背景采样的玻璃面（朗读条等）沿用的 mochi fallback 色（无模糊时的玻璃观感）。 */
    fun tintOf(colors: PrismColors): Color = fallbackOf(colors)

    /** mochi 的 fallback：Regular 深色 #E62C2C2E / 浅色 #EBF5F5F7，Thick 再浓一档。 */
    fun fallbackOf(colors: PrismColors, thick: Boolean = false): Color =
        if (colors.dark) {
            Color(if (thick) 0xF02C2C2E else 0xE62C2C2E)
        } else {
            Color(if (thick) 0xF2F5F5F7 else 0xEBF5F5F7)
        }
}

/** True where the refraction shader can run (API 33+). */
val isGlassSupported: Boolean
    get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/**
 * A glass surface without backdrop sampling: tint, a 1 dp rim and a sheen. Use it where
 * the backdrop is not something the host can hand over as a layer (a dialog), or below
 * API 33. It reads as glass over busy content, it just does not blur it.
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
 * The page is drawn into a layer the shader reads, so what sits under the dock blurs,
 * saturates, and gets the Glass Dock tool's default veil/rim/highlight/shadow; the
 * dock's own glyphs and labels are drawn *after* that layer, so they stay crisp. The
 * dock's capsule rect is measured, not guessed.
 *
 * Below API 33 this degrades to a tinted glass dock: the dock is still veiled and
 * rimmed, the page behind it just is not blurred.
 */
@Composable
fun PrismGlassDockHost(
    items: List<PrismDockItem>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    /** 透镜位置（以「第几页」为单位）；用 lambda 传入，把读取分页偏移的重组限制在 Dock 自己。 */
    lensProgress: (() -> Float)? = null,
    /** 手指是否正拖在分页上，透传给 [PrismDock]。 */
    dragging: Boolean = false,
    content: @Composable () -> Unit,
) {
    var layerOrigin by remember { mutableStateOf(Offset.Zero) }
    var layerWidth by remember { mutableFloatStateOf(0f) }
    var dockRect by remember { mutableStateOf<RectF?>(null) }
    val density = LocalDensity.current
    val shader = remember { if (isGlassSupported) RuntimeShader(GLASS_AGSL) else null }

    // 每次 dockRect / 尺寸 / 密度变化时重设 uniform 并新建 effect；只改 uniform
    // 不换 effect 的话 graphicsLayer 不会重新记录绘制。
    val effect = remember(shader, dockRect, layerWidth, density) {
        val s = shader ?: return@remember null
        val rect = dockRect ?: return@remember null
        if (layerWidth <= 0f) return@remember null
        val k = layerWidth / 1280f
        val rimWidthPx = with(density) { 1.5.dp.toPx() }
        s.setFloatUniform("rect", rect.left, rect.top, rect.right, rect.bottom)
        s.setFloatUniform("radius", rect.height() / 2f)
        // 13-tap 核的等效 sigma≈0.37·r，乘 2.8 对齐工具里 1/4 缩放盒式模糊两遍的强度。
        s.setFloatUniform(
            "blurRadius",
            (k * PrismGlassStyle.blur * 2.8f).coerceAtLeast(1f),
        )
        s.setFloatUniform("veilTop", PrismGlassStyle.veilTop)
        s.setFloatUniform("veilBot", PrismGlassStyle.veilBot)
        s.setFloatUniform("darken", PrismGlassStyle.darken)
        s.setFloatUniform("saturation", PrismGlassStyle.saturation)
        s.setFloatUniform("rim", PrismGlassStyle.rim)
        s.setFloatUniform("rimWidth", rimWidthPx)
        s.setFloatUniform("spec", PrismGlassStyle.spec)
        s.setFloatUniform("shadow", PrismGlassStyle.shadow)
        s.setFloatUniform("shadowBlur", (k * 26f).coerceAtLeast(1f))
        RenderEffect.createRuntimeShaderEffect(s, "content")
    }

    val shaderActive = shader != null
    val onDockBounds: ((LayoutCoordinates) -> Unit)? = if (!shaderActive) {
        null
    } else {
        { coords ->
            val root = coords.positionInRoot()
            val left = root.x - layerOrigin.x
            val top = root.y - layerOrigin.y
            val right = left + coords.size.width
            val bottom = top + coords.size.height
            val prev = dockRect
            if (prev == null || prev.left != left || prev.top != top || prev.right != right || prev.bottom != bottom) {
                dockRect = RectF(left, top, right, bottom)
            }
        }
    }

    Box(modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned {
                    layerOrigin = it.positionInRoot()
                    layerWidth = it.size.width.toFloat()
                }
                .graphicsLayer {
                    if (effect != null) {
                        renderEffect = effect.asComposeRenderEffect()
                    }
                },
        ) {
            content()
        }
        GlassDockLayer(
            items = items,
            selected = selected,
            onSelect = onSelect,
            lensProgress = lensProgress,
            dragging = dragging,
            transparent = shaderActive,
            onDockBounds = onDockBounds,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars),
        )
    }
}

/**
 * 单独一层读取分页进度：拖动分页时只重组这一小段 Dock，不带着整个分页树逐帧重组。
 */
@Composable
private fun GlassDockLayer(
    items: List<PrismDockItem>,
    selected: Int,
    onSelect: (Int) -> Unit,
    lensProgress: (() -> Float)?,
    dragging: Boolean,
    transparent: Boolean,
    onDockBounds: ((LayoutCoordinates) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    PrismDock(
        items = items,
        selected = selected,
        onSelect = onSelect,
        glass = true,
        transparent = transparent,
        lensProgress = lensProgress,
        dragging = dragging,
        onDockBounds = onDockBounds,
        modifier = modifier,
    )
}
