package com.fmmusic.client.network

import com.fmmusic.client.model.LyricWord
import com.fmmusic.client.model.MusicTrack
import com.fmmusic.client.model.SyncedLyricLine
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.net.URLEncoder
import kotlin.math.abs

enum class LyricsLanguageMode(val id: String, val label: String) {
    ORIGINAL("ORIGINAL", "Original"),
    HINGLISH("HINGLISH", "Hinglish"),
    HINDI("HINDI", "Hindi"),
    ENGLISH("ENGLISH", "English");

    companion object {
        fun fromId(id: String?): LyricsLanguageMode {
            return entries.firstOrNull { it.id.equals(id?.trim(), ignoreCase = true) } ?: ORIGINAL
        }
    }
}

data class LyricsResult(
    val found: Boolean,
    val provider: String,
    val isTimeSynced: Boolean,
    val syncedLines: List<SyncedLyricLine>,
    val plainLines: List<String>,
    val languageMode: LyricsLanguageMode = LyricsLanguageMode.ORIGINAL
)

object LyricsRepository {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val httpClient: HttpClient get() = SharedNetworkClient.httpClient

    private val cache = BoundedMemoryCache<String, LyricsResult>(
        maxEntries = 100,
        ttlMs = 30 * 60_000L
    )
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
        val safeDur = durationMs.coerceAtLeast(30_000L)
        val introOffsetMs = (safeDur * 0.06).toLong().coerceAtMost(10_000L)
        val maxEndMs = (safeDur - 1500L).coerceAtLeast(introOffsetMs)
        val usableDur = (maxEndMs - introOffsetMs).coerceAtLeast(1_000L)
        val rawStep = ((usableDur * 0.90) / cleaned.size).toLong()
        val maxStepForFit = if (cleaned.size > 1) {
            (usableDur / (cleaned.size - 1)).coerceAtLeast(1L)
        } else {
            rawStep.coerceAtLeast(1L)
        }
        val step = rawStep.coerceAtMost(maxStepForFit).coerceAtLeast(1L)
        return cleaned.mapIndexed { idx, line ->
            SyncedLyricLine(
                timestampMs = (introOffsetMs + idx * step).coerceAtMost(maxEndMs),
                text = line
            )
        }
    }

    suspend fun prefetchLyrics(
        track: MusicTrack,
        totalDurationMs: Long = track.durationSeconds * 1000L
    ) {
        if (track.id.isBlank() || track.title.isBlank()) return
        val rawTitle = track.title.trim()
        val rawArtist = track.artist.trim()
        val cleanTitle = cleanTrackTitle(rawTitle).ifBlank { rawTitle }
        val cleanArtist = cleanArtistName(rawArtist)
        val rawCacheKey = "${track.id}:${cleanTitle.lowercase()}:${cleanArtist.lowercase()}"
        val localizedCacheKey = "$rawCacheKey:${LyricsLanguageMode.ORIGINAL.id}"
        if (cache[rawCacheKey] != null || cache[localizedCacheKey] != null) return
        try {
            fetchLyrics(
                track = track,
                totalDurationMs = totalDurationMs,
                languageMode = LyricsLanguageMode.ORIGINAL,
                forceRefresh = false
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    suspend fun fetchLyrics(
        track: MusicTrack,
        totalDurationMs: Long,
        languageMode: LyricsLanguageMode = LyricsLanguageMode.ORIGINAL,
        forceRefresh: Boolean = false,
        customTitle: String? = null,
        customArtist: String? = null
    ): LyricsResult = withContext(Dispatchers.IO) {
        val rawTitle = customTitle?.trim()?.takeIf { it.isNotBlank() } ?: track.title.trim()
        val rawArtist = if (!customTitle.isNullOrBlank()) {
            customArtist?.trim().orEmpty()
        } else {
            customArtist?.trim()?.takeIf { it.isNotBlank() } ?: track.artist.trim()
        }
        val cleanTitle = cleanTrackTitle(rawTitle).ifBlank { rawTitle }
        val cleanArtist = cleanArtistName(rawArtist)
        val rawCacheKey = "${track.id}:${cleanTitle.lowercase()}:${cleanArtist.lowercase()}"
        val localizedCacheKey = "$rawCacheKey:${languageMode.id}"

        if (!forceRefresh) {
            cache[localizedCacheKey]?.let { return@withContext it }
            cache[rawCacheKey]?.let { baseCached ->
                val transformed = transformLyricsLanguage(baseCached, languageMode)
                if (transformed.found && transformed.languageMode == languageMode) {
                    cache[localizedCacheKey] = transformed
                }
                return@withContext transformed
            }
        } else {
            cache.remove(rawCacheKey)
            LyricsLanguageMode.entries.forEach { mode ->
                cache.remove("$rawCacheKey:${mode.id}")
            }
        }

        val effectiveDurationMs = totalDurationMs.takeIf { it > 0L } ?: (track.durationSeconds * 1000L)
        val durationSec = (effectiveDurationMs / 1000L).coerceAtLeast(0L)
        val videoId = if (!customTitle.isNullOrBlank()) {
            ""
        } else {
            listOf(track.youtubeId, track.id)
                .firstOrNull { it.trim().matches(VIDEO_ID_REGEX) }
                ?.trim()
                .orEmpty()
        }

        suspend fun resolveAndCache(base: LyricsResult): LyricsResult {
            if (base.found) {
                cache[rawCacheKey] = base
            }
            val localized = transformLyricsLanguage(base, languageMode)
            if (localized.found && localized.languageMode == languageMode) {
                cache[localizedCacheKey] = localized
            }
            return localized
        }

        // 1. LRCLIB exact match with duration
        val lrclibExactWithDur = if (cleanArtist.isNotBlank() && durationSec > 0L) {
            queryLrclibExact(
                title = cleanTitle,
                artist = cleanArtist,
                durationSec = durationSec,
                durationMs = effectiveDurationMs
            )
        } else {
            null
        }
        if (lrclibExactWithDur != null && lrclibExactWithDur.isTimeSynced) {
            return@withContext resolveAndCache(lrclibExactWithDur)
        }

        // 2. LRCLIB exact match without duration (handles YouTube video intro/outro duration diffs)
        val lrclibExactNoDur = if (cleanArtist.isNotBlank()) {
            queryLrclibExact(
                title = cleanTitle,
                artist = cleanArtist,
                durationSec = 0L,
                durationMs = effectiveDurationMs
            )
        } else {
            null
        }
        if (lrclibExactNoDur != null && lrclibExactNoDur.isTimeSynced) {
            return@withContext resolveAndCache(lrclibExactNoDur)
        }

        // 3. LRCLIB structured track+artist search
        val lrclibStructured = if (cleanArtist.isNotBlank()) {
            queryLrclibSearch(
                trackNameParam = cleanTitle,
                artistNameParam = cleanArtist,
                freeQuery = null,
                expectedTitle = cleanTitle,
                expectedArtist = cleanArtist,
                targetDurationSec = durationSec,
                durationMs = effectiveDurationMs
            )
        } else {
            null
        }
        if (lrclibStructured != null && lrclibStructured.isTimeSynced) {
            return@withContext resolveAndCache(lrclibStructured)
        }

        // 4. LRCLIB combined query search, then title-only search (handles channel/label mismatches)
        val lrclibFree = queryLrclibSearch(
            trackNameParam = null,
            artistNameParam = null,
            freeQuery = if (cleanArtist.isNotBlank()) "$cleanTitle $cleanArtist" else cleanTitle,
            expectedTitle = cleanTitle,
            expectedArtist = cleanArtist,
            targetDurationSec = durationSec,
            durationMs = effectiveDurationMs
        ) ?: if (cleanArtist.isNotBlank()) {
            queryLrclibSearch(
                trackNameParam = null,
                artistNameParam = null,
                freeQuery = cleanTitle,
                expectedTitle = cleanTitle,
                expectedArtist = cleanArtist,
                targetDurationSec = durationSec,
                durationMs = effectiveDurationMs
            )
        } else {
            null
        }
        if (lrclibFree != null && lrclibFree.isTimeSynced) {
            return@withContext resolveAndCache(lrclibFree)
        }

        // 4b. LyricsPlus public aggregator (Apple Music, Deezer, QQ, Musixmatch word/line-synced)
        val lyricsPlusResult = queryLyricsPlus(
            title = cleanTitle,
            artist = cleanArtist,
            durationSec = durationSec,
            durationMs = effectiveDurationMs
        )
        if (lyricsPlusResult != null && lyricsPlusResult.isTimeSynced) {
            return@withContext resolveAndCache(lyricsPlusResult)
        }

        // 5. YouTube Music official lyrics (InnerTube next -> MPLYt browse)
        val ytmResult = if (videoId.isNotBlank()) {
            queryYouTubeMusicLyrics(videoId = videoId, durationMs = effectiveDurationMs)
        } else {
            null
        }
        if (ytmResult != null && ytmResult.isTimeSynced) {
            return@withContext resolveAndCache(ytmResult)
        }

        // 6. NetEase Cloud Music LRC synced lyrics
        val neteaseResult = queryNeteaseLyrics(
            title = cleanTitle,
            artist = cleanArtist,
            durationSec = durationSec,
            durationMs = effectiveDurationMs
        )
        if (neteaseResult != null && neteaseResult.isTimeSynced) {
            return@withContext resolveAndCache(neteaseResult)
        }

        // Prefer synced results above; otherwise use best plain match already found
        val bestExistingPlain = lrclibExactWithDur
            ?: lrclibExactNoDur
            ?: lrclibStructured
            ?: lrclibFree
            ?: lyricsPlusResult
            ?: ytmResult
            ?: neteaseResult
        if (bestExistingPlain != null) {
            return@withContext resolveAndCache(bestExistingPlain)
        }

        // 7. Lyrist public lyrics API
        val lyristResult = queryLyristLyrics(
            title = cleanTitle,
            artist = cleanArtist,
            durationMs = effectiveDurationMs
        )
        if (lyristResult != null) {
            return@withContext resolveAndCache(lyristResult)
        }

        // 8. Lyrics.ovh fallback
        val ovhResult = queryLyricsOvh(
            artist = cleanArtist,
            title = cleanTitle,
            durationMs = effectiveDurationMs
        )
        if (ovhResult != null) {
            return@withContext resolveAndCache(ovhResult)
        }

        // 9. Genius web scrape fallback
        val geniusResult = queryGeniusLyrics(
            title = cleanTitle,
            artist = cleanArtist,
            durationMs = effectiveDurationMs
        )
        if (geniusResult != null) {
            return@withContext resolveAndCache(geniusResult)
        }

        // 10. Embedded track lyrics fallback
        if (track.lyrics.isNotEmpty()) {
            val localTimed = timePlainLines(track.lyrics, effectiveDurationMs)
            val res = LyricsResult(
                found = true,
                provider = "Embedded",
                isTimeSynced = false,
                syncedLines = localTimed,
                plainLines = track.lyrics
            )
            return@withContext resolveAndCache(res)
        }

        LyricsResult(
            found = false,
            provider = "Unavailable",
            isTimeSynced = false,
            syncedLines = emptyList(),
            plainLines = emptyList(),
            languageMode = languageMode
        )
    }

    internal fun parseLyricsPlusJson(rawJson: String, durationMs: Long): LyricsResult? {
        val trimmed = rawJson.trim()
        if (!trimmed.startsWith("{")) return null
        val root = runCatching { json.parseToJsonElement(trimmed).jsonObject }.getOrNull() ?: return null
        val arr = root["lyrics"] as? JsonArray ?: return null
        val synced = mutableListOf<SyncedLyricLine>()
        val plain = mutableListOf<String>()
        for (el in arr) {
            val item = el as? JsonObject ?: continue
            val text = item["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (text.isBlank()) continue
            plain.add(text)
            val timeMs = item["time"]?.jsonPrimitive?.longOrNull
                ?: item["time"]?.jsonPrimitive?.doubleOrNull?.toLong()
            if (timeMs != null && timeMs >= 0L) {
                val words = (item["syllabus"] as? JsonArray)?.mapNotNull { wEl ->
                    val wObj = wEl as? JsonObject ?: return@mapNotNull null
                    val wText = wObj["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (wText.isBlank()) return@mapNotNull null
                    val wStart = wObj["time"]?.jsonPrimitive?.longOrNull
                        ?: wObj["time"]?.jsonPrimitive?.doubleOrNull?.toLong()
                        ?: return@mapNotNull null
                    val wDur = wObj["duration"]?.jsonPrimitive?.longOrNull
                        ?: wObj["duration"]?.jsonPrimitive?.doubleOrNull?.toLong()
                        ?: 220L
                    LyricWord(
                        startMs = wStart.coerceAtLeast(0L),
                        endMs = (wStart + wDur.coerceAtLeast(80L)).coerceAtLeast(0L),
                        text = wText
                    )
                }.orEmpty()
                synced.add(SyncedLyricLine(timestampMs = timeMs, text = text, words = words))
            }
        }
        if (synced.isEmpty() && plain.isEmpty()) return null
        val sortedSynced = synced.sortedBy { it.timestampMs }
        val upstream = (root["metadata"] as? JsonObject)
            ?.get("source")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val label = when {
            upstream.isNotBlank() -> "LyricsPlus ($upstream)"
            sortedSynced.isNotEmpty() -> "LyricsPlus (Synced)"
            else -> "LyricsPlus"
        }
        return LyricsResult(
            found = true,
            provider = label,
            isTimeSynced = sortedSynced.isNotEmpty(),
            syncedLines = if (sortedSynced.isNotEmpty()) sortedSynced else timePlainLines(plain, durationMs),
            plainLines = if (plain.isNotEmpty()) plain else sortedSynced.map { it.text }
        )
    }

    private suspend fun queryLyricsPlus(
        title: String,
        artist: String,
        durationSec: Long,
        durationMs: Long
    ): LyricsResult? {
        if (title.isBlank()) return null
        return try {
            val body = withTimeoutOrNull(5500L) {
                httpClient.get("https://lyricsplus.binimum.org/v2/lyrics/get") {
                    header("User-Agent", USER_AGENT)
                    parameter("title", title)
                    if (artist.isNotBlank()) parameter("artist", artist)
                    if (durationSec > 0L) parameter("duration", durationSec.toString())
                }.bodyAsText()
            } ?: return null
            parseLyricsPlusJson(body, durationMs)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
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
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun queryLrclibSearch(
        trackNameParam: String?,
        artistNameParam: String?,
        freeQuery: String?,
        expectedTitle: String,
        expectedArtist: String = artistNameParam.orEmpty(),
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
                    val candidateTitle = (obj["trackName"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    if (!matchesTitleStrictly(expectedTitle, candidateTitle)) return@filter false
                    val candidateArtist = (obj["artistName"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    if (expectedArtist.isNotBlank() && !matchesArtist(expectedArtist, candidateArtist)) return@filter false
                    val candDur = (obj["duration"] as? JsonPrimitive)?.doubleOrNull?.toLong() ?: 0L
                    isDurationDeltaAcceptable(targetDurationSec, candDur)
                }
            if (candidates.isEmpty()) return null

            val syncedCandidates = candidates.filter { obj ->
                !(obj["syncedLyrics"] as? JsonPrimitive)?.contentOrNull.isNullOrBlank()
            }
            val pool = if (syncedCandidates.isNotEmpty()) {
                syncedCandidates
            } else {
                candidates.filter { obj ->
                    !(obj["plainLyrics"] as? JsonPrimitive)?.contentOrNull.isNullOrBlank()
                }
            }
            if (pool.isEmpty()) return null

            val best = if (targetDurationSec > 0L) {
                pool.minByOrNull { item ->
                    val dur = (item["duration"] as? JsonPrimitive)?.doubleOrNull?.toLong() ?: targetDurationSec
                    abs(dur - targetDurationSec)
                }
            } else {
                pool.firstOrNull()
            } ?: return null

            parseLrclibItem(best, durationMs)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun matchesTitleStrictly(expected: String, candidate: String): Boolean {
        val normExp = expected.lowercase().replace(Regex("""[^a-z0-9\s]"""), " ").replace(Regex("""\s+"""), " ").trim()
        val normCand = candidate.lowercase().replace(Regex("""[^a-z0-9\s]"""), " ").replace(Regex("""\s+"""), " ").trim()
        if (normExp.isBlank() || normCand.isBlank()) return false
        if (normExp == normCand) return true
        val minLen = minOf(normExp.length, normCand.length).toDouble()
        val maxLen = maxOf(normExp.length, normCand.length).toDouble()
        if (minLen >= 4.0 && minLen / maxLen >= 0.45 && (normCand.contains(normExp) || normExp.contains(normCand))) {
            return true
        }
        val expTokens = normExp.split(" ").filter { it.length >= 2 }.toSet()
        if (expTokens.isEmpty()) return normCand.contains(normExp)
        val candTokens = normCand.split(" ").filter { it.length >= 2 }.toSet()
        val hits = expTokens.count { it in candTokens }
        return hits.toDouble() / expTokens.size.toDouble() >= 0.6
    }

    private fun matchesArtist(expected: String, candidate: String): Boolean {
        val normExp = expected.lowercase().replace(Regex("""[^a-z0-9\s]"""), " ").replace(Regex("""\s+"""), " ").trim()
        val normCand = candidate.lowercase().replace(Regex("""[^a-z0-9\s]"""), " ").replace(Regex("""\s+"""), " ").trim()
        if (normExp.isBlank()) return true
        if (normCand.isBlank()) return false
        if (normCand.contains(normExp) || normExp.contains(normCand)) return true
        val stop = setOf("the", "and", "feat", "ft", "with")
        val expTokens = normExp.split(" ").filter { it.length >= 2 && it !in stop }.toSet()
        if (expTokens.isEmpty()) return false
        val candTokens = normCand.split(" ").filter { it.length >= 2 && it !in stop }.toSet()
        return expTokens.count { it in candTokens }.toDouble() / expTokens.size.toDouble() >= 0.5
    }

    private fun isDurationDeltaAcceptable(targetSec: Long, candidateSec: Long): Boolean {
        if (targetSec <= 0L || candidateSec <= 0L) return true
        val maxDelta = minOf(60L, maxOf(25L, (targetSec * 0.25).toLong()))
        return abs(candidateSec - targetSec) <= maxDelta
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
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun queryYouTubeMusicLyrics(
        videoId: String,
        durationMs: Long
    ): LyricsResult? {
        if (videoId.isBlank()) return null
        return try {
            val nextBody = withTimeoutOrNull(4500L) {
                httpClient.post("https://music.youtube.com/youtubei/v1/next?prettyPrint=false") {
                    contentType(ContentType.Application.Json)
                    header("User-Agent", WEB_UA)
                    header("Origin", "https://music.youtube.com")
                    header("Referer", "https://music.youtube.com/")
                    setBody(ytmContextPayload("videoId", videoId))
                }.bodyAsText()
            } ?: return null

            val nextRoot = runCatching { json.parseToJsonElement(nextBody) }.getOrNull() ?: return null
            val browseId = findLyricsBrowseId(nextRoot) ?: return null

            val browseBody = withTimeoutOrNull(4500L) {
                httpClient.post("https://music.youtube.com/youtubei/v1/browse?prettyPrint=false") {
                    contentType(ContentType.Application.Json)
                    header("User-Agent", WEB_UA)
                    header("Origin", "https://music.youtube.com")
                    header("Referer", "https://music.youtube.com/")
                    setBody(ytmContextPayload("browseId", browseId))
                }.bodyAsText()
            } ?: return null

            val browseRoot = runCatching { json.parseToJsonElement(browseBody) }.getOrNull() ?: return null

            val timedOut = mutableListOf<SyncedLyricLine>()
            fun collectTimedLyrics(el: JsonElement) {
                if (timedOut.isNotEmpty()) return
                when (el) {
                    is JsonArray -> el.forEach { collectTimedLyrics(it) }
                    is JsonObject -> {
                        val timedArr = el["timedLyricsData"] as? JsonArray
                        if (timedArr != null && timedArr.isNotEmpty()) {
                            for (item in timedArr) {
                                val obj = item as? JsonObject ?: continue
                                val text = obj["lyricLine"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                                val startMs = obj["cueRange"]?.jsonObject
                                    ?.get("startTimeMilliseconds")?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                                    ?: obj["cueRange"]?.jsonObject?.get("startTimeMilliseconds")?.jsonPrimitive?.longOrNull
                                if (text.isNotBlank() && startMs != null && startMs >= 0L) {
                                    timedOut.add(SyncedLyricLine(timestampMs = startMs, text = text))
                                }
                            }
                            return
                        }
                        el.values.forEach { collectTimedLyrics(it) }
                    }
                    else -> Unit
                }
            }
            collectTimedLyrics(browseRoot)
            if (timedOut.isNotEmpty()) {
                val sorted = timedOut.sortedBy { it.timestampMs }
                return LyricsResult(
                    found = true,
                    provider = "YouTube Music (Synced)",
                    isTimeSynced = true,
                    syncedLines = sorted,
                    plainLines = sorted.map { it.text }
                )
            }

            var plainText: String? = null
            fun findPlainDescription(el: JsonElement) {
                if (plainText != null) return
                when (el) {
                    is JsonArray -> el.forEach { findPlainDescription(it) }
                    is JsonObject -> {
                        val shelf = el["musicDescriptionShelfRenderer"] as? JsonObject
                        val runs = shelf?.get("description")?.jsonObject?.get("runs")?.jsonArray
                        if (runs != null) {
                            val joined = runs.mapNotNull { r ->
                                (r as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull
                            }.joinToString("")
                            if (joined.isNotBlank()) {
                                plainText = joined
                                return
                            }
                        }
                        el.values.forEach { findPlainDescription(it) }
                    }
                    else -> Unit
                }
            }
            findPlainDescription(browseRoot)
            val lines = plainText?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
            if (lines.isEmpty()) return null

            LyricsResult(
                found = true,
                provider = "YouTube Music",
                isTimeSynced = false,
                syncedLines = timePlainLines(lines, durationMs),
                plainLines = lines
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun ytmContextPayload(extraKey: String, extraVal: String): String {
        return buildJsonObject {
            put("context", buildJsonObject {
                put("client", buildJsonObject {
                    put("clientName", "WEB_REMIX")
                    put("clientVersion", "1.20241120.01.00")
                    put("hl", "en")
                    put("gl", "IN")
                })
            })
            put(extraKey, extraVal)
        }.toString()
    }

    private fun findLyricsBrowseId(el: JsonElement): String? {
        return when (el) {
            is JsonArray -> el.firstNotNullOfOrNull { findLyricsBrowseId(it) }
            is JsonObject -> {
                val browseId = el["browseId"]?.jsonPrimitive?.contentOrNull
                if (browseId != null && browseId.startsWith("MPLYt")) return browseId
                el.values.firstNotNullOfOrNull { findLyricsBrowseId(it) }
            }
            else -> null
        }
    }

    private suspend fun queryNeteaseLyrics(
        title: String,
        artist: String,
        durationSec: Long,
        durationMs: Long
    ): LyricsResult? {
        if (title.isBlank()) return null
        return try {
            val query = if (artist.isNotBlank()) "$title $artist" else title
            val encQuery = URLEncoder.encode(query, "UTF-8")
            val searchBody = withTimeoutOrNull(4500L) {
                httpClient.get("https://music.163.com/api/search/get?s=$encQuery&type=1&limit=4") {
                    header("User-Agent", WEB_UA)
                    header("Referer", "https://music.163.com/")
                }.bodyAsText()
            } ?: return null

            val root = runCatching { json.parseToJsonElement(searchBody).jsonObject }.getOrNull() ?: return null
            val songs = root["result"]?.jsonObject?.get("songs")?.jsonArray ?: return null
            val matching = songs.mapNotNull { it as? JsonObject }.filter { song ->
                val sName = (song["name"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                if (!matchesTitleStrictly(title, sName)) return@filter false
                val artistsArr = (song["artists"] as? JsonArray) ?: (song["ar"] as? JsonArray)
                val candArtists = artistsArr?.mapNotNull { a ->
                    ((a as? JsonObject)?.get("name") as? JsonPrimitive)?.contentOrNull
                }?.joinToString(" ").orEmpty()
                if (artist.isNotBlank() && !matchesArtist(artist, candArtists)) return@filter false
                val durMs = (song["duration"] as? JsonPrimitive)?.longOrNull
                    ?: (song["dt"] as? JsonPrimitive)?.longOrNull
                    ?: 0L
                isDurationDeltaAcceptable(durationSec, durMs / 1000L)
            }
            val picked = if (durationSec > 0L) {
                matching.minByOrNull { s ->
                    val durMs = (s["duration"] as? JsonPrimitive)?.longOrNull
                        ?: (s["dt"] as? JsonPrimitive)?.longOrNull
                        ?: (durationSec * 1000L)
                    abs((durMs / 1000L) - durationSec)
                }
            } else {
                matching.firstOrNull()
            } ?: return null

            val songId = picked["id"]?.jsonPrimitive?.longOrNull
                ?: picked["id"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                ?: return null

            val lyricBody = withTimeoutOrNull(4500L) {
                httpClient.get("https://music.163.com/api/song/lyric?id=$songId&lv=1&tv=-1") {
                    header("User-Agent", WEB_UA)
                    header("Referer", "https://music.163.com/")
                }.bodyAsText()
            } ?: return null

            val lRoot = runCatching { json.parseToJsonElement(lyricBody).jsonObject }.getOrNull() ?: return null
            val rawLrc = lRoot["lrc"]?.jsonObject?.get("lyric")?.jsonPrimitive?.contentOrNull.orEmpty()
            if (rawLrc.isBlank()) return null

            val synced = parseLrc(rawLrc)
            if (synced.isNotEmpty()) {
                return LyricsResult(
                    found = true,
                    provider = "NetEase (Synced)",
                    isTimeSynced = true,
                    syncedLines = synced,
                    plainLines = synced.map { it.text }
                )
            }

            val plain = rawLrc.lines()
                .map { it.replace(timestampRegex, "").trim() }
                .filter { it.isNotEmpty() }
            if (plain.isEmpty()) return null

            LyricsResult(
                found = true,
                provider = "NetEase",
                isTimeSynced = false,
                syncedLines = timePlainLines(plain, durationMs),
                plainLines = plain
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun queryLyristLyrics(
        title: String,
        artist: String,
        durationMs: Long
    ): LyricsResult? {
        if (title.isBlank()) return null
        return try {
            val encTitle = URLEncoder.encode(title, "UTF-8").replace("+", "%20")
            val url = if (artist.isNotBlank()) {
                val encArtist = URLEncoder.encode(artist, "UTF-8").replace("+", "%20")
                "https://lyrist.vercel.app/api/$encTitle/$encArtist"
            } else {
                "https://lyrist.vercel.app/api/$encTitle"
            }
            val body = withTimeoutOrNull(4500L) {
                httpClient.get(url) {
                    header("User-Agent", WEB_UA)
                }.bodyAsText()
            } ?: return null

            val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
            val raw = obj["lyrics"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val plain = raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (plain.isEmpty()) return null

            LyricsResult(
                found = true,
                provider = "Lyrist",
                isTimeSynced = false,
                syncedLines = timePlainLines(plain, durationMs),
                plainLines = plain
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun extractGeniusLyricsContainers(html: String): List<String> {
        val results = mutableListOf<String>()
        val openRegex = Regex("""<div\b[^>]*data-lyrics-container\s*=\s*(?:"true"|'true')[^>]*>""", RegexOption.IGNORE_CASE)
        val tagRegex = Regex("""<(/?)div\b([^>]*)>""", RegexOption.IGNORE_CASE)

        var searchPos = 0
        while (searchPos < html.length) {
            val openMatch = openRegex.find(html, searchPos) ?: break
            val contentStart = openMatch.range.last + 1
            var depth = 1
            var endContentIdx = -1
            var cursor = contentStart

            while (cursor < html.length) {
                val tagMatch = tagRegex.find(html, cursor) ?: break
                val isClosing = tagMatch.groupValues[1] == "/"
                val attrs = tagMatch.groupValues[2]
                val isSelfClosing = !isClosing && attrs.trimEnd().endsWith("/")
                if (!isSelfClosing) {
                    if (isClosing) {
                        depth -= 1
                        if (depth == 0) {
                            endContentIdx = tagMatch.range.first
                            break
                        }
                    } else {
                        depth += 1
                    }
                }
                cursor = tagMatch.range.last + 1
            }

            if (endContentIdx >= contentStart) {
                results.add(html.substring(contentStart, endContentIdx))
                searchPos = (endContentIdx + 6).coerceAtLeast(contentStart + 1)
            } else {
                searchPos = contentStart
            }
        }
        return results
    }

    private suspend fun queryGeniusLyrics(
        title: String,
        artist: String,
        durationMs: Long
    ): LyricsResult? {
        if (title.isBlank()) return null
        return try {
            val query = if (artist.isNotBlank()) "$title $artist" else title
            val encQuery = URLEncoder.encode(query, "UTF-8")
            val searchBody = withTimeoutOrNull(4500L) {
                httpClient.get("https://genius.com/api/search/song?q=$encQuery") {
                    header("User-Agent", WEB_UA)
                }.bodyAsText()
            } ?: return null

            val root = runCatching { json.parseToJsonElement(searchBody).jsonObject }.getOrNull() ?: return null
            val sections = root["response"]?.jsonObject?.get("sections")?.jsonArray ?: return null
            val hits = sections.firstOrNull()?.jsonObject?.get("hits")?.jsonArray ?: return null
            val pickedResult = hits.mapNotNull { (it as? JsonObject)?.get("result")?.jsonObject }
                .firstOrNull { res ->
                    val resTitle = (res["title"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    if (!matchesTitleStrictly(title, resTitle)) return@firstOrNull false
                    val resArtist = (res["artist_names"] as? JsonPrimitive)?.contentOrNull
                        ?: ((res["primary_artist"] as? JsonObject)?.get("name") as? JsonPrimitive)?.contentOrNull.orEmpty()
                    artist.isBlank() || matchesArtist(artist, resArtist)
                }
                ?: return null

            val songUrl = pickedResult["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (!songUrl.startsWith("https://genius.com/")) return null

            val html = withTimeoutOrNull(5500L) {
                httpClient.get(songUrl) {
                    header("User-Agent", WEB_UA)
                }.bodyAsText()
            } ?: return null

            val blocks = extractGeniusLyricsContainers(html).map { innerHtml ->
                innerHtml
                    .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
                    .replace(Regex("""</(?:div|p)>""", RegexOption.IGNORE_CASE), "\n")
                    .replace(Regex("""<[^>]+>"""), "")
                    .replace("&amp;", "&")
                    .replace("&lt;", "<")
                    .replace("&gt;", ">")
                    .replace("&quot;", "\"")
                    .replace("&#x27;", "'")
                    .replace("&#39;", "'")
                    .replace("&apos;", "'")
                    .replace("&nbsp;", " ")
            }

            val plain = blocks
                .flatMap { it.lines() }
                .map { it.trim() }
                .filter { line ->
                    line.isNotEmpty() && !line.endsWith("Lyrics", ignoreCase = true)
                }
            if (plain.isEmpty()) return null

            LyricsResult(
                found = true,
                provider = "Genius",
                isTimeSynced = false,
                syncedLines = timePlainLines(plain, durationMs),
                plainLines = plain
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun containsDevanagari(text: String): Boolean =
        text.any { it in '\u0900'..'\u097F' }

    private fun containsGurmukhi(text: String): Boolean =
        text.any { it in '\u0A00'..'\u0A7F' }

    private fun hasNonLatinScriptLetter(text: String): Boolean =
        text.any { ch ->
            ch.isLetter() && ch.code !in 0x0041..0x024F && ch.code !in 0x1E00..0x1EFF
        }

    fun romanizeIndicToHinglish(input: String): String {
        if (input.isBlank() || (!containsDevanagari(input) && !containsGurmukhi(input))) {
            return input
        }
        val chars = input.toCharArray()
        val sb = StringBuilder(chars.size * 2)
        var i = 0
        while (i < chars.size) {
            val ch = chars[i]
            val next = chars.getOrNull(i + 1)

            // Consonants + optional nukta (\u093C / \u0A3C)
            if (next == '\u093C' && DEVA_NUKTA_MAP.containsKey(ch)) {
                val base = DEVA_NUKTA_MAP.getValue(ch)
                i += 2
                val after = chars.getOrNull(i)
                if (after == '\u094D') {
                    sb.append(base)
                    i++
                } else if (after != null && DEVA_MATRAS.containsKey(after)) {
                    sb.append(base).append(DEVA_MATRAS.getValue(after))
                    i++
                } else {
                    val atEnd = isIndicWordEnd(after)
                    sb.append(base).append(if (atEnd) "" else "a")
                }
                continue
            }
            if (next == '\u0A3C' && GUR_NUKTA_MAP.containsKey(ch)) {
                val base = GUR_NUKTA_MAP.getValue(ch)
                i += 2
                val after = chars.getOrNull(i)
                if (after == '\u0A4D') {
                    sb.append(base)
                    i++
                } else if (after != null && GUR_MATRAS.containsKey(after)) {
                    sb.append(base).append(GUR_MATRAS.getValue(after))
                    i++
                } else {
                    val atEnd = isIndicWordEnd(after)
                    sb.append(base).append(if (atEnd) "" else "a")
                }
                continue
            }
            if (ch == '\u093C' || ch == '\u0A3C') {
                i++
                continue
            }

            DEVA_INDEP_VOWELS[ch]?.let { v ->
                sb.append(v)
                i++
                continue
            }
            GUR_INDEP_VOWELS[ch]?.let { v ->
                sb.append(v)
                i++
                continue
            }
            DEVA_DIGITS[ch]?.let { d ->
                sb.append(d)
                i++
                continue
            }

            val devaBase = DEVA_CONSONANTS[ch]
            val gurBase = GUR_CONSONANTS[ch]
            if (devaBase != null || gurBase != null) {
                val isDeva = devaBase != null
                val base = devaBase ?: gurBase!!
                i++
                val after = chars.getOrNull(i)
                when {
                    after == '\u094D' || after == '\u0A4D' -> {
                        sb.append(base)
                        i++
                    }
                    after == '\u0A71' -> {
                        sb.append(base)
                        i++
                    }
                    after != null && ((isDeva && DEVA_MATRAS.containsKey(after)) || (!isDeva && GUR_MATRAS.containsKey(after))) -> {
                        val matra = if (isDeva) DEVA_MATRAS.getValue(after) else GUR_MATRAS.getValue(after)
                        sb.append(base).append(matra)
                        i++
                    }
                    else -> {
                        val atEnd = isIndicWordEnd(after)
                        sb.append(base).append(if (atEnd) "" else "a")
                    }
                }
                continue
            }

            if (ch == '\u0902' || ch == '\u0901' || ch == '\u0A02' || ch == '\u0A70') {
                val nextC = chars.getOrNull(i + 1)
                sb.append(if (nextC in LABIAL_CONSONANTS) 'm' else 'n')
                i++
                continue
            }
            if (ch == '\u0903') {
                sb.append('h')
                i++
                continue
            }
            if (ch == '\u0964') {
                sb.append('.')
                i++
                continue
            }
            if (ch == '\u0965') {
                i++
                continue
            }

            sb.append(ch)
            i++
        }
        return sb.toString().replace(Regex("""\s+"""), " ").trim()
    }

    private fun isIndicWordEnd(after: Char?): Boolean {
        if (after == null) return true
        if (after.isWhitespace() || after in ".,!?\u0964\u0965\"'()-") return true
        return !DEVA_CONSONANTS.containsKey(after) &&
            !GUR_CONSONANTS.containsKey(after) &&
            after != '\u0902' &&
            after != '\u0901' &&
            after != '\u0A02' &&
            after != '\u0A70'
    }

    private suspend fun googleGtxBatch(
        lines: List<String>,
        targetLang: String,
        wantRoman: Boolean
    ): List<String>? {
        if (lines.isEmpty()) return emptyList()
        val out = mutableListOf<String>()
        val maxLinesPerChunk = 24
        val maxEncodedPayloadChars = 1400

        val chunks = mutableListOf<List<String>>()
        val currentChunk = mutableListOf<String>()
        var currentPayload = ""
        for (rawLine in lines) {
            val cleaned = rawLine.replace(Regex("""\r?\n"""), " ").trim()
            val candidate = if (currentChunk.isEmpty()) cleaned else "$currentPayload\n$cleaned"
            if (
                currentChunk.isNotEmpty() &&
                (currentChunk.size >= maxLinesPerChunk || URLEncoder.encode(candidate, "UTF-8").length > maxEncodedPayloadChars)
            ) {
                chunks.add(currentChunk.toList())
                currentChunk.clear()
                currentChunk.add(cleaned)
                currentPayload = cleaned
            } else {
                currentChunk.add(cleaned)
                currentPayload = candidate
            }
        }
        if (currentChunk.isNotEmpty()) {
            chunks.add(currentChunk.toList())
        }

        for (chunk in chunks) {
            val payload = chunk.joinToString("\n")
            try {
                val encPayload = URLEncoder.encode(payload, "UTF-8")
                val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$targetLang&dt=t" +
                    (if (wantRoman) "&dt=rm" else "") +
                    "&q=$encPayload"
                val body = withTimeoutOrNull(5500L) {
                    httpClient.get(url) {
                        header("User-Agent", WEB_UA)
                    }.bodyAsText()
                } ?: return null

                val arr = runCatching { json.parseToJsonElement(body).jsonArray }.getOrNull() ?: return null
                val segments = arr.getOrNull(0) as? JsonArray ?: return null

                var combined = ""
                if (wantRoman) {
                    combined = segments.mapNotNull { seg ->
                        (seg as? JsonArray)?.getOrNull(3)?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }
                    }.joinToString("")
                }
                if (combined.isBlank()) {
                    combined = segments.mapNotNull { seg ->
                        (seg as? JsonArray)?.getOrNull(0)?.jsonPrimitive?.contentOrNull
                    }.joinToString("")
                }

                val splitLines = combined.split(Regex("""\r?\n""")).map { it.trim() }
                for (idx in chunk.indices) {
                    out.add(splitLines.getOrNull(idx)?.takeIf { it.isNotBlank() } ?: chunk[idx])
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return null
            }
        }
        return out
    }

    private suspend fun transformLyricsLanguage(
        base: LyricsResult,
        mode: LyricsLanguageMode
    ): LyricsResult {
        if (!base.found || mode == LyricsLanguageMode.ORIGINAL) {
            return base.copy(languageMode = mode)
        }
        val baseTexts = if (base.syncedLines.isNotEmpty()) {
            base.syncedLines.map { it.text }
        } else {
            base.plainLines
        }
        if (baseTexts.isEmpty()) {
            return base.copy(languageMode = LyricsLanguageMode.ORIGINAL)
        }

        val transformed: List<String> = when (mode) {
            LyricsLanguageMode.ORIGINAL -> baseTexts
            LyricsLanguageMode.HINGLISH -> {
                val hasIndic = baseTexts.any { containsDevanagari(it) || containsGurmukhi(it) }
                if (hasIndic) {
                    val gtxRoman = googleGtxBatch(baseTexts, targetLang = "hi", wantRoman = true)
                    if (gtxRoman != null && gtxRoman.any { !containsDevanagari(it) && !containsGurmukhi(it) }) {
                        gtxRoman.mapIndexed { idx, line ->
                            if (containsDevanagari(line) || containsGurmukhi(line)) {
                                romanizeIndicToHinglish(baseTexts[idx])
                            } else {
                                line
                            }
                        }
                    } else {
                        baseTexts.map(::romanizeIndicToHinglish)
                    }
                } else {
                    val hasNonLatin = baseTexts.any(::hasNonLatinScriptLetter)
                    if (hasNonLatin) {
                        val gtxRoman = googleGtxBatch(baseTexts, targetLang = "hi", wantRoman = true)
                            ?: return base.copy(languageMode = LyricsLanguageMode.ORIGINAL)
                        // Reject Devanagari fallback when source had no Indic characters
                        if (gtxRoman.any { containsDevanagari(it) || containsGurmukhi(it) }) {
                            return base.copy(languageMode = LyricsLanguageMode.ORIGINAL)
                        }
                        gtxRoman
                    } else {
                        return base.copy(languageMode = LyricsLanguageMode.ORIGINAL)
                    }
                }
            }
            LyricsLanguageMode.HINDI -> {
                val alreadyHindi = baseTexts.all { containsDevanagari(it) }
                if (alreadyHindi) baseTexts else (googleGtxBatch(baseTexts, targetLang = "hi", wantRoman = false)
                    ?: return base.copy(languageMode = LyricsLanguageMode.ORIGINAL))
            }
            LyricsLanguageMode.ENGLISH -> {
                googleGtxBatch(baseTexts, targetLang = "en", wantRoman = false)
                    ?: return base.copy(languageMode = LyricsLanguageMode.ORIGINAL)
            }
        }

        val outSynced = base.syncedLines.mapIndexed { idx, line ->
            line.copy(text = transformed.getOrElse(idx) { line.text })
        }
        val outPlain = if (base.syncedLines.isNotEmpty()) {
            outSynced.map { it.text }
        } else {
            base.plainLines.mapIndexed { idx, line -> transformed.getOrElse(idx) { line } }
        }

        return base.copy(
            provider = "${base.provider} • ${mode.label}",
            syncedLines = outSynced,
            plainLines = outPlain,
            languageMode = mode
        )
    }

    private val VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")
    private val LABIAL_CONSONANTS = setOf('प', 'फ', 'ब', 'भ', 'म', 'ਪ', 'ਫ', 'ਬ', 'ਭ', 'ਮ')

    private val DEVA_CONSONANTS = mapOf(
        'क' to "k", 'ख' to "kh", 'ग' to "g", 'घ' to "gh", 'ङ' to "ng",
        'च' to "ch", 'छ' to "chh", 'ज' to "j", 'झ' to "jh", 'ञ' to "ny",
        'ट' to "t", 'ठ' to "th", 'ड' to "d", 'ढ' to "dh", 'ण' to "n",
        'त' to "t", 'थ' to "th", 'द' to "d", 'ध' to "dh", 'न' to "n", '\u0929' to "n",
        'प' to "p", 'फ' to "ph", 'ब' to "b", 'भ' to "bh", 'म' to "m",
        'य' to "y", 'र' to "r", '\u0931' to "r", 'ल' to "l", 'ळ' to "l", '\u0934' to "zh",
        'व' to "v", 'श' to "sh", 'ष' to "sh", 'स' to "s", 'ह' to "h",
        '\u0958' to "q", '\u0959' to "kh", '\u095A' to "gh", '\u095B' to "z",
        '\u095C' to "d", '\u095D' to "dh", '\u095E' to "f", '\u095F' to "y"
    )
    private val DEVA_NUKTA_MAP = mapOf(
        'क' to "q", 'ख' to "kh", 'ग' to "gh", 'ज' to "z",
        'ड' to "d", 'ढ' to "dh", 'फ' to "f", 'य' to "y"
    )
    private val DEVA_INDEP_VOWELS = mapOf(
        'अ' to "a", 'आ' to "aa", 'इ' to "i", 'ई' to "ee", 'उ' to "u", 'ऊ' to "oo",
        'ऋ' to "ri", 'ए' to "e", 'ऐ' to "ai", 'ओ' to "o", 'औ' to "au", 'ऑ' to "o", 'ऍ' to "e"
    )
    private val DEVA_MATRAS = mapOf(
        '\u093E' to "aa", '\u093F' to "i", '\u0940' to "ee", '\u0941' to "u", '\u0942' to "oo",
        '\u0943' to "ri", '\u0947' to "e", '\u0948' to "ai", '\u094B' to "o", '\u094C' to "au",
        '\u0949' to "o", '\u0945' to "e"
    )
    private val DEVA_DIGITS = mapOf(
        '०' to "0", '१' to "1", '२' to "2", '३' to "3", '४' to "4",
        '५' to "5", '६' to "6", '७' to "7", '८' to "8", '९' to "9"
    )

    private val GUR_CONSONANTS = mapOf(
        'ਕ' to "k", 'ਖ' to "kh", 'ਗ' to "g", 'ਘ' to "gh", 'ਙ' to "ng",
        'ਚ' to "ch", 'ਛ' to "chh", 'ਜ' to "j", 'ਝ' to "jh", 'ਞ' to "ny",
        'ਟ' to "t", 'ਠ' to "th", 'ਡ' to "d", 'ਢ' to "dh", 'ਣ' to "n",
        'ਤ' to "t", 'ਥ' to "th", 'ਦ' to "d", 'ਧ' to "dh", 'ਨ' to "n",
        'ਪ' to "p", 'ਫ' to "ph", 'ਬ' to "b", 'ਭ' to "bh", 'ਮ' to "m",
        'ਯ' to "y", 'ਰ' to "r", 'ਲ' to "l", '\u0A33' to "l", 'ਵ' to "v",
        '\u0A36' to "sh", 'ਸ' to "s", 'ਹ' to "h",
        '\u0A59' to "kh", '\u0A5A' to "gh", '\u0A5B' to "z", '\u0A5C' to "r", '\u0A5E' to "f"
    )
    private val GUR_NUKTA_MAP = mapOf(
        'ਖ' to "kh", 'ਗ' to "gh", 'ਜ' to "z", 'ਫ' to "f", 'ਲ' to "l", 'ਸ' to "sh"
    )
    private val GUR_INDEP_VOWELS = mapOf(
        'ਅ' to "a", 'ਆ' to "aa", 'ਇ' to "i", 'ਈ' to "ee", 'ਉ' to "u", 'ਊ' to "oo",
        'ਏ' to "e", 'ਐ' to "ai", 'ਓ' to "o", 'ਔ' to "au"
    )
    private val GUR_MATRAS = mapOf(
        '\u0A3E' to "aa", '\u0A3F' to "i", '\u0A40' to "ee", '\u0A41' to "u", '\u0A42' to "oo",
        '\u0A47' to "e", '\u0A48' to "ai", '\u0A4B' to "o", '\u0A4C' to "au"
    )

    private const val USER_AGENT = "FM-Music/1.0 (+https://github.com/AmRohanOnly/FM-Music-)"
    private const val WEB_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
}
