package com.fmmusic.client.ui

import androidx.activity.compose.BackHandler

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fmmusic.client.MusicApplication
import com.fmmusic.client.model.MusicTrack
import com.fmmusic.client.model.UserPlaylist

private val LibraryFilterOptions = listOf(
    "Tracks",
    "Playlists",
    "Artists",
    "Albums",
    "Podcasts"
)

private enum class LibrarySortOrder(val label: String) {
    DATE_ADDED("Date added"),
    TITLE_AZ("Title A–Z"),
    MOST_PLAYED("Most played")
}

private enum class SmartCollectionKind(
    val title: String,
    val subtitlePrefix: String,
    val accentTint: Color
) {
    LIKED(
        title = "Liked",
        subtitlePrefix = "Favorite songs",
        accentTint = Color(0xFFD1A3AE)
    ),
    DOWNLOADED(
        title = "Downloaded",
        subtitlePrefix = "Offline songs",
        accentTint = Color(0xFFD6C2A3)
    ),
    TOP_100(
        title = "My top 100",
        subtitlePrefix = "Your top songs",
        accentTint = Color(0xFFA7C4B5)
    ),
    CACHED(
        title = "Cached",
        subtitlePrefix = "Cached songs",
        accentTint = Color(0xFF9DB4CC)
    ),
    UPLOADED(
        title = "Uploaded",
        subtitlePrefix = "Your uploaded songs",
        accentTint = Color(0xFFB4AEC7)
    ),
    LOCAL(
        title = "Local Songs",
        subtitlePrefix = "Device & folders",
        accentTint = Color(0xFFA1A1AA)
    )
}

