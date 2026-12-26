package com.fmmusic.client.network

import com.fmmusic.client.model.MusicTrack
import com.fmmusic.client.model.RadioTunerMode
import com.fmmusic.client.model.SearchMode
import com.fmmusic.client.model.SpotifySuggestionsResult
import com.fmmusic.client.model.UserPlaylist
import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.cipher.YouTubeCipherService
import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.InnerTubeExtractor
import com.metrolist.innertubex.extraction.YtConfigParserImpl
import com.metrolist.innertubex.models.YouTubeClient
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject

data class VisitorSessionState(
    val isInitialized: Boolean = false,
    val visitorData: String? = null,
    val clientName: String = "WEB_REMIX",
    val clientVersion: String = "1.20260707.12.00",
    val isPublicBrowsingActive: Boolean = false,
    val lastSessionStartTimestamp: Long = 0L,
    val statusMessage: String = "Uninitialized"
)

data class PlayerStreamInfo(
    val videoId: String,
    val streamUrl: String,
    val mimeType: String = "audio/mp4",
    val bitrate: Int = 128000,
    val itag: Int? = null,
    val contentLength: Long = 0L,
    val expiresInSeconds: Long = 21600L,
    val source: String = "InnerTube Player Endpoint",
    val isSigned: Boolean = true,
    val headers: Map<String, String> = emptyMap(),
    val extractedAtMs: Long = System.currentTimeMillis(),
    val loudnessDb: Double? = null
) {
    val formatDescription: String
        get() = "$source • ${bitrate / 1000}kbps ${mimeType.substringBefore(';')}"

    val isExpired: Boolean
        get() = (System.currentTimeMillis() - extractedAtMs) >= ((expiresInSeconds - 120).coerceAtLeast(60) * 1000L)
}

data class BrowseCardItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val browseId: String,
    val thumbnailUrl: String
)

data class ArtistDetailResult(
    val name: String,
    val browseId: String,
    val description: String = "",
    val subscriberCount: String = "",
    val thumbnailUrl: String = "",
    val topSongs: List<MusicTrack> = emptyList(),
    val albums: List<BrowseCardItem> = emptyList(),
    val singles: List<BrowseCardItem> = emptyList()
)

data class AlbumDetailResult(
    val title: String,
    val artist: String,
    val browseId: String,
    val year: String = "",
    val subtitle: String = "",
    val description: String = "",
    val thumbnailUrl: String = "",
    val tracks: List<MusicTrack> = emptyList()
)

data class LanPeerDevice(
    val deviceName: String,
    val url: String
)

data class HandoffPullResult(
    val track: MusicTrack?,
    val queue: List<MusicTrack>,
    val positionSec: Int,
    val deviceName: String,
    val playlists: List<UserPlaylist>
)

