package com.fmmusic.client.network

import com.fmmusic.client.model.MusicTrack
import com.fmmusic.client.model.SyncedLyricLine
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs

data class LyricsResult(
    val found: Boolean,
    val provider: String,
    val isTimeSynced: Boolean,
    val syncedLines: List<SyncedLyricLine>,
    val plainLines: List<String>
)

object LyricsRepository {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val httpClient = HttpClient(OkHttp) {
        engine {
            config {
                connectTimeout(5, TimeUnit.SECONDS)
                readTimeout(7, TimeUnit.SECONDS)
                callTimeout(8, TimeUnit.SECONDS)
                followRedirects(true)
            }
        }
    }

    private val cache = ConcurrentHashMap<String, LyricsResult>()
    private val lrcLineRegex = Regex("""((?:\[\d{1,3}:\d{2}(?:[.:]\d{1,3})?])+)(.*)$""")
    private val timestampRegex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val genericArtistRegex = Regex(
        """^(?:song|video|single|ep|album|podcast|episode|fm music|fm music artist|youtube music|youtube music artist|unknown artist)$""",
        RegexOption.IGNORE_CASE
    )

    fun cleanTrackTitle(raw: String): String {
        return raw
            .replace(Regex("""\s*\([^)]*(?:official|video|audio|lyric|lyrics|visualizer|hd|4k|remaster|version|live|Slowed|Reverb|full\s+song|music\s+video)[^)]*\)""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*\[[^\]]*(?:official|video|audio|lyric|lyrics|visualizer|hd|4k|full\s+video)[^\]]*]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*(?:feat\.?|ft\.?|featuring)\s+[^-|•(]+""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*[|•]\s*.*$"""), "")
            .replace(Regex("""\s+-\s+(?:Official|Lyric|Audio|Music Video|Full Song|Full Video).*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    fun cleanArtistName(raw: String): String {
        val base = raw
            .replace(Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*(?:feat\.?|ft\.?|featuring)\s+.*$""", RegexOption.IGNORE_CASE), "")
            .split(",", "&", " x ", " X ", "•", "·")
            .firstOrNull()
            .orEmpty()
            .replace(Regex("""\s+"""), " ")
            .trim()
        return if (genericArtistRegex.matches(base)) "" else base
    }

    fun parseLrc(lrcText: String): List<SyncedLyricLine> {
        if (lrcText.isBlank()) return emptyList()
        val parsed = mutableListOf<SyncedLyricLine>()
        for (rawLine in lrcText.lineSequence()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue
            val match = lrcLineRegex.matchEntire(trimmed) ?: continue
            val tagsBlock = match.groupValues[1]
            val lyricText = match.groupValues[2].trim()
            if (lyricText.isBlank()) continue

            for (tsMatch in timestampRegex.findAll(tagsBlock)) {
                val mins = tsMatch.groupValues[1].toLongOrNull() ?: continue
                val secs = tsMatch.groupValues[2].toLongOrNull() ?: continue
                val fracRaw = tsMatch.groupValues[3]
                val millis = when (fracRaw.length) {
                    0 -> 0L
                    1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                    else -> fracRaw.take(3).toLongOrNull() ?: 0L
                }
                val totalMs = mins * 60_000L + secs * 1_000L + millis
                parsed.add(SyncedLyricLine(timestampMs = totalMs, text = lyricText))
            }
        }
        return parsed.sortedBy { it.timestampMs }
    }

