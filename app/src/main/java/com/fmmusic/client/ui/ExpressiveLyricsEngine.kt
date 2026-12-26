package com.fmmusic.client.ui

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.fmmusic.client.model.LyricsAnimPref
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

private val LYRIC_WHITESPACE_REGEX = Regex("\\s+")
private val SAFE_FILENAME_REGEX = Regex("[^A-Za-z0-9._-]+")
private const val LYRICS_SHARE_CACHE_SUBDIR = "updates/lyrics_share"
private const val LYRICS_SHARE_FILE_PREFIX = "fm_lyrics_"
private const val LYRICS_SHARE_CANVAS_WIDTH = 1080

// LyPlusSpring-inspired curves for silky, fluid line entrance and lift.
private val LyPlusScaleSpring = spring<Float>(
    dampingRatio = 0.72f,
    stiffness = 280f
)

private val LyPlusLiftSpring = spring<Dp>(
    dampingRatio = 0.76f,
    stiffness = 260f
)

private val LyPlusColorSpring = spring<Color>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 320f
)

private enum class LyricsShareCardStyle(val label: String) {
    EDITORIAL("Editorial"),
    ACCENT("Accent"),
    ARTWORK("Artwork")
}

/**
 * Resolves a persisted preference string into a [LyricsAnimPref] safely and case-insensitively.
 * Accepts enum names, display labels, and common aliases. Defaults to [LyricsAnimPref.APPLE].
 */
fun resolveLyricsAnimStyle(id: String): LyricsAnimPref {
    val trimmed = id.trim()
    if (trimmed.isEmpty()) return LyricsAnimPref.APPLE
    LyricsAnimPref.entries.firstOrNull { entry ->
        entry.name.equals(trimmed, ignoreCase = true) ||
            entry.label.equals(trimmed, ignoreCase = true)
    }?.let { return it }

    return when (trimmed.uppercase()) {
        "OFF", "DISABLED", "STATIC" -> LyricsAnimPref.NONE
        "DEFAULT", "LYPLUS", "SPRING" -> LyricsAnimPref.APPLE
        "WAVE", "DYNAMIC" -> LyricsAnimPref.EXPRESSIVE
        "PILL", "SEGMENT", "SEGMENTED", "KARAOKE" -> LyricsAnimPref.BRACCATO
        else -> LyricsAnimPref.APPLE
    }
}

/**
 * LyricsScrollStagger helper computing a gentle per-item stagger delay (ms)
 * relative to [activeIndex], capped strictly to `0..160` ms.
 */
fun computeStaggeredScrollDelayMs(index: Int, activeIndex: Int): Int {
    if (activeIndex < 0 || index == activeIndex) return 0
    val distance = abs(index - activeIndex)
    val stepMs = if (index > activeIndex) 28 else 20
    return (distance * stepMs).coerceIn(0, 160)
}

/**
 * Expressive lyric line renderer supporting all five [LyricsAnimPref] modes:
 * - [LyricsAnimPref.NONE]: crisp full-line highlight with no word fade
 * - [LyricsAnimPref.SIMPLE]: progressive word-by-word opacity wipe (`0.34f -> 1f`)
 * - [LyricsAnimPref.APPLE]: soft float-lift (`-2.5.dp`), gentle scale (`1.06f`), and subtle accent glow
 * - [LyricsAnimPref.BRACCATO]: crisp segmented word highlight pill tint & snap
 * - [LyricsAnimPref.EXPRESSIVE]: dynamic bouncy wave lift (`sin(wp * PI)`), scale, and accent shift
 */
