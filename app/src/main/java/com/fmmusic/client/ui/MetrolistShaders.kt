package com.fmmusic.client.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidatePlacement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

private const val DEFAULT_DARK_SCRIM_ALPHA = 128f / 255f
private const val DEFAULT_FLOOR_LUMINANCE = 13f / 255f
private const val CROSSFADE_DURATION_MS = 650

private const val METROLIST_LIQUID_AGSL = """
uniform shader uCurrentArt;
uniform shader uPrevArt;
uniform float2 uResolution;
uniform float2 uCurrentArtSize;
uniform float2 uPrevArtSize;
uniform float uTime;
uniform float uCrossfade;
uniform float uDarkScrim;
uniform float uFloorLum;

float2 rotate2d(float2 p, float angle) {
    float c = cos(angle);
    float s = sin(angle);
    return float2(p.x * c - p.y * s, p.x * s + p.y * c);
}

float2 coverUv(float2 centeredUv, float2 res, float2 artSize) {
    float screenAspect = res.x / max(res.y, 1.0);
    float artAspect = artSize.x / max(artSize.y, 1.0);
    float2 mapped = centeredUv;
    if (screenAspect > artAspect) {
        mapped.y *= artAspect / screenAspect;
    } else {
        mapped.x *= screenAspect / artAspect;
    }
    return mapped + 0.5;
}

float3 sampleCurrentLayer(
    float2 artSize,
    float2 centeredUv,
    float2 res,
    float angle,
    float2 drift,
    float layerScale,
    float blurPx
) {
    float2 scaled = rotate2d((centeredUv + drift) / layerScale, angle);
    float2 baseCoord = coverUv(scaled, res, artSize) * artSize;
    float2 o = float2(blurPx, blurPx * 0.577);
    float3 c0 = float3(uCurrentArt.eval(baseCoord).rgb);
    float3 c1 = float3(uCurrentArt.eval(baseCoord + float2(o.x, o.y)).rgb);
    float3 c2 = float3(uCurrentArt.eval(baseCoord + float2(-o.x, o.y)).rgb);
    float3 c3 = float3(uCurrentArt.eval(baseCoord + float2(o.y, -o.x)).rgb);
    float3 c4 = float3(uCurrentArt.eval(baseCoord + float2(-o.y, -o.x)).rgb);
    return c0 * 0.28 + (c1 + c2 + c3 + c4) * 0.18;
}

float3 samplePrevLayer(
    float2 artSize,
    float2 centeredUv,
    float2 res,
    float angle,
    float2 drift,
    float layerScale,
    float blurPx
) {
    float2 scaled = rotate2d((centeredUv + drift) / layerScale, angle);
    float2 baseCoord = coverUv(scaled, res, artSize) * artSize;
    float2 o = float2(blurPx, blurPx * 0.577);
    float3 c0 = float3(uPrevArt.eval(baseCoord).rgb);
    float3 c1 = float3(uPrevArt.eval(baseCoord + float2(o.x, o.y)).rgb);
    float3 c2 = float3(uPrevArt.eval(baseCoord + float2(-o.x, o.y)).rgb);
    float3 c3 = float3(uPrevArt.eval(baseCoord + float2(o.y, -o.x)).rgb);
    float3 c4 = float3(uPrevArt.eval(baseCoord + float2(-o.y, -o.x)).rgb);
    return c0 * 0.28 + (c1 + c2 + c3 + c4) * 0.18;
}

float3 renderCurrentStack(float2 artSize, float2 uv, float2 res, float t) {
    float2 centered = uv - 0.5;
    float blurBase = min(artSize.x, artSize.y) * 0.085;

    // 3 counter-rotating, overlapping artwork layers scaled at 1.3x.
    float2 drift0 = float2(sin(t * 0.31) * 0.075, cos(t * 0.23) * 0.075);
    float2 drift1 = float2(cos(t * 0.27) * 0.115 - 0.11, sin(t * 0.19) * 0.095 - 0.08);
    float2 drift2 = float2(sin(t * 0.17) * 0.105 + 0.11, -cos(t * 0.29) * 0.105 + 0.09);

    float3 layer0 = sampleCurrentLayer(artSize, centered, res, t * 0.14, drift0, 1.30, blurBase);
    float3 layer1 = sampleCurrentLayer(artSize, centered, res, -t * 0.19 + 2.0944, drift1, 1.30, blurBase * 1.15);
    float3 layer2 = sampleCurrentLayer(artSize, centered, res, t * 0.11 + 4.1888, drift2, 1.30, blurBase * 1.05);

    float w0 = 0.42 + 0.08 * sin(t * 0.29);
    float w1 = 0.34 + 0.08 * cos(t * 0.23 + 1.4);
    float w2 = 0.32 + 0.08 * sin(t * 0.21 + 2.8);
    float wSum = w0 + w1 + w2;
    return (layer0 * w0 + layer1 * w1 + layer2 * w2) / max(wSum, 0.001);
}

float3 renderPrevStack(float2 artSize, float2 uv, float2 res, float t) {
    float2 centered = uv - 0.5;
    float blurBase = min(artSize.x, artSize.y) * 0.085;

    // 3 counter-rotating, overlapping artwork layers scaled at 1.3x.
    float2 drift0 = float2(sin(t * 0.31) * 0.075, cos(t * 0.23) * 0.075);
    float2 drift1 = float2(cos(t * 0.27) * 0.115 - 0.11, sin(t * 0.19) * 0.095 - 0.08);
    float2 drift2 = float2(sin(t * 0.17) * 0.105 + 0.11, -cos(t * 0.29) * 0.105 + 0.09);

    float3 layer0 = samplePrevLayer(artSize, centered, res, t * 0.14, drift0, 1.30, blurBase);
    float3 layer1 = samplePrevLayer(artSize, centered, res, -t * 0.19 + 2.0944, drift1, 1.30, blurBase * 1.15);
    float3 layer2 = samplePrevLayer(artSize, centered, res, t * 0.11 + 4.1888, drift2, 1.30, blurBase * 1.05);

    float w0 = 0.42 + 0.08 * sin(t * 0.29);
    float w1 = 0.34 + 0.08 * cos(t * 0.23 + 1.4);
    float w2 = 0.32 + 0.08 * sin(t * 0.21 + 2.8);
    float wSum = w0 + w1 + w2;
    return (layer0 * w0 + layer1 * w1 + layer2 * w2) / max(wSum, 0.001);
}

half4 main(float2 fragCoord) {
    float2 res = max(uResolution, float2(1.0));
    float2 uv = fragCoord / res;
    float fade = clamp(uCrossfade, 0.0, 1.0);

    float3 currColor = renderCurrentStack(max(uCurrentArtSize, float2(1.0)), uv, res, uTime);
    float3 color = currColor;
    if (fade < 0.999) {
        float3 prevColor = renderPrevStack(max(uPrevArtSize, float2(1.0)), uv, res, uTime);
        color = mix(prevColor, currColor, fade);
    }

    // Gentle saturation lift so album colors stay rich beneath the dark scrim.
    float luma = dot(color, float3(0.2126, 0.7152, 0.0722));
    color = clamp(mix(float3(luma), color, 1.18), 0.0, 1.0);

    // Apply dark scrim dim (128/255 default) and lifted OLED floor (13/255 default).
    color *= (1.0 - clamp(uDarkScrim, 0.0, 0.95));
    float floorVal = clamp(uFloorLum, 0.0, 0.25);
    color = float3(floorVal) + color * (1.0 - floorVal);

    return half4(half3(clamp(color, 0.0, 1.0)), half(1.0));
}
"""

