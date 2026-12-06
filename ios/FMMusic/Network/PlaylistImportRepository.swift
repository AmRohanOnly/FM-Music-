import Foundation

struct ImportedPlaylistResult {
    let playlistName: String
    let sourcePlatform: String
    let totalParsed: Int
    let matchedCount: Int
    let tracks: [MusicTrack]
}

private struct ImportedStub {
    let title: String
    let artist: String
}

final class PlaylistImportRepository {
    static let shared = PlaylistImportRepository()
    private init() {}

    @MainActor
    func importPlaylist(rawInput: String, customName: String = "") async throws -> ImportedPlaylistResult {
        let trimmed = rawInput.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            throw NSError(domain: "PlaylistImport", code: 1, userInfo: [NSLocalizedDescriptionKey: "Enter a playlist URL or paste song lines."])
        }

        var playlistName = customName.trimmingCharacters(in: .whitespacesAndNewlines)
        var platform = "Song List"
        var stubs: [ImportedStub] = []

        if let range = trimmed.range(of: #"(?:youtube\.com|music\.youtube\.com)/.*[?&]list=([A-Za-z0-9_-]+)"#, options: [.regularExpression, .caseInsensitive]) {
            let fullMatch = String(trimmed[range])
            if let listPart = fullMatch.components(separatedBy: "list=").last?.components(separatedBy: "&").first {
                platform = "YouTube Music"
                let browseId = listPart.hasPrefix("VL") ? listPart : "VL\(listPart)"
                let fetched = await fetchYouTubePlaylistTracks(browseId: browseId)
                if !fetched.isEmpty {
                    let finalTitle = playlistName.isEmpty ? "YouTube Import" : playlistName
                    return ImportedPlaylistResult(
                        playlistName: finalTitle,
                        sourcePlatform: platform,
                        totalParsed: fetched.count,
                        matchedCount: fetched.count,
                        tracks: fetched
                    )
                }
            }
        }

        if let url = URL(string: trimmed), url.scheme?.lowercased() == "https", let host = url.host?.lowercased() {
            if host.contains("spotify.com") {
                platform = "Spotify"
            } else if host.contains("music.apple.com") {
                platform = "Apple Music"
            } else {
                platform = host
            }
            let (pageTitle, pageStubs) = await fetchWebPageTrackStubs(url: url)
            if playlistName.isEmpty, !pageTitle.isEmpty {
                playlistName = pageTitle
            }
            stubs = pageStubs
        } else {
            stubs = parseTextStubs(trimmed)
        }

        if stubs.isEmpty {
            throw NSError(domain: "PlaylistImport", code: 2, userInfo: [NSLocalizedDescriptionKey: "No tracks found to import from this link or text."])
        }

        if playlistName.isEmpty {
            playlistName = "Imported Playlist"
        }

        var resolved: [MusicTrack] = []
        let limited = Array(stubs.prefix(40))
        for stub in limited {
            let query = stub.artist.isEmpty ? stub.title : "\(stub.title) \(stub.artist)"
            if let match = await InnerTubeClientService.shared.searchTracks(query).first {
                resolved.append(match)
            }
        }

