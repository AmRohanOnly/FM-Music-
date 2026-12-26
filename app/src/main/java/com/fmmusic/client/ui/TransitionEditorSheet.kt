package com.fmmusic.client.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

private const val MIN_TRANSITION_SEC = 2
private const val MAX_TRANSITION_SEC = 12
private const val SLIDER_INTERVALS = MAX_TRANSITION_SEC - MIN_TRANSITION_SEC
private const val SLIDER_INTERIOR_STEPS = SLIDER_INTERVALS - 1
private const val CURVE_SAMPLE_COUNT = 72
private const val WAVEFORM_BAR_COUNT = 44

/**
 * Curated AutoMix transition curves available in FM Music.
 */
enum class MixTransitionPreset(
    val id: String,
    val label: String,
    val description: String,
    val defaultDurationSec: Int,
    val eqLabel: String,
    val filterLabel: String,
    val fxLabel: String
) {
    NONE(
        id = "NONE",
        label = "None",
        description = "Instant track handoff with gapless continuity",
        defaultDurationSec = 0,
        eqLabel = "Bypassed",
        filterLabel = "None",
        fxLabel = "Direct cut"
    ),
    FADE(
        id = "FADE",
        label = "Fade",
        description = "Clean equal-power fade between outgoing and incoming tracks",
        defaultDurationSec = 6,
        eqLabel = "Flat neutral",
        filterLabel = "Full range",
        fxLabel = "Dry handoff"
    ),
    BLEND(
        id = "BLEND",
        label = "Blend",
        description = "Balanced studio crossfade with a gentle low-end swap",
        defaultDurationSec = 8,
        eqLabel = "Bass swap",
        filterLabel = "Soft low-cut",
        fxLabel = "Warm stereo"
    ),
    DISSOLVE(
        id = "DISSOLVE",
        label = "Dissolve",
        description = "Airy overlapping fade that lets highs shimmer across tracks",
        defaultDurationSec = 10,
        eqLabel = "Air lift",
        filterLabel = "Silky high-pass",
        fxLabel = "Ambient tail"
    ),
    MELT(
        id = "MELT",
        label = "Melt",
        description = "Velvet overlap that softens transients through the midpoint",
        defaultDurationSec = 11,
        eqLabel = "Warm mids",
        filterLabel = "Low-pass melt",
        fxLabel = "Velvet wash"
    ),
    RISE(
        id = "RISE",
        label = "Rise",
        description = "Gradual upward build that releases right onto the next intro",
        defaultDurationSec = 7,
        eqLabel = "Low cut lift",
        filterLabel = "Upward sweep",
        fxLabel = "Tension swell"
    ),
    SLAM(
        id = "SLAM",
        label = "Slam",
        description = "Tight punchy handoff centered cleanly on the energy peak",
        defaultDurationSec = 3,
        eqLabel = "Sub punch",
        filterLabel = "Steep snap",
        fxLabel = "Impact gate"
    ),
    SURGE(
        id = "SURGE",
        label = "Surge",
        description = "Energetic early push with bold midrange momentum",
        defaultDurationSec = 5,
        eqLabel = "Mid drive",
        filterLabel = "Band boost",
        fxLabel = "Energy push"
    ),
    WAVE(
        id = "WAVE",
        label = "Wave",
        description = "Undulating tide-like swell rolling evenly across both decks",
        defaultDurationSec = 9,
        eqLabel = "Wave tilt",
        filterLabel = "Dual sweep",
        fxLabel = "Chorus drift"
    ),
    AFTERGLOW(
        id = "AFTERGLOW",
        label = "Afterglow",
        description = "Lingering atmospheric tail drifting beneath the next track",
        defaultDurationSec = 12,
        eqLabel = "Soft low-shelf",
        filterLabel = "Gentle drift",
        fxLabel = "Hall shimmer"
    )
}

/**
 * Resolves a stored transition identifier to its [MixTransitionPreset], falling back to [MixTransitionPreset.BLEND].
 */
fun resolveMixTransitionPreset(id: String): MixTransitionPreset {
    val normalized = id.trim()
    return MixTransitionPreset.entries.firstOrNull { preset ->
        preset.id.equals(normalized, ignoreCase = true) ||
            preset.name.equals(normalized, ignoreCase = true)
    } ?: MixTransitionPreset.BLEND
}

private data class DeckEnvelopeSample(
    val deckA: Float,
    val deckB: Float,
    val filterSweep: Float
)