@Composable
fun ExpressiveLyricLine(
    text: String,
    isActive: Boolean,
    isPast: Boolean,
    lineProgress: Float,
    style: LyricsAnimPref,
    accentColor: Color,
    textColor: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    romanizedText: String? = null,
    textAlign: TextAlign = TextAlign.Start
) {
    val safeProgress = if (lineProgress.isNaN()) 0f else lineProgress.coerceIn(0f, 1f)
    val words = remember(text) {
        text.trim().split(LYRIC_WHITESPACE_REGEX).filter { it.isNotEmpty() }
    }

    val targetScale = when {
        !isActive -> 1.0f
        style == LyricsAnimPref.APPLE -> 1.06f
        style == LyricsAnimPref.EXPRESSIVE -> 1.05f
        style == LyricsAnimPref.BRACCATO -> 1.02f
        else -> 1.0f
    }
    val targetLift = when {
        !isActive -> 0.dp
        style == LyricsAnimPref.APPLE -> (-2.5).dp
        style == LyricsAnimPref.EXPRESSIVE -> (-2.0).dp
        else -> 0.dp
    }
    val animatedScale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = LyPlusScaleSpring,
        label = "lyric_line_scale"
    )
    val animatedLift by animateDpAsState(
        targetValue = targetLift,
        animationSpec = LyPlusLiftSpring,
        label = "lyric_line_lift"
    )
    val inactiveColor = textColor.copy(alpha = if (isPast) 0.42f else 0.34f)
    val lineColor by animateColorAsState(
        targetValue = if (isActive) textColor else inactiveColor,
        animationSpec = LyPlusColorSpring,
        label = "lyric_line_color"
    )

    val transformOrigin = remember(textAlign) {
        when (textAlign) {
            TextAlign.Center -> TransformOrigin(0.5f, 0.5f)
            TextAlign.End, TextAlign.Right -> TransformOrigin(1f, 0.5f)
            else -> TransformOrigin(0f, 0.5f)
        }
    }
    val density = LocalDensity.current
    val baseLiftPx = with(density) { animatedLift.toPx() }
    val lineHeight = (fontSize.value * 1.28f).sp
    val fontWeight = when {
        isActive -> FontWeight.Bold
        isPast -> FontWeight.SemiBold
        else -> FontWeight.Medium
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = animatedScale
                scaleY = animatedScale
                translationY = baseLiftPx
                this.transformOrigin = transformOrigin
            },
        horizontalAlignment = when (textAlign) {
            TextAlign.Center -> Alignment.CenterHorizontally
            TextAlign.End, TextAlign.Right -> Alignment.End
            else -> Alignment.Start
        }
    ) {
        if (text.isBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
        } else if (!isActive || style == LyricsAnimPref.NONE || words.isEmpty()) {
            Text(
                text = text,
                color = lineColor,
                fontSize = fontSize,
                lineHeight = lineHeight,
                fontWeight = fontWeight,
                textAlign = textAlign,
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            when (style) {
                LyricsAnimPref.NONE -> {
                    Text(
                        text = text,
                        color = textColor,
                        fontSize = fontSize,
                        lineHeight = lineHeight,
                        fontWeight = FontWeight.Bold,
                        textAlign = textAlign,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                LyricsAnimPref.SIMPLE -> {
                    SimpleWipeLyricText(
                        words = words,
                        progress = safeProgress,
                        textColor = textColor,
                        fontSize = fontSize,
                        lineHeight = lineHeight,
                        textAlign = textAlign
                    )
                }

                LyricsAnimPref.APPLE -> {
                    AppleWordLyricRow(
                        words = words,
                        progress = safeProgress,
                        textColor = textColor,
                        accentColor = accentColor,
                        fontSize = fontSize,
                        lineHeight = lineHeight,
                        textAlign = textAlign
                    )
                }

                LyricsAnimPref.BRACCATO -> {
                    BraccatoWordLyricRow(
                        words = words,
                        progress = safeProgress,
                        textColor = textColor,
                        accentColor = accentColor,
                        fontSize = fontSize,
                        lineHeight = lineHeight,
                        textAlign = textAlign
                    )
                }

                LyricsAnimPref.EXPRESSIVE -> {
                    ExpressiveWaveLyricRow(
                        words = words,
                        progress = safeProgress,
                        textColor = textColor,
                        accentColor = accentColor,
                        fontSize = fontSize,
                        lineHeight = lineHeight,
                        textAlign = textAlign
                    )
                }
            }
        }

        if (!romanizedText.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = romanizedText,
                color = textColor.copy(
                    alpha = when {
                        isActive -> 0.72f
                        isPast -> 0.30f
                        else -> 0.24f
                    }
                ),
                fontSize = (fontSize.value * 0.66f).coerceAtLeast(12f).sp,
                lineHeight = ((fontSize.value * 0.66f).coerceAtLeast(12f) * 1.25f).sp,
                fontWeight = if (isActive) FontWeight.Medium else FontWeight.Normal,
                textAlign = textAlign,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun SimpleWipeLyricText(
    words: List<String>,
    progress: Float,
    textColor: Color,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    textAlign: TextAlign
) {
    val count = words.size
    val annotated = buildAnnotatedString {
        words.forEachIndexed { idx, word ->
            val rawWordProgress = (progress * count - idx).coerceIn(0f, 1f)
            val eased = smoothStep(rawWordProgress)
            val alpha = lerpFloat(0.34f, 1.0f, eased)
            withStyle(SpanStyle(color = textColor.copy(alpha = alpha))) {
                append(word)
            }
            if (idx < count - 1) append(' ')
        }
    }
    Text(
        text = annotated,
        fontSize = fontSize,
        lineHeight = lineHeight,
        fontWeight = FontWeight.Bold,
        textAlign = textAlign,
        modifier = Modifier.fillMaxWidth()
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppleWordLyricRow(
    words: List<String>,
    progress: Float,
    textColor: Color,
    accentColor: Color,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    textAlign: TextAlign
) {
    val density = LocalDensity.current
    val wordLiftMaxPx = with(density) { 2.5.dp.toPx() }
    val spaceGap = (fontSize.value * 0.24f).coerceAtLeast(4f).dp
    val count = words.size

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = flowArrangementFor(textAlign, spaceGap),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        words.forEachIndexed { idx, word ->
            val wp = (progress * count - idx).coerceIn(0f, 1f)
            val eased = smoothStep(wp)
            val pulse = sin(wp * PI).toFloat().coerceIn(0f, 1f)
            val alpha = lerpFloat(0.34f, 1.0f, eased)
            val glowAlpha = (pulse * 0.48f + (if (wp >= 1f) 0.14f else 0f)).coerceIn(0f, 0.56f)
            val glowRadius = lerpFloat(0f, 18f, pulse) + if (wp >= 1f) 6f else 0f
            val wordScale = 1f + 0.032f * pulse
            val wordLiftY = -(wordLiftMaxPx * pulse + (if (wp >= 1f) wordLiftMaxPx * 0.25f else 0f))
            val tintedColor = lerp(textColor, accentColor, pulse * 0.22f).copy(alpha = alpha)

            Text(
                text = word,
                style = TextStyle(
                    color = tintedColor,
                    fontSize = fontSize,
                    lineHeight = lineHeight,
                    fontWeight = FontWeight.Bold,
                    shadow = if (glowAlpha > 0.02f) {
                        Shadow(
                            color = accentColor.copy(alpha = glowAlpha),
                            offset = Offset.Zero,
                            blurRadius = glowRadius
                        )
                    } else {
                        null
                    }
                ),
                modifier = Modifier.graphicsLayer {
                    scaleX = wordScale
                    scaleY = wordScale
                    translationY = wordLiftY
                }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BraccatoWordLyricRow(
    words: List<String>,
    progress: Float,
    textColor: Color,
    accentColor: Color,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    textAlign: TextAlign
) {
    val count = words.size
    val activeWordIdx = if (progress >= 1f) {
        count - 1
    } else {
        (progress * count).toInt().coerceIn(0, count - 1)
    }
    val spaceGap = (fontSize.value * 0.16f).coerceAtLeast(3f).dp
    val pillShape = remember { RoundedCornerShape(8.dp) }
    val activeTextTint = if (textColor.luminance() > 0.45f) {
        lerp(textColor, Color.White, 0.22f)
    } else {
        textColor
    }

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = flowArrangementFor(textAlign, spaceGap),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        words.forEachIndexed { idx, word ->
            key(idx) {
                val isCurrent = idx == activeWordIdx && progress > 0f
                val isSung = idx < activeWordIdx || (idx == activeWordIdx && progress >= 1f)
                val wordColor = when {
                    isCurrent -> activeTextTint
                    isSung -> textColor.copy(alpha = 0.96f)
                    else -> textColor.copy(alpha = 0.34f)
                }
                val pillScale by animateFloatAsState(
                    targetValue = if (isCurrent) 1.05f else 1.0f,
                    animationSpec = tween(durationMillis = 120),
                    label = "braccato_word_scale"
                )
                val pillBg by animateColorAsState(
                    targetValue = if (isCurrent) accentColor.copy(alpha = 0.30f) else Color.Transparent,
                    animationSpec = tween(durationMillis = 110),
                    label = "braccato_word_bg"
                )
                val pillBorder by animateColorAsState(
                    targetValue = if (isCurrent) accentColor.copy(alpha = 0.55f) else Color.Transparent,
                    animationSpec = tween(durationMillis = 110),
                    label = "braccato_word_border"
                )

                Box(
                    modifier = Modifier
                        .graphicsLayer {
                            scaleX = pillScale
                            scaleY = pillScale
                        }
                        .clip(pillShape)
                        .background(pillBg)
                        .border(width = 1.dp, color = pillBorder, shape = pillShape)
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = word,
                        color = wordColor,
                        fontSize = fontSize,
                        lineHeight = lineHeight,
                        fontWeight = if (isCurrent || isSung) FontWeight.Bold else FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExpressiveWaveLyricRow(
    words: List<String>,
    progress: Float,
    textColor: Color,
    accentColor: Color,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    textAlign: TextAlign
) {
    val density = LocalDensity.current
    val waveLiftMaxPx = with(density) { 6.dp.toPx() }
    val spaceGap = (fontSize.value * 0.25f).coerceAtLeast(4f).dp
    val count = words.size

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = flowArrangementFor(textAlign, spaceGap),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        words.forEachIndexed { idx, word ->
            val wp = (progress * count - idx).coerceIn(0f, 1f)
            val wave = sin(wp * PI).toFloat().coerceIn(0f, 1f)
            val eased = smoothStep(wp)
            val alpha = lerpFloat(0.32f, 1.0f, eased)
            val liftY = -waveLiftMaxPx * wave
            val scale = 1f + 0.085f * wave
            val shiftedColor = lerp(textColor, accentColor, wave * 0.58f).copy(alpha = alpha)

            Text(
                text = word,
                style = TextStyle(
                    color = shiftedColor,
                    fontSize = fontSize,
                    lineHeight = lineHeight,
                    fontWeight = FontWeight.ExtraBold,
                    shadow = if (wave > 0.05f) {
                        Shadow(
                            color = accentColor.copy(alpha = 0.52f * wave),
                            offset = Offset(0f, 2f * wave),
                            blurRadius = 22f * wave
                        )
                    } else {
                        null
                    }
                ),
                modifier = Modifier.graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationY = liftY
                }
            )
        }
    }
}

/**
 * Smooth animated 3-dot wave bounce cue shown during instrumental/beat breaks.
 */
@Composable
fun InstrumentalIntervalIndicator(
    accentColor: Color,
    modifier: Modifier = Modifier,
    dotSizeDp: Float = 10f
) {
    val safeDot = dotSizeDp.coerceIn(4f, 28f)
    val density = LocalDensity.current
    val bounceAmplitudePx = with(density) { (safeDot * 0.55f).dp.toPx() }
    val infiniteTransition = rememberInfiniteTransition(label = "instrumental_wave")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "instrumental_phase"
    )

    Row(
        modifier = modifier.padding(vertical = (safeDot * 0.5f).dp),
        horizontalArrangement = Arrangement.spacedBy((safeDot * 0.72f).dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(3) { index ->
            val offsetPhase = phase - index * 0.85f
            val wave = ((sin(offsetPhase.toDouble()) + 1.0) * 0.5).toFloat()
            val scale = 0.78f + 0.34f * wave
            val dotAlpha = 0.36f + 0.64f * wave
            val liftY = -bounceAmplitudePx * (wave - 0.35f)

            Box(
                modifier = Modifier
                    .size(safeDot.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationY = liftY
                        alpha = dotAlpha
                    }
                    .clip(CircleShape)
                    .background(accentColor)
            )
        }
    }
}

/**
 * Editorial lyrics share card preview dialog with style selector chips
 * (`Editorial`, `Accent`, `Artwork`) and offscreen [Bitmap] export via Android Canvas + StaticLayout.
 */
@Composable
fun LyricsSharePreviewDialog(
    trackTitle: String,
    artistName: String,
    selectedLines: List<String>,
    artworkBitmap: Bitmap?,
    accentColor: Color,
    onDismiss: () -> Unit,
    onShareBitmap: (Bitmap) -> Unit
) {
    val palette = LocalAppPalette.current
    var selectedStyle by remember { mutableStateOf(LyricsShareCardStyle.EDITORIAL) }
    val cleanedLines = remember(selectedLines) {
        selectedLines.map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty {
            listOf("Every lyric hits harder with FM Music.")
        }
    }
    val validArtwork = remember(artworkBitmap) {
        artworkBitmap?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }
    }
    val artworkImage = remember(validArtwork) {
        validArtwork?.asImageBitmap()
    }
    val safeTitle = trackTitle.trim().ifBlank { "Untitled Track" }
    val safeArtist = artistName.trim().ifBlank { "FM Music Artist" }
    val onAccentColor = if (accentColor.luminance() > 0.55f) Color(0xFF0E1015) else Color.White

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp),
            shape = RoundedCornerShape(28.dp),
            color = palette.surfaceElevated,
            border = BorderStroke(1.dp, palette.borderSubtle)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Share lyrics",
                        color = palette.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(palette.surfaceCard)
                            .border(1.dp, palette.borderSubtle, CircleShape)
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        CloseIcon(
                            modifier = Modifier.size(15.dp),
                            tint = palette.textSecondary
                        )
                    }
                }

                // Live editorial card preview matching the exported offscreen Bitmap.
                LyricsShareCardPreview(
                    trackTitle = safeTitle,
                    artistName = safeArtist,
                    lines = cleanedLines,
                    style = selectedStyle,
                    artworkBitmap = validArtwork,
                    artworkImage = artworkImage,
                    accentColor = accentColor
                )

                // Style chips: Editorial / Accent / Artwork
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LyricsShareCardStyle.entries.forEach { cardStyle ->
                        val isSelected = selectedStyle == cardStyle
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (isSelected) accentColor.copy(alpha = if (palette.isLight) 0.20f else 0.24f)
                                    else palette.surfaceCard
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (isSelected) accentColor.copy(alpha = 0.8f)
                                    else palette.borderSubtle,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable { selectedStyle = cardStyle }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = cardStyle.label,
                                color = if (isSelected) palette.textPrimary else palette.textSecondary,
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(palette.surfaceCard)
                            .border(1.dp, palette.borderSubtle, RoundedCornerShape(18.dp))
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Cancel",
                            color = palette.textSecondary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    Button(
                        onClick = {
                            val rendered = renderLyricsShareBitmap(
                                trackTitle = safeTitle,
                                artistName = safeArtist,
                                lines = cleanedLines,
                                style = selectedStyle,
                                artworkBitmap = validArtwork,
                                accentColor = accentColor
                            )
                            onShareBitmap(rendered)
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accentColor,
                            contentColor = onAccentColor
                        )
                    ) {
                        ShareIcon(
                            modifier = Modifier.size(18.dp),
                            tint = onAccentColor
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Share image",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricsShareCardPreview(
    trackTitle: String,
    artistName: String,
    lines: List<String>,
    style: LyricsShareCardStyle,
    artworkBitmap: Bitmap?,
    artworkImage: androidx.compose.ui.graphics.ImageBitmap?,
    accentColor: Color
) {
    val cardShape = RoundedCornerShape(24.dp)
    val darkAccentTop = remember(accentColor) { lerp(accentColor, Color(0xFF0E1016), 0.34f) }
    val darkAccentBottom = remember(accentColor) { lerp(accentColor, Color(0xFF07080B), 0.72f) }
    val lyricFontSize = remember(lines.size, lines.sumOf { it.length }) {
        val chars = lines.sumOf { it.length }
        when {
            chars > 220 || lines.size > 6 -> 16.sp
            chars > 140 || lines.size > 4 -> 18.sp
            else -> 21.sp
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .border(1.dp, Color.White.copy(alpha = 0.14f), cardShape)
    ) {
        // Background layer matching the selected share card style.
        when (style) {
            LyricsShareCardStyle.EDITORIAL -> {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.linearGradient(
                                colors = listOf(Color(0xFF1A1D26), Color(0xFF0C0D12)),
                                start = Offset.Zero,
                                end = Offset(900f, 1200f)
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.radialGradient(
                                colors = listOf(accentColor.copy(alpha = 0.28f), Color.Transparent),
                                center = Offset(820f, 80f),
                                radius = 780f
                            )
                        )
                )
            }

            LyricsShareCardStyle.ACCENT -> {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.linearGradient(
                                colors = listOf(darkAccentTop, darkAccentBottom),
                                start = Offset.Zero,
                                end = Offset(720f, 1280f)
                            )
                        )
                )
            }

            LyricsShareCardStyle.ARTWORK -> {
                if (artworkImage != null && artworkBitmap != null && !artworkBitmap.isRecycled) {
                    Image(
                        bitmap = artworkImage,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize()
                    )
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color(0x9E0A0B0F),
                                        Color(0xC90A0B0F),
                                        Color(0xEB08090C)
                                    )
                                )
                            )
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(darkAccentTop, Color(0xFF0A0B0F)),
                                    start = Offset.Zero,
                                    end = Offset(720f, 1280f)
                                )
                            )
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 26.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Header: cover thumb + track metadata
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (artworkImage != null && artworkBitmap != null && !artworkBitmap.isRecycled) {
                    Image(
                        bitmap = artworkImage,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(10.dp))
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(accentColor.copy(alpha = 0.28f))
                            .border(1.dp, accentColor.copy(alpha = 0.5f), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        FmBrandMark(
                            modifier = Modifier.size(22.dp),
                            tint = Color.White
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = trackTitle,
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = artistName,
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Editorial accent bar + lyric lines
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (style == LyricsShareCardStyle.EDITORIAL) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(2.dp))
                            .background(accentColor)
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    lines.forEach { line ->
                        Text(
                            text = line,
                            color = Color.White,
                            fontSize = lyricFontSize,
                            lineHeight = (lyricFontSize.value * 1.28f).sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }

            // Subtle rule + FM Music wordmark footer (zero third-party labels)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.14f))
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FmBrandMark(
                        modifier = Modifier.size(20.dp),
                        tint = Color.White
                    )
                    Text(
                        text = "FM MUSIC",
                        color = Color.White.copy(alpha = 0.90f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.6.sp
                    )
                }
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                )
            }
        }
    }
}

/**
 * Shares a rendered lyrics card [Bitmap] using `cacheDir` and [FileProvider].
 *
 * Uses `${context.packageName}.fileprovider` matching `AndroidManifest.xml`, and writes under
 * `updates/lyrics_share` which is covered by `res/xml/file_paths.xml` (`path="updates/"`).
 */
fun shareLyricsBitmapIntent(context: Context, bitmap: Bitmap, title: String) {
    if (bitmap.isRecycled) return
    runCatching {
        val shareDir = File(context.cacheDir, LYRICS_SHARE_CACHE_SUBDIR)
        if (!shareDir.exists()) shareDir.mkdirs()

        // Keep cache tidy by removing previously generated share cards.
        shareDir.listFiles()?.forEach { old ->
            if (old.isFile && old.name.startsWith(LYRICS_SHARE_FILE_PREFIX)) {
                runCatching { old.delete() }
            }
        }

        val safeStem = title
            .trim()
            .replace(SAFE_FILENAME_REGEX, "_")
            .trim('_')
            .take(40)
            .ifBlank { "card" }
        val outFile = File(shareDir, "$LYRICS_SHARE_FILE_PREFIX${safeStem}_${System.currentTimeMillis()}.png")
        outFile.outputStream().use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
            stream.flush()
        }

        val authority = "${context.packageName}.fileprovider"
        val contentUri = FileProvider.getUriForFile(context, authority, outFile)

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, contentUri)
            if (title.isNotBlank()) {
                putExtra(Intent.EXTRA_TEXT, title)
            }
            clipData = ClipData.newRawUri("FM Music Lyrics", contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val chooser = Intent.createChooser(shareIntent, "Share lyrics").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(chooser)
    }
}

private fun renderLyricsShareBitmap(
    trackTitle: String,
    artistName: String,
    lines: List<String>,
    style: LyricsShareCardStyle,
    artworkBitmap: Bitmap?,
    accentColor: Color
): Bitmap {
    val width = LYRICS_SHARE_CANVAS_WIDTH
    val outerPad = 88f
    val contentWidth = (width - outerPad * 2f).roundToInt()
    val hasBar = style == LyricsShareCardStyle.EDITORIAL
    val barOffset = if (hasBar) 36f else 0f
    val lyricWidth = (contentWidth - barOffset).roundToInt().coerceAtLeast(320)

    val totalChars = lines.sumOf { it.length }
    val lyricTextSizePx = when {
        totalChars > 260 || lines.size > 7 -> 44f
        totalChars > 180 || lines.size > 5 -> 50f
        totalChars > 110 || lines.size > 3 -> 56f
        else -> 64f
    }

    val lyricPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.WHITE
        textSize = lyricTextSizePx
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    val joinedLyrics = lines.joinToString("\n")
    val lyricLayout = StaticLayout.Builder
        .obtain(joinedLyrics, 0, joinedLyrics.length, lyricPaint, lyricWidth)
        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
        .setLineSpacing(14f, 1.18f)
        .setIncludePad(false)
        .build()

    val headerTop = 92f
    val thumbSize = 112f
    val lyricsTop = headerTop + thumbSize + 84f
    val footerHeight = 140f
    val computedHeight = (lyricsTop + lyricLayout.height + 92f + footerHeight).roundToInt()
    val height = max(1080, computedHeight.coerceAtMost(1920))

    val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(output)
    val cornerRadius = 56f
    val cardRect = RectF(0f, 0f, width.toFloat(), height.toFloat())
    val clipPath = AndroidPath().apply {
        addRoundRect(cardRect, cornerRadius, cornerRadius, AndroidPath.Direction.CW)
    }
    canvas.save()
    canvas.clipPath(clipPath)

    val accentArgb = accentColor.toArgb()
    val validArtwork = artworkBitmap?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    when (style) {
        LyricsShareCardStyle.EDITORIAL -> {
            bgPaint.shader = LinearGradient(
                0f, 0f, width.toFloat(), height.toFloat(),
                AndroidColor.parseColor("#1A1D26"),
                AndroidColor.parseColor("#0B0C10"),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(cardRect, bgPaint)

            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    width * 0.88f, height * 0.08f, width * 0.78f,
                    adjustAlpha(accentArgb, 0.30f),
                    AndroidColor.TRANSPARENT,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(cardRect, glowPaint)
        }

        LyricsShareCardStyle.ACCENT -> {
            val topColor = blendColors(accentArgb, AndroidColor.parseColor("#0E1016"), 0.34f)
            val bottomColor = blendColors(accentArgb, AndroidColor.parseColor("#07080B"), 0.72f)
            bgPaint.shader = LinearGradient(
                0f, 0f, width * 0.7f, height.toFloat(),
                topColor,
                bottomColor,
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(cardRect, bgPaint)
        }

        LyricsShareCardStyle.ARTWORK -> {
            if (validArtwork != null) {
                drawCenterCroppedBitmap(canvas, validArtwork, cardRect)
                val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, 0f, 0f, height.toFloat(),
                        intArrayOf(
                            AndroidColor.argb(165, 10, 11, 15),
                            AndroidColor.argb(205, 10, 11, 15),
                            AndroidColor.argb(236, 8, 9, 12)
                        ),
                        floatArrayOf(0f, 0.52f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(cardRect, scrimPaint)
            } else {
                val topColor = blendColors(accentArgb, AndroidColor.parseColor("#0E1016"), 0.36f)
                bgPaint.shader = LinearGradient(
                    0f, 0f, width * 0.75f, height.toFloat(),
                    topColor,
                    AndroidColor.parseColor("#090A0E"),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(cardRect, bgPaint)
            }
        }
    }

    // Subtle crisp inner card border.
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.style = Paint.Style.STROKE
        strokeWidth = 3f
        color = AndroidColor.argb(38, 255, 255, 255)
    }
    canvas.drawRoundRect(
        RectF(1.5f, 1.5f, width - 1.5f, height - 1.5f),
        cornerRadius,
        cornerRadius,
        borderPaint
    )

    // Header: rounded artwork thumbnail or FM mark badge.
    val thumbRect = RectF(outerPad, headerTop, outerPad + thumbSize, headerTop + thumbSize)
    if (validArtwork != null) {
        drawRoundedBitmap(canvas, validArtwork, thumbRect, 24f)
        val thumbBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = 2.5f
            color = AndroidColor.argb(56, 255, 255, 255)
        }
        canvas.drawRoundRect(thumbRect, 24f, 24f, thumbBorder)
    } else {
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = adjustAlpha(accentArgb, 0.30f)
        }
        canvas.drawRoundRect(thumbRect, 24f, 24f, badgePaint)
        val badgeBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = 2.5f
            color = adjustAlpha(accentArgb, 0.58f)
        }
        canvas.drawRoundRect(thumbRect, 24f, 24f, badgeBorder)
        drawFmBrandMarkOnCanvas(
            canvas = canvas,
            left = thumbRect.left + 26f,
            top = thumbRect.top + 26f,
            size = 60f,
            color = AndroidColor.WHITE
        )
    }

    val metaLeft = outerPad + thumbSize + 30f
    val metaWidth = (width - outerPad - metaLeft).coerceAtLeast(160f)
    val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.WHITE
        textSize = 36f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.argb(188, 255, 255, 255)
        textSize = 29f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }
    val ellipsizedTitle = TextUtils.ellipsize(
        trackTitle,
        titlePaint,
        metaWidth,
        TextUtils.TruncateAt.END
    ).toString()
    val ellipsizedArtist = TextUtils.ellipsize(
        artistName,
        artistPaint,
        metaWidth,
        TextUtils.TruncateAt.END
    ).toString()
    canvas.drawText(ellipsizedTitle, metaLeft, headerTop + 48f, titlePaint)
    canvas.drawText(ellipsizedArtist, metaLeft, headerTop + 92f, artistPaint)

    // Compute footer boundary early so long lyrics and accent bar stay clipped cleanly above it.
    val dividerY = height - footerHeight.toFloat()
    val lyricsBottomLimit = (dividerY - 24f).coerceAtLeast(lyricsTop)

    // Editorial accent rule alongside the lyrics block.
    if (hasBar) {
        val barTop = lyricsTop + 6f
        val barBottom = (lyricsTop + lyricLayout.height - 4f).coerceAtMost(lyricsBottomLimit)
        if (barBottom > barTop) {
            val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accentArgb
            }
            val barRect = RectF(
                outerPad,
                barTop,
                outerPad + 9f,
                barBottom
            )
            canvas.drawRoundRect(barRect, 4.5f, 4.5f, barPaint)
        }
    }

    // Lyrics body via API 24+ StaticLayout.Builder, clipped strictly above footer divider.
    canvas.save()
    canvas.clipRect(0f, lyricsTop, width.toFloat(), lyricsBottomLimit)
    canvas.translate(outerPad + barOffset, lyricsTop)
    lyricLayout.draw(canvas)
    canvas.restore()

    // Footer divider & FM Music brand mark (zero third-party labels).
    val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.argb(38, 255, 255, 255)
        strokeWidth = 2f
    }
    canvas.drawLine(outerPad, dividerY, width - outerPad, dividerY, dividerPaint)

    val footerCenterY = dividerY + footerHeight * 0.5f
    drawFmBrandMarkOnCanvas(
        canvas = canvas,
        left = outerPad,
        top = footerCenterY - 24f,
        size = 48f,
        color = AndroidColor.WHITE
    )
    val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.argb(232, 255, 255, 255)
        textSize = 28f
        letterSpacing = 0.14f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    canvas.drawText("FM MUSIC", outerPad + 64f, footerCenterY + 10f, brandPaint)

    val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentArgb
    }
    canvas.drawCircle(width - outerPad - 10f, footerCenterY, 10f, dotPaint)

    canvas.restore()
    return output
}

private fun drawCenterCroppedBitmap(canvas: AndroidCanvas, bitmap: Bitmap, target: RectF) {
    val shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    val matrix = Matrix()
    val scale = max(target.width() / bitmap.width.toFloat(), target.height() / bitmap.height.toFloat())
    val dx = target.left + (target.width() - bitmap.width * scale) * 0.5f
    val dy = target.top + (target.height() - bitmap.height * scale) * 0.5f
    matrix.setScale(scale, scale)
    matrix.postTranslate(dx, dy)
    shader.setLocalMatrix(matrix)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        this.shader = shader
    }
    canvas.drawRect(target, paint)
}

private fun drawRoundedBitmap(canvas: AndroidCanvas, bitmap: Bitmap, target: RectF, radius: Float) {
    val shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    val matrix = Matrix()
    val scale = max(target.width() / bitmap.width.toFloat(), target.height() / bitmap.height.toFloat())
    val dx = target.left + (target.width() - bitmap.width * scale) * 0.5f
    val dy = target.top + (target.height() - bitmap.height * scale) * 0.5f
    matrix.setScale(scale, scale)
    matrix.postTranslate(dx, dy)
    shader.setLocalMatrix(matrix)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        this.shader = shader
    }
    canvas.drawRoundRect(target, radius, radius, paint)
}