private const val ARTWORK_MIRROR_BLEED_AGSL = """
uniform shader uArt;
uniform float2 uResolution;
uniform float2 uArtSize;
uniform float uSeam;
uniform float3 uFallbackColor;

float2 coverBandCoord(float2 uvBand, float2 bandSize, float2 artSize) {
    float bandAspect = bandSize.x / max(bandSize.y, 1.0);
    float artAspect = artSize.x / max(artSize.y, 1.0);
    float2 centered = uvBand - 0.5;
    if (bandAspect > artAspect) {
        centered.y *= artAspect / bandAspect;
    } else {
        centered.x *= bandAspect / artAspect;
    }
    return (centered + 0.5) * artSize;
}

float3 sampleVogel12(float2 centerCoord, float2 artSize, float spread) {
    float3 acc = float3(0.0);
    acc += float3(uArt.eval(clamp(centerCoord + float2( 0.2041,  0.0000) * spread, float2(0.0), artSize)).rgb);
    acc += float3(uArt.eval(clamp(centerCoord + float2(-0.2607,  0.2388) * spread, float2(0.0), artSize)).rgb);
    acc += float3(uArt.eval(clamp(centerCoord + float2( 0.0399, -0.4547) * spread, float2(0.0), artSize)).rgb);
    acc += float3(uArt.eval(clamp(centerCoord + float2( 0.3286,  0.4286) * spread, float2(0.0), artSize)).rgb);
    acc += float3(uArt.eval(clamp(centerCoord + float2(-0.6030, -0.1067) * spread, float2(0.0), artSize)).rgb);
    acc += float3(uArt.eval(clamp(centerCoord + float2( 0.5712, -0.3634) * spread, float2(0.0), artSize)).rgb);
    acc += float3(uArt.eval(clamp(centerCoord + float2(-0.1911,  0.7107) * spread, float2(0.0), artSize)).rgb);
    acc += float3(uArt.eval(clamp(centerCoord + float2(-0.3644, -0.7016) * spread, float2(0.0), artSize)).rgb);
    acc += float3(uArt.eval(clamp(centerCoord + float2( 0.7906,  0.2887) * spread, float2(0.0), artSize)).rgb);
    acc += float3(uArt.eval(clamp(centerCoord + float2(-0.8224,  0.3395) * spread, float2(0.0), artSize)).rgb);
    acc += float3(uArt.eval(clamp(centerCoord + float2( 0.3965, -0.8472) * spread, float2(0.0), artSize)).rgb);
    acc += float3(uArt.eval(clamp(centerCoord + float2( 0.2930,  0.9341) * spread, float2(0.0), artSize)).rgb);
    return acc / 12.0;
}

half4 main(float2 fragCoord) {
    float2 res = max(uResolution, float2(1.0));
    float2 artSize = max(uArtSize, float2(1.0));
    float2 uv = fragCoord / res;
    float seam = clamp(uSeam, 0.1, 0.95);
    float2 bandSize = float2(res.x, res.y * seam);

    if (uv.y <= seam) {
        float2 uvBand = float2(uv.x, uv.y / max(seam, 0.001));
        float2 coord = coverBandCoord(uvBand, bandSize, artSize);
        float3 artColor = float3(uArt.eval(coord).rgb);
        // Subtle softening in the last 1.5% above the seam.
        float seamBlend = smoothstep(seam - 0.015, seam, uv.y);
        float3 softened = mix(artColor, uFallbackColor, seamBlend * 0.08);
        return half4(half3(clamp(softened, 0.0, 1.0)), half(1.0));
    }

    // Mirror below seamFraction at 0.4x recession speed with linearly expanding 12-tap Vogel disk blur.
    float dy = uv.y - seam;
    float distNorm = clamp(dy / max(1.0 - seam, 0.001), 0.0, 1.0);
    float mirrorV = clamp(1.0 - (dy * 0.4) / max(seam, 0.001), 0.0, 1.0);
    float2 mirrorCoord = coverBandCoord(float2(uv.x, mirrorV), bandSize, artSize);
    float maxSpread = min(artSize.x, artSize.y) * 0.11;
    float spread = distNorm * maxSpread;

    float3 reflected = sampleVogel12(mirrorCoord, artSize, spread);
    // Dim gently as the reflection recedes and melt into fallbackColor.
    reflected *= (0.94 - 0.22 * distNorm);
    float fade = smoothstep(0.0, 0.94, distNorm) * 0.92;
    float3 finalColor = mix(reflected, uFallbackColor, fade);
    return half4(half3(clamp(finalColor, 0.0, 1.0)), half(1.0));
}
"""

