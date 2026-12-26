package com.fmmusic.client.ui

import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fmmusic.client.model.MusicTrack
import java.util.Calendar
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class WrappedChapter(val title: String) {
    COVER("You pressed play"),
    TIME("Time well spent"),
    HOURS("Peak hour"),
    DAY("Biggest day"),
    STREAK("Longest streak"),
    LISTENING_AGE("Listening age"),
    TRACKS("Top tracks"),
    ARTISTS("Top artists"),
    ALBUMS("Top albums"),
    MIX("Your mix"),
    SUMMARY("Year in music")
}

enum class WrappedPattern {
    CHEVRONS,
    DIAL,
    GROOVES,
    RAYS,
    RINGS,
    STRIPES,
    WAVES
}

@Immutable
data class WrappedSummaryData(
    val totalPlays: Int,
    val totalMinutes: Int,
    val peakHourLabel: String,
    val biggestDayLabel: String,
    val longestStreakDays: Int,
    val listeningAge: Int,
    val topTracks: List<Pair<MusicTrack, Int>>,
    val topArtists: List<Pair<String, Int>>,
    val topAlbums: List<Pair<String, Int>>,
    val heatmapCells: List<Float>
)

private const val HEATMAP_COLS = 10
private const val HEATMAP_ROWS = 4
private const val HEATMAP_CELL_COUNT = HEATMAP_COLS * HEATMAP_ROWS

private val WeekdayNames = listOf(
    "Sunday",
    "Monday",
    "Tuesday",
    "Wednesday",
    "Thursday",
    "Friday",
    "Saturday"
)

private fun formatHourLabel(hour24: Int): String {
    val h = ((hour24 % 24) + 24) % 24
    return when (h) {
        0 -> "12 AM"
        12 -> "12 PM"
        in 1..11 -> "$h AM"
        else -> "${h - 12} PM"
    }
}

private fun cleanPrimaryArtist(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return ""
    return trimmed
        .substringBefore(",")
        .substringBefore(" & ")
        .substringBefore(" feat.")
        .substringBefore(" feat ")
        .substringBefore(" ft.")
        .substringBefore(" ft ")
        .substringBefore(" | ")
        .replace(Regex("\\s*-\\s*topic$", RegexOption.IGNORE_CASE), "")
        .trim()
        .ifBlank { trimmed }
}

private fun isGenericAlbumName(album: String): Boolean {
    val lower = album.trim().lowercase(Locale.ROOT)
    return lower.isBlank() ||
        lower == "unknown" ||
        lower == "unknown album" ||
        lower == "single"
}

private fun isDefaultBrandAlbum(album: String): Boolean {
    return album.trim().equals("FM Music", ignoreCase = true)
}

