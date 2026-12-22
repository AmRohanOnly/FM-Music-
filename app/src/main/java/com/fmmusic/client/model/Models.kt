package com.fmmusic.client.model

import androidx.compose.runtime.Immutable

private val THUMB_SIZE_REGEX = Regex("=w\\d+-h\\d+[^\"&\\s]*")
private val YT_VIDEO_ID_REGEX = Regex("[a-zA-Z0-9_-]{11}")

@Immutable
@Immutable
data class LyricWord(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

@Immutable
data class SyncedLyricLine(
    val timestampMs: Long,
    val text: String,
    val words: List<LyricWord> = emptyList()
)

@Immutable
data class MusicTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "FM Music",
    val durationSeconds: Long = 240,
    val vibe: String = "Top hits",
    val youtubeId: String = "",
    val streamUrl: String = "",
    val lyrics: List<String> = emptyList(),
    val isFavorite: Boolean = false,
    val isDownloaded: Boolean = false,
    val thumbnailUrl: String = "",
    val isPodcast: Boolean = false
) {
    val durationFormatted: String
        get() {
            val total = durationSeconds.coerceAtLeast(0L)
            val mins = total / 60L
            val secs = total % 60L
            return if (secs < 10L) "$mins:0$secs" else "$mins:$secs"
        }

    val resolvedThumbnailUrl: String by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val raw = thumbnailUrl.trim()
        val normalized = when {
            raw.startsWith("//") -> "https:$raw"
            raw.startsWith("http://") -> "https://" + raw.removePrefix("http://")
            else -> raw
        }.replace(THUMB_SIZE_REGEX, "=w544-h544-l90-rj")

        if (normalized.startsWith("https://") ||
            normalized.startsWith("content://") ||
            normalized.startsWith("file://")
        ) {
            normalized
        } else {
            val vid = youtubeId.ifBlank { id }.trim()
            if (vid.matches(YT_VIDEO_ID_REGEX) && !vid.startsWith("dyn")) {
                "https://i.ytimg.com/vi/$vid/hqdefault.jpg"
            } else {
                ""
            }
        }
    }
}

enum class RepeatMode {
    OFF, ALL, ONE
}

enum class RadioTunerMode(val id: String, val label: String) {
    ALL("all", "All"),
    FAMILIAR("familiar", "Familiar"),
    DISCOVER("discover", "Discover"),
    DEEP_CUTS("deep_cuts", "Deep Cuts"),
    CHILL("chill", "Chill"),
    UPBEAT("upbeat", "Upbeat")
}

enum class SearchMode(val id: String, val label: String) {
    SONGS("songs", "Songs"),
    YOUTUBE("youtube", "YouTube")
}

@Immutable
data class SpotifySuggestionsResult(
    val tracks: List<MusicTrack> = emptyList(),
    val spotifyConfigured: Boolean = false,
    val isGenuineSpotify: Boolean = false,
    val source: String = "unavailable",
    val spotifyMode: String = "none",
    val spotifyPlaylist: String? = null,
    val message: String? = null
)

@Immutable
data class ResumeProgressEntry(
    val track: MusicTrack,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long = System.currentTimeMillis()
)

@Immutable
data class RankedTrackPlay(
    val track: MusicTrack,
    val plays: Int
)

@Immutable
data class RankedArtistPlay(
    val artist: String,
    val plays: Int,
    val thumbnailUrl: String
)

@Immutable
data class SoundCapsuleSummary(
    val totalPlays: Int,
    val totalListeningSeconds: Long,
    val uniqueTracks: Int,
    val topSongs: List<RankedTrackPlay>,
    val topArtists: List<RankedArtistPlay>,
    val topVibes: List<Pair<String, Int>>
)

@Immutable
data class PersonalMixesResult(
    val onRepeat: List<MusicTrack>,
    val forgottenFavorites: List<MusicTrack>
)