private const val VARIABLE_EDGE_BLUR_AGSL = """
uniform shader content;
uniform float2 uResolution;
uniform float uTopFadePx;
uniform float uBottomFadePx;
uniform float uBlurRadiusPx;

half4 main(float2 fragCoord) {
    float topWeight = 0.0;
    if (uTopFadePx > 0.0 && fragCoord.y < uTopFadePx) {
        topWeight = 1.0 - clamp(fragCoord.y / uTopFadePx, 0.0, 1.0);
    }
    float bottomWeight = 0.0;
    float distBottom = uResolution.y - fragCoord.y;
    if (uBottomFadePx > 0.0 && distBottom < uBottomFadePx) {
        bottomWeight = 1.0 - clamp(distBottom / uBottomFadePx, 0.0, 1.0);
    }
    float weight = max(topWeight, bottomWeight);
    if (weight <= 0.001 || uBlurRadiusPx <= 0.001) {
        return content.eval(fragCoord);
    }
    float r = weight * weight * uBlurRadiusPx;
    float2 maxCoord = max(uResolution - float2(1.0), float2(0.0));
    half4 acc = half4(0.0);
    acc += content.eval(clamp(fragCoord + float2( 0.2041,  0.0000) * r, float2(0.0), maxCoord));
    acc += content.eval(clamp(fragCoord + float2(-0.2607,  0.2388) * r, float2(0.0), maxCoord));
    acc += content.eval(clamp(fragCoord + float2( 0.0399, -0.4547) * r, float2(0.0), maxCoord));
    acc += content.eval(clamp(fragCoord + float2( 0.3286,  0.4286) * r, float2(0.0), maxCoord));
    acc += content.eval(clamp(fragCoord + float2(-0.6030, -0.1067) * r, float2(0.0), maxCoord));
    acc += content.eval(clamp(fragCoord + float2( 0.5712, -0.3634) * r, float2(0.0), maxCoord));
    acc += content.eval(clamp(fragCoord + float2(-0.1911,  0.7107) * r, float2(0.0), maxCoord));
    acc += content.eval(clamp(fragCoord + float2(-0.3644, -0.7016) * r, float2(0.0), maxCoord));
    acc += content.eval(clamp(fragCoord + float2( 0.7906,  0.2887) * r, float2(0.0), maxCoord));
    acc += content.eval(clamp(fragCoord + float2(-0.8224,  0.3395) * r, float2(0.0), maxCoord));
    acc += content.eval(clamp(fragCoord + float2( 0.3965, -0.8472) * r, float2(0.0), maxCoord));
    acc += content.eval(clamp(fragCoord + float2( 0.2930,  0.9341) * r, float2(0.0), maxCoord));
    return acc / half(12.0);
}
"""

