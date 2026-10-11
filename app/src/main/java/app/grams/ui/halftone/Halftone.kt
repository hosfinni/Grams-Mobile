package app.grams.ui.halftone

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.grams.ui.theme.Grams
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Halftone rendering. Every effect is one AGSL shader that lays a rotated dot grid over the
 * area and sizes each dot from a tone field sampled at the dot's centre, the way a print screen
 * does. Dots are anti-aliased analytically, so they stay crisp at any density.
 */
private const val GRID = """
    uniform float cell;
    uniform float angle;

    float2 toGrid(float2 p) {
        float s = sin(angle); float c = cos(angle);
        return float2(c * p.x + s * p.y, -s * p.x + c * p.y);
    }
    float2 toScreen(float2 g) {
        float s = sin(angle); float c = cos(angle);
        return float2(c * g.x - s * g.y, s * g.x + c * g.y);
    }
    // Coverage of the dot in this cell for tone v in [0, 1].
    float dotCoverage(float2 g, float2 centreG, float v) {
        if (v <= 0.003) return 0.0;
        float r = sqrt(clamp(v, 0.0, 1.0)) * cell * 0.62;
        float d = length(g - centreG);
        return clamp(r - d + 0.5, 0.0, 1.0);
    }
"""

private const val FIELD_SHADER = """
    uniform half4 ink;
    uniform float mode;      // 0 linear, 1 radial, 2 sphere, 3 orb
    uniform float2 p0;
    uniform float2 p1;
    uniform float radius;
    uniform float3 light;
    uniform float amount;
    uniform float time;
    uniform float polarity;  // 0: ink is light (dark paper), 1: ink is shadow (light paper)
    $GRID

    float tone(float2 c) {
        if (mode < 0.5) {
            float2 d = p1 - p0;
            float t = clamp(dot(c - p0, d) / max(dot(d, d), 1.0), 0.0, 1.0);
            return pow(1.0 - t, 1.6);
        }
        if (mode < 1.5) {
            float r = length(c - p0) / max(radius, 1.0);
            return pow(clamp(1.0 - r, 0.0, 1.0), 1.4);
        }
        float2 q = (c - p0) / max(radius, 1.0);
        float d2 = dot(q, q);
        if (mode < 2.5) {
            if (d2 > 1.0) return 0.0;
            float3 n = float3(q, sqrt(1.0 - d2));
            float shade = clamp(dot(n, normalize(light)), 0.0, 1.0);
            float edge = clamp((1.0 - sqrt(d2)) * 9.0, 0.0, 1.0);
            if (polarity > 0.5) {
                float shadow = pow(1.0 - shade, 1.35);
                float rim = smoothstep(0.9, 1.0, sqrt(d2)) * 0.28;
                return max(0.04 + 0.96 * shadow, rim) * (0.5 + 0.5 * edge);
            }
            return (0.1 + 0.9 * shade) * (0.35 + 0.65 * edge);
        }
        // Orb: a disc that fills from the bottom with a soft, slowly moving surface.
        if (d2 > 1.0) return 0.0;
        float level = 1.0 - 2.0 * amount;
        float wave = 0.045 * sin(q.x * 5.0 + time * 6.2831) + 0.03 * sin(q.x * 9.0 - time * 12.566);
        float fill = smoothstep(level + wave - 0.08, level + wave + 0.08, q.y);
        float3 n = float3(q, sqrt(1.0 - d2));
        float shade = clamp(dot(n, normalize(light)), 0.0, 1.0);
        float rim = smoothstep(0.86, 1.0, sqrt(d2)) * 0.45;
        // A faint ghost of the whole sphere so the empty part still reads as a shape.
        float ghost = 0.05 + 0.06 * (1.0 - shade);
        return max(max(fill * (0.35 + 0.65 * shade), rim), ghost);
    }

    half4 main(float2 p) {
        float2 g = toGrid(p);
        float2 centreG = (floor(g / cell) + 0.5) * cell;
        float v = tone(toScreen(centreG));
        if (mode < 2.5) v *= amount;
        half a = half(dotCoverage(g, centreG, v));
        return half4(ink.rgb * ink.a * a, ink.a * a);
    }
"""

