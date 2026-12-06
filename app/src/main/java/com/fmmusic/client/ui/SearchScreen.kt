package com.fmmusic.client.ui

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fmmusic.client.model.MusicTrack

private val TrendingSearchChips = listOf(
    "Arijit Singh",
    "Karan Aujla",
    "Shubh",
    "Diljit Dosanjh",
    "Lo-Fi Hindi",
    "AP Dhillon",
    "Workout Beats",
    "Acoustic Indie"
)

@Composable
fun SearchScreen(
    query: String,
    isSearching: Boolean,
    searchError: String?,
    results: List<MusicTrack>,
    favorites: Set<String>,
    activeTrackId: String?,
    suggestions: List<String> = emptyList(),
    listState: LazyListState = rememberLazyListState(),
    bottomContentPadding: Dp,
    onQueryChange: (String) -> Unit,
    onSubmitSearch: (String) -> Unit,
    onSelectSuggestion: (String) -> Unit = { onSubmitSearch(it) },
    onClearQuery: () -> Unit,
    onPlayTrack: (MusicTrack, List<MusicTrack>) -> Unit,
    onToggleFavorite: (MusicTrack) -> Unit,
    onOpenTrackOptions: (MusicTrack) -> Unit
) {
    val palette = LocalAppPalette.current
    val keyboardController = LocalSoftwareKeyboardController.current
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            keyboardController?.hide()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (palette.isLiquidGlass) Color.Transparent else palette.background)
    ) {
        // Title + Pill Search Field
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            Text(
                text = "Search",
                fontSize = 28.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.5).sp,
                color = palette.textPrimary
            )
            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(50))
                    .background(palette.surfaceCard)
                    .border(
                        width = 1.dp,
                        color = if (query.isNotBlank()) palette.accent.copy(alpha = 0.55f) else palette.borderSubtle,
                        shape = RoundedCornerShape(50)
                    )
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
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = TextStyle(color = palette.textPrimary, fontSize = 14.sp),
                        cursorBrush = SolidColor(palette.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                keyboardController?.hide()
                                onSubmitSearch(query)
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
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
                            .clickable(onClick = onClearQuery),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("×", color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (query.trim().length >= 2 && suggestions.isNotEmpty()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 12.dp),
                shape = RoundedCornerShape(18.dp),
                color = palette.surfaceCard,
                border = androidx.compose.foundation.BorderStroke(1.dp, palette.borderSubtle)
            ) {
                val visibleSuggestions = suggestions.take(6)
                Column {
                    visibleSuggestions.forEachIndexed { idx, suggestion ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    keyboardController?.hide()
                                    onQueryChange(suggestion)
                                    onSelectSuggestion(suggestion)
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

        // Quick Discovery Chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(bottom = 14.dp)
        ) {
            items(TrendingSearchChips, key = { "srch_chip_$it" }) { chip ->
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
                            keyboardController?.hide()
                            onQueryChange(chip)
                            onSubmitSearch(chip)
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

        if (!searchError.isNullOrBlank()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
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
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = when {
                            query.isNotBlank() -> "Results (${results.size})"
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
                                .springClickable(pressedScale = 0.94f) {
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
                            .liquidGlassSurface(RoundedCornerShape(20.dp), palette)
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
                                    "Type a track title, artist name, mood, or paste a YouTube Music link."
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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPlayTrack(track, listOf(track)) }
                        .padding(horizontal = 20.dp, vertical = 8.dp),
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
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable { onToggleFavorite(track) },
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
                            .clickable { onOpenTrackOptions(track) },
                        contentAlignment = Alignment.Center
                    ) {
                        MoreVertIcon(modifier = Modifier.size(18.dp), tint = palette.textSecondary)
                    }
                }
            }
        }
    }
}
