package com.fmmusic.client.ui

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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
    "Energize",
    "Chill",
    "Workout",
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
    MoodGenreTileSpec("Hindi Hits", "Arijit Singh Hindi hits", Color(0xFFFF8AA1)),
    MoodGenreTileSpec("Feel good", "feel good upbeat pop", Color(0xFFFFCA7A)),
    MoodGenreTileSpec("Chill Vibes", "chill lofi beats", Color(0xFF8BE8CB)),
    MoodGenreTileSpec("Romance", "romantic Bollywood songs", Color(0xFFF6A5C0)),
    MoodGenreTileSpec("Energize", "workout phonk energize", Color(0xFF9EE77A)),
    MoodGenreTileSpec("Podcasts", "music podcast episode", Color(0xFF9EDBFF)),
    MoodGenreTileSpec("Punjabi Pulse", "Punjabi hits Karan Aujla", Color(0xFFFFA87D)),
    MoodGenreTileSpec("Focus", "deep focus ambient instrumental", Color(0xFFA1A1AA)),
    MoodGenreTileSpec("Late Night", "late night midnight slow", Color(0xFFCBB2FE)),
    MoodGenreTileSpec("Indie Gems", "indie acoustic warm", Color(0xFF7AD9D1)),
    MoodGenreTileSpec("Commute", "drive commute synthwave", Color(0xFFEBD97A)),
    MoodGenreTileSpec("Party", "party dance club mix", Color(0xFFFF7A90))
)

private sealed interface SpeedDialSlot {
    data class TrackItem(val track: MusicTrack) : SpeedDialSlot
    data object RandomizeTile : SpeedDialSlot
}