private const val IMAGE_SHADER = """
    uniform shader image;
    uniform half4 ink;
    uniform half4 paper;
    uniform float invert;
    $GRID

    half4 main(float2 p) {
        float2 g = toGrid(p);
        float2 centreG = (floor(g / cell) + 0.5) * cell;
        half4 c = image.eval(toScreen(centreG));
        float lum = float(dot(c.rgb, half3(0.2126, 0.7152, 0.0722)));
        float v = invert > 0.5 ? lum : 1.0 - lum;
        v = clamp((v - 0.04) * 1.12, 0.0, 1.0);
        half a = half(dotCoverage(g, centreG, v));
        return mix(paper, ink, a);
    }
"""

/** Shader factory. If a GPU driver ever rejects the program, halftones are simply skipped. */
internal object HalftoneShaders {
    @Volatile
    var available = true
        private set

    fun field(): RuntimeShader? = create(FIELD_SHADER)

    fun image(): RuntimeShader? = create(IMAGE_SHADER)

    private fun create(source: String): RuntimeShader? = if (!available) {
        null
    } else {
        try {
            RuntimeShader(source)
        } catch (e: Exception) {
            available = false
            null
        }
    }
}

sealed interface HalftoneField {
    /** Tone falls off from [from] (full) to [to] (empty). Points are fractions of the size. */
    data class Linear(val from: Offset, val to: Offset) : HalftoneField

    /** Tone falls off from [center] over [radius] (fraction of the larger side). */
    data class Radial(val center: Offset, val radius: Float) : HalftoneField

    /** A lit sphere centred at [center] with [radius] as a fraction of the smaller side. */
    data class Sphere(val center: Offset = Offset(0.5f, 0.5f), val radius: Float = 0.5f) : HalftoneField
}

/**
 * Paints a halftone dot field behind the content.
 * [amount] scales the tone (0..1) and can be animated cheaply because it is read at draw time.
 */
fun Modifier.halftone(
    ink: Color,
    field: HalftoneField,
    cell: Dp = 7.dp,
    angleDegrees: Float = 45f,
    amount: () -> Float = { 1f },
    light: () -> Offset = { Offset(-0.55f, -0.65f) },
    inkIsShadow: Boolean = true,
): Modifier = drawWithCache {
    val shader = HalftoneShaders.field()
    val brush = shader?.let { ShaderBrush(it) }
    val cellPx = cell.toPx()
    onDrawBehind {
        if (shader == null || brush == null) return@onDrawBehind
        val w = size.width
        val h = size.height
        shader.setFloatUniform("cell", cellPx)
        shader.setFloatUniform("angle", (angleDegrees * PI / 180.0).toFloat())
        shader.setFloatUniform("ink", ink.red, ink.green, ink.blue, ink.alpha)
        shader.setFloatUniform("time", 0f)
        shader.setFloatUniform("polarity", if (inkIsShadow) 1f else 0f)
        shader.setFloatUniform("amount", amount())
        val l = light()
        shader.setFloatUniform("light", l.x, l.y, 0.55f)
        when (field) {
            is HalftoneField.Linear -> {
                shader.setFloatUniform("mode", 0f)
                shader.setFloatUniform("p0", field.from.x * w, field.from.y * h)
                shader.setFloatUniform("p1", field.to.x * w, field.to.y * h)
                shader.setFloatUniform("radius", 1f)
            }
            is HalftoneField.Radial -> {
                shader.setFloatUniform("mode", 1f)
                shader.setFloatUniform("p0", field.center.x * w, field.center.y * h)
                shader.setFloatUniform("p1", 0f, 0f)
                shader.setFloatUniform("radius", field.radius * maxOf(w, h))
            }
            is HalftoneField.Sphere -> {
                shader.setFloatUniform("mode", 2f)
                shader.setFloatUniform("p0", field.center.x * w, field.center.y * h)
                shader.setFloatUniform("p1", 0f, 0f)
                shader.setFloatUniform("radius", field.radius * minOf(w, h))
            }
        }
        drawRect(brush)
    }
}

