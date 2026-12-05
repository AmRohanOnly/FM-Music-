package com.fmmusic.client.ui

import androidx.activity.compose.BackHandler
import com.fmmusic.client.MusicApplication
import com.fmmusic.client.network.LyricsLanguageMode
import com.fmmusic.client.network.LyricsRepository
import com.fmmusic.client.network.LyricsResult
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import com.fmmusic.client.model.MusicTrack
import com.fmmusic.client.model.PlaybackUiState
import com.fmmusic.client.model.RepeatMode

private enum class NowPlayingMediaMode {
    AUDIO, VIDEO
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun NowPlayingExpandedSheet(
    state: PlaybackUiState,
    isFavorite: Boolean,
    onDismiss: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onStartRadio: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onToggleMute: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenQueue: () -> Unit,
    onToggleFavorite: () -> Unit,
    onShareTrack: (MusicTrack) -> Unit,
    onOpenOverflowMenu: (MusicTrack) -> Unit,
    onRetryTrack: () -> Unit
) {
    val palette = LocalAppPalette.current
    val track = state.currentTrack ?: return

    var mediaMode by remember { mutableStateOf(NowPlayingMediaMode.AUDIO) }
    var showSyncedLyrics by remember { mutableStateOf(false) }

    BackHandler(enabled = showSyncedLyrics) {
        showSyncedLyrics = false
    }

    val baseDurationMs = remember(state.durationMs, track.durationSeconds) {
        state.durationMs
            .coerceAtLeast(track.durationSeconds * 1000L)
            .coerceAtLeast(1000L)
    }
    val dragOffsetY = remember { Animatable(0f) }
    val sheetScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val sheetDragShape = remember { RoundedCornerShape(28.dp) }
    val bgBrush = remember(palette.ambientTop, palette.ambientMid) {
        Brush.verticalGradient(
            0.0f to palette.ambientTop,
            0.45f to palette.ambientMid,
            1.0f to Color(0xFF000000)
        )
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val dy = dragOffsetY.value.coerceAtLeast(0f)
                translationY = dy
                val dragScale = (1f - (dy / 4500f)).coerceIn(0.92f, 1f)
                scaleX = dragScale
                scaleY = dragScale
                if (dy > 4f) {
                    shape = sheetDragShape
                    clip = true
                }
            }
            .draggable(
                orientation = Orientation.Vertical,
                state = rememberDraggableState { delta ->
                    if (!showSyncedLyrics) {
                        sheetScope.launch {
                            dragOffsetY.snapTo((dragOffsetY.value + delta).coerceAtLeast(0f))
                        }
                    }
                },
                onDragStopped = { velocity ->
                    if (!showSyncedLyrics && (dragOffsetY.value > 250f || velocity > 1300f)) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        sheetScope.launch { dragOffsetY.snapTo(0f) }
                        onDismiss()
                    } else {
                        sheetScope.launch {
                            dragOffsetY.animateTo(
                                targetValue = 0f,
                                animationSpec = spring(
                                    dampingRatio = 0.74f,
                                    stiffness = Spring.StiffnessMediumLow
                                )
                            )
                        }
                    }
                }
            ),
        color = Color.Black,
        contentColor = palette.textPrimary
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(bgBrush)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // 1. Top Row: Chevron Dismiss | Audio/Video Pill Toggle | Overflow Menu
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .liquidGlassSurface(CircleShape, palette)
                            .springClickable(pressedScale = 0.90f, onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        ChevronDownIcon(modifier = Modifier.size(20.dp), tint = Color.White)
                    }

                    // Audio / Video Pill Switcher
                    Row(
                        modifier = Modifier
                            .liquidGlassSurface(RoundedCornerShape(50), palette)
                            .padding(3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MediaModePillSegment(
                            label = "Audio",
                            selected = mediaMode == NowPlayingMediaMode.AUDIO,
                            onClick = { mediaMode = NowPlayingMediaMode.AUDIO }
                        ) { tint ->
                            HeadphonesIcon(modifier = Modifier.size(15.dp), tint = tint)
                        }
                        MediaModePillSegment(
                            label = "Video",
                            selected = mediaMode == NowPlayingMediaMode.VIDEO,
                            onClick = {
                                mediaMode = NowPlayingMediaMode.VIDEO
                                showSyncedLyrics = false
                            }
                        ) { tint ->
                            VideoSquareIcon(modifier = Modifier.size(15.dp), tint = tint)
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color(0x1EFFFFFF))
                            .border(1.dp, Color(0x1AFFFFFF), CircleShape)
                            .clickable { onOpenOverflowMenu(track) },
                        contentAlignment = Alignment.Center
                    ) {
                        MoreVertIcon(modifier = Modifier.size(18.dp), tint = Color.White)
                    }
                }

