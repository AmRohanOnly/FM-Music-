package com.fmmusic.client.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fmmusic.client.model.DailyMixShelf
import com.fmmusic.client.model.MusicTrack
import com.fmmusic.client.model.PlaybackUiState
import com.fmmusic.client.model.ResumeProgressEntry
import com.fmmusic.client.model.isTrackBlocked
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val HomeMoodFilters = listOf(
    "Chill",
    "Workout",
    "Lo-Fi",
    "Energize",
    "Focus",
    "Party",
    "Commute",
    "Feel good",
    "Romance"
)

private data class MoodGenreTileSpec(
    val title: String,
    val query: String,
    val barColor: Color
)

private val MoodGenreTiles = listOf(
    MoodGenreTileSpec("Hindi Hits", "Arijit Singh Hindi hits", Color(0xFFD1A3AE)),
    MoodGenreTileSpec("Feel good", "feel good upbeat pop", Color(0xFFD6C2A3)),
    MoodGenreTileSpec("Chill Vibes", "chill lofi beats", Color(0xFFA7C4B5)),
    MoodGenreTileSpec("Romance", "romantic Bollywood songs", Color(0xFFC9A6B5)),
    MoodGenreTileSpec("Energize", "workout phonk energize", Color(0xFFB5BEA3)),
    MoodGenreTileSpec("Podcasts", "music podcast episode", Color(0xFF9DB4CC)),
    MoodGenreTileSpec("Punjabi Pulse", "Punjabi hits Karan Aujla", Color(0xFFCC9A87)),
    MoodGenreTileSpec("Focus", "deep focus ambient instrumental", Color(0xFF9E9EA7)),
    MoodGenreTileSpec("Late Night", "late night midnight slow", Color(0xFFB4AEC7)),
    MoodGenreTileSpec("Indie Gems", "indie acoustic warm", Color(0xFF97B9B6)),
    MoodGenreTileSpec("Commute", "drive commute synthwave", Color(0xFFC9C09A)),
    MoodGenreTileSpec("Party", "party dance club mix", Color(0xFFC99DA3))
)

private sealed interface SpeedDialSlot {
    data class TrackItem(val track: MusicTrack) : SpeedDialSlot
    data object RandomizeTile : SpeedDialSlot
}