/** A halftone sphere: the brand mark. Its light slowly orbits while [animated]. */
@Composable
fun HalftoneSphere(
    modifier: Modifier = Modifier,
    ink: Color = Grams.colors.ink,
    cell: Dp = 6.dp,
    animated: Boolean = true,
    inkIsShadow: Boolean = !Grams.colors.isDark,
) {
    if (animated) {
        val transition = rememberInfiniteTransition(label = "sphere")
        val phase by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(14_000, easing = LinearEasing), RepeatMode.Restart),
            label = "light",
        )
        Box(
            modifier.halftone(
                ink = ink,
                field = HalftoneField.Sphere(),
                cell = cell,
                inkIsShadow = inkIsShadow,
                light = {
                    val a = phase * 2 * PI
                    Offset((-0.55 + 0.35 * cos(a)).toFloat(), (-0.6 + 0.25 * sin(a)).toFloat())
                },
            ),
        )
    } else {
        Box(modifier.halftone(ink = ink, field = HalftoneField.Sphere(), cell = cell, inkIsShadow = inkIsShadow))
    }
}

/**
 * Progress as a halftone orb that fills from the bottom; its surface ripples while [moving].
 * [progress] is read at draw time so animating it never recomposes.
 */
@Composable
fun HalftoneOrb(
    progress: () -> Float,
    modifier: Modifier = Modifier,
    ink: Color = Grams.colors.ink,
    cell: Dp = 5.dp,
    moving: Boolean = true,
) {
    if (moving) {
        val transition = rememberInfiniteTransition(label = "orb")
        val time by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(4_000, easing = LinearEasing), RepeatMode.Restart),
            label = "time",
        )
        OrbCanvas(progress, { time }, modifier, ink, cell)
    } else {
        OrbCanvas(progress, { 0.15f }, modifier, ink, cell)
    }
}

@Composable
private fun OrbCanvas(progress: () -> Float, time: () -> Float, modifier: Modifier, ink: Color, cell: Dp) {
    val density = LocalDensity.current
    val cellPx = with(density) { cell.toPx() }
    val shader = remember { HalftoneShaders.field() }
    val brush = remember(shader) { shader?.let { ShaderBrush(it) } }
    Canvas(modifier) {
        if (shader == null || brush == null) return@Canvas
        shader.setFloatUniform("cell", cellPx)
        shader.setFloatUniform("angle", (45.0 * PI / 180.0).toFloat())
        shader.setFloatUniform("ink", ink.red, ink.green, ink.blue, ink.alpha)
        shader.setFloatUniform("mode", 3f)
        shader.setFloatUniform("p0", size.width / 2f, size.height / 2f)
        shader.setFloatUniform("p1", 0f, 0f)
        shader.setFloatUniform("radius", minOf(size.width, size.height) / 2f)
        shader.setFloatUniform("light", -0.5f, -0.6f, 0.6f)
        shader.setFloatUniform("polarity", 1f)
        shader.setFloatUniform("amount", progress().coerceIn(0f, 1f))
        shader.setFloatUniform("time", time())
        drawRect(brush)
    }
}

/**
 * Re-renders whatever is drawn inside as a halftone print. Used for cloud previews so a 320 px
 * thumbnail reads as an intentional "proof" instead of a blurry photo.
 */
fun Modifier.halftoneImage(
    enabled: Boolean,
    ink: Color,
    paper: Color,
    cell: Dp = 4.dp,
    invert: Boolean = false,
): Modifier = if (!enabled || !HalftoneShaders.available) this else graphicsLayer {
    val shader = HalftoneShaders.image() ?: return@graphicsLayer
    shader.setFloatUniform("cell", cell.toPx())
    shader.setFloatUniform("angle", (45.0 * PI / 180.0).toFloat())
    shader.setFloatUniform("ink", ink.red, ink.green, ink.blue, ink.alpha)
    shader.setFloatUniform("paper", paper.red, paper.green, paper.blue, paper.alpha)
    shader.setFloatUniform("invert", if (invert) 1f else 0f)
    renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "image").asComposeRenderEffect()
}