@Composable
fun LibraryScreen(
    allKnownTracks: List<MusicTrack>,
    favoriteTracks: List<MusicTrack>,
    downloadedTracks: List<MusicTrack>,
    listeningHistory: List<MusicTrack>,
    localTracks: List<MusicTrack> = emptyList(),
    discoveredLocalFolders: List<String> = emptyList(),
    selectedMediaFolders: Set<String> = emptySet(),
    selectedTreeUris: List<String> = emptyList(),
    hasLocalAudioPermission: Boolean = false,
    isScanningLocal: Boolean = false,
    playCounts: Map<String, Int>,
    cachedSizeBytes: Long,
    userPlaylists: List<UserPlaylist>,
    activeTrackId: String?,
    downloadedIds: Set<String> = emptySet(),
    downloadingIds: Set<String> = emptySet(),
    openLocalTrigger: Int = 0,
    isTabVisible: Boolean = true,
    listState: LazyListState = rememberLazyListState(),
    bottomContentPadding: Dp,
    onPlayTrack: (MusicTrack, List<MusicTrack>) -> Unit,
    onOpenTrackOptions: (MusicTrack) -> Unit,
    onCreatePlaylistClick: () -> Unit,
    onImportPlaylistClick: () -> Unit = {},
    onExportPlaylistClick: (UserPlaylist) -> Unit = {},
    onRenamePlaylistClick: (UserPlaylist) -> Unit,
    onDeletePlaylistClick: (UserPlaylist) -> Unit,
    onOpenSettingsClick: () -> Unit,
    onRequestAudioPermission: () -> Unit = {},
    onToggleMediaFolder: (String) -> Unit = {},
    onClearFolderFilters: () -> Unit = {},
    onAddCustomFolderClick: () -> Unit = {},
    onRemoveCustomFolder: (String) -> Unit = {},
    onRescanLocalClick: () -> Unit = {},
    onDownloadAllTracks: ((List<MusicTrack>) -> Unit)? = null,
    floatingTopBar: Boolean = true,
    onOpenWrapped: (() -> Unit)? = null,
    swipeSongGesture: Boolean = true,
    onPlayNext: ((MusicTrack) -> Unit)? = null,
    onEnqueueTrack: ((MusicTrack) -> Unit)? = null
) {
    val palette = LocalAppPalette.current
    val haptics = LocalAppHaptics.current
    val context = LocalContext.current
    val appSafe = context.applicationContext as? MusicApplication
    val handlePlayNext: (MusicTrack) -> Unit = { track ->
        when {
            onPlayNext != null -> onPlayNext(track)
            onEnqueueTrack != null -> onEnqueueTrack(track)
            else -> appSafe?.playbackManager?.playNext(track)
        }
    }
    val handleEnqueue: (MusicTrack) -> Unit = { track ->
        when {
            onEnqueueTrack != null -> onEnqueueTrack(track)
            else -> appSafe?.playbackManager?.enqueueTrack(track)
        }
    }

    var selectedFilter by remember { mutableStateOf<String?>(null) }
    var sortOrder by remember { mutableStateOf(LibrarySortOrder.DATE_ADDED) }
    var isGridView by remember { mutableStateOf(false) }
    var gridColumns by remember { mutableIntStateOf(2) }
    var showInlineSearch by remember { mutableStateOf(false) }
    var inlineQuery by remember { mutableStateOf("") }

    var activeSmartKind by remember { mutableStateOf<SmartCollectionKind?>(null) }
    var activeUserPlaylistId by remember { mutableStateOf<String?>(null) }

    androidx.compose.runtime.LaunchedEffect(openLocalTrigger) {
        if (openLocalTrigger > 0) {
            activeUserPlaylistId = null
            activeSmartKind = SmartCollectionKind.LOCAL
        }
    }

    BackHandler(
        enabled = isTabVisible && (
            activeSmartKind != null ||
                activeUserPlaylistId != null ||
                showInlineSearch ||
                selectedFilter != null
            )
    ) {
        when {
            activeSmartKind != null -> activeSmartKind = null
            activeUserPlaylistId != null -> activeUserPlaylistId = null
            showInlineSearch -> {
                showInlineSearch = false
                inlineQuery = ""
            }
            selectedFilter != null -> selectedFilter = null
        }
    }

    var activePlayCounts by remember { mutableStateOf(playCounts) }
    var activeHistory by remember { mutableStateOf(listeningHistory) }
    androidx.compose.runtime.LaunchedEffect(isTabVisible, playCounts, listeningHistory) {
        if (isTabVisible) {
            activePlayCounts = playCounts
            activeHistory = listeningHistory
        }
    }

    val top100Tracks = remember(allKnownTracks, activePlayCounts, activeHistory) {
        val ranked = allKnownTracks.sortedByDescending { activePlayCounts[it.id] ?: 0 }
        (activeHistory + ranked).distinctBy { it.id }.take(100)
    }

    val cachedTracks = remember(activeHistory) {
        activeHistory
    }

    val localTrackIds = remember(localTracks) {
        localTracks.mapTo(HashSet(localTracks.size.coerceAtLeast(4))) { it.id }
    }
    val uploadedTracks = remember(allKnownTracks, localTrackIds) {
        allKnownTracks.filter {
            it.id !in localTrackIds &&
                (it.id.startsWith("uploaded_") || it.streamUrl.startsWith("file://"))
        }
    }

    val sortedKnownTracks = remember(allKnownTracks, sortOrder, activePlayCounts, inlineQuery) {
        val q = inlineQuery.trim().lowercase()
        val filtered = if (q.isEmpty()) {
            allKnownTracks
        } else {
            allKnownTracks.filter {
                it.title.lowercase().contains(q) ||
                    it.artist.lowercase().contains(q) ||
                    it.album.lowercase().contains(q)
            }
        }
        when (sortOrder) {
            LibrarySortOrder.DATE_ADDED -> filtered
            LibrarySortOrder.TITLE_AZ -> filtered.sortedBy { it.title.lowercase() }
            LibrarySortOrder.MOST_PLAYED -> filtered.sortedByDescending { activePlayCounts[it.id] ?: 0 }
        }
    }

    val filteredUserPlaylists = remember(userPlaylists, inlineQuery) {
        val q = inlineQuery.trim().lowercase()
        if (q.isEmpty()) userPlaylists else userPlaylists.filter { it.name.lowercase().contains(q) }
    }

    val activePlaylist = userPlaylists.firstOrNull { it.id == activeUserPlaylistId }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
    ) {
        AnimatedContent(
            targetState = Pair(activeSmartKind, activePlaylist),
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val isDestinationDetail = targetState.first != null || targetState.second != null
                val isSourceRoot = initialState.first == null && initialState.second == null
                if (isDestinationDetail && isSourceRoot) {
                    (slideInHorizontally(tween(220)) { it / 5 } + fadeIn(tween(180))) togetherWith
                        (slideOutHorizontally(tween(220)) { -it / 8 } + fadeOut(tween(140)))
                } else {
                    (slideInHorizontally(tween(210)) { -it / 6 } + fadeIn(tween(180))) togetherWith
                        (slideOutHorizontally(tween(210)) { it / 5 } + fadeOut(tween(140)))
                }
            },
            label = "libraryNavTransition"
        ) { (kind, playlist) ->
            when {
            kind != null -> {
                val tracksForKind = when (kind) {
                    SmartCollectionKind.LIKED -> favoriteTracks
                    SmartCollectionKind.DOWNLOADED -> downloadedTracks
                    SmartCollectionKind.TOP_100 -> top100Tracks
                    SmartCollectionKind.CACHED -> cachedTracks
                    SmartCollectionKind.UPLOADED -> uploadedTracks
                    SmartCollectionKind.LOCAL -> localTracks
                }
                val detailSubtitle = when (kind) {
                    SmartCollectionKind.CACHED -> {
                        val mb = cachedSizeBytes / (1024f * 1024f)
                        "${tracksForKind.size} songs • ${"%.1f".format(java.util.Locale.US, mb)} MB cached"
                    }
                    SmartCollectionKind.DOWNLOADED ->
                        "${tracksForKind.size} songs • Saved in ${com.fmmusic.client.MusicApplication.PUBLIC_DOWNLOAD_FOLDER_DISPLAY}"
                    SmartCollectionKind.LOCAL ->
                        if (isScanningLocal) "Scanning device folders..." else "${tracksForKind.size} local audio files"
                    else -> "${tracksForKind.size} tracks"
                }
                LibraryDetailView(
                    title = kind.title,
                    subtitle = detailSubtitle,
                    accentColor = kind.accentTint,
                    tracks = tracksForKind,
                    activeTrackId = activeTrackId,
                    downloadedIds = downloadedIds,
                    downloadingIds = downloadingIds,
                    bottomContentPadding = bottomContentPadding,
                    onBack = { activeSmartKind = null },
                    onPlayTrack = { t -> onPlayTrack(t, tracksForKind) },
                    onShuffleAll = {
                        if (tracksForKind.isNotEmpty()) {
                            val shuffled = tracksForKind.shuffled()
                            onPlayTrack(shuffled.first(), shuffled)
                        }
                    },
                    onOpenTrackOptions = onOpenTrackOptions,
                    onDownloadAllTracks = if (kind != SmartCollectionKind.LOCAL && kind != SmartCollectionKind.DOWNLOADED) {
                        onDownloadAllTracks
                    } else null,
                    swipeSongGesture = swipeSongGesture,
                    onPlayNext = handlePlayNext,
                    onEnqueueTrack = handleEnqueue,
                    extraContentAboveTracks = if (kind == SmartCollectionKind.LOCAL) {
                        {
                            LocalSongsFolderPanel(
                                hasPermission = hasLocalAudioPermission,
                                isScanning = isScanningLocal,
                                discoveredFolders = discoveredLocalFolders,
                                selectedMediaFolders = selectedMediaFolders,
                                selectedTreeUris = selectedTreeUris,
                                onRequestPermission = onRequestAudioPermission,
                                onToggleMediaFolder = onToggleMediaFolder,
                                onClearFolderFilters = onClearFolderFilters,
                                onAddCustomFolderClick = onAddCustomFolderClick,
                                onRemoveCustomFolder = onRemoveCustomFolder,
                                onRescanClick = onRescanLocalClick
                            )
                        }
                    } else null
                )
            }

            playlist != null -> {
                LibraryDetailView(
                    title = playlist.name,
                    subtitle = "${playlist.tracks.size} songs in playlist",
                    accentColor = palette.accent,
                    tracks = playlist.tracks,
                    activeTrackId = activeTrackId,
                    downloadedIds = downloadedIds,
                    downloadingIds = downloadingIds,
                    bottomContentPadding = bottomContentPadding,
                    onBack = { activeUserPlaylistId = null },
                    onPlayTrack = { t -> onPlayTrack(t, playlist.tracks) },
                    onShuffleAll = {
                        if (playlist.tracks.isNotEmpty()) {
                            val shuffled = playlist.tracks.shuffled()
                            onPlayTrack(shuffled.first(), shuffled)
                        }
                    },
                    onOpenTrackOptions = onOpenTrackOptions,
                    onDownloadAllTracks = onDownloadAllTracks,
                    swipeSongGesture = swipeSongGesture,
                    onPlayNext = handlePlayNext,
                    onEnqueueTrack = handleEnqueue,
                    extraHeaderActionLabel = "Rename",
                    onExtraHeaderAction = { onRenamePlaylistClick(playlist) }
                )
            }

            else -> {
                val gridPinchModifier = if (isGridView) {
                    Modifier.pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var accumulatedZoom = 1f
                            do {
                                val event = awaitPointerEvent()
                                if (event.changes.count { it.pressed } >= 2) {
                                    val zoom = event.calculateZoom()
                                    if (zoom != 1f && zoom.isFinite()) {
                                        accumulatedZoom *= zoom
                                        if (accumulatedZoom > 1.25f) {
                                            val nextCols = (gridColumns - 1).coerceIn(2, 4)
                                            if (nextCols != gridColumns) {
                                                gridColumns = nextCols
                                                haptics.perform(HapticEvent.SEGMENT_TICK)
                                            }
                                            accumulatedZoom = 1f
                                        } else if (accumulatedZoom < 0.78f) {
                                            val nextCols = (gridColumns + 1).coerceIn(2, 4)
                                            if (nextCols != gridColumns) {
                                                gridColumns = nextCols
                                                haptics.perform(HapticEvent.SEGMENT_TICK)
                                            }
                                            accumulatedZoom = 1f
                                        }
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    }
                                } else {
                                    accumulatedZoom = 1f
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    }
                } else {
                    Modifier
                }
                Box(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .then(gridPinchModifier),
                        contentPadding = PaddingValues(
                            top = if (floatingTopBar) 66.dp else 0.dp,
                            bottom = bottomContentPadding + 104.dp
                        )
                    ) {
                    // Header
                    item {
                        if (!floatingTopBar) {
                            LibraryHeaderBar(
                                floating = false,
                                onOpenWrapped = onOpenWrapped?.let { open ->
                                    {
                                        haptics.perform(HapticEvent.PRESS)
                                        open()
                                    }
                                },
                                onOpenSettingsClick = {
                                    haptics.perform(HapticEvent.PRESS)
                                    onOpenSettingsClick()
                                }
                            )
                        }
                        Text(
                            text = "Library",
                            fontSize = 32.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.6).sp,
                            color = palette.textPrimary,
                            modifier = Modifier
                                .padding(horizontal = 16.dp)
                                .padding(top = if (floatingTopBar) 6.dp else 0.dp, bottom = 12.dp)
                        )
                    }

                    // Filter Pills (All, Playlists, Albums, Artists, Tracks, Podcasts)
                    item {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item(key = "lib_flt_ALL") {
                                val isSelected = selectedFilter == null
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (isSelected) palette.accent else palette.surfaceCard)
                                        .then(if (!isSelected) Modifier.border(1.dp, palette.borderSubtle, RoundedCornerShape(50)) else Modifier)
                                        .springClickable(pressedScale = 0.96f, haptic = false) {
                                            haptics.perform(HapticEvent.SEGMENT_TICK)
                                            selectedFilter = null
                                        }
                                        .padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (isSelected) CheckIcon(modifier = Modifier.size(13.dp), tint = palette.onAccent)
                                    Text(
                                        text = "All",
                                        fontSize = 13.sp,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (isSelected) palette.onAccent else palette.textPrimary
                                    )
                                }
                            }
                            items(LibraryFilterOptions, key = { "lib_flt_$it" }) { pill ->
                                val isSelected = selectedFilter == pill
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (isSelected) palette.accent else palette.surfaceCard)
                                        .then(if (!isSelected) Modifier.border(1.dp, palette.borderSubtle, RoundedCornerShape(50)) else Modifier)
                                        .springClickable(pressedScale = 0.96f, haptic = false) {
                                            haptics.perform(HapticEvent.SEGMENT_TICK)
                                            selectedFilter = if (isSelected) null else pill
                                        }
                                        .padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (isSelected) CheckIcon(modifier = Modifier.size(13.dp), tint = palette.onAccent)
                                    Text(
                                        text = pill,
                                        fontSize = 13.sp,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (isSelected) palette.onAccent else palette.textPrimary
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                    }

                    // Sort / Search / View-mode Sub-bar
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(palette.surfaceCard)
                                    .border(1.dp, palette.borderSubtle, RoundedCornerShape(50))
                                    .springClickable(pressedScale = 0.96f, haptic = false) {
                                        haptics.perform(HapticEvent.SEGMENT_TICK)
                                        val allOrders = LibrarySortOrder.entries
                                        val nextIdx = (sortOrder.ordinal + 1) % allOrders.size
                                        sortOrder = allOrders[nextIdx]
                                    }
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    text = sortOrder.label,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                                ChevronDownIcon(
                                    modifier = Modifier.size(13.dp),
                                    tint = palette.textSecondary
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (showInlineSearch) palette.accentContainer else palette.surfaceCard
                                        )
                                        .border(
                                            1.dp,
                                            if (showInlineSearch) palette.accent.copy(alpha = 0.45f) else palette.borderSubtle,
                                            CircleShape
                                        )
                                        .springClickable(pressedScale = 0.94f, haptic = false) {
                                            haptics.perform(HapticEvent.PRESS)
                                            showInlineSearch = !showInlineSearch
                                            if (!showInlineSearch) inlineQuery = ""
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    SearchIcon(
                                        modifier = Modifier.size(17.dp),
                                        tint = if (showInlineSearch) palette.accent else palette.textPrimary
                                    )
                                }

                                if (isGridView) {
                                    Box(
                                        modifier = Modifier
                                            .height(36.dp)
                                            .clip(RoundedCornerShape(50))
                                            .background(palette.surfaceCard)
                                            .border(1.dp, palette.borderSubtle, RoundedCornerShape(50))
                                            .springClickable(pressedScale = 0.94f, haptic = false) {
                                                gridColumns = when (gridColumns) {
                                                    2 -> 3
                                                    3 -> 4
                                                    else -> 2
                                                }
                                                haptics.perform(HapticEvent.SEGMENT_TICK)
                                            }
                                            .padding(horizontal = 10.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "${gridColumns}×",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.textPrimary,
                                            style = FmTabularNumberStyle
                                        )
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(palette.surfaceCard)
                                        .border(1.dp, palette.borderSubtle, CircleShape)
                                        .springClickable(pressedScale = 0.94f, haptic = false) {
                                            haptics.perform(HapticEvent.PRESS)
                                            isGridView = !isGridView
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isGridView) {
                                        ListViewIcon(modifier = Modifier.size(17.dp), tint = palette.textPrimary)
                                    } else {
                                        GridViewIcon(modifier = Modifier.size(17.dp), tint = palette.textPrimary)
                                    }
                                }
                            }
                        }

                        if (showInlineSearch) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 10.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(palette.surfaceCard)
                                    .border(1.dp, palette.accent.copy(alpha = 0.5f), RoundedCornerShape(50))
                                    .padding(horizontal = 16.dp, vertical = 11.dp)
                            ) {
                                if (inlineQuery.isEmpty()) {
                                    Text(
                                        text = "Filter your library...",
                                        color = palette.textMuted,
                                        fontSize = 14.sp
                                    )
                                }
                                BasicTextField(
                                    value = inlineQuery,
                                    onValueChange = { inlineQuery = it },
                                    singleLine = true,
                                    textStyle = TextStyle(color = palette.textPrimary, fontSize = 14.sp),
                                    cursorBrush = SolidColor(palette.accent),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    // Stats & Wrapped Quick Card (when wired)
                    if (onOpenWrapped != null && (selectedFilter == null || selectedFilter == "Playlists")) {
                        item(key = "lib_wrapped_quick") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .padding(bottom = 12.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(palette.accentContainer)
                                    .border(1.dp, palette.accent.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                                    .springClickable(pressedScale = 0.98f, haptic = false) {
                                        haptics.perform(HapticEvent.PRESS)
                                        onOpenWrapped()
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(palette.accent),
                                    contentAlignment = Alignment.Center
                                ) {
                                    ChartIcon(modifier = Modifier.size(19.dp), tint = palette.onAccent)
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Stats & Wrapped",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.textPrimary
                                    )
                                    Text(
                                        text = "Your listening recap & top picks",
                                        fontSize = 12.sp,
                                        color = palette.textSecondary
                                    )
                                }
                                ChevronRightIcon(modifier = Modifier.size(18.dp), tint = palette.accent)
                            }
                        }
                    }

                    // Clean stacked collection rows
                    if (selectedFilter == null || selectedFilter == "Playlists") {
                        item {
                            val cachedMb = cachedSizeBytes / (1024f * 1024f)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                SmartAutoPlaylistBentoCard(
                                    kind = SmartCollectionKind.LIKED,
                                    metaText = "${favoriteTracks.size} songs",
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        haptics.perform(HapticEvent.PRESS)
                                        activeSmartKind = SmartCollectionKind.LIKED
                                    }
                                ) {
                                    HeartIcon(modifier = Modifier.size(20.dp), tint = palette.textPrimary, isFilled = false)
                                }
                                SmartAutoPlaylistBentoCard(
                                    kind = SmartCollectionKind.LOCAL,
                                    metaText = "${localTracks.size} songs",
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        haptics.perform(HapticEvent.PRESS)
                                        activeSmartKind = SmartCollectionKind.LOCAL
                                    }
                                ) {
                                    FolderIcon(modifier = Modifier.size(20.dp), tint = palette.textPrimary)
                                }
                                SmartAutoPlaylistBentoCard(
                                    kind = SmartCollectionKind.DOWNLOADED,
                                    metaText = "${downloadedTracks.size} offline songs",
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        haptics.perform(HapticEvent.PRESS)
                                        activeSmartKind = SmartCollectionKind.DOWNLOADED
                                    }
                                ) {
                                    DownloadIcon(modifier = Modifier.size(20.dp), tint = palette.textPrimary)
                                }
                                SmartAutoPlaylistBentoCard(
                                    kind = SmartCollectionKind.TOP_100,
                                    metaText = "${top100Tracks.size} top tracks",
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        haptics.perform(HapticEvent.PRESS)
                                        activeSmartKind = SmartCollectionKind.TOP_100
                                    }
                                ) {
                                    ChartIcon(modifier = Modifier.size(20.dp), tint = palette.textPrimary)
                                }
                                SmartAutoPlaylistBentoCard(
                                    kind = SmartCollectionKind.CACHED,
                                    metaText = "${"%.1f".format(java.util.Locale.US, cachedMb)} MB cached",
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        haptics.perform(HapticEvent.PRESS)
                                        activeSmartKind = SmartCollectionKind.CACHED
                                    }
                                ) {
                                    CacheSyncIcon(modifier = Modifier.size(20.dp), tint = palette.textPrimary)
                                }
                                SmartAutoPlaylistBentoCard(
                                    kind = SmartCollectionKind.UPLOADED,
                                    metaText = "${uploadedTracks.size} uploaded songs",
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        haptics.perform(HapticEvent.PRESS)
                                        activeSmartKind = SmartCollectionKind.UPLOADED
                                    }
                                ) {
                                    CloudUploadIcon(modifier = Modifier.size(20.dp), tint = palette.textPrimary)
                                }
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                        }

                        // Custom User Playlists
                        if (filteredUserPlaylists.isNotEmpty()) {
                            item {
                                Text(
                                    text = "Your playlists",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.textPrimary,
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                                )
                            }
                            items(filteredUserPlaylists, key = { "upl_${it.id}" }) { playlist ->
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 5.dp)
                                        .clickable { activeUserPlaylistId = playlist.id },
                                    shape = RoundedCornerShape(16.dp),
                                    color = palette.surfaceCard,
                                    border = androidx.compose.foundation.BorderStroke(1.dp, palette.borderSubtle)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        val coverUrl = playlist.tracks.firstOrNull()?.resolvedThumbnailUrl ?: ""
                                        TrackArtworkImage(
                                            url = coverUrl,
                                            contentDescription = playlist.name,
                                            modifier = Modifier.size(54.dp),
                                            cornerRadius = 12.dp
                                        )
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = playlist.name,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = palette.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${playlist.tracks.size} songs",
                                                fontSize = 12.sp,
                                                color = palette.textSecondary
                                            )
                                        }
                                        Text(
                                            text = "Export",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.textPrimary,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(palette.surfaceElevated)
                                                .border(1.dp, palette.borderSubtle, RoundedCornerShape(50))
                                                .clickable { onExportPlaylistClick(playlist) }
                                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Edit",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.accent,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(palette.accentContainer)
                                                .clickable { onRenamePlaylistClick(playlist) }
                                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Box(
                                            modifier = Modifier
                                                .size(28.dp)
                                                .clip(CircleShape)
                                                .clickable { onDeletePlaylistClick(playlist) },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            CloseIcon(modifier = Modifier.size(13.dp), tint = palette.textMuted)
                                        }
                                    }
                                }
                            }
                            item { Spacer(modifier = Modifier.height(16.dp)) }
                        }
                    }

                    // Filtered View Body for Tracks / Artists / Albums / Podcasts (or All Tracks bottom section)
                    when (selectedFilter) {
                        "Artists" -> {
                            val byArtist = sortedKnownTracks.groupBy { it.artist }.entries.toList()
                            items(byArtist, key = { "art_${it.key}" }) { (artist, artistTracks) ->
                                LibraryGroupRow(
                                    title = artist,
                                    subtitle = "${artistTracks.size} tracks",
                                    artUrl = artistTracks.firstOrNull()?.resolvedThumbnailUrl ?: "",
                                    onClick = { onPlayTrack(artistTracks.first(), artistTracks) }
                                )
                            }
                        }

                        "Albums" -> {
                            val byAlbum = sortedKnownTracks.groupBy { it.album.ifBlank { "Singles" } }.entries.toList()
                            items(byAlbum, key = { "alb_${it.key}" }) { (albumName, albumTracks) ->
                                LibraryGroupRow(
                                    title = albumName,
                                    subtitle = "${albumTracks.firstOrNull()?.artist ?: ""} • ${albumTracks.size} tracks",
                                    artUrl = albumTracks.firstOrNull()?.resolvedThumbnailUrl ?: "",
                                    onClick = { onPlayTrack(albumTracks.first(), albumTracks) }
                                )
                            }
                        }

                        "Podcasts" -> {
                            val podTracks = sortedKnownTracks.filter { it.isPodcast }
                            if (podTracks.isEmpty()) {
                                item {
                                    LibraryEmptyStateCard(
                                        title = "No saved podcast episodes yet",
                                        subtitle = "Explore Podcasts on the Home mood bar or Search to play episodes."
                                    )
                                }
                            } else {
                                itemsIndexed(podTracks, key = { idx, t -> "pod_${idx}_${t.id}" }) { _, track ->
                                    LibraryTrackListRow(
                                        track = track,
                                        isActive = track.id == activeTrackId,
                                        onClick = { onPlayTrack(track, podTracks) },
                                        onMoreClick = { onOpenTrackOptions(track) },
                                        swipeEnabled = swipeSongGesture,
                                        onPlayNext = { handlePlayNext(track) },
                                        onEnqueue = { handleEnqueue(track) }
                                    )
                                }
                            }
                        }

                        "Playlists" -> Unit // Already displayed Smart Bento Cards + Custom Playlists above

                        else -> {
                            // Tracks or All view
                            item {
                                Text(
                                    text = if (selectedFilter == "Tracks") "All Tracks (${sortedKnownTracks.size})" else "Recent & Saved Tracks",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.textPrimary,
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                                )
                            }
                            if (isGridView) {
                                val cols = gridColumns.coerceIn(2, 4)
                                val rows = sortedKnownTracks.chunked(cols)
                                val hPad = if (cols >= 4) 16.dp else 20.dp
                                val gap = if (cols >= 4) 8.dp else if (cols == 3) 10.dp else 12.dp
                                val artRadius = if (cols >= 4) 10.dp else if (cols == 3) 12.dp else 16.dp
                                val titleSize = if (cols >= 4) 11.sp else if (cols == 3) 12.sp else 13.sp
                                val artistSize = if (cols >= 4) 10.sp else 11.sp
                                itemsIndexed(rows, key = { idx, row -> "lgrid_${cols}_${idx}_${row.first().id}" }) { _, row ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = hPad, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(gap)
                                    ) {
                                        row.forEach { track ->
                                            Column(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(artRadius))
                                                    .clickable { onPlayTrack(track, sortedKnownTracks) }
                                            ) {
                                                TrackArtworkImage(
                                                    url = track.resolvedThumbnailUrl,
                                                    contentDescription = track.title,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .aspectRatio(1f),
                                                    cornerRadius = artRadius
                                                )
                                                Spacer(modifier = Modifier.height(6.dp))
                                                Text(
                                                    text = track.title,
                                                    fontSize = titleSize,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = if (track.id == activeTrackId) palette.accent else palette.textPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = track.artist,
                                                    fontSize = artistSize,
                                                    color = palette.textSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        repeat(cols - row.size) { Spacer(modifier = Modifier.weight(1f)) }
                                    }
                                }
                            } else {
                                itemsIndexed(sortedKnownTracks, key = { idx, t -> "lib_t_${idx}_${t.id}" }) { _, track ->
                                    LibraryTrackListRow(
                                        track = track,
                                        isActive = track.id == activeTrackId,
                                        onClick = { onPlayTrack(track, sortedKnownTracks) },
                                        onMoreClick = { onOpenTrackOptions(track) },
                                        swipeEnabled = swipeSongGesture,
                                        onPlayNext = { handlePlayNext(track) },
                                        onEnqueue = { handleEnqueue(track) }
                                    )
                                }
                            }
                            }
                        }
                    }

                    if (floatingTopBar) {
                        LibraryHeaderBar(
                            floating = true,
                            modifier = Modifier.align(Alignment.TopCenter),
                            onOpenWrapped = onOpenWrapped?.let { open ->
                                {
                                    haptics.perform(HapticEvent.PRESS)
                                    open()
                                }
                            },
                            onOpenSettingsClick = {
                                haptics.perform(HapticEvent.PRESS)
                                onOpenSettingsClick()
                            }
                        )
                    }
                }
            }
        }
        }

        // Floating "Import" + "+ New playlist" tonal actions on main Library root
        if (activeSmartKind == null && activeUserPlaylistId == null) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = bottomContentPadding + 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = palette.surfaceElevated,
                    border = BorderStroke(1.dp, palette.borderSubtle),
                    shadowElevation = if (palette.isLight) 4.dp else 6.dp
                ) {
                    Row(
                        modifier = Modifier
                            .height(46.dp)
                            .clip(RoundedCornerShape(50))
                            .springClickable(pressedScale = 0.96f, haptic = false) {
                                haptics.perform(HapticEvent.PRESS)
                                onImportPlaylistClick()
                            }
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CloudUploadIcon(modifier = Modifier.size(16.dp), tint = palette.textPrimary)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Import",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = palette.accent,
                    shadowElevation = if (palette.isLight) 4.dp else 6.dp
                ) {
                    Row(
                        modifier = Modifier
                            .height(46.dp)
                            .clip(RoundedCornerShape(50))
                            .springClickable(pressedScale = 0.96f, haptic = false) {
                                haptics.perform(HapticEvent.PRESS)
                                onCreatePlaylistClick()
                            }
                            .padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PlusIcon(modifier = Modifier.size(16.dp), tint = palette.onAccent)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "New playlist",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.onAccent,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryHeaderBar(
    floating: Boolean,
    modifier: Modifier = Modifier,
    onOpenWrapped: (() -> Unit)? = null,
    onOpenSettingsClick: () -> Unit
) {
    val palette = LocalAppPalette.current
    val pillShape = RoundedCornerShape(50)
    val pillBg = if (palette.isLight) {
        palette.surfaceCard.copy(alpha = 0.94f)
    } else {
        palette.surfaceElevated.copy(alpha = 0.90f)
    }
    val pillElevation = if (floating) {
        if (palette.isLight) 4.dp else 6.dp
    } else {
        0.dp
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        if (floating) {
            Surface(
                shape = pillShape,
                color = pillBg,
                border = BorderStroke(1.dp, palette.borderSubtle),
                shadowElevation = pillElevation
            ) {
                Row(
                    modifier = Modifier
                        .height(42.dp)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FmBrandMark(modifier = Modifier.size(22.dp), tint = palette.textPrimary)
                    Text(
                        text = "FM Music",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )
                }
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FmBrandMark(modifier = Modifier.size(24.dp), tint = palette.textPrimary)
                Text(
                    text = "FM Music",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(if (floating) 8.dp else 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onOpenWrapped != null) {
                LibraryCirclePillButton(floating = floating, onClick = onOpenWrapped) {
                    ChartIcon(modifier = Modifier.size(19.dp), tint = palette.accent)
                }
            }
            LibraryCirclePillButton(floating = floating, onClick = onOpenSettingsClick) {
                PersonProfileIcon(modifier = Modifier.size(19.dp), tint = palette.textPrimary)
            }
        }
    }
}

@Composable
private fun LibraryCirclePillButton(
    floating: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val palette = LocalAppPalette.current
    if (floating) {
        Surface(
            shape = CircleShape,
            color = if (palette.isLight) palette.surfaceCard.copy(alpha = 0.94f) else palette.surfaceElevated.copy(alpha = 0.90f),
            border = BorderStroke(1.dp, palette.borderSubtle),
            shadowElevation = if (palette.isLight) 4.dp else 6.dp
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .springClickable(pressedScale = 0.94f, haptic = false, onClick = onClick),
                contentAlignment = Alignment.Center
            ) {
                content()
            }
        }
    } else {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .springClickable(pressedScale = 0.94f, haptic = false, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            content()
        }
    }
}

@Composable
private fun SmartAutoPlaylistBentoCard(
    kind: SmartCollectionKind,
    metaText: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    iconContent: @Composable () -> Unit
) {
    val palette = LocalAppPalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .springClickable(pressedScale = 0.98f, haptic = false, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(palette.surfaceCard)
                .border(1.dp, palette.borderSubtle, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            iconContent()
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = kind.title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = metaText,
                fontSize = 12.sp,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = FmTabularNumberStyle
            )
        }
        ChevronRightIcon(modifier = Modifier.size(18.dp), tint = palette.textMuted)
    }
}

@Composable
private fun LibraryGroupRow(
    title: String,
    subtitle: String,
    artUrl: String,
    onClick: () -> Unit
) {
    val palette = LocalAppPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TrackArtworkImage(
            url = artUrl,
            contentDescription = title,
            modifier = Modifier.size(56.dp),
            cornerRadius = 12.dp
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        ChevronRightIcon(modifier = Modifier.size(18.dp), tint = palette.textMuted)
    }
}

@Composable
private fun LibraryTrackListRow(
    track: MusicTrack,
    isActive: Boolean,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    swipeEnabled: Boolean = true,
    onPlayNext: (() -> Unit)? = null,
    onEnqueue: (() -> Unit)? = null
) {
    val palette = LocalAppPalette.current
    SwipeSongRow(
        enabled = swipeEnabled && (onPlayNext != null || onEnqueue != null),
        onSwipeRight = onPlayNext,
        onSwipeLeft = onEnqueue
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TrackArtworkImage(
                url = track.resolvedThumbnailUrl,
                contentDescription = track.title,
                modifier = Modifier.size(54.dp),
                cornerRadius = 12.dp
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isActive) palette.accent else palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${track.artist} • ${track.durationFormatted}",
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = FmTabularNumberStyle
                )
            }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onMoreClick),
                contentAlignment = Alignment.Center
            ) {
                MoreVertIcon(modifier = Modifier.size(18.dp), tint = palette.textSecondary)
            }
        }
    }
}