private const val SUBTLE_FILM_GRAIN_AGSL = """
uniform float uAlpha;

float hash12(float2 p) {
    return fract(sin(dot(p, float2(12.9898, 78.233))) * 43758.5453123);
}

half4 main(float2 fragCoord) {
    float n = hash12(fragCoord) * 2.0 - 1.0;
    float a = abs(n) * clamp(uAlpha, 0.0, 0.25);
    float c = n > 0.0 ? 1.0 : 0.0;
    // Premultiplied alpha bipolar dither prevents banding without lifting black levels.
    return half4(half(c * a), half(c * a), half(c * a), half(a));
}
"""

private fun Bitmap?.isUsable(): Boolean =
    this != null && !isRecycled && width > 0 && height > 0

private fun resolveThreeFallbackColors(fallbackColors: List<Color>): Triple<Color, Color, Color> {
    if (fallbackColors.isEmpty()) {
        return Triple(Color(0xFF1F2A44), Color(0xFF2D1E3E), Color(0xFF162A2D))
    }
    val c0 = fallbackColors[0]
    val c1 = fallbackColors.getOrElse(1) { c0.copy(red = (c0.red * 0.85f).coerceIn(0f, 1f), blue = (c0.blue * 1.15f).coerceIn(0f, 1f)) }
    val c2 = fallbackColors.getOrElse(2) { c0.copy(green = (c0.green * 0.8f).coerceIn(0f, 1f), red = (c0.red * 1.12f).coerceIn(0f, 1f)) }
    return Triple(c0, c1, c2)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun createLinearBitmapShader(bitmap: Bitmap, tileMode: Shader.TileMode): BitmapShader {
    return BitmapShader(bitmap, tileMode, tileMode).apply {
        filterMode = BitmapShader.FILTER_MODE_LINEAR
    }
}

/**
 * Metrolist-inspired animated liquid album-art background.
 *
 * On Android 13+ (API 33) with a valid [currentBitmap], renders 3 counter-rotating,
 * overlapping 1.3x-scaled artwork layers via AGSL [RuntimeShader], with a smooth 650ms
 * crossfade on track transitions, configurable dark scrim dimming (128/255 default),
 * and a lifted OLED luminance floor (13/255 default).
 *
 * On API 24–32 or when [currentBitmap] is null/unavailable, renders a smooth animated
 * 3-orb rotating radial-gradient Canvas using [fallbackColors].
 */
@Composable
fun MetrolistLiquidBackground(
    currentBitmap: Bitmap?,
    previousBitmap: Bitmap?,
    fallbackColors: List<Color>,
    modifier: Modifier = Modifier,
    isPlaying: Boolean = true,
    darkScrimAlpha: Float = DEFAULT_DARK_SCRIM_ALPHA,
    floorLuminance: Float = DEFAULT_FLOOR_LUMINANCE
) {
    val safeCurrent = currentBitmap?.takeIf { it.isUsable() }
    val safePrevious = previousBitmap?.takeIf { it.isUsable() }

    var activeCurrent by remember { mutableStateOf(safeCurrent) }
    var activePrevious by remember { mutableStateOf(safePrevious) }
    val crossfade = remember { Animatable(1f) }
    var elapsedSeconds by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(safeCurrent) {
        if (safeCurrent !== activeCurrent) {
            activePrevious = safePrevious ?: activeCurrent?.takeIf { it.isUsable() }
            activeCurrent = safeCurrent
            if (activePrevious != null && safeCurrent != null) {
                crossfade.snapTo(0f)
                crossfade.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = CROSSFADE_DURATION_MS,
                        easing = FastOutSlowInEasing
                    )
                )
            } else {
                crossfade.snapTo(1f)
            }
        }
    }

    LaunchedEffect(isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        var lastFrameNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastFrameNanos != 0L) {
                    val deltaSec = ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    elapsedSeconds += deltaSec
                }
                lastFrameNanos = frameNanos
            }
        }
    }

    val clampedScrim = darkScrimAlpha.coerceIn(0f, 0.95f)
    val clampedFloor = floorLuminance.coerceIn(0f, 0.25f)

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && activeCurrent.isUsable()) {
        MetrolistLiquidAgslCanvas(
            currentBitmap = activeCurrent!!,
            previousBitmap = activePrevious?.takeIf { it.isUsable() },
            elapsedSeconds = elapsedSeconds,
            crossfadeProgress = crossfade.value,
            darkScrimAlpha = clampedScrim,
            floorLuminance = clampedFloor,
            fallbackColors = fallbackColors,
            modifier = modifier
        )
    } else {
        MetrolistLiquidFallbackCanvas(
            fallbackColors = fallbackColors,
            elapsedSeconds = elapsedSeconds,
            darkScrimAlpha = clampedScrim,
            floorLuminance = clampedFloor,
            modifier = modifier
        )
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun MetrolistLiquidAgslCanvas(
    currentBitmap: Bitmap,
    previousBitmap: Bitmap?,
    elapsedSeconds: Float,
    crossfadeProgress: Float,
    darkScrimAlpha: Float,
    floorLuminance: Float,
    fallbackColors: List<Color>,
    modifier: Modifier = Modifier
) {
    val runtimeShader = remember {
        runCatching { RuntimeShader(METROLIST_LIQUID_AGSL) }.getOrNull()
    }
    if (runtimeShader == null) {
        MetrolistLiquidFallbackCanvas(
            fallbackColors = fallbackColors,
            elapsedSeconds = elapsedSeconds,
            darkScrimAlpha = darkScrimAlpha,
            floorLuminance = floorLuminance,
            modifier = modifier
        )
        return
    }

    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val currentShader = remember(currentBitmap) {
        if (currentBitmap.isUsable()) {
            createLinearBitmapShader(currentBitmap, Shader.TileMode.MIRROR)
        } else {
            null
        }
    }
    val previousShader = remember(previousBitmap) {
        if (previousBitmap.isUsable()) {
            createLinearBitmapShader(previousBitmap!!, Shader.TileMode.MIRROR)
        } else {
            null
        }
    }

    if (currentShader == null) {
        MetrolistLiquidFallbackCanvas(
            fallbackColors = fallbackColors,
            elapsedSeconds = elapsedSeconds,
            darkScrimAlpha = darkScrimAlpha,
            floorLuminance = floorLuminance,
            modifier = modifier
        )
        return
    }

    val fallbackBg = remember(floorLuminance) {
        Color(floorLuminance, floorLuminance, floorLuminance, 1f)
    }

    Canvas(modifier = modifier) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        if (!currentBitmap.isUsable()) {
            drawRect(color = fallbackBg)
            return@Canvas
        }

        val effectivePrevShader = if (previousBitmap.isUsable() && previousShader != null) {
            previousShader
        } else {
            currentShader
        }
        val prevW = if (previousBitmap.isUsable()) previousBitmap!!.width.toFloat() else currentBitmap.width.toFloat()
        val prevH = if (previousBitmap.isUsable()) previousBitmap!!.height.toFloat() else currentBitmap.height.toFloat()

        runtimeShader.setInputShader("uCurrentArt", currentShader)
        runtimeShader.setInputShader("uPrevArt", effectivePrevShader)
        runtimeShader.setFloatUniform("uResolution", size.width, size.height)
        runtimeShader.setFloatUniform("uCurrentArtSize", currentBitmap.width.toFloat(), currentBitmap.height.toFloat())
        runtimeShader.setFloatUniform("uPrevArtSize", prevW, prevH)
        runtimeShader.setFloatUniform("uTime", elapsedSeconds)
        runtimeShader.setFloatUniform("uCrossfade", crossfadeProgress.coerceIn(0f, 1f))
        runtimeShader.setFloatUniform("uDarkScrim", darkScrimAlpha)
        runtimeShader.setFloatUniform("uFloorLum", floorLuminance)

        paint.shader = runtimeShader
        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
        }
    }
}

