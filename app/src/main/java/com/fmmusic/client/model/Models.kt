package com.fmmusic.client.model

import androidx.compose.runtime.Immutable

private val THUMB_SIZE_REGEX = Regex("=w\\d+-h\\d+[^\"&\\s]*")
private val YT_VIDEO_ID_REGEX = Regex("[a-zA-Z0-9_-]{11}")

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
    YOUTUBE("youtube", "Videos")
}

enum class ThemeModePref {
    AUTO, LIGHT, DARK, PURE_BLACK
}

enum class PaletteStylePref {
    TONAL_SPOT, DYNAMIC, VIBRANT, NEUTRAL, MONOCHROME, CONTENT
}

enum class DensityScalePref(val label: String, val scale: Float) {
    COMPACT("Compact (85%)", 0.85f),
    NATIVE("Default (100%)", 1.0f),
    LARGE("Large (112%)", 1.12f),
    EXTRA_LARGE("Extra large (124%)", 1.24f)
}

enum class AppFontOption(val label: String) {
    GOOGLE_SANS("Google Sans Flex"),
    SYSTEM("System")
}

enum class PlayerTypePref(val label: String) {
    MODERN("Modern"),
    CLASSIC("Classic"),
    VINTAGE("Vintage")
}

enum class PlayerBackgroundPref(val label: String) {
    LIQUID("Liquid"),
    BLURRED_ARTWORK("Blurred artwork"),
    ANIMATED_GRADIENT("Animated gradient"),
    GRADIENT("Gradient"),
    SOLID("Solid")
}

enum class ThumbnailStylePref(val label: String) {
    FULLSCREEN("Fullscreen"),
    COMPACT("Compact")
}

enum class MiniPlayerTypePref(val label: String) {
    EXPRESSIVE("Expressive"),
    MODERN("Modern"),
    VINTAGE("Vintage")
}