@Composable
private fun LibraryEmptyStateCard(title: String, subtitle: String) {
    val palette = LocalAppPalette.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        shape = RoundedCornerShape(20.dp),
        color = palette.surfaceCard,
        border = androidx.compose.foundation.BorderStroke(1.dp, palette.borderSubtle)
    ) {
        Column(
            modifier = Modifier.padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = palette.textSecondary
            )
        }
    }
}

@Composable
private fun LibraryDetailView(
    title: String,
    subtitle: String,
    accentColor: Color,
    tracks: List<MusicTrack>,
    activeTrackId: String?,
    downloadedIds: Set<String> = emptySet(),
    downloadingIds: Set<String> = emptySet(),
    bottomContentPadding: Dp,
    onBack: () -> Unit,
    onPlayTrack: (MusicTrack) -> Unit,
    onShuffleAll: () -> Unit,
    onOpenTrackOptions: (MusicTrack) -> Unit,
    onDownloadAllTracks: ((List<MusicTrack>) -> Unit)? = null,
    extraHeaderActionLabel: String? = null,
    onExtraHeaderAction: (() -> Unit)? = null,
    extraContentAboveTracks: (@Composable () -> Unit)? = null,
    swipeSongGesture: Boolean = true,
    onPlayNext: ((MusicTrack) -> Unit)? = null,
    onEnqueueTrack: ((MusicTrack) -> Unit)? = null
) {
    val palette = LocalAppPalette.current
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = bottomContentPadding + 36.dp)
    ) {
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                accentColor.copy(alpha = 0.14f),
                                palette.background
                            )
                        )
                    )
                    .padding(horizontal = 16.dp, vertical = 16.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .springClickable(pressedScale = 0.96f, onClick = onBack),
                            contentAlignment = Alignment.Center
                        ) {
                            BackArrowIcon(modifier = Modifier.size(22.dp), tint = palette.textPrimary)
                        }
                        if (extraHeaderActionLabel != null && onExtraHeaderAction != null) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(palette.surfaceCard)
                                    .border(1.dp, palette.borderSubtle, RoundedCornerShape(50))
                                    .clickable(onClick = onExtraHeaderAction)
                                    .padding(horizontal = 14.dp, vertical = 7.dp)
                            ) {
                                Text(
                                    text = extraHeaderActionLabel,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(18.dp))
                    Text(
                        text = title,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = palette.textPrimary
                    )
                    Text(
                        text = subtitle,
                        fontSize = 13.sp,
                        color = palette.textSecondary
                    )
                    Spacer(modifier = Modifier.height(16.dp))

                    val remainingToDownload = tracks.count { !downloadedIds.contains(it.id) }
                    val isBulkDownloading = tracks.any { downloadingIds.contains(it.id) }
                    val allOffline = tracks.isNotEmpty() && remainingToDownload == 0
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        item {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(palette.accent)
                                    .clickable {
                                        tracks.firstOrNull()?.let(onPlayTrack)
                                    }
                                    .padding(horizontal = 18.dp, vertical = 10.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    PlayIcon(modifier = Modifier.size(16.dp), tint = palette.onAccent)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Play all",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.onAccent
                                    )
                                }
                            }
                        }
                        item {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(palette.surfaceCard)
                                    .border(1.dp, palette.borderSubtle, RoundedCornerShape(50))
                                    .clickable(onClick = onShuffleAll)
                                    .padding(horizontal = 18.dp, vertical = 10.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    ShuffleIcon(modifier = Modifier.size(16.dp), tint = palette.textPrimary)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Shuffle",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textPrimary
                                    )
                                }
                            }
                        }
                        if (onDownloadAllTracks != null && tracks.isNotEmpty()) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (allOffline) palette.accentContainer else palette.surfaceCard)
                                        .border(
                                            1.dp,
                                            if (allOffline) palette.accent.copy(alpha = 0.5f) else palette.borderSubtle,
                                            RoundedCornerShape(50)
                                        )
                                        .clickable(enabled = !allOffline && !isBulkDownloading) {
                                            onDownloadAllTracks(tracks)
                                        }
                                        .padding(horizontal = 16.dp, vertical = 10.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (allOffline) {
                                            CheckIcon(modifier = Modifier.size(15.dp), tint = palette.accent)
                                        } else {
                                            DownloadIcon(modifier = Modifier.size(15.dp), tint = palette.textPrimary)
                                        }
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = when {
                                                allOffline -> "All offline"
                                                isBulkDownloading -> "Downloading..."
                                                else -> "Download all ($remainingToDownload)"
                                            },
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (allOffline) palette.accent else palette.textPrimary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (extraContentAboveTracks != null) {
            item {
                extraContentAboveTracks()
            }
        }

        if (tracks.isEmpty()) {
            item {
                LibraryEmptyStateCard(
                    title = "No songs in $title yet",
                    subtitle = "Tracks matching this collection will appear here."
                )
            }
        } else {
            itemsIndexed(tracks, key = { idx, t -> "det_${title}_${idx}_${t.id}" }) { _, track ->
                LibraryTrackListRow(
                    track = track,
                    isActive = track.id == activeTrackId,
                    onClick = { onPlayTrack(track) },
                    onMoreClick = { onOpenTrackOptions(track) },
                    swipeEnabled = swipeSongGesture,
                    onPlayNext = onPlayNext?.let { cb -> { cb(track) } },
                    onEnqueue = onEnqueueTrack?.let { cb -> { cb(track) } }
                )
            }
        }
    }
}