fun computeSoundCapsuleSummary(
    history: List<MusicTrack>,
    playCounts: Map<String, Int>,
    likedTracks: List<MusicTrack>
): SoundCapsuleSummary {
    val trackMap = linkedMapOf<String, MusicTrack>()
    (history + likedTracks).forEach { t -> trackMap.putIfAbsent(t.id, t) }

    var totalPlays = 0
    var totalSeconds = 0L
    val artistCounts = linkedMapOf<String, Pair<Int, String>>()
    val vibeCounts = linkedMapOf<String, Int>()
    val scored = mutableListOf<RankedTrackPlay>()

    trackMap.forEach { (id, track) ->
        val plays = playCounts[id] ?: if (history.any { it.id == id }) 1 else 0
        if (plays > 0) {
            totalPlays += plays
            totalSeconds += track.durationSeconds.coerceAtLeast(30L) * plays
            scored.add(RankedTrackPlay(track, plays))

            val artistKey = track.artist.trim().ifBlank { "FM Music Artist" }
            val prevArtist = artistCounts[artistKey]
            artistCounts[artistKey] = ((prevArtist?.first ?: 0) + plays) to
                (prevArtist?.second?.takeIf { it.isNotBlank() } ?: track.resolvedThumbnailUrl)

            val vibeKey = if (track.isPodcast) "Podcasts" else track.vibe.ifBlank { "Top hits" }
            vibeCounts[vibeKey] = (vibeCounts[vibeKey] ?: 0) + plays
        }
    }

    val topSongs = scored.sortedByDescending { it.plays }.take(5)
    val topArtists = artistCounts.entries
        .map { RankedArtistPlay(it.key, it.value.first, it.value.second) }
        .sortedByDescending { it.plays }
        .take(5)
    val topVibes = vibeCounts.entries
        .map { it.key to it.value }
        .sortedByDescending { it.second }
        .take(4)

    return SoundCapsuleSummary(
        totalPlays = totalPlays,
        totalListeningSeconds = totalSeconds,
        uniqueTracks = scored.size,
        topSongs = topSongs,
        topArtists = topArtists,
        topVibes = topVibes
    )
}

fun buildPersonalMixes(
    history: List<MusicTrack>,
    playCounts: Map<String, Int>,
    likedTracks: List<MusicTrack>
): PersonalMixesResult {
    val byId = linkedMapOf<String, MusicTrack>()
    (history + likedTracks).forEach { byId.putIfAbsent(it.id, it) }

    val onRepeat = byId.values
        .filter { (playCounts[it.id] ?: 0) >= 2 }
        .sortedByDescending { playCounts[it.id] ?: 0 }
        .take(14)

    val recentTopIds = history.take(8).mapTo(mutableSetOf()) { it.id }
    val repeatIds = onRepeat.mapTo(mutableSetOf()) { it.id }
    val forgotten = (likedTracks.filter { it.id !in recentTopIds } +
        history.drop(12).filter { it.id !in repeatIds })
        .distinctBy { it.id }
        .take(14)

    return PersonalMixesResult(
        onRepeat = onRepeat,
        forgottenFavorites = forgotten
    )
}

@Immutable
data class UserPlaylist(
    val id: String,
    val name: String,
    val tracks: List<MusicTrack> = emptyList(),
    val createdAt: Long = System.currentTimeMillis()
)

@Immutable
data class PlaybackUiState(
    val currentTrack: MusicTrack? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val errorMessage: String? = null,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val isShuffled: Boolean = false,
    val queue: List<MusicTrack> = emptyList(),
    val queueIndex: Int = -1,
    val sleepTimerMinutesRemaining: Int? = null,
    val streamSource: String? = null,
    val streamBitrate: Int? = null,
    val streamMimeType: String? = null,
    val isSignedStream: Boolean = false,
    val suggestedTracks: List<MusicTrack> = emptyList(),
    val isLoadingSuggestions: Boolean = false,
    val autoplayEnabled: Boolean = true,
    val volume: Float = 1.0f,
    val isMuted: Boolean = false,
    val isRadioActive: Boolean = false,
    val radioTuner: RadioTunerMode = RadioTunerMode.ALL,
    val crossfadeSeconds: Int = 0,
    val playbackSpeed: Float = 1.0f
) {
    val hasMedia: Boolean get() = currentTrack != null
    val progressFraction: Float
        get() = if (durationMs > 0) (currentPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}