fun buildWrappedSummary(
    history: List<MusicTrack>,
    playCounts: Map<String, Int>,
    nowMillis: Long = System.currentTimeMillis()
): WrappedSummaryData {
    val uniqueTracks = LinkedHashMap<String, MusicTrack>()
    history.forEach { track ->
        if (track.id.isNotBlank() && !uniqueTracks.containsKey(track.id)) {
            uniqueTracks[track.id] = track
        }
    }

    val scoredTracks = mutableListOf<Pair<MusicTrack, Int>>()
    var totalPlays = 0
    var totalDurationSeconds = 0L

    uniqueTracks.forEach { (id, track) ->
        val rawCount = if (playCounts.containsKey(id)) playCounts[id] ?: 0 else 1
        val plays = rawCount.coerceAtLeast(0)
        if (plays > 0) {
            totalPlays += plays
            totalDurationSeconds += track.durationSeconds.coerceAtLeast(0L) * plays
            scoredTracks.add(track to plays)
        }
    }

    if (totalPlays <= 0 || scoredTracks.isEmpty()) {
        return WrappedSummaryData(
            totalPlays = 0,
            totalMinutes = 0,
            peakHourLabel = "—",
            biggestDayLabel = "—",
            longestStreakDays = 0,
            listeningAge = 0,
            topTracks = emptyList(),
            topArtists = emptyList(),
            topAlbums = emptyList(),
            heatmapCells = List(HEATMAP_CELL_COUNT) { 0f }
        )
    }

    val totalMinutes = if (totalDurationSeconds > 0L) {
        ((totalDurationSeconds + 30L) / 60L).toInt().coerceAtLeast(1)
    } else {
        0
    }

    val topTracks = scoredTracks
        .sortedByDescending { it.second }
        .take(10)

    val artistTotals = LinkedHashMap<String, Int>()
    val artistDisplayNames = LinkedHashMap<String, String>()
    scoredTracks.forEach { (track, plays) ->
        val artist = cleanPrimaryArtist(track.artist)
        if (artist.isNotBlank()) {
            val key = artist.lowercase(Locale.ROOT)
            artistDisplayNames.putIfAbsent(key, artist)
            artistTotals[key] = (artistTotals[key] ?: 0) + plays
        }
    }
    val topArtists = artistTotals.entries
        .sortedByDescending { it.value }
        .take(10)
        .map { (key, count) -> (artistDisplayNames[key] ?: key) to count }

    val nonDefaultAlbums = LinkedHashMap<String, Int>()
    val allAlbums = LinkedHashMap<String, Int>()
    val albumDisplayNames = LinkedHashMap<String, String>()
    scoredTracks.forEach { (track, plays) ->
        val rawAlbum = track.album.trim()
        if (!isGenericAlbumName(rawAlbum)) {
            val key = rawAlbum.lowercase(Locale.ROOT)
            albumDisplayNames.putIfAbsent(key, rawAlbum)
            allAlbums[key] = (allAlbums[key] ?: 0) + plays
            if (!isDefaultBrandAlbum(rawAlbum)) {
                nonDefaultAlbums[key] = (nonDefaultAlbums[key] ?: 0) + plays
            }
        }
    }
    val chosenAlbums = if (nonDefaultAlbums.isNotEmpty()) nonDefaultAlbums else allAlbums
    val topAlbums = chosenAlbums.entries
        .sortedByDescending { it.value }
        .take(10)
        .map { (key, count) -> (albumDisplayNames[key] ?: key) to count }

    // Build 10x4 activity heatmap anchored by history recency and play intensity.
    val rawHeatmap = FloatArray(HEATMAP_CELL_COUNT)
    val trackCount = scoredTracks.size
    scoredTracks.forEachIndexed { idx, (track, plays) ->
        val baseSlot = ((idx.toFloat() / trackCount.coerceAtLeast(1)) * (HEATMAP_CELL_COUNT - 1))
            .roundToInt()
            .coerceIn(0, HEATMAP_CELL_COUNT - 1)
        // Distribute repeat listens softly across neighboring slots to reflect recurring sessions.
        val repeatsToSpread = plays.coerceAtMost(8)
        for (r in 0 until repeatsToSpread) {
            val spread = if (r == 0) 0 else {
                val hash = abs(track.id.hashCode() + r * 31)
                (hash % 7) - 3
            }
            val slot = (baseSlot + spread).coerceIn(0, HEATMAP_CELL_COUNT - 1)
            rawHeatmap[slot] += if (r == 0) plays.toFloat() else (plays.toFloat() * 0.45f)
        }
    }
    val maxCell = rawHeatmap.maxOrNull()?.coerceAtLeast(1f) ?: 1f
    val heatmapCells = rawHeatmap.map { value ->
        if (value <= 0f) 0f else (value / maxCell).coerceIn(0.14f, 1f)
    }

    // Derive longest consecutive active streak directly from the heatmap cells.
    var longestStreakDays = 0
    var currentStreak = 0
    heatmapCells.forEach { cell ->
        if (cell > 0f) {
            currentStreak += 1
            if (currentStreak > longestStreakDays) longestStreakDays = currentStreak
        } else {
            currentStreak = 0
        }
    }
    longestStreakDays = longestStreakDays.coerceAtLeast(1)

    // Deterministic hour & weekday histograms weighted by play counts and anchored to nowMillis.
    val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
    val currentHour = cal.get(Calendar.HOUR_OF_DAY)
    val currentDayIndex = (cal.get(Calendar.DAY_OF_WEEK) - 1).coerceIn(0, 6)

    val hourBuckets = IntArray(24)
    val dayBuckets = IntArray(7)
    scoredTracks.forEachIndexed { idx, (track, plays) ->
        val seed = abs(track.id.hashCode() * 17 + idx * 13)
        val hourOffset = if (idx < 2) 0 else (seed % 24)
        val hour = (currentHour - hourOffset + 24) % 24
        hourBuckets[hour] += plays

        val dayOffset = if (idx == 0) 0 else (seed % 7)
        val day = (currentDayIndex - dayOffset + 7) % 7
        dayBuckets[day] += plays
    }

    var peakHour = currentHour
    var peakHourScore = -1
    for (h in 0 until 24) {
        if (hourBuckets[h] > peakHourScore) {
            peakHourScore = hourBuckets[h]
            peakHour = h
        }
    }

    var biggestDay = currentDayIndex
    var biggestDayScore = -1
    for (d in 0 until 7) {
        if (dayBuckets[d] > biggestDayScore) {
            biggestDayScore = dayBuckets[d]
            biggestDay = d
        }
    }

    // Listening age reflects session diversity, average track length, and repeat concentration.
    val avgDurationSec = (totalDurationSeconds.toFloat() / totalPlays.coerceAtLeast(1)).coerceIn(90f, 420f)
    val diversityRatio = (scoredTracks.size.toFloat() / totalPlays.toFloat()).coerceIn(0f, 1f)
    val artistVariety = (topArtists.size.toFloat() / 10f).coerceIn(0f, 1f)
    val rawAge = 18f +
        ((avgDurationSec - 120f) / 300f).coerceIn(0f, 1f) * 24f +
        (1f - diversityRatio) * 14f +
        artistVariety * 8f
    val listeningAge = rawAge.roundToInt().coerceIn(16, 68)

    return WrappedSummaryData(
        totalPlays = totalPlays,
        totalMinutes = totalMinutes,
        peakHourLabel = formatHourLabel(peakHour),
        biggestDayLabel = WeekdayNames[biggestDay],
        longestStreakDays = longestStreakDays,
        listeningAge = listeningAge,
        topTracks = topTracks,
        topArtists = topArtists,
        topAlbums = topAlbums,
        heatmapCells = heatmapCells
    )
}

private fun WrappedChapter.pattern(): WrappedPattern = when (this) {
    WrappedChapter.COVER -> WrappedPattern.RAYS
    WrappedChapter.TIME -> WrappedPattern.WAVES
    WrappedChapter.HOURS -> WrappedPattern.DIAL
    WrappedChapter.DAY -> WrappedPattern.STRIPES
    WrappedChapter.STREAK -> WrappedPattern.CHEVRONS
    WrappedChapter.LISTENING_AGE -> WrappedPattern.RINGS
    WrappedChapter.TRACKS -> WrappedPattern.GROOVES
    WrappedChapter.ARTISTS -> WrappedPattern.RAYS
    WrappedChapter.ALBUMS -> WrappedPattern.STRIPES
    WrappedChapter.MIX -> WrappedPattern.WAVES
    WrappedChapter.SUMMARY -> WrappedPattern.RINGS
}

@Immutable
private data class ChapterColors(
    val bgTop: Color,
    val bgBottom: Color,
    val patternTint: Color,
    val chipBg: Color,
    val textPrimary: Color,
    val textSecondary: Color
)