@Composable
private fun LocalSongsFolderPanel(
    hasPermission: Boolean,
    isScanning: Boolean,
    discoveredFolders: List<String>,
    selectedMediaFolders: Set<String>,
    selectedTreeUris: List<String>,
    onRequestPermission: () -> Unit,
    onToggleMediaFolder: (String) -> Unit,
    onClearFolderFilters: () -> Unit,
    onAddCustomFolderClick: () -> Unit,
    onRemoveCustomFolder: (String) -> Unit,
    onRescanClick: () -> Unit
) {
    val palette = LocalAppPalette.current
    val isAutoAll = selectedMediaFolders.isEmpty() && selectedTreeUris.isEmpty()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (!hasPermission) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.surfaceCard)
                    .border(1.dp, palette.borderSubtle, RoundedCornerShape(14.dp))
                    .padding(16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Scan device songs",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "Allow audio permission to auto-scan the device, or choose one or more specific folders manually.",
                        fontSize = 12.sp,
                        color = palette.textSecondary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(palette.accent)
                                .clickable(onClick = onRequestPermission)
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text("Allow Audio Access", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.onAccent)
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(palette.surfaceElevated)
                                .border(1.dp, palette.borderSubtle, RoundedCornerShape(50))
                                .clickable(onClick = onAddCustomFolderClick)
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text("+ Pick Folder", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (isAutoAll) "Scanning: All device folders" else "Selected folders",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textSecondary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(palette.surfaceCard)
                        .border(1.dp, palette.borderSubtle, RoundedCornerShape(50))
                        .clickable(enabled = !isScanning, onClick = onRescanClick)
                        .padding(horizontal = 11.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = if (isScanning) "Scanning..." else "Rescan",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(palette.accentContainer)
                        .border(1.dp, palette.accent.copy(alpha = 0.45f), RoundedCornerShape(50))
                        .clickable(onClick = onAddCustomFolderClick)
                        .padding(horizontal = 11.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "+ Add Folder",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.accent
                    )
                }
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (isAutoAll) palette.accent else palette.surfaceCard)
                        .border(
                            1.dp,
                            if (isAutoAll) palette.accent else palette.borderSubtle,
                            RoundedCornerShape(50)
                        )
                        .clickable(onClick = onClearFolderFilters)
                        .padding(horizontal = 13.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = "All Folders (Auto)",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isAutoAll) palette.onAccent else palette.textPrimary
                    )
                }
            }
            items(discoveredFolders, key = { "mf_$it" }) { folder ->
                val picked = folder in selectedMediaFolders
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (picked) palette.accent else palette.surfaceCard)
                        .border(
                            1.dp,
                            if (picked) palette.accent else palette.borderSubtle,
                            RoundedCornerShape(50)
                        )
                        .clickable { onToggleMediaFolder(folder) }
                        .padding(horizontal = 13.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = folder,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (picked) palette.onAccent else palette.textPrimary
                    )
                }
            }
            items(selectedTreeUris, key = { "saf_$it" }) { uriStr ->
                val label = com.fmmusic.client.data.LocalMusicRepository.formatTreeUriDisplayName(uriStr)
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(palette.accent)
                        .clickable { onRemoveCustomFolder(uriStr) }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    FolderIcon(modifier = Modifier.size(13.dp), tint = palette.onAccent)
                    Text(
                        text = "$label ×",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.onAccent
                    )
                }
            }
        }
    }
}
