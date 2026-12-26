package com.fmmusic.client.network

import com.fmmusic.client.MusicApplication
import com.fmmusic.client.model.MusicTrack
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
import kotlinx.serialization.json.put
import java.util.UUID

data class ImportedPlaylistResult(
    val playlistName: String,
    val sourcePlatform: String,
    val totalParsed: Int,
    val matchedCount: Int,
    val tracks: List<MusicTrack>
)

private data class ImportedStub(
    val title: String,
    val artist: String = "",
    val album: String = "",
    val durationSec: Int = 210,
    val youtubeId: String = "",
    val thumbnailUrl: String = ""
)

object PlaylistImportRepository {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val httpClient: HttpClient get() = SharedNetworkClient.httpClient

    private const val WEB_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    private fun decodeHtmlEntities(raw: String): String {
        if (!raw.contains('&')) return raw
        val withNumeric = raw
            .replace(Regex("&#x([0-9a-fA-F]+);")) { m ->
                m.groupValues[1].toIntOrNull(16)?.let { code ->
                    runCatching { String(Character.toChars(code)) }.getOrNull()
                } ?: m.value
            }
            .replace(Regex("&#(\\d+);")) { m ->
                m.groupValues[1].toIntOrNull()?.let { code ->
                    runCatching { String(Character.toChars(code)) }.getOrNull()
                } ?: m.value
            }
        return withNumeric
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
    }

    private fun isUnavailableTrackTitle(title: String): Boolean {
        val norm = title.trim().lowercase().removeSurrounding("[", "]").trim()
        return norm == "deleted video" || norm == "private video" || norm == "unavailable video"
    }

    suspend fun importPlaylist(
        rawUrlOrText: String,
        customName: String = "",
        onStatus: (String) -> Unit = {}
    ): ImportedPlaylistResult = withContext(Dispatchers.IO) {
        val input = rawUrlOrText.trim()
        require(input.isNotBlank()) { "Enter a Spotify/YouTube link or paste song titles." }

        var playlistName = customName.trim().ifBlank { "Imported Playlist" }
        var sourcePlatform = "Song List"
        val stubs = mutableListOf<ImportedStub>()

        val spotifyMatch = Regex(
            """open\.spotify\.com/(?:intl-[a-z-]+/)?(playlist|album|track)/([A-Za-z0-9]+)|spotify:(playlist|album|track):([A-Za-z0-9]+)""",
            RegexOption.IGNORE_CASE
        ).find(input)

        val ytListMatch = Regex("""[?&]list=([A-Za-z0-9_-]+)""").find(input)

        when {
            spotifyMatch != null -> {
                val type = (spotifyMatch.groupValues[1].ifBlank { spotifyMatch.groupValues[3] }).lowercase()
                val id = spotifyMatch.groupValues[2].ifBlank { spotifyMatch.groupValues[4] }
                sourcePlatform = "Spotify"
                onStatus("Reading Spotify $type...")
                val (parsedTitle, parsedStubs) = fetchSpotifyStubs(type, id)
                if (customName.isBlank() && parsedTitle.isNotBlank()) {
                    playlistName = parsedTitle
                }
                stubs.addAll(parsedStubs)
            }

            ytListMatch != null -> {
                val listId = ytListMatch.groupValues[1]
                sourcePlatform = "YouTube Music"
                onStatus("Fetching YouTube playlist...")
                val (parsedTitle, parsedStubs) = fetchYouTubePlaylistStubs(listId)
                if (customName.isBlank() && parsedTitle.isNotBlank()) {
                    playlistName = parsedTitle
                }
                stubs.addAll(parsedStubs)
            }

            input.startsWith("http://", ignoreCase = true) || input.startsWith("https://", ignoreCase = true) -> {
                sourcePlatform = if ("music.apple.com" in input.lowercase()) "Apple Music" else "Web Link"
                onStatus("Extracting tracks from link...")
                val (parsedTitle, parsedStubs) = fetchGenericWebPlaylistStubs(input)
                if (customName.isBlank() && parsedTitle.isNotBlank()) {
                    playlistName = parsedTitle
                }
                stubs.addAll(parsedStubs)
            }

            else -> {
                val (parsedName, detectedSource, parsedStubs) = parseRawTextCsvOrM3u(input, playlistName)
                if (customName.isBlank() && parsedName.isNotBlank()) {
                    playlistName = parsedName
                }
                sourcePlatform = detectedSource
                stubs.addAll(parsedStubs)
            }
        }

        if (stubs.isEmpty()) {
            throw IllegalStateException(
                "Could not extract tracks from that link. Make sure the Spotify/YouTube playlist is public or paste your song list / CSV."
            )
        }

        onStatus("Matching ${stubs.size} tracks with FM Music...")
        val resolved = resolveStubsToMusicTracks(stubs, playlistName, sourcePlatform)
        val matchedCount = resolved.count { it.youtubeId.isNotBlank() }

        ImportedPlaylistResult(
            playlistName = playlistName,
            sourcePlatform = sourcePlatform,
            totalParsed = stubs.size,
            matchedCount = matchedCount,
            tracks = resolved
        )
    }