private fun smoothStep(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

private fun evaluateTransitionEnvelope(
    preset: MixTransitionPreset,
    rawProgress: Float
): DeckEnvelopeSample {
    val t = rawProgress.coerceIn(0f, 1f)
    val halfPi = (PI / 2.0).toFloat()
    return when (preset) {
        MixTransitionPreset.NONE -> {
            val isBeforeCut = t < 0.5f
            DeckEnvelopeSample(
                deckA = if (isBeforeCut) 1f else 0f,
                deckB = if (isBeforeCut) 0f else 1f,
                filterSweep = 0f
            )
        }
        MixTransitionPreset.FADE -> {
            DeckEnvelopeSample(
                deckA = cos(t * halfPi),
                deckB = sin(t * halfPi),
                filterSweep = 0.08f * sin(t * PI.toFloat())
            )
        }
        MixTransitionPreset.BLEND -> {
            val s = smoothStep(t)
            val sweep = sin(t * PI.toFloat()).coerceAtLeast(0f).pow(1.25f)
            DeckEnvelopeSample(
                deckA = cos(s * halfPi),
                deckB = sin(s * halfPi),
                filterSweep = 0.52f * sweep
            )
        }
        MixTransitionPreset.DISSOLVE -> {
            val a = (1f - smoothStep((t - 0.14f) / 0.86f)).pow(0.72f)
            val b = smoothStep((t / 0.86f).coerceIn(0f, 1f)).pow(0.72f)
            val sweep = 0.25f + 0.65f * sin(t * PI.toFloat())
            DeckEnvelopeSample(
                deckA = a.coerceIn(0f, 1f),
                deckB = b.coerceIn(0f, 1f),
                filterSweep = sweep.coerceIn(0f, 1f)
            )
        }
        MixTransitionPreset.MELT -> {
            val sA = t.pow(1.22f).coerceIn(0f, 1f)
            val sB = t.pow(0.82f).coerceIn(0f, 1f)
            val sweep = (1f - 0.72f * sin(t * PI.toFloat())).coerceIn(0f, 1f)
            DeckEnvelopeSample(
                deckA = cos(sA * halfPi).coerceIn(0f, 1f),
                deckB = sin(sB * halfPi).coerceIn(0f, 1f),
                filterSweep = sweep
            )
        }
        MixTransitionPreset.RISE -> {
            val a = (1f - t.pow(2.5f)).coerceIn(0f, 1f)
            val b = t.pow(1.55f).coerceIn(0f, 1f)
            val sweep = smoothStep(t) * 0.92f
            DeckEnvelopeSample(
                deckA = a,
                deckB = b,
                filterSweep = sweep.coerceIn(0f, 1f)
            )
        }
        MixTransitionPreset.SLAM -> {
            val steep = 1f / (1f + exp(-18f * (t - 0.52f)))
            val spike = exp(-42f * (t - 0.52f) * (t - 0.52f))
            DeckEnvelopeSample(
                deckA = (1f - steep).coerceIn(0f, 1f),
                deckB = steep.coerceIn(0f, 1f),
                filterSweep = spike.coerceIn(0f, 1f)
            )
        }
        MixTransitionPreset.SURGE -> {
            val s = smoothStep(t)
            val a = (1f - s).pow(1.55f).coerceIn(0f, 1f)
            val b = s.pow(0.58f).coerceIn(0f, 1f)
            val sweep = sin((t.pow(0.8f)) * PI.toFloat()).coerceIn(0f, 1f)
            DeckEnvelopeSample(
                deckA = a,
                deckB = b,
                filterSweep = 0.22f + 0.72f * sweep
            )
        }
        MixTransitionPreset.WAVE -> {
            val waveMod = 0.08f * sin(t * (3f * PI.toFloat()))
            val a = (cos(t * halfPi) + waveMod * (1f - t)).coerceIn(0f, 1f)
            val b = (sin(t * halfPi) - waveMod * t).coerceIn(0f, 1f)
            val sweep = (0.5f + 0.38f * sin(t * (2f * PI.toFloat()) - halfPi)).coerceIn(0f, 1f)
            DeckEnvelopeSample(
                deckA = a,
                deckB = b,
                filterSweep = sweep
            )
        }
        MixTransitionPreset.AFTERGLOW -> {
            val a = (1f - t).pow(1.75f).coerceIn(0f, 1f)
            val b = sin((t * 1.32f).coerceIn(0f, 1f) * halfPi).coerceIn(0f, 1f)
            val sweep = (0.78f * (1f - t).pow(0.85f) + 0.14f).coerceIn(0f, 1f)
            DeckEnvelopeSample(
                deckA = a,
                deckB = b,
                filterSweep = sweep
            )
        }
    }
}

private fun volumeCurveLabelFor(preset: MixTransitionPreset): String {
    return when (preset) {
        MixTransitionPreset.NONE -> "Instant step cut"
        MixTransitionPreset.FADE -> "Equal-power fade"
        MixTransitionPreset.BLEND -> "Smooth S-curve"
        MixTransitionPreset.DISSOLVE -> "Airy wide overlap"
        MixTransitionPreset.MELT -> "Velvet cushion"
        MixTransitionPreset.RISE -> "Exponential build"
        MixTransitionPreset.SLAM -> "Sharp peak swap"
        MixTransitionPreset.SURGE -> "Fast push curve"
        MixTransitionPreset.WAVE -> "Rolling sine swell"
        MixTransitionPreset.AFTERGLOW -> "Long fading tail"
    }
}

private fun buildDeterministicWaveform(seedOffset: Float, count: Int): FloatArray {
    return FloatArray(count) { idx ->
        val x = idx.toFloat() / (count - 1).coerceAtLeast(1)
        val primary = abs(sin((x * 11.4f + seedOffset) * PI.toFloat()))
        val secondary = abs(cos((x * 23.1f + seedOffset * 1.7f) * PI.toFloat()))
        val beatPulse = abs(sin((x * 6.0f + seedOffset * 0.4f) * PI.toFloat())).pow(2f)
        (0.24f + 0.44f * primary + 0.20f * secondary + 0.16f * beatPulse).coerceIn(0.18f, 1.0f)
    }
}

/**
 * Interactive FM Music AutoMix transition editor modal bottom sheet.
 *
 * Displays a dual-deck waveform and transition curve visualizer with live animated playhead
 * preview, horizontal preset selector chips, duration slider with tactile detents, and a
 * breakdown of the selected transition's EQ, filter, and effect behavior.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransitionEditorModalSheet(
    currentPresetId: String,
    currentDurationSec: Int,
    accentColor: Color,
    onApply: (presetId: String, durationSec: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalAppPalette.current
    val haptics = LocalAppHaptics.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scrollState = rememberScrollState()
    val presetScrollState = rememberScrollState()
    val sliderDetents = remember(haptics) { SliderDetents(haptics) }

    val initialPreset = remember(currentPresetId) { resolveMixTransitionPreset(currentPresetId) }
    var selectedPreset by remember(currentPresetId) { mutableStateOf(initialPreset) }
    var sliderDurationSec by remember(currentPresetId, currentDurationSec) {
        val fallback = if (initialPreset.defaultDurationSec in MIN_TRANSITION_SEC..MAX_TRANSITION_SEC) {
            initialPreset.defaultDurationSec
        } else {
            MixTransitionPreset.BLEND.defaultDurationSec
        }
        mutableIntStateOf(
            if (currentDurationSec in MIN_TRANSITION_SEC..MAX_TRANSITION_SEC) currentDurationSec else fallback
        )
    }

    var playhead by remember { mutableFloatStateOf(0.5f) }
    var isPreviewing by remember { mutableStateOf(false) }
    var isDraggingSlider by remember { mutableStateOf(false) }

    val onAccentColor = remember(accentColor) {
        if (accentColor.luminance() > 0.46f) Color(0xFF0E1012) else Color.White
    }
    val deckAColor = remember(palette.isLight, accentColor) {
        if (palette.isLight) {
            lerp(Color(0xFF5D6570), accentColor, 0.14f)
        } else {
            lerp(Color(0xFFC8CDD6), accentColor, 0.16f)
        }
    }
    val deckBColor = accentColor
    val filterCurveColor = remember(palette.isLight, accentColor) {
        if (palette.isLight) {
            lerp(Color(0xFF2B6B5F), accentColor, 0.25f)
        } else {
            lerp(Color(0xFF9AD5C5), accentColor, 0.28f)
        }
    }

    val isInstantCut = selectedPreset == MixTransitionPreset.NONE
    val effectiveDurationSec = if (isInstantCut) 0 else sliderDurationSec

    LaunchedEffect(isPreviewing, selectedPreset, sliderDurationSec) {
        if (!isPreviewing) return@LaunchedEffect
        val sweepDurationSec = if (selectedPreset == MixTransitionPreset.NONE) {
            1.6f
        } else {
            (sliderDurationSec * 0.55f).coerceIn(2.2f, 6.2f)
        }
        val sweepDurationNanos = sweepDurationSec * 1_000_000_000f
        if (playhead >= 0.995f) {
            playhead = 0f
        }
        var lastFrameNanos = withFrameNanos { it }
        while (isPreviewing) {
            val nowNanos = withFrameNanos { it }
            val deltaNanos = (nowNanos - lastFrameNanos).coerceIn(0L, 100_000_000L)
            lastFrameNanos = nowNanos
            val next = playhead + (deltaNanos.toFloat() / sweepDurationNanos)
            playhead = if (next >= 1f) next - 1f else next
        }
    }

    val currentSample = evaluateTransitionEnvelope(selectedPreset, playhead)
    val deckAPct = (currentSample.deckA * 100f).roundToInt().coerceIn(0, 100)
    val deckBPct = (currentSample.deckB * 100f).roundToInt().coerceIn(0, 100)
    val cursorTimeLabel = if (isInstantCut) {
        if (playhead < 0.5f) "Deck A" else "Deck B"
    } else {
        String.format(Locale.US, "%.1fs / %ds", playhead * sliderDurationSec, sliderDurationSec)
    }

    val headerBadgeText = if (isInstantCut) {
        "${selectedPreset.label} · Cut"
    } else {
        "${selectedPreset.label} · ${sliderDurationSec} s"
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.surfaceLow,
        contentColor = palette.textPrimary,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = {
            BottomSheetDefaults.DragHandle(color = palette.textMuted.copy(alpha = 0.42f))
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = "AutoMix transition",
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.3).sp
                        ),
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "FM Music dual-deck curve & timing",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = if (palette.isLight) 0.16f else 0.18f))
                        .border(
                            width = 1.dp,
                            color = accentColor.copy(alpha = 0.34f),
                            shape = CircleShape
                        )
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = headerBadgeText,
                        style = MaterialTheme.typography.labelMedium.merge(FmTabularNumberStyle).copy(
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = if (palette.isLight) lerp(accentColor, Color.Black, 0.32f) else accentColor,
                        maxLines = 1
                    )
                }
            }

            // Interactive Dual-Deck Visualizer
            DualDeckTransitionVisualizerCard(
                preset = selectedPreset,
                durationSec = sliderDurationSec,
                playhead = playhead,
                isPreviewing = isPreviewing,
                deckAColor = deckAColor,
                deckBColor = deckBColor,
                filterCurveColor = filterCurveColor,
                onAccentColor = onAccentColor,
                deckAPct = deckAPct,
                deckBPct = deckBPct,
                cursorTimeLabel = cursorTimeLabel,
                onTogglePreview = {
                    haptics.perform(if (isPreviewing) HapticEvent.TOGGLE_OFF else HapticEvent.TOGGLE_ON)
                    isPreviewing = !isPreviewing
                },
                onScrubStart = { fraction ->
                    isPreviewing = false
                    playhead = fraction.coerceIn(0f, 1f)
                    haptics.perform(HapticEvent.DRAG_START)
                },
                onScrubMove = { fraction ->
                    playhead = fraction.coerceIn(0f, 1f)
                },
                onScrubEnd = {
                    haptics.perform(HapticEvent.DRAG_SNAP)
                }
            )

            // Preset chips
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Transition style",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = palette.textPrimary
                    )
                    Text(
                        text = "${MixTransitionPreset.entries.size} presets",
                        style = MaterialTheme.typography.labelSmall.merge(FmTabularNumberStyle),
                        color = palette.textMuted
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(presetScrollState),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MixTransitionPreset.entries.forEach { preset ->
                        val isSelected = preset == selectedPreset
                        PresetChip(
                            label = preset.label,
                            selected = isSelected,
                            accentColor = accentColor,
                            onAccentColor = onAccentColor,
                            onClick = {
                                haptics.perform(HapticEvent.SEGMENT_TICK)
                                val changed = selectedPreset != preset
                                selectedPreset = preset
                                if (changed && preset.defaultDurationSec in MIN_TRANSITION_SEC..MAX_TRANSITION_SEC) {
                                    sliderDurationSec = preset.defaultDurationSec
                                }
                                if (!isPreviewing) {
                                    playhead = 0.5f
                                }
                            }
                        )
                    }
                }

                Text(
                    text = selectedPreset.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Duration slider
            val sliderSectionAlpha by animateFloatAsState(
                targetValue = if (isInstantCut) 0.48f else 1f,
                animationSpec = tween(durationMillis = 180),
                label = "durationAlpha"
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(sliderSectionAlpha),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Transition duration",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = palette.textPrimary
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = palette.surfaceCard
                    ) {
                        Text(
                            text = if (isInstantCut) "Instant" else "$sliderDurationSec s",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelLarge.merge(FmTabularNumberStyle).copy(
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = if (isInstantCut) palette.textMuted else palette.textPrimary
                        )
                    }
                }

                Slider(
                    value = sliderDurationSec.toFloat(),
                    onValueChange = { rawValue ->
                        val clamped = rawValue.roundToInt().coerceIn(MIN_TRANSITION_SEC, MAX_TRANSITION_SEC)
                        val normalized = (clamped - MIN_TRANSITION_SEC).toFloat() / SLIDER_INTERVALS.toFloat()
                        if (!isDraggingSlider) {
                            isDraggingSlider = true
                            sliderDetents.onStart(normalized, steps = SLIDER_INTERVALS)
                        } else {
                            sliderDetents.onMove(normalized, steps = SLIDER_INTERVALS)
                        }
                        sliderDurationSec = clamped
                    },
                    onValueChangeFinished = {
                        isDraggingSlider = false
                        sliderDetents.onEnd()
                    },
                    valueRange = MIN_TRANSITION_SEC.toFloat()..MAX_TRANSITION_SEC.toFloat(),
                    steps = SLIDER_INTERIOR_STEPS,
                    enabled = !isInstantCut,
                    colors = SliderDefaults.colors(
                        thumbColor = accentColor,
                        activeTrackColor = accentColor,
                        inactiveTrackColor = palette.surfaceElevated,
                        activeTickColor = onAccentColor.copy(alpha = 0.45f),
                        inactiveTickColor = palette.textMuted.copy(alpha = 0.45f),
                        disabledThumbColor = palette.textMuted,
                        disabledActiveTrackColor = palette.textMuted.copy(alpha = 0.45f),
                        disabledInactiveTrackColor = palette.surfaceElevated
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics {
                            contentDescription = "Transition duration in seconds"
                            stateDescription = if (isInstantCut) "Instant cut" else "$sliderDurationSec seconds"
                        }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${MIN_TRANSITION_SEC} s · Tight",
                        style = MaterialTheme.typography.labelSmall.merge(FmTabularNumberStyle),
                        color = palette.textMuted
                    )
                    Text(
                        text = "7 s",
                        style = MaterialTheme.typography.labelSmall.merge(FmTabularNumberStyle),
                        color = palette.textMuted
                    )
                    Text(
                        text = "Extended · ${MAX_TRANSITION_SEC} s",
                        style = MaterialTheme.typography.labelSmall.merge(FmTabularNumberStyle),
                        color = palette.textMuted
                    )
                }
            }

            // Transition Ingredient Breakdown Card
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Transition breakdown",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = palette.textPrimary
                )

                GroupedSectionCard(
                    containerColor = palette.surfaceCard,
                    outerRadius = 20.dp
                ) {
                    IngredientRow(
                        label = "Volume",
                        value = volumeCurveLabelFor(selectedPreset),
                        accentColor = accentColor,
                        icon = { tint -> MiniVolumeCurveIcon(tint = tint) }
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = palette.borderSubtle
                    )
                    IngredientRow(
                        label = "3-band EQ",
                        value = selectedPreset.eqLabel,
                        accentColor = accentColor,
                        icon = { tint -> MiniEqBarsIcon(tint = tint) }
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = palette.borderSubtle
                    )
                    IngredientRow(
                        label = "Filter sweep",
                        value = selectedPreset.filterLabel,
                        accentColor = filterCurveColor,
                        icon = { tint -> MiniFilterSweepIcon(tint = tint) }
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = palette.borderSubtle
                    )
                    IngredientRow(
                        label = "Effects",
                        value = selectedPreset.fxLabel,
                        accentColor = accentColor,
                        icon = { tint -> MiniFxSparkIcon(tint = tint) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            // Primary Apply button
            Button(
                onClick = {
                    isPreviewing = false
                    haptics.perform(HapticEvent.CONFIRM)
                    onApply(selectedPreset.id, effectiveDurationSec)
                    onDismiss()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = accentColor,
                    contentColor = onAccentColor
                )
            ) {
                Text(
                    text = "Apply transition",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.1.sp
                    ),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun DualDeckTransitionVisualizerCard(
    preset: MixTransitionPreset,
    durationSec: Int,
    playhead: Float,
    isPreviewing: Boolean,
    deckAColor: Color,
    deckBColor: Color,
    filterCurveColor: Color,
    onAccentColor: Color,
    deckAPct: Int,
    deckBPct: Int,
    cursorTimeLabel: String,
    onTogglePreview: () -> Unit,
    onScrubStart: (Float) -> Unit,
    onScrubMove: (Float) -> Unit,
    onScrubEnd: () -> Unit
) {
    val palette = LocalAppPalette.current
    val cardShape = RoundedCornerShape(22.dp)

    val waveformA = remember { buildDeterministicWaveform(seedOffset = 0.17f, count = WAVEFORM_BAR_COUNT) }
    val waveformB = remember { buildDeterministicWaveform(seedOffset = 1.41f, count = WAVEFORM_BAR_COUNT) }

    val deckAPath = remember { Path() }
    val deckAFillPath = remember { Path() }
    val deckBPath = remember { Path() }
    val deckBFillPath = remember { Path() }
    val filterPath = remember { Path() }
    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f) }

    val previewBg by animateColorAsState(
        targetValue = if (isPreviewing) deckBColor else palette.surfaceElevated,
        animationSpec = tween(durationMillis = 180),
        label = "previewBtnBg"
    )
    val previewFg by animateColorAsState(
        targetValue = if (isPreviewing) onAccentColor else palette.textPrimary,
        animationSpec = tween(durationMillis = 180),
        label = "previewBtnFg"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(palette.surfaceCard)
            .border(width = 1.dp, color = palette.borderSubtle, shape = cardShape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Legend + Preview toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DeckLegendDot(label = "Deck A", color = deckAColor)
                DeckLegendDot(label = "Deck B", color = deckBColor)
                DeckLegendDot(label = "EQ", color = filterCurveColor)
            }

            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(previewBg)
                    .border(
                        width = 1.dp,
                        color = if (isPreviewing) Color.Transparent else palette.borderSubtle,
                        shape = CircleShape
                    )
                    .springClickable(
                        pressedScale = 0.94f,
                        haptic = false,
                        onClick = onTogglePreview
                    )
                    .semantics {
                        role = Role.Button
                        contentDescription = if (isPreviewing) "Stop transition preview" else "Preview transition"
                    }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isPreviewing) {
                    MiniStopIcon(modifier = Modifier.size(11.dp), tint = previewFg)
                } else {
                    MiniPlayIcon(modifier = Modifier.size(11.dp), tint = previewFg)
                }
                Text(
                    text = if (isPreviewing) "Stop" else "Preview",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = previewFg,
                    maxLines = 1
                )
            }
        }

        // Interactive Canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(148.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(
                    if (palette.isLight) palette.surfaceElevated.copy(alpha = 0.65f) else palette.background.copy(alpha = 0.65f)
                )
                .border(
                    width = 1.dp,
                    color = palette.borderSubtle,
                    shape = RoundedCornerShape(14.dp)
                )
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val fraction = (offset.x / w).coerceIn(0f, 1f)
                        onScrubStart(fraction)
                        onScrubEnd()
                    }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            onScrubStart((offset.x / w).coerceIn(0f, 1f))
                        },
                        onDragEnd = { onScrubEnd() },
                        onDragCancel = { onScrubEnd() },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            onScrubMove((change.position.x / w).coerceIn(0f, 1f))
                        }
                    )
                }
                .semantics {
                    contentDescription = "Interactive dual-deck transition curve visualizer"
                    stateDescription = "Deck A $deckAPct percent, Deck B $deckBPct percent"
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val padX = 12.dp.toPx()
                val padTop = 14.dp.toPx()
                val padBottom = 14.dp.toPx()
                val plotW = (size.width - padX * 2f).coerceAtLeast(1f)
                val plotH = (size.height - padTop - padBottom).coerceAtLeast(1f)
                val baselineY = padTop + plotH
                val midY = padTop + plotH * 0.5f

                // Subtle grid lines
                val gridColor = palette.textMuted.copy(alpha = 0.14f)
                for (i in 0..2) {
                    val y = padTop + plotH * (i / 2f)
                    drawLine(
                        color = gridColor,
                        start = Offset(padX, y),
                        end = Offset(padX + plotW, y),
                        strokeWidth = 1.dp.toPx()
                    )
                }
                for (i in 1..3) {
                    val x = padX + plotW * (i / 4f)
                    drawLine(
                        color = gridColor,
                        start = Offset(x, padTop),
                        end = Offset(x, baselineY),
                        strokeWidth = 1.dp.toPx()
                    )
                }

                // Dual-deck waveform bars modulated by envelope curves
                val slotW = plotW / WAVEFORM_BAR_COUNT.toFloat()
                val barW = (slotW * 0.42f).coerceAtLeast(2f)
                val maxBarHalfH = plotH * 0.34f
                for (i in 0 until WAVEFORM_BAR_COUNT) {
                    val t = i.toFloat() / (WAVEFORM_BAR_COUNT - 1).coerceAtLeast(1)
                    val env = evaluateTransitionEnvelope(preset, t)
                    val centerX = padX + i * slotW + slotW * 0.5f
                    val isNearPlayhead = abs(t - playhead) < 0.045f

                    val hA = waveformA[i] * maxBarHalfH * (0.14f + 0.86f * env.deckA)
                    val alphaA = (0.10f + 0.34f * env.deckA + if (isNearPlayhead) 0.12f else 0f).coerceIn(0f, 0.72f)
                    drawRoundRect(
                        color = deckAColor.copy(alpha = alphaA),
                        topLeft = Offset(centerX - barW * 0.95f, midY - hA),
                        size = Size(barW, hA * 2f),
                        cornerRadius = CornerRadius(barW * 0.5f, barW * 0.5f)
                    )

                    val hB = waveformB[i] * maxBarHalfH * (0.14f + 0.86f * env.deckB)
                    val alphaB = (0.10f + 0.38f * env.deckB + if (isNearPlayhead) 0.14f else 0f).coerceIn(0f, 0.82f)
                    drawRoundRect(
                        color = deckBColor.copy(alpha = alphaB),
                        topLeft = Offset(centerX + barW * 0.05f, midY - hB),
                        size = Size(barW, hB * 2f),
                        cornerRadius = CornerRadius(barW * 0.5f, barW * 0.5f)
                    )
                }

                // Build volume & filter sweep paths
                deckAPath.reset()
                deckAFillPath.reset()
                deckBPath.reset()
                deckBFillPath.reset()
                filterPath.reset()

                for (i in 0..CURVE_SAMPLE_COUNT) {
                    val t = i.toFloat() / CURVE_SAMPLE_COUNT.toFloat()
                    val env = evaluateTransitionEnvelope(preset, t)
                    val x = padX + plotW * t
                    val yA = baselineY - plotH * env.deckA
                    val yB = baselineY - plotH * env.deckB
                    val yF = baselineY - plotH * (0.10f + 0.78f * env.filterSweep)

                    if (i == 0) {
                        deckAPath.moveTo(x, yA)
                        deckAFillPath.moveTo(x, baselineY)
                        deckAFillPath.lineTo(x, yA)
                        deckBPath.moveTo(x, yB)
                        deckBFillPath.moveTo(x, baselineY)
                        deckBFillPath.lineTo(x, yB)
                        filterPath.moveTo(x, yF)
                    } else {
                        deckAPath.lineTo(x, yA)
                        deckAFillPath.lineTo(x, yA)
                        deckBPath.lineTo(x, yB)
                        deckBFillPath.lineTo(x, yB)
                        filterPath.lineTo(x, yF)
                    }
                }
                deckAFillPath.lineTo(padX + plotW, baselineY)
                deckAFillPath.close()
                deckBFillPath.lineTo(padX + plotW, baselineY)
                deckBFillPath.close()

                // Translucent curve area fills
                drawPath(
                    path = deckAFillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(deckAColor.copy(alpha = 0.16f), Color.Transparent),
                        startY = padTop,
                        endY = baselineY
                    )
                )
                drawPath(
                    path = deckBFillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(deckBColor.copy(alpha = 0.24f), Color.Transparent),
                        startY = padTop,
                        endY = baselineY
                    )
                )

                // Dashed EQ / Filter sweep curve
                if (preset != MixTransitionPreset.NONE) {
                    drawPath(
                        path = filterPath,
                        color = filterCurveColor.copy(alpha = 0.78f),
                        style = Stroke(
                            width = 1.6.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                            pathEffect = dashEffect
                        )
                    )
                }

                // Deck A & Deck B volume curves
                drawPath(
                    path = deckAPath,
                    color = deckAColor,
                    style = Stroke(
                        width = 2.4.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
                drawPath(
                    path = deckBPath,
                    color = deckBColor,
                    style = Stroke(
                        width = 2.8.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )

                // Playhead line + intersection nodes
                val clampedHead = playhead.coerceIn(0f, 1f)
                val headX = padX + plotW * clampedHead
                val headEnv = evaluateTransitionEnvelope(preset, clampedHead)
                val headYA = baselineY - plotH * headEnv.deckA
                val headYB = baselineY - plotH * headEnv.deckB

                drawLine(
                    color = palette.textPrimary.copy(alpha = 0.18f),
                    start = Offset(headX, 6.dp.toPx()),
                    end = Offset(headX, size.height - 6.dp.toPx()),
                    strokeWidth = 6.dp.toPx(),
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = palette.textPrimary.copy(alpha = 0.92f),
                    start = Offset(headX, 6.dp.toPx()),
                    end = Offset(headX, size.height - 6.dp.toPx()),
                    strokeWidth = 1.6.dp.toPx(),
                    cap = StrokeCap.Round
                )
                drawCircle(
                    color = palette.textPrimary,
                    radius = 3.5.dp.toPx(),
                    center = Offset(headX, 6.dp.toPx())
                )

                // Deck A marker
                drawCircle(
                    color = palette.surfaceCard,
                    radius = 5.5.dp.toPx(),
                    center = Offset(headX, headYA)
                )
                drawCircle(
                    color = deckAColor,
                    radius = 3.8.dp.toPx(),
                    center = Offset(headX, headYA)
                )

                // Deck B marker
                drawCircle(
                    color = palette.surfaceCard,
                    radius = 6.dp.toPx(),
                    center = Offset(headX, headYB)
                )
                drawCircle(
                    color = deckBColor,
                    radius = 4.2.dp.toPx(),
                    center = Offset(headX, headYB)
                )
            }
        }

        // Bottom live telemetry strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (preset == MixTransitionPreset.NONE) "Cut point · $cursorTimeLabel" else cursorTimeLabel,
                style = MaterialTheme.typography.labelSmall.merge(FmTabularNumberStyle),
                color = palette.textSecondary,
                maxLines = 1
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "A $deckAPct%",
                    style = MaterialTheme.typography.labelSmall.merge(FmTabularNumberStyle).copy(
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = deckAColor
                )
                Text(
                    text = "B $deckBPct%",
                    style = MaterialTheme.typography.labelSmall.merge(FmTabularNumberStyle).copy(
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = if (palette.isLight) lerp(deckBColor, Color.Black, 0.25f) else deckBColor
                )
            }
        }

        if (preset != MixTransitionPreset.NONE) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 0.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "0.0s",
                    style = MaterialTheme.typography.labelSmall.merge(FmTabularNumberStyle),
                    color = palette.textMuted
                )
                Text(
                    text = String.format(Locale.US, "%.1fs", durationSec * 0.5f),
                    style = MaterialTheme.typography.labelSmall.merge(FmTabularNumberStyle),
                    color = palette.textMuted
                )
                Text(
                    text = "${durationSec}.0s",
                    style = MaterialTheme.typography.labelSmall.merge(FmTabularNumberStyle),
                    color = palette.textMuted
                )
            }
        }
    }
}

@Composable
private fun DeckLegendDot(
    label: String,
    color: Color
) {
    val palette = LocalAppPalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Medium
            ),
            color = palette.textSecondary,
            maxLines = 1
        )
    }
}

@Composable
private fun PresetChip(
    label: String,
    selected: Boolean,
    accentColor: Color,
    onAccentColor: Color,
    onClick: () -> Unit
) {
    val palette = LocalAppPalette.current
    val bgColor by animateColorAsState(
        targetValue = if (selected) accentColor else palette.surfaceCard,
        animationSpec = tween(durationMillis = 160),
        label = "presetChipBg"
    )
    val fgColor by animateColorAsState(
        targetValue = if (selected) onAccentColor else palette.textPrimary,
        animationSpec = tween(durationMillis = 160),
        label = "presetChipFg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) Color.Transparent else palette.borderSubtle,
        animationSpec = tween(durationMillis = 160),
        label = "presetChipBorder"
    )

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(bgColor)
            .border(width = 1.dp, color = borderColor, shape = RoundedCornerShape(14.dp))
            .springClickable(
                pressedScale = 0.95f,
                haptic = false,
                onClick = onClick
            )
            .semantics {
                this.selected = selected
                this.role = Role.RadioButton
            }
            .padding(
                start = if (selected) 10.dp else 14.dp,
                end = 14.dp,
                top = 9.dp,
                bottom = 9.dp
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (selected) {
            MiniCheckIcon(
                modifier = Modifier.size(14.dp),
                tint = fgColor
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = fgColor,
            maxLines = 1
        )
    }
}

@Composable
private fun IngredientRow(
    label: String,
    value: String,
    accentColor: Color,
    icon: @Composable (Color) -> Unit
) {
    val palette = LocalAppPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(accentColor.copy(alpha = if (palette.isLight) 0.14f else 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            icon(if (palette.isLight) lerp(accentColor, Color.Black, 0.25f) else accentColor)
        }
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Medium
            ),
            color = palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = FontWeight.SemiBold
            ),
            color = palette.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MiniPlayIcon(
    modifier: Modifier = Modifier,
    tint: Color
) {
    val path = remember { Path() }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        path.reset()
        path.moveTo(w * 0.2f, h * 0.14f)
        path.lineTo(w * 0.86f, h * 0.5f)
        path.lineTo(w * 0.2f, h * 0.86f)
        path.close()
        drawPath(path = path, color = tint)
    }
}

@Composable
private fun MiniStopIcon(
    modifier: Modifier = Modifier,
    tint: Color
) {
    Canvas(modifier = modifier) {
        val pad = size.minDimension * 0.14f
        val side = size.minDimension - pad * 2f
        drawRoundRect(
            color = tint,
            topLeft = Offset(pad, pad),
            size = Size(side, side),
            cornerRadius = CornerRadius(side * 0.22f, side * 0.22f)
        )
    }
}

@Composable
private fun MiniCheckIcon(
    modifier: Modifier = Modifier,
    tint: Color
) {
    val path = remember { Path() }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        path.reset()
        path.moveTo(w * 0.16f, h * 0.54f)
        path.lineTo(w * 0.40f, h * 0.78f)
        path.lineTo(w * 0.84f, h * 0.24f)
        drawPath(
            path = path,
            color = tint,
            style = Stroke(
                width = w * 0.16f,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }
}

@Composable
private fun MiniVolumeCurveIcon(tint: Color) {
    val path = remember { Path() }
    Canvas(modifier = Modifier.size(16.dp)) {
        val w = size.width
        val h = size.height
        path.reset()
        path.moveTo(w * 0.10f, h * 0.22f)
        path.cubicTo(w * 0.45f, h * 0.22f, w * 0.55f, h * 0.78f, w * 0.90f, h * 0.78f)
        drawPath(
            path = path,
            color = tint.copy(alpha = 0.55f),
            style = Stroke(width = w * 0.11f, cap = StrokeCap.Round)
        )
        path.reset()
        path.moveTo(w * 0.10f, h * 0.78f)
        path.cubicTo(w * 0.45f, h * 0.78f, w * 0.55f, h * 0.22f, w * 0.90f, h * 0.22f)
        drawPath(
            path = path,
            color = tint,
            style = Stroke(width = w * 0.12f, cap = StrokeCap.Round)
        )
    }
}

@Composable
private fun MiniEqBarsIcon(tint: Color) {
    Canvas(modifier = Modifier.size(16.dp)) {
        val w = size.width
        val h = size.height
        val barW = w * 0.14f
        val positions = floatArrayOf(0.20f, 0.50f, 0.80f)
        val heights = floatArrayOf(0.46f, 0.74f, 0.58f)
        for (i in 0..2) {
            val x = w * positions[i] - barW * 0.5f
            val bh = h * heights[i]
            drawRoundRect(
                color = tint,
                topLeft = Offset(x, h * 0.86f - bh),
                size = Size(barW, bh),
                cornerRadius = CornerRadius(barW * 0.5f, barW * 0.5f)
            )
        }
    }
}

@Composable
private fun MiniFilterSweepIcon(tint: Color) {
    val path = remember { Path() }
    Canvas(modifier = Modifier.size(16.dp)) {
        val w = size.width
        val h = size.height
        path.reset()
        path.moveTo(w * 0.10f, h * 0.76f)
        path.lineTo(w * 0.48f, h * 0.76f)
        path.cubicTo(w * 0.64f, h * 0.76f, w * 0.72f, h * 0.24f, w * 0.90f, h * 0.24f)
        drawPath(
            path = path,
            color = tint,
            style = Stroke(
                width = w * 0.12f,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
        drawCircle(
            color = tint,
            radius = w * 0.10f,
            center = Offset(w * 0.64f, h * 0.54f)
        )
    }
}

@Composable
private fun MiniFxSparkIcon(tint: Color) {
    val path = remember { Path() }
    Canvas(modifier = Modifier.size(16.dp)) {
        val w = size.width
        val h = size.height
        val cx = w * 0.5f
        val cy = h * 0.5f
        path.reset()
        path.moveTo(cx, h * 0.10f)
        path.quadraticTo(cx, cy, w * 0.90f, cy)
        path.quadraticTo(cx, cy, cx, h * 0.90f)
        path.quadraticTo(cx, cy, w * 0.10f, cy)
        path.quadraticTo(cx, cy, cx, h * 0.10f)
        path.close()
        drawPath(path = path, color = tint)
    }
}