@Composable
private fun MetrolistLiquidFallbackCanvas(
    fallbackColors: List<Color>,
    elapsedSeconds: Float,
    darkScrimAlpha: Float,
    floorLuminance: Float,
    modifier: Modifier = Modifier
) {
    val (c0, c1, c2) = remember(fallbackColors) { resolveThreeFallbackColors(fallbackColors) }
    val baseColor = remember(floorLuminance) {
        Color(floorLuminance, floorLuminance, floorLuminance, 1f)
    }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        drawRect(color = baseColor)

        val maxDim = max(w, h)
        val t = elapsedSeconds
        val twoPi = (PI * 2.0).toFloat()

        val a0 = t * 0.16f
        val a1 = -t * 0.21f + twoPi / 3f
        val a2 = t * 0.13f + (twoPi * 2f) / 3f

        val orb0Center = Offset(
            x = w * (0.5f + 0.28f * cos(a0)),
            y = h * (0.42f + 0.24f * sin(a0))
        )
        val orb1Center = Offset(
            x = w * (0.5f + 0.32f * cos(a1)),
            y = h * (0.52f + 0.28f * sin(a1))
        )
        val orb2Center = Offset(
            x = w * (0.5f + 0.26f * cos(a2)),
            y = h * (0.60f + 0.22f * sin(a2))
        )

        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(c0.copy(alpha = 0.85f), c0.copy(alpha = 0f)),
                center = orb0Center,
                radius = maxDim * 0.82f
            )
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(c1.copy(alpha = 0.78f), c1.copy(alpha = 0f)),
                center = orb1Center,
                radius = maxDim * 0.78f
            )
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(c2.copy(alpha = 0.72f), c2.copy(alpha = 0f)),
                center = orb2Center,
                radius = maxDim * 0.74f
            )
        )

        if (darkScrimAlpha > 0f) {
            drawRect(color = Color.Black.copy(alpha = darkScrimAlpha))
        }
        if (floorLuminance > 0f) {
            drawRect(color = Color.White.copy(alpha = (floorLuminance * 0.6f).coerceIn(0f, 0.2f)))
        }
    }
}

