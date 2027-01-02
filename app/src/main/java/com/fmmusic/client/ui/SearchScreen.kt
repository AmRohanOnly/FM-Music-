package com.fmmusic.client.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fmmusic.client.MusicApplication
import com.fmmusic.client.model.MusicTrack
import com.fmmusic.client.model.SearchMode

@Composable
fun SearchScreen(
    query: String,
    searchMode: SearchMode = SearchMode.SONGS,
    isSearching: Boolean,
    searchError: String?,
    results: List<MusicTrack>,
    favorites: Set<String>,
    activeTrackId: String?,
    suggestions: List<String> = emptyList(),
    recentSearches: List<String> = emptyList(),
    topArtistChips: List<String> = emptyList(),
    showTopArtistChips: Boolean = true,
    spotifySuggestions: List<MusicTrack> = emptyList(),
    isGenuineSpotifySuggestions: Boolean = false,
    spotifyPlaylistLabel: String? = null,
    isTabVisible: Boolean = true,
    listState: LazyListState = rememberLazyListState(),
    bottomContentPadding: Dp,
    onQueryChange: (String) -> Unit,
    onSearchModeChange: (SearchMode) -> Unit = {},
    onSubmitSearch: (String) -> Unit,
    onSelectSuggestion: (String) -> Unit = { onSubmitSearch(it) },
    onRemoveRecentSearch: (String) -> Unit = {},
    onClearQuery: () -> Unit,
    onPlayTrack: (MusicTrack, List<MusicTrack>) -> Unit,
    onToggleFavorite: (MusicTrack) -> Unit,
    onOpenTrackOptions: (MusicTrack) -> Unit,
    floatingTopBar: Boolean = true,
    recentSearchedTracks: List<MusicTrack> = emptyList(),
    onClearRecentSearches: (() -> Unit)? = null,
    onClearRecentSearchTracks: (() -> Unit)? = null,
    onRecordRecentSearchTrack: ((MusicTrack) -> Unit)? = null,
    swipeSongGesture: Boolean = true,
    onPlayNext: ((MusicTrack) -> Unit)? = null,
    onEnqueueTrack: ((MusicTrack) -> Unit)? = null
) {
    val palette = LocalAppPalette.current
    val haptics = LocalAppHaptics.current
    val context = LocalContext.current
    val appSafe = context.applicationContext as? MusicApplication
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    var isSearchFocused by remember { mutableStateOf(false) }
    var textFieldValue by remember {
        mutableStateOf(TextFieldValue(text = query, selection = TextRange(query.length)))
    }

    LaunchedEffect(query) {
        if (textFieldValue.text != query) {
            textFieldValue = TextFieldValue(text = query, selection = TextRange(query.length))
        }
    }

    LaunchedEffect(isTabVisible) {
        if (!isTabVisible) {
            isSearchFocused = false
            focusManager.clearFocus(force = true)
        }
    }
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            keyboardController?.hide()
        }
    }
    val showSearchModeToggle = isTabVisible && (isSearchFocused || query.isNotBlank())
    val visibleRecents = remember(recentSearches) {
        recentSearches.filter { isValidSearchQuery(it) }.take(5)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
    ) {
        // Title + Floating Pill Search Field
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            if (floatingTopBar) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (palette.isLight) palette.surfaceCard.copy(alpha = 0.94f) else palette.surfaceElevated.copy(alpha = 0.90f),
                    border = BorderStroke(1.dp, palette.borderSubtle),
                    shadowElevation = if (palette.isLight) 4.dp else 6.dp
                ) {
                    Text(
                        text = "Search",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.2).sp,
                        color = palette.textPrimary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            } else {
                Text(
                    text = "Search",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.3).sp,
                    color = palette.textPrimary
                )
            }
            Spacer(modifier = Modifier.height(12.dp))

            val searchPillBorder = if (query.isNotBlank() || isSearchFocused) {
                palette.accent.copy(alpha = 0.55f)
            } else {
                palette.borderSubtle
            }
            val searchPillContent: @Composable () -> Unit = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SearchIcon(modifier = Modifier.size(20.dp), tint = palette.accent)
                    Spacer(modifier = Modifier.width(12.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (query.isEmpty()) {
                            Text(
                                text = "Songs, artists, podcasts or moods",
                                color = palette.textMuted,
                                fontSize = 14.sp
                            )
                        }
                        BasicTextField(
                            value = textFieldValue,
                            onValueChange = { updated ->
                                textFieldValue = updated
                                if (updated.text != query) {
                                    onQueryChange(updated.text)
                                }
                            },
                            singleLine = true,
                            textStyle = TextStyle(color = palette.textPrimary, fontSize = 14.sp),
                            cursorBrush = SolidColor(palette.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    keyboardController?.hide()
                                    val trimmed = query.trim()
                                    if (isValidSearchQuery(trimmed)) {
                                        onSubmitSearch(trimmed)
                                    }
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                                .onFocusChanged { focusState ->
                                    isSearchFocused = focusState.isFocused
                                }
                        )
                    }
                    if (isSearching) {
                        Spacer(modifier = Modifier.width(8.dp))
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = palette.accent,
                            strokeWidth = 2.dp
                        )
                    } else if (query.isNotEmpty()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(palette.surfaceElevated)
                                .clickable {
                                    haptics.perform(HapticEvent.PRESS)
                                    onClearQuery()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("×", color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(50),
                color = if (floatingTopBar && !palette.isLight) palette.surfaceElevated.copy(alpha = 0.92f) else palette.surfaceCard,
                border = BorderStroke(1.dp, searchPillBorder),
                shadowElevation = if (floatingTopBar) {
                    if (palette.isLight) 4.dp else 6.dp
                } else {
                    0.dp
                }
            ) {
                searchPillContent()
            }

            // Search Mode toggle (Songs vs YouTube) — ONLY visible when search is focused or active
            AnimatedVisibility(
                visible = showSearchModeToggle,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(palette.surfaceCard)
                            .border(1.dp, palette.borderSubtle, RoundedCornerShape(50))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SearchMode.entries.forEach { mode ->
                            val selected = searchMode == mode
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (selected) palette.accent else Color.Transparent)
                                    .clickable {
                                        haptics.perform(HapticEvent.SEGMENT_TICK)
                                        onSearchModeChange(mode)
                                        if (query.isBlank()) {
                                            runCatching { focusRequester.requestFocus() }
                                        }
                                    }
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = mode.label,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) palette.onAccent else palette.textSecondary
                                )
                            }
                        }
                    }
                    Text(
                        text = if (searchMode == SearchMode.SONGS) {
                            "Music tracks only"
                        } else {
                            "Live, covers, remixes & videos"
                        },
                        fontSize = 11.sp,
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Dynamic Most-Listened Artists Chips (hidden when disabled or no listening history yet)
        if (showTopArtistChips && topArtistChips.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 14.dp)
            ) {
                items(topArtistChips, key = { "srch_chip_$it" }) { chip ->
                    val active = query.equals(chip, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (active) palette.accent else palette.surfaceCard)
                            .border(
                                1.dp,
                                if (active) palette.accent else palette.borderSubtle,
                                RoundedCornerShape(50)
                            )
                            .clickable {
                                haptics.perform(HapticEvent.PRESS)
                                keyboardController?.hide()
                                onQueryChange(chip)
                                if (isValidSearchQuery(chip)) {
                                    onSubmitSearch(chip)
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = chip,
                            fontSize = 12.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (active) palette.onAccent else palette.textPrimary
                        )
                    }
                }
            }
        }

        if (!searchError.isNullOrBlank()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                shape = RoundedCornerShape(16.dp),
                color = palette.surfaceCard,
                border = androidx.compose.foundation.BorderStroke(1.dp, palette.borderSubtle)
            ) {
                Text(
                    text = searchError,
                    color = palette.textSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = bottomContentPadding + 24.dp)
        ) {
            if (query.trim().length >= 2 && suggestions.isNotEmpty()) {
                item(key = "srch_suggestions") {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 12.dp),
                        shape = RoundedCornerShape(18.dp),
                        color = palette.surfaceCard,
                        border = BorderStroke(1.dp, palette.borderSubtle)
                    ) {
                        val visibleSuggestions = suggestions.take(6)
                        Column {
                            visibleSuggestions.forEachIndexed { idx, suggestion ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            haptics.perform(HapticEvent.PRESS)
                                            keyboardController?.hide()
                                            onQueryChange(suggestion)
                                            if (isValidSearchQuery(suggestion)) {
                                                onSelectSuggestion(suggestion)
                                            }
                                        }
                                        .padding(horizontal = 14.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    SearchIcon(modifier = Modifier.size(15.dp), tint = palette.textMuted)
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = suggestion,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (idx < visibleSuggestions.lastIndex) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(0.5.dp)
                                            .background(palette.borderSubtle)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (query.isBlank() && recentSearchedTracks.isNotEmpty()) {
                item(key = "srch_recent_tracks_hdr") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "From recent searches",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (onClearRecentSearchTracks != null) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(palette.surfaceCard)
                                    .border(1.dp, palette.borderSubtle, CircleShape)
                                    .clickable {
                                        haptics.perform(HapticEvent.PRESS)
                                        onClearRecentSearchTracks()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                CloseIcon(modifier = Modifier.size(11.dp), tint = palette.textMuted)
                            }
                        }
                    }
                }
                item(key = "srch_recent_tracks_row") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(top = 4.dp, bottom = 14.dp)
                    ) {
                        items(recentSearchedTracks, key = { "srch_rt_${it.id}" }) { track ->
                            val isActive = track.id == activeTrackId
                            Column(
                                modifier = Modifier
                                    .width(120.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .springClickable(pressedScale = 0.96f, haptic = false) {
                                        haptics.perform(HapticEvent.PRESS)
                                        onPlayTrack(track, recentSearchedTracks)
                                    }
                            ) {
                                TrackArtworkImage(
                                    url = track.resolvedThumbnailUrl,
                                    contentDescription = track.title,
                                    modifier = Modifier.size(120.dp),
                                    cornerRadius = 12.dp
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = track.title,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isActive) palette.accent else palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = track.artist,
                                    fontSize = 11.sp,
                                    color = palette.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            if (query.isBlank() && visibleRecents.isNotEmpty()) {
                item(key = "srch_recent_hdr") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Recent searches",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (onClearRecentSearches != null) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(palette.surfaceCard)
                                    .border(1.dp, palette.borderSubtle, CircleShape)
                                    .clickable {
                                        haptics.perform(HapticEvent.PRESS)
                                        onClearRecentSearches()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                CloseIcon(modifier = Modifier.size(11.dp), tint = palette.textMuted)
                            }
                        }
                    }
                }
                item(key = "srch_recent_group") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(palette.surfaceCard)
                            .border(1.dp, palette.borderSubtle, RoundedCornerShape(20.dp))
                    ) {
                        Column {
                            visibleRecents.forEachIndexed { idx, recent ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            haptics.perform(HapticEvent.PRESS)
                                            keyboardController?.hide()
                                            onQueryChange(recent)
                                            if (isValidSearchQuery(recent)) {
                                                onSubmitSearch(recent)
                                            }
                                        }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    HistoryIcon(modifier = Modifier.size(18.dp), tint = palette.textSecondary)
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(
                                        text = recent,
                                        fontSize = 14.sp,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .clickable {
                                                haptics.perform(HapticEvent.PRESS)
                                                textFieldValue = TextFieldValue(
                                                    text = recent,
                                                    selection = TextRange(recent.length)
                                                )
                                                onQueryChange(recent)
                                                runCatching { focusRequester.requestFocus() }
                                                keyboardController?.show()
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        ArrowUpLeftIcon(
                                            modifier = Modifier.size(14.dp),
                                            tint = palette.textSecondary
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(2.dp))
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .clickable {
                                                haptics.perform(HapticEvent.PRESS)
                                                onRemoveRecentSearch(recent)
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CloseIcon(modifier = Modifier.size(12.dp), tint = palette.textMuted)
                                    }
                                }
                                if (idx < visibleRecents.lastIndex) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp)
                                            .height(0.5.dp)
                                            .background(palette.borderSubtle)
                                    )
                                }
                            }
                        }
                    }
                }
                item(key = "srch_recent_sp") { Spacer(modifier = Modifier.height(14.dp)) }
            }

            if (query.isBlank()) {
                item(key = "srch_browse_genres") {
                    val genres = remember {
                        listOf(
                            "Indie" to Color(0xFF5D6644),
                            "Ambient" to Color(0xFFD4A344),
                            "Punjabi" to Color(0xFF8C5C48),
                            "Hindi Hits" to Color(0xFF476359),
                            "Electronic" to Color(0xFF4B5563),
                            "Chill" to Color(0xFF6B705C)
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Browse by genre",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                        genres.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                pair.forEach { (genre, tone) ->
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(74.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(palette.surfaceCard)
                                            .border(1.dp, palette.borderSubtle, RoundedCornerShape(14.dp))
                                            .springClickable(pressedScale = 0.96f, haptic = false) {
                                                haptics.perform(HapticEvent.PRESS)
                                                keyboardController?.hide()
                                                onQueryChange(genre)
                                                if (isValidSearchQuery(genre)) {
                                                    onSubmitSearch(genre)
                                                }
                                            }
                                            .padding(12.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .size(28.dp)
                                                .clip(CircleShape)
                                                .background(tone.copy(alpha = if (palette.isLight) 0.55f else 0.72f))
                                        )
                                        Text(
                                            text = genre,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.textPrimary,
                                            modifier = Modifier.align(Alignment.BottomStart)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (query.isBlank() && isGenuineSpotifySuggestions && spotifySuggestions.isNotEmpty()) {
                item(key = "srch_spotify_shelf") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 14.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = spotifyPlaylistLabel?.takeIf { it.isNotBlank() } ?: "Trending Picks",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(spotifySuggestions, key = { "srch_sp_${it.id}" }) { track ->
                                val isActive = track.id == activeTrackId
                                Column(
                                    modifier = Modifier
                                        .width(124.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable {
                                            haptics.perform(HapticEvent.PRESS)
                                            onPlayTrack(track, spotifySuggestions)
                                        }
                                ) {
                                    TrackArtworkImage(
                                        url = track.resolvedThumbnailUrl,
                                        contentDescription = track.title,
                                        modifier = Modifier.size(124.dp),
                                        cornerRadius = 14.dp
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = track.title,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isActive) palette.accent else palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = track.artist,
                                        fontSize = 11.sp,
                                        color = palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                        Text(
                            text = when {
                                query.isNotBlank() && searchMode == SearchMode.YOUTUBE -> "Videos (${results.size})"
                                query.isNotBlank() -> "Songs (${results.size})"
                                results.isNotEmpty() -> "Trending now"
                                else -> "Discover"
                            },
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                    if (results.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(palette.accentContainer)
                                .springClickable(pressedScale = 0.94f, haptic = false) {
                                    haptics.perform(HapticEvent.PRESS)
                                    keyboardController?.hide()
                                    onPlayTrack(results.first(), results)
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "Play all",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.accent
                            )
                        }
                    }
                }
            }

            if (results.isEmpty() && !isSearching && searchError.isNullOrBlank()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 14.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.surfaceCard)
                            .border(1.dp, palette.borderSubtle, RoundedCornerShape(14.dp))
                            .padding(18.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = if (query.isBlank()) "Search any song or artist" else "No matching tracks found",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary
                            )
                            Text(
                                text = if (query.isBlank()) {
                                    "Type a track title, artist name, mood, or paste a music link."
                                } else {
                                    "Try another spelling or pick a trending artist above."
                                },
                                fontSize = 13.sp,
                                color = palette.textSecondary
                            )
                        }
                    }
                }
            }

            items(results, key = { "srch_${it.id}" }, contentType = { "track_row" }) { track ->
                val isLiked = favorites.contains(track.id)
                val isActive = track.id == activeTrackId
                SwipeSongRow(
                    enabled = swipeSongGesture,
                    onSwipeRight = {
                        when {
                            onPlayNext != null -> onPlayNext(track)
                            onEnqueueTrack != null -> onEnqueueTrack(track)
                            else -> appSafe?.playbackManager?.playNext(track)
                        }
                    },
                    onSwipeLeft = {
                        when {
                            onEnqueueTrack != null -> onEnqueueTrack(track)
                            else -> appSafe?.playbackManager?.enqueueTrack(track)
                        }
                    }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptics.perform(HapticEvent.PRESS)
                                onRecordRecentSearchTrack?.invoke(track)
                                onPlayTrack(track, listOf(track))
                            }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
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
                                fontSize = 15.sp,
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
                                .clickable {
                                    haptics.perform(HapticEvent.PRESS)
                                    onToggleFavorite(track)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            HeartIcon(
                                modifier = Modifier.size(18.dp),
                                tint = if (isLiked) palette.accent else palette.textMuted,
                                isFilled = isLiked
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .clickable {
                                    haptics.perform(HapticEvent.PRESS)
                                    onOpenTrackOptions(track)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            MoreVertIcon(modifier = Modifier.size(18.dp), tint = palette.textSecondary)
                        }
                    }
                }
            }
        }
    }
}

private fun isValidSearchQuery(raw: String): Boolean {
    val trimmed = raw.trim()
    return trimmed.length >= 2 && trimmed.any { it.isLetterOrDigit() }
}

@Composable
private fun ArrowUpLeftIcon(
    modifier: Modifier = Modifier.size(16.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.11f
        drawLine(
            color = tint,
            start = Offset(w * 0.74f, h * 0.74f),
            end = Offset(w * 0.28f, h * 0.28f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        val head = Path().apply {
            moveTo(w * 0.28f, h * 0.60f)
            lineTo(w * 0.28f, h * 0.28f)
            lineTo(w * 0.60f, h * 0.28f)
        }
        drawPath(
            head,
            color = tint,
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}