class InnerTubeClientService(private val scope: CoroutineScope) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val httpClient: HttpClient = SharedNetworkClient.createJsonHttpClient(json)

    val innerTube = InnerTube(httpClient)

    private val cipherService by lazy {
        YouTubeCipherService(httpClient)
    }

    private val configParser by lazy {
        YtConfigParserImpl(httpClient, innerTube, cipherService = cipherService)
    }

    private val innerTubeExtractor by lazy {
        InnerTubeExtractor(
            configParser = configParser,
            cipherService = cipherService,
            innerTube = innerTube
        )
    }

    private val mutableSessionState = MutableStateFlow(VisitorSessionState())
    val sessionState = mutableSessionState.asStateFlow()

    private val mutableVisitorData = MutableStateFlow<String?>(null)
    val visitorData = mutableVisitorData.asStateFlow()

    @Volatile
    private var hasVerifiedVisitorData = false

    @Volatile
    private var visitorDataFetchedAtMs = 0L

    @Volatile
    private var visitorFetchJob: Job? = null

    private val streamCache = BoundedMemoryCache<String, PlayerStreamInfo>(maxEntries = 120)
    private val suggestionsCache = BoundedMemoryCache<String, List<MusicTrack>>(
        maxEntries = 80,
        ttlMs = 20 * 60_000L
    )
    private val searchAutocompleteCache = BoundedMemoryCache<String, List<String>>(
        maxEntries = 100,
        ttlMs = 10 * 60_000L
    )
    private val artistDetailCache = BoundedMemoryCache<String, ArtistDetailResult>(
        maxEntries = 40,
        ttlMs = 20 * 60_000L
    )
    private val albumDetailCache = BoundedMemoryCache<String, AlbumDetailResult>(
        maxEntries = 40,
        ttlMs = 20 * 60_000L
    )
    private val regionalChartsCache = BoundedMemoryCache<String, List<MusicTrack>>(
        maxEntries = 8,
        ttlMs = 20 * 60_000L
    )

    init {
        initializeVisitorSession()
    }

    fun initializeVisitorSession() {
        startVisitorSession()
    }

    fun startVisitorSession(): VisitorSessionState {
        val displayToken = mutableVisitorData.value
            ?.takeIf { it.isNotBlank() }
            ?: ("Cgt" + UUID.randomUUID().toString().replace("-", "").take(11).uppercase())
        hasVerifiedVisitorData = false
        visitorDataFetchedAtMs = 0L
        runCatching {
            mutableVisitorData.value = null
            innerTube.visitorData = null
        }

        val newState = VisitorSessionState(
            isInitialized = true,
            visitorData = displayToken,
            clientName = "WEB_REMIX",
            clientVersion = "1.20260707.12.00",
            isPublicBrowsingActive = true,
            lastSessionStartTimestamp = System.currentTimeMillis(),
            statusMessage = "Visitor session active for public browsing"
        )
        mutableSessionState.value = newState

        visitorFetchJob?.cancel()
        visitorFetchJob = scope.launch(Dispatchers.IO) {
            fetchAndStoreFreshVisitorData(newState)
        }

        return newState
    }

    private suspend fun fetchVisitorIdFromApi(): String? {
        return runCatching {
            val payload = buildJsonObject {
                put("context", buildJsonObject {
                    put("client", buildJsonObject {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", "1.20260707.12.00")
                        put("hl", "en")
                        put("gl", "US")
                    })
                })
            }.toString()
            val text = withTimeoutOrNull(4000L) {
                httpClient.post("https://music.youtube.com/youtubei/v1/visitor_id?prettyPrint=false") {
                    contentType(ContentType.Application.Json)
                    header("User-Agent", YouTubeClient.USER_AGENT_WEB)
                    header("X-YouTube-Client-Name", "67")
                    header("X-YouTube-Client-Version", "1.20260707.12.00")
                    header("Origin", "https://music.youtube.com")
                    setBody(payload)
                }.bodyAsText()
            }.orEmpty().trim()
            if (!text.startsWith("{")) return null
            val root = json.parseToJsonElement(text).jsonObject
            root["responseContext"]?.jsonObject?.get("visitorData")?.jsonPrimitive?.contentOrNull
                ?.trim()?.takeIf { it.isNotBlank() }
        }.onFailure { if (it is CancellationException) throw it }.getOrNull()
    }

    private suspend fun fetchAndStoreFreshVisitorData(baseState: VisitorSessionState? = null): String? {
        val directToken = fetchVisitorIdFromApi()
        val libToken = if (directToken.isNullOrBlank()) {
            withTimeoutOrNull(4500L) {
                runCatching { innerTube.fetchFreshVisitorData() }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrNull()
            }?.trim()?.takeIf { it.isNotBlank() }
        } else {
            null
        }
        val freshToken = directToken ?: libToken
        if (!freshToken.isNullOrBlank()) {
            hasVerifiedVisitorData = true
            visitorDataFetchedAtMs = System.currentTimeMillis()
            mutableVisitorData.value = freshToken
            innerTube.visitorData = freshToken
            mutableSessionState.value = (baseState ?: mutableSessionState.value).copy(
                visitorData = freshToken,
                statusMessage = "Visitor session verified and active"
            )
            return freshToken
        }
        return null
    }

    private suspend fun ensureRealVisitorData(): String? {
        val current = mutableVisitorData.value
        val ageMs = System.currentTimeMillis() - visitorDataFetchedAtMs
        if (hasVerifiedVisitorData && !current.isNullOrBlank() && ageMs in 0L until VISITOR_DATA_TTL_MS) {
            return current
        }

        withTimeoutOrNull(3000L) {
            visitorFetchJob?.join()
        }

        val afterJoin = mutableVisitorData.value
        val afterJoinAge = System.currentTimeMillis() - visitorDataFetchedAtMs
        if (hasVerifiedVisitorData && !afterJoin.isNullOrBlank() && afterJoinAge in 0L until VISITOR_DATA_TTL_MS) {
            return afterJoin
        }

        return fetchAndStoreFreshVisitorData() ?: if (hasVerifiedVisitorData) mutableVisitorData.value else null
    }

    suspend fun searchTracks(
        query: String,
        mode: SearchMode = SearchMode.SONGS
    ): List<MusicTrack> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@withContext emptyList()

        if (mode == SearchMode.SONGS) {
            try {
                val filteredRaw = postWebRemix("search", timeoutMs = 10_000L) {
                    put("query", trimmed)
                    put("params", SONGS_SEARCH_PARAMS)
                }
                if (!filteredRaw.isNullOrBlank()) {
                    val parsedTracks = parseInnerTubeSearchResponse(filteredRaw)
                    val songsOnly = filterTracksForSearchMode(parsedTracks, SearchMode.SONGS)
                    if (songsOnly.isNotEmpty()) {
                        return@withContext songsOnly
                    }
                    if (parsedTracks.isNotEmpty()) {
                        return@withContext filterTracksForSearchMode(parsedTracks, SearchMode.YOUTUBE)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Fall through to standard WEB_REMIX search with strict song filtering
            }

            try {
                val response = withTimeoutOrNull(10_000L) {
                    innerTube.search(
                        client = YouTubeClient.WEB_REMIX,
                        query = trimmed
                    )
                }
                if (response != null) {
                    val parsedTracks = parseInnerTubeSearchResponse(response.bodyAsText())
                    val songsOnly = filterTracksForSearchMode(parsedTracks, SearchMode.SONGS)
                    if (songsOnly.isNotEmpty()) {
                        return@withContext songsOnly
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Fall through gracefully
            }
            return@withContext emptyList()
        }

        // SearchMode.YOUTUBE: search broadly across all YouTube videos (live, covers, remixes, full videos)
        val combined = mutableListOf<MusicTrack>()
        try {
            val payload = buildJsonObject {
                put("context", buildJsonObject {
                    put("client", buildJsonObject {
                        put("clientName", "WEB")
                        put("clientVersion", "2.20250601.00.00")
                        put("hl", "en")
                        put("gl", "US")
                    })
                })
                put("query", trimmed)
            }.toString()
            val ytWebRaw = withTimeoutOrNull(10_000L) {
                httpClient.post("https://www.youtube.com/youtubei/v1/search?prettyPrint=false") {
                    contentType(ContentType.Application.Json)
                    header("User-Agent", YouTubeClient.USER_AGENT_WEB)
                    header("Origin", "https://www.youtube.com")
                    header("Referer", "https://www.youtube.com/")
                    setBody(payload)
                }.bodyAsText()
            }
            if (!ytWebRaw.isNullOrBlank()) {
                combined.addAll(parseYouTubeVideoSearchResponse(ytWebRaw))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Fall through to unfiltered WEB_REMIX search
        }

        if (combined.size < 10) {
            try {
                val response = withTimeoutOrNull(10_000L) {
                    innerTube.search(
                        client = YouTubeClient.WEB_REMIX,
                        query = trimmed
                    )
                }
                if (response != null) {
                    combined.addAll(parseInnerTubeSearchResponse(response.bodyAsText()))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Fall through gracefully
            }
        }

        return@withContext filterTracksForSearchMode(combined, SearchMode.YOUTUBE)
    }

    @Volatile
    private var cachedHomeDiscoveryTracks: List<MusicTrack> = emptyList()

    /**
     * Fetches fresh live music tracks from InnerTube so first-run Home & Trending screens
     * populate dynamically instead of showing baked-in default songs.
     */
    suspend fun fetchHomeDiscoveryTracks(forceRefresh: Boolean = false): List<MusicTrack> = withContext(Dispatchers.IO) {
        val existingSnapshot = cachedHomeDiscoveryTracks
        if (!forceRefresh && existingSnapshot.isNotEmpty()) {
            return@withContext existingSnapshot
        }
        val combined = mutableListOf<MusicTrack>()
        val queries = listOf("trending music hits", "popular new songs")
        for (q in queries) {
            val found = runCatching { searchTracks(q) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrDefault(emptyList())
            if (found.isNotEmpty()) {
                combined.addAll(found)
                if (combined.size >= 14) break
            }
        }
        val distinct = combined
            .filter { it.youtubeId.isNotBlank() && it.title.isNotBlank() && !isLikelyJunkTrack(it) }
            .distinctBy { it.youtubeId }
            .toList()
        if (distinct.isNotEmpty()) {
            cachedHomeDiscoveryTracks = distinct
        }
        return@withContext distinct
    }

    /**
     * Fetches YouTube Music "Up Next / Radio" suggestions for a seed track via InnerTube `/next`
     * with `playlistId = RDAMVM<videoId>`, deduplicated, junk-filtered, and artist-diversified.
     */
    suspend fun fetchUpNextSuggestions(
        videoId: String,
        seedTrack: MusicTrack? = null,
        tunerMode: RadioTunerMode = RadioTunerMode.ALL,
        excludedIds: Set<String> = emptySet()
    ): List<MusicTrack> = withContext(Dispatchers.IO) {
        val cleanId = videoId.trim()
        val effectiveExcluded = buildSet {
            addAll(excludedIds)
            if (cleanId.isNotBlank()) add(cleanId)
            seedTrack?.id?.takeIf { it.isNotBlank() }?.let { add(it) }
            seedTrack?.youtubeId?.takeIf { it.isNotBlank() }?.let { add(it) }
        }
        if (cleanId.isBlank()) {
            return@withContext deduplicateAndDiversifySuggestions(
                candidates = buildCatalogSuggestions(seedTrack),
                seedTrack = seedTrack,
                excludedIds = effectiveExcluded,
                maxResults = 16
            )
        }
        val cacheKey = "${cleanId}::${tunerMode.id}"
        suggestionsCache[cacheKey]?.let { cached ->
            if (cached.isNotEmpty()) {
                val filteredCached = deduplicateAndDiversifySuggestions(
                    candidates = cached,
                    seedTrack = seedTrack,
                    excludedIds = effectiveExcluded,
                    maxResults = 20,
                    excludeSeedArtist = tunerMode == RadioTunerMode.DISCOVER
                )
                if (filteredCached.isNotEmpty()) {
                    return@withContext filteredCached
                }
            }
        }

        if (tunerMode == RadioTunerMode.CHILL || tunerMode == RadioTunerMode.UPBEAT || tunerMode == RadioTunerMode.DEEP_CUTS) {
            val tunerQuery = buildTunerQuery(seedTrack, tunerMode)
            if (tunerQuery.isNotBlank()) {
                val tuned = runCatching { searchTracks(tunerQuery, SearchMode.SONGS) }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrDefault(emptyList())
                val optimized = deduplicateAndDiversifySuggestions(
                    candidates = tuned,
                    seedTrack = seedTrack,
                    excludedIds = effectiveExcluded,
                    maxResults = 16,
                    excludeSeedArtist = false
                )
                if (optimized.isNotEmpty()) {
                    suggestionsCache[cacheKey] = optimized
                    return@withContext optimized
                }
            }
        }

        val visitorToken = ensureRealVisitorData()
        val radioPlaylistId = "RDAMVM$cleanId"

        try {
            val payload = buildJsonObject {
                put("context", buildJsonObject {
                    put("client", buildJsonObject {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", "1.20260707.12.00")
                        put("hl", "en")
                        put("gl", "US")
                        if (!visitorToken.isNullOrBlank()) {
                            put("visitorData", visitorToken)
                        }
                    })
                })
                put("videoId", cleanId)
                put("playlistId", radioPlaylistId)
                put("isAudioOnly", true)
                put("enablePersistentPlaylistPanel", true)
            }.toString()

            val responseText = withTimeoutOrNull(12_000L) {
                httpClient.post("https://music.youtube.com/youtubei/v1/next?prettyPrint=false") {
                    contentType(ContentType.Application.Json)
                    header("User-Agent", YouTubeClient.USER_AGENT_WEB)
                    header("X-YouTube-Client-Name", "67")
                    header("X-YouTube-Client-Version", "1.20260707.12.00")
                    header("Origin", "https://music.youtube.com")
                    header("Referer", "https://music.youtube.com/")
                    if (!visitorToken.isNullOrBlank()) {
                        header("X-Goog-Visitor-Id", visitorToken)
                    }
                    setBody(payload)
                }.bodyAsText()
            }

            if (!responseText.isNullOrBlank()) {
                val parsed = parseUpNextRadioResponse(responseText, excludeVideoId = cleanId)
                val optimized = deduplicateAndDiversifySuggestions(
                    candidates = parsed,
                    seedTrack = seedTrack,
                    excludedIds = effectiveExcluded,
                    maxResults = 20,
                    excludeSeedArtist = tunerMode == RadioTunerMode.DISCOVER
                )
                if (optimized.isNotEmpty()) {
                    suggestionsCache[cacheKey] = optimized
                    return@withContext optimized
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {}

        // Also try innertubex built-in next() endpoint if direct POST returned empty
        try {
            val resp = withTimeoutOrNull(10_000L) {
                innerTube.next(
                    client = YouTubeClient.WEB_REMIX,
                    videoId = cleanId,
                    playlistId = radioPlaylistId
                )
            }
            if (resp != null) {
                val parsed = parseUpNextRadioResponse(resp.bodyAsText(), excludeVideoId = cleanId)
                val optimized = deduplicateAndDiversifySuggestions(
                    candidates = parsed,
                    seedTrack = seedTrack,
                    excludedIds = effectiveExcluded,
                    maxResults = 20,
                    excludeSeedArtist = tunerMode == RadioTunerMode.DISCOVER
                )
                if (optimized.isNotEmpty()) {
                    suggestionsCache[cacheKey] = optimized
                    return@withContext optimized
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {}

        val cachedPool = deduplicateAndDiversifySuggestions(
            candidates = buildCatalogSuggestions(seedTrack, excludeId = cleanId),
            seedTrack = seedTrack,
            excludedIds = effectiveExcluded,
            maxResults = 16
        )
        if (cachedPool.isNotEmpty()) {
            return@withContext cachedPool
        }

        val fallbackQuery = seedTrack?.artist?.takeIf { it.isNotBlank() }
            ?: seedTrack?.title?.takeIf { it.isNotBlank() }
            ?: "trending music hits"
        val searched = runCatching { searchTracks(fallbackQuery, SearchMode.SONGS) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrDefault(emptyList())
        return@withContext deduplicateAndDiversifySuggestions(
            candidates = searched,
            seedTrack = seedTrack,
            excludedIds = effectiveExcluded,
            maxResults = 12,
            excludeSeedArtist = tunerMode == RadioTunerMode.DISCOVER
        )
    }

    /**
     * Optional Spotify suggestions relay via the FM Music Cloudflare Worker endpoint.
     * Gracefully returns empty/unavailable when Spotify credentials are not configured on the worker
     * and never labels non-Spotify fallback tracks as "Spotify".
     */
    suspend fun fetchSpotifySuggestions(
        videoId: String = "",
        seedTrack: MusicTrack? = null,
        limit: Int = 12
    ): SpotifySuggestionsResult = withContext(Dispatchers.IO) {
        val cleanId = videoId.ifBlank { seedTrack?.youtubeId.orEmpty() }.trim()
        val safeLimit = limit.coerceIn(1, 25)
        val params = buildList {
            add("source=spotify")
            add("limit=$safeLimit")
            if (cleanId.isNotBlank()) add("videoId=${URLEncoder.encode(cleanId, "UTF-8")}")
            seedTrack?.title?.trim()?.takeIf { it.isNotBlank() }?.let {
                add("title=${URLEncoder.encode(it, "UTF-8")}")
            }
            seedTrack?.artist?.trim()?.takeIf { it.isNotBlank() }?.let {
                add("artist=${URLEncoder.encode(it, "UTF-8")}")
            }
        }.joinToString("&")

        val url = "$WORKER_API_BASE/api/suggestions?$params"
        return@withContext runCatching {
            val raw = withTimeoutOrNull(5_000L) {
                httpClient.get(url) {
                    header("User-Agent", YouTubeClient.USER_AGENT_WEB)
                    header("Accept", "application/json")
                }.bodyAsText()
            }?.trim().orEmpty()
            if (raw.isBlank()) {
                return@runCatching SpotifySuggestionsResult(
                    tracks = emptyList(),
                    spotifyConfigured = false,
                    isGenuineSpotify = false,
                    source = "unavailable",
                    message = "Spotify suggestions unavailable right now."
                )
            }
            val parsed = parseSpotifySuggestionsResponse(raw)
            val diversified = deduplicateAndDiversifySuggestions(
                candidates = parsed.tracks,
                seedTrack = seedTrack,
                excludedIds = setOfNotNull(cleanId.takeIf { it.isNotBlank() }),
                maxResults = safeLimit
            )
            parsed.copy(tracks = diversified)
        }.onFailure { if (it is CancellationException) throw it }.getOrElse {
            SpotifySuggestionsResult(
                tracks = emptyList(),
                spotifyConfigured = false,
                isGenuineSpotify = false,
                source = "unavailable",
                message = "Spotify suggestions unavailable right now."
            )
        }
    }

    /**
     * Builds an extended Radio station list of tracks closely related to [seedTrack]
     * using YouTube Music /next radio combined with artist/vibe similarity queries.
     */
    private fun buildTunerQuery(seedTrack: MusicTrack?, tunerMode: RadioTunerMode): String {
        val cleanArtist = seedTrack?.artist?.substringBefore(',')?.substringBefore("ft.")?.trim().orEmpty()
        return when (tunerMode) {
            RadioTunerMode.ALL -> ""
            RadioTunerMode.FAMILIAR -> if (cleanArtist.isNotBlank()) "$cleanArtist best songs top hits" else ""
            RadioTunerMode.DISCOVER -> if (cleanArtist.isNotBlank()) "artists similar to $cleanArtist songs" else "indie new discovery music"
            RadioTunerMode.DEEP_CUTS -> if (cleanArtist.isNotBlank()) "$cleanArtist unplugged acoustic b-side live" else "unplugged acoustic gems"
            RadioTunerMode.CHILL -> if (cleanArtist.isNotBlank()) "$cleanArtist chill lofi acoustic mix" else "chill lofi acoustic mix"
            RadioTunerMode.UPBEAT -> if (cleanArtist.isNotBlank()) "$cleanArtist upbeat dance party remix" else "upbeat dance energy hits"
        }
    }

    suspend fun fetchRadioTracks(
        seedTrack: MusicTrack,
        tunerMode: RadioTunerMode = RadioTunerMode.ALL,
        excludedIds: Set<String> = emptySet()
    ): List<MusicTrack> = withContext(Dispatchers.IO) {
        val vid = seedTrack.youtubeId.ifBlank { seedTrack.id }.trim()
        val effectiveExcluded = buildSet {
            addAll(excludedIds)
            if (vid.isNotBlank()) add(vid)
            if (seedTrack.id.isNotBlank()) add(seedTrack.id)
        }
        val combined = mutableListOf<MusicTrack>()

        if (vid.matches(Regex("[a-zA-Z0-9_-]{11}"))) {
            suggestionsCache.remove("${vid}::${tunerMode.id}")
            combined.addAll(
                runCatching {
                    fetchUpNextSuggestions(vid, seedTrack, tunerMode, effectiveExcluded)
                }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyList())
            )
        }

        if (combined.size < 14 || tunerMode != RadioTunerMode.ALL) {
            val cleanArtist = seedTrack.artist
                .substringBefore(',')
                .substringBefore("ft.")
                .substringBefore("feat.")
                .trim()
            val tunerQ = buildTunerQuery(seedTrack, tunerMode)
            val vibe = seedTrack.vibe.takeIf { it.isNotBlank() && !it.equals("Top hits", ignoreCase = true) }
            val extraQueries = buildList {
                if (tunerQ.isNotBlank()) add(tunerQ)
                if (cleanArtist.isNotBlank() && !cleanArtist.equals("Local Device", ignoreCase = true)) {
                    add("$cleanArtist hits songs")
                }
                if (!vibe.isNullOrBlank()) {
                    add("$vibe songs mix")
                }
                if (seedTrack.title.isNotBlank()) {
                    add("${seedTrack.title} similar songs")
                }
            }.distinct()

            for (q in extraQueries) {
                val found = runCatching { searchTracks(q, SearchMode.SONGS) }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrDefault(emptyList())
                combined.addAll(found)
                if (combined.size >= 28) break
            }
        }

        val optimized = deduplicateAndDiversifySuggestions(
            candidates = combined,
            seedTrack = seedTrack,
            excludedIds = effectiveExcluded,
            maxResults = 25,
            maxConsecutiveSameArtist = 1,
            maxPerArtist = 3,
            excludeSeedArtist = tunerMode == RadioTunerMode.DISCOVER
        )
        if (optimized.isNotEmpty()) {
            optimized
        } else {
            deduplicateAndDiversifySuggestions(
                candidates = combined,
                seedTrack = seedTrack,
                excludedIds = effectiveExcluded,
                maxResults = 25,
                maxConsecutiveSameArtist = 1,
                maxPerArtist = 3,
                excludeSeedArtist = false
            )
        }
    }

    private fun buildCatalogSuggestions(
        seedTrack: MusicTrack?,
        excludeId: String? = null
    ): List<MusicTrack> {
        val seedVid = seedTrack?.youtubeId?.ifBlank { seedTrack.id }
        val livePool = (cachedHomeDiscoveryTracks + emptyList())
            .filter { candidate ->
                val candVid = candidate.youtubeId.ifBlank { candidate.id }
                candidate.id != seedTrack?.id && candVid != seedVid && candVid != excludeId
            }
        return livePool.take(12)
    }

    internal fun parseUpNextRadioResponse(rawJson: String, excludeVideoId: String): List<MusicTrack> {
        val rawTracks = mutableListOf<MusicTrack>()
        try {
            val root = json.parseToJsonElement(rawJson).jsonObject
            findPlaylistPanelVideoRenderers(root, rawTracks)
        } catch (_: Exception) {}

        return deduplicateAndDiversifySuggestions(
            candidates = rawTracks,
            excludedIds = setOf(excludeVideoId),
            maxResults = 25
        )
    }

    private fun findPlaylistPanelVideoRenderers(
        element: JsonElement,
        resultList: MutableList<MusicTrack>
    ) {
        when (element) {
            is JsonObject -> {
                val panelRenderer = element["playlistPanelVideoRenderer"]?.jsonObject
                if (panelRenderer != null) {
                    mapPanelRendererToTrack(panelRenderer)?.let { resultList.add(it) }
                } else {
                    for ((_, value) in element) {
                        findPlaylistPanelVideoRenderers(value, resultList)
                    }
                }
            }
            is JsonArray -> {
                for (item in element) {
                    findPlaylistPanelVideoRenderers(item, resultList)
                }
            }
            else -> {}
        }
    }

    private fun mapPanelRendererToTrack(renderer: JsonObject): MusicTrack? {
        try {
            val videoId = renderer["videoId"]?.jsonPrimitive?.contentOrNull?.trim()
                ?.takeIf { it.isNotBlank() } ?: return null

            val title = renderer["title"]?.jsonObject
                ?.get("runs")?.jsonArray?.getOrNull(0)
                ?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull
                ?.trim()?.takeIf { it.isNotBlank() } ?: return null

            val bylineRuns = (renderer["longBylineText"] ?: renderer["shortBylineText"])
                ?.jsonObject?.get("runs")?.jsonArray

            val cleanBylineSegments = extractCleanMetadataSegments(bylineRuns)
            val artist = cleanBylineSegments.firstOrNull()
                ?: bylineRuns?.getOrNull(0)
                    ?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull
                    ?.trim()?.takeIf { it.isNotBlank() }
                ?: "YouTube Music"

            val album = cleanBylineSegments.getOrNull(1)
                ?.takeIf { it.isNotBlank() && !it.matches(Regex("^\\d{4}$")) }
                ?: "Up Next Radio"

            val lengthTextObj = renderer["lengthText"]?.jsonObject
            val durationText = lengthTextObj
                ?.get("runs")?.jsonArray
                ?.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
                ?.joinToString("")
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: lengthTextObj?.get("simpleText")?.jsonPrimitive?.contentOrNull?.trim()
            val durationSeconds = parseDurationToSeconds(durationText)

            val thumbnails = renderer["thumbnail"]?.jsonObject
                ?.get("thumbnails")?.jsonArray
            val rawThumb = thumbnails?.lastOrNull()
                ?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull

            return MusicTrack(
                id = videoId,
                title = title,
                artist = artist,
                album = album,
                durationSeconds = durationSeconds,
                vibe = "Up Next",
                youtubeId = videoId,
                streamUrl = "",
                thumbnailUrl = normalizeThumbnailUrl(rawThumb, videoId)
            )
        } catch (_: Exception) {
            return null
        }
    }

    private fun parseInnerTubeSearchResponse(rawJson: String): List<MusicTrack> {
        val tracks = mutableListOf<MusicTrack>()
        try {
            val root = json.parseToJsonElement(rawJson).jsonObject
            findMusicResponsiveListItemRenderers(root, tracks)
        } catch (_: Exception) {}
        return tracks
    }

    private fun findMusicResponsiveListItemRenderers(
        element: JsonElement,
        resultList: MutableList<MusicTrack>
    ) {
        when (element) {
            is JsonObject -> {
                if (element.containsKey("musicResponsiveListItemRenderer")) {
                    val renderer = element["musicResponsiveListItemRenderer"]?.jsonObject
                    if (renderer != null) {
                        val track = mapRendererToTrack(renderer)
                        if (track != null) {
                            resultList.add(track)
                        }
                    }
                } else {
                    for ((_, value) in element) {
                        findMusicResponsiveListItemRenderers(value, resultList)
                    }
                }
            }
            is JsonArray -> {
                for (item in element) {
                    findMusicResponsiveListItemRenderers(item, resultList)
                }
            }
            else -> {}
        }
    }

    private fun normalizeThumbnailUrl(rawUrl: String?, videoId: String): String {
        val cleaned = rawUrl?.trim().orEmpty()
        val withHttps = when {
            cleaned.startsWith("//") -> "https:$cleaned"
            cleaned.startsWith("http://") -> "https://" + cleaned.removePrefix("http://")
            else -> cleaned
        }.replace(Regex("=w\\d+-h\\d+[^\"&\\s]*"), "=w544-h544-l90-rj")

        return if (withHttps.startsWith("https://")) {
            withHttps
        } else {
            "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        }
    }

    private fun mapRendererToTrack(renderer: JsonObject): MusicTrack? {
        try {
            val playNav = renderer["overlay"]
                ?.jsonObject?.get("musicItemThumbnailOverlayRenderer")
                ?.jsonObject?.get("content")
                ?.jsonObject?.get("musicPlayButtonRenderer")
                ?.jsonObject?.get("playNavigationEndpoint")
                ?.jsonObject?.get("watchEndpoint")
                ?.jsonObject?.get("videoId")
                ?.jsonPrimitive?.contentOrNull

            val navVideoId = renderer["navigationEndpoint"]
                ?.jsonObject?.get("watchEndpoint")
                ?.jsonObject?.get("videoId")
                ?.jsonPrimitive?.contentOrNull

            val videoId = playNav ?: navVideoId ?: return null

            val flexColumns = renderer["flexColumns"]?.jsonArray ?: return null
            if (flexColumns.isEmpty()) return null

            val title = flexColumns.getOrNull(0)
                ?.jsonObject?.get("musicResponsiveListItemFlexColumnRenderer")
                ?.jsonObject?.get("text")
                ?.jsonObject?.get("runs")
                ?.jsonArray?.getOrNull(0)
                ?.jsonObject?.get("text")
                ?.jsonPrimitive?.contentOrNull ?: "Unknown Track"

            val artistRuns = flexColumns.getOrNull(1)
                ?.jsonObject?.get("musicResponsiveListItemFlexColumnRenderer")
                ?.jsonObject?.get("text")
                ?.jsonObject?.get("runs")
                ?.jsonArray

            val cleanSegments = extractCleanMetadataSegments(artistRuns)
            val artist = cleanSegments.firstOrNull() ?: "FM Music Artist"
            val album = cleanSegments.getOrNull(1) ?: "YouTube Music"

            val durationText = artistRuns?.lastOrNull()
                ?.jsonObject?.get("text")
                ?.jsonPrimitive?.contentOrNull
            val durationSeconds = parseDurationToSeconds(durationText)

            val thumbnails = renderer["thumbnail"]
                ?.jsonObject?.get("musicThumbnailRenderer")
                ?.jsonObject?.get("thumbnail")
                ?.jsonObject?.get("thumbnails")
                ?.jsonArray

            val rawThumb = thumbnails?.lastOrNull()
                ?.jsonObject?.get("url")
                ?.jsonPrimitive?.contentOrNull

            return MusicTrack(
                id = videoId,
                title = title,
                artist = artist,
                album = album,
                durationSeconds = durationSeconds,
                vibe = "Search",
                youtubeId = videoId,
                streamUrl = "",
                thumbnailUrl = normalizeThumbnailUrl(rawThumb, videoId)
            )
        } catch (_: Exception) {
            return null
        }
    }

    private fun extractCleanMetadataSegments(runs: JsonArray?): List<String> {
        if (runs == null) return emptyList()
        val typeBadgeRegex = Regex("^(Song|Video|Single|EP|Album|Podcast|Episode|Audio)$", RegexOption.IGNORE_CASE)
        val durationRegex = Regex("^\\d{1,2}:\\d{2}(?::\\d{2})?$")
        val statsRegex = Regex("(?:views|plays|subscribers|\\b\\d+[KMB]\\b)", RegexOption.IGNORE_CASE)
        return runs.mapNotNull { el ->
            el.jsonObject["text"]?.jsonPrimitive?.contentOrNull?.trim()
        }.filter { token ->
            token.isNotBlank() &&
                token != "•" &&
                token != "·" &&
                token != "," &&
                token != "|" &&
                token != "&" &&
                !typeBadgeRegex.matches(token) &&
                !durationRegex.matches(token) &&
                !statsRegex.containsMatchIn(token)
        }
    }

    private fun parseDurationToSeconds(durationText: String?): Long {
        if (durationText.isNullOrBlank()) return 210L
        val parts = durationText.trim().split(":")
        return when (parts.size) {
            2 -> {
                val mins = parts[0].toLongOrNull() ?: 3L
                val secs = parts[1].toLongOrNull() ?: 30L
                (mins * 60) + secs
            }
            3 -> {
                val hrs = parts[0].toLongOrNull() ?: 0L
                val mins = parts[1].toLongOrNull() ?: 3L
                val secs = parts[2].toLongOrNull() ?: 30L
                (hrs * 3600) + (mins * 60) + secs
            }
            else -> 210L
        }
    }

    fun invalidateStream(videoId: String) {
        val cleanId = videoId.trim()
        if (cleanId.isNotBlank()) {
            streamCache.remove(cleanId)
        }
    }

    fun hasValidCachedStream(videoId: String): Boolean {
        val cleanId = videoId.trim()
        if (cleanId.isBlank()) return false
        val cached = streamCache[cleanId] ?: return false
        return !cached.isExpired && cached.streamUrl.startsWith("http")
    }

    suspend fun prefetchStream(
        videoId: String,
        title: String = "",
        artist: String = "",
        durationSec: Long = 0L
    ): PlayerStreamInfo? {
        val cleanId = videoId.trim()
        if (cleanId.isBlank()) return null
        val cached = streamCache[cleanId]
        if (cached != null && !cached.isExpired && cached.streamUrl.startsWith("http")) {
            return cached
        }
        return runCatching {
            extractPlayerStream(
                videoId = cleanId,
                allowFallback = false,
                title = title,
                artist = artist,
                durationSec = durationSec,
                allowAltLookup = false
            )
        }.onFailure { if (it is CancellationException) throw it }.getOrNull()
    }

    suspend fun refreshVisitorData(): String? = withContext(Dispatchers.IO) {
        hasVerifiedVisitorData = false
        visitorDataFetchedAtMs = 0L
        fetchAndStoreFreshVisitorData() ?: if (hasVerifiedVisitorData) mutableVisitorData.value else null
    }

    /**
     * Resolves a direct playable audio stream URL + required HTTP headers for ExoPlayer.
     *
     * Stage 1: Unthrottled VISIONOS_0_1 & VISIONOS_1.02 profiles on music.youtube.com with verified visitorData
     * Stage 2: Parallel 320kbps ad-free JioSaavn match (www.jiosaavn.com + mirrors) when catalog metadata exists
     * Stage 3: Native IOS profile (with/without visitorData)
     * Stage 4: InnerTubeX StreamExtractor (cipher-deobfuscating fallback)
     * Stage 5: ANDROID progressive fallback (itag 18) & Piped extractors
     * Stage 6: Remote Cloudflare Worker stream/proxy relay when carrier IP is bot-challenged
     */
    suspend fun extractPlayerStream(
        videoId: String,
        allowFallback: Boolean = false,
        forceAlternative: Boolean = false,
        excludedSources: Set<String> = emptySet(),
        title: String = "",
        artist: String = "",
        durationSec: Long = 0L,
        allowAltLookup: Boolean = true
    ): PlayerStreamInfo = withContext(Dispatchers.IO) {
        val cleanId = videoId.trim()
        val cached = streamCache[cleanId]
        if (!forceAlternative && excludedSources.isEmpty() && cached != null && !cached.isExpired && cached.streamUrl.startsWith("http")) {
            StreamDiagnosticsLog.record(cleanId, "Cache", "HIT", detail = cached.source)
            return@withContext cached
        }
        streamCache.remove(cleanId)

        extractStreamForSingleVideoId(
            cleanId = cleanId,
            forceAlternative = forceAlternative,
            excludedSources = excludedSources,
            title = title,
            artist = artist,
            durationSec = durationSec
        )?.let { resolved ->
            streamCache[cleanId] = resolved
            return@withContext resolved
        }

        // Last-resort alternate official YouTube Music video ID lookup when primary videoId fails all sources
        if (allowAltLookup && title.isNotBlank()) {
            val expectedArtistForMatch = if (isGenericLabelArtist(artist)) "" else artist.trim()
            val expectedCoreTitle = extractCoreSaavnTitle(title, artist)
            val altCandidates = runCatching {
                searchTracks("${title.trim()} ${artist.trim()}".trim())
            }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyList())
                .filter { cand ->
                    val candId = cand.youtubeId.ifBlank { cand.id }.trim()
                    if (candId.isBlank() || candId == cleanId) return@filter false
                    val asSaavn = SaavnCandidate(
                        title = cand.title,
                        artists = cand.artist,
                        album = cand.album,
                        durationSec = cand.durationSeconds,
                        urls = emptyList()
                    )
                    scoreSaavnCandidate(
                        cand = asSaavn,
                        coreTitle = expectedCoreTitle,
                        rawTitle = title,
                        cleanArtist = expectedArtistForMatch,
                        expectedDurationSec = durationSec
                    ) >= 56
                }
                .map { it.youtubeId.ifBlank { it.id }.trim() }
                .distinct()
                .take(2)
            for (altId in altCandidates) {
                extractStreamForSingleVideoId(
                    cleanId = altId,
                    forceAlternative = true,
                    excludedSources = excludedSources,
                    title = title,
                    artist = artist,
                    durationSec = durationSec
                )?.let { altResolved ->
                    val tagged = altResolved.copy(videoId = cleanId)
                    streamCache[cleanId] = tagged
                    StreamDiagnosticsLog.record(cleanId, "Alt ID", "OK", detail = "$altId -> ${altResolved.source}")
                    return@withContext tagged
                }
            }
        }

        if (allowFallback) {
            StreamDiagnosticsLog.record(cleanId, "Resolve", "FALLBACK_META", detail = "Metadata fallback returned")
            val fallback = PlayerStreamInfo(
                videoId = cleanId,
                streamUrl = "https://music.youtube.com/watch?v=$cleanId",
                mimeType = "audio/mp4",
                bitrate = 128000,
                source = "InnerTube Fallback Metadata",
                isSigned = true
            )
            return@withContext fallback
        }

        StreamDiagnosticsLog.record(cleanId, "Resolve", "FAILED", detail = "All stages exhausted (excluded=${excludedSources.size})")
        throw IllegalStateException("Could not resolve playable audio stream for $cleanId. Tap Retry or check network.")
    }

    private suspend fun extractStreamForSingleVideoId(
        cleanId: String,
        forceAlternative: Boolean,
        excludedSources: Set<String>,
        title: String,
        artist: String,
        durationSec: Long
    ): PlayerStreamInfo? {
        var visitorToken = ensureRealVisitorData()
        var refreshedVisitorOnce = false

        data class ClientProfile(
            val label: String,
            val endpointUrl: String,
            val clientName: String,
            val clientVersion: String,
            val clientId: String,
            val userAgent: String,
            val originUrl: String,
            val allowProgressiveFallback: Boolean = false,
            val skipAdaptiveFormats: Boolean = false,
            val extraClientFields: Map<String, String> = emptyMap()
        )

        val profiles = listOf(
            ClientProfile(
                label = "InnerTube (VISIONOS_0_1)",
                endpointUrl = "https://music.youtube.com/youtubei/v1/player?prettyPrint=false",
                clientName = "VISIONOS",
                clientVersion = "0.1",
                clientId = "101",
                userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_6) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Safari/605.1.15",
                originUrl = "https://music.youtube.com",
                extraClientFields = mapOf(
                    "osName" to "VISION_OS",
                    "osVersion" to "1.3",
                    "deviceMake" to "Apple",
                    "deviceModel" to "RealityDevice14,1",
                    "platform" to "MOBILE"
                )
            ),
            ClientProfile(
                label = "InnerTube (VISIONOS_1.02)",
                endpointUrl = "https://music.youtube.com/youtubei/v1/player?prettyPrint=false",
                clientName = "VISIONOS",
                clientVersion = "1.02",
                clientId = "101",
                userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15",
                originUrl = "https://music.youtube.com",
                extraClientFields = mapOf(
                    "osName" to "visionOS",
                    "osVersion" to "26.5.23O471",
                    "deviceMake" to "Apple",
                    "deviceModel" to "RealityDevice17,1"
                )
            )
        )

        val rotatedProfiles = if (forceAlternative && excludedSources.isEmpty() && profiles.size > 1) {
            profiles.drop(1) + profiles.take(1)
        } else {
            profiles
        }

        suspend fun postProfilePlayer(profile: ClientProfile, vd: String?): String? {
            val payload = buildJsonObject {
                put("context", buildJsonObject {
                    put("client", buildJsonObject {
                        put("clientName", profile.clientName)
                        put("clientVersion", profile.clientVersion)
                        put("hl", "en")
                        put("gl", "US")
                        profile.extraClientFields.forEach { (k, v) -> put(k, v) }
                        if (!vd.isNullOrBlank()) {
                            put("visitorData", vd)
                        }
                    })
                })
                put("videoId", cleanId)
                put("contentCheckOk", true)
                put("racyCheckOk", true)
            }.toString()

            return withTimeoutOrNull(4500L) {
                httpClient.post(profile.endpointUrl) {
                    contentType(ContentType.Application.Json)
                    header("User-Agent", profile.userAgent)
                    header("X-Goog-Api-Format-Version", "1")
                    header("X-YouTube-Client-Name", profile.clientId)
                    header("X-YouTube-Client-Version", profile.clientVersion)
                    header("Origin", profile.originUrl)
                    header("Referer", "${profile.originUrl}/")
                    if (!vd.isNullOrBlank()) {
                        header("X-Goog-Visitor-Id", vd)
                    }
                    setBody(payload)
                }.bodyAsText()
            }
        }

        // Stage 1: Primary VISIONOS profiles (full-song unthrottled adaptive audio)
        for (profile in rotatedProfiles) {
            if (profile.label in excludedSources) continue
            val t0 = System.currentTimeMillis()
            try {
                val text = postProfilePlayer(profile, visitorToken)
                if (text.isNullOrBlank()) {
                    StreamDiagnosticsLog.record(cleanId, profile.label, "TIMEOUT", System.currentTimeMillis() - t0)
                    continue
                }
                val outcome = parsePlayerOutcome(
                    videoId = cleanId,
                    rawJson = text,
                    sourceLabel = profile.label,
                    streamHeaders = mapOf("User-Agent" to profile.userAgent),
                    allowProgressiveFallback = profile.allowProgressiveFallback,
                    skipAdaptiveFormats = profile.skipAdaptiveFormats
                )
                if (outcome.stream != null) {
                    StreamDiagnosticsLog.record(cleanId, profile.label, "OK", System.currentTimeMillis() - t0, "${outcome.stream.bitrate / 1000}kbps")
                    return outcome.stream
                }
                if (outcome.isBotOrLoginBlocked) {
                    StreamDiagnosticsLog.record(cleanId, profile.label, "LOGIN_REQUIRED", System.currentTimeMillis() - t0)
                }
                if (outcome.isBotOrLoginBlocked && !refreshedVisitorOnce) {
                    refreshedVisitorOnce = true
                    val freshVd = refreshVisitorData()
                    if (!freshVd.isNullOrBlank() && freshVd != visitorToken) {
                        visitorToken = freshVd
                        val retriedText = postProfilePlayer(profile, freshVd)
                        if (!retriedText.isNullOrBlank()) {
                            val retryOutcome = parsePlayerOutcome(
                                videoId = cleanId,
                                rawJson = retriedText,
                                sourceLabel = profile.label,
                                streamHeaders = mapOf("User-Agent" to profile.userAgent),
                                allowProgressiveFallback = profile.allowProgressiveFallback,
                                skipAdaptiveFormats = profile.skipAdaptiveFormats
                            )
                            if (retryOutcome.stream != null) {
                                StreamDiagnosticsLog.record(cleanId, profile.label, "OK_RETRY", System.currentTimeMillis() - t0, "Fresh visitorData")
                                return retryOutcome.stream
                            }
                        }
                    }
                } else if (!outcome.isBotOrLoginBlocked) {
                    StreamDiagnosticsLog.record(cleanId, profile.label, "MISS", System.currentTimeMillis() - t0)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                StreamDiagnosticsLog.record(cleanId, profile.label, "ERR", System.currentTimeMillis() - t0, e.javaClass.simpleName)
            }
        }

        // Stage 2: Parallel Ad-Free 320kbps Saavn resolution (official JioSaavn India CDN + mirrors)
        val saavnLabel = "Saavn Ad-Free 320kbps"
        if (saavnLabel !in excludedSources) {
            val t0 = System.currentTimeMillis()
            val saavnStream = runCatching {
                resolveAdFreeSaavnStream(
                    videoId = cleanId,
                    rawTitle = title,
                    rawArtist = artist,
                    expectedDurationSec = durationSec
                )
            }.onFailure { if (it is CancellationException) throw it }.getOrNull()
            if (saavnStream != null) {
                StreamDiagnosticsLog.record(cleanId, "Saavn Parallel", "OK", System.currentTimeMillis() - t0, "${saavnStream.bitrate / 1000}kbps")
                return saavnStream
            } else {
                StreamDiagnosticsLog.record(cleanId, "Saavn Parallel", "MISS", System.currentTimeMillis() - t0)
            }
        }

        // Stage 3: Native iOS InnerTube profile (tries with fresh visitorData first, then clean without)
        val iosLabel = "InnerTube (IOS)"
        if (iosLabel !in excludedSources) {
            val t0 = System.currentTimeMillis()
            val iosUa = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X)"
            val vdAttempts = listOfNotNull(visitorToken, "").distinct()
            var iosResolved = false
            for (vdOpt in vdAttempts) {
                try {
                    val payload = buildJsonObject {
                        put("context", buildJsonObject {
                            put("client", buildJsonObject {
                                put("clientName", "IOS")
                                put("clientVersion", "20.10.4")
                                put("hl", "en")
                                put("gl", "US")
                                put("deviceMake", "Apple")
                                put("deviceModel", "iPhone16,2")
                                put("osName", "iPhone")
                                put("osVersion", "18.3.2.22D82")
                                if (vdOpt.isNotBlank()) {
                                    put("visitorData", vdOpt)
                                }
                            })
                        })
                        put("videoId", cleanId)
                        put("contentCheckOk", true)
                        put("racyCheckOk", true)
                    }.toString()

                    val text = withTimeoutOrNull(4500L) {
                        httpClient.post("https://www.youtube.com/youtubei/v1/player?prettyPrint=false") {
                            contentType(ContentType.Application.Json)
                            header("User-Agent", iosUa)
                            header("X-Goog-Api-Format-Version", "1")
                            header("X-YouTube-Client-Name", "5")
                            header("X-YouTube-Client-Version", "20.10.4")
                            if (vdOpt.isNotBlank()) {
                                header("X-Goog-Visitor-Id", vdOpt)
                            }
                            setBody(payload)
                        }.bodyAsText()
                    }
                    if (!text.isNullOrBlank()) {
                        val parsed = parsePlayerResponse(
                            videoId = cleanId,
                            rawJson = text,
                            sourceLabel = iosLabel,
                            streamHeaders = mapOf("User-Agent" to iosUa),
                            allowProgressiveFallback = false,
                            skipAdaptiveFormats = false
                        )
                        if (parsed != null) {
                            iosResolved = true
                            StreamDiagnosticsLog.record(cleanId, iosLabel, "OK", System.currentTimeMillis() - t0, "${parsed.bitrate / 1000}kbps")
                            return parsed
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {}
            }
            if (!iosResolved) {
                StreamDiagnosticsLog.record(cleanId, iosLabel, "MISS", System.currentTimeMillis() - t0)
            }
        }

        // Stage 4: InnerTubeX StreamExtractor with JS cipher/n-transform deobfuscation
        val tX = System.currentTimeMillis()
        try {
            val excludedExtractorClients = buildSet {
                if (excludedSources.any { it.contains("InnerTubeX", ignoreCase = true) || it.contains("WEB_REMIX", ignoreCase = true) }) {
                    add("WEB_REMIX")
                }
                if (excludedSources.any { it.contains("VISIONOS", ignoreCase = true) }) {
                    add("VISIONOS")
                    add("VISIONOS_0_1")
                }
                // Avoid known 1 MiB adaptive cutoff clients unless explicitly needed
                add("ANDROID_VR")
                add("ANDROID_VR_1_65_10")
                add("ANDROID_VR_1_61_48")
                add("ANDROID_VR_1_43_32")
                add("ANDROID_VR_NO_AUTH")
                add("IOS")
            }

            val extracted = withTimeoutOrNull(7500L) {
                innerTubeExtractor.extract(
                    videoId = cleanId,
                    hints = ContentHints().withStreamCapabilities(
                        allowHls = false,
                        allowSabr = false,
                        allowBoundedRange = true
                    ),
                    excludedClients = excludedExtractorClients,
                    audioQuality = AudioQuality.AUTO
                )
            }
            if (extracted != null && extracted.audioUrl.startsWith("http")) {
                val label = "InnerTubeX (${extracted.clientName})"
                if (label !in excludedSources) {
                    StreamDiagnosticsLog.record(cleanId, label, "OK", System.currentTimeMillis() - tX)
                    return PlayerStreamInfo(
                        videoId = cleanId,
                        streamUrl = extracted.audioUrl,
                        mimeType = extracted.mimeType ?: "audio/mp4",
                        bitrate = extracted.bitrate ?: 128000,
                        itag = extracted.itag,
                        contentLength = extracted.contentLengthBytes ?: 0L,
                        expiresInSeconds = 21600L,
                        source = label,
                        isSigned = true,
                        headers = extracted.headers
                    )
                }
            }
            StreamDiagnosticsLog.record(cleanId, "InnerTubeX", "MISS", System.currentTimeMillis() - tX)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            StreamDiagnosticsLog.record(cleanId, "InnerTubeX", "ERR", System.currentTimeMillis() - tX, e.javaClass.simpleName)
        }

        // Stage 5: ANDROID 21.26 progressive itag 18 (verified unaffected by the 1 MiB adaptive cutoff)
        val androidProgLabel = "InnerTube (ANDROID_PROGRESSIVE)"
        if (androidProgLabel !in excludedSources) {
            val tProg = System.currentTimeMillis()
            try {
                val androidClient = YouTubeClient.ANDROID
                val payload = buildJsonObject {
                    put("context", buildJsonObject {
                        put("client", buildJsonObject {
                            put("clientName", androidClient.clientName)
                            put("clientVersion", androidClient.clientVersion)
                            put("osName", androidClient.osName ?: "Android")
                            put("osVersion", androidClient.osVersion ?: "11")
                            put("androidSdkVersion", androidClient.androidSdkVersion ?: "30")
                            put("userAgent", androidClient.userAgent)
                            put("hl", "en")
                            put("gl", "US")
                            if (!visitorToken.isNullOrBlank()) {
                                put("visitorData", visitorToken)
                            }
                        })
                    })
                    put("videoId", cleanId)
                    put("contentCheckOk", true)
                    put("racyCheckOk", true)
                }.toString()

                val text = withTimeoutOrNull(4500L) {
                    httpClient.post("https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false") {
                        contentType(ContentType.Application.Json)
                        header("User-Agent", androidClient.userAgent)
                        header("X-YouTube-Client-Name", androidClient.clientId)
                        header("X-YouTube-Client-Version", androidClient.clientVersion)
                        if (!visitorToken.isNullOrBlank()) {
                            header("X-Goog-Visitor-Id", visitorToken)
                        }
                        setBody(payload)
                    }.bodyAsText()
                }
                if (!text.isNullOrBlank()) {
                    val parsed = parsePlayerResponse(
                        videoId = cleanId,
                        rawJson = text,
                        sourceLabel = androidProgLabel,
                        streamHeaders = mapOf("User-Agent" to androidClient.userAgent),
                        allowProgressiveFallback = true,
                        skipAdaptiveFormats = true
                    )
                    if (parsed != null) {
                        StreamDiagnosticsLog.record(cleanId, androidProgLabel, "OK", System.currentTimeMillis() - tProg)
                        return parsed
                    }
                }
                StreamDiagnosticsLog.record(cleanId, androidProgLabel, "MISS", System.currentTimeMillis() - tProg)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                StreamDiagnosticsLog.record(cleanId, androidProgLabel, "ERR", System.currentTimeMillis() - tProg, e.javaClass.simpleName)
            }
        }

        // Stage 6: Piped public fallback
        if ("Piped Stream Extractor" !in excludedSources) {
            val tPiped = System.currentTimeMillis()
            val pipedUrls = listOf(
                "https://pipedapi.kavin.rocks/streams/$cleanId",
                "https://pipedapi.adminforge.de/streams/$cleanId"
            )
            for (pipedUrl in pipedUrls) {
                try {
                    val text = withTimeoutOrNull(3000L) {
                        httpClient.get(pipedUrl).bodyAsText()
                    } ?: continue
                    val parsed = parsePipedResponse(cleanId, text)
                    if (parsed != null) {
                        StreamDiagnosticsLog.record(cleanId, "Piped", "OK", System.currentTimeMillis() - tPiped)
                        return parsed
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {}
            }
            StreamDiagnosticsLog.record(cleanId, "Piped", "MISS", System.currentTimeMillis() - tPiped)
        }

        // Stage 7: Cloudflare Worker API / Audio Relay fallback when cellular IPs are bot-challenged
        if ("FM Cloud Stream Relay" !in excludedSources) {
            val tRelay = System.currentTimeMillis()
            val relayExcluded = buildSet {
                if (saavnLabel in excludedSources) add("saavn_adfree_320")
            }
            resolveViaWorkerRelay(cleanId, title, artist, durationSec, relayExcluded)?.let { relayed ->
                val viaProxy = relayed.streamUrl.contains("/api/audio-proxy/")
                StreamDiagnosticsLog.record(
                    cleanId,
                    "Cloud Relay",
                    if (viaProxy) "OK_PROXY" else "OK_DIRECT",
                    System.currentTimeMillis() - tRelay
                )
                return relayed
            }
            StreamDiagnosticsLog.record(cleanId, "Cloud Relay", "MISS", System.currentTimeMillis() - tRelay)
        }

        return null
    }

    private fun decryptSaavnMediaUrl(encryptedBase64: String, prefer320: Boolean): String? {
        return runCatching {
            val clean = encryptedBase64.trim()
            if (clean.isBlank()) return null
            val raw = Base64.decode(clean, Base64.DEFAULT)
            val cipher = Cipher.getInstance("DES/ECB/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec("38346591".toByteArray(Charsets.UTF_8), "DES"))
            val decoded = String(cipher.doFinal(raw), Charsets.UTF_8).trim().replace(Regex("^http://", RegexOption.IGNORE_CASE), "https://")
            if (!decoded.startsWith("https://") || decoded.contains("_preview")) return null
            if (prefer320) decoded.replace(Regex("_96\\.mp4(\\?|$)", RegexOption.IGNORE_CASE), "_320.mp4$1")
            else decoded.replace(Regex("_96\\.mp4(\\?|$)", RegexOption.IGNORE_CASE), "_160.mp4$1")
        }.getOrNull()
    }

    private fun normalizeSaavnMatchText(raw: String): String {
        return raw
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#039;", "'")
            .replace("&#39;", "'")
            .lowercase()
            .replace(Regex("\\((?:feat|ft)\\.?[^)]*\\)?", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\((?:from|official|lyric|lyrics|lyrical|audio|video|full song|full video|slowed|reverb|extended|version)[^)]*\\)?", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\[[^\\]]*\\]?"), " ")
            .replace(Regex("\\b-\\s*topic\\b", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\b(?:official\\s+(?:music\\s+)?video|lyric\\s+video|lyrical\\s+video|full\\s+(?:audio|video|song)|audio\\s+song|video\\s+song|new\\s+song)\\b", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun extractCoreSaavnTitle(rawTitle: String, rawArtist: String): String {
        val stripped = rawTitle
            .replace(Regex("\\((?:feat|ft)\\.?[^)]*\\)", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\((?:from|official|lyric|lyrics|lyrical|audio|video|full song|full video|slowed|reverb|remix|mix|lofi|acoustic)[^)]*\\)", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\[[^\\]]*\\]"), " ")
            .trim()
        val beforePipe = stripped.split(Regex("[|｜]")).firstOrNull()?.trim().orEmpty().ifBlank { stripped }
        val dashParts = beforePipe.split(Regex("\\s+[-–—]\\s+")).map { it.trim() }.filter { it.isNotBlank() }
        if (dashParts.size >= 2) {
            val leftNorm = normalizeSaavnMatchText(dashParts[0])
            val rightNorm = normalizeSaavnMatchText(dashParts.drop(1).joinToString(" "))
            val artistNorm = normalizeSaavnMatchText(rawArtist)
            if (artistNorm.isNotBlank() && leftNorm.isNotBlank() && (artistNorm.contains(leftNorm) || leftNorm.contains(artistNorm))) {
                if (rightNorm.isNotBlank()) return rightNorm
            }
            if (leftNorm.isNotBlank()) return leftNorm
        }
        return normalizeSaavnMatchText(beforePipe).ifBlank { normalizeSaavnMatchText(rawTitle) }
    }

    private fun isGenericLabelArtist(rawArtist: String): Boolean {
        val lower = rawArtist.lowercase()
        if (lower.contains("vevo") || lower.contains("- topic")) return true
        val norm = normalizeSaavnMatchText(rawArtist)
        if (norm.isBlank()) return true
        val labels = listOf(
            "sony music",
            "sonymusic",
            "t series",
            "tseries",
            "zee music",
            "yrf",
            "yash raj",
            "saregama",
            "tips official",
            "tips music",
            "tips punjabi",
            "tips films",
            "speed records",
            "eros now",
            "red chillies",
            "white hill",
            "rehaan records",
            "geet mp3",
            "desi melodies",
            "humble music",
            "jass records",
            "saga music",
            "brown town music",
            "sonotek",
            "nav haryanvi",
            "panj aab records",
            "youtube music",
            "fm music",
            "unknown artist",
            "various artists"
        )
        return norm == "tips" || labels.any { norm.contains(it) }
    }

    private suspend fun resolveAdFreeSaavnStream(
        videoId: String,
        rawTitle: String,
        rawArtist: String,
        expectedDurationSec: Long
    ): PlayerStreamInfo? {
        var title = rawTitle.trim()
        var artist = rawArtist.trim()
        if (title.isBlank() && videoId.isNotBlank()) {
            runCatching {
                val oeUrl = "https://www.youtube.com/oembed?url=${URLEncoder.encode("https://www.youtube.com/watch?v=$videoId", "UTF-8")}&format=json"
                val oeText = withTimeoutOrNull(3500L) { httpClient.get(oeUrl).bodyAsText() }
                if (!oeText.isNullOrBlank()) {
                    val oeJson = JSONObject(oeText)
                    val oeTitle = oeJson.safeOptString("title", "").trim()
                    val oeAuthor = oeJson.safeOptString("author_name", "").replace(Regex("\\s*-\\s*Topic$", RegexOption.IGNORE_CASE), "").trim()
                    if (oeTitle.isNotBlank()) {
                        val dashParts = oeTitle.split(Regex("\\s+[-–—]\\s+"))
                        if (dashParts.size >= 2) {
                            val leftArtist = dashParts[0].trim()
                            val rightTitle = dashParts.drop(1).joinToString(" - ").trim()
                            title = rightTitle.ifBlank { oeTitle }
                            if (artist.isBlank()) {
                                artist = if ((oeAuthor.isBlank() || isGenericLabelArtist(oeAuthor)) && !isGenericLabelArtist(leftArtist)) {
                                    leftArtist
                                } else {
                                    oeAuthor.ifBlank { leftArtist }
                                }
                            }
                        } else {
                            title = oeTitle
                            if (artist.isBlank()) artist = oeAuthor
                        }
                    }
                }
            }.onFailure { if (it is CancellationException) throw it }
        }
        val coreTitle = extractCoreSaavnTitle(title, artist)
        if (coreTitle.isBlank()) return null

        val artistIsGeneric = isGenericLabelArtist(artist)
        val cleanArtist = if (artistIsGeneric) "" else normalizeSaavnMatchText(artist)
        val expectedArtistForMatch = if (artistIsGeneric) "" else artist.trim()
        val artistHint = cleanArtist.split(" ").filter { it.isNotBlank() }.take(2).joinToString(" ")
        val queries = buildList {
            if (artistHint.isNotBlank() && !coreTitle.contains(artistHint)) {
                add("$coreTitle $artistHint".trim())
            }
            add(coreTitle.split(" ").filter { it.isNotBlank() }.take(6).joinToString(" "))
        }.distinct().filter { it.length >= 2 }

        fun scoreCand(c: SaavnCandidate): Int = scoreSaavnCandidate(
            cand = c,
            coreTitle = coreTitle,
            rawTitle = title,
            cleanArtist = expectedArtistForMatch,
            expectedDurationSec = expectedDurationSec
        )

        suspend fun fetchMirror(baseUrl: String, query: String): List<SaavnCandidate> {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val text = withTimeoutOrNull(4500L) {
                httpClient.get("$baseUrl?query=$encoded&limit=6").bodyAsText()
            }?.trim() ?: return emptyList()
            return parseSaavnMirrorJson(text)
        }

        suspend fun fetchOfficial(query: String): List<SaavnCandidate> {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = "https://www.jiosaavn.com/api.php?__call=search.getResults&_format=json&_marker=0&api_version=4&ctx=web6dot0&n=6&p=1&q=$encoded"
            val text = withTimeoutOrNull(4500L) {
                httpClient.get(url) {
                    header("User-Agent", YouTubeClient.USER_AGENT_WEB)
                    header("Accept", "application/json")
                }.bodyAsText()
            }?.trim() ?: return emptyList()
            return parseSaavnOfficialJson(text) { enc, prefer320 -> decryptSaavnMediaUrl(enc, prefer320) }
        }

        for (q in queries) {
            val pool = coroutineScope {
                listOf(
                    async { runCatching { fetchOfficial(q) }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyList()) },
                    async { runCatching { fetchMirror("https://saavn.sumit.co/api/search/songs", q) }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyList()) },
                    async { runCatching { fetchMirror("https://jiosaavn-api-privatecvc2.vercel.app/search/songs", q) }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyList()) }
                ).awaitAll().flatten()
            }

            val ranked = pool.map { it to scoreCand(it) }.filter { it.second > 0 }.sortedByDescending { it.second }
            for ((cand, _) in ranked.take(3)) {
                for ((streamUrl, bitrate) in cand.urls) {
                    if (probeHttpRangeOk(streamUrl, YouTubeClient.USER_AGENT_WEB)) {
                        return PlayerStreamInfo(
                            videoId = videoId,
                            streamUrl = streamUrl,
                            mimeType = "audio/mp4",
                            bitrate = bitrate,
                            contentLength = 0L,
                            expiresInSeconds = 21600L,
                            source = "Saavn Ad-Free 320kbps",
                            isSigned = true,
                            headers = mapOf("User-Agent" to YouTubeClient.USER_AGENT_WEB)
                        )
                    }
                }
            }
        }
        return null
    }

    private fun probeHttpRangeOk(streamUrl: String, userAgent: String = YouTubeClient.USER_AGENT_WEB): Boolean {
        return runCatching {
            val req = Request.Builder()
                .url(streamUrl)
                .header("User-Agent", userAgent)
                .header("Range", "bytes=0-1")
                .build()
            SharedNetworkClient.okHttpClient.newCall(req).execute().use { resp ->
                resp.code in 200..299
            }
        }.getOrDefault(false)
    }

    private suspend fun resolveViaWorkerRelay(
        videoId: String,
        title: String,
        artist: String,
        durationSec: Long,
        excludeSources: Set<String> = emptySet()
    ): PlayerStreamInfo? {
        return runCatching {
            val encodedId = URLEncoder.encode(videoId, "UTF-8")
            val qs = buildList {
                if (title.isNotBlank()) add("title=${URLEncoder.encode(title.trim(), "UTF-8")}")
                if (artist.isNotBlank()) add("artist=${URLEncoder.encode(artist.trim(), "UTF-8")}")
                if (durationSec > 0L) add("duration=$durationSec")
                if (excludeSources.isNotEmpty()) add("exclude=${URLEncoder.encode(excludeSources.joinToString(","), "UTF-8")}")
            }.joinToString("&")
            val apiUrl = if (qs.isNotBlank()) {
                "$WORKER_API_BASE/api/stream/$encodedId?$qs"
            } else {
                "$WORKER_API_BASE/api/stream/$encodedId"
            }
            val text = withTimeoutOrNull(6500L) {
                httpClient.get(apiUrl) {
                    header("User-Agent", YouTubeClient.USER_AGENT_WEB)
                }.bodyAsText()
            }?.trim() ?: return null
            parseWorkerRelayOutcome(videoId, text) { url -> probeHttpRangeOk(url) }
        }.onFailure { if (it is CancellationException) throw it }.getOrNull()
    }

    private data class PlayerParseOutcome(
        val stream: PlayerStreamInfo? = null,
        val isBotOrLoginBlocked: Boolean = false
    )

    private fun parsePlayerResponse(
        videoId: String,
        rawJson: String,
        sourceLabel: String,
        streamHeaders: Map<String, String>,
        allowProgressiveFallback: Boolean = false,
        skipAdaptiveFormats: Boolean = false
    ): PlayerStreamInfo? {
        return parsePlayerOutcome(
            videoId = videoId,
            rawJson = rawJson,
            sourceLabel = sourceLabel,
            streamHeaders = streamHeaders,
            allowProgressiveFallback = allowProgressiveFallback,
            skipAdaptiveFormats = skipAdaptiveFormats
        ).stream
    }

    private fun parsePlayerOutcome(
        videoId: String,
        rawJson: String,
        sourceLabel: String,
        streamHeaders: Map<String, String>,
        allowProgressiveFallback: Boolean = false,
        skipAdaptiveFormats: Boolean = false
    ): PlayerParseOutcome {
        try {
            val trimmed = rawJson.trim()
            if (!trimmed.startsWith("{")) return PlayerParseOutcome()
            val root = json.parseToJsonElement(trimmed).jsonObject
            val playability = root["playabilityStatus"]?.jsonObject
            val status = playability?.get("status")?.jsonPrimitive?.contentOrNull
            val reason = playability?.get("reason")?.jsonPrimitive?.contentOrNull.orEmpty()
            if (status != null && !status.equals("OK", ignoreCase = true)) {
                val botBlocked = status.equals("LOGIN_REQUIRED", ignoreCase = true) ||
                    reason.contains("bot", ignoreCase = true) ||
                    reason.contains("sign in", ignoreCase = true)
                return PlayerParseOutcome(isBotOrLoginBlocked = botBlocked)
            }

            val streamingData = root["streamingData"]?.jsonObject ?: return PlayerParseOutcome()
            val expiresIn = streamingData["expiresInSeconds"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 21600L

            var bestUrl: String? = null
            var bestScore = Int.MIN_VALUE
            var bestBitrate = 0
            var bestMime = "audio/mp4"
            var bestItag: Int? = null
            var bestContentLength: Long = 0L

            if (!skipAdaptiveFormats) {
                val adaptiveFormats = streamingData["adaptiveFormats"]?.jsonArray
                if (adaptiveFormats != null) {
                    for (fmtElement in adaptiveFormats) {
                        val fmt = fmtElement.jsonObject
                        val mime = fmt["mimeType"]?.jsonPrimitive?.contentOrNull ?: ""
                        if (mime.startsWith("audio/")) {
                            val url = fmt["url"]?.jsonPrimitive?.contentOrNull
                            if (!url.isNullOrBlank() && url.startsWith("http")) {
                                val itag = fmt["itag"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                                // Filter out known restricted itags (139, 249, 599, 600) that trigger 403 on seeking/ranges
                                if (itag in setOf(139, 249, 599, 600)) {
                                    continue
                                }

                                val bitrate = fmt["bitrate"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
                                val contentLength = fmt["contentLength"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
                                val isDrc = fmt["isDrc"]?.jsonPrimitive?.contentOrNull?.equals("true", ignoreCase = true) == true
                                val audioTrackObj = fmt["audioTrack"] as? JsonObject
                                val audioIsDefault = audioTrackObj?.get("audioIsDefault")?.jsonPrimitive?.contentOrNull
                                val defaultBonus = when {
                                    audioTrackObj == null -> 0
                                    audioIsDefault.equals("true", ignoreCase = true) -> 50000
                                    else -> -50000
                                }
                                val drcPenalty = if (isDrc) -40000 else 0
                                // Heavily bonus proven seekable itags (140 = 128k AAC mp4, 251 = 160k Opus)
                                val itagBonus = if (itag == 140) 80000 else if (itag == 251) 60000 else 0
                                val containerBonus = if (mime.contains("mp4", ignoreCase = true)) 20000 else 0
                                val score = bitrate + containerBonus + itagBonus + defaultBonus + drcPenalty
                                if (score > bestScore) {
                                    bestScore = score
                                    bestBitrate = bitrate
                                    bestUrl = url
                                    bestMime = mime
                                    bestItag = itag
                                    bestContentLength = contentLength
                                }
                            }
                        }
                    }
                }
            }

            // Fallback to progressive muxed MP4 format (e.g. itag 18) when adaptiveFormats aren't available
            if (bestUrl.isNullOrBlank() && allowProgressiveFallback) {
                val progressiveFormats = streamingData["formats"]?.jsonArray
                if (progressiveFormats != null) {
                    for (fmtElement in progressiveFormats) {
                        val fmt = fmtElement.jsonObject
                        val url = fmt["url"]?.jsonPrimitive?.contentOrNull
                        if (!url.isNullOrBlank() && url.startsWith("http")) {
                            val itag = fmt["itag"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                            val mime = fmt["mimeType"]?.jsonPrimitive?.contentOrNull ?: "video/mp4"
                            val bitrate = fmt["bitrate"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 96000
                            val contentLength = fmt["contentLength"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
                            val itagBonus = if (itag == 18) 50000 else 0
                            val score = bitrate + itagBonus
                            if (score > bestScore) {
                                bestScore = score
                                bestBitrate = bitrate
                                bestUrl = url
                                bestMime = mime
                                bestItag = itag
                                bestContentLength = contentLength
                            }
                        }
                    }
                }
            }

            if (!bestUrl.isNullOrBlank()) {
                val audioCfg = (root["playerConfig"] as? JsonObject)?.get("audioConfig") as? JsonObject
                val loudnessDb = audioCfg?.get("loudnessDb")?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
                    ?: audioCfg?.get("perceptualLoudnessDb")?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
                return PlayerParseOutcome(
                    stream = PlayerStreamInfo(
                        videoId = videoId,
                        streamUrl = bestUrl,
                        mimeType = bestMime,
                        bitrate = if (bestBitrate > 0) bestBitrate else 128000,
                        itag = bestItag,
                        contentLength = bestContentLength,
                        expiresInSeconds = expiresIn,
                        source = sourceLabel,
                        isSigned = true,
                        headers = streamHeaders,
                        loudnessDb = loudnessDb
                    )
                )
            }
        } catch (_: Exception) {}
        return PlayerParseOutcome()
    }

    private fun parsePipedResponse(videoId: String, rawJson: String): PlayerStreamInfo? {
        try {
            val root = json.parseToJsonElement(rawJson).jsonObject
            val audioStreams = root["audioStreams"]?.jsonArray ?: return null
            var bestUrl: String? = null
            var bestScore = -1
            var bestBitrate = 0
            var bestMime = "audio/mp4"

            for (streamEl in audioStreams) {
                val streamObj = streamEl.jsonObject
                val url = streamObj["url"]?.jsonPrimitive?.content
                val bitrate = streamObj["bitrate"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                val rawMime = streamObj["mimeType"]?.jsonPrimitive?.content.orEmpty()
                val mime = if (rawMime.contains("audio", ignoreCase = true)) rawMime else "audio/mp4"
                if (!url.isNullOrBlank() && url.startsWith("http")) {
                    val bonus = if (mime.contains("mp4", ignoreCase = true)) 15000 else 0
                    val score = bitrate + bonus
                    if (score > bestScore) {
                        bestScore = score
                        bestBitrate = bitrate
                        bestUrl = url
                        bestMime = mime
                    }
                }
            }

            if (!bestUrl.isNullOrBlank()) {
                return PlayerStreamInfo(
                    videoId = videoId,
                    streamUrl = bestUrl,
                    mimeType = bestMime,
                    bitrate = if (bestBitrate > 0) bestBitrate else 128000,
                    source = "Piped Stream Extractor",
                    isSigned = true
                )
            }
        } catch (_: Exception) {}
        return null
    }

    private suspend fun postWebRemix(
        endpoint: String,
        timeoutMs: Long = 10_000L,
        gl: String = "US",
        extras: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit
    ): String? {
        val visitorToken = ensureRealVisitorData()
        val payload = buildJsonObject {
            put("context", buildJsonObject {
                put("client", buildJsonObject {
                    put("clientName", "WEB_REMIX")
                    put("clientVersion", "1.20260707.12.00")
                    put("hl", "en")
                    put("gl", gl)
                    if (!visitorToken.isNullOrBlank()) {
                        put("visitorData", visitorToken)
                    }
                })
            })
            extras()
        }.toString()

        return withTimeoutOrNull(timeoutMs) {
            httpClient.post("https://music.youtube.com/youtubei/v1/$endpoint?prettyPrint=false") {
                contentType(ContentType.Application.Json)
                header("User-Agent", YouTubeClient.USER_AGENT_WEB)
                header("X-YouTube-Client-Name", "67")
                header("X-YouTube-Client-Version", "1.20260707.12.00")
                header("Origin", "https://music.youtube.com")
                header("Referer", "https://music.youtube.com/")
                if (!visitorToken.isNullOrBlank()) {
                    header("X-Goog-Visitor-Id", visitorToken)
                }
                setBody(payload)
            }.bodyAsText()
        }
    }

    private fun collectJsonNodesByKey(
        element: JsonElement?,
        key: String,
        out: MutableList<JsonObject>
    ) {
        when (element) {
            is JsonObject -> {
                val target = element[key] as? JsonObject
                if (target != null) {
                    out.add(target)
                }
                for ((_, v) in element) {
                    collectJsonNodesByKey(v, key, out)
                }
            }
            is JsonArray -> {
                for (item in element) {
                    collectJsonNodesByKey(item, key, out)
                }
            }
            else -> {}
        }
    }

    private fun joinRunsText(obj: JsonObject?): String {
        if (obj == null) return ""
        val runs = obj["runs"] as? JsonArray
        if (runs != null) {
            val joined = runs.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
                .joinToString("")
                .trim()
            if (joined.isNotBlank()) return joined
        }
        return obj["simpleText"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
    }

    private fun extractLargestThumbnailUrl(thumbContainer: JsonObject?): String {
        val thumbs = ((thumbContainer?.get("musicThumbnailRenderer") as? JsonObject)
            ?.get("thumbnail") as? JsonObject)
            ?.get("thumbnails") as? JsonArray
            ?: (thumbContainer?.get("thumbnails") as? JsonArray)
        val raw = thumbs?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull.orEmpty()
        if (raw.isBlank()) return ""
        val withHttps = when {
            raw.startsWith("//") -> "https:$raw"
            raw.startsWith("http://") -> "https://" + raw.removePrefix("http://")
            else -> raw
        }
        return withHttps.replace(Regex("=w\\d+-h\\d+[^\"&\\s]*"), "=w544-h544-l90-rj")
    }

    suspend fun fetchSearchSuggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return@withContext emptyList()
        val cacheKey = trimmed.lowercase()
        searchAutocompleteCache[cacheKey]?.let { return@withContext it }

        val suggestions = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        fun addUnique(raw: String) {
            val clean = raw.trim()
            if (clean.isNotBlank() && seen.add(clean.lowercase()) && suggestions.size < 8) {
                suggestions.add(clean)
            }
        }

        try {
            val rawJson = postWebRemix("music/get_search_suggestions", timeoutMs = 3500L) {
                put("input", trimmed)
            }
            if (!rawJson.isNullOrBlank()) {
                val root = json.parseToJsonElement(rawJson)
                val suggestionNodes = mutableListOf<JsonObject>()
                collectJsonNodesByKey(root, "searchSuggestionRenderer", suggestionNodes)
                suggestionNodes.forEach { node ->
                    addUnique(joinRunsText(node["suggestion"] as? JsonObject))
                }
                val itemNodes = mutableListOf<JsonObject>()
                collectJsonNodesByKey(root, "musicResponsiveListItemRenderer", itemNodes)
                itemNodes.forEach { node ->
                    val cols = node["flexColumns"] as? JsonArray
                    val firstText = cols?.getOrNull(0)?.jsonObject
                        ?.get("musicResponsiveListItemFlexColumnRenderer")?.jsonObject
                        ?.get("text") as? JsonObject
                    addUnique(joinRunsText(firstText))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {}

        if (suggestions.isNotEmpty()) {
            searchAutocompleteCache[cacheKey] = suggestions
        }
        suggestions
    }

    private suspend fun resolveInnerTubeBrowseId(query: String, kind: String): String {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return ""
        val targetPageType = if (kind == "artist") "MUSIC_PAGE_TYPE_ARTIST" else "MUSIC_PAGE_TYPE_ALBUM"
        val filterParams = if (kind == "artist") "EgWKAQIgAWoKEAMQBBAJEAoQBQ==" else "EgWKAQIYAWoKEAMQBBAJEAoQBQ=="

        suspend fun searchOnce(params: String?): String {
            val rawJson = postWebRemix("search", timeoutMs = 8000L) {
                put("query", cleanQuery)
                if (!params.isNullOrBlank()) {
                    put("params", params)
                }
            } ?: return ""
            val root = runCatching { json.parseToJsonElement(rawJson) }.getOrNull() ?: return ""
            val browseEndpoints = mutableListOf<JsonObject>()
            collectJsonNodesByKey(root, "browseEndpoint", browseEndpoints)
            for (ep in browseEndpoints) {
                val bid = ep["browseId"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val pageType = ((ep["browseEndpointContextSupportedConfigs"] as? JsonObject)
                    ?.get("browseEndpointContextMusicConfig") as? JsonObject)
                    ?.get("pageType")?.jsonPrimitive?.contentOrNull.orEmpty()
                if (bid.isNotBlank() && pageType == targetPageType) {
                    return bid
                }
            }
            for (ep in browseEndpoints) {
                val bid = ep["browseId"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (kind == "artist" && bid.startsWith("UC")) return bid
                if (kind == "album" && (bid.startsWith("MPREb_") || bid.startsWith("OLAK5uy_"))) return bid
            }
            return ""
        }

        return runCatching {
            searchOnce(filterParams).ifBlank { searchOnce(null) }
        }.onFailure { if (it is CancellationException) throw it }.getOrDefault("")
    }

    private fun parseBrowseTrackRenderer(
        renderer: JsonObject,
        defaultArtist: String,
        defaultAlbum: String,
        defaultThumbnailUrl: String
    ): MusicTrack? {
        mapRendererToTrack(renderer)?.let { parsed ->
            val fixedCols = renderer["fixedColumns"] as? JsonArray
            val fixedDurationText = joinRunsText(
                fixedCols?.getOrNull(0)?.jsonObject
                    ?.get("musicResponsiveListItemFixedColumnRenderer")?.jsonObject
                    ?.get("text") as? JsonObject
            ).trim()
            val fixedDurationOverride = if (fixedDurationText.isNotBlank() && Regex("""^\d{1,2}:\d{2}(?::\d{2})?$""").matches(fixedDurationText)) {
                parseDurationToSeconds(fixedDurationText)
            } else {
                null
            }
            val fixedArtist = if (parsed.artist == "FM Music Artist") defaultArtist else parsed.artist
            val fixedAlbum = if (parsed.album == "YouTube Music") defaultAlbum else parsed.album
            val fixedThumb = parsed.thumbnailUrl.ifBlank { defaultThumbnailUrl }
            return parsed.copy(
                artist = fixedArtist.ifBlank { "FM Music Artist" },
                album = fixedAlbum.ifBlank { defaultAlbum },
                durationSeconds = fixedDurationOverride ?: parsed.durationSeconds,
                thumbnailUrl = fixedThumb
            )
        }
        return runCatching {
            val playlistVid = (renderer["playlistItemData"] as? JsonObject)
                ?.get("videoId")?.jsonPrimitive?.contentOrNull
            val overlayVid = (((((renderer["overlay"] as? JsonObject)
                ?.get("musicItemThumbnailOverlayRenderer") as? JsonObject)
                ?.get("content") as? JsonObject)
                ?.get("musicPlayButtonRenderer") as? JsonObject)
                ?.get("playNavigationEndpoint") as? JsonObject)
                ?.get("watchEndpoint")?.jsonObject?.get("videoId")?.jsonPrimitive?.contentOrNull
            val vid = (playlistVid ?: overlayVid)?.trim().orEmpty()
            if (vid.isBlank()) return null

            val flexColumns = renderer["flexColumns"] as? JsonArray ?: return null
            val title = joinRunsText(
                flexColumns.getOrNull(0)?.jsonObject
                    ?.get("musicResponsiveListItemFlexColumnRenderer")?.jsonObject
                    ?.get("text") as? JsonObject
            ).ifBlank { return null }

            val secondaryRuns = flexColumns.getOrNull(1)?.jsonObject
                ?.get("musicResponsiveListItemFlexColumnRenderer")?.jsonObject
                ?.get("text")?.jsonObject?.get("runs") as? JsonArray
            val segments = extractCleanMetadataSegments(secondaryRuns)
            val fixedCols = renderer["fixedColumns"] as? JsonArray
            val fixedDurationText = joinRunsText(
                fixedCols?.getOrNull(0)?.jsonObject
                    ?.get("musicResponsiveListItemFixedColumnRenderer")?.jsonObject
                    ?.get("text") as? JsonObject
            )
            val secondaryLast = secondaryRuns?.lastOrNull()?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull
            val durationSeconds = parseDurationToSeconds(fixedDurationText.ifBlank { secondaryLast.orEmpty() })
            val thumb = extractLargestThumbnailUrl(renderer["thumbnail"] as? JsonObject)
                .ifBlank { defaultThumbnailUrl.ifBlank { "https://i.ytimg.com/vi/$vid/hqdefault.jpg" } }

            MusicTrack(
                id = vid,
                title = title,
                artist = segments.firstOrNull() ?: defaultArtist.ifBlank { "FM Music Artist" },
                album = defaultAlbum,
                durationSeconds = durationSeconds,
                vibe = "Album",
                youtubeId = vid,
                thumbnailUrl = thumb
            )
        }.getOrNull()
    }

    suspend fun browseArtist(name: String, browseId: String = ""): ArtistDetailResult = withContext(Dispatchers.IO) {
        val cleanName = name.trim().ifBlank { "Artist" }
        val cacheKey = "${cleanName.lowercase()}::$browseId"
        artistDetailCache[cacheKey]?.let { return@withContext it }

        var resolvedId = browseId.trim()
        if (resolvedId.isBlank()) {
            resolvedId = resolveInnerTubeBrowseId(cleanName, "artist")
        }

        var artistName = cleanName
        var description = ""
        var subscriberCount = ""
        var thumbnailUrl = ""
        val topSongs = mutableListOf<MusicTrack>()
        val albums = mutableListOf<BrowseCardItem>()
        val singles = mutableListOf<BrowseCardItem>()

        if (resolvedId.isNotBlank()) {
            try {
                val rawJson = postWebRemix("browse", timeoutMs = 10_000L) {
                    put("browseId", resolvedId)
                }
                if (!rawJson.isNullOrBlank()) {
                    val root = json.parseToJsonElement(rawJson)
                    val immersiveHeaders = mutableListOf<JsonObject>()
                    val visualHeaders = mutableListOf<JsonObject>()
                    collectJsonNodesByKey(root, "musicImmersiveHeaderRenderer", immersiveHeaders)
                    collectJsonNodesByKey(root, "musicVisualHeaderRenderer", visualHeaders)
                    val header = immersiveHeaders.firstOrNull() ?: visualHeaders.firstOrNull()
                    if (header != null) {
                        val hTitle = joinRunsText(header["title"] as? JsonObject)
                        if (hTitle.isNotBlank()) artistName = hTitle
                        description = joinRunsText(header["description"] as? JsonObject)
                        subscriberCount = joinRunsText(
                            ((header["subscriptionButton"] as? JsonObject)
                                ?.get("subscribeButtonRenderer") as? JsonObject)
                                ?.get("subscriberCountText") as? JsonObject
                        )
                        thumbnailUrl = extractLargestThumbnailUrl(header["thumbnail"] as? JsonObject)
                    }

                    val shelves = mutableListOf<JsonObject>()
                    collectJsonNodesByKey(root, "musicShelfRenderer", shelves)
                    for (shelf in shelves) {
                        val itemRenderers = mutableListOf<JsonObject>()
                        collectJsonNodesByKey(shelf, "musicResponsiveListItemRenderer", itemRenderers)
                        for (itemRenderer in itemRenderers) {
                            parseBrowseTrackRenderer(
                                renderer = itemRenderer,
                                defaultArtist = artistName,
                                defaultAlbum = "Top Songs",
                                defaultThumbnailUrl = thumbnailUrl
                            )?.let { track ->
                                if (topSongs.none { it.id == track.id }) {
                                    topSongs.add(track)
                                }
                            }
                            if (topSongs.size >= 15) break
                        }
                        if (topSongs.size >= 15) break
                    }

                    val carousels = mutableListOf<JsonObject>()
                    collectJsonNodesByKey(root, "musicCarouselShelfRenderer", carousels)
                    for (carousel in carousels) {
                        val sectionTitle = joinRunsText(
                            ((carousel["header"] as? JsonObject)
                                ?.get("musicCarouselShelfBasicHeaderRenderer") as? JsonObject)
                                ?.get("title") as? JsonObject
                        ).lowercase()
                        val twoRowCards = mutableListOf<JsonObject>()
                        collectJsonNodesByKey(carousel, "musicTwoRowItemRenderer", twoRowCards)
                        for (card in twoRowCards) {
                            val cardBrowseId = ((card["navigationEndpoint"] as? JsonObject)
                                ?.get("browseEndpoint") as? JsonObject)
                                ?.get("browseId")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                            if (cardBrowseId.isBlank()) continue
                            val cardTitle = joinRunsText(card["title"] as? JsonObject)
                            if (cardTitle.isBlank()) continue
                            val cardSub = joinRunsText(card["subtitle"] as? JsonObject)
                            val cardThumb = extractLargestThumbnailUrl(card["thumbnailRenderer"] as? JsonObject)
                            val browseCard = BrowseCardItem(
                                id = cardBrowseId,
                                title = cardTitle,
                                subtitle = cardSub,
                                browseId = cardBrowseId,
                                thumbnailUrl = cardThumb
                            )
                            val isSingleSection = sectionTitle.contains("single") || sectionTitle.contains("ep")
                            if (isSingleSection) {
                                if (singles.none { it.browseId == cardBrowseId } && singles.size < 10) {
                                    singles.add(browseCard)
                                }
                            } else if (sectionTitle.contains("album") || cardBrowseId.startsWith("MPREb_") || cardBrowseId.startsWith("OLAK5uy_")) {
                                if (albums.none { it.browseId == cardBrowseId } && albums.size < 10) {
                                    albums.add(browseCard)
                                }
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {}
        }

        if (topSongs.isEmpty()) {
            val searched = runCatching { searchTracks(artistName) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrDefault(emptyList())
            topSongs.addAll(searched.take(12))
            if (thumbnailUrl.isBlank()) {
                thumbnailUrl = topSongs.firstOrNull()?.thumbnailUrl.orEmpty()
            }
        }

        val result = ArtistDetailResult(
            name = artistName,
            browseId = resolvedId,
            description = description,
            subscriberCount = subscriberCount,
            thumbnailUrl = thumbnailUrl,
            topSongs = topSongs,
            albums = albums,
            singles = singles
        )
        if (topSongs.isNotEmpty() || albums.isNotEmpty() || singles.isNotEmpty()) {
            artistDetailCache[cacheKey] = result
        }
        result
    }

    suspend fun browseAlbum(
        title: String,
        artist: String,
        browseId: String = ""
    ): AlbumDetailResult = withContext(Dispatchers.IO) {
        val cleanTitle = title.trim().ifBlank { "Album" }
        val cleanArtist = artist.trim().ifBlank { "Artist" }
        val cacheKey = "${cleanTitle.lowercase()}::${cleanArtist.lowercase()}::$browseId"
        albumDetailCache[cacheKey]?.let { return@withContext it }

        var resolvedId = browseId.trim()
        if (resolvedId.isBlank()) {
            resolvedId = resolveInnerTubeBrowseId("$cleanTitle $cleanArtist".trim(), "album")
        }

        var albumTitle = cleanTitle
        var albumArtist = cleanArtist
        var subtitle = cleanArtist
        var description = ""
        var year = ""
        var thumbnailUrl = ""
        val tracks = mutableListOf<MusicTrack>()

        if (resolvedId.isNotBlank()) {
            try {
                val rawJson = postWebRemix("browse", timeoutMs = 10_000L) {
                    put("browseId", resolvedId)
                }
                if (!rawJson.isNullOrBlank()) {
                    val root = json.parseToJsonElement(rawJson)
                    val responsiveHeaders = mutableListOf<JsonObject>()
                    val detailHeaders = mutableListOf<JsonObject>()
                    collectJsonNodesByKey(root, "musicResponsiveHeaderRenderer", responsiveHeaders)
                    collectJsonNodesByKey(root, "musicDetailHeaderRenderer", detailHeaders)
                    val header = responsiveHeaders.firstOrNull() ?: detailHeaders.firstOrNull()
                    if (header != null) {
                        val hTitle = joinRunsText(header["title"] as? JsonObject)
                        if (hTitle.isNotBlank()) albumTitle = hTitle
                        val hSub = joinRunsText(header["subtitle"] as? JsonObject)
                        val hStrap = joinRunsText(header["straplineTextOne"] as? JsonObject)
                        if (hStrap.isNotBlank()) albumArtist = hStrap
                        if (hSub.isNotBlank()) {
                            subtitle = if (hStrap.isNotBlank()) "$hStrap • $hSub" else hSub
                            Regex("\\b(19|20)\\d{2}\\b").find(hSub)?.value?.let { year = it }
                        }
                        description = joinRunsText(
                            ((header["description"] as? JsonObject)
                                ?.get("musicDescriptionShelfRenderer") as? JsonObject)
                                ?.get("description") as? JsonObject
                        ).ifBlank { joinRunsText(header["description"] as? JsonObject) }
                        thumbnailUrl = extractLargestThumbnailUrl(header["thumbnail"] as? JsonObject)
                    }

                    val itemRenderers = mutableListOf<JsonObject>()
                    collectJsonNodesByKey(root, "musicResponsiveListItemRenderer", itemRenderers)
                    for (itemRenderer in itemRenderers) {
                        parseBrowseTrackRenderer(
                            renderer = itemRenderer,
                            defaultArtist = albumArtist,
                            defaultAlbum = albumTitle,
                            defaultThumbnailUrl = thumbnailUrl
                        )?.let { track ->
                            if (tracks.none { it.id == track.id }) {
                                tracks.add(track)
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {}
        }

        if (tracks.isEmpty()) {
            val searched = runCatching { searchTracks("$cleanTitle $cleanArtist".trim()) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrDefault(emptyList())
                .map { if (it.album == "YouTube Music") it.copy(album = albumTitle) else it }
            tracks.addAll(searched.take(14))
            if (thumbnailUrl.isBlank()) {
                thumbnailUrl = tracks.firstOrNull()?.thumbnailUrl.orEmpty()
            }
        }

        val result = AlbumDetailResult(
            title = albumTitle,
            artist = albumArtist,
            browseId = resolvedId,
            year = year,
            subtitle = subtitle,
            description = description,
            thumbnailUrl = thumbnailUrl,
            tracks = tracks
        )
        if (tracks.isNotEmpty()) {
            albumDetailCache[cacheKey] = result
        }
        result
    }

    suspend fun fetchRegionalCharts(regionCode: String): List<MusicTrack> = withContext(Dispatchers.IO) {
        val code = when (regionCode.uppercase()) {
            "IN", "US", "GB", "ZZ" -> regionCode.uppercase()
            else -> "ZZ"
        }
        regionalChartsCache[code]?.let { if (it.isNotEmpty()) return@withContext it }

        val label = when (code) {
            "IN" -> "India"
            "US" -> "US"
            "GB" -> "UK"
            else -> "Global"
        }
        val gl = if (code == "ZZ") "US" else code
        val tracks = mutableListOf<MusicTrack>()
        val seen = mutableSetOf<String>()

        try {
            val rawJson = postWebRemix("browse", timeoutMs = 8000L, gl = gl) {
                put("browseId", "FEmusic_charts")
            }
            if (!rawJson.isNullOrBlank()) {
                val root = json.parseToJsonElement(rawJson)
                val itemRenderers = mutableListOf<JsonObject>()
                collectJsonNodesByKey(root, "musicResponsiveListItemRenderer", itemRenderers)
                for (item in itemRenderers) {
                    parseBrowseTrackRenderer(
                        renderer = item,
                        defaultArtist = "$label Charts",
                        defaultAlbum = "$label Charts",
                        defaultThumbnailUrl = ""
                    )?.let { t ->
                        if (seen.add(t.id)) tracks.add(t)
                    }
                    if (tracks.size >= 24) break
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {}

        if (tracks.size < 6) {
            val fallbackQ = when (code) {
                "IN" -> "top 50 india hindi punjabi hits"
                "US" -> "billboard hot 100 us top hits"
                "GB" -> "uk top 40 official charts hits"
                else -> "global top 50 songs hits"
            }
            val found = runCatching { searchTracks(fallbackQ) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrDefault(emptyList())
            found.forEach { t ->
                if (seen.add(t.id) && tracks.size < 20) tracks.add(t)
            }
        }

        if (tracks.isNotEmpty()) {
            regionalChartsCache[code] = tracks
        }
        tracks
    }

    private fun JSONObject.safeOptString(key: String, fallback: String = ""): String =
        if (isNull(key)) fallback else optString(key, fallback)

    suspend fun discoverLanPeers(): List<LanPeerDevice> = withContext(Dispatchers.IO) {
        val found = linkedMapOf<String, LanPeerDevice>()
        runCatching {
            val sock = DatagramSocket().apply {
                broadcast = true
                soTimeout = 450
            }
            sock.use { s ->
                val data = "FM_MUSIC_DISCOVER".toByteArray(Charsets.UTF_8)
                val packet = DatagramPacket(data, data.size, InetAddress.getByName("255.255.255.255"), 41338)
                s.send(packet)
                val deadline = System.currentTimeMillis() + 900L
                val buf = ByteArray(4096)
                while (System.currentTimeMillis() < deadline) {
                    val reply = DatagramPacket(buf, buf.size)
                    val ok = runCatching { s.receive(reply); true }.getOrDefault(false)
                    if (!ok) break
                    val text = String(reply.data, 0, reply.length, Charsets.UTF_8)
                    val obj = runCatching { JSONObject(text) }.getOrNull() ?: continue
                    val primary = obj.safeOptString("primaryUrl", "").trim()
                    val name = obj.safeOptString("deviceName", "FM Music Desktop").ifBlank { "FM Music Desktop" }
                    val port = if (obj.isNull("port")) 41337 else obj.optInt("port", 41337)
                    val fallbackUrl = "http://${reply.address.hostAddress}:$port"
                    val url = primary.ifBlank { fallbackUrl }
                    found[url] = LanPeerDevice(deviceName = name, url = url)
                }
            }
        }
        found.values.toList()
    }

    private fun trackToHandoffJson(t: MusicTrack): JSONObject = JSONObject().apply {
        put("id", t.id)
        put("youtubeId", t.youtubeId.ifBlank { t.id })
        put("title", t.title)
        put("artist", t.artist)
        put("album", t.album)
        put("vibe", t.vibe)
        put("duration", t.durationSeconds)
        put("durationFormatted", t.durationFormatted)
        put("thumbnail", t.resolvedThumbnailUrl)
        put("isPodcast", t.isPodcast)
    }

    private fun parseHandoffTrackJson(obj: JSONObject): MusicTrack? {
        val title = obj.safeOptString("title", "").trim()
        if (title.isBlank()) return null
        val vid = obj.safeOptString("youtubeId", "").trim()
        val id = obj.safeOptString("id", if (vid.isNotBlank()) "ytm_$vid" else UUID.randomUUID().toString())
        val durSec = if (obj.isNull("duration")) {
            if (obj.isNull("durationSeconds")) 210L else obj.optLong("durationSeconds", 210L)
        } else {
            obj.optLong("duration", 210L)
        }
        val thumbFallback = obj.safeOptString("thumbnailUrl", "")
        return MusicTrack(
            id = id,
            title = title,
            artist = obj.safeOptString("artist", "Unknown Artist"),
            album = obj.safeOptString("album", "FM Music"),
            durationSeconds = durSec.coerceAtLeast(1L),
            vibe = obj.safeOptString("vibe", "Top hits"),
            youtubeId = vid.ifBlank { id.removePrefix("ytm_") },
            thumbnailUrl = obj.safeOptString("thumbnail", thumbFallback),
            isPodcast = if (obj.isNull("isPodcast")) false else obj.optBoolean("isPodcast", false)
        )
    }

    suspend fun sendHandoffPlay(
        peerUrl: String,
        track: MusicTrack,
        queue: List<MusicTrack>,
        positionSec: Int = 0,
        deviceName: String = android.os.Build.MODEL ?: "Android"
    ): Boolean = withContext(Dispatchers.IO) {
        val base = peerUrl.trim().trimEnd('/')
        if (base.isBlank()) return@withContext false
        runCatching {
            val payload = JSONObject().apply {
                put("track", trackToHandoffJson(track))
                put("queue", JSONArray().apply { queue.take(50).forEach { put(trackToHandoffJson(it)) } })
                put("positionSec", positionSec)
                put("sourceDevice", deviceName)
            }.toString()
            val conn = (URL("$base/api/handoff/play").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 4500
                readTimeout = 4500
                setRequestProperty("Content-Type", "application/json")
            }
            try {
                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                code in 200..299
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(false)
    }

    suspend fun sendHandoffPlaylists(
        peerUrl: String,
        playlists: List<UserPlaylist>,
        deviceName: String = android.os.Build.MODEL ?: "Android"
    ): Boolean = withContext(Dispatchers.IO) {
        val base = peerUrl.trim().trimEnd('/')
        if (base.isBlank() || playlists.isEmpty()) return@withContext false
        runCatching {
            val plArr = JSONArray()
            playlists.forEach { pl ->
                plArr.put(JSONObject().apply {
                    put("id", pl.id)
                    put("name", pl.name)
                    put("createdAt", pl.createdAt)
                    put("updatedAt", System.currentTimeMillis())
                    put("tracks", JSONArray().apply { pl.tracks.forEach { put(trackToHandoffJson(it)) } })
                })
            }
            val payload = JSONObject().apply {
                put("playlists", plArr)
                put("sourceDevice", deviceName)
            }.toString()
            val conn = (URL("$base/api/handoff/playlists").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("Content-Type", "application/json")
            }
            try {
                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                code in 200..299
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(false)
    }

    suspend fun pullHandoffState(peerUrl: String): HandoffPullResult? = withContext(Dispatchers.IO) {
        val base = peerUrl.trim().trimEnd('/')
        if (base.isBlank()) return@withContext null
        runCatching {
            val conn = (URL("$base/api/handoff/state").openConnection() as HttpURLConnection).apply {
                connectTimeout = 4500
                readTimeout = 4500
            }
            val text = try {
                conn.inputStream.bufferedReader().use { it.readText() }
            } finally {
                conn.disconnect()
            }
            val root = JSONObject(text)
            val mainTrack = root.optJSONObject("track")?.let { parseHandoffTrackJson(it) }
            val qArr = root.optJSONArray("queue") ?: JSONArray()
            val qTracks = buildList {
                for (i in 0 until qArr.length()) {
                    qArr.optJSONObject(i)?.let { parseHandoffTrackJson(it) }?.let { add(it) }
                }
            }
            val plArr = root.optJSONArray("playlists") ?: JSONArray()
            val playlists = buildList {
                for (i in 0 until plArr.length()) {
                    val pObj = plArr.optJSONObject(i) ?: continue
                    val pName = pObj.safeOptString("name", "").trim()
                    if (pName.isBlank()) continue
                    val tArr = pObj.optJSONArray("tracks") ?: JSONArray()
                    val tList = buildList {
                        for (j in 0 until tArr.length()) {
                            tArr.optJSONObject(j)?.let { parseHandoffTrackJson(it) }?.let { add(it) }
                        }
                    }
                    add(
                        UserPlaylist(
                            id = pObj.safeOptString("id", UUID.randomUUID().toString()),
                            name = pName,
                            tracks = tList,
                            createdAt = if (pObj.isNull("createdAt")) System.currentTimeMillis() else pObj.optLong("createdAt", System.currentTimeMillis())
                        )
                    )
                }
            }
            HandoffPullResult(
                track = mainTrack ?: qTracks.firstOrNull(),
                queue = if (qTracks.isNotEmpty()) qTracks else listOfNotNull(mainTrack),
                positionSec = if (root.isNull("positionSec")) 0 else root.optInt("positionSec", 0),
                deviceName = root.safeOptString("deviceName", "FM Music Desktop"),
                playlists = playlists
            )
        }.getOrNull()
    }

    fun close() {
        visitorFetchJob?.cancel()
        visitorFetchJob = null
        streamCache.clear()
        suggestionsCache.clear()
        searchAutocompleteCache.clear()
        artistDetailCache.clear()
        regionalChartsCache.clear()
        albumDetailCache.clear()
        try {
            innerTube.close()
        } catch (_: Exception) {}
        try {
            httpClient.close()
        } catch (_: Exception) {}
    }

    companion object {
        private const val VISITOR_DATA_TTL_MS = 25 * 60_000L
        private const val WORKER_API_BASE = "https://fm-music.amrohanonly.workers.dev"
        // Decoded JSON body equivalent of YouTube Music Songs filter params (EgWKAQIIAWoKEAMQBBAJEAoQBQ%3D%3D)
        internal const val SONGS_SEARCH_PARAMS = "EgWKAQIIAWoKEAMQBBAJEAoQBQ=="
        internal const val MIN_SUGGESTION_DURATION_SEC = 90L
        internal const val MAX_SUGGESTION_DURATION_SEC = 12L * 60L
        internal const val MAX_SONG_SEARCH_DURATION_SEC = 15L * 60L

        private val pureJson = Json { ignoreUnknownKeys = true; isLenient = true }
        private val JUNK_SUGGESTION_REGEX = Regex(
            "(?:#shorts?\\b|\\byt\\s*shorts?\\b|\\bwhatsapp\\s+status\\b|\\bstatus\\s+(?:video|version)\\b|\\bdialogue\\s+status\\b|\\bringtone\\b|\\bteaser\\b|\\btrailer\\b|\\bfull\\s+movie\\b|\\bnon[-\\s]?stop\\s+jukebox\\b|\\bjukebox\\b|\\btrending\\s+(?:version|edit|reel|clip|audio)\\b|\\breels?\\s+(?:version|edit|audio|song|clip)\\b|\\b(?:insta(?:gram)?|tiktok|shorts?)\\s+(?:version|edit|reel|clip)\\b|\\bshort\\s+(?:clip|version|edit)\\b|\\b(?:15|30|45|60)\\s*s(?:ec(?:onds?)?)?\\b|\\bsnippet\\b|\\b(?:song|audio|official)\\s+promo\\b|\\bpromo\\s+(?:version|cut|teaser|video)\\b)",
            RegexOption.IGNORE_CASE
        )
        private val NON_SONG_SEARCH_REGEX = Regex(
            "(?:#shorts?\\b|\\byt\\s*shorts?\\b|\\bwhatsapp\\s+status\\b|\\bstatus\\s+(?:video|version)\\b|\\bdialogue\\s+status\\b|\\bfull\\s+movie\\b|\\btrailer\\b|\\bteaser\\b|\\bfull\\s+podcast\\b|\\bpodcast\\s+episode\\b|\\bfull\\s+interview\\b|\\breaction\\s+video\\b|\\bunboxing\\b|\\bgameplay\\b|\\bdaily\\s+vlog\\b|\\btrending\\s+(?:version|edit|reel|clip|audio)\\b|\\breels?\\s+(?:version|edit|audio|song|clip)\\b|\\b(?:insta(?:gram)?|tiktok|shorts?)\\s+(?:version|edit|reel|clip)\\b|\\bshort\\s+(?:clip|version|edit)\\b|\\b(?:15|30|45|60)\\s*s(?:ec(?:onds?)?)?\\b|\\bsnippet\\b|\\b(?:song|audio|official)\\s+promo\\b|\\bpromo\\s+(?:version|cut|teaser|video)\\b)",
            RegexOption.IGNORE_CASE
        )
        private val SUGGESTION_PAREN_NOISE_REGEX = Regex(
            "\\((?:feat|ft|from|official|lyric|lyrics|lyrical|audio|video|full song|full video|4k|hd|remastered|visualizer|music video)[^)]*\\)",
            RegexOption.IGNORE_CASE
        )
        private val SUGGESTION_BRACKET_NOISE_REGEX = Regex("\\[[^\\]]*\\]")
        private val SUGGESTION_PHRASE_NOISE_REGEX = Regex(
            "\\b(?:official\\s+(?:music\\s+)?video|official\\s+audio|lyric(?:al)?\\s+video|full\\s+(?:audio|video|song)|audio\\s+song|video\\s+song|music\\s+video|4k\\s+video|hd\\s+video)\\b",
            RegexOption.IGNORE_CASE
        )
        private val ARTIST_SPLIT_REGEX = Regex("\\s*(?:,|;|\\||&|\\bx\\b|\\bfeat\\.?\\b|\\bft\\.?\\b|\\bwith\\b)\\s*", RegexOption.IGNORE_CASE)

        internal fun normalizeSuggestionTitle(raw: String): String {
            return raw
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#039;", "'")
                .replace("&#39;", "'")
                .replace(SUGGESTION_PAREN_NOISE_REGEX, " ")
                .replace(SUGGESTION_BRACKET_NOISE_REGEX, " ")
                .replace(SUGGESTION_PHRASE_NOISE_REGEX, " ")
                .substringBefore('|')
                .lowercase()
                .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
        }

        internal fun extractPrimaryArtist(raw: String): String {
            val cleaned = raw
                .replace("&amp;", "&")
                .replace(Regex("\\s*-\\s*topic\\b", RegexOption.IGNORE_CASE), "")
                .replace(Regex("(?:\\b|(?<=[\\p{L}\\p{N}]))vevo\\s*$", RegexOption.IGNORE_CASE), "")
                .trim()
            val primary = cleaned.split(ARTIST_SPLIT_REGEX).firstOrNull()?.trim().orEmpty()
            return primary
                .lowercase()
                .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
        }

        internal fun isLikelyJunkTrack(
            track: MusicTrack,
            minDurationSec: Long = MIN_SUGGESTION_DURATION_SEC,
            maxDurationSec: Long = MAX_SUGGESTION_DURATION_SEC
        ): Boolean {
            if (track.title.isBlank() || track.youtubeId.ifBlank { track.id }.isBlank()) return true
            if (track.durationSeconds in 1L until minDurationSec) return true
            if (maxDurationSec > 0L && track.durationSeconds > maxDurationSec) return true
            if (JUNK_SUGGESTION_REGEX.containsMatchIn(track.title)) return true
            return false
        }

        internal fun isLikelyMusicSong(track: MusicTrack): Boolean {
            if (track.isPodcast) return false
            if (track.title.isBlank() || track.youtubeId.ifBlank { track.id }.isBlank()) return false
            if (track.durationSeconds in 1L until MIN_SUGGESTION_DURATION_SEC) return false
            if (track.durationSeconds > MAX_SONG_SEARCH_DURATION_SEC) return false
            if (NON_SONG_SEARCH_REGEX.containsMatchIn(track.title)) return false
            val albumLower = track.album.lowercase()
            if (albumLower == "podcast" || albumLower == "episode") return false
            return true
        }

        internal fun filterTracksForSearchMode(tracks: List<MusicTrack>, mode: SearchMode): List<MusicTrack> {
            val seenIds = mutableSetOf<String>()
            val result = mutableListOf<MusicTrack>()
            for (track in tracks) {
                val key = track.youtubeId.ifBlank { track.id }.trim()
                if (key.isBlank() || track.title.isBlank()) continue
                if (!seenIds.add(key)) continue
                if (mode == SearchMode.SONGS && !isLikelyMusicSong(track)) continue
                result.add(track)
            }
            return result
        }

        internal fun deduplicateAndDiversifySuggestions(
            candidates: List<MusicTrack>,
            seedTrack: MusicTrack? = null,
            excludedIds: Set<String> = emptySet(),
            maxResults: Int = 20,
            maxConsecutiveSameArtist: Int = 1,
            maxPerArtist: Int = 3,
            minDurationSec: Long = MIN_SUGGESTION_DURATION_SEC,
            maxDurationSec: Long = MAX_SUGGESTION_DURATION_SEC,
            excludeSeedArtist: Boolean = false
        ): List<MusicTrack> {
            if (candidates.isEmpty() || maxResults <= 0) return emptyList()

            val blockedIds = mutableSetOf<String>()
            excludedIds.forEach { if (it.isNotBlank()) blockedIds.add(it.trim()) }
            seedTrack?.id?.trim()?.takeIf { it.isNotBlank() }?.let { blockedIds.add(it) }
            seedTrack?.youtubeId?.trim()?.takeIf { it.isNotBlank() }?.let { blockedIds.add(it) }

            val seedPrimaryArtist = seedTrack?.artist?.let { extractPrimaryArtist(it) }.orEmpty()
            val seenTitleArtists = mutableSetOf<String>()
            if (seedTrack != null) {
                val seedNormTitle = normalizeSuggestionTitle(seedTrack.title)
                if (seedNormTitle.isNotBlank()) {
                    seenTitleArtists.add("$seedNormTitle|$seedPrimaryArtist")
                }
            }

            val seenIds = mutableSetOf<String>()
            val uniquePool = mutableListOf<MusicTrack>()
            for (cand in candidates) {
                val candId = cand.id.trim()
                val candVid = cand.youtubeId.ifBlank { candId }.trim()
                if (candId.isBlank() && candVid.isBlank()) continue
                if (candId in blockedIds || candVid in blockedIds) continue
                if (!seenIds.add(candVid) || (candId.isNotBlank() && candId != candVid && !seenIds.add(candId))) continue
                if (isLikelyJunkTrack(cand, minDurationSec = minDurationSec, maxDurationSec = maxDurationSec)) continue

                val primaryArtist = extractPrimaryArtist(cand.artist)
                if (excludeSeedArtist && seedPrimaryArtist.isNotBlank() && primaryArtist.isNotBlank() &&
                    (primaryArtist == seedPrimaryArtist || primaryArtist.contains(seedPrimaryArtist) || seedPrimaryArtist.contains(primaryArtist))
                ) {
                    continue
                }

                val normTitle = normalizeSuggestionTitle(cand.title)
                val dedupeKey = if (normTitle.isNotBlank()) "$normTitle|$primaryArtist" else ""
                if (dedupeKey.isNotBlank() && !seenTitleArtists.add(dedupeKey)) continue

                uniquePool.add(cand)
            }

            if (uniquePool.size <= 1) return uniquePool.take(maxResults)

            val remaining = uniquePool.toMutableList()
            val result = mutableListOf<MusicTrack>()
            val artistCounts = mutableMapOf<String, Int>()
            var lastArtist = ""
            var consecutiveCount = 0

            while (remaining.isNotEmpty() && result.size < maxResults) {
                // Prefer an eligible artist not equal to lastArtist, breaking ties by lowest count so fresh artists surface first
                val strictIdx = remaining.indices
                    .filter { i ->
                        val artistKey = extractPrimaryArtist(remaining[i].artist)
                        val count = if (artistKey.isNotBlank()) artistCounts[artistKey] ?: 0 else 0
                        val withinCap = artistKey.isBlank() || count < maxPerArtist
                        val diversityOk = artistKey.isBlank() || artistKey != lastArtist || consecutiveCount < maxConsecutiveSameArtist
                        withinCap && diversityOk
                    }
                    .minByOrNull { i ->
                        val artistKey = extractPrimaryArtist(remaining[i].artist)
                        if (artistKey.isNotBlank()) artistCounts[artistKey] ?: 0 else 0
                    } ?: -1
                val pickIdx = when {
                    strictIdx >= 0 -> strictIdx
                    else -> {
                        val capIdx = remaining.indexOfFirst { track ->
                            val artistKey = extractPrimaryArtist(track.artist)
                            artistKey.isBlank() || (artistCounts[artistKey] ?: 0) < maxPerArtist
                        }
                        if (capIdx >= 0) {
                            capIdx
                        } else {
                            val diffArtistIdx = remaining.indexOfFirst { track ->
                                val artistKey = extractPrimaryArtist(track.artist)
                                artistKey.isBlank() || artistKey != lastArtist
                            }
                            if (diffArtistIdx >= 0) diffArtistIdx else 0
                        }
                    }
                }

                val picked = remaining.removeAt(pickIdx)
                result.add(picked)
                val artistKey = extractPrimaryArtist(picked.artist)
                if (artistKey.isNotBlank()) {
                    artistCounts[artistKey] = (artistCounts[artistKey] ?: 0) + 1
                    if (artistKey == lastArtist) {
                        consecutiveCount++
                    } else {
                        lastArtist = artistKey
                        consecutiveCount = 1
                    }
                } else {
                    lastArtist = ""
                    consecutiveCount = 0
                }
            }

            return result
        }

        private fun parsePureDurationToSeconds(durationText: String?): Long {
            if (durationText.isNullOrBlank()) return 210L
            val parts = durationText.trim().split(":")
            return when (parts.size) {
                2 -> ((parts[0].toLongOrNull() ?: 3L) * 60L) + (parts[1].toLongOrNull() ?: 30L)
                3 -> ((parts[0].toLongOrNull() ?: 0L) * 3600L) + ((parts[1].toLongOrNull() ?: 3L) * 60L) + (parts[2].toLongOrNull() ?: 30L)
                else -> 210L
            }
        }

        private fun collectPureJsonObjectsByKey(
            element: JsonElement?,
            key: String,
            out: MutableList<JsonObject>
        ) {
            when (element) {
                is JsonObject -> {
                    (element[key] as? JsonObject)?.let { out.add(it) }
                    for ((_, v) in element) collectPureJsonObjectsByKey(v, key, out)
                }
                is JsonArray -> {
                    for (item in element) collectPureJsonObjectsByKey(item, key, out)
                }
                else -> {}
            }
        }

        private fun joinPureRunsText(obj: JsonObject?): String {
            if (obj == null) return ""
            val runs = obj["runs"] as? JsonArray
            if (runs != null) {
                val joined = runs.mapNotNull {
                    (it as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull
                }.joinToString("").trim()
                if (joined.isNotBlank()) return joined
            }
            return obj["simpleText"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        }

        internal fun parseYouTubeVideoSearchResponse(rawJson: String): List<MusicTrack> {
            val trimmed = rawJson.trim()
            if (!trimmed.startsWith("{")) return emptyList()
            val root = runCatching { pureJson.parseToJsonElement(trimmed) }.getOrNull() ?: return emptyList()
            val renderers = mutableListOf<JsonObject>()
            collectPureJsonObjectsByKey(root, "videoRenderer", renderers)

            val seenIds = mutableSetOf<String>()
            return buildList {
                for (r in renderers) {
                    val videoId = r["videoId"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    if (videoId.isBlank() || !seenIds.add(videoId)) continue
                    val title = joinPureRunsText(r["title"] as? JsonObject).ifBlank { continue }
                    val channel = joinPureRunsText(
                        (r["ownerText"] as? JsonObject) ?: (r["longBylineText"] as? JsonObject)
                    ).ifBlank { "YouTube" }
                    val lengthText = joinPureRunsText(r["lengthText"] as? JsonObject)
                    val durationSec = parsePureDurationToSeconds(lengthText)
                    val thumbs = (r["thumbnail"] as? JsonObject)?.get("thumbnails") as? JsonArray
                    val rawThumb = thumbs?.lastOrNull()?.let {
                        (it as? JsonObject)?.get("url")?.jsonPrimitive?.contentOrNull
                    }.orEmpty()
                    val thumb = when {
                        rawThumb.startsWith("//") -> "https:$rawThumb"
                        rawThumb.startsWith("http://") -> "https://" + rawThumb.removePrefix("http://")
                        rawThumb.startsWith("https://") -> rawThumb
                        else -> "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
                    }
                    add(
                        MusicTrack(
                            id = videoId,
                            title = title,
                            artist = channel,
                            album = "YouTube",
                            durationSeconds = durationSec,
                            vibe = "YouTube",
                            youtubeId = videoId,
                            streamUrl = "",
                            thumbnailUrl = thumb
                        )
                    )
                }
            }
        }

        private fun parseJsonTrackElement(obj: JsonObject): MusicTrack? {
            fun strField(key: String): String =
                (obj[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim().orEmpty()

            val title = strField("title").ifBlank { strField("name") }
            if (title.isBlank()) return null

            val youtubeId = strField("youtubeId")
            val spotifyId = strField("spotifyId")
            val rawId = strField("id")
            val id = when {
                rawId.isNotBlank() -> rawId
                youtubeId.isNotBlank() -> youtubeId
                spotifyId.isNotBlank() -> "sp_$spotifyId"
                else -> return null
            }

            val artist = strField("artist").ifBlank { strField("artists") }.ifBlank { "Unknown Artist" }
            val album = strField("album").ifBlank { "Suggested" }
            val durationSec = strField("duration").toLongOrNull()
                ?: strField("durationSeconds").toLongOrNull()
                ?: 210L
            val thumb = strField("thumbnail").ifBlank { strField("thumbnailUrl") }
            val vibe = strField("vibe").ifBlank { "Suggested" }

            return MusicTrack(
                id = id,
                title = title,
                artist = artist,
                album = album,
                durationSeconds = durationSec.coerceAtLeast(1L),
                vibe = vibe,
                youtubeId = youtubeId,
                streamUrl = "",
                thumbnailUrl = thumb
            )
        }

        internal fun parseSpotifySuggestionsResponse(rawJson: String): SpotifySuggestionsResult {
            val trimmed = rawJson.trim()
            if (!trimmed.startsWith("{")) {
                return SpotifySuggestionsResult(
                    tracks = emptyList(),
                    spotifyConfigured = false,
                    isGenuineSpotify = false,
                    source = "unavailable"
                )
            }
            val root = runCatching { pureJson.parseToJsonElement(trimmed).jsonObject }.getOrNull()
                ?: return SpotifySuggestionsResult(
                    tracks = emptyList(),
                    spotifyConfigured = false,
                    isGenuineSpotify = false,
                    source = "unavailable"
                )

            val spotifyConfigured = (root["spotifyConfigured"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
                ?.equals("true", ignoreCase = true) == true
            val spotifyMode = (root["spotifyMode"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()?.lowercase().orEmpty()
                .ifBlank { if (spotifyConfigured) "api" else "none" }
            val resolvedSource = (root["resolvedSource"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()?.lowercase().orEmpty()
            val topSource = (root["source"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()?.lowercase().orEmpty()
            val spotifyPlaylist = (root["spotifyPlaylist"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
            val message = (root["message"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }

            val validSpotifySources = setOf("spotify", "spotify_api", "spotify_embed")
            val spotifySourceAllowed = spotifyConfigured ||
                spotifyMode == "api" ||
                spotifyMode == "public_embed" ||
                resolvedSource in validSpotifySources ||
                topSource in validSpotifySources

            fun isTrackObjectGenuineSpotify(obj: JsonObject): Boolean {
                val explicitFlag = (obj["isSpotify"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.lowercase()
                if (explicitFlag == "false") return false
                if (explicitFlag == "true") return true
                val trackSrc = (obj["source"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()?.lowercase().orEmpty()
                if (trackSrc.isNotBlank()) return trackSrc in validSpotifySources
                return spotifySourceAllowed
            }

            val spotifyArray = root["spotifyTracks"] as? JsonArray
            val genericArray = root["tracks"] as? JsonArray

            val spotifyParsed = spotifyArray
                ?.mapNotNull { it as? JsonObject }
                ?.filter { isTrackObjectGenuineSpotify(it) }
                ?.mapNotNull { parseJsonTrackElement(it) }
                .orEmpty()

            if (spotifyParsed.isNotEmpty()) {
                return SpotifySuggestionsResult(
                    tracks = spotifyParsed,
                    spotifyConfigured = spotifyConfigured,
                    isGenuineSpotify = true,
                    source = if (resolvedSource in validSpotifySources) resolvedSource else "spotify",
                    spotifyMode = if (spotifyMode == "none") {
                        if (spotifyConfigured) "api" else "public_embed"
                    } else spotifyMode,
                    spotifyPlaylist = spotifyPlaylist,
                    message = message
                )
            }

            val genericRawObjects = genericArray?.mapNotNull { it as? JsonObject }.orEmpty()
            val genericTracks = genericRawObjects.mapNotNull { parseJsonTrackElement(it) }
            val allTaggedSpotify = genericRawObjects.isNotEmpty() && genericRawObjects.all {
                val explicitTrue = (it["isSpotify"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.equals("true", ignoreCase = true) == true
                val src = (it["source"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()?.lowercase().orEmpty()
                explicitTrue || src in validSpotifySources
            }
            val genuineSpotify = genericTracks.isNotEmpty() && allTaggedSpotify

            return SpotifySuggestionsResult(
                tracks = genericTracks,
                spotifyConfigured = spotifyConfigured,
                isGenuineSpotify = genuineSpotify,
                source = when {
                    genuineSpotify -> if (resolvedSource in validSpotifySources) resolvedSource else "spotify"
                    resolvedSource.isNotBlank() && resolvedSource !in validSpotifySources -> resolvedSource
                    topSource.isNotBlank() && topSource !in validSpotifySources -> topSource
                    genericTracks.isNotEmpty() -> "fallback"
                    else -> "unavailable"
                },
                spotifyMode = if (genuineSpotify && spotifyMode == "none") {
                    if (spotifyConfigured) "api" else "public_embed"
                } else spotifyMode,
                spotifyPlaylist = if (genuineSpotify) spotifyPlaylist else null,
                message = message
            )
        }

        internal data class SaavnCandidate(
            val title: String,
            val artists: String,
            val album: String,
            val durationSec: Long,
            val urls: List<Pair<String, Int>>
        )

        private fun normalizeSaavnText(raw: String): String {
            return raw
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#039;", "'")
                .replace("&#39;", "'")
                .lowercase()
                .replace(Regex("\\((?:feat|ft)\\.?[^)]*\\)?", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("\\((?:from|official|lyric|lyrics|lyrical|audio|video|full song|full video|slowed|reverb|extended|version)[^)]*\\)?", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("\\[[^\\]]*\\]?"), " ")
                .replace(Regex("\\b-\\s*topic\\b", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("\\b(?:official\\s+(?:music\\s+)?video|lyric\\s+video|lyrical\\s+video|full\\s+(?:audio|video|song)|audio\\s+song|video\\s+song|new\\s+song)\\b", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
        }

        internal fun extractCoreSaavnTitleHelper(rawTitle: String, rawArtist: String): String {
            val stripped = rawTitle
                .replace(Regex("\\((?:feat|ft)\\.?[^)]*\\)", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("\\((?:from|official|lyric|lyrics|lyrical|audio|video|full song|full video|slowed|reverb|remix|mix|lofi|acoustic)[^)]*\\)", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("\\[[^\\]]*\\]"), " ")
                .trim()
            val beforePipe = stripped.split(Regex("[|｜]")).firstOrNull()?.trim().orEmpty().ifBlank { stripped }
            val dashParts = beforePipe.split(Regex("\\s+[-–—]\\s+")).map { it.trim() }.filter { it.isNotBlank() }
            if (dashParts.size >= 2) {
                val leftNorm = normalizeSaavnText(dashParts[0])
                val rightNorm = normalizeSaavnText(dashParts.drop(1).joinToString(" "))
                val artistNorm = normalizeSaavnText(rawArtist)
                if (artistNorm.isNotBlank() && leftNorm.isNotBlank() && (artistNorm.contains(leftNorm) || leftNorm.contains(artistNorm))) {
                    if (rightNorm.isNotBlank()) return rightNorm
                }
                if (leftNorm.isNotBlank()) return leftNorm
            }
            return normalizeSaavnText(beforePipe).ifBlank { normalizeSaavnText(rawTitle) }
        }

        private val SAAVN_ARTIST_SPLIT_REGEX = Regex(
            "\\s*(?:,|;|\\||/|&|\\bx\\b|\\bfeat\\.?\\b|\\bft\\.?\\b|\\bwith\\b|\\band\\b)\\s*",
            RegexOption.IGNORE_CASE
        )
        private val SAAVN_ARTIST_FILLER_TOKENS = setOf(
            "the", "and", "feat", "ft", "with", "official", "music", "records", "india",
            "entertainment", "films", "studio", "studios", "dj", "mc", "singh", "kaur",
            "kumar", "sharma", "khan", "verma", "kapoor", "patel", "yadav", "gill",
            "sandhu", "sidhu", "mann", "maan", "dhillon", "bains", "grewal", "brar"
        )
        private val SAAVN_MIX_HINTS = listOf(
            "remix", "electro", "lofi", "lo-fi", "slowed", "reverb", "acoustic", "unplugged",
            "reprise", "instrumental", "karaoke", "cover", "mashup", "sped up", "nightcore",
            "trending version", "reel version", "reels version", "short version", "shorts version",
            "status version", "snippet", "teaser", "promo"
        )

        private fun splitSaavnArtistSegments(rawArtists: String): List<String> {
            if (rawArtists.isBlank()) return emptyList()
            return rawArtists
                .replace("&amp;", "&")
                .split(SAAVN_ARTIST_SPLIT_REGEX)
                .map { seg ->
                    normalizeSaavnText(seg)
                        .replace(Regex("\\b(?:vevo|official|topic)\\b", RegexOption.IGNORE_CASE), " ")
                        .replace(Regex("\\s+"), " ")
                        .trim()
                }
                .filter { it.length >= 2 }
        }

        private fun distinctiveArtistTokens(segment: String): Set<String> {
            val all = segment.split(" ").map { it.trim() }.filter { it.length >= 2 }
            val filtered = all.filter { it !in SAAVN_ARTIST_FILLER_TOKENS }
            return (if (filtered.isNotEmpty()) filtered else all).toSet()
        }

        internal fun evaluateSaavnArtistMatch(expectedArtist: String, candidateArtists: String): Pair<Boolean, Int> {
            val expectedSegments = splitSaavnArtistSegments(expectedArtist)
            val candSegments = splitSaavnArtistSegments(candidateArtists)
            if (expectedSegments.isEmpty() || candSegments.isEmpty()) return false to 0

            var matched = false
            var exact = false
            for (expSeg in expectedSegments) {
                val expCompact = expSeg.replace(" ", "")
                val expDistinct = distinctiveArtistTokens(expSeg)
                for (candSeg in candSegments) {
                    val candCompact = candSeg.replace(" ", "")
                    if (expSeg == candSeg || (expCompact.length >= 4 && expCompact == candCompact)) {
                        matched = true
                        exact = true
                        break
                    }
                    if (expDistinct.size >= 2) {
                        val candTokens = candSeg.split(" ").map { it.trim() }.filter { it.length >= 2 }.toSet()
                        if (expDistinct.all { it in candTokens }) {
                            matched = true
                            break
                        }
                    }
                }
                if (exact) break
            }
            return if (!matched) false to 0 else true to (if (exact) 26 else 22)
        }

        internal fun scoreSaavnCandidate(
            cand: SaavnCandidate,
            coreTitle: String,
            rawTitle: String,
            cleanArtist: String,
            expectedDurationSec: Long
        ): Int {
            if (cand.durationSec in 1L..34L) return -1
            if (expectedDurationSec >= 90L && cand.durationSec in 1L until 90L) return -1
            if (expectedDurationSec > 40L && cand.durationSec > 750L && expectedDurationSec < 480L) return -1
            if (expectedDurationSec > 40L && cand.durationSec > 0L) {
                val maxDelta = minOf(120L, maxOf(55L, (expectedDurationSec * 0.35).toLong()))
                if (kotlin.math.abs(cand.durationSec - expectedDurationSec) > maxDelta) return -1
            }
            val expCore = coreTitle
            val candCore = extractCoreSaavnTitleHelper(cand.title, cand.artists)
            val candFull = normalizeSaavnText(cand.title)
            val titleScore = when {
                expCore == candCore || expCore == candFull -> 64
                expCore.length >= 3 && candCore.length >= 3 && (expCore.contains(candCore) || candCore.contains(expCore)) -> 50
                else -> {
                    val stop = setOf("the", "and", "feat", "ft", "from", "with", "song", "video", "official", "audio", "full", "lyric", "lyrics")
                    val aTok = expCore.split(" ").filter { it.length >= 2 && it !in stop }.toSet()
                    val bTok = candCore.split(" ").filter { it.length >= 2 && it !in stop }.toSet()
                    if (aTok.isEmpty() || bTok.isEmpty()) -1
                    else {
                        val hits = aTok.count { it in bTok }
                        val ratio = hits.toDouble() / aTok.size.toDouble()
                        if (ratio >= 0.5) (ratio * 46).toInt() else -1
                    }
                }
            }
            if (titleScore < 0) return -1
            var total = titleScore

            val rawExpLower = rawTitle.lowercase()
            val rawCandLower = cand.title.lowercase()
            var expHasMix = false
            var candHasMix = false
            for (hint in SAAVN_MIX_HINTS) {
                val e = rawExpLower.contains(hint)
                val c = rawCandLower.contains(hint)
                if (e) expHasMix = true
                if (c) candHasMix = true
                if (e && c) {
                    total += 6
                    break
                }
            }
            if (!expHasMix && candHasMix) {
                total -= 28
            }

            if (cleanArtist.isNotBlank()) {
                // Strictly require candidate artist credits to match expected artist so same-title
                // tracks by a completely different artist (e.g. Diler Kharkiya vs Karan Aujla) never match.
                val (artistMatched, artistBonus) = evaluateSaavnArtistMatch(cleanArtist, cand.artists)
                if (!artistMatched) return -1
                total += artistBonus
            } else {
                val candMeta = normalizeSaavnText("${cand.artists} ${cand.album}")
                val titleWords = normalizeSaavnText(rawTitle).split(" ").filter { it.length >= 3 }
                if (titleWords.any { candMeta.contains(it) }) total += 16
            }
            if (expectedDurationSec > 30L && cand.durationSec > 0L) {
                val diff = kotlin.math.abs(cand.durationSec - expectedDurationSec)
                total += when {
                    diff <= 10L -> 20
                    diff <= 25L -> 14
                    diff <= 50L -> 6
                    diff > 60L -> -8
                    else -> 0
                }
            }
            return if (total >= 42) total else -1
        }

        internal fun parseSaavnMirrorJson(rawJson: String): List<SaavnCandidate> {
            val trimmed = rawJson.trim()
            if (!trimmed.startsWith("{")) return emptyList()
            val root = runCatching { pureJson.parseToJsonElement(trimmed).jsonObject }.getOrNull() ?: return emptyList()
            val results = (root["data"] as? JsonObject)?.get("results") as? JsonArray ?: return emptyList()
            return buildList {
                for (el in results) {
                    val item = el as? JsonObject ?: continue
                    val dls = item["downloadUrl"] as? JsonArray ?: continue
                    val urls = buildList {
                        for (j in dls.size - 1 downTo 0) {
                            val d = dls[j] as? JsonObject ?: continue
                            val u = (d["url"]?.jsonPrimitive?.contentOrNull
                                ?: d["link"]?.jsonPrimitive?.contentOrNull
                                ?: "").trim().replace(Regex("^http://", RegexOption.IGNORE_CASE), "https://")
                            if (u.startsWith("https://")) {
                                val qual = d["quality"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                val kbps = Regex("\\d+").find(qual)?.value?.toIntOrNull() ?: 160
                                add(u to kbps * 1000)
                                if (size >= 2) break
                            }
                        }
                    }
                    if (urls.isEmpty()) continue
                    val primaryArr = (item["artists"] as? JsonObject)?.get("primary") as? JsonArray
                    val featuredArr = (item["artists"] as? JsonObject)?.get("featured") as? JsonArray
                    val combinedArtists = buildList {
                        primaryArr?.forEach { el ->
                            (el as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull?.takeIf { n -> n.isNotBlank() }?.let { add(it) }
                        }
                        featuredArr?.forEach { el ->
                            (el as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull?.takeIf { n -> n.isNotBlank() }?.let { add(it) }
                        }
                    }
                    val artistsStr = if (combinedArtists.isNotEmpty()) {
                        combinedArtists.joinToString(", ")
                    } else {
                        item["primaryArtists"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    }
                    val albumName = (item["album"] as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty()
                    val name = item["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val duration = item["duration"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
                    add(SaavnCandidate(name, artistsStr, albumName, duration, urls))
                }
            }
        }

        internal fun parseSaavnOfficialJson(
            rawJson: String,
            decryptFn: (String, Boolean) -> String?
        ): List<SaavnCandidate> {
            val trimmed = rawJson.trim()
            if (!trimmed.startsWith("{")) return emptyList()
            val root = runCatching { pureJson.parseToJsonElement(trimmed).jsonObject }.getOrNull() ?: return emptyList()
            val results = root["results"] as? JsonArray ?: return emptyList()
            return buildList {
                for (el in results) {
                    val item = el as? JsonObject ?: continue
                    val more = item["more_info"] as? JsonObject ?: continue
                    val enc = more["encrypted_media_url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    if (enc.isBlank()) continue
                    val urls = buildList {
                        val can320 = more["320kbps"]?.jsonPrimitive?.contentOrNull?.equals("true", ignoreCase = true) == true
                        if (can320) decryptFn(enc, true)?.let { add(it to 320_000) }
                        decryptFn(enc, false)?.let { u160 ->
                            if (none { it.first == u160 }) add(u160 to 160_000)
                        }
                    }
                    if (urls.isEmpty()) continue
                    val pArtists = (more["artistMap"] as? JsonObject)?.get("primary_artists") as? JsonArray
                    val fArtists = (more["artistMap"] as? JsonObject)?.get("featured_artists") as? JsonArray
                    val mappedArtists = buildList {
                        pArtists?.forEach { el ->
                            (el as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull?.takeIf { n -> n.isNotBlank() }?.let { add(it) }
                        }
                        fArtists?.forEach { el ->
                            (el as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull?.takeIf { n -> n.isNotBlank() }?.let { add(it) }
                        }
                    }
                    val artistList = if (mappedArtists.isNotEmpty()) {
                        mappedArtists.joinToString(", ")
                    } else {
                        item["subtitle"]?.jsonPrimitive?.contentOrNull
                            ?.split(Regex("\\s+[-–—]\\s+"))?.firstOrNull()?.trim().orEmpty()
                    }
                    val title = item["title"]?.jsonPrimitive?.contentOrNull
                        ?: item["song"]?.jsonPrimitive?.contentOrNull
                        ?: ""
                    val album = more["album"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val duration = more["duration"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
                    add(SaavnCandidate(title, artistList, album, duration, urls))
                }
            }
        }

        internal fun parseWorkerRelayOutcome(
            videoId: String,
            rawJson: String,
            directProbeOk: (String) -> Boolean
        ): PlayerStreamInfo? {
            val trimmed = rawJson.trim()
            if (!trimmed.startsWith("{")) return null
            val obj = runCatching { pureJson.parseToJsonElement(trimmed).jsonObject }.getOrNull() ?: return null
            val directUrl = obj["url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val proxyPath = obj["proxyUrl"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val rawMime = obj["mimeType"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "audio/mp4" }
            val bitrate = obj["bitrate"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()?.takeIf { it > 0 } ?: 128000
            val itag = obj["itag"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()?.takeIf { it > 0 }
            val expiresIn = obj["expiresInSeconds"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()?.takeIf { it > 0L } ?: 18000L

            val isIpBoundGoogleVideo = directUrl.contains("googlevideo.com") && directUrl.contains("ip=")
            val chosenUrl = when {
                directUrl.startsWith("https://") && (!isIpBoundGoogleVideo || directProbeOk(directUrl)) -> directUrl
                proxyPath.startsWith("/") -> "$WORKER_API_BASE$proxyPath"
                directUrl.startsWith("https://") -> directUrl
                else -> return null
            }

            return PlayerStreamInfo(
                videoId = videoId,
                streamUrl = chosenUrl,
                mimeType = rawMime,
                bitrate = bitrate,
                itag = itag,
                expiresInSeconds = expiresIn,
                source = "FM Cloud Stream Relay",
                isSigned = true,
                headers = mapOf("User-Agent" to YouTubeClient.USER_AGENT_WEB)
            )
        }
    }
}
