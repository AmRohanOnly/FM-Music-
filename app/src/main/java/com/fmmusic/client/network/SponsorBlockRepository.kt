package com.fmmusic.client.network

import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.net.URLEncoder

data class SponsorSkipSegment(
    val startMs: Long,
    val endMs: Long,
    val category: String
)

object SponsorBlockRepository {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val videoIdRegex = Regex("^[A-Za-z0-9_-]{11}$")
    private val cache = BoundedMemoryCache<String, List<SponsorSkipSegment>>(maxEntries = 120, ttlMs = 30 * 60_000L)

    internal fun parseSegmentsJson(rawJson: String): List<SponsorSkipSegment> {
        val trimmed = rawJson.trim()
        if (!trimmed.startsWith("[")) return emptyList()
        val arr = runCatching { json.parseToJsonElement(trimmed) as? JsonArray }.getOrNull() ?: return emptyList()
        return buildList {
            for (el in arr) {
                val obj = el as? JsonObject ?: continue
                val seg = obj["segment"] as? JsonArray ?: continue
                if (seg.size < 2) continue
                val startSec = (seg[0] as? JsonPrimitive)?.doubleOrNull ?: continue
                val endSec = (seg[1] as? JsonPrimitive)?.doubleOrNull ?: continue
                if (!startSec.isFinite() || !endSec.isFinite() || endSec - startSec < 1.5) continue
                val cat = (obj["category"] as? JsonPrimitive)?.contentOrNull.orEmpty().ifBlank { "music_offtopic" }
                add(
                    SponsorSkipSegment(
                        startMs = (startSec * 1000.0).toLong().coerceAtLeast(0L),
                        endMs = (endSec * 1000.0).toLong().coerceAtLeast(0L),
                        category = cat
                    )
                )
            }
        }.sortedBy { it.startMs }
    }

    internal fun findSkipTargetMs(
        segments: List<SponsorSkipSegment>,
        currentPosMs: Long,
        durationMs: Long = 0L
    ): Long? {
        for (seg in segments) {
            if (currentPosMs in seg.startMs until (seg.endMs - 500L)) {
                return if (durationMs > 10_000L && seg.endMs >= durationMs - 1_000L) {
                    (durationMs - 250L).coerceAtLeast(seg.startMs)
                } else {
                    seg.endMs
                }
            }
        }
        return null
    }

    suspend fun fetchSkipSegments(videoId: String): List<SponsorSkipSegment> = withContext(Dispatchers.IO) {
        val cleanId = videoId.trim()
        if (!videoIdRegex.matches(cleanId)) return@withContext emptyList()
        cache[cleanId]?.let { return@withContext it }

        val categories = URLEncoder.encode("""["music_offtopic","intro","outro"]""", "UTF-8")
        val url = "https://sponsor.ajay.app/api/skipSegments?videoID=${URLEncoder.encode(cleanId, "UTF-8")}&categories=$categories"
        val result = try {
            withTimeoutOrNull(3500L) {
                val resp = SharedNetworkClient.httpClient.get(url)
                when (resp.status) {
                    HttpStatusCode.OK -> {
                        val body = resp.bodyAsText().trim()
                        if (body.startsWith("[")) {
                            parseSegmentsJson(body) to true
                        } else {
                            emptyList<SponsorSkipSegment>() to false
                        }
                    }
                    HttpStatusCode.NotFound -> emptyList<SponsorSkipSegment>() to true
                    else -> emptyList<SponsorSkipSegment>() to false
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return@withContext emptyList()

        val (parsed, shouldCache) = result
        if (shouldCache) {
            cache[cleanId] = parsed
        }
        parsed
    }
}
