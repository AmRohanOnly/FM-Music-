package com.fmmusic.client

import androidx.media3.common.PlaybackException
import com.fmmusic.client.model.MusicTrack
import com.fmmusic.client.model.buildTasteDailyMixes
import com.fmmusic.client.model.computeTopListenedArtists
import com.fmmusic.client.model.isTrackBlocked
import com.fmmusic.client.model.normalizeArtistKey
import com.fmmusic.client.network.InnerTubeClientService
import com.fmmusic.client.network.LyricsRepository
import com.fmmusic.client.network.SponsorBlockRepository
import com.fmmusic.client.network.StreamDiagnosticsLog
import com.fmmusic.client.playback.ExoPlaybackManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamResolutionTest {

    @Test
    fun testStreamDiagnosticsLogRingBufferAndFormatting() {
        StreamDiagnosticsLog.clear()
        assertEquals("No stream events recorded yet.", StreamDiagnosticsLog.formatForClipboard())

        val total = StreamDiagnosticsLog.MAX_ENTRIES + 5
        for (i in 1..total) {
            StreamDiagnosticsLog.record(
                videoId = "vid$i",
                stage = "Stage$i",
                status = if (i % 2 == 0) "OK" else "MISS",
                elapsedMs = i * 10L,
                detail = "detail-$i"
            )
        }

        val events = StreamDiagnosticsLog.events.value
        assertEquals(StreamDiagnosticsLog.MAX_ENTRIES, events.size)
        // Newest-first ordering; oldest 5 entries evicted
        assertEquals("vid$total", events.first().videoId)
        assertEquals("vid6", events.last().videoId)

        val clip = StreamDiagnosticsLog.formatForClipboard(limit = 3)
        val lines = clip.lines()
        assertEquals(3, lines.size)
        assertTrue(lines[0].contains("vid$total"))
        val expectedLatestStatus = if (total % 2 == 0) "OK" else "MISS"
        assertTrue(lines[0].contains("Stage$total: $expectedLatestStatus"))

        StreamDiagnosticsLog.clear()
        assertTrue(StreamDiagnosticsLog.events.value.isEmpty())
    }

    @Test
    fun testParseSaavnMirrorJsonExtractsHttpsCandidatesHighestFirst() {
        val raw = """
            {
              "success": true,
              "data": {
                "results": [
                  {
                    "name": "NYPD",
                    "duration": 210,
                    "album": { "name": "Father" },
                    "artists": { "primary": [{ "name": "Baggh-e SMG" }] },
                    "downloadUrl": [
                      { "quality": "96kbps", "url": "http://aac.saavncdn.com/a_96.mp4" },
                      { "quality": "160kbps", "url": "http://aac.saavncdn.com/a_160.mp4" },
                      { "quality": "320kbps", "url": "https://aac.saavncdn.com/a_320.mp4" }
                    ]
                  },
                  {
                    "name": "EmptyUrls",
                    "duration": 190,
                    "downloadUrl": []
                  }
                ]
              }
            }
        """.trimIndent()

        val list = InnerTubeClientService.parseSaavnMirrorJson(raw)
        assertEquals(1, list.size)
        val cand = list.first()
        assertEquals("NYPD", cand.title)
        assertEquals("Baggh-e SMG", cand.artists)
        assertEquals("Father", cand.album)
        assertEquals(210L, cand.durationSec)
        assertEquals(2, cand.urls.size)
        assertEquals("https://aac.saavncdn.com/a_320.mp4" to 320_000, cand.urls[0])
        assertEquals("https://aac.saavncdn.com/a_160.mp4" to 160_000, cand.urls[1])
    }

    @Test
    fun testParseSaavnOfficialJsonUsesInjectedDecryptor() {
        val raw = """
            {
              "results": [
                {
                  "title": "NYPD",
                  "subtitle": "Baggh-e SMG",
                  "more_info": {
                    "album": "F.A.T.H.E.R",
                    "duration": "210",
                    "320kbps": "true",
                    "encrypted_media_url": "ENC_TOKEN_1",
                    "artistMap": {
                      "primary_artists": [{ "name": "Baggh-e SMG" }]
                    }
                  }
                }
              ]
            }
        """.trimIndent()

        val list = InnerTubeClientService.parseSaavnOfficialJson(raw) { token, prefer320 ->
            assertEquals("ENC_TOKEN_1", token)
            if (prefer320) "https://aac.saavncdn.com/nypd_320.mp4"
            else "https://aac.saavncdn.com/nypd_160.mp4"
        }
        assertEquals(1, list.size)
        assertEquals("NYPD", list[0].title)
        assertEquals(2, list[0].urls.size)
        assertEquals(320_000, list[0].urls[0].second)
        assertEquals(160_000, list[0].urls[1].second)
    }

    @Test
    fun testScoreSaavnCandidateMatchesTargetAndRejectsMismatches() {
        val coreTitle = InnerTubeClientService.extractCoreSaavnTitleHelper("NYPD (Official Audio)", "Baggh-e SMG")
        assertEquals("nypd", coreTitle)

        val good = InnerTubeClientService.Companion.SaavnCandidate(
            title = "NYPD",
            artists = "Baggh-e SMG",
            album = "F.A.T.H.E.R",
            durationSec = 210L,
            urls = listOf("https://aac.saavncdn.com/nypd_320.mp4" to 320_000)
        )
        val goodScore = InnerTubeClientService.scoreSaavnCandidate(
            cand = good,
            coreTitle = coreTitle,
            rawTitle = "NYPD",
            cleanArtist = "baggh e smg",
            expectedDurationSec = 210L
        )
        assertTrue("Expected high score for exact match, got $goodScore", goodScore >= 95)

        val shortPreview = good.copy(durationSec = 29L)
        assertEquals(
            -1,
            InnerTubeClientService.scoreSaavnCandidate(shortPreview, coreTitle, "NYPD", "baggh e smg", 210L)
        )

        val wrongSong = good.copy(title = "Completely Different Track", artists = "Other Singer")
        assertEquals(
            -1,
            InnerTubeClientService.scoreSaavnCandidate(wrongSong, coreTitle, "NYPD", "baggh e smg", 210L)
        )

        val hugeDurationMismatch = good.copy(durationSec = 920L)
        assertEquals(
            -1,
            InnerTubeClientService.scoreSaavnCandidate(hugeDurationMismatch, coreTitle, "NYPD", "baggh e smg", 210L)
        )
    }

    @Test
    fun testScoreSaavnCandidateRejectsSameTitleWrongArtistBoyfriendRegression() {
        val coreTitle = InnerTubeClientService.extractCoreSaavnTitleHelper("Boyfriend", "Karan Aujla")
        assertEquals("boyfriend", coreTitle)

        // Exact title + nearly identical duration, but completely wrong artist (Diler Kharkiya vs Karan Aujla)
        val wrongArtist = InnerTubeClientService.Companion.SaavnCandidate(
            title = "Boyfriend",
            artists = "Diler Kharkiya",
            album = "Boyfriend",
            durationSec = 148L,
            urls = listOf("https://aac.saavncdn.com/wrong/diler_320.mp4" to 320_000)
        )
        assertEquals(
            "Must reject same-title song by Diler Kharkiya when expecting Karan Aujla",
            -1,
            InnerTubeClientService.scoreSaavnCandidate(wrongArtist, coreTitle, "Boyfriend", "karan aujla", 145L)
        )

        // First-name-only / surname-only false matches must also be rejected
        val firstNameOnly = wrongArtist.copy(artists = "Karan Randhawa")
        assertEquals(
            -1,
            InnerTubeClientService.scoreSaavnCandidate(firstNameOnly, coreTitle, "Boyfriend", "karan aujla", 145L)
        )
        assertFalse(InnerTubeClientService.evaluateSaavnArtistMatch("Arijit Singh", "Yo Yo Honey Singh").first)
        assertFalse(InnerTubeClientService.evaluateSaavnArtistMatch("Drake", "Drake Bell").first)

        // Empty artist credits must not pass when expected artist is known
        val emptyArtist = wrongArtist.copy(artists = "")
        assertEquals(
            -1,
            InnerTubeClientService.scoreSaavnCandidate(emptyArtist, coreTitle, "Boyfriend", "karan aujla", 145L)
        )

        // Valid artist & collaboration matches must still succeed cleanly
        val rightOriginal = wrongArtist.copy(
            artists = "Karan Aujla, Ikky",
            durationSec = 145L
        )
        val origScore = InnerTubeClientService.scoreSaavnCandidate(rightOriginal, coreTitle, "Boyfriend", "karan aujla", 145L)
        assertTrue("Expected high score for Karan Aujla collab, got $origScore", origScore >= 100)

        // Original version must score higher than unrequested Slowed + Reverb version
        val rightSlowed = rightOriginal.copy(title = "Boyfriend (Slowed + Reverb)")
        val slowedScore = InnerTubeClientService.scoreSaavnCandidate(rightSlowed, coreTitle, "Boyfriend", "karan aujla", 145L)
        assertTrue("Expected original ($origScore) to beat slowed/reverb ($slowedScore)", origScore > slowedScore)

        // Valid featured/collab credits (NYPD / Baggh-e SMG) still match even with 41s MV vs audio duration delta
        val nypdCollab = InnerTubeClientService.Companion.SaavnCandidate(
            title = "NYPD",
            artists = "Baggh-e SMG, Farmaan SMG",
            album = "F.A.T.H.E.R",
            durationSec = 169L,
            urls = listOf("https://aac.saavncdn.com/nypd_320.mp4" to 320_000)
        )
        val nypdScore = InnerTubeClientService.scoreSaavnCandidate(nypdCollab, "nypd", "NYPD", "baggh e smg", 210L)
        assertTrue("Expected NYPD collab to still match, got $nypdScore", nypdScore >= 90)

        // Raw multi-artist inputs must keep delimiters so splitSaavnArtistSegments matches collaborations
        val geruaCand = InnerTubeClientService.Companion.SaavnCandidate(
            title = "Gerua",
            artists = "Arijit Singh, Antara Mitra, Pritam",
            album = "Dilwale",
            durationSec = 345L,
            urls = listOf("https://aac.saavncdn.com/gerua_320.mp4" to 320_000)
        )
        val geruaScore = InnerTubeClientService.scoreSaavnCandidate(geruaCand, "gerua", "Gerua", "Arijit Singh & Pritam", 345L)
        assertTrue("Expected raw multi-artist input to match collab, got $geruaScore", geruaScore >= 100)

        val karanSoloCand = wrongArtist.copy(artists = "Karan Aujla", durationSec = 145L)
        val karanMultiInputScore = InnerTubeClientService.scoreSaavnCandidate(karanSoloCand, coreTitle, "Boyfriend", "Karan Aujla, Ikky", 145L)
        assertTrue("Expected raw comma-separated artist input to match solo credit, got $karanMultiInputScore", karanMultiInputScore >= 100)
    }

    @Test
    fun testParseWorkerRelayOutcomeDirectVsProxyFallback() {
        val nonIpBoundJson = """
            {
              "url": "https://aac.saavncdn.com/track_320.mp4",
              "proxyUrl": "/api/audio-proxy/uplEN0YY7MM",
              "mimeType": "audio/mp4",
              "bitrate": 320000,
              "expiresInSeconds": 21600
            }
        """.trimIndent()
        val directResult = InnerTubeClientService.parseWorkerRelayOutcome("uplEN0YY7MM", nonIpBoundJson) { false }
        assertNotNull(directResult)
        assertEquals("https://aac.saavncdn.com/track_320.mp4", directResult?.streamUrl)

        val ipBoundJson = """
            {
              "url": "https://rr1---sn.googlevideo.com/videoplayback?itag=140&ip=1.2.3.4",
              "proxyUrl": "/api/audio-proxy/uplEN0YY7MM",
              "mimeType": "audio/mp4",
              "bitrate": 128000,
              "itag": 140
            }
        """.trimIndent()
        val proxiedResult = InnerTubeClientService.parseWorkerRelayOutcome("uplEN0YY7MM", ipBoundJson) { false }
        assertNotNull(proxiedResult)
        assertTrue(
            "Expected proxy fallback when IP-bound probe fails",
            proxiedResult!!.streamUrl.endsWith("/api/audio-proxy/uplEN0YY7MM")
        )

        val probedDirect = InnerTubeClientService.parseWorkerRelayOutcome("uplEN0YY7MM", ipBoundJson) { true }
        assertEquals(
            "https://rr1---sn.googlevideo.com/videoplayback?itag=140&ip=1.2.3.4",
            probedDirect?.streamUrl
        )

        assertNull(InnerTubeClientService.parseWorkerRelayOutcome("uplEN0YY7MM", "<html>error</html>") { false })
    }

    @Test
    fun testShouldBlacklistStreamSourceClassification() {
        // Transient network/IO failures should NOT blacklist on first failure (retryCount == 0)
        assertFalse(
            ExoPlaybackManager.shouldBlacklistStreamSource(
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                retryCount = 0
            )
        )
        assertFalse(
            ExoPlaybackManager.shouldBlacklistStreamSource(
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                retryCount = 0
            )
        )
        assertFalse(
            ExoPlaybackManager.shouldBlacklistStreamSource(
                PlaybackException.ERROR_CODE_TIMEOUT,
                retryCount = 0
            )
        )

        // Repeated transient failures blacklist the source so we switch mirrors
        assertTrue(
            ExoPlaybackManager.shouldBlacklistStreamSource(
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                retryCount = 1
            )
        )

        // Deterministic HTTP/format failures blacklist immediately
        assertTrue(
            ExoPlaybackManager.shouldBlacklistStreamSource(
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                retryCount = 0
            )
        )
        assertTrue(
            ExoPlaybackManager.shouldBlacklistStreamSource(
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
                retryCount = 0
            )
        )
    }

    @Test
    fun testParseLyricsPlusJsonAndIntroOffsetForPlainLyrics() {
        val raw = """
            {
              "metadata": { "source": "Apple" },
              "lyrics": [
                { "time": 9615, "duration": 6357, "text": "First line" },
                { "time": 19123, "duration": 6995, "text": "Second line" }
              ]
            }
        """.trimIndent()
        val parsed = LyricsRepository.parseLyricsPlusJson(raw, durationMs = 268_000L)
        assertNotNull(parsed)
        assertTrue(parsed!!.found)
        assertTrue(parsed.isTimeSynced)
        assertEquals("LyricsPlus (Apple)", parsed.provider)
        assertEquals(2, parsed.syncedLines.size)
        assertEquals(9615L, parsed.syncedLines[0].timestampMs)
        assertEquals("First line", parsed.syncedLines[0].text)
        assertEquals(19123L, parsed.syncedLines[1].timestampMs)

        val untimed = LyricsRepository.timePlainLines(listOf("Line A", "Line B"), durationMs = 200_000L)
        assertEquals(2, untimed.size)
        assertTrue("Expected intro offset so untimed lyrics don't start at 0:00", untimed[0].timestampMs >= 8_000L)
    }

    @Test
    fun testLyricsPlusSyllabusWordParsingAndSponsorBlockAndLoudness() {
        val raw = """
            {
              "metadata": { "source": "Apple" },
              "lyrics": [
                {
                  "time": 1000,
                  "duration": 2000,
                  "text": "Hello world",
                  "syllabus": [
                    { "time": 1000, "duration": 900, "text": "Hello " },
                    { "time": 1900, "duration": 1100, "text": "world" }
                  ]
                }
              ]
            }
        """.trimIndent()
        val parsed = LyricsRepository.parseLyricsPlusJson(raw, durationMs = 180_000L)
        assertNotNull(parsed)
        assertEquals(2, parsed!!.syncedLines[0].words.size)
        assertEquals(1000L, parsed.syncedLines[0].words[0].startMs)
        assertEquals(1900L, parsed.syncedLines[0].words[0].endMs)

        val sbJson = """
            [
              { "category": "intro", "segment": [0.0, 12.5] },
              { "category": "music_offtopic", "segment": [95.0, 108.0] },
              { "category": "intro", "segment": [20.0, 20.5] }
            ]
        """.trimIndent()
        val segs = SponsorBlockRepository.parseSegmentsJson(sbJson)
        assertEquals(2, segs.size)
        assertEquals(12_500L, SponsorBlockRepository.findSkipTargetMs(segs, 5_000L, 200_000L))
        assertNull(SponsorBlockRepository.findSkipTargetMs(segs, 40_000L, 200_000L))
        assertEquals(108_000L, SponsorBlockRepository.findSkipTargetMs(segs, 98_000L, 200_000L))

        assertEquals(1.0f, ExoPlaybackManager.computeLoudnessGain(null))
        assertEquals(1.0f, ExoPlaybackManager.computeLoudnessGain(-18.0))
        val attenuated = ExoPlaybackManager.computeLoudnessGain(-8.0)
        assertTrue("Expected louder track to attenuate below 1.0, got $attenuated", attenuated in 0.45f..0.7f)
    }

    @Test
    fun testTasteBlockFollowAndDailyMixes() {
        assertEquals("arijit singh", normalizeArtistKey("  Arijit Singh feat. Shreya Ghoshal  "))
        assertEquals("pritam", normalizeArtistKey("Pritam & Arijit Singh"))

        val t1 = MusicTrack(id = "t1", youtubeId = "yt1", title = "Song A", artist = "Arijit Singh")
        val t2 = MusicTrack(id = "t2", youtubeId = "yt2", title = "Song B", artist = "Arijit Singh & Pritam")
        val t3 = MusicTrack(id = "t3", youtubeId = "yt3", title = "Song C", artist = "The Weeknd")
        val t4 = MusicTrack(id = "t4", youtubeId = "yt4", title = "Song D", artist = "The Weeknd")
        val t5 = MusicTrack(id = "t5", youtubeId = "yt5", title = "Song E", artist = "Blocked Artist")
        val t6 = MusicTrack(id = "t6", youtubeId = "yt6", title = "Song F", artist = "Fresh Artist")

        assertTrue(isTrackBlocked(t1, blockedTrackIds = setOf("t1"), blockedArtists = emptySet()))
        assertTrue(isTrackBlocked(t1, blockedTrackIds = setOf("yt1"), blockedArtists = emptySet()))
        assertTrue(isTrackBlocked(t2, blockedTrackIds = emptySet(), blockedArtists = setOf("Arijit Singh")))
        assertFalse(isTrackBlocked(t3, blockedTrackIds = setOf("t1"), blockedArtists = setOf("Blocked Artist")))

        val mixes = buildTasteDailyMixes(
            history = listOf(t1, t2, t5),
            likedTracks = listOf(t3, t4),
            catalog = listOf(t1, t2, t3, t4, t5, t6),
            followedArtists = setOf("Arijit Singh"),
            blockedTrackIds = emptySet(),
            blockedArtists = setOf("Blocked Artist")
        )
        assertTrue("Expected at least Following Mix and Daily Mix", mixes.size >= 2)
        val allMixTrackIds = mixes.flatMap { it.tracks }.map { it.id }.toSet()
        assertFalse("Blocked artist track must not appear in Daily Mixes", "t5" in allMixTrackIds)
        assertEquals("mix_followed", mixes.first().id)
        assertEquals(2, mixes.first().tracks.size)

        // Top listened artists: empty by default, ranked by plays+likes, excludes blocked/labels, capped at 10
        assertTrue(computeTopListenedArtists(emptyList(), emptyMap(), emptyList()).isEmpty())
        val many = (1..12).map { i ->
            MusicTrack(
                id = "top_$i",
                youtubeId = "yt_$i",
                title = "Song $i",
                artist = if (i == 12) "T-Series" else "Singer $i"
            )
        }
        val top5 = computeTopListenedArtists(
            history = many,
            playCounts = mapOf("top_5" to 20, "top_2" to 12),
            likedTracks = listOf(many[1]),
            blockedArtists = setOf("Singer 2"),
            limit = 5
        )
        assertEquals(5, top5.size)
        assertEquals("Singer 5", top5.first())
        assertFalse("Blocked artist must be excluded", "Singer 2" in top5)
        assertFalse("Generic label must be excluded", "T-Series" in top5)
        assertEquals(10, computeTopListenedArtists(many, emptyMap(), emptyList(), emptySet(), limit = 25).size)
    }
}