    private suspend fun fetchSpotifyStubs(type: String, id: String): Pair<String, List<ImportedStub>> {
        var title = ""
        val out = mutableListOf<ImportedStub>()
        try {
            val html = withTimeoutOrNull(7500L) {
                httpClient.get("https://open.spotify.com/embed/$type/$id") {
                    header("User-Agent", WEB_UA)
                }.bodyAsText()
            }.orEmpty()

            val nextMatch = Regex("""<script id="__NEXT_DATA__"[^>]*>([\s\S]*?)</script>""", RegexOption.IGNORE_CASE).find(html)
            if (nextMatch != null) {
                val root = runCatching { json.parseToJsonElement(nextMatch.groupValues[1]).jsonObject }.getOrNull()
                val entity = root?.get("props")?.jsonObject
                    ?.get("pageProps")?.jsonObject
                    ?.get("state")?.jsonObject
                    ?.get("data")?.jsonObject
                    ?.get("entity")?.jsonObject
                title = entity?.get("name")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val trackArr = entity?.get("trackList")?.jsonArray
                if (trackArr != null) {
                    for (el in trackArr) {
                        val obj = el as? JsonObject ?: continue
                        val tTitle = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                        val tArtist = obj["subtitle"]?.jsonPrimitive?.contentOrNull
                            ?.replace('\u00A0', ' ')?.trim().orEmpty()
                        val durMs = obj["duration"]?.jsonPrimitive?.doubleOrNull?.toLong() ?: 210_000L
                        if (tTitle.isNotBlank()) {
                            out.add(
                                ImportedStub(
                                    title = tTitle,
                                    artist = tArtist,
                                    durationSec = (durMs / 1000L).toInt().coerceAtLeast(30)
                                )
                            )
                        }
                    }
                } else if (type == "track" && entity != null) {
                    val singleTitle = entity["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    val singleArtist = entity["subtitle"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    if (singleTitle.isNotBlank()) {
                        out.add(ImportedStub(title = singleTitle, artist = singleArtist))
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {}

        if (out.isEmpty()) {
            try {
                val html = withTimeoutOrNull(7000L) {
                    httpClient.get("https://open.spotify.com/$type/$id") {
                        header("User-Agent", WEB_UA)
                    }.bodyAsText()
                }.orEmpty()
                if (title.isBlank()) {
                    title = Regex("""<title>([^<]+)</title>""", RegexOption.IGNORE_CASE).find(html)
                        ?.groupValues?.getOrNull(1)
                        ?.let(::decodeHtmlEntities)
                        ?.replace(Regex("""\s*[-|]\s*(?:playlist|Spotify).*$""", RegexOption.IGNORE_CASE), "")
                        ?.trim().orEmpty()
                }
                val trackMatches = Regex("""<meta\s+name="music:song"\s+content="https://open\.spotify\.com/track/([A-Za-z0-9]+)"""", RegexOption.IGNORE_CASE)
                    .findAll(html)
                    .take(25)
                    .toList()
                for (m in trackMatches) {
                    val trackId = m.groupValues[1]
                    val oeBody = withTimeoutOrNull(3000L) {
                        httpClient.get("https://open.spotify.com/oembed?url=https://open.spotify.com/track/$trackId").bodyAsText()
                    } ?: continue
                    val oeObj = runCatching { json.parseToJsonElement(oeBody).jsonObject }.getOrNull() ?: continue
                    val trackTitle = oeObj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    if (trackTitle.isNotBlank()) {
                        out.add(ImportedStub(title = trackTitle))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {}
        }

        return title to out
    }

    private suspend fun fetchYouTubePlaylistStubs(listId: String): Pair<String, List<ImportedStub>> {
        var title = ""
        val out = mutableListOf<ImportedStub>()
        try {
            val innerTube = MusicApplication.instance.innerTubeService
            val browseId = if (listId.startsWith("VL")) listId else "VL$listId"
            val visitor = innerTube.visitorData.value
            val payload = buildJsonObject {
                put("context", buildJsonObject {
                    put("client", buildJsonObject {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", "1.20260707.12.00")
                        put("hl", "en")
                        put("gl", "IN")
                        if (!visitor.isNullOrBlank()) put("visitorData", visitor)
                    })
                })
                put("browseId", browseId)
            }.toString()

            val body = withTimeoutOrNull(8000L) {
                httpClient.post("https://music.youtube.com/youtubei/v1/browse?prettyPrint=false") {
                    contentType(ContentType.Application.Json)
                    header("User-Agent", WEB_UA)
                    header("Origin", "https://music.youtube.com")
                    header("Referer", "https://music.youtube.com/")
                    if (!visitor.isNullOrBlank()) header("X-Goog-Visitor-Id", visitor)
                    setBody(payload)
                }.bodyAsText()
            } ?: return title to out

            val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return title to out
            val headerObj = root["header"]?.jsonObject
            title = (headerObj?.get("musicResponsiveHeaderRenderer")?.jsonObject
                ?: headerObj?.get("musicDetailHeaderRenderer")?.jsonObject)
                ?.get("title")?.jsonObject?.get("runs")?.jsonArray?.firstOrNull()?.jsonObject
                ?.get("text")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()

            val seen = mutableSetOf<String>()
            fun walk(el: JsonElement) {
                when (el) {
                    is JsonArray -> el.forEach { walk(it) }
                    is JsonObject -> {
                        val mrl = el["musicResponsiveListItemRenderer"] as? JsonObject
                        if (mrl != null) {
                            val vid = (mrl["playlistItemData"]?.jsonObject?.get("videoId")?.jsonPrimitive?.contentOrNull
                                ?: mrl["overlay"]?.jsonObject?.get("musicItemThumbnailOverlayRenderer")?.jsonObject
                                    ?.get("content")?.jsonObject?.get("musicPlayButtonRenderer")?.jsonObject
                                    ?.get("playNavigationEndpoint")?.jsonObject?.get("watchEndpoint")?.jsonObject
                                    ?.get("videoId")?.jsonPrimitive?.contentOrNull)
                                ?.trim()?.takeIf { it.isNotBlank() }
                            val cols = mrl["flexColumns"]?.jsonArray
                            val tTitle = cols?.getOrNull(0)?.jsonObject
                                ?.get("musicResponsiveListItemFlexColumnRenderer")?.jsonObject
                                ?.get("text")?.jsonObject?.get("runs")?.jsonArray?.firstOrNull()?.jsonObject
                                ?.get("text")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                            val artistRuns = cols?.getOrNull(1)?.jsonObject
                                ?.get("musicResponsiveListItemFlexColumnRenderer")?.jsonObject
                                ?.get("text")?.jsonObject?.get("runs")?.jsonArray
                            val tArtist = artistRuns?.mapNotNull { runEl ->
                                val txt = (runEl as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull?.trim()
                                txt?.takeIf { it.isNotBlank() && it !in listOf("•", ",", "&", "Song", "Video") }
                            }?.firstOrNull().orEmpty()
                            val thumbs = mrl["thumbnail"]?.jsonObject?.get("musicThumbnailRenderer")?.jsonObject
                                ?.get("thumbnail")?.jsonObject?.get("thumbnails")?.jsonArray
                            val thumb = (thumbs?.lastOrNull() as? JsonObject)?.get("url")?.jsonPrimitive?.contentOrNull
                                ?: vid?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }.orEmpty()
                            if (vid != null && tTitle.isNotBlank() && !isUnavailableTrackTitle(tTitle) && seen.add(vid)) {
                                out.add(
                                    ImportedStub(
                                        title = tTitle,
                                        artist = tArtist,
                                        youtubeId = vid,
                                        thumbnailUrl = thumb
                                    )
                                )
                            }
                        }
                        val pvr = el["playlistVideoRenderer"] as? JsonObject
                        if (pvr != null) {
                            val vid = pvr["videoId"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                            val tTitle = pvr["title"]?.jsonObject?.get("runs")?.jsonArray?.firstOrNull()?.jsonObject
                                ?.get("text")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                            val tArtist = pvr["shortBylineText"]?.jsonObject?.get("runs")?.jsonArray?.firstOrNull()?.jsonObject
                                ?.get("text")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                            if (vid.isNotBlank() && tTitle.isNotBlank() && !isUnavailableTrackTitle(tTitle) && seen.add(vid)) {
                                out.add(
                                    ImportedStub(
                                        title = tTitle,
                                        artist = tArtist,
                                        youtubeId = vid,
                                        thumbnailUrl = "https://i.ytimg.com/vi/$vid/hqdefault.jpg"
                                    )
                                )
                            }
                        }
                        el.values.forEach { walk(it) }
                    }
                    else -> Unit
                }
            }
            walk(root)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {}
        return title to out
    }

    private suspend fun fetchGenericWebPlaylistStubs(url: String): Pair<String, List<ImportedStub>> {
        var title = ""
        val out = mutableListOf<ImportedStub>()
        try {
            val html = withTimeoutOrNull(7500L) {
                httpClient.get(url) { header("User-Agent", WEB_UA) }.bodyAsText()
            }.orEmpty()
            title = Regex("""<title>([^<]+)</title>""", RegexOption.IGNORE_CASE).find(html)
                ?.groupValues?.getOrNull(1)
                ?.let(::decodeHtmlEntities)
                ?.replace(Regex("""\s*[-|•]\s*(?:Apple Music|JioSaavn|SoundCloud).*$""", RegexOption.IGNORE_CASE), "")
                ?.trim().orEmpty()

            fun extractLdItems(el: JsonElement) {
                when (el) {
                    is JsonArray -> el.forEach { extractLdItems(it) }
                    is JsonObject -> {
                        (el["@graph"] as? JsonArray)?.let { graph -> extractLdItems(graph) }
                        val items = (el["track"] as? JsonArray) ?: (el["itemListElement"] as? JsonArray)
                        if (items != null) {
                            for (entry in items) {
                                val item = entry as? JsonObject ?: continue
                                val nestedItem = item["item"] as? JsonObject
                                val name = (item["name"] as? JsonPrimitive)?.contentOrNull
                                    ?: (nestedItem?.get("name") as? JsonPrimitive)?.contentOrNull
                                val artistEl = item["byArtist"] ?: nestedItem?.get("byArtist")
                                val artist = when (artistEl) {
                                    is JsonObject -> (artistEl["name"] as? JsonPrimitive)?.contentOrNull
                                    is JsonArray -> (artistEl.firstOrNull() as? JsonObject)?.get("name")?.let { (it as? JsonPrimitive)?.contentOrNull }
                                    else -> null
                                }.orEmpty()
                                if (!name.isNullOrBlank()) {
                                    out.add(
                                        ImportedStub(
                                            title = decodeHtmlEntities(name.trim()),
                                            artist = decodeHtmlEntities(artist.trim())
                                        )
                                    )
                                }
                            }
                        }
                    }
                    else -> Unit
                }
            }

            val ldMatches = Regex("""<script[^>]*type="application/ld\+json"[^>]*>([\s\S]*?)</script>""", RegexOption.IGNORE_CASE)
                .findAll(html)
            for (m in ldMatches) {
                val parsed = runCatching { json.parseToJsonElement(m.groupValues[1]) }.getOrNull() ?: continue
                extractLdItems(parsed)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {}
        return title to out
    }

    private fun parseRawTextCsvOrM3u(raw: String, fallbackName: String): Triple<String, String, List<ImportedStub>> {
        val lines = raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return Triple(fallbackName, "Song List", emptyList())

        if (raw.startsWith("{") || raw.startsWith("[")) {
            runCatching {
                val parsed = json.parseToJsonElement(raw)
                val arr = when (parsed) {
                    is JsonArray -> parsed
                    is JsonObject -> (parsed["tracks"] as? JsonArray)
                        ?: parsed["playlists"]?.jsonArray?.firstOrNull()?.jsonObject?.get("tracks")?.jsonArray
                    else -> null
                }
                if (arr != null && arr.isNotEmpty()) {
                    val stubs = arr.mapNotNull { el ->
                        val o = el as? JsonObject ?: return@mapNotNull null
                        val t = o["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                        if (t.isBlank()) return@mapNotNull null
                        val durSec = (o["durationSeconds"] as? JsonPrimitive)?.doubleOrNull?.toInt()
                            ?: (o["duration"] as? JsonPrimitive)?.doubleOrNull?.toInt()
                            ?: 210
                        ImportedStub(
                            title = t,
                            artist = (o["artist"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty(),
                            album = (o["album"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty(),
                            durationSec = durSec.takeIf { it > 0 } ?: 210,
                            youtubeId = (o["youtubeId"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty(),
                            thumbnailUrl = (o["thumbnailUrl"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                        )
                    }
                    if (stubs.isNotEmpty()) return Triple(fallbackName, "JSON Backup", stubs)
                }
            }
        }

        if (lines.any { it.startsWith("#EXTINF:") || it.equals("#EXTM3U", ignoreCase = true) }) {
            val playlistTitleLine = lines.firstOrNull { it.startsWith("#PLAYLIST:") }
            val resolvedPlaylistName = playlistTitleLine
                ?.removePrefix("#PLAYLIST:")
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: fallbackName
            val ytUrlRegex = Regex("""(?:v=|youtu\.be/)([A-Za-z0-9_-]{11})""")
            val stubs = mutableListOf<ImportedStub>()
            for (i in lines.indices) {
                val line = lines[i]
                if (!line.startsWith("#EXTINF:")) continue
                val commaIdx = line.indexOf(',')
                if (commaIdx == -1) continue
                val meta = line.substring(8, commaIdx).trim()
                val durSec = meta.split(Regex("""\s+""")).firstOrNull()?.toIntOrNull()?.takeIf { it > 0 } ?: 210
                val label = line.substring(commaIdx + 1).trim()
                val nextLine = if (i + 1 < lines.size && !lines[i + 1].startsWith("#")) lines[i + 1] else ""
                val extractedYtId = ytUrlRegex.find(nextLine)?.groupValues?.getOrNull(1).orEmpty()
                val parts = label.split(Regex("""\s+[-–—]\s+"""), limit = 2)
                if (parts.size == 2) {
                    stubs.add(
                        ImportedStub(
                            title = parts[1].trim(),
                            artist = parts[0].trim(),
                            durationSec = durSec,
                            youtubeId = extractedYtId
                        )
                    )
                } else if (label.isNotBlank()) {
                    stubs.add(
                        ImportedStub(
                            title = label,
                            durationSec = durSec,
                            youtubeId = extractedYtId
                        )
                    )
                }
            }
            if (stubs.isNotEmpty()) return Triple(resolvedPlaylistName, "M3U Playlist", stubs)
        }

        if (lines.size >= 2 && lines.first().contains(",")) {
            val header = splitCsvLine(lines.first()).map { it.lowercase() }
            val titleIdx = header.indexOfFirst { "track name" in it || it == "title" || it == "song" || it == "name" }
            val artistIdx = header.indexOfFirst { "artist" in it }
            if (titleIdx != -1) {
                val stubs = lines.drop(1).mapNotNull { line ->
                    val cols = splitCsvLine(line)
                    val t = cols.getOrNull(titleIdx)?.trim().orEmpty()
                    if (t.isBlank()) null
                    else ImportedStub(
                        title = t,
                        artist = cols.getOrNull(artistIdx)?.split(";")?.firstOrNull()?.trim().orEmpty()
                    )
                }
                if (stubs.isNotEmpty()) return Triple(fallbackName, "CSV Export", stubs)
            }
        }

        val stubs = mutableListOf<ImportedStub>()
        for (line in lines) {
            if (line.startsWith("#") || line.startsWith("http")) continue
            val clean = line.replace(Regex("""^\d+[.)]\s+"""), "").trim()
            if (clean.isBlank()) continue
            val parts = clean.split(Regex("""\s+[-–—|]\s+"""), limit = 2)
            if (parts.size == 2) {
                stubs.add(ImportedStub(title = parts[0].trim(), artist = parts[1].trim()))
            } else {
                val byMatch = Regex("""^(.+?)\s+\bby\b\s+(.+)$""", RegexOption.IGNORE_CASE).find(clean)
                if (byMatch != null) {
                    stubs.add(ImportedStub(title = byMatch.groupValues[1].trim(), artist = byMatch.groupValues[2].trim()))
                } else {
                    stubs.add(ImportedStub(title = clean))
                }
            }
        }
        return Triple(fallbackName, "Song List", stubs)
    }

    private fun splitCsvLine(line: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            if (ch == '"') {
                if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                    cur.append('"')
                    i++
                } else {
                    inQuotes = !inQuotes
                }
            } else if (ch == ',' && !inQuotes) {
                out.add(cur.toString().trim())
                cur.clear()
            } else {
                cur.append(ch)
            }
            i++
        }
        out.add(cur.toString().trim())
        return out
    }

    private suspend fun resolveStubsToMusicTracks(
        stubs: List<ImportedStub>,
        playlistName: String,
        sourcePlatform: String
    ): List<MusicTrack> = coroutineScope {
        val innerTube = MusicApplication.instance.innerTubeService
        val maxResolve = minOf(stubs.size, 45)
        val out = mutableListOf<MusicTrack>()

        stubs.chunked(4).forEachIndexed { chunkIdx, batch ->
            val deferred = batch.mapIndexed { idxInChunk, stub ->
                async {
                    val absIdx = chunkIdx * 4 + idxInChunk
                    val cleanStubVid = stub.youtubeId.trim().removePrefix("ytm_")
                    if (cleanStubVid.isNotBlank()) {
                        return@async MusicTrack(
                            id = cleanStubVid,
                            youtubeId = cleanStubVid,
                            title = stub.title,
                            artist = stub.artist.ifBlank { "YouTube Music" },
                            album = stub.album.ifBlank { playlistName },
                            durationSeconds = stub.durationSec.toLong(),
                            thumbnailUrl = stub.thumbnailUrl.ifBlank {
                                "https://i.ytimg.com/vi/$cleanStubVid/hqdefault.jpg"
                            }
                        )
                    }
                    if (absIdx < maxResolve) {
                        val query = "${stub.title} ${stub.artist}".trim()
                        val match = try {
                            innerTube.searchTracks(query).firstOrNull()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                        if (match != null) {
                            val normVid = match.youtubeId.ifBlank { match.id }.trim().removePrefix("ytm_")
                            return@async match.copy(
                                id = normVid.ifBlank { match.id },
                                youtubeId = normVid.ifBlank { match.youtubeId },
                                title = stub.title.ifBlank { match.title },
                                artist = stub.artist.ifBlank { match.artist },
                                album = stub.album.ifBlank { match.album.ifBlank { playlistName } }
                            )
                        }
                    }
                    MusicTrack(
                        id = "imp_${UUID.randomUUID().toString().take(8)}",
                        youtubeId = "",
                        title = stub.title,
                        artist = stub.artist.ifBlank { sourcePlatform },
                        album = stub.album.ifBlank { playlistName },
                        durationSeconds = stub.durationSec.toLong()
                    )
                }
            }
            out.addAll(deferred.awaitAll())
        }
        val seenIds = mutableSetOf<String>()
        out.filter { track -> seenIds.add(track.id) }
    }
}