                Spacer(modifier = Modifier.height(22.dp))

                // 2. Centerpiece Artwork <-> Interactive Synced Lyrics Morph Stage
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedContent(
                        targetState = Pair(showSyncedLyrics, mediaMode),
                        transitionSpec = {
                            fadeIn(animationSpec = tween(260)) togetherWith fadeOut(animationSpec = tween(200))
                        },
                        label = "centerStageMorph"
                    ) { (lyricsOpen, currentMediaMode) ->
                        if (lyricsOpen) {
                            InteractiveSyncedLyricsPanel(
                                track = track,
                                totalDurationMs = baseDurationMs,
                                onSeek = onSeek
                            )
                        } else if (currentMediaMode == NowPlayingMediaMode.VIDEO) {
                            VideoModeStageCard(
                                track = track,
                                streamSource = state.streamSource,
                                bitrate = state.streamBitrate,
                                isPlaying = state.isPlaying
                            )
                        } else {
                            AnimatedContent(
                                targetState = track.id,
                                transitionSpec = {
                                    (fadeIn(tween(220)) + scaleIn(initialScale = 0.94f, animationSpec = tween(220))) togetherWith
                                        (fadeOut(tween(160)) + scaleOut(targetScale = 1.03f, animationSpec = tween(160)))
                                },
                                label = "artworkSkipMorph"
                            ) { _ ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(0.88f)
                                        .aspectRatio(1f)
                                        .clip(RoundedCornerShape(22.dp))
                                        .border(1.dp, Color(0x1CFFFFFF), RoundedCornerShape(22.dp))
                                ) {
                                    TrackArtworkImage(
                                        url = track.resolvedThumbnailUrl,
                                        contentDescription = track.title,
                                        modifier = Modifier.fillMaxSize(),
                                        cornerRadius = 22.dp
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Optional inline playback recovery banner
                if (!state.errorMessage.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0x36FF5C73),
                        border = BorderStroke(1.dp, Color(0x55FF5C73))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = state.errorMessage,
                                color = Color.White,
                                fontSize = 12.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(palette.accent)
                                    .clickable(onClick = onRetryTrack)
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "Retry",
                                    color = palette.onAccent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                // 3. Track Title, Artist & Right-aligned Share + Favorite Pill Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = track.artist,
                            fontSize = 15.sp,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color(0x1EFFFFFF))
                                .border(1.dp, Color(0x1AFFFFFF), RoundedCornerShape(50))
                                .clickable { onShareTrack(track) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            ShareIcon(modifier = Modifier.size(18.dp), tint = Color.White)
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (isFavorite) palette.accentContainer else Color(0x1EFFFFFF)
                                )
                                .border(
                                    1.dp,
                                    if (isFavorite) palette.accent.copy(alpha = 0.6f) else Color(0x1AFFFFFF),
                                    RoundedCornerShape(50)
                                )
                                .clickable(onClick = onToggleFavorite)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            HeartIcon(
                                modifier = Modifier.size(19.dp),
                                tint = if (isFavorite) palette.accent else Color.White,
                                isFilled = isFavorite
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // 4. Interactive Seekbar & Timestamps (isolated from parent sheet recompositions)
                NowPlayingSeekBarSection(
                    trackKey = track.id,
                    stateDurationMs = state.durationMs,
                    trackDurationSeconds = track.durationSeconds,
                    onSeek = onSeek
                )

                Spacer(modifier = Modifier.height(14.dp))

                // 5. Expressive Hero Playback Controls (Squircle Prev | Large Pill Play/Pause | Squircle Next)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color(0x20FFFFFF))
                            .border(1.dp, Color(0x1CFFFFFF), RoundedCornerShape(18.dp))
                            .springClickable(pressedScale = 0.90f, onClick = onPrev),
                        contentAlignment = Alignment.Center
                    ) {
                        PrevIcon(modifier = Modifier.size(26.dp), tint = Color.White)
                    }

                    Spacer(modifier = Modifier.width(20.dp))

                    Box(
                        modifier = Modifier
                            .width(92.dp)
                            .height(64.dp)
                            .clip(RoundedCornerShape(32.dp))
                            .background(palette.accent)
                            .springClickable(pressedScale = 0.92f, onClick = onTogglePlay),
                        contentAlignment = Alignment.Center
                    ) {
                        if (state.isBuffering) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                color = palette.onAccent,
                                strokeWidth = 2.5.dp
                            )
                        } else if (state.isPlaying) {
                            PauseIcon(modifier = Modifier.size(30.dp), tint = palette.onAccent)
                        } else {
                            PlayIcon(modifier = Modifier.size(30.dp), tint = palette.onAccent)
                        }
                    }

                    Spacer(modifier = Modifier.width(20.dp))

                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color(0x20FFFFFF))
                            .border(1.dp, Color(0x1CFFFFFF), RoundedCornerShape(18.dp))
                            .springClickable(pressedScale = 0.90f, onClick = onNext),
                        contentAlignment = Alignment.Center
                    ) {
                        NextIcon(modifier = Modifier.size(26.dp), tint = Color.White)
                    }
                }

                Spacer(modifier = Modifier.height(22.dp))

                // 6. Bottom Utility Row: Equalizer | Start Radio | Shuffle | Lyrics | Repeat
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    UtilityControlIconButton(
                        active = MusicEqualizerController.selectedPresetName != "Flat",
                        onClick = onOpenEqualizer
                    ) { tint ->
                        EqualizerIcon(modifier = Modifier.size(21.dp), tint = tint)
                    }

                    UtilityControlIconButton(
                        active = state.isRadioActive,
                        onClick = onStartRadio
                    ) { tint ->
                        RadioIcon(modifier = Modifier.size(21.dp), tint = tint)
                    }

                    UtilityControlIconButton(
                        active = state.isShuffled,
                        onClick = onToggleShuffle
                    ) { tint ->
                        ShuffleIcon(
                            modifier = Modifier.size(21.dp),
                            tint = tint
                        )
                    }

                    UtilityControlIconButton(
                        active = showSyncedLyrics,
                        onClick = { showSyncedLyrics = !showSyncedLyrics }
                    ) { tint ->
                        LyricsIcon(modifier = Modifier.size(21.dp), tint = tint)
                    }

                    UtilityControlIconButton(
                        active = state.repeatMode != RepeatMode.OFF,
                        onClick = onCycleRepeat
                    ) { tint ->
                        RepeatIcon(
                            modifier = Modifier.size(21.dp),
                            tint = tint,
                            isOne = state.repeatMode == RepeatMode.ONE
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // 7. Compact In-App Volume Strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onToggleMute),
                        contentAlignment = Alignment.Center
                    ) {
                        VolumeIcon(
                            muted = state.isMuted,
                            modifier = Modifier.size(18.dp),
                            tint = if (state.isMuted) palette.textMuted else palette.textPrimary
                        )
                    }
                    Slider(
                        value = if (state.isMuted) 0f else state.volume,
                        onValueChange = { onVolumeChange(it) },
                        colors = SliderDefaults.colors(
                            thumbColor = palette.accent,
                            activeTrackColor = palette.accent,
                            inactiveTrackColor = Color(0x28FFFFFF)
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    val volPct = if (state.isMuted) 0 else (state.volume * 100f).toInt().coerceIn(0, 100)
                    Text(
                        text = "$volPct%",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textSecondary,
                        modifier = Modifier.width(36.dp)
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Up Next Queue Pill Footer
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0x18FFFFFF))
                        .border(1.dp, Color(0x16FFFFFF), RoundedCornerShape(50))
                        .clickable(onClick = onOpenQueue)
                        .padding(horizontal = 16.dp, vertical = 7.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        QueueMusicIcon(modifier = Modifier.size(15.dp), tint = palette.accent)
                        Spacer(modifier = Modifier.width(6.dp))
                        val nextCount = state.queue.size + state.suggestedTracks.size
                        Text(
                            text = "Queue ($nextCount)",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.textPrimary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NowPlayingSeekBarSection(
    trackKey: String,
    stateDurationMs: Long,
    trackDurationSeconds: Long,
    onSeek: (Long) -> Unit
) {
    val palette = LocalAppPalette.current
    var isScrubbing by remember(trackKey) { mutableStateOf(false) }
    var scrubFraction by remember(trackKey) { mutableFloatStateOf(0f) }

    val progressPair by MusicApplication.instance.playbackManager.progressState.collectAsState()
    val livePosMs = progressPair.first.coerceAtLeast(0L)
    val effectiveDurationMs = (progressPair.second.takeIf { it > 0L } ?: stateDurationMs)
        .coerceAtLeast(trackDurationSeconds * 1000L)
        .coerceAtLeast(1000L)
    val liveFraction = (livePosMs.toFloat() / effectiveDurationMs.toFloat()).coerceIn(0f, 1f)
    val smoothFraction = remember(trackKey) { Animatable(liveFraction) }
    LaunchedEffect(trackKey, liveFraction, isScrubbing) {
        if (!isScrubbing) {
            if (kotlin.math.abs(liveFraction - smoothFraction.value) > 0.12f) {
                smoothFraction.snapTo(liveFraction)
            } else {
                smoothFraction.animateTo(
                    targetValue = liveFraction,
                    animationSpec = tween(durationMillis = 250, easing = LinearEasing)
                )
            }
        }
    }
    val sliderFraction = if (isScrubbing) scrubFraction else smoothFraction.value

    Slider(
        value = sliderFraction.coerceIn(0f, 1f),
        onValueChange = { fraction ->
            isScrubbing = true
            scrubFraction = fraction
        },
        onValueChangeFinished = {
            val targetMs = (scrubFraction * effectiveDurationMs.toFloat()).toLong()
            onSeek(targetMs)
            isScrubbing = false
        },
        colors = SliderDefaults.colors(
            thumbColor = palette.accent,
            activeTrackColor = palette.accent,
            inactiveTrackColor = Color(0x33FFFFFF)
        ),
        modifier = Modifier.fillMaxWidth()
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        val displayedPosMs = if (isScrubbing) {
            (scrubFraction * effectiveDurationMs).toLong()
        } else {
            livePosMs
        }
        Text(
            text = formatDurationMs(displayedPosMs),
            fontSize = 12.sp,
            color = palette.textSecondary
        )
        Text(
            text = formatDurationMs(effectiveDurationMs),
            fontSize = 12.sp,
            color = palette.textSecondary
        )
    }
}

@Composable
private fun MediaModePillSegment(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit
) {
    val palette = LocalAppPalette.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) palette.accent else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val tint = if (selected) palette.onAccent else palette.textSecondary
        icon(tint)
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = tint
        )
    }
}

@Composable
private fun VideoModeStageCard(
    track: MusicTrack,
    streamSource: String?,
    bitrate: Int?,
    isPlaying: Boolean
) {
    val palette = LocalAppPalette.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = palette.surfaceCard,
        border = BorderStroke(1.dp, palette.borderSubtle)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
            ) {
                TrackArtworkImage(
                    url = track.resolvedThumbnailUrl,
                    contentDescription = track.title,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 20.dp
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Transparent,
                                1.0f to Color(0xC8000000)
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0x90000000))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (isPlaying) "AUDIO-VIDEO SYNC" else "VIDEO PAUSED",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.accent
                    )
                }
                val kbps = ((bitrate ?: 128000) / 1000).coerceAtLeast(64)
                Text(
                    text = "${streamSource ?: "Adaptive"} • $kbps kbps",
                    fontSize = 12.sp,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(14.dp)
                )
            }
        }
    }
}