private val PillShape = RoundedCornerShape(50)
private val SpeedDialTileShape = RoundedCornerShape(12.dp)
private val SquareCardShape = RoundedCornerShape(14.dp)
private val MoodTileShape = RoundedCornerShape(12.dp)

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    catalogTracks: List<MusicTrack>,
    localTracks: List<MusicTrack> = emptyList(),
    isLoadingHome: Boolean = false,
    favoriteTracks: List<MusicTrack>,
    listeningHistory: List<MusicTrack>,
    suggestedTracks: List<MusicTrack>,
    spotifySuggestions: List<MusicTrack> = emptyList(),
    isGenuineSpotifySuggestions: Boolean = false,
    spotifyPlaylistLabel: String? = null,
    continueListening: List<ResumeProgressEntry> = emptyList(),
    onRepeatTracks: List<MusicTrack> = emptyList(),
    forgottenFavorites: List<MusicTrack> = emptyList(),
    dailyMixes: List<DailyMixShelf> = emptyList(),
    followedArtists: Set<String> = emptySet(),
    blockedTrackIds: Set<String> = emptySet(),
    blockedArtists: Set<String> = emptySet(),
    chartsRegion: String = "ZZ",
    regionalCharts: List<MusicTrack> = emptyList(),
    isLoadingCharts: Boolean = false,
    showContinueListening: Boolean = true,
    showPersonalMixes: Boolean = true,
    showRegionalCharts: Boolean = true,
    showMoodTiles: Boolean = true,
    onSelectChartsRegion: (String) -> Unit = {},
    onResumeTrack: (ResumeProgressEntry) -> Unit = {},
    onDismissContinue: (String) -> Unit = {},
    onOpenArtist: (String) -> Unit = {},
    activeTrackId: String?,
    autoplayEnabled: Boolean,
    isTabVisible: Boolean = true,
    listState: LazyListState = rememberLazyListState(),
    selectedMood: String?,
    moodTracks: List<MusicTrack>,
    isLoadingMood: Boolean,
    updateAvailable: Boolean,
    notificationsAllowed: Boolean = true,
    onEnableNotifications: () -> Unit = {},
    bottomContentPadding: Dp,
    onSelectMood: (String?) -> Unit,
    onPlayTrack: (MusicTrack, List<MusicTrack>) -> Unit,
    onEnqueueTrack: (MusicTrack) -> Unit,
    onToggleAutoplay: () -> Unit,
    onShuffleMix: (List<MusicTrack>) -> Unit,
    onOpenTrackOptions: (MusicTrack) -> Unit,
    onOpenHistory: () -> Unit,
    onOpenCommunity: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenImportPlaylist: () -> Unit = {},
    onOpenLocalLibrary: () -> Unit = {},
    onFocusSearch: () -> Unit = {},
    onRunMoodSearch: (String) -> Unit,
    floatingTopBar: Boolean = true,
    onOpenWrapped: (() -> Unit)? = null,
    onRefresh: (() -> Unit)? = null,
    isRefreshing: Boolean = false,
    swipeSongGesture: Boolean = true,
    onPlayNext: ((MusicTrack) -> Unit)? = null
) {
    val palette = LocalAppPalette.current
    val haptics = LocalAppHaptics.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val pullRefreshState = rememberPullToRefreshState()
    var homeScopeMode by remember { mutableStateOf("FOR_YOU") }
    var rollGeneration by remember { mutableIntStateOf(0) }
    val favoriteTrackIds = remember(favoriteTracks) {
        favoriteTracks.mapTo(HashSet(favoriteTracks.size.coerceAtLeast(4))) { it.id }
    }

    val latestHistory by rememberUpdatedState(listeningHistory)
    var pinnedHistory by remember { mutableStateOf(listeningHistory) }
    LaunchedEffect(isTabVisible) {
        if (isTabVisible && pinnedHistory != latestHistory) {
            pinnedHistory = latestHistory
        }
    }

    val combinedPool = remember(catalogTracks, favoriteTracks, pinnedHistory, blockedTrackIds, blockedArtists) {
        (pinnedHistory + favoriteTracks + catalogTracks)
            .distinctBy { it.id }
            .filterNot { isTrackBlocked(it, blockedTrackIds, blockedArtists) }
    }

    val visibleSuggestedTracks = remember(suggestedTracks, blockedTrackIds, blockedArtists) {
        suggestedTracks.filterNot { isTrackBlocked(it, blockedTrackIds, blockedArtists) }
    }

    val visibleSpotifySuggestions = remember(spotifySuggestions, blockedTrackIds, blockedArtists) {
        spotifySuggestions.filterNot { isTrackBlocked(it, blockedTrackIds, blockedArtists) }
    }

    val visibleOnRepeat = remember(onRepeatTracks, blockedTrackIds, blockedArtists) {
        onRepeatTracks.filterNot { isTrackBlocked(it, blockedTrackIds, blockedArtists) }
    }

    val visibleForgotten = remember(forgottenFavorites, blockedTrackIds, blockedArtists) {
        forgottenFavorites.filterNot { isTrackBlocked(it, blockedTrackIds, blockedArtists) }
    }

    val visibleContinueListening = remember(continueListening, blockedTrackIds, blockedArtists) {
        continueListening.filterNot { isTrackBlocked(it.track, blockedTrackIds, blockedArtists) }
    }

    // Build 3x3 Speed Dial pages; slot #9 on page 0 is always the Randomize dice tile
    val speedDialPages = remember(combinedPool) {
        val pageOneTracks = combinedPool.take(8)
        val pageOneSlots = pageOneTracks.map { SpeedDialSlot.TrackItem(it) } + listOf(SpeedDialSlot.RandomizeTile)

        val remaining = combinedPool.drop(8)
        val extraPages = if (remaining.isNotEmpty()) {
            remaining.chunked(9).take(2).map { chunk ->
                chunk.map { SpeedDialSlot.TrackItem(it) }
            }
        } else {
            emptyList()
        }
        listOf(pageOneSlots) + extraPages
    }

    val quickPicks = remember(catalogTracks, moodTracks, selectedMood, blockedTrackIds, blockedArtists) {
        val source = if (selectedMood != null && moodTracks.isNotEmpty()) moodTracks else catalogTracks
        source.ifEmpty { catalogTracks }
            .filterNot { isTrackBlocked(it, blockedTrackIds, blockedArtists) }
    }

    val quickPickPages = remember(quickPicks) {
        quickPicks.take(20).chunked(4)
    }

    val popularEpisodesAndTrending = remember(combinedPool, moodTracks, selectedMood, regionalCharts, blockedTrackIds, blockedArtists) {
        val chartBase = if (regionalCharts.isNotEmpty()) regionalCharts else combinedPool
        val base = if (selectedMood == "Podcasts" && moodTracks.isNotEmpty()) {
            moodTracks
        } else {
            (chartBase + combinedPool.filter { it.isPodcast }).distinctBy { it.id }
        }.filterNot { isTrackBlocked(it, blockedTrackIds, blockedArtists) }
        base.take(12).chunked(3)
    }

    val speedDialPagerState = rememberPagerState(pageCount = { speedDialPages.size.coerceAtLeast(1) })
    val quickPicksPagerState = rememberPagerState(pageCount = { quickPickPages.size.coerceAtLeast(1) })
    val trendingPagerState = rememberPagerState(pageCount = { popularEpisodesAndTrending.size.coerceAtLeast(1) })

    val prefetchUrls = remember(catalogTracks, favoriteTracks) {
        (catalogTracks + favoriteTracks)
            .asSequence()
            .map { it.resolvedThumbnailUrl }
            .filter { it.isNotBlank() }
            .distinct()
            .take(24)
            .toList()
    }
    LaunchedEffect(prefetchUrls) {
        if (prefetchUrls.isNotEmpty()) {
            delay(500L)
            ArtworkPaletteCache.prefetchThumbnails(prefetchUrls)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
    ) {
        val homeFeedContent: @Composable () -> Unit = {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = if (floatingTopBar) 66.dp else 0.dp,
                    bottom = bottomContentPadding + 88.dp
                )
            ) {
            // 1. Branded Top Bar + "Listen" Hero + "For you | On device" Toggle
            item(key = "home_header", contentType = "header") {
                if (!floatingTopBar) {
                    HomeTopHeaderBar(
                        updateAvailable = updateAvailable,
                        floating = false,
                        onFocusSearch = {
                            haptics.perform(HapticEvent.PRESS)
                            onFocusSearch()
                        },
                        onOpenWrapped = onOpenWrapped?.let { open ->
                            {
                                haptics.perform(HapticEvent.PRESS)
                                open()
                            }
                        },
                        onOpenHistory = onOpenHistory,
                        onOpenCommunity = onOpenCommunity,
                        onOpenProfile = {
                            haptics.perform(HapticEvent.PRESS)
                            onOpenProfile()
                        }
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(top = if (floatingTopBar) 6.dp else 0.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Listen",
                        fontSize = 34.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.8).sp,
                        color = palette.textPrimary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("FOR_YOU" to "For you", "ON_DEVICE" to "On device").forEach { (id, label) ->
                            val selected = homeScopeMode == id
                            Row(
                                modifier = Modifier
                                    .clip(PillShape)
                                    .background(if (selected) palette.accent else palette.surfaceCard)
                                    .then(
                                        if (!selected) Modifier.border(1.dp, palette.borderSubtle, PillShape) else Modifier
                                    )
                                    .springClickable(pressedScale = 0.96f, haptic = false) {
                                        haptics.perform(HapticEvent.SEGMENT_TICK)
                                        homeScopeMode = id
                                    }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                if (selected && id == "FOR_YOU") {
                                    CheckIcon(modifier = Modifier.size(13.dp), tint = palette.onAccent)
                                }
                                Text(
                                    text = label,
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) palette.onAccent else palette.textPrimary
                                )
                            }
                        }
                    }
                }
            }

            if (homeScopeMode == "ON_DEVICE") {
                if (localTracks.isEmpty()) {
                    item(key = "home_local_empty") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(palette.surfaceCard)
                                .border(1.dp, palette.borderSubtle, RoundedCornerShape(18.dp))
                                .padding(20.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = "No device tracks scanned yet",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = "Open On device in Library to scan Music, Downloads, or custom folders.",
                                    fontSize = 13.sp,
                                    color = palette.textSecondary
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(PillShape)
                                        .background(palette.accent)
                                        .springClickable(pressedScale = 0.96f, haptic = false) {
                                            haptics.perform(HapticEvent.PRESS)
                                            onOpenLocalLibrary()
                                        }
                                        .padding(horizontal = 16.dp, vertical = 9.dp)
                                ) {
                                    Text(
                                        text = "Manage folders",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.onAccent
                                    )
                                }
                            }
                        }
                    }
                } else {
                    item(key = "home_local_hdr") {
                        HomeSectionHeader(
                            title = "On device (${localTracks.size})",
                            subtitle = "Saved & local audio files",
                            onSeeAll = onOpenLocalLibrary
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                    items(localTracks.take(40), key = { "hl_${it.id}" }) { track ->
                        CompactTrendingRow(
                            track = track,
                            isActive = activeTrackId == track.id,
                            onClick = { onPlayTrack(track, localTracks) },
                            onMoreClick = { onOpenTrackOptions(track) },
                            swipeEnabled = swipeSongGesture,
                            onPlayNext = { onPlayNext?.invoke(track) ?: onEnqueueTrack(track) },
                            onEnqueue = { onEnqueueTrack(track) }
                        )
                    }
                }
            } else {
                // Featured tall cards shelf + Recent tracks rows
                if (combinedPool.isNotEmpty()) {
                    item(key = "home_featured_hero") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(bottom = 20.dp)
                        ) {
                            items(combinedPool.take(10), key = { "hero_${it.id}" }) { track ->
                                val isActive = activeTrackId == track.id
                                Box(
                                    modifier = Modifier
                                        .width(156.dp)
                                        .height(194.dp)
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(palette.surfaceCard)
                                        .border(
                                            1.dp,
                                            if (isActive) palette.accent else palette.borderSubtle,
                                            RoundedCornerShape(18.dp)
                                        )
                                        .springClickable(pressedScale = 0.97f, haptic = false) {
                                            haptics.perform(HapticEvent.PRESS)
                                            onPlayTrack(track, combinedPool)
                                        }
                                ) {
                                    TrackArtworkImage(
                                        url = track.resolvedThumbnailUrl,
                                        contentDescription = track.title,
                                        modifier = Modifier.fillMaxSize(),
                                        cornerRadius = 18.dp,
                                        showBorder = false,
                                        preferredMaxDimPx = 420
                                    )
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(SpeedDialScrimBrush)
                                    )
                                    Row(
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .fillMaxWidth()
                                            .padding(horizontal = 11.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.Bottom,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                            Text(
                                                text = track.title,
                                                color = Color.White,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = track.artist,
                                                color = Color.White.copy(alpha = 0.80f),
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(30.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xA6FFFFFF)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            PlayIcon(
                                                modifier = Modifier.size(13.dp),
                                                tint = Color(0xFF141619)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    val recentList = if (pinnedHistory.isNotEmpty()) pinnedHistory.take(4) else combinedPool.take(4)
                    if (recentList.isNotEmpty()) {
                        item(key = "home_recent_tracks_hdr") {
                            HomeSectionHeader(
                                title = "Recent tracks",
                                subtitle = null,
                                onSeeAll = onOpenHistory
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                        items(recentList, key = { "hr_${it.id}" }) { track ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onPlayTrack(track, recentList) }
                                    .padding(horizontal = 16.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TrackArtworkImage(
                                    url = track.resolvedThumbnailUrl,
                                    contentDescription = track.title,
                                    modifier = Modifier.size(46.dp),
                                    cornerRadius = 11.dp
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = track.title,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (activeTrackId == track.id) palette.accent else palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = track.artist,
                                        fontSize = 12.sp,
                                        color = palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = track.durationFormatted,
                                    fontSize = 12.sp,
                                    color = palette.textMuted,
                                    style = FmTabularNumberStyle,
                                    modifier = Modifier.padding(end = 4.dp)
                                )
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .clickable { onOpenTrackOptions(track) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    MoreVertIcon(modifier = Modifier.size(16.dp), tint = palette.textMuted)
                                }
                            }
                        }
                        item(key = "home_recent_sp") { Spacer(modifier = Modifier.height(16.dp)) }
                    }
                }

            if (!notificationsAllowed) {
                item(key = "home_notif", contentType = "banner") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.surfaceElevated)
                            .border(1.dp, palette.borderSubtle, RoundedCornerShape(14.dp))
                            .clickable(onClick = onEnableNotifications)
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Enable Media Notification Panel",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = "Tap to allow lock-screen & notification shade controls",
                                    fontSize = 11.sp,
                                    color = palette.textSecondary
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(palette.accent)
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "Allow",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.onAccent
                                )
                            }
                        }
                    }
                }
            }

            // 2. Horizontal Mood / Genre Filter Pills
            item(key = "home_mood_chips", contentType = "mood_chips") {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 0.dp, bottom = 16.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(HomeMoodFilters, key = { "hm_mood_$it" }) { mood ->
                        val isSelected = selectedMood == mood
                        Box(
                            modifier = Modifier
                                .clip(PillShape)
                                .background(
                                    if (isSelected) palette.accent else palette.surfaceCard
                                )
                                .springClickable(pressedScale = 0.96f, haptic = false) {
                                    haptics.perform(HapticEvent.SEGMENT_TICK)
                                    onSelectMood(if (isSelected) null else mood)
                                }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = mood,
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (isSelected) palette.onAccent else palette.textPrimary
                            )
                        }
                    }
                }
            }

            // 2b. Followed Artists Pills (only visible when user follows artists)
            if (followedArtists.isNotEmpty()) {
                item(key = "home_followed_artists", contentType = "artist_chips") {
                    val artistList = remember(followedArtists) { followedArtists.toList() }
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 16.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(artistList, key = { "follow_chip_$it" }) { artistName ->
                            Row(
                                modifier = Modifier
                                    .clip(PillShape)
                                    .background(palette.accentContainer)
                                    .border(1.dp, palette.accent.copy(alpha = 0.35f), PillShape)
                                    .clickable { onOpenArtist(artistName) }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                PersonProfileIcon(modifier = Modifier.size(13.dp), tint = palette.accent)
                                Text(
                                    text = artistName,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.accent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // Optional mood discovery status banner when a mood pill is active
            if (selectedMood != null) {
                item(key = "home_mood_status", contentType = "banner") {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(14.dp),
                            color = palette.surfaceCard,
                            border = BorderStroke(1.dp, palette.borderSubtle)
                        ) {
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
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "$selectedMood Mix",
                                            color = palette.textPrimary,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 15.sp
                                        )
                                        Text(
                                            text = if (isLoadingMood) {
                                                "Loading tracks..."
                                            } else {
                                                "${quickPicks.size} tracks ready"
                                            },
                                            color = palette.textSecondary,
                                            fontSize = 12.sp
                                        )
                                    }
                                    if (isLoadingMood) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            color = palette.accent,
                                            strokeWidth = 2.dp
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(palette.accentContainer)
                                                .clickable {
                                                    haptics.perform(HapticEvent.PRESS)
                                                    onShuffleMix(quickPicks)
                                                }
                                                .padding(horizontal = 14.dp, vertical = 7.dp)
                                        ) {
                                            Text(
                                                text = "Play Mix",
                                                color = palette.accent,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                                if (isLoadingMood) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        repeat(3) {
                                            LoadingShimmerBox(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(44.dp),
                                                shape = RoundedCornerShape(10.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    Spacer(modifier = Modifier.height(14.dp))
                }
            }

            // 3. Speed Dial Section (or clean New-User Discovery Card when starting fresh)
            if (combinedPool.isNotEmpty()) {
                item(key = "home_speed_dial", contentType = "speed_dial") {
                    HomeSectionHeader(
                        title = "Speed dial",
                        subtitle = if (pinnedHistory.isNotEmpty()) "Recently played" else "Trending now",
                        eyebrow = "Your rotation",
                        onSeeAll = {
                            val nextPage = (speedDialPagerState.currentPage + 1) % speedDialPages.size.coerceAtLeast(1)
                            scope.launch { speedDialPagerState.animateScrollToPage(nextPage) }
                        }
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    HorizontalPager(
                        state = speedDialPagerState,
                        beyondViewportPageCount = 1,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        pageSpacing = 12.dp
                    ) { pageIndex ->
                        val pageSlots = speedDialPages.getOrElse(pageIndex) { emptyList() }
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            for (row in 0 until 3) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    for (col in 0 until 3) {
                                        val idx = row * 3 + col
                                        val slot = pageSlots.getOrNull(idx)
                                        when (slot) {
                                            is SpeedDialSlot.TrackItem -> {
                                                key("sd_${pageIndex}_${idx}_${slot.track.id}") {
                                                    SpeedDialArtworkTile(
                                                        track = slot.track,
                                                        isCurrentTrack = activeTrackId == slot.track.id,
                                                        isFavorite = slot.track.isFavorite || slot.track.id in favoriteTrackIds,
                                                        isDownloaded = slot.track.isDownloaded,
                                                        tileIndex = idx,
                                                        rollGeneration = rollGeneration,
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .aspectRatio(1f),
                                                        onClick = {
                                                            haptics.perform(HapticEvent.PRESS)
                                                            onPlayTrack(slot.track, listOf(slot.track))
                                                        },
                                                        onMoreClick = {
                                                            haptics.perform(HapticEvent.PRESS)
                                                            onOpenTrackOptions(slot.track)
                                                        }
                                                    )
                                                }
                                            }
                                            SpeedDialSlot.RandomizeTile -> {
                                                SpeedDialRandomizeTile(
                                                    rollGeneration = rollGeneration,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .aspectRatio(1f),
                                                    onClick = {
                                                        haptics.perform(HapticEvent.DICE_ROLL)
                                                        rollGeneration++
                                                        onShuffleMix(combinedPool)
                                                    }
                                                )
                                            }
                                            null -> {
                                                Spacer(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .aspectRatio(1f)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Pager indicator dots
                    if (speedDialPages.size > 1) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            repeat(speedDialPages.size) { idx ->
                                val selected = idx == speedDialPagerState.currentPage
                                Box(
                                    modifier = Modifier
                                        .padding(horizontal = 3.dp)
                                        .width(if (selected) 20.dp else 6.dp)
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            if (selected) palette.accent else palette.textMuted.copy(alpha = 0.45f)
                                        )
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                }
            } else if (isLoadingHome) {
                item(key = "home_loading_shimmer", contentType = "shimmer") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            repeat(2) {
                                LoadingShimmerBox(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(178.dp),
                                    shape = RoundedCornerShape(18.dp)
                                )
                            }
                        }
                        LoadingShimmerBox(
                            modifier = Modifier
                                .width(140.dp)
                                .height(18.dp),
                            shape = RoundedCornerShape(50)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            repeat(3) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    repeat(3) {
                                        LoadingShimmerBox(
                                            modifier = Modifier
                                                .weight(1f)
                                                .aspectRatio(1f),
                                            shape = SpeedDialTileShape
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                }
            } else {
                item(key = "home_discovery_empty", contentType = "banner") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.surfaceCard)
                            .border(1.dp, palette.borderSubtle, RoundedCornerShape(14.dp))
                            .padding(20.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "Start exploring",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.textPrimary
                            )
                            Text(
                                text = "Search for any track or artist, choose a mood below, or import a playlist.",
                                fontSize = 13.sp,
                                color = palette.textSecondary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(palette.accent)
                                        .clickable {
                                            haptics.perform(HapticEvent.PRESS)
                                            onFocusSearch()
                                        }
                                        .padding(horizontal = 16.dp, vertical = 10.dp)
                                ) {
                                    Text(
                                        text = "Search music",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.onAccent
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(palette.surfaceElevated)
                                        .border(1.dp, palette.borderSubtle, RoundedCornerShape(50))
                                        .clickable {
                                            haptics.perform(HapticEvent.PRESS)
                                            onOpenImportPlaylist()
                                        }
                                        .padding(horizontal = 16.dp, vertical = 10.dp)
                                ) {
                                    Text(
                                        text = "Import playlist",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textPrimary
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }

            // 4. Recommended Next (YouTube Up Next integration)
            if (visibleSuggestedTracks.isNotEmpty()) {
                item(key = "home_rec_next") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Recommended Next",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.textPrimary
                            )
                            Text(
                                text = "Based on your mix",
                                fontSize = 12.sp,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (autoplayEnabled) palette.accentContainer else palette.surfaceCard
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (autoplayEnabled) palette.accent.copy(alpha = 0.5f) else palette.borderSubtle,
                                    shape = RoundedCornerShape(50)
                                )
                                .clickable {
                                    haptics.perform(if (!autoplayEnabled) HapticEvent.TOGGLE_ON else HapticEvent.TOGGLE_OFF)
                                    onToggleAutoplay()
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = if (autoplayEnabled) "Autoplay On" else "Autoplay Off",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (autoplayEnabled) palette.accent else palette.textSecondary
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))

                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(visibleSuggestedTracks, key = { "rec_${it.id}" }, contentType = { "sq_card" }) { track ->
                            HomeMediumSquareCard(
                                track = track,
                                isPlayingThis = activeTrackId == track.id,
                                onClick = { onPlayTrack(track, listOf(track)) },
                                onQueueClick = { onEnqueueTrack(track) },
                                onMoreClick = { onOpenTrackOptions(track) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }

            // 4a. Trending Picks shelf
            if (isGenuineSpotifySuggestions && visibleSpotifySuggestions.isNotEmpty()) {
                item(key = "home_spotify_picks") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Trending Picks",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.textPrimary
                            )
                            Text(
                                text = spotifyPlaylistLabel?.takeIf { it.isNotBlank() } ?: "Popular right now",
                                fontSize = 12.sp,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))

                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(visibleSpotifySuggestions, key = { "sp_${it.id}" }, contentType = { "sq_card" }) { track ->
                            HomeMediumSquareCard(
                                track = track,
                                isPlayingThis = activeTrackId == track.id,
                                onClick = { onPlayTrack(track, visibleSpotifySuggestions) },
                                onQueueClick = { onEnqueueTrack(track) },
                                onMoreClick = { onOpenTrackOptions(track) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }

            // 4b. Continue Listening (Long-Mix / Podcast Resume Memory)
            if (showContinueListening && visibleContinueListening.isNotEmpty()) {
                item(key = "home_continue_listening") {
                    HomeSectionHeader(
                        title = "Continue listening",
                        subtitle = "Pick up right where you paused",
                        onSeeAll = {
                            visibleContinueListening.firstOrNull()?.let { onResumeTrack(it) }
                        }
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(visibleContinueListening, key = { "cont_${it.track.id}" }) { entry ->
                            val frac = if (entry.durationMs > 0L) {
                                (entry.positionMs.toFloat() / entry.durationMs.toFloat()).coerceIn(0.04f, 0.98f)
                            } else 0.15f
                            val remMin = ((entry.durationMs - entry.positionMs) / 60_000L).coerceAtLeast(1L)
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = palette.surfaceCard,
                                border = androidx.compose.foundation.BorderStroke(1.dp, palette.borderSubtle),
                                modifier = Modifier
                                    .width(236.dp)
                                    .clickable { onResumeTrack(entry) }
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        TrackArtworkImage(
                                            url = entry.track.resolvedThumbnailUrl,
                                            contentDescription = entry.track.title,
                                            modifier = Modifier.size(46.dp),
                                            cornerRadius = 10.dp
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = entry.track.title,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = palette.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${remMin}m left",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = palette.accent
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(26.dp)
                                                .clip(CircleShape)
                                                .clickable { onDismissContinue(entry.track.id) },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            CloseIcon(modifier = Modifier.size(12.dp), tint = palette.textMuted)
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(10.dp))
                                    LinearProgressIndicator(
                                        progress = { frac },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp)
                                            .clip(CircleShape),
                                        color = palette.accent,
                                        trackColor = palette.surfaceElevated
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }

            // 4c. Auto-Generated Daily Mixes & Personal Mixes
            if (showPersonalMixes && dailyMixes.isNotEmpty()) {
                item(key = "home_daily_mixes") {
                    HomeSectionHeader(
                        title = "Daily Mixes",
                        subtitle = "Made for your listening taste",
                        eyebrow = "Fresh for you",
                        onSeeAll = {
                            dailyMixes.firstOrNull()?.tracks?.firstOrNull()?.let { first ->
                                onPlayTrack(first, dailyMixes.first().tracks)
                            }
                        }
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(dailyMixes, key = { "dm_${it.id}" }) { mix ->
                            val leadThumb = mix.tracks.firstOrNull()?.resolvedThumbnailUrl.orEmpty()
                            Column(
                                modifier = Modifier
                                    .width(152.dp)
                                    .clickable {
                                        mix.tracks.firstOrNull()?.let { onPlayTrack(it, mix.tracks) }
                                    }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(152.dp)
                                        .clip(SquareCardShape)
                                        .background(palette.surfaceCard)
                                        .border(1.dp, palette.borderSubtle, SquareCardShape)
                                ) {
                                    TrackArtworkImage(
                                        url = leadThumb,
                                        contentDescription = mix.title,
                                        modifier = Modifier.fillMaxSize(),
                                        cornerRadius = 14.dp,
                                        showBorder = false
                                    )
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(SpeedDialScrimBrush)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(10.dp)
                                            .clip(RoundedCornerShape(50))
                                            .background(palette.accent)
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        Text(
                                            text = "${mix.tracks.size} songs",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = palette.onAccent
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(10.dp)
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .background(palette.accent),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        PlayIcon(modifier = Modifier.size(14.dp), tint = palette.onAccent)
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = mix.title,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = mix.subtitle,
                                    fontSize = 12.sp,
                                    color = palette.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }

            if (showPersonalMixes && visibleOnRepeat.isNotEmpty()) {
                item(key = "home_on_repeat") {
                    HomeSectionHeader(
                        title = "On repeat",
                        subtitle = "Your most replayed tracks",
                        onSeeAll = { visibleOnRepeat.firstOrNull()?.let { onPlayTrack(it, visibleOnRepeat) } }
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(visibleOnRepeat, key = { "rep_${it.id}" }) { track ->
                            HomeMediumSquareCard(
                                track = track,
                                isPlayingThis = activeTrackId == track.id,
                                onClick = { onPlayTrack(track, visibleOnRepeat) },
                                onQueueClick = null,
                                onMoreClick = { onOpenTrackOptions(track) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }

            if (showPersonalMixes && visibleForgotten.isNotEmpty()) {
                item(key = "home_forgotten_favorites") {
                    HomeSectionHeader(
                        title = "Forgotten favorites",
                        subtitle = "Liked & older picks to revisit",
                        onSeeAll = { onShuffleMix(visibleForgotten) }
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(visibleForgotten, key = { "fg_${it.id}" }) { track ->
                            HomeMediumSquareCard(
                                track = track,
                                isPlayingThis = activeTrackId == track.id,
                                onClick = { onPlayTrack(track, visibleForgotten) },
                                onQueueClick = null,
                                onMoreClick = { onOpenTrackOptions(track) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }

            // 5. Quick Picks 4-Row Swipeable Grid
            if (quickPickPages.isNotEmpty()) {
                item(key = "home_quick_picks") {
                    HomeSectionHeader(
                        title = if (selectedMood != null) "$selectedMood Picks" else "Quick Picks",
                        subtitle = "Swipe for more live tracks",
                        eyebrow = "Curated mix",
                        onSeeAll = {
                            val nextPage = (quickPicksPagerState.currentPage + 1) % quickPickPages.size.coerceAtLeast(1)
                            scope.launch { quickPicksPagerState.animateScrollToPage(nextPage) }
                        }
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    HorizontalPager(
                        state = quickPicksPagerState,
                        beyondViewportPageCount = 1,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        pageSpacing = 12.dp
                    ) { pageIdx ->
                        val rows = quickPickPages.getOrElse(pageIdx) { emptyList() }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = palette.surfaceCard,
                            border = androidx.compose.foundation.BorderStroke(1.dp, palette.borderSubtle)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp)
                            ) {
                                rows.forEach { track ->
                                    CompactTrendingRow(
                                        track = track,
                                        isActive = activeTrackId == track.id,
                                        onClick = { onPlayTrack(track, quickPicks) },
                                        onMoreClick = { onOpenTrackOptions(track) },
                                        swipeEnabled = swipeSongGesture,
                                        onPlayNext = { onPlayNext?.invoke(track) ?: onEnqueueTrack(track) },
                                        onEnqueue = { onEnqueueTrack(track) }
                                    )
                                }
                            }
                        }
                    }

                    if (quickPickPages.size > 1) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            repeat(quickPickPages.size) { idx ->
                                val selected = idx == quickPicksPagerState.currentPage
                                Box(
                                    modifier = Modifier
                                        .padding(horizontal = 3.dp)
                                        .width(if (selected) 18.dp else 6.dp)
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            if (selected) palette.accent else palette.textMuted.copy(alpha = 0.45f)
                                        )
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(26.dp))
                }
            }

            // 6. Live Regional Charts & Trending
            if (showRegionalCharts && popularEpisodesAndTrending.isNotEmpty()) {
                item(key = "home_trending") {
                    HomeSectionHeader(
                        title = "Charts & Trending",
                        subtitle = if (isLoadingCharts) "Loading live top charts..." else "Top songs by region",
                        onSeeAll = {
                            val next = (trendingPagerState.currentPage + 1) % popularEpisodesAndTrending.size.coerceAtLeast(1)
                            scope.launch { trendingPagerState.animateScrollToPage(next) }
                        }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val regions = listOf(
                            "ZZ" to "Global",
                            "IN" to "India",
                            "US" to "US",
                            "GB" to "UK"
                        )
                        items(regions, key = { "chart_reg_${it.first}" }) { (code, label) ->
                            val selected = chartsRegion == code
                            Box(
                                modifier = Modifier
                                    .clip(PillShape)
                                    .background(if (selected) palette.accent else palette.surfaceCard)
                                    .border(
                                        1.dp,
                                        if (selected) palette.accent else palette.borderSubtle,
                                        PillShape
                                    )
                                    .clickable {
                                        haptics.perform(HapticEvent.SEGMENT_TICK)
                                        onSelectChartsRegion(code)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) palette.onAccent else palette.textSecondary
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))

                    HorizontalPager(
                        state = trendingPagerState,
                        beyondViewportPageCount = 1,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        pageSpacing = 12.dp
                    ) { pageIdx ->
                        val rows = popularEpisodesAndTrending.getOrElse(pageIdx) { emptyList() }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = palette.surfaceCard,
                            border = androidx.compose.foundation.BorderStroke(1.dp, palette.borderSubtle)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp)
                            ) {
                                rows.forEach { track ->
                                    CompactTrendingRow(
                                        track = track,
                                        isActive = activeTrackId == track.id,
                                        onClick = { onPlayTrack(track, listOf(track)) },
                                        onMoreClick = { onOpenTrackOptions(track) },
                                        swipeEnabled = swipeSongGesture,
                                        onPlayNext = { onPlayNext?.invoke(track) ?: onEnqueueTrack(track) },
                                        onEnqueue = { onEnqueueTrack(track) }
                                    )
                                }
                            }
                        }
                    }

                    if (popularEpisodesAndTrending.size > 1) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            repeat(popularEpisodesAndTrending.size) { idx ->
                                val selected = idx == trendingPagerState.currentPage
                                Box(
                                    modifier = Modifier
                                        .padding(horizontal = 3.dp)
                                        .width(if (selected) 18.dp else 6.dp)
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            if (selected) palette.accent else palette.textMuted.copy(alpha = 0.45f)
                                        )
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(26.dp))
                }
            }

            // 7. Mood & Genre Grid (Multi-row Horizontal Grid with Accent Left Bar)
            if (showMoodTiles) {
                item(key = "home_moods_genres") {
                HomeSectionHeader(
                    title = "Moods & genres",
                    subtitle = "Browse by mood",
                    eyebrow = "Explore moods",
                    onSeeAll = { onShuffleMix(combinedPool) }
                )
                Spacer(modifier = Modifier.height(12.dp))

                val columns = remember { MoodGenreTiles.chunked(3) }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(columns, key = { "mcol_${it.first().title}" }) { columnItems ->
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            columnItems.forEach { itemSpec ->
                                MoodGenreTileCard(
                                    spec = itemSpec,
                                    onClick = { onRunMoodSearch(itemSpec.query) }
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

        if (onRefresh != null) {
            val travelPx = with(density) { 52.dp.toPx() }
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = {
                    haptics.perform(HapticEvent.CONFIRM)
                    onRefresh()
                },
                state = pullRefreshState,
                modifier = Modifier.fillMaxSize(),
                indicator = {
                    val rawFraction = pullRefreshState.distanceFraction.coerceIn(0f, 1.35f)
                    if (isRefreshing || rawFraction > 0.02f) {
                        val effectiveFraction = if (isRefreshing) maxOf(rawFraction, 1f) else rawFraction
                        val alpha = effectiveFraction.coerceIn(0f, 1f)
                        val scale = 0.72f + 0.28f * alpha
                        val topOffset = if (floatingTopBar) 68.dp else 14.dp
                        Surface(
                            shape = CircleShape,
                            color = palette.surfaceElevated,
                            border = BorderStroke(1.dp, palette.borderSubtle),
                            shadowElevation = if (palette.isLight) 4.dp else 6.dp,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = topOffset)
                                .graphicsLayer {
                                    translationY = (effectiveFraction - 1f) * travelPx * 0.45f
                                    this.alpha = alpha
                                    scaleX = scale
                                    scaleY = scale
                                }
                                .size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                ScallopedBufferingSpinner(
                                    color = palette.accent,
                                    size = 22.dp,
                                    lobes = 8
                                )
                            }
                        }
                    }
                }
            ) {
                homeFeedContent()
            }
        } else {
            homeFeedContent()
        }

        // 8. Native Material 3 Shuffle FAB anchored bottom-right above mini-player
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = bottomContentPadding + 14.dp)
                .size(52.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(palette.accent)
                .springClickable(pressedScale = 0.95f, haptic = false) {
                    haptics.perform(HapticEvent.DICE_ROLL)
                    rollGeneration++
                    onShuffleMix(combinedPool)
                },
            contentAlignment = Alignment.Center
        ) {
            ShuffleIcon(
                modifier = Modifier.size(22.dp),
                tint = palette.onAccent
            )
        }

        // 9. Optional Floating Top Bar pill overlay
        if (floatingTopBar) {
            HomeTopHeaderBar(
                updateAvailable = updateAvailable,
                floating = true,
                modifier = Modifier.align(Alignment.TopCenter),
                onFocusSearch = {
                    haptics.perform(HapticEvent.PRESS)
                    onFocusSearch()
                },
                onOpenWrapped = onOpenWrapped?.let { open ->
                    {
                        haptics.perform(HapticEvent.PRESS)
                        open()
                    }
                },
                onOpenHistory = onOpenHistory,
                onOpenCommunity = onOpenCommunity,
                onOpenProfile = {
                    haptics.perform(HapticEvent.PRESS)
                    onOpenProfile()
                }
            )
        }
    }
}

@Composable
private fun LoadingShimmerBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp)
) {
    val palette = LocalAppPalette.current
    val transition = rememberInfiniteTransition(label = "fmShimmer")
    val translateX by transition.animateFloat(
        initialValue = -320f,
        targetValue = 960f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "fmShimmerX"
    )
    val baseColor = palette.surfaceCard
    val highlightColor = palette.surfaceElevated
    val brush = Brush.linearGradient(
        colors = listOf(baseColor, highlightColor, baseColor),
        start = Offset(translateX, 0f),
        end = Offset(translateX + 320f, 180f)
    )
    Box(
        modifier = modifier
            .clip(shape)
            .background(brush)
            .border(0.5.dp, palette.borderSubtle, shape)
    )
}

@Composable
private fun HomeTopHeaderBar(
    updateAvailable: Boolean,
    floating: Boolean = true,
    modifier: Modifier = Modifier,
    onFocusSearch: () -> Unit,
    onOpenWrapped: (() -> Unit)? = null,
    onOpenHistory: () -> Unit,
    onOpenCommunity: () -> Unit,
    onOpenProfile: () -> Unit
) {
    val palette = LocalAppPalette.current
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
                shape = PillShape,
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
                        letterSpacing = (-0.2).sp,
                        color = palette.textPrimary
                    )
                }
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FmBrandMark(modifier = Modifier.size(26.dp), tint = palette.textPrimary)
                Text(
                    text = "FM Music",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.2).sp,
                    color = palette.textPrimary
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(if (floating) 8.dp else 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HeaderCircleIconButton(
                floating = floating,
                onClick = onFocusSearch
            ) {
                SearchIcon(modifier = Modifier.size(19.dp), tint = palette.textPrimary)
            }
            if (onOpenWrapped != null) {
                HeaderCircleIconButton(
                    floating = floating,
                    onClick = onOpenWrapped
                ) {
                    ChartIcon(modifier = Modifier.size(19.dp), tint = palette.accent)
                }
            }
            Box {
                HeaderCircleIconButton(
                    floating = floating,
                    onClick = onOpenProfile
                ) {
                    PersonProfileIcon(modifier = Modifier.size(19.dp), tint = palette.textPrimary)
                }
                if (updateAvailable) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 5.dp, end = 5.dp)
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(palette.accent)
                    )
                }
            }
        }
    }
}

@Composable
private fun HeaderCircleIconButton(
    floating: Boolean = false,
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
private fun HomeSectionHeader(
    title: String,
    subtitle: String? = null,
    eyebrow: String? = null,
    onSeeAll: (() -> Unit)? = null
) {
    val palette = LocalAppPalette.current
    val haptics = LocalAppHaptics.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = if (onSeeAll != null) 12.dp else 0.dp)) {
            if (!eyebrow.isNullOrBlank()) {
                Text(
                    text = eyebrow.uppercase(java.util.Locale.US),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.1.sp,
                    color = palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 2.dp)
                )
            }
            Text(
                text = title,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (onSeeAll != null) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(palette.surfaceElevated)
                    .border(1.dp, palette.borderSubtle, CircleShape)
                    .springClickable(pressedScale = 0.94f, haptic = false) {
                        haptics.perform(HapticEvent.PRESS)
                        onSeeAll()
                    },
                contentAlignment = Alignment.Center
            ) {
                ChevronRightIcon(
                    modifier = Modifier.size(16.dp),
                    tint = palette.textPrimary
                )
            }
        }
    }
}

private val SpeedDialScrimBrush = Brush.verticalGradient(
    0.0f to Color(0x10000000),
    0.50f to Color(0x28000000),
    1.0f to Color(0xD6000000)
)

@Composable
private fun SpeedDialArtworkTile(
    track: MusicTrack,
    isCurrentTrack: Boolean,
    tileIndex: Int = 0,
    rollGeneration: Int = 0,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    isFavorite: Boolean = track.isFavorite,
    isDownloaded: Boolean = track.isDownloaded
) {
    val palette = LocalAppPalette.current
    val shape = SpeedDialTileShape
    val rollScale = remember { Animatable(1f) }
    val rollRotation = remember { Animatable(0f) }

    LaunchedEffect(rollGeneration) {
        if (rollGeneration > 0) {
            val staggerMs = tileIndex.coerceIn(0, 8) * 28L
            delay(staggerMs)
            val direction = if ((tileIndex + rollGeneration) % 2 == 0) 1f else -1f
            launch {
                rollScale.snapTo(0.88f)
                rollScale.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            }
            launch {
                rollRotation.snapTo(direction * 4.5f)
                rollRotation.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium
                    )
                )
            }
        }
    }

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = rollScale.value
                scaleY = rollScale.value
                rotationZ = rollRotation.value
            }
            .clip(shape)
            .background(palette.surfaceCard)
            .border(
                width = 1.dp,
                color = if (isCurrentTrack) palette.accent else palette.borderSubtle,
                shape = shape
            )
            .springClickable(pressedScale = 0.96f, haptic = false, onClick = onClick)
    ) {
        TrackArtworkImage(
            url = track.resolvedThumbnailUrl,
            contentDescription = track.title,
            modifier = Modifier.fillMaxSize(),
            cornerRadius = 12.dp,
            showBorder = false
        )

        // Dark bottom scrim gradient for clean readable overlay text
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(SpeedDialScrimBrush)
        )

        // Subtle top-left pin/disc badge
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(7.dp)
                .size(22.dp)
                .clip(CircleShape)
                .background(Color(0x78000000))
                .clickable { onMoreClick() },
            contentAlignment = Alignment.Center
        ) {
            PinDiscIcon(
                modifier = Modifier.size(12.dp),
                tint = if (isCurrentTrack) palette.accent else Color.White.copy(alpha = 0.85f)
            )
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 9.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = track.title,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 14.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (isFavorite || isDownloaded) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isFavorite) {
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(Color(0x99000000)),
                            contentAlignment = Alignment.Center
                        ) {
                            HeartIcon(
                                modifier = Modifier.size(9.dp),
                                isFilled = true,
                                tint = palette.accent
                            )
                        }
                    }
                    if (isDownloaded) {
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(Color(0x99000000)),
                            contentAlignment = Alignment.Center
                        ) {
                            CheckIcon(
                                modifier = Modifier.size(9.dp),
                                tint = palette.accent
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpeedDialRandomizeTile(
    rollGeneration: Int = 0,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalAppPalette.current
    val shape = SpeedDialTileShape
    val tileScale = remember { Animatable(1f) }
    val diceRotation = remember { Animatable(0f) }

    LaunchedEffect(rollGeneration) {
        if (rollGeneration > 0) {
            launch {
                tileScale.snapTo(0.86f)
                tileScale.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium
                    )
                )
            }
            launch {
                diceRotation.animateTo(
                    targetValue = rollGeneration * 360f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            }
        }
    }

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = tileScale.value
                scaleY = tileScale.value
            }
            .clip(shape)
            .background(palette.surfaceElevated)
            .border(1.dp, palette.borderSubtle, shape)
            .springClickable(pressedScale = 0.94f, haptic = false, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(6.dp)
        ) {
            DiceIcon(
                modifier = Modifier
                    .size(26.dp)
                    .graphicsLayer { rotationZ = diceRotation.value },
                tint = palette.accent
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Shuffle mix",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun HomeMediumSquareCard(
    track: MusicTrack,
    isPlayingThis: Boolean,
    onClick: () -> Unit,
    onQueueClick: (() -> Unit)?,
    onMoreClick: () -> Unit
) {
    val palette = LocalAppPalette.current
    Column(
        modifier = Modifier
            .width(146.dp)
            .clip(SquareCardShape)
            .springClickable(pressedScale = 0.96f, onClick = onClick)
    ) {
        Box(modifier = Modifier.size(146.dp)) {
            TrackArtworkImage(
                url = track.resolvedThumbnailUrl,
                contentDescription = track.title,
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (isPlayingThis) {
                            Modifier.border(
                                width = 1.dp,
                                color = palette.accent,
                                shape = SquareCardShape
                            )
                        } else {
                            Modifier
                        }
                    ),
                cornerRadius = 14.dp,
                showBorder = !isPlayingThis
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(Color(0x88000000))
                    .clickable(onClick = onMoreClick),
                contentAlignment = Alignment.Center
            ) {
                MoreVertIcon(modifier = Modifier.size(15.dp), tint = Color.White)
            }
            if (onQueueClick != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(palette.accent)
                        .clickable(onClick = onQueueClick),
                    contentAlignment = Alignment.Center
                ) {
                    PlusIcon(modifier = Modifier.size(15.dp), tint = palette.onAccent)
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = track.title,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (isPlayingThis) palette.accent else palette.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 18.sp
        )
        Text(
            text = track.artist,
            fontSize = 12.sp,
            color = palette.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CompactTrendingRow(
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
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TrackArtworkImage(
                url = track.resolvedThumbnailUrl,
                contentDescription = track.title,
                modifier = Modifier.size(56.dp),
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
                val tag = if (track.isPodcast) "Episode" else track.vibe
                Text(
                    text = "${track.artist} • $tag • ${track.durationFormatted}",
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
private fun MoodGenreTileCard(
    spec: MoodGenreTileSpec,
    onClick: () -> Unit
) {
    val palette = LocalAppPalette.current
    val shape = MoodTileShape

    Row(
        modifier = Modifier
            .width(164.dp)
            .height(50.dp)
            .clip(shape)
            .background(palette.surfaceCard)
            .border(1.dp, palette.borderSubtle, shape)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(5.dp)
                .fillMaxHeight()
                .background(spec.barColor)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = spec.title,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(end = 10.dp)
        )
    }
}