    fun timePlainLines(lines: List<String>, durationMs: Long): List<SyncedLyricLine> {
        val cleaned = lines.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) return emptyList()
        val safeDur = durationMs.coerceAtLeast(120_000L)
        val step = ((safeDur * 0.90) / cleaned.size).toLong().coerceAtLeast(2500L)
        return cleaned.mapIndexed { idx, line ->
            SyncedLyricLine(
                timestampMs = (idx * step).coerceAtMost((safeDur - 1500L).coerceAtLeast(0L)),
                text = line
            )
        }
    }

    suspend fun fetchLyrics(
        track: MusicTrack,
        totalDurationMs: Long,
        forceRefresh: Boolean = false
    ): LyricsResult = withContext(Dispatchers.IO) {
        val rawTitle = track.title.trim()
        val rawArtist = track.artist.trim()
        val cleanTitle = cleanTrackTitle(rawTitle).ifBlank { rawTitle }
        val cleanArtist = cleanArtistName(rawArtist)
        val cacheKey = "${track.id}:${cleanTitle.lowercase()}:${cleanArtist.lowercase()}"
        if (!forceRefresh) {
            cache[cacheKey]?.let { return@withContext it }
        }

        val durationSec = ((totalDurationMs.takeIf { it > 0L } ?: (track.durationSeconds * 1000L)) / 1000L)
            .coerceAtLeast(0L)

        // 1. LRCLIB exact match with duration
        val lrclibExactWithDur = if (cleanArtist.isNotBlank() && durationSec > 0L) {
            queryLrclibExact(
                title = cleanTitle,
                artist = cleanArtist,
                durationSec = durationSec,
                durationMs = totalDurationMs
            )
        } else {
            null
        }
        if (lrclibExactWithDur != null && lrclibExactWithDur.isTimeSynced) {
            cache[cacheKey] = lrclibExactWithDur
            return@withContext lrclibExactWithDur
        }

        // 2. LRCLIB exact match without duration (handles YouTube video intro/outro duration diffs)
        val lrclibExactNoDur = if (cleanArtist.isNotBlank()) {
            queryLrclibExact(
                title = cleanTitle,
                artist = cleanArtist,
                durationSec = 0L,
                durationMs = totalDurationMs
            )
        } else {
            null
        }
        if (lrclibExactNoDur != null && lrclibExactNoDur.isTimeSynced) {
            cache[cacheKey] = lrclibExactNoDur
            return@withContext lrclibExactNoDur
        }

        // 3. LRCLIB structured track+artist search
        val lrclibStructured = if (cleanArtist.isNotBlank()) {
            queryLrclibSearch(
                trackNameParam = cleanTitle,
                artistNameParam = cleanArtist,
                freeQuery = null,
                expectedTitle = cleanTitle,
                targetDurationSec = durationSec,
                durationMs = totalDurationMs
            )
        } else {
            null
        }
        if (lrclibStructured != null && lrclibStructured.isTimeSynced) {
            cache[cacheKey] = lrclibStructured
            return@withContext lrclibStructured
        }

        // 4. LRCLIB combined query search, then title-only search (handles channel/label mismatches)
        val lrclibFree = queryLrclibSearch(
            trackNameParam = null,
            artistNameParam = null,
            freeQuery = if (cleanArtist.isNotBlank()) "$cleanTitle $cleanArtist" else cleanTitle,
            expectedTitle = cleanTitle,
            targetDurationSec = durationSec,
            durationMs = totalDurationMs
        ) ?: if (cleanArtist.isNotBlank()) {
            queryLrclibSearch(
                trackNameParam = null,
                artistNameParam = null,
                freeQuery = cleanTitle,
                expectedTitle = cleanTitle,
                targetDurationSec = durationSec,
                durationMs = totalDurationMs
            )
        } else {
            null
        }
        if (lrclibFree != null && lrclibFree.isTimeSynced) {
            cache[cacheKey] = lrclibFree
            return@withContext lrclibFree
        }

        // Prefer any plain LRCLIB match we already retrieved over external plain fallbacks
        val plainLrclib = lrclibExactWithDur ?: lrclibExactNoDur ?: lrclibStructured ?: lrclibFree
        if (plainLrclib != null) {
            cache[cacheKey] = plainLrclib
            return@withContext plainLrclib
        }

        // 5. Lyrics.ovh fallback
        val ovhResult = queryLyricsOvh(
            artist = cleanArtist,
            title = cleanTitle,
            durationMs = totalDurationMs
        )
        if (ovhResult != null) {
            cache[cacheKey] = ovhResult
            return@withContext ovhResult
        }

        // 6. Embedded track lyrics fallback
        if (track.lyrics.isNotEmpty()) {
            val localTimed = timePlainLines(track.lyrics, totalDurationMs)
            val res = LyricsResult(
                found = true,
                provider = "Embedded",
                isTimeSynced = false,
                syncedLines = localTimed,
                plainLines = track.lyrics
            )
            cache[cacheKey] = res
            return@withContext res
        }

        LyricsResult(
            found = false,
            provider = "Unavailable",
            isTimeSynced = false,
            syncedLines = emptyList(),
            plainLines = emptyList()
        )
    }

    private suspend fun queryLrclibExact(
        title: String,
        artist: String,
        durationSec: Long,
        durationMs: Long
    ): LyricsResult? {
        if (title.isBlank() || artist.isBlank()) return null
        return try {
            val body = withTimeoutOrNull(4500L) {
                httpClient.get("https://lrclib.net/api/get") {
                    header("User-Agent", USER_AGENT)
                    parameter("track_name", title)
                    parameter("artist_name", artist)
                    if (durationSec > 0L) {
                        parameter("duration", durationSec.toString())
                    }
                }.bodyAsText()
            } ?: return null

            val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
            if (obj["statusCode"] != null) return null
            parseLrclibItem(obj, durationMs)
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun queryLrclibSearch(
        trackNameParam: String?,
        artistNameParam: String?,
        freeQuery: String?,
        expectedTitle: String,
        targetDurationSec: Long,
        durationMs: Long
    ): LyricsResult? {
        if (trackNameParam.isNullOrBlank() && freeQuery.isNullOrBlank()) return null
        return try {
            val body = withTimeoutOrNull(5000L) {
                httpClient.get("https://lrclib.net/api/search") {
                    header("User-Agent", USER_AGENT)
                    if (!trackNameParam.isNullOrBlank()) {
                        parameter("track_name", trackNameParam)
                        if (!artistNameParam.isNullOrBlank()) {
                            parameter("artist_name", artistNameParam)
                        }
                    } else if (!freeQuery.isNullOrBlank()) {
                        parameter("q", freeQuery)
                    }
                }.bodyAsText()
            } ?: return null

            val arr: JsonArray = runCatching { json.parseToJsonElement(body).jsonArray }.getOrNull()
                ?: return null
            if (arr.isEmpty()) return null

            val candidates = arr.mapNotNull { el -> runCatching { el.jsonObject }.getOrNull() }
                .filter { obj ->
                    val candidateTitle = obj["trackName"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    matchesTitleLoosely(expectedTitle, candidateTitle)
                }
                .ifEmpty { arr.mapNotNull { el -> runCatching { el.jsonObject }.getOrNull() } }

            val syncedCandidates = candidates.filter { obj ->
                !obj["syncedLyrics"]?.jsonPrimitive?.contentOrNull.isNullOrBlank()
            }
            val pool = if (syncedCandidates.isNotEmpty()) {
                syncedCandidates
            } else {
                candidates.filter { obj ->
                    !obj["plainLyrics"]?.jsonPrimitive?.contentOrNull.isNullOrBlank()
                }
            }
            if (pool.isEmpty()) return null

            val best = if (targetDurationSec > 0L) {
                pool.minByOrNull { item ->
                    val dur = item["duration"]?.jsonPrimitive?.doubleOrNull?.toLong() ?: targetDurationSec
                    abs(dur - targetDurationSec)
                }
            } else {
                pool.firstOrNull()
            } ?: return null

            parseLrclibItem(best, durationMs)
        } catch (_: Exception) {
            null
        }
    }

    private fun matchesTitleLoosely(expected: String, candidate: String): Boolean {
        val normExp = expected.lowercase().replace(Regex("""[^a-z0-9\s]"""), " ").trim()
        val normCand = candidate.lowercase().replace(Regex("""[^a-z0-9\s]"""), " ").trim()
        if (normExp.isBlank() || normCand.isBlank()) return true
        if (normCand.contains(normExp) || normExp.contains(normCand)) return true
        val expTokens = normExp.split(Regex("""\s+""")).filter { it.length >= 2 }.toSet()
        if (expTokens.isEmpty()) return true
        val candTokens = normCand.split(Regex("""\s+""")).toSet()
        return expTokens.count { it in candTokens } >= 1
    }

    private fun parseLrclibItem(obj: JsonObject, durationMs: Long): LyricsResult? {
        val rawSynced = obj["syncedLyrics"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val rawPlain = obj["plainLyrics"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val synced = parseLrc(rawSynced)
        val plain = rawPlain.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (synced.isEmpty() && plain.isEmpty()) return null

        return LyricsResult(
            found = true,
            provider = if (synced.isNotEmpty()) "LRCLIB (Synced)" else "LRCLIB",
            isTimeSynced = synced.isNotEmpty(),
            syncedLines = if (synced.isNotEmpty()) synced else timePlainLines(plain, durationMs),
            plainLines = if (plain.isNotEmpty()) plain else synced.map { it.text }
        )
    }

    private suspend fun queryLyricsOvh(
        artist: String,
        title: String,
        durationMs: Long
    ): LyricsResult? {
        if (artist.isBlank() || title.isBlank()) return null
        return try {
            val encArtist = URLEncoder.encode(artist, "UTF-8").replace("+", "%20")
            val encTitle = URLEncoder.encode(title, "UTF-8").replace("+", "%20")
            val body = withTimeoutOrNull(4500L) {
                httpClient.get("https://api.lyrics.ovh/v1/$encArtist/$encTitle") {
                    header("User-Agent", USER_AGENT)
                }.bodyAsText()
            } ?: return null

            val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
            val rawLyrics = obj["lyrics"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val plain = rawLyrics.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (plain.isEmpty()) return null

            LyricsResult(
                found = true,
                provider = "Lyrics.ovh",
                isTimeSynced = false,
                syncedLines = timePlainLines(plain, durationMs),
                plainLines = plain
            )
        } catch (_: Exception) {
            null
        }
    }

    private const val USER_AGENT = "FM-Music/1.0 (+https://github.com/AmRohanOnly/FM-Music-)"
}
