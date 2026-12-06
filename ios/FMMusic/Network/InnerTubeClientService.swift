import Foundation

@MainActor
final class InnerTubeClientService: ObservableObject {
    static let shared = InnerTubeClientService()

    @Published private(set) var sessionState = VisitorSessionState()

    private let streamCache = BoundedMemoryCache<String, PlayerStreamInfo>(maxEntries: 120)
    private let suggestionsCache = BoundedMemoryCache<String, [MusicTrack]>(maxEntries: 80, ttlSeconds: 20 * 60)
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

    func fetchUpNextSuggestions(videoId: String, seedTrack: MusicTrack? = nil) async -> [MusicTrack] {
        let cleanId = videoId.trimmingCharacters(in: .whitespacesAndNewlines)
        if cleanId.isEmpty {
            if let artist = seedTrack?.artist, !artist.isEmpty {
                return await searchTracks("\(artist) top songs")
            }
            return []
        }
        if let cached = suggestionsCache.get(cleanId), !cached.isEmpty {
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
            "videoId": cleanId,
            "playlistId": "RDAMVM\(cleanId)",
            "isAudioOnly": true,
            "enablePersistentPlaylistPanel": true
        ]

        var collected: [MusicTrack] = []
        if let data = await postJSON(
            urlString: "https://music.youtube.com/youtubei/v1/next?prettyPrint=false",
            body: payload,
            clientNameHeader: "67",
            clientVersionHeader: "1.20260707.12.00",
            visitor: visitor
        ) {
            collected = parseUpNextResponse(data: data, excludeVideoId: cleanId)
        }

        if collected.count < 8, let seedTrack {
            let fallbackQuery = !seedTrack.artist.isEmpty ? "\(seedTrack.artist) songs mix" : "\(seedTrack.title) mix"
            let searched = await searchTracks(fallbackQuery, vibeLabel: seedTrack.vibe)
            var seen = Set(collected.map(\.youtubeId) + [cleanId])
            for t in searched where !seen.contains(t.youtubeId) {
                seen.insert(t.youtubeId)
                collected.append(t)
                if collected.count >= 20 { break }
            }
        }

        if !collected.isEmpty {
            suggestionsCache.set(cleanId, value: collected)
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
}