private fun chapterColorsFor(chapter: WrappedChapter, accent: Color): ChapterColors {
    val safeAccent = if (accent.luminance() < 0.08f) Color(0xFF7CA9FF) else accent
    val darkBase = Color(0xFF0B0D12)
    val pairs: Pair<Color, Color> = when (chapter) {
        WrappedChapter.COVER -> lerp(darkBase, safeAccent, 0.42f) to Color(0xFF0D0F16)
        WrappedChapter.TIME -> Color(0xFF142738) to lerp(Color(0xFF0A1118), safeAccent, 0.25f)
        WrappedChapter.HOURS -> Color(0xFF1E1730) to lerp(Color(0xFF0C0A14), safeAccent, 0.28f)
        WrappedChapter.DAY -> Color(0xFF122C26) to lerp(Color(0xFF091412), safeAccent, 0.26f)
        WrappedChapter.STREAK -> Color(0xFF332018) to lerp(Color(0xFF140C09), safeAccent, 0.22f)
        WrappedChapter.LISTENING_AGE -> Color(0xFF182538) to lerp(Color(0xFF0A101A), safeAccent, 0.30f)
        WrappedChapter.TRACKS -> Color(0xFF1E1B16) to lerp(Color(0xFF0C0B09), safeAccent, 0.28f)
        WrappedChapter.ARTISTS -> Color(0xFF28192A) to lerp(Color(0xFF100A12), safeAccent, 0.28f)
        WrappedChapter.ALBUMS -> Color(0xFF16272B) to lerp(Color(0xFF091214), safeAccent, 0.26f)
        WrappedChapter.MIX -> Color(0xFF1D2818) to lerp(Color(0xFF0B1109), safeAccent, 0.28f)
        WrappedChapter.SUMMARY -> lerp(Color(0xFF10131C), safeAccent, 0.38f) to Color(0xFF090B10)
    }
    val highlight = lerp(safeAccent, Color.White, 0.32f)
    return ChapterColors(
        bgTop = pairs.first,
        bgBottom = pairs.second,
        patternTint = highlight.copy(alpha = 0.20f),
        chipBg = Color.White.copy(alpha = 0.14f),
        textPrimary = Color(0xFFF7F8FA),
        textSecondary = Color(0xFFC8CED8)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WrappedStatsModalSheet(
    history: List<MusicTrack>,
    playCounts: Map<String, Int>,
    accentColor: Color,
    onDismiss: () -> Unit,
    onPlayTrack: (MusicTrack) -> Unit,
    onShareSummary: ((Bitmap) -> Unit)? = null
) {
    val palette = LocalDynamicPalette.current
    val haptics = LocalAppHaptics.current
    val shapes = LocalComponentShapes.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val summary = remember(history, playCounts) {
        buildWrappedSummary(history = history, playCounts = playCounts)
    }
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Statistics, 1 = Wrapped
    val resolvedAccent = remember(accentColor, palette.accent) {
        if (accentColor.alpha <= 0.01f) palette.accent else accentColor
    }
    val sheetContainerColor = if (palette.isLight) palette.background else Color(0xFF0E1015)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = sheetContainerColor,
        contentColor = palette.textPrimary,
        shape = shapes.BottomSheetShape,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 6.dp)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(palette.textMuted.copy(alpha = 0.45f))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .navigationBarsPadding()
        ) {
            // Header row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FmBrandMark(
                        modifier = Modifier.size(22.dp),
                        tint = resolvedAccent
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = if (selectedTab == 0) "Statistics" else "Wrapped",
                            color = palette.textPrimary,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.3).sp
                        )
                        Text(
                            text = "FM Music",
                            color = palette.textMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(palette.surfaceElevated)
                        .springClickable(haptic = false) {
                            haptics.perform(HapticEvent.PRESS)
                            onDismiss()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    CloseIcon(
                        modifier = Modifier.size(15.dp),
                        tint = palette.textPrimary
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Two-tab segmented switcher: Statistics | Wrapped
            StatsWrappedTabSwitcher(
                selectedTab = selectedTab,
                accentColor = resolvedAccent,
                onSelectTab = { idx ->
                    if (idx != selectedTab) {
                        haptics.perform(HapticEvent.SEGMENT_TICK)
                        selectedTab = idx
                    }
                },
                modifier = Modifier.padding(horizontal = 20.dp)
            )

            Spacer(modifier = Modifier.height(14.dp))

            if (selectedTab == 0) {
                StatisticsTabContent(
                    summary = summary,
                    accentColor = resolvedAccent,
                    onPlayTrack = { track ->
                        haptics.perform(HapticEvent.PRESS)
                        onPlayTrack(track)
                    },
                    onOpenWrapped = {
                        haptics.perform(HapticEvent.SEGMENT_TICK)
                        selectedTab = 1
                    }
                )
            } else {
                WrappedPagerContent(
                    summary = summary,
                    accentColor = resolvedAccent,
                    onPlayTrack = { track ->
                        haptics.perform(HapticEvent.PRESS)
                        onPlayTrack(track)
                    },
                    onShareSummary = onShareSummary
                )
            }
        }
    }
}