        return ImportedPlaylistResult(
            playlistName: playlistName,
            sourcePlatform: platform,
            totalParsed: limited.count,
            matchedCount: resolved.count,
            tracks: resolved
        )
    }

    private func fetchYouTubePlaylistTracks(browseId: String) async -> [MusicTrack] {
        guard let url = URL(string: "https://music.youtube.com/youtubei/v1/browse?prettyPrint=false") else {
            return []
        }
        let body: [String: Any] = [
            "context": [
                "client": [
                    "clientName": "WEB_REMIX",
                    "clientVersion": "1.20260707.12.00",
                    "hl": "en",
                    "gl": "US"
                ]
            ],
            "browseId": browseId
        ]
        guard let jsonData = try? JSONSerialization.data(withJSONObject: body) else { return [] }
        var req = URLRequest(url: url, timeoutInterval: 8.0)
        req.httpMethod = "POST"
        req.httpBody = jsonData
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.setValue("https://music.youtube.com", forHTTPHeaderField: "Origin")

        guard let (data, resp) = try? await URLSession.shared.data(for: req),
              (resp as? HTTPURLResponse)?.statusCode == 200,
              let root = try? JSONSerialization.jsonObject(with: data) else {
            return []
        }

        var items: [[String: Any]] = []
        collectDicts(forKey: "musicResponsiveListItemRenderer", in: root, into: &items)
        var tracks: [MusicTrack] = []
        var seen = Set<String>()
        for item in items {
            let vid = ((item["playlistItemData"] as? [String: Any])?["videoId"] as? String)
                ?? (((((item["overlay"] as? [String: Any])?["musicItemThumbnailOverlayRenderer"] as? [String: Any])?["content"] as? [String: Any])?["musicPlayButtonRenderer"] as? [String: Any])?["playNavigationEndpoint"] as? [String: Any])?["watchEndpoint"] as? [String: Any] != nil
                    ? ((((((item["overlay"] as? [String: Any])?["musicItemThumbnailOverlayRenderer"] as? [String: Any])?["content"] as? [String: Any])?["musicPlayButtonRenderer"] as? [String: Any])?["playNavigationEndpoint"] as? [String: Any])?["watchEndpoint"] as? [String: Any])?["videoId"] as? String
                    : nil
            guard let cleanVid = vid?.trimmingCharacters(in: .whitespacesAndNewlines),
                  !cleanVid.isEmpty, !seen.contains(cleanVid) else { continue }
            let flex = (item["flexColumns"] as? [[String: Any]]) ?? []
            let titleRuns = ((flex.first?["musicResponsiveListItemFlexColumnRenderer"] as? [String: Any])?["text"] as? [String: Any])?["runs"] as? [[String: Any]] ?? []
            let title = titleRuns.compactMap { $0["text"] as? String }.joined().trimmingCharacters(in: .whitespacesAndNewlines)
            guard !title.isEmpty else { continue }
            let subRuns = flex.count > 1 ? (((flex[1]["musicResponsiveListItemFlexColumnRenderer"] as? [String: Any])?["text"] as? [String: Any])?["runs"] as? [[String: Any]] ?? []) : []
            let artist = subRuns.compactMap { $0["text"] as? String }.first?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "YouTube Music"
            let thumbs = (((item["thumbnail"] as? [String: Any])?["musicThumbnailRenderer"] as? [String: Any])?["thumbnail"] as? [String: Any])?["thumbnails"] as? [[String: Any]] ?? []
            let rawThumb = (thumbs.last?["url"] as? String) ?? ""

            seen.insert(cleanVid)
            tracks.append(MusicTrack(
                id: "ytm_\(cleanVid)",
                title: title,
                artist: artist,
                youtubeId: cleanVid,
                thumbnailUrl: rawThumb
            ))
            if tracks.count >= 60 { break }
        }
        return tracks
    }

    private func fetchWebPageTrackStubs(url: URL) async -> (String, [ImportedStub]) {
        var req = URLRequest(url: url, timeoutInterval: 7.0)
        req.setValue("Mozilla/5.0 (iPhone; CPU iPhone OS 18_3 like Mac OS X) AppleWebKit/605.1.15 Safari/604.1", forHTTPHeaderField: "User-Agent")
        guard let (data, resp) = try? await URLSession.shared.data(for: req),
              (resp as? HTTPURLResponse)?.statusCode == 200,
              let html = String(data: data, encoding: .utf8) else {
            return ("", [])
        }
        var pageTitle = ""
        if let tRegex = try? NSRegularExpression(pattern: #"<title>([^<]+)</title>"#, options: .caseInsensitive),
           let m = tRegex.firstMatch(in: html, range: NSRange(html.startIndex..<html.endIndex, in: html)),
           let r = Range(m.range(at: 1), in: html) {
            pageTitle = String(html[r])
                .replacingOccurrences(of: #"\s*[-|•].*(?:Spotify|Apple Music).*$"#, with: "", options: [.regularExpression, .caseInsensitive])
                .trimmingCharacters(in: .whitespacesAndNewlines)
        }

        var stubs: [ImportedStub] = []
        if let metaRegex = try? NSRegularExpression(pattern: #"aria-label="([^"]+ - [^"]+)""#) {
            for m in metaRegex.matches(in: html, range: NSRange(html.startIndex..<html.endIndex, in: html)) {
                if let r = Range(m.range(at: 1), in: html) {
                    let parts = String(html[r]).components(separatedBy: " - ")
                    if parts.count >= 2 {
                        stubs.append(ImportedStub(title: parts[0].trimmingCharacters(in: .whitespacesAndNewlines), artist: parts[1].trimmingCharacters(in: .whitespacesAndNewlines)))
                    }
                }
            }
        }
        return (pageTitle, stubs)
    }

    private func parseTextStubs(_ raw: String) -> [ImportedStub] {
        var out: [ImportedStub] = []
        for line in raw.components(separatedBy: .newlines) {
            let trimmed = line.trimmingCharacters(in: .whitespacesAndNewlines)
            if trimmed.isEmpty || trimmed.hasPrefix("#EXT") || trimmed.hasPrefix("http") { continue }
            let clean = trimmed.replacingOccurrences(of: #"^\d+[\.)]\s*"#, with: "", options: .regularExpression)
            if clean.contains(" - ") {
                let parts = clean.components(separatedBy: " - ")
                out.append(ImportedStub(title: parts.dropFirst().joined(separator: " - ").trimmingCharacters(in: .whitespacesAndNewlines), artist: parts[0].trimmingCharacters(in: .whitespacesAndNewlines)))
            } else if clean.contains(",") {
                let parts = clean.components(separatedBy: ",")
                if !parts[0].lowercased().contains("title") {
                    out.append(ImportedStub(title: parts[0].trimmingCharacters(in: .whitespacesAndNewlines), artist: parts.dropFirst().first?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""))
                }
            } else {
                out.append(ImportedStub(title: clean, artist: ""))
            }
        }
        return out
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
