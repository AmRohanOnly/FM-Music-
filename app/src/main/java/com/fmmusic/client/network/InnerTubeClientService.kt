package com.fmmusic.client.network

import com.fmmusic.client.model.MusicTrack
import com.fmmusic.client.model.RadioTunerMode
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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
import java.util.UUID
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
    val extractedAtMs: Long = System.currentTimeMillis()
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
        val fallbackToken = "Cgt" + UUID.randomUUID().toString().replace("-", "").take(11).uppercase()
        hasVerifiedVisitorData = false
        try {
            innerTube.visitorData = fallbackToken
            mutableVisitorData.value = fallbackToken
        } catch (_: Exception) {}

        val newState = VisitorSessionState(
            isInitialized = true,
            visitorData = fallbackToken,
            clientName = "WEB_REMIX",
            clientVersion = "1.20260707.12.00",
            isPublicBrowsingActive = true,
            lastSessionStartTimestamp = System.currentTimeMillis(),
            statusMessage = "Visitor session active for public browsing"
        )
        mutableSessionState.value = newState

        visitorFetchJob?.cancel()
        visitorFetchJob = scope.launch(Dispatchers.IO) {
            try {
                val freshToken = withTimeoutOrNull(4500L) {
                    innerTube.fetchFreshVisitorData()
                }
                if (!freshToken.isNullOrBlank()) {
                    hasVerifiedVisitorData = true
                    mutableVisitorData.value = freshToken
                    innerTube.visitorData = freshToken
                    mutableSessionState.value = newState.copy(
                        visitorData = freshToken,
                        statusMessage = "Visitor session verified and active"
                    )
                }
            } catch (_: Exception) {
                // Keep initialized fallback visitorData
            }
        }

        return newState
    }

    private suspend fun ensureRealVisitorData(): String? {
        val current = mutableVisitorData.value
        if (hasVerifiedVisitorData && !current.isNullOrBlank()) {
            return current
        }

        withTimeoutOrNull(3500L) {
            visitorFetchJob?.join()
        }

        if (hasVerifiedVisitorData && !mutableVisitorData.value.isNullOrBlank()) {
            return mutableVisitorData.value
        }

        return try {
            val fresh = withTimeoutOrNull(4500L) {
                innerTube.fetchFreshVisitorData()
            }
            if (!fresh.isNullOrBlank()) {
                hasVerifiedVisitorData = true
                mutableVisitorData.value = fresh
                innerTube.visitorData = fresh
                mutableSessionState.value = mutableSessionState.value.copy(
                    visitorData = fresh,
                    statusMessage = "Visitor session verified and active"
                )
                fresh
            } else {
                mutableVisitorData.value
            }
        } catch (_: Exception) {
            mutableVisitorData.value
        }
    }

    suspend fun searchTracks(query: String): List<MusicTrack> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@withContext emptyList()

        try {
            val response = withTimeoutOrNull(10_000L) {
                innerTube.search(
                    client = YouTubeClient.WEB_REMIX,
                    query = trimmed
                )
            }
            if (response != null) {
                val responseText = response.bodyAsText()
                val parsedTracks = parseInnerTubeSearchResponse(responseText)
                if (parsedTracks.isNotEmpty()) {
                    return@withContext parsedTracks
                }
            }
        } catch (_: Exception) {
            // Fall through gracefully
        }

        return@withContext emptyList()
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
            val found = runCatching { searchTracks(q) }.getOrDefault(emptyList())
            if (found.isNotEmpty()) {
                combined.addAll(found)
                if (combined.size >= 14) break
            }
        }
        val distinct = combined
            .filter { it.youtubeId.isNotBlank() && it.title.isNotBlank() }
            .distinctBy { it.youtubeId }
            .toList()
        if (distinct.isNotEmpty()) {
            cachedHomeDiscoveryTracks = distinct
        }
        return@withContext distinct
    }

    /**
     * Fetches YouTube Music "Up Next / Radio" suggestions for a seed track via InnerTube `/next`
     * with `playlistId = RDAMVM<videoId>`, falling back cleanly to curated vibe recommendations offline.
     */
    suspend fun fetchUpNextSuggestions(
        videoId: String,
        seedTrack: MusicTrack? = null,
        tunerMode: RadioTunerMode = RadioTunerMode.ALL
    ): List<MusicTrack> = withContext(Dispatchers.IO) {
        val cleanId = videoId.trim()
        if (cleanId.isBlank()) {
            return@withContext buildCatalogSuggestions(seedTrack)
        }
        val cacheKey = "${cleanId}::${tunerMode.id}"
        suggestionsCache[cacheKey]?.let { cached ->
            if (cached.isNotEmpty()) return@withContext cached
        }

        if (tunerMode == RadioTunerMode.CHILL || tunerMode == RadioTunerMode.UPBEAT || tunerMode == RadioTunerMode.DEEP_CUTS) {
            val tunerQuery = buildTunerQuery(seedTrack, tunerMode)
            if (tunerQuery.isNotBlank()) {
                val tuned = runCatching { searchTracks(tunerQuery) }.getOrDefault(emptyList())
                    .filter { it.id != seedTrack?.id && (it.youtubeId.ifBlank { it.id }) != cleanId }
                if (tuned.isNotEmpty()) {
                    val result = tuned.take(16)
                    suggestionsCache[cacheKey] = result
                    return@withContext result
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
                if (parsed.isNotEmpty()) {
                    suggestionsCache[cleanId] = parsed
                    return@withContext parsed
                }
            }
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
                if (parsed.isNotEmpty()) {
                    suggestionsCache[cleanId] = parsed
                    return@withContext parsed
                }
            }
        } catch (_: Exception) {}

        val cachedPool = buildCatalogSuggestions(seedTrack, excludeId = cleanId)
        if (cachedPool.isNotEmpty()) {
            return@withContext cachedPool
        }

        val fallbackQuery = seedTrack?.artist?.takeIf { it.isNotBlank() }
            ?: seedTrack?.title?.takeIf { it.isNotBlank() }
            ?: "trending music hits"
        val searched = runCatching { searchTracks(fallbackQuery) }
            .getOrDefault(emptyList())
            .filter {
                val candVid = it.youtubeId.ifBlank { it.id }
                it.id != seedTrack?.id && candVid != cleanId
            }
        return@withContext searched.take(12)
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
        tunerMode: RadioTunerMode = RadioTunerMode.ALL
    ): List<MusicTrack> = withContext(Dispatchers.IO) {
        val vid = seedTrack.youtubeId.ifBlank { seedTrack.id }.trim()
        val combined = mutableListOf<MusicTrack>()

        if (vid.matches(Regex("[a-zA-Z0-9_-]{11}"))) {
            suggestionsCache.remove("${vid}::${tunerMode.id}")
            combined.addAll(runCatching { fetchUpNextSuggestions(vid, seedTrack, tunerMode) }.getOrDefault(emptyList()))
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
                val found = runCatching { searchTracks(q) }.getOrDefault(emptyList())
                combined.addAll(found)
                if (combined.size >= 24) break
            }
        }

        val seedTitleLower = seedTrack.title.trim().lowercase()
        val seedArtistLower = seedTrack.artist.trim().lowercase()
        val seenIds = mutableSetOf<String>()
        if (vid.isNotBlank()) seenIds.add(vid)
        seenIds.add(seedTrack.id)

        val filtered = combined.filter { cand ->
            val key = cand.youtubeId.ifBlank { cand.id }
            key.isNotBlank() &&
                seenIds.add(key) &&
                !cand.title.trim().lowercase().equals(seedTitleLower) &&
                (tunerMode != RadioTunerMode.DISCOVER || !cand.artist.trim().lowercase().contains(seedArtistLower))
        }
        (filtered.ifEmpty { combined.distinctBy { it.id } }).take(25)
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

        val seenIds = mutableSetOf(excludeVideoId)
        val result = mutableListOf<MusicTrack>()
        for (track in rawTracks) {
            val key = track.youtubeId.ifBlank { track.id }
            if (key.isNotBlank() && seenIds.add(key)) {
                result.add(track)
            }
        }
        return result.take(25)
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
            val videoId = renderer["videoId"]?.jsonPrimitive?.content?.trim()
                ?.takeIf { it.isNotBlank() } ?: return null

            val title = renderer["title"]?.jsonObject
                ?.get("runs")?.jsonArray?.getOrNull(0)
                ?.jsonObject?.get("text")?.jsonPrimitive?.content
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

            val durationText = renderer["lengthText"]?.jsonObject
                ?.get("runs")?.jsonArray?.getOrNull(0)
                ?.jsonObject?.get("text")?.jsonPrimitive?.content
            val durationSeconds = parseDurationToSeconds(durationText)

            val thumbnails = renderer["thumbnail"]?.jsonObject
                ?.get("thumbnails")?.jsonArray
            val rawThumb = thumbnails?.lastOrNull()
                ?.jsonObject?.get("url")?.jsonPrimitive?.content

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
                ?.jsonPrimitive?.content

            val navVideoId = renderer["navigationEndpoint"]
                ?.jsonObject?.get("watchEndpoint")
                ?.jsonObject?.get("videoId")
                ?.jsonPrimitive?.content

            val videoId = playNav ?: navVideoId ?: return null

            val flexColumns = renderer["flexColumns"]?.jsonArray ?: return null
            if (flexColumns.isEmpty()) return null

            val title = flexColumns.getOrNull(0)
                ?.jsonObject?.get("musicResponsiveListItemFlexColumnRenderer")
                ?.jsonObject?.get("text")
                ?.jsonObject?.get("runs")
                ?.jsonArray?.getOrNull(0)
                ?.jsonObject?.get("text")
                ?.jsonPrimitive?.content ?: "Unknown Track"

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

    suspend fun prefetchStream(videoId: String) {
        val cleanId = videoId.trim()
        if (cleanId.isBlank() || hasValidCachedStream(cleanId)) return
        runCatching {
            extractPlayerStream(videoId = cleanId, allowFallback = false)
        }
    }

    suspend fun refreshVisitorData(): String? = withContext(Dispatchers.IO) {
        hasVerifiedVisitorData = false
        try {
            val fresh = withTimeoutOrNull(4500L) {
                innerTube.fetchFreshVisitorData()
            }
            if (!fresh.isNullOrBlank()) {
                hasVerifiedVisitorData = true
                mutableVisitorData.value = fresh
                innerTube.visitorData = fresh
                mutableSessionState.value = mutableSessionState.value.copy(
                    visitorData = fresh,
                    statusMessage = "Visitor session refreshed"
                )
                return@withContext fresh
            }
        } catch (_: Exception) {}
        mutableVisitorData.value
    }

    /**
     * Resolves a direct playable audio stream URL + required HTTP headers for ExoPlayer.
     *
     * Stage 1: Unthrottled VISIONOS_0_1 & VISIONOS_1.02 profiles on music.youtube.com with verified visitorData
     *          (streams 100% of tracks cleanly past the 1 MiB cutoff with full range seeking).
     * Stage 2: InnerTubeX full cipher-deobfuscating StreamExtractor (handles age-restricted/explicit/WEB_REMIX).
     * Stage 3: ANDROID progressive fallback (itag 18).
     * Stage 4: Piped & Invidious public extractors.
     */
    suspend fun extractPlayerStream(
        videoId: String,
        allowFallback: Boolean = false,
        forceAlternative: Boolean = false,
        excludedSources: Set<String> = emptySet()
    ): PlayerStreamInfo = withContext(Dispatchers.IO) {
        val cleanId = videoId.trim()
        val cached = streamCache[cleanId]
        if (!forceAlternative && excludedSources.isEmpty() && cached != null && !cached.isExpired && cached.streamUrl.startsWith("http")) {
            return@withContext cached
        }
        streamCache.remove(cleanId)

        val visitorToken = ensureRealVisitorData()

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

        // Stage 1: Primary VISIONOS profiles (full-song unthrottled adaptive audio)
        for (profile in rotatedProfiles) {
            if (profile.label in excludedSources) continue
            try {
                val payload = buildJsonObject {
                    put("context", buildJsonObject {
                        put("client", buildJsonObject {
                            put("clientName", profile.clientName)
                            put("clientVersion", profile.clientVersion)
                            put("hl", "en")
                            put("gl", "US")
                            profile.extraClientFields.forEach { (k, v) -> put(k, v) }
                            if (!visitorToken.isNullOrBlank()) {
                                put("visitorData", visitorToken)
                            }
                        })
                    })
                    put("videoId", cleanId)
                    put("contentCheckOk", true)
                    put("racyCheckOk", true)
                }.toString()

                val text = withTimeoutOrNull(5500L) {
                    httpClient.post(profile.endpointUrl) {
                        contentType(ContentType.Application.Json)
                        header("User-Agent", profile.userAgent)
                        header("X-Goog-Api-Format-Version", "1")
                        header("X-YouTube-Client-Name", profile.clientId)
                        header("X-YouTube-Client-Version", profile.clientVersion)
                        header("Origin", profile.originUrl)
                        header("Referer", "${profile.originUrl}/")
                        if (!visitorToken.isNullOrBlank()) {
                            header("X-Goog-Visitor-Id", visitorToken)
                        }
                        setBody(payload)
                    }.bodyAsText()
                } ?: continue

                val parsed = parsePlayerResponse(
                    videoId = cleanId,
                    rawJson = text,
                    sourceLabel = profile.label,
                    streamHeaders = mapOf("User-Agent" to profile.userAgent),
                    allowProgressiveFallback = profile.allowProgressiveFallback,
                    skipAdaptiveFormats = profile.skipAdaptiveFormats
                )
                if (parsed != null) {
                    streamCache[cleanId] = parsed
                    return@withContext parsed
                }
            } catch (_: Exception) {
                // Try next profile
            }
        }

        // Stage 2: InnerTubeX StreamExtractor with JS cipher/n-transform deobfuscation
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

            val extracted = withTimeoutOrNull(9000L) {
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
                    val info = PlayerStreamInfo(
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
                    streamCache[cleanId] = info
                    return@withContext info
                }
            }
        } catch (_: Exception) {}

        // Stage 3: ANDROID 21.26 progressive itag 18 (verified unaffected by the 1 MiB adaptive cutoff)
        val androidProgLabel = "InnerTube (ANDROID_PROGRESSIVE)"
        if (androidProgLabel !in excludedSources) {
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

                val text = withTimeoutOrNull(5000L) {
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
                        streamCache[cleanId] = parsed
                        return@withContext parsed
                    }
                }
            } catch (_: Exception) {}
        }

        // Stage 4: Piped API public instances
        if ("Piped Stream Extractor" !in excludedSources) {
            val pipedUrls = listOf(
                "https://pipedapi.kavin.rocks/streams/$cleanId",
                "https://api.piped.video/streams/$cleanId",
                "https://pipedapi.adminforge.de/streams/$cleanId"
            )
            for (pipedUrl in pipedUrls) {
                try {
                    val text = withTimeoutOrNull(4500L) {
                        httpClient.get(pipedUrl).bodyAsText()
                    } ?: continue
                    val parsed = parsePipedResponse(cleanId, text)
                    if (parsed != null) {
                        streamCache[cleanId] = parsed
                        return@withContext parsed
                    }
                } catch (_: Exception) {}
            }
        }

        // Stage 5: Invidious public instances
        if ("Invidious Extractor" !in excludedSources) {
            val invidiousUrls = listOf(
                "https://inv.nadeko.net/api/v1/videos/$cleanId",
                "https://invidious.nerdvpn.de/api/v1/videos/$cleanId"
            )
            for (invUrl in invidiousUrls) {
                try {
                    val text = withTimeoutOrNull(4500L) {
                        httpClient.get(invUrl).bodyAsText()
                    } ?: continue
                    val parsed = parseInvidiousResponse(cleanId, text)
                    if (parsed != null) {
                        streamCache[cleanId] = parsed
                        return@withContext parsed
                    }
                } catch (_: Exception) {}
            }
        }

        if (allowFallback) {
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

        throw IllegalStateException("Could not resolve playable audio stream for $cleanId. Tap Retry or check network.")
    }

    private fun parsePlayerResponse(
        videoId: String,
        rawJson: String,
        sourceLabel: String,
        streamHeaders: Map<String, String>,
        allowProgressiveFallback: Boolean = false,
        skipAdaptiveFormats: Boolean = false
    ): PlayerStreamInfo? {
        try {
            val root = json.parseToJsonElement(rawJson).jsonObject
            val playability = root["playabilityStatus"]?.jsonObject
            val status = playability?.get("status")?.jsonPrimitive?.content
            if (status != null && !status.equals("OK", ignoreCase = true)) {
                return null
            }

            val streamingData = root["streamingData"]?.jsonObject ?: return null
            val expiresIn = streamingData["expiresInSeconds"]?.jsonPrimitive?.content?.toLongOrNull() ?: 21600L

            var bestUrl: String? = null
            var bestScore = -1
            var bestBitrate = 0
            var bestMime = "audio/mp4"
            var bestItag: Int? = null
            var bestContentLength: Long = 0L

            if (!skipAdaptiveFormats) {
                val adaptiveFormats = streamingData["adaptiveFormats"]?.jsonArray
                if (adaptiveFormats != null) {
                    for (fmtElement in adaptiveFormats) {
                        val fmt = fmtElement.jsonObject
                        val mime = fmt["mimeType"]?.jsonPrimitive?.content ?: ""
                        if (mime.startsWith("audio/")) {
                            val url = fmt["url"]?.jsonPrimitive?.content
                            if (!url.isNullOrBlank() && url.startsWith("http")) {
                                val itag = fmt["itag"]?.jsonPrimitive?.content?.toIntOrNull()
                                // Filter out known restricted itags (139, 249, 599, 600) that trigger 403 on seeking/ranges
                                if (itag in setOf(139, 249, 599, 600)) {
                                    continue
                                }

                                val bitrate = fmt["bitrate"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                                val contentLength = fmt["contentLength"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
                                // Heavily bonus proven seekable itags (140 = 128k AAC mp4, 251 = 160k Opus)
                                val itagBonus = if (itag == 140) 80000 else if (itag == 251) 60000 else 0
                                val containerBonus = if (mime.contains("mp4", ignoreCase = true)) 20000 else 0
                                val score = bitrate + containerBonus + itagBonus
                                if (score >= bestScore) {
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
                        val url = fmt["url"]?.jsonPrimitive?.content
                        if (!url.isNullOrBlank() && url.startsWith("http")) {
                            val itag = fmt["itag"]?.jsonPrimitive?.content?.toIntOrNull()
                            val mime = fmt["mimeType"]?.jsonPrimitive?.content ?: "video/mp4"
                            val bitrate = fmt["bitrate"]?.jsonPrimitive?.content?.toIntOrNull() ?: 96000
                            val contentLength = fmt["contentLength"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
                            val itagBonus = if (itag == 18) 50000 else 0
                            val score = bitrate + itagBonus
                            if (score >= bestScore) {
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
                return PlayerStreamInfo(
                    videoId = videoId,
                    streamUrl = bestUrl,
                    mimeType = bestMime,
                    bitrate = if (bestBitrate > 0) bestBitrate else 128000,
                    itag = bestItag,
                    contentLength = bestContentLength,
                    expiresInSeconds = expiresIn,
                    source = sourceLabel,
                    isSigned = true,
                    headers = streamHeaders
                )
            }
        } catch (_: Exception) {}
        return null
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
                    if (score >= bestScore) {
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

    private fun parseInvidiousResponse(videoId: String, rawJson: String): PlayerStreamInfo? {
        try {
            val root = json.parseToJsonElement(rawJson).jsonObject
            val adaptiveFormats = root["adaptiveFormats"]?.jsonArray ?: return null
            var bestUrl: String? = null
            var bestScore = -1
            var bestBitrate = 0
            var bestMime = "audio/mp4"

            for (fmtEl in adaptiveFormats) {
                val fmtObj = fmtEl.jsonObject
                val type = fmtObj["type"]?.jsonPrimitive?.content.orEmpty()
                val url = fmtObj["url"]?.jsonPrimitive?.content
                if (type.startsWith("audio/") && !url.isNullOrBlank() && url.startsWith("http")) {
                    val bitrate = fmtObj["bitrate"]?.jsonPrimitive?.content?.toIntOrNull() ?: 128000
                    val bonus = if (type.contains("mp4", ignoreCase = true)) 15000 else 0
                    if (bitrate + bonus >= bestScore) {
                        bestScore = bitrate + bonus
                        bestBitrate = bitrate
                        bestUrl = url
                        bestMime = type
                    }
                }
            }

            if (!bestUrl.isNullOrBlank()) {
                return PlayerStreamInfo(
                    videoId = videoId,
                    streamUrl = bestUrl,
                    mimeType = bestMime,
                    bitrate = if (bestBitrate > 0) bestBitrate else 128000,
                    source = "Invidious Extractor",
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
        }.getOrDefault("")
    }

    private fun parseBrowseTrackRenderer(
        renderer: JsonObject,
        defaultArtist: String,
        defaultAlbum: String,
        defaultThumbnailUrl: String
    ): MusicTrack? {
        mapRendererToTrack(renderer)?.let { parsed ->
            val fixedArtist = if (parsed.artist == "FM Music Artist") defaultArtist else parsed.artist
            val fixedAlbum = if (parsed.album == "YouTube Music") defaultAlbum else parsed.album
            val fixedThumb = parsed.thumbnailUrl.ifBlank { defaultThumbnailUrl }
            return parsed.copy(
                artist = fixedArtist.ifBlank { "FM Music Artist" },
                album = fixedAlbum.ifBlank { defaultAlbum },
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
            } catch (_: Exception) {}
        }

        if (topSongs.isEmpty()) {
            val searched = runCatching { searchTracks(artistName) }.getOrDefault(emptyList())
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
        artistDetailCache[cacheKey] = result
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
            } catch (_: Exception) {}
        }

        if (tracks.isEmpty()) {
            val searched = runCatching { searchTracks("$cleanTitle $cleanArtist".trim()) }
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
        albumDetailCache[cacheKey] = result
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
        } catch (_: Exception) {}

        if (tracks.size < 6) {
            val fallbackQ = when (code) {
                "IN" -> "top 50 india hindi punjabi hits"
                "US" -> "billboard hot 100 us top hits"
                "GB" -> "uk top 40 official charts hits"
                else -> "global top 50 songs hits"
            }
            val found = runCatching { searchTracks(fallbackQ) }.getOrDefault(emptyList())
            found.forEach { t ->
                if (seen.add(t.id) && tracks.size < 20) tracks.add(t)
            }
        }

        if (tracks.isNotEmpty()) {
            regionalChartsCache[code] = tracks
        }
        tracks
    }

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
                    val obj = JSONObject(text)
                    val primary = obj.optString("primaryUrl", "").trim()
                    val name = obj.optString("deviceName", "FM Music Desktop").ifBlank { "FM Music Desktop" }
                    val fallbackUrl = "http://${reply.address.hostAddress}:${obj.optInt("port", 41337)}"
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
        val title = obj.optString("title", "").trim()
        if (title.isBlank()) return null
        val vid = obj.optString("youtubeId", "").trim()
        val id = obj.optString("id", if (vid.isNotBlank()) "ytm_$vid" else UUID.randomUUID().toString())
        val durSec = obj.optLong("duration", obj.optLong("durationSeconds", 210L))
        return MusicTrack(
            id = id,
            title = title,
            artist = obj.optString("artist", "Unknown Artist"),
            album = obj.optString("album", "FM Music"),
            durationSeconds = durSec.coerceAtLeast(1L),
            vibe = obj.optString("vibe", "Top hits"),
            youtubeId = vid.ifBlank { id.removePrefix("ytm_") },
            thumbnailUrl = obj.optString("thumbnail", obj.optString("thumbnailUrl", "")),
            isPodcast = obj.optBoolean("isPodcast", false)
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
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            conn.disconnect()
            code in 200..299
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
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            conn.disconnect()
            code in 200..299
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
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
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
                    val pName = pObj.optString("name", "").trim()
                    if (pName.isBlank()) continue
                    val tArr = pObj.optJSONArray("tracks") ?: JSONArray()
                    val tList = buildList {
                        for (j in 0 until tArr.length()) {
                            tArr.optJSONObject(j)?.let { parseHandoffTrackJson(it) }?.let { add(it) }
                        }
                    }
                    add(
                        UserPlaylist(
                            id = pObj.optString("id", UUID.randomUUID().toString()),
                            name = pName,
                            tracks = tList,
                            createdAt = pObj.optLong("createdAt", System.currentTimeMillis())
                        )
                    )
                }
            }
            HandoffPullResult(
                track = mainTrack ?: qTracks.firstOrNull(),
                queue = if (qTracks.isNotEmpty()) qTracks else listOfNotNull(mainTrack),
                positionSec = root.optInt("positionSec", 0),
                deviceName = root.optString("deviceName", "FM Music Desktop"),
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
}