enum class LyricsAnimPref(val label: String) {
    NONE("Off"),
    SIMPLE("Simple"),
    APPLE("Apple"),
    BRACCATO("Braccato"),
    EXPRESSIVE("Expressive")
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

@Immutable
data class DailyMixShelf(
    val id: String,
    val title: String,
    val subtitle: String,
    val tracks: List<MusicTrack>
)

fun normalizeArtistKey(artist: String): String {
    return artist
        .trim()
        .lowercase()
        .substringBefore(" feat.")
        .substringBefore(" feat ")
        .substringBefore(" ft.")
        .substringBefore(" ft ")
        .substringBefore(" & ")
        .substringBefore(" x ")
        .substringBefore(",")
        .replace(Regex("\\s+"), " ")
        .trim()
}

private val ARTIST_SPLIT_REGEX = Regex(
    "(?:\\s*[,&;|/]\\s*|\\s+(?:feat\\.?|ft\\.?|with|x)\\s+)",
    RegexOption.IGNORE_CASE
)

private fun splitArtistTokens(artist: String): Set<String> {
    val raw = artist.trim().lowercase()
    if (raw.isBlank()) return emptySet()
    val tokens = linkedSetOf<String>()
    val primary = normalizeArtistKey(raw)
    if (primary.isNotBlank()) tokens.add(primary)
    raw.split(ARTIST_SPLIT_REGEX).forEach { part ->
        val normalized = normalizeArtistKey(part)
        if (normalized.isNotBlank()) tokens.add(normalized)
    }
    return tokens
}

private fun artistMatchesKey(rawArtist: String, key: String): Boolean {
    val target = normalizeArtistKey(key)
    if (target.isBlank()) return false
    val rawLower = rawArtist.trim().lowercase()
    if (rawLower.isBlank()) return false
    if (rawLower == target) return true
    return target in splitArtistTokens(rawLower)
}

fun isTrackBlocked(
    track: MusicTrack,
    blockedTrackIds: Set<String>,
    blockedArtists: Set<String>
): Boolean {
    if (track.id in blockedTrackIds) return true
    if (track.youtubeId.isNotBlank() && track.youtubeId in blockedTrackIds) return true
    if (blockedArtists.isEmpty()) return false
    val rawArtist = track.artist.trim().lowercase()
    if (rawArtist.isBlank()) return false
    return blockedArtists.any { blocked -> artistMatchesKey(rawArtist, blocked) }
}

fun buildTasteDailyMixes(
    history: List<MusicTrack>,
    likedTracks: List<MusicTrack>,
    catalog: List<MusicTrack>,
    followedArtists: Set<String>,
    blockedTrackIds: Set<String>,
    blockedArtists: Set<String>
): List<DailyMixShelf> {
    val allowedPool = (history + likedTracks + catalog)
        .distinctBy { it.id }
        .filterNot { isTrackBlocked(it, blockedTrackIds, blockedArtists) }
    if (allowedPool.isEmpty()) return emptyList()

    val mixes = mutableListOf<DailyMixShelf>()
    val usedLeadArtistKeys = mutableSetOf<String>()

    // 1. Followed Artists Mix (when the user follows any artists)
    val followedNorm = followedArtists.map(::normalizeArtistKey).filter { it.isNotBlank() }.toSet()
    if (followedNorm.isNotEmpty()) {
        val followedTracks = allowedPool.filter { t ->
            followedNorm.any { f -> artistMatchesKey(t.artist, f) }
        }.take(16)
        if (followedTracks.size >= 2) {
            mixes.add(
                DailyMixShelf(
                    id = "mix_followed",
                    title = "Following Mix",
                    subtitle = "Latest from artists you follow",
                    tracks = followedTracks
                )
            )
        }
    }

    // 2. Top Artist Mixes from history + likes
    val artistScores = linkedMapOf<String, Pair<String, Int>>()
    (likedTracks + history).forEach { track ->
        if (isTrackBlocked(track, blockedTrackIds, blockedArtists)) return@forEach
        val key = normalizeArtistKey(track.artist)
        if (key.isBlank() || key == "fm music" || key == "unknown artist") return@forEach
        val weight = if (likedTracks.any { it.id == track.id }) 2 else 1
        val prev = artistScores[key]
        val displayName = prev?.first ?: track.artist.substringBefore(",").substringBefore(" & ").trim().ifBlank { track.artist.trim() }
        artistScores[key] = displayName to ((prev?.second ?: 0) + weight)
    }

    artistScores.entries
        .sortedByDescending { it.value.second }
        .take(3)
        .forEachIndexed { idx, entry ->
            val key = entry.key
            val displayName = entry.value.first
            val artistTracks = allowedPool.filter { t ->
                artistMatchesKey(t.artist, key)
            }
            if (artistTracks.size >= 2 && usedLeadArtistKeys.add(key)) {
                mixes.add(
                    DailyMixShelf(
                        id = "mix_artist_${idx + 1}",
                        title = "Daily Mix ${idx + 1}",
                        subtitle = displayName,
                        tracks = artistTracks.take(15)
                    )
                )
            }
        }

    // 3. Discovery Mix (fresh catalog tracks not in top history)
    val recentIds = history.take(10).mapTo(mutableSetOf()) { it.id }
    val discover = allowedPool.filter { it.id !in recentIds }.take(16)
    if (discover.size >= 4 && mixes.size < 4) {
        mixes.add(
            DailyMixShelf(
                id = "mix_discover",
                title = "Discover Mix",
                subtitle = "Fresh picks tailored to you",
                tracks = discover
            )
        )
    }

    return mixes.take(4)
}

private val GenericTopArtistLabels = setOf(
    "unknown",
    "unknown artist",
    "various artists",
    "fm music",
    "youtube music",
    "topic",
    "t-series",
    "sony music india",
    "zee music company",
    "saregama music",
    "yrf",
    "tips official"
)

/**
 * Returns the user's most-listened primary artists ranked by play count + likes,
 * excluding blocked artists and generic labels. Never falls back to hardcoded singers.
 */
fun computeTopListenedArtists(
    history: List<MusicTrack>,
    playCounts: Map<String, Int>,
    likedTracks: List<MusicTrack>,
    blockedArtists: Set<String> = emptySet(),
    limit: Int = 5
): List<String> {
    val safeLimit = limit.coerceIn(1, 10)
    val blockedNorm = blockedArtists.map(::normalizeArtistKey).filter { it.isNotBlank() }.toSet()
    val likedIds = likedTracks.mapTo(mutableSetOf()) { it.id }
    val seenTrackIds = mutableSetOf<String>()
    val scores = linkedMapOf<String, Pair<String, Int>>()

    (history + likedTracks).forEach { track ->
        if (track.id.isBlank() || !seenTrackIds.add(track.id)) return@forEach
        val rawArtist = track.artist.trim()
        if (rawArtist.isBlank()) return@forEach
        val primary = rawArtist
            .substringBefore(",")
            .substringBefore(" & ")
            .substringBefore(" feat.")
            .substringBefore(" feat ")
            .substringBefore(" ft.")
            .substringBefore(" ft ")
            .substringBefore(" | ")
            .replace(Regex("\\s*-\\s*topic$", RegexOption.IGNORE_CASE), "")
            .trim()
        val key = normalizeArtistKey(primary)
        if (key.length < 2 || key in GenericTopArtistLabels) return@forEach
        if (blockedNorm.any { b -> artistMatchesKey(rawArtist, b) }) return@forEach

        val plays = (playCounts[track.id] ?: 1).coerceAtLeast(1)
        val bonus = if (track.id in likedIds) 2 else 0
        val prev = scores[key]
        scores[key] = (prev?.first ?: primary) to ((prev?.second ?: 0) + plays + bonus)
    }

    return scores.values
        .sortedByDescending { it.second }
        .take(safeLimit)
        .map { it.first }
}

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
    val sleepAtEndOfTrack: Boolean = false,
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