private val PillShape = RoundedCornerShape(50)
private val SpeedDialTileShape = RoundedCornerShape(16.dp)
private val SquareCardShape = RoundedCornerShape(18.dp)
private val MoodTileShape = RoundedCornerShape(14.dp)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    catalogTracks: List<MusicTrack>,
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
    onFocusSearch: () -> Unit = {},
    onRunMoodSearch: (String) -> Unit
) {
    val palette = LocalAppPalette.current
    val scope = rememberCoroutineScope()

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
            .background(if (palette.isLiquidGlass) Color.Transparent else palette.background)
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = bottomContentPadding + 88.dp)
        ) {
            // 1. Minimalist Material You Top App Bar
            item(key = "home_header", contentType = "header") {
                HomeTopHeaderBar(
                    updateAvailable = updateAvailable,
                    onOpenHistory = onOpenHistory,
                    onOpenCommunity = onOpenCommunity,
                    onOpenProfile = onOpenProfile
                )
            }

            if (!notificationsAllowed) {
                item(key = "home_notif", contentType = "banner") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 4.dp)
                            .liquidGlassSurface(RoundedCornerShape(18.dp), palette, elevated = true)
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
                        .padding(top = 2.dp, bottom = 18.dp),
                    contentPadding = PaddingValues(horizontal = 20.dp),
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
                                .border(
                                    width = 1.dp,
                                    color = if (isSelected) palette.accent else palette.borderSubtle,
                                    shape = PillShape
                                )
                                .clickable {
                                    onSelectMood(if (isSelected) null else mood)
                                }
                                .padding(horizontal = 16.dp, vertical = 9.dp),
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
                        contentPadding = PaddingValues(horizontal = 20.dp),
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
                            .padding(horizontal = 20.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(18.dp),
                        color = palette.surfaceCard,
                        border = androidx.compose.foundation.BorderStroke(1.dp, palette.borderSubtle)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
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
                                        .clickable { onShuffleMix(quickPicks) }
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
                        onAction = {
                            val nextPage = (speedDialPagerState.currentPage + 1) % speedDialPages.size.coerceAtLeast(1)
                            scope.launch { speedDialPagerState.animateScrollToPage(nextPage) }
                        }
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    HorizontalPager(
                        state = speedDialPagerState,
                        beyondViewportPageCount = 1,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        pageSpacing = 14.dp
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
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .aspectRatio(1f),
                                                        onClick = { onPlayTrack(slot.track, listOf(slot.track)) },
                                                        onMoreClick = { onOpenTrackOptions(slot.track) }
                                                    )
                                                }
                                            }
                                            SpeedDialSlot.RandomizeTile -> {
                                                SpeedDialRandomizeTile(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .aspectRatio(1f),
                                                    onClick = { onShuffleMix(combinedPool) }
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
            } else {
                item(key = "home_discovery_empty", contentType = "banner") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                            .liquidGlassSurface(RoundedCornerShape(24.dp), palette, elevated = false)
                            .padding(20.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = if (isLoadingHome) "Loading live music" else "Start exploring",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.textPrimary
                            )
                            Text(
                                text = if (isLoadingHome) {
                                    "Fetching tracks from YouTube Music..."
                                } else {
                                    "Search for any track or artist, choose a mood below, or import a playlist."
                                },
                                fontSize = 13.sp,
                                color = palette.textSecondary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(palette.accent)
                                        .clickable(onClick = onFocusSearch)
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
                                        .liquidGlassSurface(RoundedCornerShape(50), palette)
                                        .clickable(onClick = onOpenImportPlaylist)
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
                            .padding(horizontal = 20.dp),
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
                                .clickable { onToggleAutoplay() }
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
                        contentPadding = PaddingValues(horizontal = 20.dp),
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

            // 4a. Spotify Picks (only shown when genuinely sourced from Spotify)
            if (isGenuineSpotifySuggestions && visibleSpotifySuggestions.isNotEmpty()) {
                item(key = "home_spotify_picks") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Spotify Picks",
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.textPrimary
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(Color(0xFF1DB954).copy(alpha = 0.16f))
                                        .border(1.dp, Color(0xFF1DB954).copy(alpha = 0.5f), RoundedCornerShape(50))
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = "Spotify",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color(0xFF1DB954)
                                    )
                                }
                            }
                            Text(
                                text = spotifyPlaylistLabel?.takeIf { it.isNotBlank() } ?: "Suggested tracks from Spotify",
                                fontSize = 12.sp,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))

                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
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
                        onAction = {
                            visibleContinueListening.firstOrNull()?.let { onResumeTrack(it) }
                        }
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(visibleContinueListening, key = { "cont_${it.track.id}" }) { entry ->
                            val frac = if (entry.durationMs > 0L) {
                                (entry.positionMs.toFloat() / entry.durationMs.toFloat()).coerceIn(0.04f, 0.98f)
                            } else 0.15f
                            val remMin = ((entry.durationMs - entry.positionMs) / 60_000L).coerceAtLeast(1L)
                            Surface(
                                shape = RoundedCornerShape(18.dp),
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
                        onAction = {
                            dailyMixes.firstOrNull()?.tracks?.firstOrNull()?.let { first ->
                                onPlayTrack(first, dailyMixes.first().tracks)
                            }
                        }
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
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
                                        cornerRadius = 18.dp,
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
                        onAction = { visibleOnRepeat.firstOrNull()?.let { onPlayTrack(it, visibleOnRepeat) } }
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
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
                        onAction = { onShuffleMix(visibleForgotten) }
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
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
                        onAction = {
                            val nextPage = (quickPicksPagerState.currentPage + 1) % quickPickPages.size.coerceAtLeast(1)
                            scope.launch { quickPicksPagerState.animateScrollToPage(nextPage) }
                        }
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    HorizontalPager(
                        state = quickPicksPagerState,
                        beyondViewportPageCount = 1,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        pageSpacing = 12.dp
                    ) { pageIdx ->
                        val rows = quickPickPages.getOrElse(pageIdx) { emptyList() }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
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
                                        onMoreClick = { onOpenTrackOptions(track) }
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
                        onAction = {
                            val next = (trendingPagerState.currentPage + 1) % popularEpisodesAndTrending.size.coerceAtLeast(1)
                            scope.launch { trendingPagerState.animateScrollToPage(next) }
                        }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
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
                                    .clickable { onSelectChartsRegion(code) }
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
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        pageSpacing = 14.dp
                    ) { pageIdx ->
                        val rows = popularEpisodesAndTrending.getOrElse(pageIdx) { emptyList() }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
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
                                        onMoreClick = { onOpenTrackOptions(track) }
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
                    onAction = { onShuffleMix(combinedPool) }
                )
                Spacer(modifier = Modifier.height(12.dp))

                val columns = remember { MoodGenreTiles.chunked(3) }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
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

        // 8. Prominent Floating Shuffle FAB anchored bottom-right above mini-player
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = bottomContentPadding + 14.dp)
                .size(54.dp)
                .then(
                    if (palette.isLiquidGlass) {
                        Modifier.liquidGlassSurface(CircleShape, palette, elevated = true)
                    } else {
                        Modifier
                            .clip(CircleShape)
                            .background(palette.accent)
                            .border(1.dp, Color(0x28FFFFFF), CircleShape)
                    }
                )
                .clickable { onShuffleMix(combinedPool) },
            contentAlignment = Alignment.Center
        ) {
            ShuffleIcon(
                modifier = Modifier.size(22.dp),
                tint = if (palette.isLiquidGlass) Color.White else palette.onAccent
            )
        }
    }
}

