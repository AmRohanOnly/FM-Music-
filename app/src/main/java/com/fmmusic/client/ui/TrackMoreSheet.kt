package com.fmmusic.client.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fmmusic.client.model.MusicTrack
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val VOLUME_TICK_STEPS = 20
private const val VOLUME_EDGE_EPSILON = 0.001f

/**
 * Smooth rotating and gently morphing scalloped badge spinner suitable for
 * play/pause buffering indicators and pull-to-refresh emblems.
 */
@Composable
fun ScallopedBufferingSpinner(
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
    lobes: Int = 8
) {
    val safeLobes = lobes.coerceAtLeast(3)
    val transition = rememberInfiniteTransition(label = "scallopedSpinner")
    val rotationDeg by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "scallopedRotation"
    )
    val lobeMorph by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "scallopedMorph"
    )
    val path = remember { Path() }

    Canvas(modifier = modifier.size(size)) {
        val minDim = this.size.minDimension
        if (minDim <= 0f) return@Canvas
        val radius = minDim / 2f
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val baseRadius = radius * 0.84f
        val lobeAmplitude = radius * (0.11f + 0.04f * lobeMorph)
        val steps = (safeLobes * 16).coerceAtLeast(64)
        val twoPi = 2.0 * PI

        path.reset()
        for (i in 0 until steps) {
            val theta = (i.toDouble() / steps.toDouble()) * twoPi
            val r = baseRadius + lobeAmplitude * cos(safeLobes * theta).toFloat()
            val x = cx + r * cos(theta).toFloat()
            val y = cy + r * sin(theta).toFloat()
            if (i == 0) {
                path.moveTo(x, y)
            } else {
                path.lineTo(x, y)
            }
        }
        path.close()

        rotate(degrees = rotationDeg, pivot = Offset(cx, cy)) {
            drawPath(
                path = path,
                color = color,
                style = Fill
            )
        }
    }
}