@Composable
private fun InteractiveSyncedLyricsPanel(
    track: MusicTrack,
    totalDurationMs: Long,
    onSeek: (Long) -> Unit
) {
    val app = MusicApplication.instance
    val palette = LocalAppPalette.current
    val lyricsThemeId by app.lyricsThemeId.collectAsState()
    val lyricsTheme = remember(lyricsThemeId) { findLyricsThemeSpec(lyricsThemeId) }
    val lyricsLangId by app.lyricsLanguageId.collectAsState()
    val lyricsLang = remember(lyricsLangId) { LyricsLanguageMode.fromId(lyricsLangId) }

    var refreshTrigger by remember(track.id) { mutableStateOf(0) }
    var isLoading by remember(track.id) { mutableStateOf(true) }
    var lyricsResult by remember(track.id) { mutableStateOf<LyricsResult?>(null) }

    LaunchedEffect(track.id, track.artist, lyricsLangId, refreshTrigger) {
        isLoading = true
        lyricsResult = LyricsRepository.fetchLyrics(
            track = track,
            totalDurationMs = totalDurationMs,
            languageMode = lyricsLang,
            forceRefresh = refreshTrigger > 0
        )
        isLoading = false
    }

    val lines = remember(lyricsResult, totalDurationMs) {
        val res = lyricsResult ?: return@remember emptyList()
        if (res.isTimeSynced) {
            res.syncedLines
        } else if (res.plainLines.isNotEmpty()) {
            LyricsRepository.timePlainLines(res.plainLines, totalDurationMs)
        } else {
            res.syncedLines
        }
    }

    var activeIdx by remember(track.id, lines) { mutableIntStateOf(-1) }
    LaunchedEffect(track.id, lines) {
        if (lines.isEmpty()) {
            activeIdx = -1
            return@LaunchedEffect
        }
        app.playbackManager.progressState.collect { (posMs, _) ->
            val nextIdx = lines.indexOfLast { posMs >= it.timestampMs }
            if (nextIdx != activeIdx) {
                activeIdx = nextIdx
            }
        }
    }
    val listState = rememberLazyListState()

    LaunchedEffect(activeIdx, lines.size) {
        if (lines.isNotEmpty() && activeIdx >= 0) {
            listState.animateScrollToItem((activeIdx - 2).coerceAtLeast(0))
        }
    }

    val panelShape = RoundedCornerShape(24.dp)
    val panelBorder = if (lyricsTheme.isGlassRim) {
        BorderStroke(
            1.dp,
            Brush.verticalGradient(
                listOf(
                    lyricsTheme.borderColor(palette),
                    Color(0x18FFFFFF),
                    lyricsTheme.borderColor(palette).copy(alpha = 0.55f)
                )
            )
        )
    } else {
        BorderStroke(1.dp, lyricsTheme.borderColor(palette))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(panelShape)
            .background(
                Brush.verticalGradient(lyricsTheme.containerBrushColors(palette)),
                shape = panelShape
            )
            .border(panelBorder, panelShape)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar: Provider status + Lyrics theme selector pills
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val res = lyricsResult
                    val headerHint = when {
                        isLoading && lines.isEmpty() -> "Searching lyrics..."
                        res?.isTimeSynced == true -> "${res.provider} • Synced"
                        res != null && res.found -> "${res.provider} • Auto-timed"
                        else -> "Lyrics"
                    }
                    Text(
                        text = headerHint,
                        fontSize = 11.sp,
                        color = lyricsTheme.timestampActiveColor(palette),
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "Refresh",
                        fontSize = 11.sp,
                        color = palette.textSecondary,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color(0x1FFFFFFF))
                            .clickable { refreshTrigger++ }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }

                // Language Mode Selector: Original / Hinglish / Hindi / English
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(LyricsLanguageMode.values().toList(), key = { it.id }) { langOption ->
                        val isSelected = langOption.id == lyricsLang.id
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (isSelected) {
                                lyricsTheme.activePillColor(palette)
                            } else {
                                Color.White.copy(alpha = 0.08f)
                            },
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (isSelected) {
                                    palette.accent
                                } else {
                                    Color.White.copy(alpha = 0.14f)
                                }
                            ),
                            modifier = Modifier.clickable {
                                app.setLyricsLanguageId(langOption.id)
                            }
                        ) {
                            Text(
                                text = langOption.label,
                                fontSize = 11.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) Color.White else Color.White.copy(alpha = 0.74f),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(LyricsThemes, key = { it.id }) { themeOption ->
                        val selected = themeOption.id == lyricsTheme.id
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (selected) palette.accentContainer else Color(0x18FFFFFF)
                                )
                                .border(
                                    1.dp,
                                    if (selected) palette.accent.copy(alpha = 0.7f) else Color(0x28FFFFFF),
                                    CircleShape
                                )
                                .clickable { app.setLyricsTheme(themeOption.id) }
                                .padding(horizontal = 12.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = themeOption.label,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) palette.accent else palette.textSecondary
                            )
                        }
                    }
                }
            }

            HorizontalDivider(thickness = 1.dp, color = Color(0x18FFFFFF))

            when {
                isLoading && lines.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(28.dp),
                                color = palette.accent,
                                strokeWidth = 2.5.dp
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "Searching synced lyrics...",
                                fontSize = 13.sp,
                                color = palette.textSecondary
                            )
                        }
                    }
                }
                lines.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "No lyrics found for this track",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Checked LRCLIB synced database & Lyrics.ovh",
                                fontSize = 12.sp,
                                color = palette.textMuted
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            Surface(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { refreshTrigger++ },
                                shape = CircleShape,
                                color = palette.accentContainer,
                                border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.35f))
                            ) {
                                Text(
                                    text = "Retry Search",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.accent,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
                else -> {
                    val res = lyricsResult
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        itemsIndexed(
            items = lines,
            key = { index, lyricLine -> "${index}_${lyricLine.timestampMs}" },
            contentType = { _, _ -> "lyric_line" }
        ) { index, lyricLine ->
                            val isCurrent = index == activeIdx
                            val distance = if (activeIdx < 0) index + 1 else kotlin.math.abs(index - activeIdx)
                            val targetAlpha = when {
                                isCurrent -> 1f
                                distance == 1 -> 0.58f
                                else -> lyricsTheme.inactiveOpacityFar
                            }
                            val animAlpha by animateFloatAsState(
                                targetValue = targetAlpha,
                                animationSpec = tween(durationMillis = 220),
                                label = "lyricAlpha"
                            )
                            val animScale by animateFloatAsState(
                                targetValue = if (isCurrent) 1.0f else 0.95f,
                                animationSpec = spring(
                                    dampingRatio = 0.78f,
                                    stiffness = Spring.StiffnessMediumLow
                                ),
                                label = "lyricScale"
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer {
                                        alpha = animAlpha
                                        scaleX = animScale
                                        scaleY = animScale
                                        transformOrigin = TransformOrigin(0f, 0.5f)
                                    }
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        if (isCurrent) lyricsTheme.activePillColor(palette)
                                        else Color.Transparent
                                    )
                                    .clickable { onSeek(lyricLine.timestampMs) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = lyricLine.text,
                                        fontSize = if (isCurrent) lyricsTheme.activeTextSizeSp.sp else 16.sp,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                        fontFamily = lyricsTheme.fontFamily,
                                        color = lyricsTheme.activeTextColor(palette),
                                        lineHeight = if (isCurrent) (lyricsTheme.activeTextSizeSp + 7).sp else 22.sp
                                    )
                                }
                                if (res?.isTimeSynced == true || lyricLine.timestampMs > 0L) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = formatDurationMs(lyricLine.timestampMs),
                                        fontSize = 11.sp,
                                        color = if (isCurrent) {
                                            lyricsTheme.timestampActiveColor(palette)
                                        } else {
                                            palette.textMuted
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UtilityControlIconButton(
    active: Boolean,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit
) {
    val palette = LocalAppPalette.current
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) palette.accentContainer else Color(0x16FFFFFF))
            .border(
                1.dp,
                if (active) palette.accent.copy(alpha = 0.45f) else Color(0x12FFFFFF),
                RoundedCornerShape(14.dp)
            )
            .springClickable(pressedScale = 0.88f, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        icon(if (active) palette.accent else Color.White.copy(alpha = 0.85f))
    }
}

fun formatDurationMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "%d:%02d".format(mins, secs)
}