@Composable
private fun HomeTopHeaderBar(
    updateAvailable: Boolean,
    onOpenHistory: () -> Unit,
    onOpenCommunity: () -> Unit,
    onOpenProfile: () -> Unit
) {
    val palette = LocalAppPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "Home",
            fontSize = 28.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.5).sp,
            color = palette.textPrimary
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HeaderCircleIconButton(onClick = onOpenHistory) {
                HistoryIcon(modifier = Modifier.size(20.dp), tint = palette.textPrimary)
            }
            HeaderCircleIconButton(onClick = onOpenCommunity) {
                CommunityIcon(modifier = Modifier.size(20.dp), tint = palette.textPrimary)
            }
            Box {
                HeaderCircleIconButton(onClick = onOpenProfile) {
                    PersonProfileIcon(modifier = Modifier.size(20.dp), tint = palette.textPrimary)
                }
                if (updateAvailable) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(2.dp)
                            .size(9.dp)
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
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val palette = LocalAppPalette.current
    Box(
        modifier = Modifier
            .size(40.dp)
            .liquidGlassSurface(CircleShape, palette)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
private fun HomeSectionHeader(
    title: String,
    subtitle: String? = null,
    onAction: () -> Unit
) {
    val palette = LocalAppPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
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
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(palette.accentContainer)
                .border(1.dp, palette.borderSubtle, CircleShape)
                .clickable(onClick = onAction),
            contentAlignment = Alignment.Center
        ) {
            ChevronRightIcon(
                modifier = Modifier.size(16.dp),
                tint = palette.accent
            )
        }
    }
}

private val SpeedDialScrimBrush = Brush.verticalGradient(
    0.0f to Color(0x18000000),
    0.45f to Color(0x38000000),
    1.0f to Color(0xE0000000)
)

@Composable
private fun SpeedDialArtworkTile(
    track: MusicTrack,
    isCurrentTrack: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onMoreClick: () -> Unit
) {
    val palette = LocalAppPalette.current
    val shape = SpeedDialTileShape

    Box(
        modifier = modifier
            .clip(shape)
            .background(palette.surfaceCard)
            .border(
                width = if (isCurrentTrack) 2.dp else 1.dp,
                color = if (isCurrentTrack) palette.accent else palette.borderSubtle,
                shape = shape
            )
            .clickable(onClick = onClick)
    ) {
        TrackArtworkImage(
            url = track.resolvedThumbnailUrl,
            contentDescription = track.title,
            modifier = Modifier.fillMaxSize(),
            cornerRadius = 16.dp,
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

        Text(
            text = track.title,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 14.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 9.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun SpeedDialRandomizeTile(
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LocalAppPalette.current
    val shape = RoundedCornerShape(16.dp)

    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        palette.accent.copy(alpha = 0.28f),
                        palette.surfaceElevated
                    )
                )
            )
            .border(1.dp, palette.accent.copy(alpha = 0.45f), shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(6.dp)
        ) {
            DiceIcon(
                modifier = Modifier.size(28.dp),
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
            .clickable(onClick = onClick)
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
                                width = 2.dp,
                                color = palette.accent,
                                shape = SquareCardShape
                            )
                        } else {
                            Modifier
                        }
                    ),
                cornerRadius = 18.dp,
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
    onMoreClick: () -> Unit
) {
    val palette = LocalAppPalette.current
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
                overflow = TextOverflow.Ellipsis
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
