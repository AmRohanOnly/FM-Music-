import Foundation
import Darwin

struct BrowseCardItem: Identifiable, Hashable {
    let id: String
    let title: String
    let subtitle: String
    let browseId: String
    let thumbnailUrl: String
}

struct ArtistDetailResult {
    let name: String
    let browseId: String
    let description: String
    let subscriberCount: String
    let thumbnailUrl: String
    let topSongs: [MusicTrack]
    let albums: [BrowseCardItem]
    let singles: [BrowseCardItem]
}

struct AlbumDetailResult {
    let title: String
    let artist: String
    let browseId: String
    let subtitle: String
    let description: String
    let thumbnailUrl: String
    let tracks: [MusicTrack]
}

enum BrowseDestination: Identifiable, Hashable {
    case artist(name: String, browseId: String = "")
    case album(title: String, artist: String, browseId: String = "")

    var id: String {
        switch self {
        case .artist(let name, let browseId):
            return "artist_\(browseId)_\(name)"
        case .album(let title, let artist, let browseId):
            return "album_\(browseId)_\(title)_\(artist)"
        }
    }
}

@MainActor
final class InnerTubeClientService: ObservableObject {
    static let shared = InnerTubeClientService()

    @Published private(set) var sessionState = VisitorSessionState()

    private let streamCache = BoundedMemoryCache<String, PlayerStreamInfo>(maxEntries: 120)
    private let suggestionsCache = BoundedMemoryCache<String, [MusicTrack]>(maxEntries: 80, ttlSeconds: 20 * 60)
    private let searchAutocompleteCache = BoundedMemoryCache<String, [String]>(maxEntries: 100, ttlSeconds: 10 * 60)
    private let artistDetailCache = BoundedMemoryCache<String, ArtistDetailResult>(maxEntries: 40, ttlSeconds: 20 * 60)
    private let albumDetailCache = BoundedMemoryCache<String, AlbumDetailResult>(maxEntries: 40, ttlSeconds: 20 * 60)
    private let regionalChartsCache = BoundedMemoryCache<String, [MusicTrack]>(maxEntries: 8, ttlSeconds: 20 * 60)
    private var homeDiscoveryCache: [MusicTrack] = []
    private var visitorDataToken: String?
    private var hasVerifiedVisitorData = false

    let urlSession: URLSession = {
        let cfg = URLSessionConfiguration.default
        cfg.timeoutIntervalForRequest = 10
        cfg.timeoutIntervalForResource = 25
        cfg.httpMaximumConnectionsPerHost = 8
        cfg.requestCachePolicy = .reloadIgnoringLocalCacheData
        return URLSession(configuration: cfg)
    }()

