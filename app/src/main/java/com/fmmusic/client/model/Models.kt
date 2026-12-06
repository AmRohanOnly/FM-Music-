package com.fmmusic.client.model

import androidx.compose.runtime.Immutable

private val THUMB_SIZE_REGEX = Regex("=w\\d+-h\\d+[^\"&\\s]*")
private val YT_VIDEO_ID_REGEX = Regex("[a-zA-Z0-9_-]{11}")

@Immutable
data class SyncedLyricLine(
    val timestampMs: Long,
    val text: String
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
    val crossfadeSeconds: Int = 0,
    val playbackSpeed: Float = 1.0f
) {
    val hasMedia: Boolean get() = currentTrack != null
    val progressFraction: Float
        get() = if (durationMs > 0) (currentPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}
