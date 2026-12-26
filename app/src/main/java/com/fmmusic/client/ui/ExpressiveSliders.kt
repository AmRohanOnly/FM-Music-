package com.fmmusic.client.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

enum class ExpressiveSliderStyle(val displayName: String) {
    DEFAULT("Standard"),
    DEFAULT_BUFFERED("Standard with buffer"),
    LINEAR("Linear"),
    LINEAR_WAVY("Linear wavy"),
    METRO("Metro"),
    SLIM("Slim"),
    SQUIGGLY("Squiggly"),
    WAVY("Wavy")
}

fun resolveSliderStyle(id: String): ExpressiveSliderStyle {
    val normalized = id.trim()
    return ExpressiveSliderStyle.entries.firstOrNull {
        it.name.equals(normalized, ignoreCase = true)
    } ?: ExpressiveSliderStyle.SQUIGGLY
}

@Composable
fun ExpressivePlaybackSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onValueChangeFinished: (() -> Unit)? = null,
    bufferedValue: Float = value,
    isPlaying: Boolean = true,
    style: ExpressiveSliderStyle = ExpressiveSliderStyle.SQUIGGLY,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    inactiveColor: Color = activeColor.copy(alpha = 0.24f),
    thumbColor: Color = activeColor,
    trackThicknessDp: Float = 4f,
    enabled: Boolean = true
) {
    val clampedValue = value.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
    val clampedBuffered = bufferedValue.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f

    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnValueChangeFinished by rememberUpdatedState(onValueChangeFinished)

    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(clampedValue) }
    val displayValue = if (isDragging) dragFraction else clampedValue

    val haptics = LocalAppHaptics.current
    val detents = remember(haptics) { SliderDetents(haptics) }
    val wavePath = remember { Path() }

    LaunchedEffect(enabled) {
        if (!enabled && isDragging) {
            isDragging = false
            detents.onEnd()
        }
    }

    val isWavyStyle = style == ExpressiveSliderStyle.SQUIGGLY ||
        style == ExpressiveSliderStyle.WAVY ||
        style == ExpressiveSliderStyle.LINEAR_WAVY

    val waveAmplitudeFactor by animateFloatAsState(
        targetValue = if (isWavyStyle && isPlaying && enabled) 1f else 0f,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "sliderWaveAmplitude"
    )

    val dragProgress by animateFloatAsState(
        targetValue = if (isDragging && enabled) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
        label = "sliderDragProgress"
    )

    val wavePhaseRad = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isWavyStyle, isPlaying, enabled, style) {
        if (!isWavyStyle || !isPlaying || !enabled) return@LaunchedEffect
        val speedRadPerSec = when (style) {
            ExpressiveSliderStyle.SQUIGGLY -> (2.6 * PI).toFloat()
            ExpressiveSliderStyle.LINEAR_WAVY -> (2.1 * PI).toFloat()
            ExpressiveSliderStyle.WAVY -> (1.35 * PI).toFloat()
            else -> 0f
        }
        if (speedRadPerSec <= 0f) return@LaunchedEffect
        val twoPi = (2.0 * PI).toFloat()
        var lastNanos = 0L
        while (true) {
            withFrameNanos { nowNanos ->
                if (lastNanos != 0L) {
                    val dtSec = ((nowNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    val next = wavePhaseRad.floatValue + speedRadPerSec * dtSec
                    wavePhaseRad.floatValue = if (next >= twoPi) next % twoPi else next
                }
                lastNanos = nowNanos
            }
        }
    }

    val thumbInsetDp = when (style) {
        ExpressiveSliderStyle.LINEAR,
        ExpressiveSliderStyle.LINEAR_WAVY -> 2.dp
        ExpressiveSliderStyle.METRO -> 4.dp
        ExpressiveSliderStyle.SLIM -> 6.dp
        ExpressiveSliderStyle.DEFAULT,
        ExpressiveSliderStyle.DEFAULT_BUFFERED,
        ExpressiveSliderStyle.SQUIGGLY,
        ExpressiveSliderStyle.WAVY -> 8.dp
    }

    val semanticsModifier = Modifier.semantics(mergeDescendants = true) {
        progressBarRangeInfo = ProgressBarRangeInfo(
            current = displayValue,
            range = 0f..1f
        )
        if (!enabled) {
            disabled()
        } else {
            setProgress { target ->
                val clamped = target.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
                dragFraction = clamped
                currentOnValueChange(clamped)
                currentOnValueChangeFinished?.invoke()
                true
            }
        }
    }

    val gestureModifier = Modifier
        .pointerInput(enabled, thumbInsetDp) {
            if (!enabled) return@pointerInput
            detectTapGestures { offset ->
                val padPx = thumbInsetDp.toPx()
                val usable = (size.width - padPx * 2f).coerceAtLeast(1f)
                val fraction = ((offset.x - padPx) / usable).coerceIn(0f, 1f)
                dragFraction = fraction
                detents.onTap(fraction)
                currentOnValueChange(fraction)
                currentOnValueChangeFinished?.invoke()
            }
        }
        .pointerInput(enabled, thumbInsetDp) {
            if (!enabled) return@pointerInput
            detectHorizontalDragGestures(
                onDragStart = { offset ->
                    val padPx = thumbInsetDp.toPx()
                    val usable = (size.width - padPx * 2f).coerceAtLeast(1f)
                    val fraction = ((offset.x - padPx) / usable).coerceIn(0f, 1f)
                    isDragging = true
                    dragFraction = fraction
                    detents.onStart(fraction)
                    currentOnValueChange(fraction)
                },
                onDragEnd = {
                    isDragging = false
                    detents.onEnd()
                    currentOnValueChangeFinished?.invoke()
                },
                onDragCancel = {
                    isDragging = false
                    detents.onEnd()
                    currentOnValueChangeFinished?.invoke()
                },
                onHorizontalDrag = { change, _ ->
                    change.consume()
                    val padPx = thumbInsetDp.toPx()
                    val usable = (size.width - padPx * 2f).coerceAtLeast(1f)
                    val fraction = ((change.position.x - padPx) / usable).coerceIn(0f, 1f)
                    dragFraction = fraction
                    detents.onMove(fraction)
                    currentOnValueChange(fraction)
                }
            )
        }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(32.dp)
            .then(semanticsModifier)
            .then(gestureModifier)
    ) {
        val padPx = thumbInsetDp.toPx()
        val startX = padPx
        val endX = (size.width - padPx).coerceAtLeast(startX)
        val trackWidth = (endX - startX).coerceAtLeast(1f)
        val centerY = size.height / 2f
        val thumbX = startX + trackWidth * displayValue
        val bufferedX = (startX + trackWidth * clampedBuffered).coerceIn(thumbX, endX)

        val baseStroke = trackThicknessDp.coerceAtLeast(2f).dp.toPx()
        val alphaScale = if (enabled) 1f else 0.4f
        val activeDraw = activeColor.copy(alpha = activeColor.alpha * alphaScale)
        val inactiveDraw = inactiveColor.copy(alpha = inactiveColor.alpha * alphaScale)
        val thumbDraw = thumbColor.copy(alpha = thumbColor.alpha * alphaScale)
        val bufferDraw = activeDraw.copy(alpha = activeDraw.alpha * 0.38f)

        when (style) {
            ExpressiveSliderStyle.DEFAULT -> {
                drawFlatTrack(startX, thumbX, endX, centerY, baseStroke, activeDraw, inactiveDraw)
                val baseRadius = (baseStroke * 1.55f).coerceAtLeast(6.dp.toPx())
                drawCircle(
                    color = thumbDraw,
                    radius = baseRadius * (1f + 0.22f * dragProgress),
                    center = Offset(thumbX, centerY)
                )
            }

            ExpressiveSliderStyle.DEFAULT_BUFFERED -> {
                if (endX > thumbX + 0.5f) {
                    drawLine(
                        color = inactiveDraw,
                        start = Offset(thumbX, centerY),
                        end = Offset(endX, centerY),
                        strokeWidth = baseStroke,
                        cap = StrokeCap.Round
                    )
                }
                if (bufferedX > thumbX + 0.5f) {
                    drawLine(
                        color = bufferDraw,
                        start = Offset(thumbX, centerY),
                        end = Offset(bufferedX, centerY),
                        strokeWidth = baseStroke,
                        cap = StrokeCap.Round
                    )
                }
                if (thumbX > startX + 0.5f) {
                    drawLine(
                        color = activeDraw,
                        start = Offset(startX, centerY),
                        end = Offset(thumbX, centerY),
                        strokeWidth = baseStroke,
                        cap = StrokeCap.Round
                    )
                }
                val baseRadius = (baseStroke * 1.55f).coerceAtLeast(6.dp.toPx())
                drawCircle(
                    color = thumbDraw,
                    radius = baseRadius * (1f + 0.22f * dragProgress),
                    center = Offset(thumbX, centerY)
                )
            }

            ExpressiveSliderStyle.LINEAR -> {
                val stroke = lerpFloat(baseStroke, baseStroke * 1.9f, dragProgress)
                drawLine(
                    color = inactiveDraw,
                    start = Offset(startX, centerY),
                    end = Offset(endX, centerY),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
                if (displayValue > 0.002f && thumbX > startX + 0.5f) {
                    drawLine(
                        color = activeDraw,
                        start = Offset(startX, centerY),
                        end = Offset(thumbX, centerY),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round
                    )
                }
            }

            ExpressiveSliderStyle.LINEAR_WAVY -> {
                val stroke = (baseStroke * 0.85f).coerceIn(2.5.dp.toPx(), 5.dp.toPx())
                val gapHalf = if (displayValue in 0.01f..0.99f && waveAmplitudeFactor > 0.05f) {
                    stroke * 0.7f
                } else {
                    0f
                }
                val activeEnd = (thumbX - gapHalf).coerceAtLeast(startX)
                val inactiveStart = (thumbX + gapHalf).coerceAtMost(endX)

                if (endX > inactiveStart + 0.5f) {
                    drawLine(
                        color = inactiveDraw,
                        start = Offset(inactiveStart, centerY),
                        end = Offset(endX, centerY),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round
                    )
                }
                if (displayValue > 0.002f && activeEnd > startX + 0.5f) {
                    drawWaveSegment(
                        scope = this,
                        path = wavePath,
                        startX = startX,
                        endX = activeEnd,
                        centerY = centerY,
                        amplitudePx = 3.dp.toPx() * waveAmplitudeFactor,
                        wavelengthPx = 26.dp.toPx(),
                        phaseRad = wavePhaseRad.floatValue,
                        strokeWidthPx = stroke,
                        color = activeDraw,
                        stepPx = 2.dp.toPx()
                    )
                }
            }

            ExpressiveSliderStyle.METRO -> {
                val metroStroke = (baseStroke * 2f).coerceIn(6.dp.toPx(), 12.dp.toPx())
                val gapPx = 5.dp.toPx()
                val activeEnd = (thumbX - gapPx).coerceAtLeast(startX)
                val inactiveStart = (thumbX + gapPx).coerceAtMost(endX)

                if (activeEnd > startX + 0.5f) {
                    drawLine(
                        color = activeDraw,
                        start = Offset(startX, centerY),
                        end = Offset(activeEnd, centerY),
                        strokeWidth = metroStroke,
                        cap = StrokeCap.Round
                    )
                }
                if (inactiveStart < endX - 0.5f) {
                    drawLine(
                        color = inactiveDraw,
                        start = Offset(inactiveStart, centerY),
                        end = Offset(endX, centerY),
                        strokeWidth = metroStroke,
                        cap = StrokeCap.Round
                    )
                }

                val handleWidth = lerpFloat(4.dp.toPx(), 3.dp.toPx(), dragProgress)
                val handleHeight = lerpFloat(
                    metroStroke * 2.15f,
                    metroStroke * 2.55f,
                    dragProgress
                ).coerceIn(18.dp.toPx(), 26.dp.toPx())
                val corner = CornerRadius(handleWidth / 2f, handleWidth / 2f)
                drawRoundRect(
                    color = thumbDraw,
                    topLeft = Offset(thumbX - handleWidth / 2f, centerY - handleHeight / 2f),
                    size = Size(handleWidth, handleHeight),
                    cornerRadius = corner
                )
            }

            ExpressiveSliderStyle.SLIM -> {
                val slimStroke = 2.5.dp.toPx()
                drawFlatTrack(startX, thumbX, endX, centerY, slimStroke, activeDraw, inactiveDraw)
                drawCircle(
                    color = thumbDraw,
                    radius = lerpFloat(4.dp.toPx(), 5.5.dp.toPx(), dragProgress),
                    center = Offset(thumbX, centerY)
                )
            }

            ExpressiveSliderStyle.SQUIGGLY -> {
                if (endX > thumbX + 0.5f) {
                    drawLine(
                        color = inactiveDraw,
                        start = Offset(thumbX, centerY),
                        end = Offset(endX, centerY),
                        strokeWidth = baseStroke,
                        cap = StrokeCap.Round
                    )
                }
                if (thumbX > startX + 0.5f) {
                    val squiggleAmp = (baseStroke * 0.9f).coerceIn(3.dp.toPx(), 5.dp.toPx())
                    drawWaveSegment(
                        scope = this,
                        path = wavePath,
                        startX = startX,
                        endX = thumbX,
                        centerY = centerY,
                        amplitudePx = squiggleAmp * waveAmplitudeFactor,
                        wavelengthPx = 24.dp.toPx(),
                        phaseRad = wavePhaseRad.floatValue,
                        strokeWidthPx = baseStroke,
                        color = activeDraw,
                        stepPx = 2.dp.toPx()
                    )
                }
                val baseRadius = (baseStroke * 1.5f).coerceAtLeast(6.dp.toPx())
                drawCircle(
                    color = thumbDraw,
                    radius = baseRadius * (1f + 0.22f * dragProgress),
                    center = Offset(thumbX, centerY)
                )
            }

            ExpressiveSliderStyle.WAVY -> {
                val stroke = (baseStroke * 0.95f).coerceAtLeast(3.dp.toPx())
                val gapPx = 4.dp.toPx()
                val activeEnd = (thumbX - gapPx).coerceAtLeast(startX)
                val inactiveStart = (thumbX + gapPx).coerceAtMost(endX)

                if (inactiveStart < endX - 0.5f) {
                    drawLine(
                        color = inactiveDraw,
                        start = Offset(inactiveStart, centerY),
                        end = Offset(endX, centerY),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round
                    )
                }
                if (activeEnd > startX + 0.5f) {
                    val gentleAmp = (baseStroke * 0.65f).coerceIn(2.2.dp.toPx(), 4.dp.toPx())
                    drawWaveSegment(
                        scope = this,
                        path = wavePath,
                        startX = startX,
                        endX = activeEnd,
                        centerY = centerY,
                        amplitudePx = gentleAmp * waveAmplitudeFactor,
                        wavelengthPx = 34.dp.toPx(),
                        phaseRad = wavePhaseRad.floatValue,
                        strokeWidthPx = stroke,
                        color = activeDraw,
                        stepPx = 2.dp.toPx()
                    )
                }

                val pillWidth = lerpFloat(5.dp.toPx(), 4.dp.toPx(), dragProgress)
                val pillHeight = lerpFloat(14.dp.toPx(), 18.dp.toPx(), dragProgress)
                drawRoundRect(
                    color = thumbDraw,
                    topLeft = Offset(thumbX - pillWidth / 2f, centerY - pillHeight / 2f),
                    size = Size(pillWidth, pillHeight),
                    cornerRadius = CornerRadius(pillWidth / 2f, pillWidth / 2f)
                )
            }
        }
    }
}

private fun DrawScope.drawFlatTrack(
    startX: Float,
    thumbX: Float,
    endX: Float,
    centerY: Float,
    strokeWidthPx: Float,
    activeColor: Color,
    inactiveColor: Color
) {
    if (endX > thumbX + 0.5f) {
        drawLine(
            color = inactiveColor,
            start = Offset(thumbX, centerY),
            end = Offset(endX, centerY),
            strokeWidth = strokeWidthPx,
            cap = StrokeCap.Round
        )
    }
    if (thumbX > startX + 0.5f) {
        drawLine(
            color = activeColor,
            start = Offset(startX, centerY),
            end = Offset(thumbX, centerY),
            strokeWidth = strokeWidthPx,
            cap = StrokeCap.Round
        )
    }
}

private fun drawWaveSegment(
    scope: DrawScope,
    path: Path,
    startX: Float,
    endX: Float,
    centerY: Float,
    amplitudePx: Float,
    wavelengthPx: Float,
    phaseRad: Float,
    strokeWidthPx: Float,
    color: Color,
    stepPx: Float
) {
    if (endX <= startX) return
    if (amplitudePx < 0.35f) {
        scope.drawLine(
            color = color,
            start = Offset(startX, centerY),
            end = Offset(endX, centerY),
            strokeWidth = strokeWidthPx,
            cap = StrokeCap.Round
        )
        return
    }
    val safeWavelength = wavelengthPx.coerceAtLeast(1f)
    val safeStep = stepPx.coerceAtLeast(1f)
    val length = endX - startX
    val taperPx = (safeWavelength * 0.45f).coerceAtMost(length * 0.5f).coerceAtLeast(1f)
    val twoPiOverLambda = (2.0 * PI / safeWavelength).toFloat()

    path.reset()
    var x = startX
    var first = true
    while (x < endX) {
        val distStart = x - startX
        val distEnd = endX - x
        val edge = (minOf(distStart, distEnd) / taperPx).coerceIn(0f, 1f)
        val y = centerY + sin(x * twoPiOverLambda - phaseRad) * amplitudePx * edge
        if (first) {
            path.moveTo(x, y)
            first = false
        } else {
            path.lineTo(x, y)
        }
        x += safeStep
    }
    if (first) {
        path.moveTo(startX, centerY)
    }
    path.lineTo(endX, centerY)

    scope.drawPath(
        path = path,
        color = color,
        style = Stroke(
            width = strokeWidthPx,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
    )
}

private fun lerpFloat(start: Float, stop: Float, fraction: Float): Float {
    return start + (stop - start) * fraction
}
