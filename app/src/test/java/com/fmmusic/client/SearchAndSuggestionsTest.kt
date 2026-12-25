package com.fmmusic.client

import com.fmmusic.client.model.MusicTrack
import com.fmmusic.client.model.SearchMode
import com.fmmusic.client.network.InnerTubeClientService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchAndSuggestionsTest {

    @Test
    fun testSearchModeFilterParamsAndConstants() {
        assertEquals("songs", SearchMode.SONGS.id)
        assertEquals("youtube", SearchMode.YOUTUBE.id)
        assertEquals("EgWKAQIIAWoKEAMQBBAJEAoQBQ==", InnerTubeClientService.SONGS_SEARCH_PARAMS)
        assertEquals(90L, InnerTubeClientService.MIN_SUGGESTION_DURATION_SEC)
    }

    @Test
    fun testFilterTracksForSearchModeSongsVsYouTube() {
        val sampleTracks = listOf(
            MusicTrack(id = "v1", youtubeId = "v1", title = "Kesariya", artist = "Arijit Singh", durationSeconds = 268),
            MusicTrack(id = "v1_dup", youtubeId = "v1", title = "Kesariya Duplicate", artist = "Arijit Singh", durationSeconds = 268),
            MusicTrack(id = "v2", youtubeId = "v2", title = "Tum Hi Ho (Live Acoustic Cover)", artist = "Indie Singer", durationSeconds = 290),
            MusicTrack(id = "v3", youtubeId = "v3", title = "Quick Hook #shorts", artist = "Creator", durationSeconds = 28),
            MusicTrack(id = "v4", youtubeId = "v4", title = "Music Talk Ep 42 Full Podcast", artist = "Host", durationSeconds = 2400, isPodcast = true),
            MusicTrack(id = "v5", youtubeId = "v5", title = "Artist Full Interview", artist = "Channel", durationSeconds = 600),
            MusicTrack(id = "v6", youtubeId = "v6", title = "Movie Trailer Official", artist = "Studio", durationSeconds = 150),
            MusicTrack(id = "v7", youtubeId = "v7", title = "Long DJ Remix Set", artist = "DJ Mix", durationSeconds = 1200)
        )

        val songsOnly = InnerTubeClientService.filterTracksForSearchMode(sampleTracks, SearchMode.SONGS)
        val songIds = songsOnly.map { it.youtubeId }
        assertTrue("Expected regular song kept", "v1" in songIds)
        assertTrue("Expected live cover song kept", "v2" in songIds)
        assertEquals("Expected duplicate youtubeId removed", 1, songIds.count { it == "v1" })
        assertFalse("Expected <45s #shorts filtered", "v3" in songIds)
        assertFalse("Expected podcast filtered", "v4" in songIds)
        assertFalse("Expected interview filtered", "v5" in songIds)
        assertFalse("Expected trailer filtered", "v6" in songIds)
        assertFalse("Expected >15m set filtered in SONGS mode", "v7" in songIds)

        val youtubeAll = InnerTubeClientService.filterTracksForSearchMode(sampleTracks, SearchMode.YOUTUBE)
        val ytIds = youtubeAll.map { it.youtubeId }
        assertEquals(7, ytIds.size)
        assertTrue("Expected live cover in YOUTUBE mode", "v2" in ytIds)
        assertTrue("Expected short clip in YOUTUBE mode", "v3" in ytIds)
        assertTrue("Expected long remix set in YOUTUBE mode", "v7" in ytIds)
    }

    @Test
    fun testNormalizeSuggestionTitleAndPrimaryArtist() {
        assertEquals(
            "kesariya",
            InnerTubeClientService.normalizeSuggestionTitle("Kesariya (Official Video) [4K]")
        )
        assertEquals(
            "kesariya",
            InnerTubeClientService.normalizeSuggestionTitle("Kesariya (Lyrical) | Brahmastra")
        )
        assertEquals(
            "arijit singh",
            InnerTubeClientService.extractPrimaryArtist("Arijit Singh - Topic")
        )
        assertEquals(
            "arijit singh",
            InnerTubeClientService.extractPrimaryArtist("Arijit Singh, Pritam feat. Amitabh")
        )
        assertEquals(
            "the weeknd",
            InnerTubeClientService.extractPrimaryArtist("The WeekndVEVO")
        )
    }

    @Test
    fun testIsLikelyJunkTrackRejectsShortLongAndPromoClips() {
        val valid = MusicTrack(id = "ok1", youtubeId = "ok1", title = "Channa Mereya", artist = "Arijit Singh", durationSeconds = 289)
        assertFalse(InnerTubeClientService.isLikelyJunkTrack(valid))

        val tooShort = valid.copy(id = "s1", youtubeId = "s1", durationSeconds = 32)
        assertTrue(InnerTubeClientService.isLikelyJunkTrack(tooShort))

        val tooLong = valid.copy(id = "l1", youtubeId = "l1", durationSeconds = 13 * 60)
        assertTrue(InnerTubeClientService.isLikelyJunkTrack(tooLong))

        val jukebox = valid.copy(id = "j1", youtubeId = "j1", title = "Best Hits Non-Stop Jukebox")
        assertTrue(InnerTubeClientService.isLikelyJunkTrack(jukebox))

        val shorts = valid.copy(id = "sh1", youtubeId = "sh1", title = "Song #shorts viral")
        assertTrue(InnerTubeClientService.isLikelyJunkTrack(shorts))

        val trendingShort = valid.copy(id = "tr1", youtubeId = "tr1", title = "Wakhra Swag (Trending Version)", durationSeconds = 60)
        assertTrue(InnerTubeClientService.isLikelyJunkTrack(trendingShort))

        val trendingTitle = valid.copy(id = "tr2", youtubeId = "tr2", title = "Wakhra Swag (Trending Version)", durationSeconds = 180)
        assertTrue(InnerTubeClientService.isLikelyJunkTrack(trendingTitle))

        val reelsVersion = valid.copy(id = "rl1", youtubeId = "rl1", title = "Hit Song (Reels Version)", durationSeconds = 120)
        assertTrue(InnerTubeClientService.isLikelyJunkTrack(reelsVersion))

        val seventyFiveSec = valid.copy(id = "s75", youtubeId = "s75", title = "Short Edit Track", durationSeconds = 75)
        assertTrue(InnerTubeClientService.isLikelyJunkTrack(seventyFiveSec))

        val ninetySec = valid.copy(id = "ok90", youtubeId = "ok90", title = "Compact Full Song", durationSeconds = 90)
        assertFalse(InnerTubeClientService.isLikelyJunkTrack(ninetySec))
    }

    @Test
    fun testDeduplicateAndDiversifySuggestions() {
        val seed = MusicTrack(id = "seed", youtubeId = "seedVid", title = "Kesariya", artist = "Arijit Singh", durationSeconds = 268)
        val candidates = listOf(
            MusicTrack(id = "dupSeedId", youtubeId = "seedVid", title = "Kesariya", artist = "Arijit Singh", durationSeconds = 268),
            MusicTrack(id = "dupSeedTitle", youtubeId = "otherVid0", title = "Kesariya (Official Video)", artist = "Arijit Singh - Topic", durationSeconds = 270),
            MusicTrack(id = "played1", youtubeId = "playedVid1", title = "Already Played Song", artist = "Shreya Ghoshal", durationSeconds = 220),
            MusicTrack(id = "short1", youtubeId = "shortVid1", title = "Tiny Snippet", artist = "Artist X", durationSeconds = 24),
            MusicTrack(id = "a1", youtubeId = "vidA1", title = "Song A1", artist = "Artist A", durationSeconds = 200),
            MusicTrack(id = "a2", youtubeId = "vidA2", title = "Song A2", artist = "Artist A", durationSeconds = 205),
            MusicTrack(id = "a3", youtubeId = "vidA3", title = "Song A3", artist = "Artist A", durationSeconds = 210),
            MusicTrack(id = "a4", youtubeId = "vidA4", title = "Song A4", artist = "Artist A", durationSeconds = 215),
            MusicTrack(id = "a2_dup", youtubeId = "vidA2x", title = "Song A2 (Lyrical)", artist = "Artist A, Guest", durationSeconds = 206),
            MusicTrack(id = "b1", youtubeId = "vidB1", title = "Song B1", artist = "Artist B", durationSeconds = 230),
            MusicTrack(id = "c1", youtubeId = "vidC1", title = "Song C1", artist = "Artist C", durationSeconds = 240)
        )

        val result = InnerTubeClientService.deduplicateAndDiversifySuggestions(
            candidates = candidates,
            seedTrack = seed,
            excludedIds = setOf("playedVid1"),
            maxResults = 10,
            maxConsecutiveSameArtist = 1,
            maxPerArtist = 3
        )

        val ids = result.map { it.youtubeId }
        assertFalse("Seed videoId must be excluded", "seedVid" in ids)
        assertFalse("Normalized seed title+artist must be excluded", "otherVid0" in ids)
        assertFalse("Already played track must be excluded", "playedVid1" in ids)
        assertFalse("Short <45s track must be excluded", "shortVid1" in ids)
        assertFalse("Duplicate title+artist track must be excluded", "vidA2x" in ids)

        // First 3 tracks should rotate artists (Artist A -> Artist B -> Artist C) rather than A, A, A
        assertEquals("Artist A", result[0].artist)
        assertEquals("Artist B", result[1].artist)
        assertEquals("Artist C", result[2].artist)
        assertNotEquals(
            InnerTubeClientService.extractPrimaryArtist(result[0].artist),
            InnerTubeClientService.extractPrimaryArtist(result[1].artist)
        )
        assertNotEquals(
            InnerTubeClientService.extractPrimaryArtist(result[1].artist),
            InnerTubeClientService.extractPrimaryArtist(result[2].artist)
        )
    }

    @Test
    fun testDeduplicateAndDiversifyDiscoverExcludesSeedArtist() {
        val seed = MusicTrack(id = "seed", youtubeId = "seedVid", title = "Raabta", artist = "Arijit Singh", durationSeconds = 240)
        val candidates = listOf(
            MusicTrack(id = "same1", youtubeId = "s1", title = "Another Song", artist = "Arijit Singh, Pritam", durationSeconds = 220),
            MusicTrack(id = "diff1", youtubeId = "d1", title = "Fresh Track", artist = "Jubin Nautiyal", durationSeconds = 230)
        )
        val discovered = InnerTubeClientService.deduplicateAndDiversifySuggestions(
            candidates = candidates,
            seedTrack = seed,
            excludeSeedArtist = true
        )
        assertEquals(listOf("d1"), discovered.map { it.youtubeId })
    }

    @Test
    fun testParseYouTubeVideoSearchResponse() {
        val raw = """
            {
              "contents": {
                "twoColumnSearchResultsRenderer": {
                  "primaryContents": {
                    "sectionListRenderer": {
                      "contents": [
                        {
                          "itemSectionRenderer": {
                            "contents": [
                              {
                                "videoRenderer": {
                                  "videoId": "abc12345678",
                                  "title": { "runs": [{ "text": "Song Title (Live Cover)" }] },
                                  "ownerText": { "runs": [{ "text": "Live Channel" }] },
                                  "lengthText": { "simpleText": "5:12" },
                                  "thumbnail": { "thumbnails": [{ "url": "//i.ytimg.com/vi/abc12345678/hqdefault.jpg" }] }
                                }
                              },
                              {
                                "videoRenderer": {
                                  "videoId": "abc12345678",
                                  "title": { "runs": [{ "text": "Duplicate Entry" }] }
                                }
                              }
                            ]
                          }
                        }
                      ]
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val tracks = InnerTubeClientService.parseYouTubeVideoSearchResponse(raw)
        assertEquals(1, tracks.size)
        assertEquals("abc12345678", tracks[0].youtubeId)
        assertEquals("Song Title (Live Cover)", tracks[0].title)
        assertEquals("Live Channel", tracks[0].artist)
        assertEquals(312L, tracks[0].durationSeconds)
        assertEquals("https://i.ytimg.com/vi/abc12345678/hqdefault.jpg", tracks[0].thumbnailUrl)
    }

    @Test
    fun testParseSpotifySuggestionsResponseHonestLabeling() {
        // 1. Official Spotify Web API response
        val apiJson = """
            {
              "source": "spotify",
              "resolvedSource": "spotify_api",
              "spotifyConfigured": true,
              "spotifyMode": "api",
              "spotifyPlaylist": "Spotify Mix",
              "spotifyTracks": [
                {
                  "spotifyId": "sp1",
                  "title": "Blinding Lights",
                  "artist": "The Weeknd",
                  "duration": 200,
                  "isSpotify": true,
                  "source": "spotify_api"
                }
              ],
              "tracks": []
            }
        """.trimIndent()
        val apiRes = InnerTubeClientService.parseSpotifySuggestionsResponse(apiJson)
        assertTrue(apiRes.isGenuineSpotify)
        assertTrue(apiRes.spotifyConfigured)
        assertEquals("spotify_api", apiRes.source)
        assertEquals("api", apiRes.spotifyMode)
        assertEquals("Spotify Mix", apiRes.spotifyPlaylist)
        assertEquals(1, apiRes.tracks.size)
        assertEquals("sp_sp1", apiRes.tracks[0].id)

        // 2. Public embed Spotify response (no env credentials required, still genuine Spotify)
        val embedJson = """
            {
              "source": "spotify",
              "resolvedSource": "spotify_embed",
              "spotifyConfigured": false,
              "spotifyMode": "public_embed",
              "spotifyPlaylist": "Hot Hits Hindi",
              "spotifyTracks": [
                {
                  "spotifyId": "sp2",
                  "title": "Apna Bana Le",
                  "artist": "Arijit Singh",
                  "duration": 261,
                  "isSpotify": true,
                  "source": "spotify_embed"
                },
                {
                  "youtubeId": "fakeNonSp",
                  "title": "Injected YTM Track",
                  "artist": "Other",
                  "duration": 210,
                  "isSpotify": false,
                  "source": "youtube_music"
                }
              ]
            }
        """.trimIndent()
        val embedRes = InnerTubeClientService.parseSpotifySuggestionsResponse(embedJson)
        assertTrue(embedRes.isGenuineSpotify)
        assertFalse(embedRes.spotifyConfigured)
        assertEquals("public_embed", embedRes.spotifyMode)
        assertEquals("Hot Hits Hindi", embedRes.spotifyPlaylist)
        assertEquals(1, embedRes.tracks.size)
        assertEquals("Apna Bana Le", embedRes.tracks[0].title)

        // 3. Fallback YouTube Music response must NEVER be labeled Spotify
        val fallbackJson = """
            {
              "source": "spotify",
              "resolvedSource": "youtube_music",
              "spotifyConfigured": false,
              "spotifyMode": "none",
              "spotifyTracks": [],
              "tracks": [
                {
                  "youtubeId": "ytFallback1",
                  "title": "Fallback Song",
                  "artist": "Artist F",
                  "duration": 200,
                  "isSpotify": false,
                  "source": "youtube_music"
                }
              ]
            }
        """.trimIndent()
        val fallbackRes = InnerTubeClientService.parseSpotifySuggestionsResponse(fallbackJson)
        assertFalse(fallbackRes.isGenuineSpotify)
        assertEquals("youtube_music", fallbackRes.source)
        assertNull(fallbackRes.spotifyPlaylist)
        assertEquals(1, fallbackRes.tracks.size)

        // 4. Malformed / HTML response handled gracefully
        val badRes = InnerTubeClientService.parseSpotifySuggestionsResponse("<html>502 Bad Gateway</html>")
        assertFalse(badRes.isGenuineSpotify)
        assertTrue(badRes.tracks.isEmpty())
    }
}
