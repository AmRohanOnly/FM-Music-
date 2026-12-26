package com.fmmusic.client

import com.fmmusic.client.data.MusicCatalogData
import com.fmmusic.client.model.MusicTrack
import com.fmmusic.client.network.InnerTubeClientService
import com.fmmusic.client.network.LyricsLanguageMode
import com.fmmusic.client.network.LyricsRepository
import com.fmmusic.client.update.AppUpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class MusicAppTest {
    private fun requireNetworkTestsEnabled() {
        assumeTrue(
            "Skipping live network assertion unless RUN_NETWORK_TESTS=true",
            System.getenv("RUN_NETWORK_TESTS")?.equals("true", ignoreCase = true) == true
        )
    }
    @Test
    fun testDurationFormatting() {
        val track = MusicTrack(
            id = "test-1",
            title = "Test Song",
            artist = "Test Artist",
            durationSeconds = 268
        )
        assertEquals("4:28", track.durationFormatted)
    }

    @Test
    fun testCatalogStartsCleanForNewUsers() {
        assertTrue(
            "Expected default catalog to start empty for new users",
            MusicCatalogData.curatedTracks.isEmpty()
        )
        assertTrue(
            "Expected empty catalog search not to fabricate fake tracks",
            MusicCatalogData.search("Kesariya").isEmpty()
        )
    }

    @Test
    fun testSoftThemesRegistryAndDefaults() {
        assertEquals(
            com.fmmusic.client.ui.DefaultIdleAccent,
            androidx.compose.ui.graphics.Color(0xFFF5F5F7)
        )
        val themes = com.fmmusic.client.ui.AppThemes
        assertEquals(9, themes.size)
        assertTrue(themes.none { it.id == "LIQUID_GLASS" || it.id == "IOS_GLASS_LIGHT" })
        assertEquals("SOFT_CHARCOAL", themes.first().id)
        assertEquals(5, themes.count { it.isLight })
        assertEquals("SOFT_CHARCOAL", com.fmmusic.client.ui.findThemeSpec("LIQUID_GLASS").id)
        assertEquals("SOFT_CREAM", com.fmmusic.client.ui.findThemeSpec("IOS_GLASS_LIGHT").id)
        assertEquals(
            androidx.compose.ui.graphics.Color(0xFF000000),
            com.fmmusic.client.ui.findThemeSpec("AMOLED_SOFT").background
        )
    }

    @Test
    fun testArtistBoundaryMatchingAndDensityLabels() {
        val edwardTrack = MusicTrack(
            id = "t1",
            title = "Echoes",
            artist = "Edward & Red Hot Chili Peppers"
        )
        val collabTrack = MusicTrack(
            id = "t2",
            title = "Shape",
            artist = "Ed, Justin Bieber"
        )
        assertFalse(com.fmmusic.client.model.isTrackBlocked(edwardTrack, emptySet(), setOf("Ed")))
        assertTrue(com.fmmusic.client.model.isTrackBlocked(collabTrack, emptySet(), setOf("Ed")))
        assertEquals("Compact (85%)", com.fmmusic.client.model.DensityScalePref.COMPACT.label)
        assertEquals("Large (112%)", com.fmmusic.client.model.DensityScalePref.LARGE.label)
        assertEquals("Extra large (124%)", com.fmmusic.client.model.DensityScalePref.EXTRA_LARGE.label)
    }

    @Test
    fun testTrackDownloadStateHandling() {
        val track = MusicTrack(
            id = "sample-1",
            title = "Sample Song",
            artist = "Sample Artist",
            durationSeconds = 215,
            youtubeId = "nyxlL-uCt4g"
        )
        val downloadedTrack = track.copy(isDownloaded = true)
        assertTrue(downloadedTrack.isDownloaded)
        assertFalse(track.isDownloaded)
    }

    @Test
    fun testUserPlaylistDataModel() {
        val track = MusicTrack(
            id = "sample-1",
            title = "Sample Song",
            artist = "Sample Artist",
            durationSeconds = 215,
            youtubeId = "nyxlL-uCt4g"
        )
        val playlist = com.fmmusic.client.model.UserPlaylist(
            id = "pl-1",
            name = "My Test Playlist",
            tracks = listOf(track)
        )
        assertEquals("pl-1", playlist.id)
        assertEquals("My Test Playlist", playlist.name)
        assertEquals(1, playlist.tracks.size)
        assertEquals(track.id, playlist.tracks.first().id)
    }

    @Test
    fun testInnerTubeServiceInitialization() = runBlocking {
        val service = InnerTubeClientService(CoroutineScope(Dispatchers.Default))
        try {
            assertNotNull(service.innerTube)
            val session = service.sessionState.value
            assertTrue("Expected visitor session to be initialized", session.isInitialized)
            assertTrue("Expected public browsing to be active", session.isPublicBrowsingActive)
            assertNotNull("Expected non-null visitor token", session.visitorData)
            assertEquals("WEB_REMIX", session.clientName)
        } finally {
            service.close()
        }
    }

    @Test
    fun testStartVisitorSessionGeneratesValidSessionState() = runBlocking {
        val service = InnerTubeClientService(CoroutineScope(Dispatchers.Default))
        try {
            val session = service.startVisitorSession()
            assertTrue(session.isInitialized)
            assertTrue(session.isPublicBrowsingActive)
            assertNotNull(session.visitorData)
            assertTrue("Expected visitorData token format", session.visitorData?.startsWith("Cg") == true)
            assertEquals("WEB_REMIX", session.clientName)
        } finally {
            service.close()
        }
    }

    @Test
    fun testExtractPlayerStreamReturnsSignedStreamUrl() = runBlocking {
        requireNetworkTestsEnabled()
        val service = InnerTubeClientService(CoroutineScope(Dispatchers.Default))
        try {
            val streamInfo = service.extractPlayerStream("nyxlL-uCt4g", allowFallback = true)
            assertNotNull("Expected non-null streamInfo", streamInfo)
            assertTrue("Expected streamUrl to be populated", streamInfo.streamUrl.isNotBlank())
            assertTrue("Expected stream to be marked signed", streamInfo.isSigned)
            assertTrue("Expected valid audio bitrate", streamInfo.bitrate > 0)
            assertTrue("Expected audio mime type", streamInfo.mimeType.contains("audio") || streamInfo.mimeType.contains("mp4"))
        } finally {
            service.close()
        }
    }

    @Test
    fun testFetchUpNextSuggestionsReturnsTracks() = runBlocking {
        val service = InnerTubeClientService(CoroutineScope(Dispatchers.Default))
        try {
            val sampleNextJson = """
                {
                  "contents": {
                    "singleColumnMusicWatchNextResultsRenderer": {
                      "tabbedRenderer": {
                        "watchNextTabbedResultsRenderer": {
                          "tabs": [{
                            "tabRenderer": {
                              "content": {
                                "musicQueueRenderer": {
                                  "content": {
                                    "playlistPanelRenderer": {
                                      "contents": [
                                        {
                                          "playlistPanelVideoRenderer": {
                                            "videoId": "nyxlL-uCt4g",
                                            "title": {"runs": [{"text": "Seed Track"}]},
                                            "longBylineText": {"runs": [{"text": "Seed Artist"}]},
                                            "lengthText": {"runs": [{"text": "4:28"}]}
                                          }
                                        },
                                        {
                                          "playlistPanelVideoRenderer": {
                                            "videoId": "el56n43H5A4",
                                            "title": {"runs": [{"text": "Next Track"}]},
                                            "longBylineText": {"runs": [{"text": "Arijit Singh"}, {"text": " • "}, {"text": "Album Name"}]},
                                            "lengthText": {"runs": [{"text": "4:21"}]},
                                            "thumbnail": {"thumbnails": [{"url": "//lh3.googleusercontent.com/art=w60-h60"}]}
                                          }
                                        }
                                      ]
                                    }
                                  }
                                }
                              }
                            }
                          }]
                        }
                      }
                    }
                  }
                }
            """.trimIndent()

            val parsed = service.parseUpNextRadioResponse(sampleNextJson, excludeVideoId = "nyxlL-uCt4g")
            assertEquals(1, parsed.size)
            assertEquals("el56n43H5A4", parsed.first().youtubeId)
            assertEquals("Next Track", parsed.first().title)
            assertEquals("Arijit Singh", parsed.first().artist)
            assertTrue(parsed.first().resolvedThumbnailUrl.startsWith("https://"))

            requireNetworkTestsEnabled()
            val seedTrack = MusicTrack(
                id = "nyxlL-uCt4g",
                title = "Seed Track",
                artist = "Arijit Singh",
                durationSeconds = 268,
                youtubeId = "nyxlL-uCt4g"
            )
            val liveSuggestions = service.fetchUpNextSuggestions("nyxlL-uCt4g", seedTrack)
            assertTrue("Expected suggestions not to repeat seed videoId", liveSuggestions.none { it.youtubeId == "nyxlL-uCt4g" })
        } finally {
            service.close()
        }
    }

    @Test
    fun testTrackThumbnailResolutionFallback() {
        val trackWithId = MusicTrack(
            id = "sample-thumb-1",
            title = "Sample Track",
            artist = "Artist",
            youtubeId = "nyxlL-uCt4g"
        )
        assertTrue(trackWithId.resolvedThumbnailUrl.startsWith("https://"))

        val protocolRelative = MusicTrack(
            id = "id1",
            title = "Song",
            artist = "Artist",
            youtubeId = "JGwWNGJdvx8",
            thumbnailUrl = "//lh3.googleusercontent.com/abc=w60-h60"
        )
        assertTrue(protocolRelative.resolvedThumbnailUrl.startsWith("https://"))
        assertTrue(protocolRelative.resolvedThumbnailUrl.contains("w544-h544"))

        val contentArt = MusicTrack(
            id = "local_1",
            title = "Device Song",
            artist = "Local Artist",
            thumbnailUrl = "content://media/external/audio/albumart/42"
        )
        assertEquals("content://media/external/audio/albumart/42", contentArt.resolvedThumbnailUrl)

        val fileArt = MusicTrack(
            id = "local_2",
            title = "File Song",
            artist = "Local Artist",
            thumbnailUrl = "file:///storage/emulated/0/Music/cover.jpg"
        )
        assertEquals("file:///storage/emulated/0/Music/cover.jpg", fileArt.resolvedThumbnailUrl)
    }

    @Test
    fun testPlaybackUiStateDefaultsForVolumeAndRadio() {
        val state = com.fmmusic.client.model.PlaybackUiState()
        assertEquals(1.0f, state.volume, 0.001f)
        assertFalse(state.isMuted)
        assertFalse(state.isRadioActive)
    }

    @Test
    fun testAppUpdateVersionComparison() {
        assertTrue(AppUpdateManager.CURRENT_APP_VERSION.isNotBlank())
        assertTrue(AppUpdateManager.compareSemanticVersions("v1.0.1", "1.0.0") > 0)
        assertTrue(AppUpdateManager.isNewerVersion("v1.0.2", 2, "1.0.0", 1))
        assertFalse(
            AppUpdateManager.isNewerVersion(
                AppUpdateManager.CURRENT_APP_VERSION,
                1,
                AppUpdateManager.CURRENT_APP_VERSION,
                1
            )
        )
        assertTrue(AppUpdateManager.isNewerVersion("1.1.0", null, "1.0.9", 5))
        assertTrue(AppUpdateManager.isNewerVersion("1.0.45", 45, "1.0.10", 10))
        assertEquals("AmRohanOnly/FM-Music-", AppUpdateManager.OFFICIAL_GITHUB_REPO)
        assertFalse(AppUpdateManager.isNewerVersion("1.0.0", 1, "1.0.0", 1))
        assertFalse(AppUpdateManager.isNewerVersion("0.9.5", 1, "1.0.0", 2))
        assertEquals(
            "owner/fm-music",
            AppUpdateManager.sanitizeRepoSlug("https://github.com/owner/fm-music.git")
        )
    }

    @Test
    fun testLyricsLrcParsingAndCleaning() {
        assertEquals("Kesariya", LyricsRepository.cleanTrackTitle("Kesariya (Official Video) [4K]"))
        assertEquals("Arijit Singh", LyricsRepository.cleanArtistName("Arijit Singh - Topic"))
        assertEquals("Diljit Dosanjh", LyricsRepository.cleanArtistName("Diljit Dosanjh, Karan Aujla"))
        assertEquals("", LyricsRepository.cleanArtistName("Song"))
        assertEquals("", LyricsRepository.cleanArtistName("FM Music Artist"))

        val sampleLrc = """
            [ti:Test]
            [00:05.50]First line
            [00:12.250][01:02.00]Repeated chorus
        """.trimIndent()
        val parsed = LyricsRepository.parseLrc(sampleLrc)
        assertEquals(3, parsed.size)
        assertEquals(5500L, parsed[0].timestampMs)
        assertEquals("First line", parsed[0].text)
        assertEquals(12250L, parsed[1].timestampMs)
        assertEquals("Repeated chorus", parsed[1].text)
        assertEquals(62000L, parsed[2].timestampMs)
        assertEquals("Repeated chorus", parsed[2].text)

        val timedPlain = LyricsRepository.timePlainLines(listOf("Line one", "Line two"), 180_000L)
        assertEquals(2, timedPlain.size)
        assertTrue(timedPlain[1].timestampMs > timedPlain[0].timestampMs)
    }

    @Test
    fun testIndicRomanizationAndLyricsLanguageModes() {
        assertEquals(LyricsLanguageMode.ORIGINAL, LyricsLanguageMode.fromId(null))
        assertEquals(LyricsLanguageMode.HINGLISH, LyricsLanguageMode.fromId("hinglish"))
        assertEquals(LyricsLanguageMode.HINDI, LyricsLanguageMode.fromId("HINDI"))
        assertEquals(LyricsLanguageMode.ENGLISH, LyricsLanguageMode.fromId("english"))

        val hindiLine = "मुझको इतना बताये कोई"
        val romanHindi = LyricsRepository.romanizeIndicToHinglish(hindiLine)
        assertFalse("Expected Devanagari removed", romanHindi.any { it in '\u0900'..'\u097F' })
        assertTrue("Expected phonetic output", romanHindi.contains("mujha", ignoreCase = true))

        val punjabiWord = "ਤੇਰਾ"
        val romanPunjabi = LyricsRepository.romanizeIndicToHinglish(punjabiWord)
        assertFalse("Expected Gurmukhi removed", romanPunjabi.any { it in '\u0A00'..'\u0A7F' })
        assertEquals("teraa", romanPunjabi)

        assertEquals("Hello world", LyricsRepository.romanizeIndicToHinglish("Hello world"))
    }
}