/**
 * Connected Soft-Theme modal sheet for track actions: mini header, thick pill volume slider,
 * 3-segment connected action bar, and grouped stacked rounded menu rows.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectedTrackMoreSheet(
    track: MusicTrack,
    isDownloaded: Boolean,
    isDisliked: Boolean,
    volumeFraction: Float,
    onVolumeChange: (Float) -> Unit,
    onStartRadio: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onShare: () -> Unit,
    onViewArtist: () -> Unit,
    onViewAlbum: () -> Unit,
    onSongDetails: () -> Unit,
    onDownload: () -> Unit,
    onToggleDislike: () -> Unit,
    onBlockArtist: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenTempoPitch: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onDismiss: () -> Unit,
    onPlayNext: (() -> Unit)? = null,
    onAddToQueue: (() -> Unit)? = null
) {
    val palette = LocalAppPalette.current
    val componentShapes = LocalComponentShapes.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val artistSubtitle = track.artist.trim().ifBlank { null }
    val albumSubtitle = track.album.trim().ifBlank { null }

    val infoItems = remember(
        artistSubtitle,
        albumSubtitle,
        track.durationFormatted,
        palette.textMuted,
        onPlayNext,
        onAddToQueue,
        onViewArtist,
        onViewAlbum,
        onSongDetails
    ) {
        buildList {
            if (onPlayNext != null) {
                add(
                    ExpressiveMenuItem(
                        title = "Play next",
                        subtitle = "Insert after current track",
                        icon = {
                            NextIcon(
                                modifier = Modifier.size(20.dp),
                                tint = LocalContentColor.current
                            )
                        },
                        onClick = onPlayNext
                    )
                )
            }
            if (onAddToQueue != null) {
                add(
                    ExpressiveMenuItem(
                        title = "Add to queue",
                        subtitle = "Append to Up Next",
                        icon = {
                            QueueMusicIcon(
                                modifier = Modifier.size(20.dp),
                                tint = LocalContentColor.current
                            )
                        },
                        onClick = onAddToQueue
                    )
                )
            }
            add(
                ExpressiveMenuItem(
                    title = "View artist",
                    subtitle = artistSubtitle,
                    icon = {
                        PersonProfileIcon(
                            modifier = Modifier.size(20.dp),
                            tint = LocalContentColor.current
                        )
                    },
                    trailing = {
                        ChevronRightIcon(
                            modifier = Modifier.size(16.dp),
                            tint = palette.textMuted
                        )
                    },
                    onClick = onViewArtist
                )
            )
            add(
                ExpressiveMenuItem(
                    title = "View album",
                    subtitle = albumSubtitle,
                    icon = {
                        PinDiscIcon(
                            modifier = Modifier.size(19.dp),
                            tint = LocalContentColor.current
                        )
                    },
                    trailing = {
                        ChevronRightIcon(
                            modifier = Modifier.size(16.dp),
                            tint = palette.textMuted
                        )
                    },
                    onClick = onViewAlbum
                )
            )
            add(
                ExpressiveMenuItem(
                    title = "Song details",
                    subtitle = track.durationFormatted,
                    icon = {
                        TrackInfoIcon(
                            modifier = Modifier.size(20.dp),
                            tint = LocalContentColor.current
                        )
                    },
                    trailing = {
                        ChevronRightIcon(
                            modifier = Modifier.size(16.dp),
                            tint = palette.textMuted
                        )
                    },
                    onClick = onSongDetails
                )
            )
        }
    }

    val libraryItems = remember(
        isDownloaded,
        isDisliked,
        artistSubtitle,
        palette.accent,
        onDownload,
        onToggleDislike,
        onBlockArtist
    ) {
        listOf(
            ExpressiveMenuItem(
                title = if (isDownloaded) "Downloaded" else "Download",
                subtitle = if (isDownloaded) "Available offline" else "Save for offline listening",
                icon = {
                    DownloadIcon(
                        modifier = Modifier.size(20.dp),
                        isDownloaded = isDownloaded,
                        tint = if (isDownloaded) palette.accent else LocalContentColor.current
                    )
                },
                trailing = if (isDownloaded) {
                    {
                        CheckIcon(
                            modifier = Modifier.size(18.dp),
                            tint = palette.accent
                        )
                    }
                } else {
                    null
                },
                onClick = onDownload
            ),
            ExpressiveMenuItem(
                title = if (isDisliked) "Remove dislike" else "Dislike song",
                subtitle = if (isDisliked) "Allow in future mixes again" else "Show fewer tracks like this",
                icon = {
                    ThumbDownIcon(
                        modifier = Modifier.size(20.dp),
                        isFilled = isDisliked,
                        tint = if (isDisliked) palette.accent else LocalContentColor.current
                    )
                },
                onClick = onToggleDislike
            ),
            ExpressiveMenuItem(
                title = "Block artist",
                subtitle = artistSubtitle ?: "Hide from recommendations",
                icon = {
                    BlockCircleIcon(
                        modifier = Modifier.size(20.dp),
                        tint = LocalContentColor.current
                    )
                },
                isDestructive = true,
                onClick = onBlockArtist
            )
        )
    }

    val audioToolItems = remember(
        palette.textMuted,
        onOpenEqualizer,
        onOpenTempoPitch,
        onOpenSleepTimer
    ) {
        listOf(
            ExpressiveMenuItem(
                title = "Equalizer",
                icon = {
                    EqualizerIcon(
                        modifier = Modifier.size(20.dp),
                        tint = LocalContentColor.current
                    )
                },
                trailing = {
                    ChevronRightIcon(
                        modifier = Modifier.size(16.dp),
                        tint = palette.textMuted
                    )
                },
                onClick = onOpenEqualizer
            ),
            ExpressiveMenuItem(
                title = "Tempo & pitch",
                icon = {
                    FastForwardDotsIcon(
                        modifier = Modifier.size(20.dp),
                        tint = LocalContentColor.current
                    )
                },
                trailing = {
                    ChevronRightIcon(
                        modifier = Modifier.size(16.dp),
                        tint = palette.textMuted
                    )
                },
                onClick = onOpenTempoPitch
            ),
            ExpressiveMenuItem(
                title = "Sleep timer",
                icon = {
                    TimerIcon(
                        modifier = Modifier.size(20.dp),
                        tint = LocalContentColor.current
                    )
                },
                trailing = {
                    ChevronRightIcon(
                        modifier = Modifier.size(16.dp),
                        tint = palette.textMuted
                    )
                },
                onClick = onOpenSleepTimer
            )
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = componentShapes.BottomSheetShape,
        containerColor = palette.surfaceCard,
        contentColor = palette.textPrimary,
        scrimColor = BottomSheetDefaults.ScrimColor,
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                color = palette.textMuted.copy(alpha = 0.45f)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            TrackSheetHeader(
                track = track,
                modifier = Modifier.fillMaxWidth()
            )

            ThickPillVolumeSlider(
                volumeFraction = volumeFraction,
                onVolumeChange = onVolumeChange,
                modifier = Modifier.fillMaxWidth()
            )

            ConnectedQuickActionsBar(
                onStartRadio = onStartRadio,
                onAddToPlaylist = onAddToPlaylist,
                onShare = onShare,
                modifier = Modifier.fillMaxWidth()
            )

            Material3MenuGroup(
                items = infoItems,
                containerColor = palette.surfaceElevated,
                contentColor = palette.textPrimary
            )

            Material3MenuGroup(
                items = libraryItems,
                containerColor = palette.surfaceElevated,
                contentColor = palette.textPrimary
            )

            Material3MenuGroup(
                items = audioToolItems,
                containerColor = palette.surfaceElevated,
                contentColor = palette.textPrimary
            )
        }
    }
}

@Composable
private fun TrackSheetHeader(
    track: MusicTrack,
    modifier: Modifier = Modifier
) {
    val palette = LocalAppPalette.current
    Row(
        modifier = modifier
            .clip(MorphSafeRoundedCornerShape(18.dp))
            .background(palette.surfaceLow)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TrackArtworkImage(
            url = track.resolvedThumbnailUrl,
            contentDescription = track.title,
            modifier = Modifier.size(48.dp),
            cornerRadius = 12.dp,
            fallbackTint = palette.accent,
            preferredMaxDimPx = 192
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = track.title.ifBlank { "Untitled track" },
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold
                ),
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = track.artist.ifBlank { "Unknown artist" },
                style = MaterialTheme.typography.bodyMedium,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = track.durationFormatted,
            style = FmTabularNumberStyle.merge(MaterialTheme.typography.labelMedium),
            color = palette.textMuted,
            maxLines = 1
        )
    }
}

@Composable
private fun ThickPillVolumeSlider(
    volumeFraction: Float,
    onVolumeChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalAppPalette.current
    val haptics = LocalAppHaptics.current
    val currentOnVolumeChange by rememberUpdatedState(onVolumeChange)

    val safeExternal = sanitizeUnitFraction(volumeFraction)
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(safeExternal) }
    var lastBucket by remember { mutableIntStateOf(volumeBucket(safeExternal)) }
    var wasAtEdge by remember { mutableStateOf(isEdgeFraction(safeExternal)) }

    val displayVolume = if (isDragging) dragFraction else safeExternal
    val percent = (displayVolume * 100f).roundToInt().coerceIn(0, 100)
    val pillShape = remember { RoundedCornerShape(percent = 50) }

    fun emitVolume(raw: Float, isTap: Boolean) {
        val clamped = sanitizeUnitFraction(raw)
        val bucket = volumeBucket(clamped)
        val atEdge = isEdgeFraction(clamped)
        if (isTap) {
            haptics.perform(if (atEdge) HapticEvent.DRAG_SNAP else HapticEvent.SEGMENT_TICK)
        } else {
            when {
                atEdge && !wasAtEdge -> haptics.perform(HapticEvent.DRAG_SNAP)
                !atEdge && bucket != lastBucket -> haptics.perform(HapticEvent.SEGMENT_TICK)
            }
        }
        lastBucket = bucket
        wasAtEdge = atEdge
        dragFraction = clamped
        currentOnVolumeChange(clamped)
    }

    Box(
        modifier = modifier
            .height(52.dp)
            .clip(pillShape)
            .background(palette.surfaceElevated)
            .semantics(mergeDescendants = true) {
                contentDescription = "Volume"
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = displayVolume,
                    range = 0f..1f
                )
                setProgress { target ->
                    val clamped = sanitizeUnitFraction(target)
                    dragFraction = clamped
                    haptics.perform(
                        if (isEdgeFraction(clamped)) HapticEvent.DRAG_SNAP else HapticEvent.SEGMENT_TICK
                    )
                    currentOnVolumeChange(clamped)
                    true
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val width = size.width.coerceAtLeast(1)
                    emitVolume(offset.x / width.toFloat(), isTap = true)
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val width = size.width.coerceAtLeast(1)
                        val initial = sanitizeUnitFraction(offset.x / width.toFloat())
                        isDragging = true
                        dragFraction = initial
                        lastBucket = volumeBucket(initial)
                        wasAtEdge = isEdgeFraction(initial)
                        haptics.perform(
                            if (wasAtEdge) HapticEvent.DRAG_SNAP else HapticEvent.SEGMENT_TICK
                        )
                        currentOnVolumeChange(initial)
                    },
                    onDragEnd = {
                        isDragging = false
                    },
                    onDragCancel = {
                        isDragging = false
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val width = size.width.coerceAtLeast(1)
                        emitVolume(change.position.x / width.toFloat(), isTap = false)
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val fillWidth = (size.width * displayVolume).coerceIn(0f, size.width)
            if (fillWidth > 1f) {
                val radiusPx = size.height / 2f
                drawRoundRect(
                    color = palette.accent.copy(alpha = 0.28f),
                    topLeft = Offset.Zero,
                    size = Size(width = fillWidth, height = size.height),
                    cornerRadius = CornerRadius(radiusPx, radiusPx)
                )
                val barW = 4.dp.toPx()
                val barH = (size.height * 0.42f).coerceAtLeast(10.dp.toPx())
                val barX = (fillWidth - barW - 8.dp.toPx()).coerceIn(6.dp.toPx(), (size.width - barW - 6.dp.toPx()).coerceAtLeast(6.dp.toPx()))
                if (fillWidth > 22.dp.toPx()) {
                    drawRoundRect(
                        color = palette.accent,
                        topLeft = Offset(x = barX, y = (size.height - barH) / 2f),
                        size = Size(width = barW, height = barH),
                        cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                VolumeIcon(
                    muted = displayVolume <= VOLUME_EDGE_EPSILON,
                    modifier = Modifier.size(20.dp),
                    tint = if (displayVolume <= VOLUME_EDGE_EPSILON) palette.textMuted else palette.textPrimary
                )
                Text(
                    text = "Volume",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Medium
                    ),
                    color = palette.textPrimary,
                    maxLines = 1
                )
            }
            Text(
                text = "$percent%",
                style = FmTabularNumberStyle.merge(MaterialTheme.typography.labelLarge).copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                ),
                color = if (displayVolume <= VOLUME_EDGE_EPSILON) palette.textMuted else palette.textPrimary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ConnectedQuickActionsBar(
    onStartRadio: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalAppPalette.current
    val outer = 20.dp
    val inner = 6.dp

    val leftShape = remember {
        MorphSafeRoundedCornerShape(
            topStart = outer,
            bottomStart = outer,
            topEnd = inner,
            bottomEnd = inner
        )
    }
    val middleShape = remember {
        MorphSafeRoundedCornerShape(
            topStart = inner,
            bottomStart = inner,
            topEnd = inner,
            bottomEnd = inner
        )
    }
    val rightShape = remember {
        MorphSafeRoundedCornerShape(
            topStart = inner,
            bottomStart = inner,
            topEnd = outer,
            bottomEnd = outer
        )
    }

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        ConnectedActionSegment(
            label = "Start radio",
            shape = leftShape,
            containerColor = palette.surfaceElevated,
            contentColor = palette.textPrimary,
            icon = {
                RadioIcon(
                    modifier = Modifier.size(20.dp),
                    tint = palette.accent
                )
            },
            onClick = onStartRadio,
            modifier = Modifier.weight(1f)
        )
        ConnectedActionSegment(
            label = "Add to playlist",
            shape = middleShape,
            containerColor = palette.surfaceElevated,
            contentColor = palette.textPrimary,
            icon = {
                PlusIcon(
                    modifier = Modifier.size(20.dp),
                    tint = palette.textPrimary
                )
            },
            onClick = onAddToPlaylist,
            modifier = Modifier.weight(1f)
        )
        ConnectedActionSegment(
            label = "Share",
            shape = rightShape,
            containerColor = palette.surfaceElevated,
            contentColor = palette.textPrimary,
            icon = {
                ShareIcon(
                    modifier = Modifier.size(19.dp),
                    tint = palette.textPrimary
                )
            },
            onClick = onShare,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ConnectedActionSegment(
    label: String,
    shape: Shape,
    containerColor: Color,
    contentColor: Color,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(shape)
            .springClickable(pressedScale = 0.96f, haptic = true, onClick = onClick)
            .background(containerColor)
            .padding(horizontal = 8.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier.size(24.dp),
            contentAlignment = Alignment.Center
        ) {
            icon()
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Medium
            ),
            color = contentColor,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TrackInfoIcon(
    modifier: Modifier = Modifier,
    tint: Color
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.09f
        drawCircle(
            color = tint,
            center = Offset(w * 0.50f, h * 0.50f),
            radius = w * 0.40f,
            style = Stroke(width = strokeW)
        )
        drawCircle(
            color = tint,
            center = Offset(w * 0.50f, h * 0.31f),
            radius = w * 0.055f
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.50f, h * 0.46f),
            end = Offset(w * 0.50f, h * 0.72f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun ThumbDownIcon(
    modifier: Modifier = Modifier,
    isFilled: Boolean,
    tint: Color
) {
    val thumbPath = remember { Path() }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.085f
        thumbPath.reset()
        thumbPath.moveTo(w * 0.28f, h * 0.20f)
        thumbPath.lineTo(w * 0.66f, h * 0.20f)
        thumbPath.cubicTo(w * 0.76f, h * 0.20f, w * 0.82f, h * 0.28f, w * 0.80f, h * 0.38f)
        thumbPath.lineTo(w * 0.76f, h * 0.54f)
        thumbPath.cubicTo(w * 0.74f, h * 0.60f, w * 0.68f, h * 0.62f, w * 0.60f, h * 0.62f)
        thumbPath.lineTo(w * 0.52f, h * 0.62f)
        thumbPath.lineTo(w * 0.46f, h * 0.80f)
        thumbPath.cubicTo(w * 0.44f, h * 0.86f, w * 0.37f, h * 0.84f, w * 0.36f, h * 0.78f)
        thumbPath.lineTo(w * 0.34f, h * 0.62f)
        thumbPath.lineTo(w * 0.28f, h * 0.62f)
        thumbPath.close()

        val style = if (isFilled) Fill else Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.14f, h * 0.20f),
            size = Size(w * 0.14f, h * 0.42f),
            cornerRadius = CornerRadius(w * 0.04f, w * 0.04f),
            style = style
        )
        drawPath(
            path = thumbPath,
            color = tint,
            style = style
        )
    }
}

@Composable
private fun BlockCircleIcon(
    modifier: Modifier = Modifier,
    tint: Color
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.09f
        val r = w * 0.38f
        drawCircle(
            color = tint,
            center = Offset(w * 0.50f, h * 0.50f),
            radius = r,
            style = Stroke(width = strokeW)
        )
        val offset = r * 0.707f
        drawLine(
            color = tint,
            start = Offset(w * 0.50f - offset, h * 0.50f - offset),
            end = Offset(w * 0.50f + offset, h * 0.50f + offset),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
    }
}

private fun sanitizeUnitFraction(value: Float): Float {
    return value.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
}

private fun isEdgeFraction(value: Float): Boolean {
    return value <= VOLUME_EDGE_EPSILON || value >= 1f - VOLUME_EDGE_EPSILON
}

private fun volumeBucket(value: Float): Int {
    return (sanitizeUnitFraction(value) * VOLUME_TICK_STEPS).roundToInt().coerceIn(0, VOLUME_TICK_STEPS)
}