/**
 * Displays album artwork above [seamFraction] and mirrors it below the seam at 0.4x recession
 * speed with a linearly expanding 12-tap Vogel disk blur dissolving into [fallbackColor].
 *
 * Falls back gracefully on API 24–32 or when [bitmap] is null/unavailable by rendering
 * the artwork with a soft vertically mirrored fade gradient into [fallbackColor].
 */
@Composable
fun ArtworkMirrorBleedBackground(
    bitmap: Bitmap?,
    fallbackColor: Color,
    seamFraction: Float = 0.56f,
    modifier: Modifier = Modifier
) {
    val safeBitmap = bitmap?.takeIf { it.isUsable() }
    val clampedSeam = seamFraction.coerceIn(0.15f, 0.90f)

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && safeBitmap != null) {
        ArtworkMirrorBleedAgslCanvas(
            bitmap = safeBitmap,
            fallbackColor = fallbackColor,
            seamFraction = clampedSeam,
            modifier = modifier
        )
    } else {
        ArtworkMirrorBleedFallbackCanvas(
            bitmap = safeBitmap,
            fallbackColor = fallbackColor,
            seamFraction = clampedSeam,
            modifier = modifier
        )
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun ArtworkMirrorBleedAgslCanvas(
    bitmap: Bitmap,
    fallbackColor: Color,
    seamFraction: Float,
    modifier: Modifier = Modifier
) {
    val runtimeShader = remember {
        runCatching { RuntimeShader(ARTWORK_MIRROR_BLEED_AGSL) }.getOrNull()
    }
    if (runtimeShader == null) {
        ArtworkMirrorBleedFallbackCanvas(
            bitmap = bitmap,
            fallbackColor = fallbackColor,
            seamFraction = seamFraction,
            modifier = modifier
        )
        return
    }

    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val artShader = remember(bitmap) {
        if (bitmap.isUsable()) {
            createLinearBitmapShader(bitmap, Shader.TileMode.CLAMP)
        } else {
            null
        }
    }

    if (artShader == null) {
        ArtworkMirrorBleedFallbackCanvas(
            bitmap = null,
            fallbackColor = fallbackColor,
            seamFraction = seamFraction,
            modifier = modifier
        )
        return
    }

    Canvas(modifier = modifier) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        if (!bitmap.isUsable()) {
            drawRect(color = fallbackColor)
            return@Canvas
        }

        runtimeShader.setInputShader("uArt", artShader)
        runtimeShader.setFloatUniform("uResolution", size.width, size.height)
        runtimeShader.setFloatUniform("uArtSize", bitmap.width.toFloat(), bitmap.height.toFloat())
        runtimeShader.setFloatUniform("uSeam", seamFraction)
        runtimeShader.setFloatUniform("uFallbackColor", fallbackColor.red, fallbackColor.green, fallbackColor.blue)

        paint.shader = runtimeShader
        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
        }
    }
}