    private static let webUserAgent =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_6) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Safari/605.1.15"

    private init() {
        startVisitorSession()
    }

    func startVisitorSession() {
        let randomPart = UUID().uuidString.replacingOccurrences(of: "-", with: "").prefix(11)
        let fallback = "Cgt\(randomPart.uppercased())"
        if visitorDataToken == nil {
            visitorDataToken = fallback
        }
        sessionState = VisitorSessionState(
            isInitialized: true,
            visitorData: visitorDataToken,
            clientName: "WEB_REMIX",
            clientVersion: "1.20260707.12.00",
            isPublicBrowsingActive: true,
            statusMessage: "Visitor session active"
        )
        Task.detached { [weak self] in
            _ = await self?.ensureRealVisitorData()
        }
    }

    @discardableResult
    func ensureRealVisitorData() async -> String? {
        if hasVerifiedVisitorData, let existing = visitorDataToken, !existing.isEmpty {
            return existing
        }
        guard let url = URL(string: "https://music.youtube.com/sw.js_data") else { return visitorDataToken }
        var req = URLRequest(url: url, timeoutInterval: 4.5)
        req.setValue(Self.webUserAgent, forHTTPHeaderField: "User-Agent")
        req.setValue("https://music.youtube.com/", forHTTPHeaderField: "Referer")

        do {
            let (data, resp) = try await urlSession.data(for: req)
            guard (resp as? HTTPURLResponse)?.statusCode == 200,
                  let text = String(data: data, encoding: .utf8) else {
                return visitorDataToken
            }
            if let regex = try? NSRegularExpression(pattern: #""(Cg[a-zA-Z0-9_%-]{10,})""#),
               let match = regex.firstMatch(in: text, range: NSRange(text.startIndex..<text.endIndex, in: text)),
               let range = Range(match.range(at: 1), in: text) {
                let token = String(text[range])
                visitorDataToken = token
                hasVerifiedVisitorData = true
                sessionState.visitorData = token
                return token
            }
        } catch {
            // Keep generated fallback visitor token
        }
        return visitorDataToken
    }

    // MARK: - Search & Discovery

    func fetchHomeDiscoveryTracks(forceRefresh: Bool = false) async -> [MusicTrack] {
        if !forceRefresh, !homeDiscoveryCache.isEmpty {
            return homeDiscoveryCache
        }
        var combined: [MusicTrack] = []
        var seen = Set<String>()
        for q in ["trending music hits", "popular new songs"] {
            let found = await searchTracks(q)
            for item in found where !item.youtubeId.isEmpty && !seen.contains(item.youtubeId) {
                seen.insert(item.youtubeId)
                combined.append(item)
            }
            if combined.count >= 16 { break }
        }
        if !combined.isEmpty {
            homeDiscoveryCache = combined
        }
        return combined
    }

    func fetchMoodTracks(mood: String) async -> [MusicTrack] {
        let query: String
        switch mood.lowercased() {
        case "hindi hits": query = "bollywood top hits hindi songs"
        case "chill": query = "chill lofi indie acoustic hits"
        case "indie": query = "indian indie pop acoustic songs"
        case "focus": query = "deep focus instrumental study music"
        case "workout": query = "high energy workout gym music hits"
        case "new releases": query = "latest new music releases 2026"
        default: query = "\(mood) music hits"
        }
        return await searchTracks(query, vibeLabel: mood)
    }

    func searchTracks(_ rawQuery: String, vibeLabel: String = "Top hits") async -> [MusicTrack] {
        let q = rawQuery.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !q.isEmpty else { return [] }
        let visitor = await ensureRealVisitorData()

        var payload: [String: Any] = [
            "context": [
                "client": [
                    "clientName": "WEB_REMIX",
                    "clientVersion": "1.20260707.12.00",
                    "hl": "en",
                    "gl": "US",
                    "visitorData": visitor ?? ""
                ]
            ],
            "query": q,
            "params": "EgWKAQIIAWoMEAMQBBAJEAoQBRAV"
        ]

        if let data = await postJSON(
            urlString: "https://music.youtube.com/youtubei/v1/search?prettyPrint=false",
            body: payload,
            clientNameHeader: "67",
            clientVersionHeader: "1.20260707.12.00",
            visitor: visitor
        ) {
            let parsed = parseYtmSearchResponse(data: data, vibe: vibeLabel)
            if !parsed.isEmpty {
                return parsed
            }
        }

        // Broad search fallback without strict songs params
        payload.removeValue(forKey: "params")
        if let data = await postJSON(
            urlString: "https://music.youtube.com/youtubei/v1/search?prettyPrint=false",
            body: payload,
            clientNameHeader: "67",
            clientVersionHeader: "1.20260707.12.00",
            visitor: visitor
        ) {
            return parseYtmSearchResponse(data: data, vibe: vibeLabel)
        }

        return []
    }

    // MARK: - Up Next / Radio

    func fetchUpNextSuggestions(
        videoId: String,
        seedTrack: MusicTrack? = nil,
        tunerMode: RadioTunerMode = .all
    ) async -> [MusicTrack] {
        let cleanId = videoId.trimmingCharacters(in: .whitespacesAndNewlines)
        let cacheKey = "\(cleanId)::\(tunerMode.rawValue)"
        if let cached = suggestionsCache.get(cacheKey), !cached.isEmpty {
            return cached
        }

        let store = LibraryStore.shared
        var collected: [MusicTrack] = []
        var seen = Set<String>()
        if !cleanId.isEmpty { seen.insert(cleanId) }

        if tunerMode == .familiar {
            let localPool = store.favoriteTracks + store.recentlyPlayed
            let seedArtist = seedTrack?.artist.lowercased() ?? ""
            let prioritized = localPool.sorted { a, b in
                let aMatch = !seedArtist.isEmpty && a.artist.lowercased().contains(seedArtist)
                let bMatch = !seedArtist.isEmpty && b.artist.lowercased().contains(seedArtist)
                if aMatch != bMatch { return aMatch }
                return store.playCount(for: a.id) > store.playCount(for: b.id)
            }
            for t in prioritized where !t.youtubeId.isEmpty && seen.insert(t.youtubeId).inserted {
                collected.append(t)
                if collected.count >= 14 { break }
            }
        }

        if cleanId.isEmpty {
            let fallbackQuery: String
            if let artist = seedTrack?.artist, !artist.isEmpty {
                fallbackQuery = tunerMode == .all ? "\(artist) top songs" : "\(artist) \(tunerMode.searchHint)"
            } else {
                fallbackQuery = tunerMode == .all ? "trending music hits" : tunerMode.searchHint
            }
            let searched = await searchTracks(fallbackQuery, vibeLabel: seedTrack?.vibe ?? "Radio")
            for t in searched where !t.youtubeId.isEmpty && seen.insert(t.youtubeId).inserted {
                collected.append(t)
                if collected.count >= 20 { break }
            }
            if !collected.isEmpty {
                suggestionsCache.set(cacheKey, value: collected)
            }
            return collected
        }

        let visitor = await ensureRealVisitorData()
        let payload: [String: Any] = [
            "context": [
                "client": [
                    "clientName": "WEB_REMIX",
                    "clientVersion": "1.20260707.12.00",
                    "hl": "en",
                    "gl": "US",
                    "visitorData": visitor ?? ""
                ]
            ],
            "videoId": cleanId,
            "playlistId": "RDAMVM\(cleanId)",
            "isAudioOnly": true,
            "enablePersistentPlaylistPanel": true
        ]

        var nextList: [MusicTrack] = []
        if let data = await postJSON(
            urlString: "https://music.youtube.com/youtubei/v1/next?prettyPrint=false",
            body: payload,
            clientNameHeader: "67",
            clientVersionHeader: "1.20260707.12.00",
            visitor: visitor
        ) {
            nextList = parseUpNextResponse(data: data, excludeVideoId: cleanId)
        }

        if tunerMode != .all && tunerMode != .familiar {
            let baseSubject = !(seedTrack?.artist ?? "").isEmpty
                ? (seedTrack?.artist ?? "")
                : (seedTrack?.vibe ?? "music")
            let tunedQuery = "\(baseSubject) \(tunerMode.searchHint)".trimmingCharacters(in: .whitespacesAndNewlines)
            let tuned = await searchTracks(tunedQuery, vibeLabel: tunerMode.displayName)
            let historyIds = Set(store.recentlyPlayed.map(\.youtubeId) + store.favoriteTracks.map(\.youtubeId))
            let filteredTuned = tunerMode == .discover
                ? tuned.filter { !historyIds.contains($0.youtubeId) }
                : tuned
            for t in (filteredTuned.isEmpty ? tuned : filteredTuned) where !t.youtubeId.isEmpty && seen.insert(t.youtubeId).inserted {
                collected.append(t)
                if collected.count >= 16 { break }
            }
        }

        for t in nextList {
            if tunerMode == .discover {
                let historyIds = Set(store.recentlyPlayed.map(\.youtubeId))
                if historyIds.contains(t.youtubeId) && collected.count >= 6 { continue }
            }
            if seen.insert(t.youtubeId).inserted {
                collected.append(t)
                if collected.count >= 24 { break }
            }
        }

        if collected.count < 8, let seedTrack {
            let fallbackQuery = !seedTrack.artist.isEmpty ? "\(seedTrack.artist) songs mix" : "\(seedTrack.title) mix"
            let searched = await searchTracks(fallbackQuery, vibeLabel: seedTrack.vibe)
            for t in searched where !t.youtubeId.isEmpty && seen.insert(t.youtubeId).inserted {
                collected.append(t)
                if collected.count >= 20 { break }
            }
        }

        if !collected.isEmpty {
            suggestionsCache.set(cacheKey, value: collected)
        }
        return collected
    }

    // MARK: - Live Regional Charts

    func fetchRegionalCharts(regionCode: String) async -> [MusicTrack] {
        let normalized = regionCode.uppercased()
        let code = ["IN", "US", "GB", "ZZ"].contains(normalized) ? normalized : "ZZ"
        if let cached = regionalChartsCache.get(code), !cached.isEmpty {
            return cached
        }

        let regionLabel: String
        switch code {
        case "IN": regionLabel = "India"
        case "US": regionLabel = "US"
        case "GB": regionLabel = "UK"
        default: regionLabel = "Global"
        }
        let gl = code == "ZZ" ? "US" : code
        let visitor = await ensureRealVisitorData()
        let payload: [String: Any] = [
            "context": [
                "client": [
                    "clientName": "WEB_REMIX",
                    "clientVersion": "1.20260707.12.00",
                    "hl": "en",
                    "gl": gl,
                    "visitorData": visitor ?? ""
                ]
            ],
            "browseId": "FEmusic_charts"
        ]

        var collected: [MusicTrack] = []
        var seen = Set<String>()
        if let data = await postJSON(
            urlString: "https://music.youtube.com/youtubei/v1/browse?prettyPrint=false",
            body: payload,
            clientNameHeader: "67",
            clientVersionHeader: "1.20260707.12.00",
            visitor: visitor
        ),
        let root = try? JSONSerialization.jsonObject(with: data) {
            var renderers: [[String: Any]] = []
            collectDicts(forKey: "musicResponsiveListItemRenderer", in: root, into: &renderers)
            for item in renderers {
                if let parsed = parseBrowseTrack(
                    item,
                    defaultArtist: "\(regionLabel) Charts",
                    defaultAlbum: "\(regionLabel) Charts",
                    defaultThumb: ""
                ),
                !parsed.youtubeId.isEmpty,
                seen.insert(parsed.youtubeId).inserted {
                    collected.append(parsed)
                    if collected.count >= 24 { break }
                }
            }
        }

        if collected.count < 6 {
            let fallbackQuery: String
            switch code {
            case "IN": fallbackQuery = "top 50 india hindi punjabi hits"
            case "US": fallbackQuery = "billboard hot 100 us top hits"
            case "GB": fallbackQuery = "uk top 40 official charts hits"
            default: fallbackQuery = "global top 50 songs hits"
            }
            let searched = await searchTracks(fallbackQuery, vibeLabel: "\(regionLabel) Charts")
            for t in searched where !t.youtubeId.isEmpty && seen.insert(t.youtubeId).inserted {
                collected.append(t)
                if collected.count >= 20 { break }
            }
        }

        if !collected.isEmpty {
            regionalChartsCache.set(code, value: collected)
        }
        return collected
    }

    // MARK: - Stream Extraction (iOS AVPlayer Native Formats: AAC/MP4 Priority)

    func extractPlayerStream(videoId: String, forceRefresh: Bool = false) async -> PlayerStreamInfo? {
        let cleanId = videoId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanId.isEmpty,
              !cleanId.hasPrefix("local_"),
              !cleanId.hasPrefix("uploaded_") else {
            return nil
        }

        if !forceRefresh, let cached = streamCache.get(cleanId), !cached.isExpired {
            return cached
        }
        streamCache.remove(cleanId)

        let visitor = await ensureRealVisitorData()

        struct ClientProfile {
            let label: String
            let endpointUrl: String
            let clientName: String
            let clientVersion: String
            let clientId: String
            let userAgent: String
            let extraFields: [String: String]
            let allowProgressiveFallback: Bool
        }

        let profiles: [ClientProfile] = [
            ClientProfile(
                label: "InnerTube (VISIONOS 0.1)",
                endpointUrl: "https://music.youtube.com/youtubei/v1/player?prettyPrint=false",
                clientName: "VISIONOS",
                clientVersion: "0.1",
                clientId: "101",
                userAgent: "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_6) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Safari/605.1.15",
                extraFields: [
                    "osName": "VISION_OS",
                    "osVersion": "1.3",
                    "deviceMake": "Apple",
                    "deviceModel": "RealityDevice14,1",
                    "platform": "MOBILE"
                ],
                allowProgressiveFallback: false
            ),
            ClientProfile(
                label: "InnerTube (VISIONOS 1.02)",
                endpointUrl: "https://music.youtube.com/youtubei/v1/player?prettyPrint=false",
                clientName: "VISIONOS",
                clientVersion: "1.02",
                clientId: "101",
                userAgent: "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15",
                extraFields: [
                    "osName": "visionOS",
                    "osVersion": "26.5.23O471",
                    "deviceMake": "Apple",
                    "deviceModel": "RealityDevice17,1"
                ],
                allowProgressiveFallback: true
            ),
            ClientProfile(
                label: "InnerTube (IOS)",
                endpointUrl: "https://music.youtube.com/youtubei/v1/player?prettyPrint=false",
                clientName: "IOS",
                clientVersion: "20.10.4",
                clientId: "5",
                userAgent: "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X)",
                extraFields: [
                    "osName": "iOS",
                    "osVersion": "18.3.2.22D82",
                    "deviceMake": "Apple",
                    "deviceModel": "iPhone16,2",
                    "platform": "MOBILE"
                ],
                allowProgressiveFallback: true
            )
        ]

        let orderedProfiles = forceRefresh ? Array(profiles.dropFirst() + profiles.prefix(1)) : profiles

        for profile in orderedProfiles {
            var clientDict: [String: Any] = [
                "clientName": profile.clientName,
                "clientVersion": profile.clientVersion,
                "hl": "en",
                "gl": "US"
            ]
            for (k, v) in profile.extraFields {
                clientDict[k] = v
            }
            if let visitor, !visitor.isEmpty {
                clientDict["visitorData"] = visitor
            }

            let body: [String: Any] = [
                "context": ["client": clientDict],
                "videoId": cleanId,
                "contentCheckOk": true,
                "racyCheckOk": true
            ]

            guard let url = URL(string: profile.endpointUrl),
                  let jsonData = try? JSONSerialization.data(withJSONObject: body) else {
                continue
            }

            var req = URLRequest(url: url, timeoutInterval: 6.0)
            req.httpMethod = "POST"
            req.httpBody = jsonData
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
            req.setValue(profile.userAgent, forHTTPHeaderField: "User-Agent")
            req.setValue("1", forHTTPHeaderField: "X-Goog-Api-Format-Version")
            req.setValue(profile.clientId, forHTTPHeaderField: "X-YouTube-Client-Name")
            req.setValue(profile.clientVersion, forHTTPHeaderField: "X-YouTube-Client-Version")
            req.setValue("https://music.youtube.com", forHTTPHeaderField: "Origin")
            req.setValue("https://music.youtube.com/", forHTTPHeaderField: "Referer")
            if let visitor, !visitor.isEmpty {
                req.setValue(visitor, forHTTPHeaderField: "X-Goog-Visitor-Id")
            }

            if let (data, resp) = try? await urlSession.data(for: req),
               (resp as? HTTPURLResponse)?.statusCode == 200,
               let info = parsePlayerResponse(
                    data: data,
                    videoId: cleanId,
                    sourceLabel: profile.label,
                    userAgent: profile.userAgent,
                    allowProgressiveFallback: profile.allowProgressiveFallback
               ) {
                streamCache.set(cleanId, value: info)
                return info
            }
        }

        // Piped fallback prioritizing M4A/AAC compatible with AVPlayer
        if let piped = await extractFromPipedFallback(videoId: cleanId) {
            streamCache.set(cleanId, value: piped)
            return piped
        }
        return nil
    }

    private func parsePlayerResponse(
        data: Data,
        videoId: String,
        sourceLabel: String,
        userAgent: String,
        allowProgressiveFallback: Bool
    ) -> PlayerStreamInfo? {
        guard let root = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
              let streaming = root["streamingData"] as? [String: Any] else {
            return nil
        }

        let expiresSec = Int64("\(streaming["expiresInSeconds"] ?? "21600")") ?? 21600
        let adaptive = (streaming["adaptiveFormats"] as? [[String: Any]]) ?? []
        let progressive = (streaming["formats"] as? [[String: Any]]) ?? []

        // iOS AVPlayer natively supports MP4/AAC/ALAC/MP3; prioritize audio/mp4 first, skip Opus/WebM unless nothing else
        let audioCandidates = adaptive
            .filter { item in
                guard let url = item["url"] as? String, url.hasPrefix("http") else { return false }
                let mime = (item["mimeType"] as? String ?? "").lowercased()
                return mime.hasPrefix("audio/") && !mime.contains("webm") && !mime.contains("opus")
            }
            .sorted { a, b in
                let aMp4 = (a["mimeType"] as? String ?? "").lowercased().contains("mp4") ? 1 : 0
                let bMp4 = (b["mimeType"] as? String ?? "").lowercased().contains("mp4") ? 1 : 0
                if aMp4 != bMp4 { return bMp4 > aMp4 }
                let brA = (a["bitrate"] as? Int) ?? 0
                let brB = (b["bitrate"] as? Int) ?? 0
                return brA > brB
            }

        if let best = audioCandidates.first, let rawUrl = best["url"] as? String {
            let mime = (best["mimeType"] as? String) ?? "audio/mp4; codecs=\"mp4a.40.2\""
            let bitrate = (best["bitrate"] as? Int) ?? 128000
            let contentLen = Int64("\(best["contentLength"] ?? "0")") ?? 0
            return PlayerStreamInfo(
                videoId: videoId,
                streamUrl: rawUrl,
                mimeType: mime,
                bitrate: bitrate,
                contentLength: contentLen,
                expiresInSeconds: expiresSec,
                source: sourceLabel,
                headers: ["User-Agent": userAgent],
                extractedAtDate: Date()
            )
        }

        if allowProgressiveFallback {
            let mp4Fallback = progressive
                .filter { item in
                    guard let url = item["url"] as? String, url.hasPrefix("http") else { return false }
                    let mime = (item["mimeType"] as? String ?? "").lowercased()
                    return mime.contains("mp4")
                }
                .sorted { ($0["bitrate"] as? Int ?? 0) > ($1["bitrate"] as? Int ?? 0) }
                .first
            if let best = mp4Fallback, let rawUrl = best["url"] as? String {
                return PlayerStreamInfo(
                    videoId: videoId,
                    streamUrl: rawUrl,
                    mimeType: (best["mimeType"] as? String) ?? "video/mp4",
                    bitrate: (best["bitrate"] as? Int) ?? 128000,
                    contentLength: Int64("\(best["contentLength"] ?? "0")") ?? 0,
                    expiresInSeconds: expiresSec,
                    source: "\(sourceLabel) • Progressive",
                    headers: ["User-Agent": userAgent],
                    extractedAtDate: Date()
                )
            }
        }

        if let hlsUrl = streaming["hlsManifestUrl"] as? String, hlsUrl.hasPrefix("https://") {
            return PlayerStreamInfo(
                videoId: videoId,
                streamUrl: hlsUrl,
                mimeType: "application/x-mpegURL",
                bitrate: 192000,
                contentLength: 0,
                expiresInSeconds: expiresSec,
                source: "\(sourceLabel) • HLS",
                headers: ["User-Agent": userAgent],
                extractedAtDate: Date()
            )
        }
        return nil
    }

    private func extractFromPipedFallback(videoId: String) async -> PlayerStreamInfo? {
        let instances = [
            "https://pipedapi.kavin.rocks",
            "https://pipedapi.adminforge.de"
        ]
        for host in instances {
            guard let url = URL(string: "\(host)/streams/\(videoId)") else { continue }
            var req = URLRequest(url: url, timeoutInterval: 4.5)
            req.setValue(Self.webUserAgent, forHTTPHeaderField: "User-Agent")
            guard let (data, resp) = try? await urlSession.data(for: req),
                  (resp as? HTTPURLResponse)?.statusCode == 200,
                  let root = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
                  let audioStreams = root["audioStreams"] as? [[String: Any]] else {
                continue
            }
            let candidates = audioStreams
                .filter { item in
                    guard let u = item["url"] as? String, u.hasPrefix("http") else { return false }
                    let mime = (item["mimeType"] as? String ?? "").lowercased()
                    return mime.contains("mp4") || mime.contains("m4a") || mime.contains("mpeg")
                }
                .sorted { ($0["bitrate"] as? Int ?? 0) > ($1["bitrate"] as? Int ?? 0) }
            if let best = candidates.first, let u = best["url"] as? String {
                return PlayerStreamInfo(
                    videoId: videoId,
                    streamUrl: u,
                    mimeType: (best["mimeType"] as? String) ?? "audio/mp4",
                    bitrate: (best["bitrate"] as? Int) ?? 128000,
                    contentLength: Int64("\(best["contentLength"] ?? "0")") ?? 0,
                    expiresInSeconds: 21600,
                    source: "Piped M4A Fallback",
                    headers: ["User-Agent": Self.webUserAgent],
                    extractedAtDate: Date()
                )
            }
        }
        return nil
    }

    // MARK: - HTTP & JSON Parsing Helpers

    private func postJSON(
        urlString: String,
        body: [String: Any],
        clientNameHeader: String,
        clientVersionHeader: String,
        visitor: String?
    ) async -> Data? {
        guard let url = URL(string: urlString),
              let bodyData = try? JSONSerialization.data(withJSONObject: body) else {
            return nil
        }
        var req = URLRequest(url: url, timeoutInterval: 8.0)
        req.httpMethod = "POST"
        req.httpBody = bodyData
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.setValue(Self.webUserAgent, forHTTPHeaderField: "User-Agent")
        req.setValue(clientNameHeader, forHTTPHeaderField: "X-YouTube-Client-Name")
        req.setValue(clientVersionHeader, forHTTPHeaderField: "X-YouTube-Client-Version")
        req.setValue("https://music.youtube.com", forHTTPHeaderField: "Origin")
        req.setValue("https://music.youtube.com/", forHTTPHeaderField: "Referer")
        if let visitor, !visitor.isEmpty {
            req.setValue(visitor, forHTTPHeaderField: "X-Goog-Visitor-Id")
        }
        guard let (data, resp) = try? await urlSession.data(for: req),
              (resp as? HTTPURLResponse)?.statusCode == 200 else {
            return nil
        }
        return data
    }

    private func parseYtmSearchResponse(data: Data, vibe: String) -> [MusicTrack] {
        guard let root = try? JSONSerialization.jsonObject(with: data) else { return [] }
        var items: [[String: Any]] = []
        collectDicts(forKey: "musicResponsiveListItemRenderer", in: root, into: &items)

        var out: [MusicTrack] = []
        var seen = Set<String>()
        for item in items {
            let playlistVid = (item["playlistItemData"] as? [String: Any])?["videoId"] as? String
            let overlayVid = ((((item["overlay"] as? [String: Any])?["musicItemThumbnailOverlayRenderer"] as? [String: Any])?["content"] as? [String: Any])?["musicPlayButtonRenderer"] as? [String: Any])?["playNavigationEndpoint"] as? [String: Any]
            let watchVid = (overlayVid?["watchEndpoint"] as? [String: Any])?["videoId"] as? String
            guard let vid = (playlistVid ?? watchVid)?.trimmingCharacters(in: .whitespacesAndNewlines),
                  !vid.isEmpty,
                  !seen.contains(vid) else {
                continue
            }

            let flexCols = (item["flexColumns"] as? [[String: Any]]) ?? []
            let titleRuns = ((flexCols.first?["musicResponsiveListItemFlexColumnRenderer"] as? [String: Any])?["text"] as? [String: Any])?["runs"] as? [[String: Any]] ?? []
            let title = titleRuns.compactMap { $0["text"] as? String }.joined().trimmingCharacters(in: .whitespacesAndNewlines)
            guard !title.isEmpty else { continue }

            let subRuns = flexCols.count > 1
                ? (((flexCols[1]["musicResponsiveListItemFlexColumnRenderer"] as? [String: Any])?["text"] as? [String: Any])?["runs"] as? [[String: Any]] ?? [])
                : []
            let subText = subRuns.compactMap { $0["text"] as? String }.joined().trimmingCharacters(in: .whitespacesAndNewlines)
            let (artist, album, durSec) = parseSubtitleSegments(subText)

            let thumbs = (((item["thumbnail"] as? [String: Any])?["musicThumbnailRenderer"] as? [String: Any])?["thumbnail"] as? [String: Any])?["thumbnails"] as? [[String: Any]] ?? []
            let rawThumb = (thumbs.last?["url"] as? String) ?? ""

            seen.insert(vid)
            out.append(MusicTrack(
                id: "ytm_\(vid)",
                title: title,
                artist: artist,
                album: album,
                durationSeconds: durSec,
                vibe: vibe,
                youtubeId: vid,
                thumbnailUrl: rawThumb
            ))
            if out.count >= 25 { break }
        }
        return out
    }

    private func parseUpNextResponse(data: Data, excludeVideoId: String) -> [MusicTrack] {
        guard let root = try? JSONSerialization.jsonObject(with: data) else { return [] }
        var panels: [[String: Any]] = []
        collectDicts(forKey: "playlistPanelVideoRenderer", in: root, into: &panels)

        var out: [MusicTrack] = []
        var seen = Set<String>([excludeVideoId])
        for item in panels {
            guard let vid = (item["videoId"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines),
                  !vid.isEmpty, !seen.contains(vid) else {
                continue
            }
            let titleRuns = ((item["title"] as? [String: Any])?["runs"] as? [[String: Any]]) ?? []
            let title = titleRuns.compactMap { $0["text"] as? String }.joined().trimmingCharacters(in: .whitespacesAndNewlines)
            guard !title.isEmpty else { continue }

            let bylineRuns = ((item["longBylineText"] as? [String: Any])?["runs"] as? [[String: Any]])
                ?? ((item["shortBylineText"] as? [String: Any])?["runs"] as? [[String: Any]]) ?? []
            let bylineText = bylineRuns.compactMap { $0["text"] as? String }.joined()
            let lengthRuns = ((item["lengthText"] as? [String: Any])?["runs"] as? [[String: Any]]) ?? []
            let durStr = lengthRuns.compactMap { $0["text"] as? String }.joined()
            let (artist, album, parsedDur) = parseSubtitleSegments(durStr.isEmpty ? bylineText : "\(bylineText) • \(durStr)")

            let thumbs = ((item["thumbnail"] as? [String: Any])?["thumbnails"] as? [[String: Any]]) ?? []
            let rawThumb = (thumbs.last?["url"] as? String) ?? ""

            seen.insert(vid)
            out.append(MusicTrack(
                id: "ytm_\(vid)",
                title: title,
                artist: artist,
                album: album,
                durationSeconds: parsedDur,
                vibe: "Up Next",
                youtubeId: vid,
                thumbnailUrl: rawThumb
            ))
            if out.count >= 24 { break }
        }
        return out
    }

    private func parseSubtitleSegments(_ raw: String) -> (artist: String, album: String, durationSeconds: Int) {
        var segments = raw.components(separatedBy: " • ")
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
        var durationSeconds = 210
        if let last = segments.last,
           last.range(of: #"^\d+:\d{2}(:\d{2})?$"#, options: .regularExpression) != nil {
            durationSeconds = parseDurationString(last)
            segments.removeLast()
        }
        if let first = segments.first,
           ["song", "video", "single", "ep"].contains(first.lowercased()) {
            segments.removeFirst()
        }
        let artist = segments.first ?? "YouTube Music Artist"
        let album = segments.count > 1 ? segments.dropFirst().joined(separator: " • ") : "Single"
        return (artist, album, durationSeconds)
    }

    private func parseDurationString(_ s: String) -> Int {
        let parts = s.split(separator: ":").compactMap { Int($0) }
        if parts.count == 2 { return parts[0] * 60 + parts[1] }
        if parts.count == 3 { return parts[0] * 3600 + parts[1] * 60 + parts[2] }
        return 210
    }

    // MARK: - Search Autocomplete, Artist & Album Browse

    func fetchSearchSuggestions(_ rawQuery: String) async -> [String] {
        let trimmed = rawQuery.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.count >= 2 else { return [] }
        let cacheKey = trimmed.lowercased()
        if let cached = searchAutocompleteCache.get(cacheKey) {
            return cached
        }

        let visitor = await ensureRealVisitorData()
        let payload: [String: Any] = [
            "context": [
                "client": [
                    "clientName": "WEB_REMIX",
                    "clientVersion": "1.20260707.12.00",
                    "hl": "en",
                    "gl": "US",
                    "visitorData": visitor ?? ""
                ]
            ],
            "input": trimmed
        ]

        guard let data = await postJSON(
            urlString: "https://music.youtube.com/youtubei/v1/music/get_search_suggestions?prettyPrint=false",
            body: payload,
            clientNameHeader: "67",
            clientVersionHeader: "1.20260707.12.00",
            visitor: visitor
        ),
        let root = try? JSONSerialization.jsonObject(with: data) else {
            return []
        }

        var results: [String] = []
        var seen = Set<String>()
        func addUnique(_ raw: String) {
            let clean = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !clean.isEmpty, seen.insert(clean.lowercased()).inserted, results.count < 8 else { return }
            results.append(clean)
        }

        var sugRenderers: [[String: Any]] = []
        collectDicts(forKey: "searchSuggestionRenderer", in: root, into: &sugRenderers)
        for node in sugRenderers {
            addUnique(joinRunsText(node["suggestion"] as? [String: Any]))
        }

        var listRenderers: [[String: Any]] = []
        collectDicts(forKey: "musicResponsiveListItemRenderer", in: root, into: &listRenderers)
        for node in listRenderers {
            if let cols = node["flexColumns"] as? [[String: Any]],
               let firstText = (cols.first?["musicResponsiveListItemFlexColumnRenderer"] as? [String: Any])?["text"] as? [String: Any] {
                addUnique(joinRunsText(firstText))
            }
        }

        if !results.isEmpty {
            searchAutocompleteCache.set(cacheKey, value: results)
        }
        return results
    }

    private func resolveBrowseId(query: String, kind: String) async -> String {
        let clean = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return "" }
        let visitor = await ensureRealVisitorData()
        let targetPageType = kind == "artist" ? "MUSIC_PAGE_TYPE_ARTIST" : "MUSIC_PAGE_TYPE_ALBUM"
        let filterParams = kind == "artist" ? "EgWKAQIgAWoKEAMQBBAJEAoQBQ==" : "EgWKAQIYAWoKEAMQBBAJEAoQBQ=="

        func searchOnce(params: String?) async -> String {
            var payload: [String: Any] = [
                "context": [
                    "client": [
                        "clientName": "WEB_REMIX",
                        "clientVersion": "1.20260707.12.00",
                        "hl": "en",
                        "gl": "US",
                        "visitorData": visitor ?? ""
                    ]
                ],
                "query": clean
            ]
            if let params { payload["params"] = params }
            guard let data = await postJSON(
                urlString: "https://music.youtube.com/youtubei/v1/search?prettyPrint=false",
                body: payload,
                clientNameHeader: "67",
                clientVersionHeader: "1.20260707.12.00",
                visitor: visitor
            ),
            let root = try? JSONSerialization.jsonObject(with: data) else {
                return ""
            }
            var endpoints: [[String: Any]] = []
            collectDicts(forKey: "browseEndpoint", in: root, into: &endpoints)
            for ep in endpoints {
                let bid = (ep["browseId"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                let pageType = ((ep["browseEndpointContextSupportedConfigs"] as? [String: Any])?["browseEndpointContextMusicConfig"] as? [String: Any])?["pageType"] as? String ?? ""
                if !bid.isEmpty && pageType == targetPageType {
                    return bid
                }
            }
            for ep in endpoints {
                let bid = (ep["browseId"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                if kind == "artist" && bid.hasPrefix("UC") { return bid }
                if kind == "album" && (bid.hasPrefix("MPREb_") || bid.hasPrefix("OLAK5uy_")) { return bid }
            }
            return ""
        }

        let filtered = await searchOnce(params: filterParams)
        if !filtered.isEmpty { return filtered }
        return await searchOnce(params: nil)
    }

    func browseArtist(name: String, browseId: String = "") async -> ArtistDetailResult {
        let cleanName = name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "Artist" : name.trimmingCharacters(in: .whitespacesAndNewlines)
        let cacheKey = "\(cleanName.lowercased())::\(browseId)"
        if let cached = artistDetailCache.get(cacheKey) {
            return cached
        }

        var resolvedId = browseId.trimmingCharacters(in: .whitespacesAndNewlines)
        if resolvedId.isEmpty {
            resolvedId = await resolveBrowseId(query: cleanName, kind: "artist")
        }

        var artistName = cleanName
        var description = ""
        var subscriberCount = ""
        var thumbnailUrl = ""
        var topSongs: [MusicTrack] = []
        var albums: [BrowseCardItem] = []
        var singles: [BrowseCardItem] = []

        if !resolvedId.isEmpty {
            let visitor = await ensureRealVisitorData()
            let payload: [String: Any] = [
                "context": [
                    "client": [
                        "clientName": "WEB_REMIX",
                        "clientVersion": "1.20260707.12.00",
                        "hl": "en",
                        "gl": "US",
                        "visitorData": visitor ?? ""
                    ]
                ],
                "browseId": resolvedId
            ]
            if let data = await postJSON(
                urlString: "https://music.youtube.com/youtubei/v1/browse?prettyPrint=false",
                body: payload,
                clientNameHeader: "67",
                clientVersionHeader: "1.20260707.12.00",
                visitor: visitor
            ),
            let root = try? JSONSerialization.jsonObject(with: data) {
                var immersive: [[String: Any]] = []
                var visual: [[String: Any]] = []
                collectDicts(forKey: "musicImmersiveHeaderRenderer", in: root, into: &immersive)
                collectDicts(forKey: "musicVisualHeaderRenderer", in: root, into: &visual)
                if let header = immersive.first ?? visual.first {
                    let hTitle = joinRunsText(header["title"] as? [String: Any])
                    if !hTitle.isEmpty { artistName = hTitle }
                    description = joinRunsText(header["description"] as? [String: Any])
                    let subBtn = (header["subscriptionButton"] as? [String: Any])?["subscribeButtonRenderer"] as? [String: Any]
                    subscriberCount = joinRunsText(subBtn?["subscriberCountText"] as? [String: Any])
                    thumbnailUrl = extractLargestThumbURL(header["thumbnail"] as? [String: Any])
                }

                var shelves: [[String: Any]] = []
                collectDicts(forKey: "musicShelfRenderer", in: root, into: &shelves)
                for shelf in shelves {
                    var itemNodes: [[String: Any]] = []
                    collectDicts(forKey: "musicResponsiveListItemRenderer", in: shelf, into: &itemNodes)
                    for item in itemNodes {
                        if let parsed = parseBrowseTrack(item, defaultArtist: artistName, defaultAlbum: "Top Songs", defaultThumb: thumbnailUrl),
                           !topSongs.contains(where: { $0.id == parsed.id }) {
                            topSongs.append(parsed)
                        }
                        if topSongs.count >= 15 { break }
                    }
                    if topSongs.count >= 15 { break }
                }

                var carousels: [[String: Any]] = []
                collectDicts(forKey: "musicCarouselShelfRenderer", in: root, into: &carousels)
                for carousel in carousels {
                    let headerTitle = joinRunsText(((carousel["header"] as? [String: Any])?["musicCarouselShelfBasicHeaderRenderer"] as? [String: Any])?["title"] as? [String: Any]).lowercased()
                    var cards: [[String: Any]] = []
                    collectDicts(forKey: "musicTwoRowItemRenderer", in: carousel, into: &cards)
                    for card in cards {
                        let cardBrowseId = (((card["navigationEndpoint"] as? [String: Any])?["browseEndpoint"] as? [String: Any])?["browseId"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                        let cardTitle = joinRunsText(card["title"] as? [String: Any])
                        guard !cardBrowseId.isEmpty, !cardTitle.isEmpty else { continue }
                        let cardSub = joinRunsText(card["subtitle"] as? [String: Any])
                        let cardThumb = extractLargestThumbURL(card["thumbnailRenderer"] as? [String: Any])
                        let item = BrowseCardItem(id: cardBrowseId, title: cardTitle, subtitle: cardSub, browseId: cardBrowseId, thumbnailUrl: cardThumb)
                        if headerTitle.contains("single") || headerTitle.contains("ep") {
                            if !singles.contains(where: { $0.browseId == cardBrowseId }) && singles.count < 10 {
                                singles.append(item)
                            }
                        } else if headerTitle.contains("album") || cardBrowseId.hasPrefix("MPREb_") || cardBrowseId.hasPrefix("OLAK5uy_") {
                            if !albums.contains(where: { $0.browseId == cardBrowseId }) && albums.count < 10 {
                                albums.append(item)
                            }
                        }
                    }
                }
            }
        }

        if topSongs.isEmpty {
            let searched = await searchTracks(artistName, vibeLabel: "Top Songs")
            topSongs = Array(searched.prefix(12))
            if thumbnailUrl.isEmpty {
                thumbnailUrl = topSongs.first?.thumbnailUrl ?? ""
            }
        }

        let result = ArtistDetailResult(
            name: artistName,
            browseId: resolvedId,
            description: description,
            subscriberCount: subscriberCount,
            thumbnailUrl: thumbnailUrl,
            topSongs: topSongs,
            albums: albums,
            singles: singles
        )
        artistDetailCache.set(cacheKey, value: result)
        return result
    }

    func browseAlbum(title: String, artist: String, browseId: String = "") async -> AlbumDetailResult {
        let cleanTitle = title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "Album" : title.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanArtist = artist.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "Artist" : artist.trimmingCharacters(in: .whitespacesAndNewlines)
        let cacheKey = "\(cleanTitle.lowercased())::\(cleanArtist.lowercased())::\(browseId)"
        if let cached = albumDetailCache.get(cacheKey) {
            return cached
        }

        var resolvedId = browseId.trimmingCharacters(in: .whitespacesAndNewlines)
        if resolvedId.isEmpty {
            resolvedId = await resolveBrowseId(query: "\(cleanTitle) \(cleanArtist)", kind: "album")
        }

        var albumTitle = cleanTitle
        var albumArtist = cleanArtist
        var subtitle = cleanArtist
        var description = ""
        var thumbnailUrl = ""
        var tracks: [MusicTrack] = []

        if !resolvedId.isEmpty {
            let visitor = await ensureRealVisitorData()
            let payload: [String: Any] = [
                "context": [
                    "client": [
                        "clientName": "WEB_REMIX",
                        "clientVersion": "1.20260707.12.00",
                        "hl": "en",
                        "gl": "US",
                        "visitorData": visitor ?? ""
                    ]
                ],
                "browseId": resolvedId
            ]
            if let data = await postJSON(
                urlString: "https://music.youtube.com/youtubei/v1/browse?prettyPrint=false",
                body: payload,
                clientNameHeader: "67",
                clientVersionHeader: "1.20260707.12.00",
                visitor: visitor
            ),
            let root = try? JSONSerialization.jsonObject(with: data) {
                var respHeaders: [[String: Any]] = []
                var detailHeaders: [[String: Any]] = []
                collectDicts(forKey: "musicResponsiveHeaderRenderer", in: root, into: &respHeaders)
                collectDicts(forKey: "musicDetailHeaderRenderer", in: root, into: &detailHeaders)
                if let header = respHeaders.first ?? detailHeaders.first {
                    let hTitle = joinRunsText(header["title"] as? [String: Any])
                    if !hTitle.isEmpty { albumTitle = hTitle }
                    let hSub = joinRunsText(header["subtitle"] as? [String: Any])
                    let hStrap = joinRunsText(header["straplineTextOne"] as? [String: Any])
                    if !hStrap.isEmpty { albumArtist = hStrap }
                    if !hSub.isEmpty {
                        subtitle = hStrap.isEmpty ? hSub : "\(hStrap) • \(hSub)"
                    }
                    let shelfDesc = ((header["description"] as? [String: Any])?["musicDescriptionShelfRenderer"] as? [String: Any])?["description"] as? [String: Any]
                    description = joinRunsText(shelfDesc)
                    if description.isEmpty {
                        description = joinRunsText(header["description"] as? [String: Any])
                    }
                    thumbnailUrl = extractLargestThumbURL(header["thumbnail"] as? [String: Any])
                }

                var itemNodes: [[String: Any]] = []
                collectDicts(forKey: "musicResponsiveListItemRenderer", in: root, into: &itemNodes)
                for item in itemNodes {
                    if let parsed = parseBrowseTrack(item, defaultArtist: albumArtist, defaultAlbum: albumTitle, defaultThumb: thumbnailUrl),
                       !tracks.contains(where: { $0.id == parsed.id }) {
                        tracks.append(parsed)
                    }
                }
            }
        }

        if tracks.isEmpty {
            let searched = await searchTracks("\(cleanTitle) \(cleanArtist)", vibeLabel: "Album")
            tracks = searched.prefix(14).map { t in
                t.album == "Single" ? MusicTrack(id: t.id, title: t.title, artist: t.artist, album: albumTitle, durationSeconds: t.durationSeconds, vibe: t.vibe, youtubeId: t.youtubeId, thumbnailUrl: t.thumbnailUrl) : t
            }
            if thumbnailUrl.isEmpty {
                thumbnailUrl = tracks.first?.thumbnailUrl ?? ""
            }
        }

        let result = AlbumDetailResult(
            title: albumTitle,
            artist: albumArtist,
            browseId: resolvedId,
            subtitle: subtitle,
            description: description,
            thumbnailUrl: thumbnailUrl,
            tracks: tracks
        )
        albumDetailCache.set(cacheKey, value: result)
        return result
    }

    private func joinRunsText(_ dict: [String: Any]?) -> String {
        guard let dict else { return "" }
        if let runs = dict["runs"] as? [[String: Any]] {
            let joined = runs.compactMap { $0["text"] as? String }.joined().trimmingCharacters(in: .whitespacesAndNewlines)
            if !joined.isEmpty { return joined }
        }
        return (dict["simpleText"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
    }

    private func extractLargestThumbURL(_ container: [String: Any]?) -> String {
        guard let container else { return "" }
        let thumbs = (((container["musicThumbnailRenderer"] as? [String: Any])?["thumbnail"] as? [String: Any])?["thumbnails"] as? [[String: Any]])
            ?? (container["thumbnails"] as? [[String: Any]])
            ?? []
        let raw = (thumbs.last?["url"] as? String) ?? ""
        guard !raw.isEmpty else { return "" }
        let https = raw.hasPrefix("//") ? "https:\(raw)" : raw.replacingOccurrences(of: "http://", with: "https://")
        return https.replacingOccurrences(of: #"=w\d+-h\d+[^"&\s]*"#, with: "=w544-h544-l90-rj", options: .regularExpression)
    }

    private func parseBrowseTrack(_ item: [String: Any], defaultArtist: String, defaultAlbum: String, defaultThumb: String) -> MusicTrack? {
        let playlistVid = (item["playlistItemData"] as? [String: Any])?["videoId"] as? String
        let overlayVid = ((((item["overlay"] as? [String: Any])?["musicItemThumbnailOverlayRenderer"] as? [String: Any])?["content"] as? [String: Any])?["musicPlayButtonRenderer"] as? [String: Any])?["playNavigationEndpoint"] as? [String: Any]
        let watchVid = (overlayVid?["watchEndpoint"] as? [String: Any])?["videoId"] as? String
        let navVid = ((item["navigationEndpoint"] as? [String: Any])?["watchEndpoint"] as? [String: Any])?["videoId"] as? String
        guard let vid = (playlistVid ?? watchVid ?? navVid)?.trimmingCharacters(in: .whitespacesAndNewlines), !vid.isEmpty else {
            return nil
        }

        let flexCols = (item["flexColumns"] as? [[String: Any]]) ?? []
        let title = joinRunsText((flexCols.first?["musicResponsiveListItemFlexColumnRenderer"] as? [String: Any])?["text"] as? [String: Any])
        guard !title.isEmpty else { return nil }

        let subText = flexCols.count > 1
            ? joinRunsText((flexCols[1]["musicResponsiveListItemFlexColumnRenderer"] as? [String: Any])?["text"] as? [String: Any])
            : ""
        let fixedCols = (item["fixedColumns"] as? [[String: Any]]) ?? []
        let fixedDur = fixedCols.first.flatMap { joinRunsText(($0["musicResponsiveListItemFixedColumnRenderer"] as? [String: Any])?["text"] as? [String: Any]) } ?? ""
        let combinedMeta = fixedDur.isEmpty ? subText : (subText.isEmpty ? fixedDur : "\(subText) • \(fixedDur)")
        let (parsedArtist, parsedAlbum, parsedDur) = parseSubtitleSegments(combinedMeta)

        let rawThumb = extractLargestThumbURL(item["thumbnail"] as? [String: Any])
        let thumb = rawThumb.isEmpty ? defaultThumb : rawThumb

        return MusicTrack(
            id: "ytm_\(vid)",
            title: title,
            artist: parsedArtist == "YouTube Music Artist" ? defaultArtist : parsedArtist,
            album: parsedAlbum == "Single" ? defaultAlbum : parsedAlbum,
            durationSeconds: parsedDur,
            vibe: "Browse",
            youtubeId: vid,
            thumbnailUrl: thumb
        )
    }

    private func collectDicts(forKey targetKey: String, in node: Any, into out: inout [[String: Any]]) {
        if let dict = node as? [String: Any] {
            if let match = dict[targetKey] as? [String: Any] {
                out.append(match)
            }
            for (_, v) in dict {
                collectDicts(forKey: targetKey, in: v, into: &out)
            }
        } else if let arr = node as? [Any] {
            for item in arr {
                collectDicts(forKey: targetKey, in: item, into: &out)
            }
        }
    }

    // MARK: - Wi-Fi Handoff (LAN Companion Client)

    func normalizeHandoffBaseUrl(_ raw: String) -> String? {
        var trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }
        if !trimmed.lowercased().hasPrefix("http://") && !trimmed.lowercased().hasPrefix("https://") {
            trimmed = "http://\(trimmed)"
        }
        if let url = URL(string: trimmed), let host = url.host, !host.isEmpty {
            let scheme = url.scheme ?? "http"
            let port = url.port ?? 41337
            return "\(scheme)://\(host):\(port)"
        }
        return nil
    }

    func probeHandoffPeer(rawUrl: String, timeout: TimeInterval = 1.2) async -> LanPeerDevice? {
        guard let base = normalizeHandoffBaseUrl(rawUrl),
              let infoUrl = URL(string: "\(base)/api/handoff/info") else {
            return nil
        }

        var req = URLRequest(url: infoUrl, timeoutInterval: timeout)
        req.httpMethod = "GET"
        req.cachePolicy = .reloadIgnoringLocalAndRemoteCacheData

        do {
            let (data, resp) = try await urlSession.data(for: req)
            guard let http = resp as? HTTPURLResponse, (200...299).contains(http.statusCode),
                  let infoObj = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
                return nil
            }
            let enabled = (infoObj["enabled"] as? Bool) ?? true
            if !enabled { return nil }

            let name = (infoObj["deviceName"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
            let displayName = (name?.isEmpty == false ? name! : (URL(string: base)?.host ?? "FM Music Desktop"))
            let primaryUrl = (infoObj["primaryUrl"] as? String).flatMap { normalizeHandoffBaseUrl($0) } ?? base
            let platform = (infoObj["platform"] as? String) ?? "Desktop"
            let version = (infoObj["version"] as? String) ?? ""

            var title: String?
            var artist: String?
            var playing = false
            if let stateUrl = URL(string: "\(base)/api/handoff/state") {
                var sReq = URLRequest(url: stateUrl, timeoutInterval: timeout)
                sReq.cachePolicy = .reloadIgnoringLocalAndRemoteCacheData
                if let (sData, sResp) = try? await urlSession.data(for: sReq),
                   let sHttp = sResp as? HTTPURLResponse, (200...299).contains(sHttp.statusCode),
                   let sObj = try? JSONSerialization.jsonObject(with: sData) as? [String: Any] {
                    if let tObj = sObj["track"] as? [String: Any] {
                        title = tObj["title"] as? String
                        artist = tObj["artist"] as? String
                    }
                    playing = (sObj["isPlaying"] as? Bool) ?? false
                }
            }

            return LanPeerDevice(
                name: displayName,
                platform: platform,
                url: primaryUrl,
                version: version,
                currentTitle: title,
                currentArtist: artist,
                isPlaying: playing
            )
        } catch {
            return nil
        }
    }

    func discoverLanPeers() async -> [LanPeerDevice] {
        var candidates: [String] = []
        var seen = Set<String>()
        func addCandidate(_ raw: String) {
            if let norm = normalizeHandoffBaseUrl(raw), seen.insert(norm).inserted {
                candidates.append(norm)
            }
        }

        let saved = LibraryStore.shared.handoffPeerUrl
        if !saved.isEmpty {
            addCandidate(saved)
        }
        addCandidate("http://127.0.0.1:41337")

        let (prefixes, ownIps) = Self.localWiFiIPv4Subnets()
        for prefix in prefixes {
            for hostPart in 1...254 {
                let ip = "\(prefix).\(hostPart)"
                if ownIps.contains(ip) { continue }
                addCandidate("http://\(ip):41337")
            }
        }

        var results: [LanPeerDevice] = []
        var seenUrls = Set<String>()
        let chunkSize = 48
        var start = 0
        while start < candidates.count {
            let end = min(candidates.count, start + chunkSize)
            let batch = Array(candidates[start..<end])
            start = end

            let foundBatch = await withTaskGroup(of: LanPeerDevice?.self) { group in
                for candidate in batch {
                    group.addTask { [weak self] in
                        await self?.probeHandoffPeer(rawUrl: candidate, timeout: 0.6)
                    }
                }
                var batchPeers: [LanPeerDevice] = []
                for await item in group {
                    if let item { batchPeers.append(item) }
                }
                return batchPeers
            }

            for peer in foundBatch where seenUrls.insert(peer.url).inserted {
                results.append(peer)
            }
        }
        return results
    }

    func sendHandoffPlay(
        peerUrl: String,
        track: MusicTrack,
        queue: [MusicTrack],
        positionSeconds: Double,
        deviceName: String = "iPhone FM Music"
    ) async -> Bool {
        guard let base = normalizeHandoffBaseUrl(peerUrl),
              let url = URL(string: "\(base)/api/handoff/play") else {
            return false
        }
        let body: [String: Any] = [
            "track": Self.trackToHandoffDict(track),
            "queue": Array(queue.prefix(50)).map { Self.trackToHandoffDict($0) },
            "positionSec": Int(max(0, positionSeconds)),
            "sourceDevice": deviceName
        ]
        guard let bodyData = try? JSONSerialization.data(withJSONObject: body) else { return false }
        var req = URLRequest(url: url, timeoutInterval: 4.5)
        req.httpMethod = "POST"
        req.httpBody = bodyData
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        do {
            let (_, resp) = try await urlSession.data(for: req)
            return (resp as? HTTPURLResponse).map { (200...299).contains($0.statusCode) } ?? false
        } catch {
            return false
        }
    }

    func sendHandoffPlaylists(
        peerUrl: String,
        playlists: [UserPlaylist],
        deviceName: String = "iPhone FM Music"
    ) async -> Bool {
        guard !playlists.isEmpty,
              let base = normalizeHandoffBaseUrl(peerUrl),
              let url = URL(string: "\(base)/api/handoff/playlists") else {
            return false
        }
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let encodedPlaylists: [[String: Any]] = playlists.map { pl in
            [
                "id": pl.id,
                "name": pl.name,
                "createdAt": pl.createdAtMs,
                "updatedAt": nowMs,
                "tracks": pl.tracks.map { Self.trackToHandoffDict($0) }
            ]
        }
        let body: [String: Any] = [
            "playlists": encodedPlaylists,
            "sourceDevice": deviceName
        ]
        guard let bodyData = try? JSONSerialization.data(withJSONObject: body) else { return false }
        var req = URLRequest(url: url, timeoutInterval: 5.0)
        req.httpMethod = "POST"
        req.httpBody = bodyData
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        do {
            let (_, resp) = try await urlSession.data(for: req)
            return (resp as? HTTPURLResponse).map { (200...299).contains($0.statusCode) } ?? false
        } catch {
            return false
        }
    }

    func pullHandoffState(peerUrl: String) async -> HandoffPullResult? {
        guard let base = normalizeHandoffBaseUrl(peerUrl),
              let url = URL(string: "\(base)/api/handoff/state") else {
            return nil
        }
        var req = URLRequest(url: url, timeoutInterval: 4.5)
        req.cachePolicy = .reloadIgnoringLocalAndRemoteCacheData
        do {
            let (data, resp) = try await urlSession.data(for: req)
            guard (resp as? HTTPURLResponse).map({ (200...299).contains($0.statusCode) }) ?? false,
                  let root = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
                return nil
            }
            let mainTrack = (root["track"] as? [String: Any]).flatMap { Self.parseHandoffTrackDict($0) }
            let rawQueue = (root["queue"] as? [[String: Any]]) ?? []
            let queue = rawQueue.compactMap { Self.parseHandoffTrackDict($0) }
            guard let resolvedTrack = mainTrack ?? queue.first else {
                return nil
            }

            let rawPlaylists = (root["playlists"] as? [[String: Any]]) ?? []
            let playlists: [UserPlaylist] = rawPlaylists.compactMap { obj in
                guard let name = (obj["name"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines),
                      !name.isEmpty else { return nil }
                let id = (obj["id"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
                let plTracks = ((obj["tracks"] as? [[String: Any]]) ?? []).compactMap { Self.parseHandoffTrackDict($0) }
                let created = (obj["createdAt"] as? NSNumber)?.int64Value ?? Int64(Date().timeIntervalSince1970 * 1000)
                return UserPlaylist(
                    id: (id?.isEmpty == false ? id! : "pl_\(UUID().uuidString.prefix(10).lowercased())"),
                    name: name,
                    tracks: plTracks,
                    createdAtMs: created
                )
            }

            let pos = (root["positionSec"] as? NSNumber)?.doubleValue ?? 0
            let isPlaying = (root["isPlaying"] as? Bool) ?? true
            let devName = (root["deviceName"] as? String) ?? "FM Music Desktop"
            return HandoffPullResult(
                track: resolvedTrack,
                queue: queue.isEmpty ? [resolvedTrack] : queue,
                positionSeconds: pos,
                isPlaying: isPlaying,
                deviceName: devName,
                playlists: playlists
            )
        } catch {
            return nil
        }
    }

    private nonisolated static func localWiFiIPv4Subnets() -> (prefixes: [String], ownIps: Set<String>) {
        var prefixes: [String] = []
        var seenPrefixes = Set<String>()
        var ownIps = Set<String>()
        var ifaddrPtr: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&ifaddrPtr) == 0, let firstAddr = ifaddrPtr else {
            return ([], [])
        }
        defer { freeifaddrs(ifaddrPtr) }

        var ptr: UnsafeMutablePointer<ifaddrs>? = firstAddr
        while let current = ptr {
            defer { ptr = current.pointee.ifa_next }
            guard let addr = current.pointee.ifa_addr,
                  addr.pointee.sa_family == UInt8(AF_INET) else { continue }
            let ifName = String(cString: current.pointee.ifa_name)
            guard !ifName.hasPrefix("lo") else { continue }

            var hostBuffer = [CChar](repeating: 0, count: Int(NI_MAXHOST))
            let status = getnameinfo(
                addr,
                socklen_t(addr.pointee.sa_len),
                &hostBuffer,
                socklen_t(hostBuffer.count),
                nil,
                0,
                NI_NUMERICHOST
            )
            guard status == 0 else { continue }
            let ip = String(cString: hostBuffer)
            guard !ip.hasPrefix("127."), !ip.hasPrefix("169.254.") else { continue }
            ownIps.insert(ip)
            let parts = ip.split(separator: ".")
            if parts.count == 4 {
                let prefix = "\(parts[0]).\(parts[1]).\(parts[2])"
                if ifName.hasPrefix("en") {
                    if seenPrefixes.insert(prefix).inserted {
                        prefixes.insert(prefix, at: 0)
                    }
                } else if seenPrefixes.insert(prefix).inserted {
                    prefixes.append(prefix)
                }
            }
        }
        return (prefixes, ownIps)
    }

    private nonisolated static func trackToHandoffDict(_ track: MusicTrack) -> [String: Any] {
        let vid = track.youtubeId.isEmpty ? track.id : track.youtubeId
        return [
            "id": track.id,
            "title": track.title,
            "artist": track.artist,
            "album": track.album,
            "durationSeconds": track.durationSeconds,
            "vibe": track.vibe,
            "youtubeId": vid,
            "thumbnailUrl": track.resolvedThumbnailURL?.absoluteString ?? track.thumbnailUrl,
            "isPodcast": track.isPodcast
        ]
    }

    private nonisolated static func parseHandoffTrackDict(_ dict: [String: Any]) -> MusicTrack? {
        let title = ((dict["title"] as? String) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard !title.isEmpty else { return nil }
        let rawId = ((dict["id"] as? String) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let ytId = ((dict["youtubeId"] as? String) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let resolvedYtId = !ytId.isEmpty ? ytId : (rawId.hasPrefix("ytm_") ? String(rawId.dropFirst(4)) : rawId)
        let finalId = !rawId.isEmpty ? rawId : (!resolvedYtId.isEmpty ? "ytm_\(resolvedYtId)" : UUID().uuidString)
        return MusicTrack(
            id: finalId,
            title: title,
            artist: ((dict["artist"] as? String) ?? "YouTube Music Artist").trimmingCharacters(in: .whitespacesAndNewlines),
            album: ((dict["album"] as? String) ?? "FM Music").trimmingCharacters(in: .whitespacesAndNewlines),
            durationSeconds: (dict["durationSeconds"] as? NSNumber)?.intValue ?? 210,
            vibe: (dict["vibe"] as? String) ?? "Handoff",
            youtubeId: resolvedYtId,
            thumbnailUrl: (dict["thumbnailUrl"] as? String) ?? "",
            isPodcast: (dict["isPodcast"] as? Bool) ?? false
        )
    }
}
