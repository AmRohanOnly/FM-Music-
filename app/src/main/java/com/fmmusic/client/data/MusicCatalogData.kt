package com.fmmusic.client.data

import com.fmmusic.client.model.MusicTrack

/**
 * Runtime music catalog registry. Intentionally ships with zero hardcoded tracks
 * so every new listener starts fresh with live InnerTube discovery and their own library.
 */
object MusicCatalogData {
    val curatedTracks: List<MusicTrack> = emptyList()

    fun search(query: String): List<MusicTrack> {
        val q = query.trim().lowercase()
        if (q.isBlank()) return emptyList()
        return curatedTracks.filter {
            it.title.lowercase().contains(q) ||
                it.artist.lowercase().contains(q) ||
                it.vibe.lowercase().contains(q)
        }
    }

    fun getTrackById(id: String): MusicTrack {
        return curatedTracks.firstOrNull { it.id == id } ?: MusicTrack(
            id = id,
            title = "Track $id",
            artist = "Downloaded Audio",
            album = "Offline Collection",
            durationSeconds = 220,
            vibe = "Offline",
            isDownloaded = true
        )
    }
}