@Composable
private fun ArtworkMirrorBleedFallbackCanvas(
    bitmap: Bitmap?,
    fallbackColor: Color,
    seamFraction: Float,
    modifier: Modifier = Modifier
) {
    val imageBitmap = remember(bitmap) {
        bitmap?.takeIf { it.isUsable() }?.asImageBitmap()
    }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        drawRect(color = fallbackColor)
        if (imageBitmap == null) {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        fallbackColor.copy(alpha = 0.85f),
                        fallbackColor
                    )
                )
            )
            return@Canvas
        }

        val seamY = (h * seamFraction).coerceIn(1f, h)
        val bandAspect = w / max(seamY, 1f)
        val artW = imageBitmap.width.toFloat()
        val artH = imageBitmap.height.toFloat()
        val artAspect = artW / max(artH, 1f)

        val srcWidth: Int
        val srcHeight: Int
        val srcX: Int
        val srcY: Int
        if (bandAspect > artAspect) {
            srcWidth = imageBitmap.width
            srcHeight = (artW / bandAspect).roundToInt().coerceIn(1, imageBitmap.height)
            srcX = 0
            srcY = ((imageBitmap.height - srcHeight) / 2).coerceAtLeast(0)
        } else {
            srcHeight = imageBitmap.height
            srcWidth = (artH * bandAspect).roundToInt().coerceIn(1, imageBitmap.width)
            srcX = ((imageBitmap.width - srcWidth) / 2).coerceAtLeast(0)
            srcY = 0
        }

        val srcOffset = IntOffset(srcX, srcY)
        val srcSize = IntSize(srcWidth, srcHeight)
        val bandDstSize = IntSize(w.roundToInt().coerceAtLeast(1), seamY.roundToInt().coerceAtLeast(1))

        clipRect(left = 0f, top = 0f, right = w, bottom = seamY) {
            drawImage(
                image = imageBitmap,
                srcOffset = srcOffset,
                srcSize = srcSize,
                dstOffset = IntOffset.Zero,
                dstSize = bandDstSize,
                filterQuality = FilterQuality.Medium
            )
        }

        if (h > seamY) {
            clipRect(left = 0f, top = seamY, right = w, bottom = h) {
                scale(
                    scaleX = 1f,
                    scaleY = -1f,
                    pivot = Offset(w * 0.5f, seamY)
                ) {
                    drawImage(
                        image = imageBitmap,
                        srcOffset = srcOffset,
                        srcSize = srcSize,
                        dstOffset = IntOffset.Zero,
                        dstSize = bandDstSize,
                        alpha = 0.72f,
                        filterQuality = FilterQuality.Low
                    )
                }
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to fallbackColor.copy(alpha = 0.22f),
                        0.45f to fallbackColor.copy(alpha = 0.72f),
                        1f to fallbackColor,
                        startY = seamY,
                        endY = h
                    )
                )
            }
        }
    }
}

/**
 * Applies a variable-strength edge blur along the top ([topFadePx]) and/or bottom
 * ([bottomFadePx]) edges of a composable using an AGSL [AndroidRenderEffect] on Android 13+.
 *
 * Gracefully degrades to a zero-overhead no-op on API 24–32 or when blur radii are non-positive.
 */