private fun drawFmBrandMarkOnCanvas(
    canvas: AndroidCanvas,
    left: Float,
    top: Float,
    size: Float,
    color: Int
) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }
    val fPath = AndroidPath().apply {
        moveTo(left + size * 0.08f, top + size * 0.22f)
        lineTo(left + size * 0.44f, top + size * 0.22f)
        lineTo(left + size * 0.41f, top + size * 0.36f)
        lineTo(left + size * 0.20f, top + size * 0.36f)
        lineTo(left + size * 0.18f, top + size * 0.46f)
        lineTo(left + size * 0.37f, top + size * 0.46f)
        lineTo(left + size * 0.34f, top + size * 0.59f)
        lineTo(left + size * 0.15f, top + size * 0.59f)
        lineTo(left + size * 0.11f, top + size * 0.80f)
        lineTo(left + size * 0.00f, top + size * 0.80f)
        close()
    }
    canvas.drawPath(fPath, paint)

    val mPath = AndroidPath().apply {
        moveTo(left + size * 0.38f, top + size * 0.80f)
        lineTo(left + size * 0.48f, top + size * 0.22f)
        lineTo(left + size * 0.62f, top + size * 0.22f)
        lineTo(left + size * 0.67f, top + size * 0.54f)
        lineTo(left + size * 0.82f, top + size * 0.22f)
        lineTo(left + size * 0.96f, top + size * 0.22f)
        lineTo(left + size * 0.88f, top + size * 0.80f)
        lineTo(left + size * 0.76f, top + size * 0.80f)
        lineTo(left + size * 0.81f, top + size * 0.44f)
        lineTo(left + size * 0.67f, top + size * 0.72f)
        lineTo(left + size * 0.59f, top + size * 0.72f)
        lineTo(left + size * 0.54f, top + size * 0.44f)
        lineTo(left + size * 0.49f, top + size * 0.80f)
        close()
    }
    canvas.drawPath(mPath, paint)
}

