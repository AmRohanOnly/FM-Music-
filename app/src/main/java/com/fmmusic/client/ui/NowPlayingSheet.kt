package com.fmmusic.client.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import com.fmmusic.client.MusicApplication
import com.fmmusic.client.network.LyricsLanguageMode
import com.fmmusic.client.network.LyricsRepository
import com.fmmusic.client.network.LyricsResult
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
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
    @Suppress("UNUSED_PARAMETER") onStartRadio: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onToggleMute: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenSleepTimer: () -> Unit = {},
    onToggleFavorite: () -> Unit,
    onShareTrack: (MusicTrack) -> Unit,
    onOpenOverflowMenu: (MusicTrack) -> Unit,
    onOpenArtist: ((String) -> Unit)? = null,
    onRetryTrack: () -> Unit,
    playerType: String = "MODERN",
    playerBgStyle: String = "LIQUID",
    thumbnailStyle: String = "FULLSCREEN",
    sliderStyle: String = "SQUIGGLY",
    sliderThickness: Float = 4f,
    lyricsAnimStyle: String = "APPLE",
    playerActionsAtBottom: Boolean = true
) {
    val palette = LocalDynamicPalette.current
    val track = state.currentTrack ?: return
    val app = MusicApplication.instance
    val artworkStyle by app.artworkStyle.collectAsState()
    val appHaptics = LocalAppHaptics.current

    val normalizedPlayerType = remember(playerType) { playerType.trim().uppercase() }
    val normalizedBgStyle = remember(playerBgStyle) { playerBgStyle.trim().uppercase() }
    val normalizedThumbStyle = remember(thumbnailStyle) { thumbnailStyle.trim().uppercase() }
    val isFullscreenThumb = normalizedThumbStyle == "FULLSCREEN"
    val isClassicPlayer = normalizedPlayerType == "CLASSIC"
    val isVintagePlayer = normalizedPlayerType == "VINTAGE"

    var mediaMode by remember { mutableStateOf(NowPlayingMediaMode.AUDIO) }
    var showSyncedLyrics by remember { mutableStateOf(false) }

    var currentArtworkBitmap by remember {
        mutableStateOf<Bitmap?>(
            ArtworkPaletteCache.getCached(track.resolvedThumbnailUrl, minDimPx = 512)?.androidBitmap
        )
    }
    var previousArtworkBitmap by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(track.resolvedThumbnailUrl) {
        val url = track.resolvedThumbnailUrl
        if (url.isBlank()) {
            previousArtworkBitmap = currentArtworkBitmap
            currentArtworkBitmap = null
            return@LaunchedEffect
        }
        val cached = ArtworkPaletteCache.getCached(url, minDimPx = 512)?.androidBitmap
        if (cached != null) {
            if (cached !== currentArtworkBitmap) {
                previousArtworkBitmap = currentArtworkBitmap
                currentArtworkBitmap = cached
            }
            return@LaunchedEffect
        }
        val loaded = ArtworkPaletteCache.loadOrFetch(
            url = url,
            extractPalette = false,
            maxDimPx = 512
        )?.androidBitmap
        if (loaded != null && loaded !== currentArtworkBitmap) {
            previousArtworkBitmap = currentArtworkBitmap
            currentArtworkBitmap = loaded
        }
    }

    val liquidFallbackColors = remember(palette.ambientTop, palette.ambientMid, palette.accent, palette.background) {
        listOf(palette.ambientTop, palette.ambientMid, palette.accent, palette.background)
    }

    BackHandler(enabled = true) {
        if (showSyncedLyrics) {
            showSyncedLyrics = false
        } else {
            onDismiss()
        }
    }

    val baseDurationMs = remember(state.durationMs, track.durationSeconds) {
        state.durationMs
            .coerceAtLeast(track.durationSeconds * 1000L)
            .coerceAtLeast(1000L)
    }
    val dragOffsetY = remember { Animatable(0f) }
    val sheetScope = rememberCoroutineScope()
    val sheetDragShape = remember { RoundedCornerShape(20.dp) }
    val bgBrush = remember(palette.ambientTop, palette.ambientMid, palette.background) {
        Brush.verticalGradient(
            0.0f to palette.ambientTop,
            0.48f to palette.ambientMid,
            1.0f to palette.background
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
                        appHaptics.perform(HapticEvent.DRAG_SNAP)
                        onDismiss()
                    } else {
                        sheetScope.launch {
                            dragOffsetY.animateTo(
                                targetValue = 0f,
                                animationSpec = FmSnappySpringFloat
                            )
                        }
                    }
                }
            ),
        color = palette.background,
        contentColor = palette.textPrimary
    ) {
        val isIosGlass = palette.isLiquidGlass
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.background)
        ) {
            // Background Layer: preserve iOS Liquid Glass when explicitly selected;
            // otherwise honor playerBgStyle + thumbnailStyle.
            if (isIosGlass && mediaMode == NowPlayingMediaMode.AUDIO) {
                Crossfade(
                    targetState = track.resolvedThumbnailUrl,
                    animationSpec = tween(260),
                    label = "fullBleedArtwork"
                ) { thumbUrl ->
                    TrackArtworkImage(
                        url = thumbUrl,
                        contentDescription = track.title,
                        modifier = Modifier.fillMaxSize(),
                        cornerRadius = 0.dp,
                        showBorder = false,
                        preferredMaxDimPx = 960
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to (if (palette.isLight) Color(0x55FFFFFF) else Color(0x66000000)),
                                0.35f to Color.Transparent,
                                0.72f to (if (palette.isLight) Color(0x40FFFFFF) else Color(0x55000000)),
                                1.0f to (if (palette.isLight) Color(0x88FFFFFF) else Color(0xB8000000))
                            )
                        )
                )
            } else if (!isIosGlass) {
                val useMirrorBleed = normalizedBgStyle == "BLURRED_ARTWORK" ||
                    (isFullscreenThumb && mediaMode == NowPlayingMediaMode.AUDIO)
                when {
                    useMirrorBleed -> {
                        ArtworkMirrorBleedBackground(
                            bitmap = currentArtworkBitmap,
                            fallbackColor = palette.background,
                            seamFraction = 0.56f,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        0.0f to Color(0x36000000),
                                        0.28f to Color.Transparent,
                                        0.56f to palette.background.copy(alpha = 0.42f),
                                        0.78f to palette.background.copy(alpha = 0.80f),
                                        1.0f to palette.background.copy(alpha = 0.94f)
                                    )
                                )
                        )
                        if (normalizedBgStyle == "LIQUID") {
                            SubtleFilmGrainOverlay(modifier = Modifier.fillMaxSize())
                        }
                    }
                    normalizedBgStyle == "LIQUID" -> {
                        MetrolistLiquidBackground(
                            currentBitmap = currentArtworkBitmap,
                            previousBitmap = previousArtworkBitmap,
                            fallbackColors = liquidFallbackColors,
                            modifier = Modifier.fillMaxSize(),
                            isPlaying = state.isPlaying
                        )
                        SubtleFilmGrainOverlay(modifier = Modifier.fillMaxSize())
                    }
                    normalizedBgStyle == "ANIMATED_GRADIENT" -> {
                        val gradTransition = rememberInfiniteTransition(label = "animatedPlayerBg")
                        val shift by gradTransition.animateFloat(
                            initialValue = 0f,
                            targetValue = (2.0 * kotlin.math.PI).toFloat(),
                            animationSpec = infiniteRepeatable(
                                animation = tween(durationMillis = 12_000, easing = LinearEasing),
                                repeatMode = androidx.compose.animation.core.RepeatMode.Restart
                            ),
                            label = "animatedPlayerBgShift"
                        )
                        val sinS = kotlin.math.sin(shift.toDouble()).toFloat()
                        val cosS = kotlin.math.cos(shift.toDouble()).toFloat()
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.linearGradient(
                                        colors = listOf(
                                            palette.ambientTop,
                                            palette.ambientMid,
                                            palette.background
                                        ),
                                        start = Offset(x = 300f + sinS * 280f, y = 0f),
                                        end = Offset(x = 400f + cosS * 280f, y = 1800f)
                                    )
                                )
                        )
                        SubtleFilmGrainOverlay(modifier = Modifier.fillMaxSize(), alpha = 0.02f)
                    }
                    normalizedBgStyle == "GRADIENT" -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(bgBrush)
                        )
                    }
                    normalizedBgStyle == "SOLID" -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(palette.background)
                        )
                    }
                    else -> {
                        MetrolistLiquidBackground(
                            currentBitmap = currentArtworkBitmap,
                            previousBitmap = previousArtworkBitmap,
                            fallbackColors = liquidFallbackColors,
                            modifier = Modifier.fillMaxSize(),
                            isPlaying = state.isPlaying
                        )
                        SubtleFilmGrainOverlay(modifier = Modifier.fillMaxSize())
                    }
                }
            }

            if (isIosGlass && mediaMode == NowPlayingMediaMode.AUDIO) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding(),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    // Minimal top controls over full-bleed artwork (Mockup 8)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .springClickable(pressedScale = 0.94f, onClick = onDismiss),
                            contentAlignment = Alignment.Center
                        ) {
                            ChevronDownIcon(modifier = Modifier.size(24.dp), tint = palette.textPrimary)
                        }
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .springClickable(pressedScale = 0.94f) { onOpenOverflowMenu(track) },
                            contentAlignment = Alignment.Center
                        ) {
                            MoreVertIcon(modifier = Modifier.size(22.dp), tint = palette.textPrimary)
                        }
                    }

                    // Curved floating iOS Liquid Glass player card anchored at the bottom (Mockup 8)
                    val glassCardShape = RoundedCornerShape(32.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .iosGlassSurface(glassCardShape, palette, elevated = true)
                            .padding(horizontal = 20.dp, vertical = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (!state.errorMessage.isNullOrBlank()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0x40FF5C73))
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = state.errorMessage,
                                    color = palette.textPrimary,
                                    fontSize = 12.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(palette.accent)
                                        .clickable(onClick = onRetryTrack)
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text("Retry", color = palette.onAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = track.artist,
                                    fontSize = 15.sp,
                                    color = palette.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = if (onOpenArtist != null && track.artist.isNotBlank()) {
                                        Modifier.clickable { onOpenArtist(track.artist) }
                                    } else {
                                        Modifier
                                    }
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .iosGlassSurface(CircleShape, palette, elevated = false)
                                    .springClickable(pressedScale = 0.94f, onClick = onToggleFavorite),
                                contentAlignment = Alignment.Center
                            ) {
                                HeartIcon(
                                    modifier = Modifier.size(21.dp),
                                    tint = if (isFavorite) palette.accent else palette.textPrimary,
                                    isFilled = isFavorite
                                )
                            }
                        }

                        NowPlayingSeekBarSection(
                            trackKey = track.id,
                            stateDurationMs = state.durationMs,
                            trackDurationSeconds = track.durationSeconds,
                            isPlaying = state.isPlaying,
                            sliderStyle = sliderStyle,
                            sliderThickness = sliderThickness,
                            onSeek = onSeek
                        )

                        // Hero Glass Transport Row: Shuffle | Prev | Glass Squircle Play/Pause | Next | Repeat
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .iosGlassSurface(CircleShape, palette, elevated = false)
                                    .springClickable(pressedScale = 0.94f, haptic = false) {
                                        appHaptics.perform(if (state.isShuffled) HapticEvent.TOGGLE_OFF else HapticEvent.TOGGLE_ON)
                                        onToggleShuffle()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                ShuffleIcon(
                                    modifier = Modifier.size(20.dp),
                                    tint = if (state.isShuffled) palette.accent else palette.textPrimary
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .springClickable(pressedScale = 0.94f, haptic = false) {
                                        appHaptics.perform(HapticEvent.PRESS)
                                        onPrev()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                PrevIcon(modifier = Modifier.size(28.dp), tint = palette.textPrimary)
                            }
                            Box(
                                modifier = Modifier
                                    .width(78.dp)
                                    .height(64.dp)
                                    .iosGlassSurface(RoundedCornerShape(24.dp), palette, elevated = true)
                                    .springClickable(pressedScale = 0.94f, haptic = false) {
                                        appHaptics.perform(HapticEvent.PRESS)
                                        onTogglePlay()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (state.isBuffering) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(24.dp),
                                        color = palette.textPrimary,
                                        strokeWidth = 2.5.dp
                                    )
                                } else if (state.isPlaying) {
                                    PauseIcon(modifier = Modifier.size(30.dp), tint = palette.textPrimary)
                                } else {
                                    PlayIcon(modifier = Modifier.size(30.dp), tint = palette.textPrimary)
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .springClickable(pressedScale = 0.94f, haptic = false) {
                                        appHaptics.perform(HapticEvent.PRESS)
                                        onNext()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                NextIcon(modifier = Modifier.size(28.dp), tint = palette.textPrimary)
                            }
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .iosGlassSurface(CircleShape, palette, elevated = false)
                                    .springClickable(pressedScale = 0.94f, haptic = false) {
                                        appHaptics.perform(HapticEvent.SEGMENT_TICK)
                                        onCycleRepeat()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                RepeatIcon(
                                    modifier = Modifier.size(20.dp),
                                    tint = if (state.repeatMode != RepeatMode.OFF) palette.accent else palette.textPrimary,
                                    isOne = state.repeatMode == RepeatMode.ONE
                                )
                            }
                        }

                        // Compact utility row inside glass card (Timer | EQ | Visuals | Lyrics | Queue | Share)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            UtilityControlIconButton(
                                active = state.sleepTimerMinutesRemaining != null || state.sleepAtEndOfTrack,
                                onClick = onOpenSleepTimer
                            ) { tint ->
                                TimerIcon(modifier = Modifier.size(19.dp), tint = tint)
                            }
                            UtilityControlIconButton(
                                active = MusicEqualizerController.selectedPresetName != "Flat",
                                onClick = onOpenEqualizer
                            ) { tint ->
                                EqualizerIcon(modifier = Modifier.size(19.dp), tint = tint)
                            }
                            UtilityControlIconButton(
                                active = showSyncedLyrics,
                                onClick = { showSyncedLyrics = true }
                            ) { tint ->
                                LyricsIcon(modifier = Modifier.size(19.dp), tint = tint)
                            }
                            UtilityControlIconButton(
                                active = false,
                                onClick = onOpenQueue
                            ) { tint ->
                                QueueMusicIcon(modifier = Modifier.size(19.dp), tint = tint)
                            }
                            UtilityControlIconButton(
                                active = false,
                                onClick = { onShareTrack(track) }
                            ) { tint ->
                                ShareIcon(modifier = Modifier.size(18.dp), tint = tint)
                            }
                        }
                    }
                }
            } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Top swipe-down pill cue
                Box(
                    modifier = Modifier
                        .width(38.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.28f))
                )
                Spacer(modifier = Modifier.height(10.dp))

                // 1. Top Row: minimal drag handle when actions are at bottom, else classic top action bar
                if (!playerActionsAtBottom) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .springClickable(pressedScale = 0.96f, haptic = false) {
                                    appHaptics.perform(HapticEvent.PRESS)
                                    onDismiss()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            ChevronDownIcon(modifier = Modifier.size(22.dp), tint = palette.textPrimary)
                        }

                        // Audio / Visuals Tonal Switcher
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color(0x18FFFFFF))
                                .border(1.dp, Color(0x12FFFFFF), RoundedCornerShape(50))
                                .padding(3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MediaModePillSegment(
                                label = "Audio",
                                selected = mediaMode == NowPlayingMediaMode.AUDIO,
                                onClick = {
                                    appHaptics.perform(HapticEvent.SEGMENT_TICK)
                                    mediaMode = NowPlayingMediaMode.AUDIO
                                }
                            ) { tint ->
                                HeadphonesIcon(modifier = Modifier.size(15.dp), tint = tint)
                            }
                            MediaModePillSegment(
                                label = "Visuals",
                                selected = mediaMode == NowPlayingMediaMode.VIDEO,
                                onClick = {
                                    appHaptics.perform(HapticEvent.SEGMENT_TICK)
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
                                .springClickable(pressedScale = 0.96f, haptic = false) {
                                    appHaptics.perform(HapticEvent.PRESS)
                                    onOpenOverflowMenu(track)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            MoreVertIcon(modifier = Modifier.size(20.dp), tint = palette.textPrimary)
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                } else {
                    Spacer(modifier = Modifier.height(6.dp))
                }

                // 2. Centerpiece Artwork <-> Video Stage (Lyrics opens full-screen when user taps Lyrics)
                var artSwipeX by remember { mutableFloatStateOf(0f) }
                var artWidthPx by remember { mutableFloatStateOf(1f) }
                var seekHintText by remember { mutableStateOf<String?>(null) }
                LaunchedEffect(seekHintText) {
                    if (seekHintText != null) {
                        delay(750L)
                        seekHintText = null
                    }
                }
                val vinylRotation = remember { Animatable(0f) }
                LaunchedEffect(artworkStyle, state.isPlaying, isFullscreenThumb) {
                    while (!isFullscreenThumb && artworkStyle == "VINYL" && state.isPlaying) {
                        vinylRotation.animateTo(
                            targetValue = vinylRotation.value + 360f,
                            animationSpec = tween(durationMillis = 12_000, easing = LinearEasing)
                        )
                        vinylRotation.snapTo(vinylRotation.value % 360f)
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clipToBounds()
                        .onSizeChanged { artWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                        .pointerInput(track.id) {
                            detectTapGestures(
                                onDoubleTap = { tapOffset ->
                                    val deltaMs = if (tapOffset.x < artWidthPx * 0.5f) -10_000L else 10_000L
                                    val curPos = app.playbackManager.progressState.value.first
                                    val nextPos = (curPos + deltaMs).coerceIn(0L, baseDurationMs)
                                    onSeek(nextPos)
                                    seekHintText = if (deltaMs < 0) "-10s" else "+10s"
                                    appHaptics.perform(HapticEvent.SEGMENT_TICK)
                                }
                            )
                        }
                        .draggable(
                            orientation = Orientation.Horizontal,
                            state = rememberDraggableState { delta ->
                                artSwipeX += delta
                            },
                            onDragStopped = { velocity ->
                                val swipedNext = artSwipeX < -95f || velocity < -900f
                                val swipedPrev = artSwipeX > 95f || velocity > 900f
                                artSwipeX = 0f
                                if (swipedNext) {
                                    appHaptics.perform(HapticEvent.DRAG_SNAP)
                                    onNext()
                                } else if (swipedPrev) {
                                    appHaptics.perform(HapticEvent.DRAG_SNAP)
                                    onPrev()
                                }
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedContent(
                        targetState = mediaMode,
                        transitionSpec = {
                            fadeIn(animationSpec = tween(220)) togetherWith fadeOut(animationSpec = tween(180))
                        },
                        label = "centerStageMorph"
                    ) { currentMediaMode ->
                        if (currentMediaMode == NowPlayingMediaMode.VIDEO) {
                            VideoModeStageCard(
                                track = track,
                                streamSource = state.streamSource,
                                streamMimeType = state.streamMimeType,
                                bitrate = state.streamBitrate,
                                isPlaying = state.isPlaying
                            )
                        } else if (isFullscreenThumb) {
                            // Full-bleed edge-to-edge artwork is drawn behind via ArtworkMirrorBleedBackground
                            Spacer(modifier = Modifier.fillMaxSize())
                        } else {
                            Crossfade(
                                targetState = track.resolvedThumbnailUrl,
                                animationSpec = tween(durationMillis = 180),
                                label = "artworkCrossfade"
                            ) { thumbUrl ->
                                val isVinyl = artworkStyle == "VINYL"
                                val compactCorner = when {
                                    isClassicPlayer -> 16.dp
                                    isVintagePlayer -> 8.dp
                                    else -> 22.dp
                                }
                                val artShape = if (isVinyl) CircleShape else MorphSafeRoundedCornerShape(compactCorner)
                                BoxWithConstraints(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    val side = minOf(maxWidth * 0.90f, maxHeight * 0.94f).coerceAtLeast(112.dp)
                                    Box(
                                        modifier = Modifier
                                            .size(side)
                                            .graphicsLayer {
                                                translationX = (artSwipeX * 0.35f).coerceIn(-80f, 80f)
                                                if (isVinyl) rotationZ = vinylRotation.value
                                            }
                                            .then(
                                                if (isVintagePlayer && !isVinyl) {
                                                    Modifier
                                                        .clip(MorphSafeRoundedCornerShape(12.dp))
                                                        .background(palette.surfaceCard.copy(alpha = 0.7f))
                                                        .border(1.dp, palette.borderSubtle, MorphSafeRoundedCornerShape(12.dp))
                                                        .padding(6.dp)
                                                } else {
                                                    Modifier
                                                }
                                            )
                                            .clip(artShape)
                                            .border(
                                                width = if (isVinyl) 2.dp else 1.dp,
                                                color = if (isVinyl) Color(0x28FFFFFF) else Color(0x18FFFFFF),
                                                shape = artShape
                                            )
                                    ) {
                                        TrackArtworkImage(
                                            url = thumbUrl,
                                            contentDescription = track.title,
                                            modifier = Modifier.fillMaxSize(),
                                            cornerRadius = if (isVinyl) 300.dp else compactCorner,
                                            showBorder = false,
                                            preferredMaxDimPx = 720
                                        )
                                        if (isVinyl) {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.Center)
                                                    .size(54.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(0xD80A0A0C))
                                                    .border(2.dp, Color(0x44FFFFFF), CircleShape),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(14.dp)
                                                        .clip(CircleShape)
                                                        .background(Color(0xFFF5F5F7))
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    seekHintText?.let { hint ->
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .clip(CircleShape)
                                .background(Color(0xB8000000))
                                .border(1.dp, palette.accent.copy(alpha = 0.6f), CircleShape)
                                .padding(horizontal = 18.dp, vertical = 9.dp)
                        ) {
                            Text(
                                text = hint,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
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

                // Lower deck wrapper (crisp rounded-square deck framing in VINTAGE mode)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isVintagePlayer) {
                                Modifier
                                    .clip(MorphSafeRoundedCornerShape(14.dp))
                                    .background(palette.surfaceCard.copy(alpha = 0.56f))
                                    .border(1.dp, palette.borderSubtle, MorphSafeRoundedCornerShape(14.dp))
                                    .padding(horizontal = 14.dp, vertical = 14.dp)
                            } else {
                                Modifier
                            }
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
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
                            overflow = TextOverflow.Ellipsis,
                            modifier = if (onOpenArtist != null && track.artist.isNotBlank()) {
                                Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onOpenArtist(track.artist) }
                                    .padding(vertical = 2.dp)
                            } else {
                                Modifier
                            }
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .springClickable(pressedScale = 0.96f, haptic = false) {
                                    appHaptics.perform(HapticEvent.PRESS)
                                    onShareTrack(track)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            ShareIcon(modifier = Modifier.size(20.dp), tint = palette.textPrimary)
                        }
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .springClickable(pressedScale = 0.96f, haptic = false) {
                                    appHaptics.perform(if (isFavorite) HapticEvent.TOGGLE_OFF else HapticEvent.TOGGLE_ON)
                                    onToggleFavorite()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            HeartIcon(
                                modifier = Modifier.size(21.dp),
                                tint = if (isFavorite) palette.accent else palette.textPrimary,
                                isFilled = isFavorite
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // 4. Interactive Seekbar & Timestamps (ExpressivePlaybackSlider, isolated from parent recompositions)
                NowPlayingSeekBarSection(
                    trackKey = track.id,
                    stateDurationMs = state.durationMs,
                    trackDurationSeconds = track.durationSeconds,
                    isPlaying = state.isPlaying,
                    sliderStyle = sliderStyle,
                    sliderThickness = sliderThickness,
                    onSeek = onSeek
                )

                Spacer(modifier = Modifier.height(16.dp))

                // 5. Main Playback Row styled by playerType (MODERN morphing squircle / CLASSIC circle / VINTAGE rounded square)
                val modernPlayCorner by animateDpAsState(
                    targetValue = if (state.isPlaying) 20.dp else 36.dp,
                    animationSpec = tween(durationMillis = 220),
                    label = "modernPlayCornerMorph"
                )
                val playShape = when {
                    isClassicPlayer -> CircleShape
                    isVintagePlayer -> MorphSafeRoundedCornerShape(10.dp)
                    else -> MorphSafeRoundedCornerShape(modernPlayCorner)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (isClassicPlayer) {
                        Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally)
                    } else {
                        Arrangement.SpaceBetween
                    },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TransportToggleIconButton(
                        active = state.isShuffled,
                        onClick = {
                            appHaptics.perform(if (state.isShuffled) HapticEvent.TOGGLE_OFF else HapticEvent.TOGGLE_ON)
                            onToggleShuffle()
                        }
                    ) { tint ->
                        ShuffleIcon(modifier = Modifier.size(22.dp), tint = tint)
                    }

                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(if (isVintagePlayer) RoundedCornerShape(10.dp) else CircleShape)
                            .then(
                                if (isVintagePlayer) {
                                    Modifier.border(1.dp, palette.borderSubtle, RoundedCornerShape(10.dp))
                                } else {
                                    Modifier
                                }
                            )
                            .springClickable(pressedScale = 0.94f, haptic = false) {
                                appHaptics.perform(HapticEvent.PRESS)
                                onPrev()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        PrevIcon(modifier = Modifier.size(30.dp), tint = palette.textPrimary)
                    }

                    Box(
                        modifier = Modifier
                            .then(
                                when {
                                    isClassicPlayer -> Modifier.size(68.dp)
                                    isVintagePlayer -> Modifier.width(82.dp).height(60.dp)
                                    else -> Modifier.size(72.dp)
                                }
                            )
                            .clip(playShape)
                            .background(palette.accent)
                            .then(
                                if (isVintagePlayer) {
                                    Modifier.border(1.dp, Color.White.copy(alpha = 0.2f), playShape)
                                } else {
                                    Modifier
                                }
                            )
                            .springClickable(pressedScale = 0.94f, haptic = false) {
                                appHaptics.perform(HapticEvent.PRESS)
                                onTogglePlay()
                            },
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

                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(if (isVintagePlayer) RoundedCornerShape(10.dp) else CircleShape)
                            .then(
                                if (isVintagePlayer) {
                                    Modifier.border(1.dp, palette.borderSubtle, RoundedCornerShape(10.dp))
                                } else {
                                    Modifier
                                }
                            )
                            .springClickable(pressedScale = 0.94f, haptic = false) {
                                appHaptics.perform(HapticEvent.PRESS)
                                onNext()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        NextIcon(modifier = Modifier.size(30.dp), tint = palette.textPrimary)
                    }

                    TransportToggleIconButton(
                        active = state.repeatMode != RepeatMode.OFF,
                        onClick = {
                            appHaptics.perform(HapticEvent.SEGMENT_TICK)
                            onCycleRepeat()
                        }
                    ) { tint ->
                        RepeatIcon(
                            modifier = Modifier.size(22.dp),
                            tint = tint,
                            isOne = state.repeatMode == RepeatMode.ONE
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // 6. Compact In-App Volume Strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .springClickable(pressedScale = 0.96f, haptic = false) {
                                appHaptics.perform(if (state.isMuted) HapticEvent.TOGGLE_ON else HapticEvent.TOGGLE_OFF)
                                onToggleMute()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        VolumeIcon(
                            muted = state.isMuted,
                            modifier = Modifier.size(18.dp),
                            tint = if (state.isMuted) palette.textMuted else palette.textSecondary
                        )
                    }
                    Slider(
                        value = if (state.isMuted) 0f else state.volume,
                        onValueChange = { onVolumeChange(it) },
                        colors = SliderDefaults.colors(
                            thumbColor = palette.accent,
                            activeTrackColor = palette.accent,
                            inactiveTrackColor = Color(0x24FFFFFF)
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    val volPct = if (state.isMuted) 0 else (state.volume * 100f).toInt().coerceIn(0, 100)
                    Text(
                        text = "$volPct%",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textSecondary,
                        style = FmTabularNumberStyle,
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(36.dp)
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                // 7. Bottom Utility Row (keeps actions in thumb reach when playerActionsAtBottom = true)
                val queueIds = remember(state.queue) {
                    state.queue.mapTo(mutableSetOf()) { it.id }
                }
                val nextCount = state.queue.size + state.suggestedTracks.count { it.id !in queueIds }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (playerActionsAtBottom) {
                        UtilityControlIconButton(
                            active = false,
                            compact = true,
                            onClick = {
                                appHaptics.perform(HapticEvent.PRESS)
                                onDismiss()
                            }
                        ) { tint ->
                            ChevronDownIcon(modifier = Modifier.size(20.dp), tint = tint)
                        }
                    }

                    UtilityControlIconButton(
                        active = state.sleepTimerMinutesRemaining != null,
                        compact = playerActionsAtBottom,
                        onClick = {
                            appHaptics.perform(HapticEvent.SEGMENT_TICK)
                            onOpenSleepTimer()
                        }
                    ) { tint ->
                        TimerIcon(
                            modifier = Modifier.size(20.dp),
                            tint = tint,
                            isActive = state.sleepTimerMinutesRemaining != null
                        )
                    }

                    UtilityControlIconButton(
                        active = MusicEqualizerController.selectedPresetName != "Flat",
                        compact = playerActionsAtBottom,
                        onClick = {
                            appHaptics.perform(HapticEvent.SEGMENT_TICK)
                            onOpenEqualizer()
                        }
                    ) { tint ->
                        EqualizerIcon(modifier = Modifier.size(20.dp), tint = tint)
                    }

                    UtilityControlIconButton(
                        active = mediaMode == NowPlayingMediaMode.VIDEO,
                        compact = playerActionsAtBottom,
                        onClick = {
                            appHaptics.perform(HapticEvent.SEGMENT_TICK)
                            mediaMode = if (mediaMode == NowPlayingMediaMode.AUDIO) {
                                showSyncedLyrics = false
                                NowPlayingMediaMode.VIDEO
                            } else {
                                NowPlayingMediaMode.AUDIO
                            }
                        }
                    ) { tint ->
                        if (mediaMode == NowPlayingMediaMode.VIDEO) {
                            VideoSquareIcon(modifier = Modifier.size(20.dp), tint = tint)
                        } else {
                            HeadphonesIcon(modifier = Modifier.size(20.dp), tint = tint)
                        }
                    }

                    UtilityControlIconButton(
                        active = showSyncedLyrics,
                        compact = playerActionsAtBottom,
                        onClick = {
                            appHaptics.perform(HapticEvent.SEGMENT_TICK)
                            showSyncedLyrics = !showSyncedLyrics
                        }
                    ) { tint ->
                        LyricsIcon(modifier = Modifier.size(20.dp), tint = tint)
                    }

                    UtilityControlIconButton(
                        active = nextCount > 1,
                        compact = playerActionsAtBottom,
                        onClick = {
                            appHaptics.perform(HapticEvent.SEGMENT_TICK)
                            onOpenQueue()
                        }
                    ) { tint ->
                        QueueMusicIcon(modifier = Modifier.size(20.dp), tint = tint)
                    }

                    if (playerActionsAtBottom) {
                        UtilityControlIconButton(
                            active = false,
                            compact = true,
                            onClick = {
                                appHaptics.perform(HapticEvent.PRESS)
                                onOpenOverflowMenu(track)
                            }
                        ) { tint ->
                            MoreVertIcon(modifier = Modifier.size(20.dp), tint = tint)
                        }
                    }
                }
                }
            }
            }

            AnimatedVisibility(
                visible = showSyncedLyrics,
                enter = fadeIn(tween(220)) + expandVertically(expandFrom = Alignment.Bottom),
                exit = fadeOut(tween(180)) + shrinkVertically(shrinkTowards = Alignment.Bottom)
            ) {
                FullScreenSyncedLyricsOverlay(
                    track = track,
                    state = state,
                    totalDurationMs = baseDurationMs,
                    lyricsAnimStyle = lyricsAnimStyle,
                    artworkBitmap = currentArtworkBitmap,
                    sliderStyle = sliderStyle,
                    sliderThickness = sliderThickness,
                    onSeek = onSeek,
                    onTogglePlay = onTogglePlay,
                    onNext = onNext,
                    onPrev = onPrev,
                    onToggleShuffle = onToggleShuffle,
                    onCycleRepeat = onCycleRepeat,
                    onOpenQueue = onOpenQueue,
                    onOpenSleepTimer = onOpenSleepTimer,
                    onOpenOverflowMenu = { onOpenOverflowMenu(track) },
                    onDismiss = { showSyncedLyrics = false }
                )
            }
        }
    }
}

@Composable
private fun NowPlayingSeekBarSection(
    trackKey: String,
    stateDurationMs: Long,
    trackDurationSeconds: Long,
    isPlaying: Boolean = true,
    sliderStyle: String = "SQUIGGLY",
    sliderThickness: Float = 4f,
    onSeek: (Long) -> Unit
) {
    val palette = LocalDynamicPalette.current
    var isScrubbing by remember(trackKey) { mutableStateOf(false) }
    var scrubFraction by remember(trackKey) { mutableFloatStateOf(0f) }

    val progressPair by MusicApplication.instance.playbackManager.progressState.collectAsState()
    val livePosMs = progressPair.first.coerceAtLeast(0L)
    val effectiveDurationMs = (progressPair.second.takeIf { it > 0L } ?: stateDurationMs)
        .coerceAtLeast(trackDurationSeconds * 1000L)
        .coerceAtLeast(1000L)
    val liveFraction = (livePosMs.toFloat() / effectiveDurationMs.toFloat()).coerceIn(0f, 1f)
    val sliderFraction = if (isScrubbing) scrubFraction else liveFraction
    val trackActiveColor = if (palette.isLiquidGlass && !palette.isLight) Color.White else palette.accent
    val trackInactiveColor = if (palette.isLight) Color(0x28000000) else Color(0x36FFFFFF)

    if (!palette.isLiquidGlass) {
        ExpressivePlaybackSlider(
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
            bufferedValue = sliderFraction.coerceIn(0f, 1f),
            isPlaying = isPlaying,
            style = resolveSliderStyle(sliderStyle),
            activeColor = trackActiveColor,
            inactiveColor = trackInactiveColor,
            thumbColor = palette.textPrimary,
            trackThicknessDp = sliderThickness,
            modifier = Modifier.fillMaxWidth()
        )
    } else {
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
                thumbColor = trackActiveColor,
                activeTrackColor = trackActiveColor,
                inactiveTrackColor = trackInactiveColor
            ),
            modifier = Modifier.fillMaxWidth()
        )
    }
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
            color = palette.textSecondary,
            style = FmTabularNumberStyle
        )
        Text(
            text = formatDurationMs(effectiveDurationMs),
            fontSize = 12.sp,
            color = palette.textSecondary,
            style = FmTabularNumberStyle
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
    val palette = LocalDynamicPalette.current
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
    streamMimeType: String? = null,
    bitrate: Int?,
    isPlaying: Boolean
) {
    val palette = LocalDynamicPalette.current
    val codecLabel = remember(streamMimeType) {
        val raw = streamMimeType.orEmpty().lowercase()
        when {
            raw.contains("opus") -> "Opus"
            raw.contains("flac") -> "FLAC"
            raw.contains("mp4") || raw.contains("aac") -> "AAC"
            raw.contains("mpeg") || raw.contains("mp3") -> "MP3"
            raw.contains("webm") -> "WebM"
            else -> "Audio"
        }
    }
    val kbps = ((bitrate ?: 128000) / 1000).coerceAtLeast(64)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = palette.surfaceCard,
        border = BorderStroke(1.dp, palette.borderSubtle)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isPlaying) "Visual stage · Playing" else "Visual stage · Paused",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textSecondary
                )
                Text(
                    text = "$codecLabel · $kbps kbps",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.accent,
                    style = FmTabularNumberStyle
                )
            }

            TrackArtworkImage(
                url = track.resolvedThumbnailUrl,
                contentDescription = track.title,
                modifier = Modifier.size(164.dp),
                cornerRadius = 16.dp,
                preferredMaxDimPx = 512
            )

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = track.title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = track.album.ifBlank { track.artist.ifBlank { "FM Music" } },
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!streamSource.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = streamSource,
                        fontSize = 11.sp,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FullScreenSyncedLyricsOverlay(
    track: MusicTrack,
    state: PlaybackUiState,
    totalDurationMs: Long,
    lyricsAnimStyle: String = "APPLE",
    artworkBitmap: Bitmap? = null,
    sliderStyle: String = "SQUIGGLY",
    sliderThickness: Float = 4f,
    onSeek: (Long) -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenOverflowMenu: () -> Unit,
    onDismiss: () -> Unit
) {
    val app = MusicApplication.instance
    val palette = LocalDynamicPalette.current
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val appSafe = context.applicationContext as? MusicApplication
    val appHaptics = LocalAppHaptics.current

    val lyricsThemeId by app.lyricsThemeId.collectAsState()
    val lyricsTheme = remember(lyricsThemeId) { findLyricsThemeSpec(lyricsThemeId) }
    val resolvedLyricsAnim = remember(lyricsAnimStyle) { resolveLyricsAnimStyle(lyricsAnimStyle) }
    val lyricsLangId by app.lyricsLanguageId.collectAsState()
    val lyricsLang = remember(lyricsLangId) { LyricsLanguageMode.fromId(lyricsLangId) }
    val lyricsOffsetMs by app.lyricsOffsetMs.collectAsState()
    val lyricsFontScale by app.lyricsFontScale.collectAsState()
    val lyricsAlign by app.lyricsAlign.collectAsState()

    var controlsExpanded by remember { mutableStateOf(false) }
    var showOptionsSheet by remember { mutableStateOf(false) }
    var showLyricsEditor by remember(track.id) { mutableStateOf(false) }
    var showShareLyricsDialog by remember { mutableStateOf(false) }
    var refreshTrigger by remember(track.id) { mutableIntStateOf(0) }
    var manualLyricsTitle by remember(track.id) { mutableStateOf<String?>(null) }
    var manualLyricsArtist by remember(track.id) { mutableStateOf<String?>(null) }
    var isLoading by remember(track.id) { mutableStateOf(true) }
    var lyricsResult by remember(track.id) { mutableStateOf<LyricsResult?>(null) }
    var customLyricsLrc by remember(track.id) { mutableStateOf(appSafe?.getCustomLyrics(track.id)) }
    var statusNotice by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(statusNotice) {
        if (statusNotice != null) {
            delay(2000L)
            statusNotice = null
        }
    }

    LaunchedEffect(track.id, track.artist, lyricsLangId, refreshTrigger, manualLyricsTitle, manualLyricsArtist) {
        isLoading = true
        lyricsResult = LyricsRepository.fetchLyrics(
            track = track,
            totalDurationMs = totalDurationMs,
            languageMode = lyricsLang,
            forceRefresh = refreshTrigger > 0 || !manualLyricsTitle.isNullOrBlank(),
            customTitle = manualLyricsTitle,
            customArtist = manualLyricsArtist
        )
        isLoading = false
    }

    val customParsedLines = remember(customLyricsLrc) {
        val raw = customLyricsLrc
        if (raw.isNullOrBlank()) emptyList() else LyricsRepository.parseLrc(raw)
    }
    val hasCustomLyrics = !customLyricsLrc.isNullOrBlank()
    val lines = remember(customLyricsLrc, customParsedLines, lyricsResult, totalDurationMs) {
        if (!customLyricsLrc.isNullOrBlank()) {
            if (customParsedLines.isNotEmpty()) {
                customParsedLines
            } else {
                val plain = customLyricsLrc.orEmpty()
                    .lineSequence()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .toList()
                if (plain.isNotEmpty()) {
                    LyricsRepository.timePlainLines(plain, totalDurationMs)
                } else {
                    emptyList()
                }
            }
        } else {
            val res = lyricsResult ?: return@remember emptyList()
            if (res.isTimeSynced) {
                res.syncedLines
            } else if (res.plainLines.isNotEmpty()) {
                LyricsRepository.timePlainLines(res.plainLines, totalDurationMs)
            } else {
                res.syncedLines
            }
        }
    }

    var activeIdx by remember(track.id, lines, lyricsOffsetMs) { mutableIntStateOf(-1) }
    var adjustedPosMs by remember(track.id, lines, lyricsOffsetMs) { mutableLongStateOf(0L) }
    LaunchedEffect(track.id, lines, lyricsOffsetMs) {
        if (lines.isEmpty()) {
            activeIdx = -1
            adjustedPosMs = 0L
            return@LaunchedEffect
        }
        app.playbackManager.progressState.collect { (posMs, _) ->
            val adjusted = posMs + lyricsOffsetMs + 180L
            adjustedPosMs = adjusted
            val nextIdx = lines.indexOfLast { adjusted >= it.timestampMs }
            if (nextIdx != activeIdx) {
                activeIdx = nextIdx
            }
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(activeIdx, lines.size) {
        if (lines.isNotEmpty() && activeIdx >= 0 && !listState.isScrollInProgress) {
            listState.animateScrollToItem((activeIdx - 2).coerceAtLeast(0))
        }
    }

    val overlayGradient = remember(lyricsTheme.id, palette.ambientTop, palette.ambientMid) {
        if (lyricsTheme.id == "AMOLED") {
            Brush.verticalGradient(listOf(Color(0xFF000000), Color(0xFF000000)))
        } else {
            Brush.verticalGradient(
                0.0f to palette.ambientTop.copy(alpha = 0.96f),
                0.55f to palette.ambientMid.copy(alpha = 0.98f),
                1.0f to Color(0xFF070709)
            )
        }
    }
    val topEdgeColor = if (lyricsTheme.id == "AMOLED") Color.Black else palette.ambientTop

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(overlayGradient)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 1. Clean Pure Full-Screen Synced Lyrics Stage (Zero Clutter)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        controlsExpanded = !controlsExpanded
                    }
            ) {
                when {
                    isLoading && lines.isEmpty() -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(30.dp),
                                    color = palette.accent,
                                    strokeWidth = 2.5.dp
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = "Loading lyrics...",
                                    fontSize = 14.sp,
                                    color = Color.White.copy(alpha = 0.72f)
                                )
                            }
                        }
                    }
                    lines.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "Lyrics unavailable",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Tap Refetch below or try again later",
                                    fontSize = 13.sp,
                                    color = Color.White.copy(alpha = 0.6f)
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(Color.White.copy(alpha = 0.14f))
                                            .clickable { refreshTrigger++ }
                                            .padding(horizontal = 18.dp, vertical = 9.dp)
                                    ) {
                                        Text(
                                            text = "Refetch Lyrics",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color.White
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(palette.accent.copy(alpha = 0.24f))
                                            .clickable { showOptionsSheet = true }
                                            .padding(horizontal = 18.dp, vertical = 9.dp)
                                    ) {
                                        Text(
                                            text = "Search Manually",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color.White
                                        )
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 26.dp, end = 26.dp, top = 56.dp, bottom = 64.dp),
                            verticalArrangement = Arrangement.spacedBy(20.dp)
                        ) {
                            if (activeIdx == -1 && lines.isNotEmpty() && lines.first().timestampMs >= 2_000L) {
                                item(key = "${track.id}_intro_beat") {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = if (lyricsAlign == "CENTER") Arrangement.Center else Arrangement.Start,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        InstrumentalIntervalIndicator(accentColor = palette.accent)
                                    }
                                }
                            }
                            itemsIndexed(
                                items = lines,
                                key = { index, line -> "${track.id}_${index}_${line.timestampMs}" },
                                contentType = { _, _ -> "fs_lyric_line" }
                            ) { index, lyricLine ->
                                val isCurrent = index == activeIdx
                                val isPast = activeIdx >= 0 && index < activeIdx
                                val nextLine = lines.getOrNull(index + 1)
                                val nextMs = nextLine?.timestampMs ?: (lyricLine.timestampMs + 4200L)
                                val gapMs = if (nextLine != null) nextLine.timestampMs - lyricLine.timestampMs else 0L
                                val showInterlude = isCurrent &&
                                    ((hasCustomLyrics && customParsedLines.isNotEmpty()) || lyricsResult?.isTimeSynced == true) &&
                                    nextLine != null &&
                                    gapMs >= 6_000L &&
                                    adjustedPosMs >= lyricLine.timestampMs + 3_200L &&
                                    adjustedPosMs < nextLine.timestampMs - 500L

                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .then(
                                                if (isCurrent && lyricsTheme.id == "KARAOKE") {
                                                    Modifier.background(palette.accentContainer.copy(alpha = 0.45f))
                                                } else {
                                                    Modifier
                                                }
                                            )
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null
                                            ) {
                                                appHaptics.perform(HapticEvent.SEGMENT_TICK)
                                                val seekTarget = (lyricLine.timestampMs - lyricsOffsetMs).coerceAtLeast(0L)
                                                onSeek(seekTarget)
                                            }
                                            .padding(vertical = 4.dp)
                                    ) {
                                        val resolvedTextAlign = if (lyricsAlign == "CENTER") TextAlign.Center else TextAlign.Start
                                        val activeSp = when (lyricsFontScale) {
                                            "COMPACT" -> 22.sp
                                            "XLARGE" -> 31.sp
                                            else -> 27.sp
                                        }
                                        val inactiveSp = when (lyricsFontScale) {
                                            "COMPACT" -> 19.sp
                                            "XLARGE" -> 27.sp
                                            else -> 24.sp
                                        }
                                        if (isCurrent) {
                                            ActiveExpressiveLyricLine(
                                                text = lyricLine.text,
                                                startMs = lyricLine.timestampMs,
                                                endMs = nextMs,
                                                offsetMs = lyricsOffsetMs,
                                                style = resolvedLyricsAnim,
                                                accentColor = palette.accent,
                                                textColor = Color.White,
                                                fontSize = activeSp,
                                                textAlign = resolvedTextAlign,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        } else {
                                            ExpressiveLyricLine(
                                                text = lyricLine.text,
                                                isActive = false,
                                                isPast = isPast,
                                                lineProgress = if (isPast) 1f else 0f,
                                                style = resolvedLyricsAnim,
                                                accentColor = palette.accent,
                                                textColor = Color.White,
                                                fontSize = inactiveSp,
                                                textAlign = resolvedTextAlign,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                    }
                                    if (showInterlude) {
                                        Spacer(modifier = Modifier.height(10.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = if (lyricsAlign == "CENTER") Arrangement.Center else Arrangement.Start,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            InstrumentalIntervalIndicator(accentColor = palette.accent)
                                        }
                                    }
                                }
                            }
                        }

                        // Soft Apple Music-style top & bottom edge fades
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .align(Alignment.TopCenter)
                                .background(
                                    Brush.verticalGradient(
                                        0.0f to topEdgeColor,
                                        1.0f to Color.Transparent
                                    )
                                )
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .align(Alignment.BottomCenter)
                                .background(
                                    Brush.verticalGradient(
                                        0.0f to Color.Transparent,
                                        1.0f to Color(0xCC070709)
                                    )
                                )
                        )
                    }
                }

                statusNotice?.let { msg ->
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 14.dp)
                            .clip(CircleShape)
                            .background(Color(0xCC121216))
                            .border(1.dp, Color(0x28FFFFFF), CircleShape)
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(text = msg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                    }
                }
            }

            // 2. Bottom Sleek Track Strip + Expandable Controls (Screenshots 3 & 4)
            var lyricsDockDragY by remember { mutableFloatStateOf(0f) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xE0070709))
                    .draggable(
                        orientation = Orientation.Vertical,
                        state = rememberDraggableState { delta ->
                            lyricsDockDragY = (lyricsDockDragY + delta).coerceAtLeast(0f)
                        },
                        onDragStopped = { velocity ->
                            if (lyricsDockDragY > 90f || velocity > 900f) {
                                onDismiss()
                            }
                            lyricsDockDragY = 0f
                        }
                    )
                    .padding(horizontal = 22.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(10.dp))
                    ) {
                        TrackArtworkImage(
                            url = track.resolvedThumbnailUrl,
                            contentDescription = track.title,
                            modifier = Modifier.fillMaxSize(),
                            cornerRadius = 10.dp,
                            showBorder = false,
                            preferredMaxDimPx = 180
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = track.artist,
                            fontSize = 13.sp,
                            color = Color.White.copy(alpha = 0.68f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(if (hasCustomLyrics) palette.accentContainer else Color(0x22FFFFFF))
                            .clickable {
                                appHaptics.perform(HapticEvent.PRESS)
                                showLyricsEditor = true
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        LyricsEditPencilIcon(
                            modifier = Modifier.size(16.dp),
                            tint = if (hasCustomLyrics) palette.accent else Color.White
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color(0x22FFFFFF))
                            .clickable {
                                appHaptics.perform(HapticEvent.PRESS)
                                showShareLyricsDialog = true
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        ShareIcon(modifier = Modifier.size(16.dp), tint = Color.White)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color(0x22FFFFFF))
                            .clickable { controlsExpanded = !controlsExpanded },
                        contentAlignment = Alignment.Center
                    ) {
                        ExpandCornersIcon(
                            modifier = Modifier.size(17.dp),
                            tint = Color.White,
                            collapsed = controlsExpanded
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color(0x22FFFFFF))
                            .clickable { showOptionsSheet = true },
                        contentAlignment = Alignment.Center
                    ) {
                        MoreHorizIcon(modifier = Modifier.size(18.dp), tint = Color.White)
                    }
                }

                AnimatedVisibility(
                    visible = controlsExpanded,
                    enter = fadeIn(tween(180)) + expandVertically(),
                    exit = fadeOut(tween(150)) + shrinkVertically()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        NowPlayingSeekBarSection(
                            trackKey = track.id,
                            stateDurationMs = state.durationMs,
                            trackDurationSeconds = track.durationSeconds,
                            isPlaying = state.isPlaying,
                            sliderStyle = sliderStyle,
                            sliderThickness = sliderThickness,
                            onSeek = onSeek
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color(0x1EFFFFFF))
                                    .springClickable(pressedScale = 0.90f, haptic = false) {
                                        appHaptics.perform(HapticEvent.PRESS)
                                        onPrev()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                PrevIcon(modifier = Modifier.size(22.dp), tint = Color.White)
                            }
                            Spacer(modifier = Modifier.width(16.dp))
                            Box(
                                modifier = Modifier
                                    .width(114.dp)
                                    .height(58.dp)
                                    .clip(RoundedCornerShape(29.dp))
                                    .background(palette.accent)
                                    .springClickable(pressedScale = 0.92f, haptic = false) {
                                        appHaptics.perform(HapticEvent.PRESS)
                                        onTogglePlay()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (state.isBuffering) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            color = palette.onAccent,
                                            strokeWidth = 2.5.dp
                                        )
                                    } else if (state.isPlaying) {
                                        PauseIcon(modifier = Modifier.size(22.dp), tint = palette.onAccent)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Pause", color = palette.onAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                    } else {
                                        PlayIcon(modifier = Modifier.size(22.dp), tint = palette.onAccent)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Play", color = palette.onAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.width(16.dp))
                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color(0x1EFFFFFF))
                                    .springClickable(pressedScale = 0.90f, haptic = false) {
                                        appHaptics.perform(HapticEvent.PRESS)
                                        onNext()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                NextIcon(modifier = Modifier.size(22.dp), tint = Color.White)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            UtilityControlIconButton(active = false, onClick = onOpenQueue) { tint ->
                                QueueMusicIcon(modifier = Modifier.size(19.dp), tint = tint)
                            }
                            UtilityControlIconButton(active = state.sleepTimerMinutesRemaining != null, onClick = onOpenSleepTimer) { tint ->
                                TimerIcon(modifier = Modifier.size(19.dp), tint = tint)
                            }
                            UtilityControlIconButton(active = state.isShuffled, onClick = onToggleShuffle) { tint ->
                                ShuffleIcon(modifier = Modifier.size(19.dp), tint = tint)
                            }
                            UtilityControlIconButton(active = true, onClick = onDismiss) { tint ->
                                LyricsIcon(modifier = Modifier.size(19.dp), tint = tint)
                            }
                            UtilityControlIconButton(active = state.repeatMode != RepeatMode.OFF, onClick = onCycleRepeat) { tint ->
                                RepeatIcon(
                                    modifier = Modifier.size(19.dp),
                                    tint = tint,
                                    isOne = state.repeatMode == RepeatMode.ONE
                                )
                            }
                            UtilityControlIconButton(active = false, onClick = onOpenOverflowMenu) { tint ->
                                MoreVertIcon(modifier = Modifier.size(19.dp), tint = tint)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showOptionsSheet) {
        LyricsOptionsModalSheet(
            track = track,
            providerLabel = if (hasCustomLyrics) "Custom (edited)" else (lyricsResult?.provider ?: "Searching..."),
            lyricsLines = lines.map { it.text },
            lyricsLangId = lyricsLangId,
            lyricsThemeId = lyricsThemeId,
            lyricsOffsetMs = lyricsOffsetMs,
            onCopyAll = {
                val joined = lines.joinToString("\n") { it.text }
                if (joined.isNotBlank()) {
                    clipboard.setText(AnnotatedString(joined))
                    statusNotice = "Copied lyrics to clipboard"
                }
                showOptionsSheet = false
            },
            onRefetch = {
                manualLyricsTitle = null
                manualLyricsArtist = null
                refreshTrigger++
                statusNotice = "Refreshing lyrics..."
                showOptionsSheet = false
            },
            onManualSearch = { customT, customA ->
                manualLyricsTitle = customT.trim().takeIf { it.isNotBlank() }
                manualLyricsArtist = customA.trim().takeIf { it.isNotBlank() }
                refreshTrigger++
                statusNotice = "Searching \"$customT\"..."
                showOptionsSheet = false
            },
            onSelectLanguage = { mode ->
                app.setLyricsLanguageId(mode.id)
            },
            onSelectTheme = { themeId ->
                app.setLyricsTheme(themeId)
            },
            onAdjustOffset = { delta ->
                app.setLyricsOffsetMs(lyricsOffsetMs + delta)
            },
            onShareLyrics = {
                showOptionsSheet = false
                showShareLyricsDialog = true
            },
            onEditLyrics = {
                showOptionsSheet = false
                showLyricsEditor = true
            },
            onDismiss = { showOptionsSheet = false }
        )
    }

    if (showLyricsEditor) {
        val editorProgressPair = if (appSafe != null) {
            appSafe.playbackManager.progressState.collectAsState().value
        } else {
            0L to 0L
        }
        val seedLrc = remember(track.id, customLyricsLrc, lines) {
            val saved = appSafe?.getCustomLyrics(track.id)
            if (!saved.isNullOrBlank()) {
                saved
            } else {
                lines.joinToString("\n") { line ->
                    "${formatLrcTimestamp(line.timestampMs)} ${line.text}"
                }
            }
        }
        LyricsEditorModalSheet(
            trackTitle = track.title,
            artistName = track.artist,
            initialLrc = seedLrc,
            currentPositionMs = editorProgressPair.first,
            accentColor = palette.accent,
            onSave = { newLrc ->
                appSafe?.saveCustomLyrics(track.id, newLrc)
                customLyricsLrc = newLrc.takeIf { it.isNotBlank() }
                statusNotice = "Saved custom lyrics"
                showLyricsEditor = false
            },
            onRevertToProvider = {
                appSafe?.clearCustomLyrics(track.id)
                customLyricsLrc = null
                refreshTrigger++
                statusNotice = "Reverted to provider lyrics"
                showLyricsEditor = false
            },
            onDismiss = { showLyricsEditor = false }
        )
    }

    if (showShareLyricsDialog) {
        val shareLines = remember(lines, activeIdx) {
            if (lines.isEmpty()) {
                emptyList()
            } else if (activeIdx >= 0) {
                val start = (activeIdx - 1).coerceAtLeast(0)
                val end = (start + 4).coerceAtMost(lines.size)
                lines.subList(start, end).map { it.text }
            } else {
                lines.take(4).map { it.text }
            }
        }
        LyricsSharePreviewDialog(
            trackTitle = track.title,
            artistName = track.artist,
            selectedLines = shareLines,
            artworkBitmap = artworkBitmap,
            accentColor = palette.accent,
            onDismiss = { showShareLyricsDialog = false },
            onShareBitmap = { bitmap ->
                shareLyricsBitmapIntent(context, bitmap, track.title)
                showShareLyricsDialog = false
            }
        )
    }
}

@Composable
private fun ActiveExpressiveLyricLine(
    text: String,
    startMs: Long,
    endMs: Long,
    offsetMs: Long,
    style: com.fmmusic.client.model.LyricsAnimPref,
    accentColor: Color,
    textColor: Color,
    fontSize: androidx.compose.ui.unit.TextUnit,
    textAlign: TextAlign,
    modifier: Modifier = Modifier
) {
    // Isolates 250ms progress collection solely to the active line so the rest of the LazyColumn never recomposes.
    val progressPair by MusicApplication.instance.playbackManager.progressState.collectAsState()
    val adjustedPos = progressPair.first + offsetMs + 180L
    val span = (endMs - startMs).coerceAtLeast(1200L)
    val lineProgress = ((adjustedPos - startMs).toFloat() / span.toFloat()).coerceIn(0f, 1f)

    ExpressiveLyricLine(
        text = text,
        isActive = true,
        isPast = false,
        lineProgress = lineProgress,
        style = style,
        accentColor = accentColor,
        textColor = textColor,
        fontSize = fontSize,
        textAlign = textAlign,
        modifier = modifier
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LyricsOptionsModalSheet(
    track: MusicTrack,
    providerLabel: String,
    lyricsLines: List<String>,
    lyricsLangId: String,
    lyricsThemeId: String,
    lyricsOffsetMs: Long,
    onCopyAll: () -> Unit,
    onRefetch: () -> Unit,
    onManualSearch: (String, String) -> Unit,
    onSelectLanguage: (LyricsLanguageMode) -> Unit,
    onSelectTheme: (String) -> Unit,
    onAdjustOffset: (Long) -> Unit,
    onShareLyrics: (() -> Unit)? = null,
    onEditLyrics: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val palette = LocalDynamicPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showSourcesAndStyles by remember { mutableStateOf(lyricsLines.isEmpty()) }
    var searchTitleInput by remember(track.id) { mutableStateOf(track.title) }
    var searchArtistInput by remember(track.id) { mutableStateOf(track.artist) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF171719),
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                ) {
                    TrackArtworkImage(
                        url = track.resolvedThumbnailUrl,
                        contentDescription = track.title,
                        modifier = Modifier.fillMaxSize(),
                        cornerRadius = 10.dp,
                        showBorder = false,
                        preferredMaxDimPx = 180
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist,
                        fontSize = 13.sp,
                        color = Color.White.copy(alpha = 0.65f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Top 3 Equal Tiles: Copy | Refetch | Sources (Screenshot 5)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LyricsActionTile(
                    label = "Copy",
                    modifier = Modifier.weight(1f),
                    onClick = onCopyAll
                ) {
                    CopyIcon(modifier = Modifier.size(20.dp), tint = Color.White)
                }
                LyricsActionTile(
                    label = "Refetch",
                    modifier = Modifier.weight(1f),
                    onClick = onRefetch
                ) {
                    CacheSyncIcon(modifier = Modifier.size(20.dp), tint = Color.White)
                }
                if (onShareLyrics != null) {
                    LyricsActionTile(
                        label = "Share",
                        modifier = Modifier.weight(1f),
                        onClick = onShareLyrics
                    ) {
                        ShareIcon(modifier = Modifier.size(20.dp), tint = Color.White)
                    }
                }
                LyricsActionTile(
                    label = "Sources",
                    modifier = Modifier.weight(1f),
                    onClick = { showSourcesAndStyles = !showSourcesAndStyles }
                ) {
                    SearchIcon(modifier = Modifier.size(20.dp), tint = if (showSourcesAndStyles) palette.accent else Color.White)
                }
            }

            if (showSourcesAndStyles) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0x18FFFFFF))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Active provider: $providerLabel",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.accent
                    )
                    Text("Translation", fontSize = 12.sp, color = Color.White.copy(alpha = 0.7f))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(LyricsLanguageMode.entries, key = { it.id }) { mode ->
                            val selected = mode.id == lyricsLangId
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (selected) palette.accent else Color(0x1EFFFFFF))
                                    .clickable { onSelectLanguage(mode) }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = mode.label,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selected) palette.onAccent else Color.White
                                )
                            }
                        }
                    }
                    Text("Style", fontSize = 12.sp, color = Color.White.copy(alpha = 0.7f))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(LyricsThemes, key = { it.id }) { themeOpt ->
                            val selected = themeOpt.id == lyricsThemeId
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (selected) palette.accent else Color(0x1EFFFFFF))
                                    .clickable { onSelectTheme(themeOpt.id) }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = themeOpt.label,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selected) palette.onAccent else Color.White
                                )
                            }
                        }
                    }
                    Text("Manual Lyrics Query", fontSize = 12.sp, color = Color.White.copy(alpha = 0.7f))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = searchTitleInput,
                            onValueChange = { searchTitleInput = it },
                            singleLine = true,
                            label = { Text("Title", fontSize = 11.sp) },
                            modifier = Modifier.weight(1f),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedBorderColor = palette.accent,
                                unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                                focusedLabelColor = palette.accent,
                                unfocusedLabelColor = Color.White.copy(alpha = 0.6f)
                            )
                        )
                        OutlinedTextField(
                            value = searchArtistInput,
                            onValueChange = { searchArtistInput = it },
                            singleLine = true,
                            label = { Text("Artist", fontSize = 11.sp) },
                            modifier = Modifier.weight(0.85f),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedBorderColor = palette.accent,
                                unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                                focusedLabelColor = palette.accent,
                                unfocusedLabelColor = Color.White.copy(alpha = 0.6f)
                            )
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(palette.accent)
                            .clickable(enabled = searchTitleInput.isNotBlank()) {
                                onManualSearch(searchTitleInput, searchArtistInput)
                            }
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "Search Lyrics",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.onAccent
                        )
                    }
                }
            }

            // Romanization / Hinglish Switch (clean single toggle like Screenshot 5)
            val isHinglish = lyricsLangId == LyricsLanguageMode.HINGLISH.id
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    TranslateIcon(modifier = Modifier.size(20.dp), tint = Color.White)
                    Spacer(modifier = Modifier.width(14.dp))
                    Text(
                        text = "Romanization (Hinglish)",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White
                    )
                }
                Switch(
                    checked = isHinglish,
                    onCheckedChange = { enabled ->
                        onSelectLanguage(if (enabled) LyricsLanguageMode.HINGLISH else LyricsLanguageMode.ORIGINAL)
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = palette.onAccent,
                        checkedTrackColor = palette.accent
                    )
                )
            }

            // Lyrics Sync Offset row (-500ms / 0ms / +500ms)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    FastForwardDotsIcon(modifier = Modifier.size(20.dp), tint = Color.White)
                    Spacer(modifier = Modifier.width(14.dp))
                    Column {
                        Text(
                            text = "Lyrics offset",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color.White
                        )
                        Text(
                            text = "${lyricsOffsetMs} ms",
                            fontSize = 12.sp,
                            color = Color.White.copy(alpha = 0.6f),
                            style = FmTabularNumberStyle
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0x1EFFFFFF))
                            .clickable { onAdjustOffset(-250L) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("-0.25s", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                    }
                    if (lyricsOffsetMs != 0L) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.accentContainer)
                                .clickable { onAdjustOffset(-lyricsOffsetMs) }
                                .padding(horizontal = 9.dp, vertical = 6.dp)
                        ) {
                            Text("Reset", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = palette.accent)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0x1EFFFFFF))
                            .clickable { onAdjustOffset(250L) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("+0.25s", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                    }
                }
            }

            // Lyrics Text Size & Alignment controls (two clean non-cramped rows)
            val appRef = MusicApplication.instance
            val fontScaleVal by appRef.lyricsFontScale.collectAsState()
            val alignVal by appRef.lyricsAlign.collectAsState()
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Size", fontSize = 12.sp, color = Color.White.copy(alpha = 0.65f), modifier = Modifier.width(38.dp))
                    listOf("COMPACT" to "Small", "LARGE" to "Large", "XLARGE" to "XL").forEach { (id, lbl) ->
                        val active = fontScaleVal == id
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) palette.accent else Color(0x1EFFFFFF))
                                .border(1.dp, if (active) palette.accent else Color(0x18FFFFFF), RoundedCornerShape(10.dp))
                                .clickable { appRef.setLyricsFontScale(id) }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = lbl,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                color = if (active) palette.onAccent else Color.White
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Align", fontSize = 12.sp, color = Color.White.copy(alpha = 0.65f), modifier = Modifier.width(38.dp))
                    listOf("LEFT" to "Left", "CENTER" to "Center").forEach { (id, lbl) ->
                        val active = alignVal == id
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) palette.accent else Color(0x1EFFFFFF))
                                .border(1.dp, if (active) palette.accent else Color(0x18FFFFFF), RoundedCornerShape(10.dp))
                                .clickable { appRef.setLyricsAlign(id) }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = lbl,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                color = if (active) palette.onAccent else Color.White
                            )
                        }
                    }
                }
            }

            if (onEditLyrics != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0x18FFFFFF))
                        .clickable(onClick = onEditLyrics)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LyricsEditPencilIcon(modifier = Modifier.size(19.dp), tint = palette.accent)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Edit lyrics",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                        Text(
                            text = "Adjust timing, paste LRC, or revert to provider",
                            fontSize = 12.sp,
                            color = Color.White.copy(alpha = 0.6f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    ChevronRightIcon(modifier = Modifier.size(16.dp), tint = Color.White.copy(alpha = 0.5f))
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onCopyAll)
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CopyIcon(modifier = Modifier.size(20.dp), tint = Color.White)
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Copy",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White
                    )
                    Text(
                        text = lyricsLines.firstOrNull().orEmpty().ifBlank { "Copy all lyrics" },
                        fontSize = 12.sp,
                        color = Color.White.copy(alpha = 0.6f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
private fun LyricsEditPencilIcon(
    modifier: Modifier = Modifier,
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val body = Path().apply {
            moveTo(w * 0.22f, h * 0.78f)
            lineTo(w * 0.28f, h * 0.56f)
            lineTo(w * 0.68f, h * 0.16f)
            lineTo(w * 0.84f, h * 0.32f)
            lineTo(w * 0.44f, h * 0.72f)
            close()
        }
        drawPath(body, color = tint, style = stroke)
        drawLine(
            color = tint,
            start = Offset(w * 0.60f, h * 0.24f),
            end = Offset(w * 0.76f, h * 0.40f),
            strokeWidth = w * 0.10f,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun LyricsActionTile(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0x1EFFFFFF))
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        icon()
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White
        )
    }
}

@Composable
private fun TransportToggleIconButton(
    active: Boolean,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit
) {
    val palette = LocalDynamicPalette.current
    Column(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .springClickable(pressedScale = 0.96f, haptic = false, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        icon(if (active) palette.accent else palette.textSecondary)
        Spacer(modifier = Modifier.height(3.dp))
        Box(
            modifier = Modifier
                .size(4.dp)
                .clip(CircleShape)
                .background(if (active) palette.accent else Color.Transparent)
        )
    }
}

@Composable
private fun UtilityControlIconButton(
    active: Boolean,
    compact: Boolean = false,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit
) {
    val palette = LocalDynamicPalette.current
    Column(
        modifier = Modifier
            .size(if (compact) 38.dp else 44.dp)
            .clip(RoundedCornerShape(12.dp))
            .springClickable(pressedScale = 0.96f, haptic = false, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        icon(if (active) palette.accent else palette.textSecondary)
        Spacer(modifier = Modifier.height(3.dp))
        Box(
            modifier = Modifier
                .size(4.dp)
                .clip(CircleShape)
                .background(if (active) palette.accent else Color.Transparent)
        )
    }
}

fun formatDurationMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "%d:%02d".format(java.util.Locale.US, mins, secs)
}