fun Modifier.variableEdgeBlur(
    topFadePx: Float = 0f,
    bottomFadePx: Float = 0f,
    blurRadiusPx: Float = 24f
): Modifier {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return this
    if (blurRadiusPx <= 0f || (topFadePx <= 0f && bottomFadePx <= 0f)) return this
    return this.then(
        VariableEdgeBlurElement(
            topFadePx = topFadePx.coerceAtLeast(0f),
            bottomFadePx = bottomFadePx.coerceAtLeast(0f),
            blurRadiusPx = blurRadiusPx.coerceAtLeast(0f)
        )
    )
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private data class VariableEdgeBlurElement(
    val topFadePx: Float,
    val bottomFadePx: Float,
    val blurRadiusPx: Float
) : ModifierNodeElement<VariableEdgeBlurNode>() {

    override fun create(): VariableEdgeBlurNode = VariableEdgeBlurNode(
        topFadePx = topFadePx,
        bottomFadePx = bottomFadePx,
        blurRadiusPx = blurRadiusPx
    )

    override fun update(node: VariableEdgeBlurNode) {
        val changed = node.topFadePx != topFadePx ||
            node.bottomFadePx != bottomFadePx ||
            node.blurRadiusPx != blurRadiusPx
        node.topFadePx = topFadePx
        node.bottomFadePx = bottomFadePx
        node.blurRadiusPx = blurRadiusPx
        if (changed) {
            node.invalidatePlacement()
        }
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "variableEdgeBlur"
        properties["topFadePx"] = topFadePx
        properties["bottomFadePx"] = bottomFadePx
        properties["blurRadiusPx"] = blurRadiusPx
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class VariableEdgeBlurNode(
    var topFadePx: Float,
    var bottomFadePx: Float,
    var blurRadiusPx: Float
) : Modifier.Node(), LayoutModifierNode {

    private var runtimeShader: RuntimeShader? = null
    private var shaderInitFailed: Boolean = false
    private var lastWidth: Float = -1f
    private var lastHeight: Float = -1f
    private var lastTop: Float = -1f
    private var lastBottom: Float = -1f
    private var lastRadius: Float = -1f
    private var cachedEffect: RenderEffect? = null

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                val w = size.width
                val h = size.height
                val effectiveTop = topFadePx.coerceAtLeast(0f)
                val effectiveBottom = bottomFadePx.coerceAtLeast(0f)
                val effectiveRadius = blurRadiusPx.coerceAtLeast(0f)

                if (shaderInitFailed || w <= 0f || h <= 0f || effectiveRadius <= 0f ||
                    (effectiveTop <= 0f && effectiveBottom <= 0f)
                ) {
                    renderEffect = null
                    return@placeWithLayer
                }

                val shader = runtimeShader ?: runCatching {
                    RuntimeShader(VARIABLE_EDGE_BLUR_AGSL)
                }.getOrNull()?.also { runtimeShader = it }

                if (shader == null) {
                    shaderInitFailed = true
                    renderEffect = null
                    return@placeWithLayer
                }

                if (w != lastWidth || h != lastHeight ||
                    effectiveTop != lastTop || effectiveBottom != lastBottom ||
                    effectiveRadius != lastRadius
                ) {
                    shader.setFloatUniform("uResolution", w, h)
                    shader.setFloatUniform("uTopFadePx", effectiveTop)
                    shader.setFloatUniform("uBottomFadePx", effectiveBottom)
                    shader.setFloatUniform("uBlurRadiusPx", effectiveRadius)
                    cachedEffect = runCatching {
                        AndroidRenderEffect.createRuntimeShaderEffect(shader, "content")
                            .asComposeRenderEffect()
                    }.getOrNull()
                    lastWidth = w
                    lastHeight = h
                    lastTop = effectiveTop
                    lastBottom = effectiveBottom
                    lastRadius = effectiveRadius
                }

                renderEffect = cachedEffect
            }
        }
    }
}

/**
 * Light procedural monochrome film-grain overlay to eliminate 8-bit banding on dark gradients.
 *
 * Uses an AGSL bipolar dither shader on Android 13+ (API 33) and a cached repeating 128×128
 * noise tile [BitmapShader] on API 24–32.
 */
@Composable
fun SubtleFilmGrainOverlay(
    modifier: Modifier = Modifier,
    alpha: Float = 0.025f
) {
    val clampedAlpha = alpha.coerceIn(0f, 0.25f)
    if (clampedAlpha <= 0f) return

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        SubtleFilmGrainAgslCanvas(alpha = clampedAlpha, modifier = modifier)
    } else {
        SubtleFilmGrainFallbackCanvas(alpha = clampedAlpha, modifier = modifier)
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun SubtleFilmGrainAgslCanvas(
    alpha: Float,
    modifier: Modifier = Modifier
) {
    val runtimeShader = remember {
        runCatching { RuntimeShader(SUBTLE_FILM_GRAIN_AGSL) }.getOrNull()
    }
    if (runtimeShader == null) {
        SubtleFilmGrainFallbackCanvas(alpha = alpha, modifier = modifier)
        return
    }

    val paint = remember { Paint() }
    Canvas(modifier = modifier) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        runtimeShader.setFloatUniform("uAlpha", alpha)
        paint.shader = runtimeShader
        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
        }
    }
}

@Composable
private fun SubtleFilmGrainFallbackCanvas(
    alpha: Float,
    modifier: Modifier = Modifier
) {
    val tileShader = remember {
        val tileSize = 128
        val pixels = IntArray(tileSize * tileSize)
        val rng = Random(0x5F3759DF)
        for (i in pixels.indices) {
            val luma = rng.nextInt(256)
            val a = ((kotlin.math.abs(luma - 128) * 2).coerceIn(0, 255))
            val c = if (luma >= 128) 255 else 0
            pixels[i] = (a shl 24) or (c shl 16) or (c shl 8) or c
        }
        val tile = Bitmap.createBitmap(tileSize, tileSize, Bitmap.Config.ARGB_8888)
        tile.setPixels(pixels, 0, tileSize, 0, 0, tileSize, tileSize)
        BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }
    val paint = remember(tileShader) {
        Paint().apply {
            shader = tileShader
            isFilterBitmap = false
        }
    }

    Canvas(modifier = modifier) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        paint.alpha = (alpha * 255f).roundToInt().coerceIn(0, 64)
        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
        }
    }
}