private fun flowArrangementFor(textAlign: TextAlign, gap: Dp): Arrangement.Horizontal {
    return when (textAlign) {
        TextAlign.Center -> Arrangement.spacedBy(gap, Alignment.CenterHorizontally)
        TextAlign.End, TextAlign.Right -> Arrangement.spacedBy(gap, Alignment.End)
        else -> Arrangement.spacedBy(gap, Alignment.Start)
    }
}

private fun smoothStep(t: Float): Float {
    val c = t.coerceIn(0f, 1f)
    return c * c * (3f - 2f * c)
}

private fun lerpFloat(start: Float, end: Float, fraction: Float): Float {
    return start + (end - start) * fraction
}

private fun adjustAlpha(color: Int, alphaFraction: Float): Int {
    val a = (alphaFraction.coerceIn(0f, 1f) * 255f).roundToInt()
    return AndroidColor.argb(a, AndroidColor.red(color), AndroidColor.green(color), AndroidColor.blue(color))
}

private fun blendColors(start: Int, end: Int, fraction: Float): Int {
    val f = fraction.coerceIn(0f, 1f)
    val inv = 1f - f
    val a = (AndroidColor.alpha(start) * inv + AndroidColor.alpha(end) * f).roundToInt()
    val r = (AndroidColor.red(start) * inv + AndroidColor.red(end) * f).roundToInt()
    val g = (AndroidColor.green(start) * inv + AndroidColor.green(end) * f).roundToInt()
    val b = (AndroidColor.blue(start) * inv + AndroidColor.blue(end) * f).roundToInt()
    return AndroidColor.argb(a, r, g, b)
}