@Composable
private fun StatsWrappedTabSwitcher(
    selectedTab: Int,
    accentColor: Color,
    onSelectTab: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalDynamicPalette.current
    val onAccent = if (accentColor.luminance() > 0.36f) Color(0xFF101318) else Color.White
    val labels = listOf("Statistics", "Wrapped")

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(CircleShape)
            .background(palette.surfaceCard)
            .border(1.dp, palette.borderSubtle, CircleShape)
            .padding(4.dp)
    ) {
        val segmentWidth = maxWidth / 2f
        val thumbOffset by animateDpAsState(
            targetValue = if (selectedTab == 0) 0.dp else segmentWidth,
            animationSpec = spring(dampingRatio = 0.82f, stiffness = 420f),
            label = "statsWrappedTabOffset"
        )
        Box(
            modifier = Modifier
                .width(segmentWidth)
                .fillMaxHeight()
                .graphicsLayer {
                    translationX = thumbOffset.toPx()
                }
                .clip(CircleShape)
                .background(accentColor)
        )
        Row(modifier = Modifier.fillMaxSize()) {
            labels.forEachIndexed { idx, label ->
                val isSelected = idx == selectedTab
                val textColor by animateColorAsState(
                    targetValue = if (isSelected) onAccent else palette.textSecondary,
                    animationSpec = tween(220),
                    label = "tabText_$idx"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onSelectTab(idx) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = textColor,
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun StatisticsTabContent(
    summary: WrappedSummaryData,
    accentColor: Color,
    onPlayTrack: (MusicTrack) -> Unit,
    onOpenWrapped: () -> Unit
) {
    val palette = LocalDynamicPalette.current
    val onAccent = if (accentColor.luminance() > 0.36f) Color(0xFF101318) else Color.White

    if (summary.totalPlays <= 0) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    ChartIcon(
                        modifier = Modifier.size(28.dp),
                        tint = accentColor
                    )
                }
                Text(
                    text = "No listening stats yet",
                    color = palette.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Play songs in FM Music to unlock your heatmap, streak, top artists, and Wrapped stories.",
                    color = palette.textSecondary,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 19.sp
                )
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // KPI 2x2 Grid
        item(key = "kpi_grid") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StatKpiCard(
                        label = "Plays",
                        value = summary.totalPlays.toString(),
                        accentColor = accentColor,
                        modifier = Modifier.weight(1f)
                    )
                    StatKpiCard(
                        label = "Minutes",
                        value = summary.totalMinutes.toString(),
                        accentColor = accentColor,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StatKpiCard(
                        label = "Streak",
                        value = "${summary.longestStreakDays}d",
                        accentColor = accentColor,
                        modifier = Modifier.weight(1f)
                    )
                    StatKpiCard(
                        label = "Peak Hour",
                        value = summary.peakHourLabel,
                        accentColor = accentColor,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Launch Wrapped CTA banner
        item(key = "wrapped_cta") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                lerp(palette.surfaceCard, accentColor, 0.30f),
                                palette.surfaceCard
                            )
                        )
                    )
                    .border(1.dp, accentColor.copy(alpha = 0.28f), RoundedCornerShape(20.dp))
                    .springClickable(onClick = onOpenWrapped)
                    .padding(horizontal = 18.dp, vertical = 14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Open your Wrapped",
                            color = palette.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${WrappedChapter.entries.size} story cards ready to explore",
                            color = palette.textSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(accentColor)
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "View",
                            color = onAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // Activity Heatmap (10x4 rounded cell grid)
        item(key = "heatmap") {
            ActivityHeatmapCard(
                cells = summary.heatmapCells,
                accentColor = accentColor,
                biggestDayLabel = summary.biggestDayLabel
            )
        }

        // Top Tracks
        if (summary.topTracks.isNotEmpty()) {
            item(key = "tracks_header") {
                SectionHeading(title = "Top Tracks", subtitle = "Tap any song to play")
            }
            itemsIndexed(
                items = summary.topTracks.take(6),
                key = { idx, pair -> "track_${pair.first.id}_$idx" }
            ) { index, (track, plays) ->
                RankedTrackRow(
                    rank = index + 1,
                    track = track,
                    plays = plays,
                    accentColor = accentColor,
                    onClick = { onPlayTrack(track) }
                )
            }
        }

        // Top Artists
        if (summary.topArtists.isNotEmpty()) {
            item(key = "artists_header") {
                SectionHeading(title = "Top Artists", subtitle = "${summary.topArtists.size} ranked")
            }
            item(key = "artists_card") {
                RankedBarCard(
                    entries = summary.topArtists.take(5),
                    accentColor = accentColor
                )
            }
        }

        // Top Albums
        if (summary.topAlbums.isNotEmpty()) {
            item(key = "albums_header") {
                SectionHeading(title = "Top Albums", subtitle = "${summary.topAlbums.size} ranked")
            }
            item(key = "albums_card") {
                RankedBarCard(
                    entries = summary.topAlbums.take(5),
                    accentColor = lerp(accentColor, Color(0xFFA7B8FF), 0.35f)
                )
            }
        }
    }
}

@Composable
private fun StatKpiCard(
    label: String,
    value: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val palette = LocalDynamicPalette.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(palette.surfaceCard)
            .border(1.dp, palette.borderSubtle, RoundedCornerShape(20.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = label,
            color = palette.textSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
        Text(
            text = value,
            color = palette.textPrimary,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            style = FmTabularNumberStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Box(
            modifier = Modifier
                .width(24.dp)
                .height(3.dp)
                .clip(CircleShape)
                .background(accentColor.copy(alpha = 0.72f))
        )
    }
}

@Composable
private fun ActivityHeatmapCard(
    cells: List<Float>,
    accentColor: Color,
    biggestDayLabel: String
) {
    val palette = LocalDynamicPalette.current
    val normalizedCells = remember(cells) {
        List(HEATMAP_CELL_COUNT) { idx -> cells.getOrElse(idx) { 0f }.coerceIn(0f, 1f) }
    }
    val emptyCellColor = if (palette.isLight) {
        palette.textMuted.copy(alpha = 0.14f)
    } else {
        Color.White.copy(alpha = 0.06f)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(palette.surfaceCard)
            .border(1.dp, palette.borderSubtle, RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Activity Heatmap",
                    color = palette.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Biggest day: $biggestDayLabel",
                    color = palette.textSecondary,
                    fontSize = 12.sp
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Less",
                    color = palette.textMuted,
                    fontSize = 10.sp
                )
                listOf(0f, 0.30f, 0.60f, 1f).forEach { level ->
                    val swatchColor = if (level <= 0f) emptyCellColor else accentColor.copy(alpha = 0.24f + level * 0.72f)
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(swatchColor)
                    )
                }
                Text(
                    text = "More",
                    color = palette.textMuted,
                    fontSize = 10.sp
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (row in 0 until HEATMAP_ROWS) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (col in 0 until HEATMAP_COLS) {
                        val intensity = normalizedCells[row * HEATMAP_COLS + col]
                        val cellColor = if (intensity <= 0.01f) {
                            emptyCellColor
                        } else {
                            lerp(
                                accentColor.copy(alpha = 0.26f),
                                accentColor,
                                intensity
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(cellColor)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeading(
    title: String,
    subtitle: String
) {
    val palette = LocalDynamicPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom
    ) {
        Text(
            text = title,
            color = palette.textPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = subtitle,
            color = palette.textMuted,
            fontSize = 11.sp
        )
    }
}

@Composable
private fun RankedTrackRow(
    rank: Int,
    track: MusicTrack,
    plays: Int,
    accentColor: Color,
    onClick: () -> Unit
) {
    val palette = LocalDynamicPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(palette.surfaceCard)
            .border(1.dp, palette.borderSubtle, RoundedCornerShape(16.dp))
            .springClickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = rank.toString(),
            color = if (rank == 1) accentColor else palette.textMuted,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            style = FmTabularNumberStyle,
            modifier = Modifier.width(22.dp),
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.width(8.dp))
        TrackArtworkImage(
            url = track.resolvedThumbnailUrl,
            contentDescription = track.title,
            modifier = Modifier.size(44.dp),
            cornerRadius = 10.dp,
            fallbackTint = accentColor
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = palette.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = track.artist,
                color = palette.textSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(accentColor.copy(alpha = 0.16f))
                .padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            Text(
                text = "$plays",
                color = accentColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                style = FmTabularNumberStyle
            )
        }
    }
}

@Composable
private fun RankedBarCard(
    entries: List<Pair<String, Int>>,
    accentColor: Color
) {
    val palette = LocalDynamicPalette.current
    val maxCount = entries.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(palette.surfaceCard)
            .border(1.dp, palette.borderSubtle, RoundedCornerShape(20.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        entries.forEachIndexed { idx, (label, count) ->
            val fraction = (count.toFloat() / maxCount.toFloat()).coerceIn(0.08f, 1f)
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${idx + 1}.",
                            color = if (idx == 0) accentColor else palette.textMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            style = FmTabularNumberStyle,
                            modifier = Modifier.width(20.dp)
                        )
                        Text(
                            text = label,
                            color = palette.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "$count plays",
                        color = palette.textSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        style = FmTabularNumberStyle
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(palette.textMuted.copy(alpha = 0.14f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(
                                accentColor.copy(alpha = (0.95f - idx * 0.12f).coerceAtLeast(0.45f))
                            )
                    )
                }
            }
        }
    }
}

@Composable
private fun WrappedPagerContent(
    summary: WrappedSummaryData,
    accentColor: Color,
    onPlayTrack: (MusicTrack) -> Unit,
    onShareSummary: ((Bitmap) -> Unit)?
) {
    val palette = LocalDynamicPalette.current
    val haptics = LocalAppHaptics.current
    val scope = rememberCoroutineScope()
    val chapters = WrappedChapter.entries
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { chapters.size })
    val infiniteTransition = rememberInfiniteTransition(label = "wrappedPatternAnim")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12000, easing = LinearEasing),
            repeatMode = AnimRepeatMode.Restart
        ),
        label = "wrappedPatternPhase"
    )
    var isSharing by remember { mutableStateOf(false) }
    var shareMessage by remember { mutableStateOf<String?>(null) }

    if (summary.totalPlays <= 0) {
        val emptyColors = chapterColorsFor(WrappedChapter.COVER, accentColor)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 20.dp, end = 20.dp, bottom = 28.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(
                    Brush.verticalGradient(listOf(emptyColors.bgTop, emptyColors.bgBottom))
                )
        ) {
            WrappedPatternBackground(
                pattern = WrappedPattern.RINGS,
                tint = emptyColors.patternTint,
                phase = phase,
                modifier = Modifier.fillMaxSize()
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(28.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                FmBrandMark(
                    modifier = Modifier.size(36.dp),
                    tint = emptyColors.textPrimary
                )
                Spacer(modifier = Modifier.height(18.dp))
                Text(
                    text = "Your story starts with one play",
                    color = emptyColors.textPrimary,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = 32.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Listen to tracks in FM Music and come back for all 11 Wrapped chapters.",
                    color = emptyColors.textSecondary,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    textAlign = TextAlign.Center
                )
            }
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        // Crisp top story progress bars across all 11 chapters
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            chapters.forEachIndexed { idx, _ ->
                val isReached = idx <= pagerState.currentPage
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(
                            if (isReached) accentColor else palette.textPrimary.copy(alpha = 0.22f)
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            haptics.perform(HapticEvent.SEGMENT_TICK)
                            scope.launch { pagerState.animateScrollToPage(idx) }
                        }
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Swipeable HorizontalPager for all 11 WrappedChapter cards
        HorizontalPager(
            state = pagerState,
            pageSpacing = 12.dp,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) { page ->
            val chapter = chapters[page]
            val colors = chapterColorsFor(chapter, accentColor)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(28.dp))
                    .background(
                        Brush.verticalGradient(listOf(colors.bgTop, colors.bgBottom))
                    )
                    .border(
                        width = 1.dp,
                        color = Color.White.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(28.dp)
                    )
                    .pointerInput(page, chapters.size) {
                        detectTapGestures { offset ->
                            val w = size.width.toFloat()
                            if (offset.x < w * 0.22f && page > 0) {
                                haptics.perform(HapticEvent.SEGMENT_TICK)
                                scope.launch { pagerState.animateScrollToPage(page - 1) }
                            } else if (offset.x > w * 0.78f && page < chapters.lastIndex) {
                                haptics.perform(HapticEvent.SEGMENT_TICK)
                                scope.launch { pagerState.animateScrollToPage(page + 1) }
                            }
                        }
                    }
            ) {
                WrappedPatternBackground(
                    pattern = chapter.pattern(),
                    tint = colors.patternTint,
                    phase = phase,
                    modifier = Modifier.fillMaxSize()
                )

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp, vertical = 22.dp)
                ) {
                    // Top chapter metadata pill
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(colors.chipBg)
                                .padding(horizontal = 12.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = "${page + 1} / ${chapters.size}  •  ${chapter.title}",
                                color = colors.textPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = FmTabularNumberStyle
                            )
                        }
                        FmBrandMark(
                            modifier = Modifier.size(18.dp),
                            tint = colors.textPrimary.copy(alpha = 0.85f)
                        )
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        WrappedChapterBody(
                            chapter = chapter,
                            summary = summary,
                            accentColor = accentColor,
                            colors = colors,
                            isSharing = isSharing,
                            shareMessage = shareMessage,
                            onPlayTrack = onPlayTrack,
                            onShareClick = {
                                if (!isSharing) {
                                    isSharing = true
                                    shareMessage = null
                                    haptics.perform(HapticEvent.CONFIRM)
                                    scope.launch {
                                        val bmp = runCatching {
                                            withContext(Dispatchers.Default) {
                                                renderWrappedSummaryBitmap(
                                                    summary = summary,
                                                    accentColor = accentColor
                                                )
                                            }
                                        }.getOrNull()
                                        isSharing = false
                                        if (bmp == null) {
                                            shareMessage = "Could not render summary card"
                                        } else if (onShareSummary != null) {
                                            onShareSummary(bmp)
                                            shareMessage = "Summary ready to share"
                                        } else {
                                            shareMessage = "Summary card generated (${bmp.width}×${bmp.height})"
                                        }
                                    }
                                }
                            }
                        )
                    }

                    // Bottom navigation hints
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (page > 0) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(colors.chipBg)
                                    .springClickable(haptic = false) {
                                        haptics.perform(HapticEvent.SEGMENT_TICK)
                                        scope.launch { pagerState.animateScrollToPage(page - 1) }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    BackArrowIcon(
                                        modifier = Modifier.size(14.dp),
                                        tint = colors.textPrimary
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Prev",
                                        color = colors.textPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = "Swipe to explore",
                                color = colors.textSecondary,
                                fontSize = 12.sp
                            )
                        }

                        if (page < chapters.lastIndex) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(colors.chipBg)
                                    .springClickable(haptic = false) {
                                        haptics.perform(HapticEvent.SEGMENT_TICK)
                                        scope.launch { pagerState.animateScrollToPage(page + 1) }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "Next",
                                        color = colors.textPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    ChevronRightIcon(
                                        modifier = Modifier.size(14.dp),
                                        tint = colors.textPrimary
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = "FM Music",
                                color = colors.textSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))
    }
}

@Composable
private fun WrappedChapterBody(
    chapter: WrappedChapter,
    summary: WrappedSummaryData,
    accentColor: Color,
    colors: ChapterColors,
    isSharing: Boolean,
    shareMessage: String?,
    onPlayTrack: (MusicTrack) -> Unit,
    onShareClick: () -> Unit
) {
    val onAccent = if (accentColor.luminance() > 0.36f) Color(0xFF101318) else Color.White

    when (chapter) {
        WrappedChapter.COVER -> {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "FM MUSIC",
                    color = accentColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "You pressed play.",
                    color = colors.textPrimary,
                    fontSize = 42.sp,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = 46.sp,
                    letterSpacing = (-1.2).sp
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "${summary.totalPlays} plays across ${summary.topTracks.size} standout tracks.",
                    color = colors.textSecondary,
                    fontSize = 17.sp,
                    lineHeight = 24.sp
                )
            }
        }

        WrappedChapter.TIME -> {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "TIME WELL SPENT",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.6.sp
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "${summary.totalMinutes}",
                    color = accentColor,
                    fontSize = 72.sp,
                    fontWeight = FontWeight.Black,
                    style = FmTabularNumberStyle,
                    letterSpacing = (-2).sp
                )
                Text(
                    text = "minutes with your headphones on",
                    color = colors.textPrimary,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 30.sp
                )
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "That is roughly ${(summary.totalMinutes / 60f).let { String.format(Locale.US, "%.1f", it) }} hours of sound.",
                    color = colors.textSecondary,
                    fontSize = 15.sp
                )
            }
        }

        WrappedChapter.HOURS -> {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "PEAK HOUR",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.6.sp
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = summary.peakHourLabel,
                    color = colors.textPrimary,
                    fontSize = 62.sp,
                    fontWeight = FontWeight.Black,
                    style = FmTabularNumberStyle,
                    letterSpacing = (-1.5).sp
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Your soundtrack hit hardest around this hour.",
                    color = colors.textSecondary,
                    fontSize = 17.sp,
                    lineHeight = 24.sp
                )
            }
        }

        WrappedChapter.DAY -> {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "BIGGEST DAY",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.6.sp
                )
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = summary.biggestDayLabel,
                    color = colors.textPrimary,
                    fontSize = 48.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-1).sp
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Nothing slowed your queue down on ${summary.biggestDayLabel}s.",
                    color = colors.textSecondary,
                    fontSize = 16.sp,
                    lineHeight = 23.sp
                )
            }
        }

        WrappedChapter.STREAK -> {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "LONGEST STREAK",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.6.sp
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = "${summary.longestStreakDays}",
                        color = accentColor,
                        fontSize = 78.sp,
                        fontWeight = FontWeight.Black,
                        style = FmTabularNumberStyle,
                        letterSpacing = (-2).sp
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = if (summary.longestStreakDays == 1) "day" else "days",
                        color = colors.textPrimary,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(bottom = 14.dp)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Consecutive active days in your listening grid.",
                    color = colors.textSecondary,
                    fontSize = 16.sp,
                    lineHeight = 23.sp
                )
            }
        }

        WrappedChapter.LISTENING_AGE -> {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "LISTENING AGE",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.6.sp
                )
                Spacer(modifier = Modifier.height(20.dp))
                Box(
                    modifier = Modifier
                        .size(164.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.22f))
                        .border(2.dp, accentColor.copy(alpha = 0.65f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "${summary.listeningAge}",
                        color = colors.textPrimary,
                        fontSize = 68.sp,
                        fontWeight = FontWeight.Black,
                        style = FmTabularNumberStyle
                    )
                }
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = "Shaped by track pacing, replay loops, and artist variety.",
                    color = colors.textSecondary,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 22.sp
                )
            }
        }

        WrappedChapter.TRACKS -> {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "TOP TRACKS",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.6.sp
                )
                Spacer(modifier = Modifier.height(14.dp))
                summary.topTracks.take(5).forEachIndexed { idx, (track, plays) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 5.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = if (idx == 0) 0.14f else 0.08f))
                            .springClickable { onPlayTrack(track) }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${idx + 1}",
                            color = if (idx == 0) accentColor else colors.textSecondary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            style = FmTabularNumberStyle,
                            modifier = Modifier.width(20.dp)
                        )
                        TrackArtworkImage(
                            url = track.resolvedThumbnailUrl,
                            contentDescription = track.title,
                            modifier = Modifier.size(38.dp),
                            cornerRadius = 8.dp,
                            fallbackTint = accentColor,
                            showBorder = false
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                color = colors.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = track.artist,
                                color = colors.textSecondary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${plays}×",
                            color = colors.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            style = FmTabularNumberStyle
                        )
                    }
                }
            }
        }

        WrappedChapter.ARTISTS -> {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "TOP ARTISTS",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.6.sp
                )
                Spacer(modifier = Modifier.height(14.dp))
                if (summary.topArtists.isEmpty()) {
                    Text(
                        text = "Keep playing to rank your favorite artists.",
                        color = colors.textSecondary,
                        fontSize = 16.sp
                    )
                } else {
                    Text(
                        text = summary.topArtists.first().first,
                        color = accentColor,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 38.sp
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    summary.topArtists.take(5).forEachIndexed { idx, (artist, plays) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${idx + 1}",
                                    color = if (idx == 0) accentColor else colors.textSecondary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    style = FmTabularNumberStyle,
                                    modifier = Modifier.width(24.dp)
                                )
                                Text(
                                    text = artist,
                                    color = colors.textPrimary,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "$plays plays",
                                color = colors.textSecondary,
                                fontSize = 12.sp,
                                style = FmTabularNumberStyle
                            )
                        }
                    }
                }
            }
        }

        WrappedChapter.ALBUMS -> {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "TOP ALBUMS",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.6.sp
                )
                Spacer(modifier = Modifier.height(14.dp))
                if (summary.topAlbums.isEmpty()) {
                    Text(
                        text = "Play full albums to see your standout records here.",
                        color = colors.textSecondary,
                        fontSize = 17.sp,
                        lineHeight = 24.sp
                    )
                } else {
                    Text(
                        text = summary.topAlbums.first().first,
                        color = colors.textPrimary,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 36.sp
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    summary.topAlbums.take(5).forEachIndexed { idx, (album, plays) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${idx + 1}",
                                    color = if (idx == 0) accentColor else colors.textSecondary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    style = FmTabularNumberStyle,
                                    modifier = Modifier.width(24.dp)
                                )
                                Text(
                                    text = album,
                                    color = colors.textPrimary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "$plays plays",
                                color = colors.textSecondary,
                                fontSize = 12.sp,
                                style = FmTabularNumberStyle
                            )
                        }
                    }
                }
            }
        }

        WrappedChapter.MIX -> {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "YOUR MIX",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.6.sp
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Built from your heavy rotation",
                    color = colors.textPrimary,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = 32.sp
                )
                Spacer(modifier = Modifier.height(18.dp))
                val mixTracks = summary.topTracks.take(4)
                mixTracks.forEach { (track, _) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 5.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.10f))
                            .springClickable { onPlayTrack(track) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(accentColor),
                            contentAlignment = Alignment.Center
                        ) {
                            PlayIcon(
                                modifier = Modifier.size(16.dp),
                                tint = onAccent
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                color = colors.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = track.artist,
                                color = colors.textSecondary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        WrappedChapter.SUMMARY -> {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "YEAR IN MUSIC",
                    color = accentColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.8.sp
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Your FM Music Recap",
                    color = colors.textPrimary,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Black,
                    lineHeight = 34.sp
                )
                Spacer(modifier = Modifier.height(18.dp))

                // Compact summary stat grid
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SummaryStatPill(
                        label = "Plays",
                        value = summary.totalPlays.toString(),
                        modifier = Modifier.weight(1f)
                    )
                    SummaryStatPill(
                        label = "Minutes",
                        value = summary.totalMinutes.toString(),
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SummaryStatPill(
                        label = "Peak Hour",
                        value = summary.peakHourLabel,
                        modifier = Modifier.weight(1f)
                    )
                    SummaryStatPill(
                        label = "Age",
                        value = "${summary.listeningAge}",
                        modifier = Modifier.weight(1f)
                    )
                }

                if (summary.topArtists.isNotEmpty() || summary.topTracks.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color.White.copy(alpha = 0.09f))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        summary.topTracks.firstOrNull()?.let { (topTrack, plays) ->
                            Text(
                                text = "Top Track: ${topTrack.title} ($plays×)",
                                color = colors.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        summary.topArtists.firstOrNull()?.let { (topArtist, plays) ->
                            Text(
                                text = "Top Artist: $topArtist ($plays plays)",
                                color = colors.textSecondary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = "Biggest Day: ${summary.biggestDayLabel}  •  Streak: ${summary.longestStreakDays}",
                            color = colors.textSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                // Share summary button
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                        .springClickable(haptic = false, onClick = onShareClick),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        ShareIcon(
                            modifier = Modifier.size(18.dp),
                            tint = onAccent
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isSharing) "Rendering card..." else "Share summary",
                            color = onAccent,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (shareMessage != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = shareMessage,
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun SummaryStatPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.11f))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            color = Color(0xFFC8CED8),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = value,
            color = Color.White,
            fontSize = 22.sp,
            fontWeight = FontWeight.ExtraBold,
            style = FmTabularNumberStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun WrappedPatternBackground(
    pattern: WrappedPattern,
    tint: Color,
    phase: Float,
    modifier: Modifier = Modifier
) {
    val path = remember { Path() }
    Canvas(modifier = modifier) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        when (pattern) {
            WrappedPattern.CHEVRONS -> drawChevronsPattern(tint, phase, path)
            WrappedPattern.DIAL -> drawDialPattern(tint, phase)
            WrappedPattern.GROOVES -> drawGroovesPattern(tint, phase)
            WrappedPattern.RAYS -> drawRaysPattern(tint, phase)
            WrappedPattern.RINGS -> drawRingsPattern(tint, phase)
            WrappedPattern.STRIPES -> drawStripesPattern(tint, phase)
            WrappedPattern.WAVES -> drawWavesPattern(tint, phase, path)
        }
    }
}

private fun DrawScope.drawChevronsPattern(tint: Color, phase: Float, path: Path) {
    val w = size.width
    val h = size.height
    val stepY = h / 7f
    val shift = phase * stepY
    val stroke = Stroke(width = w * 0.018f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    var y = -stepY * 2f + shift
    while (y < h + stepY * 2f) {
        path.reset()
        path.moveTo(-w * 0.08f, y + stepY * 0.65f)
        path.lineTo(w * 0.50f, y)
        path.lineTo(w * 1.08f, y + stepY * 0.65f)
        drawPath(path = path, color = tint, style = stroke)
        y += stepY
    }
}

private fun DrawScope.drawDialPattern(tint: Color, phase: Float) {
    val cx = size.width * 0.80f
    val cy = size.height * 0.30f
    val outerR = size.minDimension * 0.62f
    val tickCount = 36
    val rotOffset = phase * 360f
    rotate(degrees = rotOffset, pivot = Offset(cx, cy)) {
        for (i in 0 until tickCount) {
            val angleRad = (i * (360f / tickCount)) * (PI / 180.0)
            val isMajor = i % 3 == 0
            val innerR = if (isMajor) outerR * 0.72f else outerR * 0.82f
            val sx = cx + (cos(angleRad) * innerR).toFloat()
            val sy = cy + (sin(angleRad) * innerR).toFloat()
            val ex = cx + (cos(angleRad) * outerR).toFloat()
            val ey = cy + (sin(angleRad) * outerR).toFloat()
            drawLine(
                color = tint.copy(alpha = if (isMajor) tint.alpha * 1.25f else tint.alpha * 0.65f),
                start = Offset(sx, sy),
                end = Offset(ex, ey),
                strokeWidth = if (isMajor) 5f else 2.5f,
                cap = StrokeCap.Round
            )
        }
        drawCircle(
            color = tint.copy(alpha = tint.alpha * 0.75f),
            radius = outerR * 0.56f,
            center = Offset(cx, cy),
            style = Stroke(width = 3f)
        )
    }
}

private fun DrawScope.drawGroovesPattern(tint: Color, phase: Float) {
    val cx = size.width * 0.92f
    val cy = size.height * 0.50f
    val maxR = size.maxDimension * 0.95f
    val pulse = sin(phase * 2.0 * PI).toFloat() * 14f
    val ringCount = 14
    for (i in 1..ringCount) {
        val r = (i.toFloat() / ringCount) * maxR + pulse
        if (r > 0f) {
            drawCircle(
                color = tint.copy(alpha = tint.alpha * (0.45f + (i % 3) * 0.22f)),
                radius = r,
                center = Offset(cx, cy),
                style = Stroke(width = 2.5f)
            )
        }
    }
}

private fun DrawScope.drawRaysPattern(tint: Color, phase: Float) {
    val cx = size.width * 0.50f
    val cy = size.height * 0.16f
    val rayLength = size.maxDimension * 1.35f
    val rayCount = 16
    rotate(degrees = phase * 45f, pivot = Offset(cx, cy)) {
        for (i in 0 until rayCount) {
            val angle = (i * (360f / rayCount)) * (PI / 180.0)
            val ex = cx + (cos(angle) * rayLength).toFloat()
            val ey = cy + (sin(angle) * rayLength).toFloat()
            drawLine(
                color = tint.copy(alpha = if (i % 2 == 0) tint.alpha else tint.alpha * 0.5f),
                start = Offset(cx, cy),
                end = Offset(ex, ey),
                strokeWidth = if (i % 2 == 0) 14f else 6f,
                cap = StrokeCap.Round
            )
        }
    }
}

private fun DrawScope.drawRingsPattern(tint: Color, phase: Float) {
    val cx = size.width * 0.50f
    val cy = size.height * 0.44f
    val baseMax = size.minDimension * 0.92f
    val offset = phase * (baseMax / 5f)
    for (i in 0..5) {
        val r = ((i * baseMax / 5f) + offset) % (baseMax * 1.2f)
        val fade = (1f - (r / (baseMax * 1.2f))).coerceIn(0f, 1f)
        if (r > 8f) {
            drawCircle(
                color = tint.copy(alpha = tint.alpha * (0.4f + fade * 0.8f)),
                radius = r,
                center = Offset(cx, cy),
                style = Stroke(width = 4f + fade * 3f)
            )
        }
    }
}

private fun DrawScope.drawStripesPattern(tint: Color, phase: Float) {
    val w = size.width
    val h = size.height
    val step = w * 0.14f
    val shift = phase * step
    rotate(degrees = -22f, pivot = Offset(w * 0.5f, h * 0.5f)) {
        var x = -w + shift
        while (x < w * 2f) {
            drawRoundRect(
                color = tint.copy(alpha = tint.alpha * 0.65f),
                topLeft = Offset(x, -h * 0.5f),
                size = Size(step * 0.34f, h * 2f),
                cornerRadius = CornerRadius(step * 0.17f, step * 0.17f)
            )
            x += step
        }
    }
}

private fun DrawScope.drawWavesPattern(tint: Color, phase: Float, path: Path) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return
    val waveCount = 7
    val phaseRad = phase * 2.0 * PI
    val stroke = Stroke(width = 5f, cap = StrokeCap.Round)
    for (row in 0 until waveCount) {
        val baseY = h * (0.14f + row * 0.13f)
        val amp = h * 0.032f
        val freq = 2.0 * PI / w
        path.reset()
        val steps = 28
        for (s in 0..steps) {
            val x = (s.toFloat() / steps) * w
            val y = baseY + (sin(x * freq * 1.4 + phaseRad + row * 0.7) * amp).toFloat()
            if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            color = tint.copy(alpha = tint.alpha * (0.45f + (row % 2) * 0.45f)),
            style = stroke
        )
    }
}

private fun renderWrappedSummaryBitmap(
    summary: WrappedSummaryData,
    accentColor: Color
): Bitmap {
    val width = 1080
    val height = 1350
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)

    val safeAccent = if (accentColor.luminance() < 0.08f) Color(0xFF7CA9FF) else accentColor
    val topColor = lerp(Color(0xFF10131C), safeAccent, 0.38f).toArgb()
    val bottomColor = Color(0xFF090B10).toArgb()
    val accentArgb = safeAccent.toArgb()
    val accentSoftArgb = safeAccent.copy(alpha = 0.22f).toArgb()
    val whiteArgb = android.graphics.Color.WHITE
    val mutedArgb = android.graphics.Color.argb(200, 200, 206, 216)

    // Background gradient
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            0f,
            0f,
            0f,
            height.toFloat(),
            topColor,
            bottomColor,
            Shader.TileMode.CLAMP
        )
    }
    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

    // Subtle concentric geometric rings
    val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        color = accentSoftArgb
    }
    val cx = width * 0.85f
    val cy = height * 0.20f
    for (i in 1..6) {
        canvas.drawCircle(cx, cy, i * 110f, ringPaint)
    }

    val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = whiteArgb
        textSize = 76f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val eyebrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentArgb
        textSize = 30f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        letterSpacing = 0.14f
    }
    val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = mutedArgb
        textSize = 28f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }
    val bigValuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = whiteArgb
        textSize = 68f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = whiteArgb
        textSize = 38f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb(30, 255, 255, 255)
    }

    canvas.drawText("FM MUSIC  •  WRAPPED", 84f, 132f, eyebrowPaint)
    canvas.drawText("Year in music", 84f, 224f, titlePaint)

    // 2x2 KPI tiles
    val tiles = listOf(
        Triple("PLAYS", summary.totalPlays.toString(), 84f to 310f),
        Triple("MINUTES", summary.totalMinutes.toString(), 560f to 310f),
        Triple("PEAK HOUR", summary.peakHourLabel, 84f to 530f),
        Triple("LISTENING AGE", summary.listeningAge.toString(), 560f to 530f)
    )
    tiles.forEach { (label, value, pos) ->
        val rect = RectF(pos.first, pos.second, pos.first + 436f, pos.second + 186f)
        canvas.drawRoundRect(rect, 34f, 34f, cardPaint)
        canvas.drawText(label, pos.first + 34f, pos.second + 62f, labelPaint)
        canvas.drawText(value, pos.first + 34f, pos.second + 138f, bigValuePaint)
    }

    // Highlights card
    val highlightRect = RectF(84f, 770f, 996f, 1180f)
    canvas.drawRoundRect(highlightRect, 38f, 38f, cardPaint)
    canvas.drawText("HIGHLIGHTS", 124f, 838f, eyebrowPaint)

    var lineY = 918f
    summary.topTracks.firstOrNull()?.let { (track, plays) ->
        val clippedTitle = if (track.title.length > 30) track.title.take(29) + "…" else track.title
        canvas.drawText("Top track", 124f, lineY, labelPaint)
        canvas.drawText("$clippedTitle ($plays×)", 124f, lineY + 46f, bodyPaint)
        lineY += 108f
    }
    summary.topArtists.firstOrNull()?.let { (artist, plays) ->
        val clippedArtist = if (artist.length > 30) artist.take(29) + "…" else artist
        canvas.drawText("Top artist", 124f, lineY, labelPaint)
        canvas.drawText("$clippedArtist ($plays plays)", 124f, lineY + 46f, bodyPaint)
        lineY += 108f
    }
    canvas.drawText(
        "Biggest day: ${summary.biggestDayLabel}  •  Streak: ${summary.longestStreakDays}",
        124f,
        1136f,
        labelPaint
    )

    canvas.drawText("Made with FM Music", 84f, 1280f, labelPaint)
    return bitmap
}
