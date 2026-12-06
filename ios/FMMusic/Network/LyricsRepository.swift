import Foundation

final class LyricsRepository {
    static let shared = LyricsRepository()

    private let cache = BoundedMemoryCache<String, LyricsResult>(maxEntries: 100, ttlSeconds: 30 * 60)
    private let webUserAgent =
        "Mozilla/5.0 (iPhone; CPU iPhone OS 18_3 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.3 Mobile/15E148 Safari/604.1"
    private let queryValueAllowed: CharacterSet = {
        var set = CharacterSet.urlQueryAllowed
        set.remove(charactersIn: "+&=?/#")
        return set
    }()

    private init() {}

    func fetchLyrics(
        track: MusicTrack,
        durationMs: Int64,
        languageMode: LyricsLanguageMode = .original,
        forceRefresh: Bool = false
    ) async -> LyricsResult {
        let rawTitle = track.title.trimmingCharacters(in: .whitespacesAndNewlines)
        let rawArtist = track.artist.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanTitle = cleanTrackTitle(rawTitle).isEmpty ? rawTitle : cleanTrackTitle(rawTitle)
        let cleanArtist = cleanArtistName(rawArtist)
        let rawCacheKey = "\(track.id):\(cleanTitle.lowercased()):\(cleanArtist.lowercased())"
        let localizedKey = "\(rawCacheKey):\(languageMode.rawValue)"

        if !forceRefresh {
            if let hit = cache.get(localizedKey) {
                return hit
            }
            if let baseHit = cache.get(rawCacheKey) {
                let localized = await transformLyricsLanguage(baseHit, mode: languageMode)
                if localized.found {
                    cache.set(localizedKey, value: localized)
                }
                return localized
            }
        } else {
            cache.remove(rawCacheKey)
            for m in LyricsLanguageMode.allCases {
                cache.remove("\(rawCacheKey):\(m.rawValue)")
            }
        }

        let effectiveMs = durationMs > 0 ? durationMs : Int64(track.durationSeconds) * 1000
        let durationSec = max(0, effectiveMs / 1000)

        func finishAndCache(_ base: LyricsResult) async -> LyricsResult {
            if base.found {
                cache.set(rawCacheKey, value: base)
            }
            let localized = await transformLyricsLanguage(base, mode: languageMode)
            if localized.found {
                cache.set(localizedKey, value: localized)
            }
            return localized
        }

        if !cleanArtist.isEmpty, durationSec > 0,
           let res = await queryLrclibExact(title: cleanTitle, artist: cleanArtist, durationSec: durationSec, durationMs: effectiveMs),
           res.isTimeSynced {
            return await finishAndCache(res)
        }

        if !cleanArtist.isEmpty,
           let res = await queryLrclibExact(title: cleanTitle, artist: cleanArtist, durationSec: 0, durationMs: effectiveMs),
           res.isTimeSynced {
            return await finishAndCache(res)
        }

        let freeQ = cleanArtist.isEmpty ? cleanTitle : "\(cleanTitle) \(cleanArtist)"
        if let res = await queryLrclibSearch(trackName: cleanTitle, artistName: cleanArtist, freeQuery: nil, durationMs: effectiveMs),
           res.isTimeSynced {
            return await finishAndCache(res)
        }

        if let res = await queryLrclibSearch(trackName: nil, artistName: nil, freeQuery: freeQ, durationMs: effectiveMs),
           res.isTimeSynced {
            return await finishAndCache(res)
        }

        // Plain fallback providers (Lyrics.ovh / Genius / embedded lyrics)
        if !cleanArtist.isEmpty,
           let ovh = await queryLyricsOvh(title: cleanTitle, artist: cleanArtist, durationMs: effectiveMs) {
            return await finishAndCache(ovh)
        }

        if let genius = await queryGenius(query: freeQ, title: cleanTitle, durationMs: effectiveMs) {
            return await finishAndCache(genius)
        }

        if !track.lyrics.isEmpty {
            let embedded = LyricsResult(
                found: true,
                provider: "Track Metadata",
                isTimeSynced: false,
                syncedLines: timePlainLines(track.lyrics, durationMs: effectiveMs),
                plainLines: track.lyrics
            )
            return await finishAndCache(embedded)
        }

        return LyricsResult(
            found: false,
            provider: "Unavailable",
            isTimeSynced: false,
            syncedLines: [],
            plainLines: [],
            languageMode: languageMode
        )
    }

    // MARK: - Providers

    private func queryLrclibExact(title: String, artist: String, durationSec: Int64, durationMs: Int64) async -> LyricsResult? {
        var comps = URLComponents(string: "https://lrclib.net/api/get")
        var items = [
            URLQueryItem(name: "track_name", value: title),
            URLQueryItem(name: "artist_name", value: artist)
        ]
        if durationSec > 0 {
            items.append(URLQueryItem(name: "duration", value: "\(durationSec)"))
        }
        comps?.queryItems = items
        guard let url = comps?.url else { return nil }
        var req = URLRequest(url: url, timeoutInterval: 4.5)
        req.setValue("FM-Music-iOS/1.0", forHTTPHeaderField: "User-Agent")

        guard let (data, resp) = try? await URLSession.shared.data(for: req),
              (resp as? HTTPURLResponse)?.statusCode == 200,
              let obj = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else {
            return nil
        }
        return parseLrclibObject(obj, durationMs: durationMs)
    }

    private func queryLrclibSearch(trackName: String?, artistName: String?, freeQuery: String?, durationMs: Int64) async -> LyricsResult? {
        var comps = URLComponents(string: "https://lrclib.net/api/search")
        var items: [URLQueryItem] = []
        if let q = freeQuery, !q.isEmpty {
            items.append(URLQueryItem(name: "q", value: q))
        } else {
            if let t = trackName, !t.isEmpty { items.append(URLQueryItem(name: "track_name", value: t)) }
            if let a = artistName, !a.isEmpty { items.append(URLQueryItem(name: "artist_name", value: a)) }
        }
        comps?.queryItems = items
        guard let url = comps?.url else { return nil }
        var req = URLRequest(url: url, timeoutInterval: 5.0)
        req.setValue("FM-Music-iOS/1.0", forHTTPHeaderField: "User-Agent")

        guard let (data, resp) = try? await URLSession.shared.data(for: req),
              (resp as? HTTPURLResponse)?.statusCode == 200,
              let arr = (try? JSONSerialization.jsonObject(with: data)) as? [[String: Any]] else {
            return nil
        }
        for obj in arr {
            if let parsed = parseLrclibObject(obj, durationMs: durationMs), parsed.isTimeSynced {
                return parsed
            }
        }
        for obj in arr {
            if let parsed = parseLrclibObject(obj, durationMs: durationMs) {
                return parsed
            }
        }
        return nil
    }

    private func parseLrclibObject(_ obj: [String: Any], durationMs: Int64) -> LyricsResult? {
        let syncedRaw = (obj["syncedLyrics"] as? String) ?? ""
        if !syncedRaw.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            let parsed = parseLrc(syncedRaw)
            if !parsed.isEmpty {
                return LyricsResult(
                    found: true,
                    provider: "LRCLIB",
                    isTimeSynced: true,
                    syncedLines: parsed,
                    plainLines: parsed.map(\.text)
                )
            }
        }
        let plainRaw = (obj["plainLyrics"] as? String) ?? ""
        let lines = plainRaw.components(separatedBy: .newlines)
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
        if !lines.isEmpty {
            return LyricsResult(
                found: true,
                provider: "LRCLIB Plain",
                isTimeSynced: false,
                syncedLines: timePlainLines(lines, durationMs: durationMs),
                plainLines: lines
            )
        }
        return nil
    }

    private func queryLyricsOvh(title: String, artist: String, durationMs: Int64) async -> LyricsResult? {
        guard let aEnc = artist.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed),
              let tEnc = title.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed),
              let url = URL(string: "https://api.lyrics.ovh/v1/\(aEnc)/\(tEnc)") else {
            return nil
        }
        let req = URLRequest(url: url, timeoutInterval: 4.5)
        guard let (data, resp) = try? await URLSession.shared.data(for: req),
              (resp as? HTTPURLResponse)?.statusCode == 200,
              let obj = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
              let lyrics = obj["lyrics"] as? String else {
            return nil
        }
        let lines = lyrics.components(separatedBy: .newlines)
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
        guard lines.count >= 3 else { return nil }
        return LyricsResult(
            found: true,
            provider: "Lyrics.ovh",
            isTimeSynced: false,
            syncedLines: timePlainLines(lines, durationMs: durationMs),
            plainLines: lines
        )
    }

    private func queryGenius(query: String, title: String, durationMs: Int64) async -> LyricsResult? {
        guard !query.isEmpty,
              let qEnc = query.addingPercentEncoding(withAllowedCharacters: queryValueAllowed),
              let searchUrl = URL(string: "https://genius.com/api/search/song?q=\(qEnc)") else {
            return nil
        }
        var searchReq = URLRequest(url: searchUrl, timeoutInterval: 4.5)
        searchReq.setValue(webUserAgent, forHTTPHeaderField: "User-Agent")

        guard let (sData, sResp) = try? await URLSession.shared.data(for: searchReq),
              (sResp as? HTTPURLResponse)?.statusCode == 200,
              let root = (try? JSONSerialization.jsonObject(with: sData)) as? [String: Any],
              let respDict = root["response"] as? [String: Any],
              let sections = respDict["sections"] as? [[String: Any]],
              let hits = sections.first?["hits"] as? [[String: Any]],
              let pickedUrl = (hits.first?["result"] as? [String: Any])?["url"] as? String,
              pickedUrl.hasPrefix("https://genius.com/"),
              let pageUrl = URL(string: pickedUrl) else {
            return nil
        }

        var pageReq = URLRequest(url: pageUrl, timeoutInterval: 5.5)
        pageReq.setValue(webUserAgent, forHTTPHeaderField: "User-Agent")
        guard let (pData, pResp) = try? await URLSession.shared.data(for: pageReq),
              (pResp as? HTTPURLResponse)?.statusCode == 200,
              let html = String(data: pData, encoding: .utf8) else {
            return nil
        }

        let blocks = extractGeniusLyricsContainers(html: html)
        let plain = blocks.flatMap { block -> [String] in
            var cleaned = block
                .replacingOccurrences(of: #"<br\s*/?>"#, with: "\n", options: [.regularExpression, .caseInsensitive])
                .replacingOccurrences(of: #"</(?:div|p)>"#, with: "\n", options: [.regularExpression, .caseInsensitive])
                .replacingOccurrences(of: #"<[^>]+>"#, with: "", options: .regularExpression)
            let entities = [
                ("&amp;", "&"), ("&lt;", "<"), ("&gt;", ">"),
                ("&quot;", "\""), ("&#x27;", "'"), ("&#39;", "'"),
                ("&apos;", "'"), ("&nbsp;", " ")
            ]
            for (k, v) in entities {
                cleaned = cleaned.replacingOccurrences(of: k, with: v)
            }
            return cleaned.components(separatedBy: .newlines)
                .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty && !$0.lowercased().hasSuffix("lyrics") }
        }

        guard plain.count >= 3 else { return nil }
        return LyricsResult(
            found: true,
            provider: "Genius",
            isTimeSynced: false,
            syncedLines: timePlainLines(plain, durationMs: durationMs),
            plainLines: plain
        )
    }

    func extractGeniusLyricsContainers(html: String) -> [String] {
        guard let openRegex = try? NSRegularExpression(
            pattern: #"<div\b[^>]*data-lyrics-container=(?:"true"|'true')[^>]*>"#,
            options: [.caseInsensitive]
        ),
        let tagRegex = try? NSRegularExpression(
            pattern: #"<(/?)div\b([^>]*)>"#,
            options: [.caseInsensitive]
        ) else {
            return []
        }

        let ns = html as NSString
        var results: [String] = []
        var searchLoc = 0
        while searchLoc < ns.length {
            let searchRange = NSRange(location: searchLoc, length: ns.length - searchLoc)
            guard let openMatch = openRegex.firstMatch(in: html, range: searchRange) else { break }
            let contentStart = openMatch.range.location + openMatch.range.length
            var depth = 1
            var endIdx = -1
            var cursor = contentStart

            while cursor < ns.length {
                let tagRange = NSRange(location: cursor, length: ns.length - cursor)
                guard let tagMatch = tagRegex.firstMatch(in: html, range: tagRange) else { break }
                let slash = ns.substring(with: tagMatch.range(at: 1))
                let attrs = ns.substring(with: tagMatch.range(at: 2))
                let isClosing = slash == "/"
                let isSelfClosing = !isClosing && attrs.trimmingCharacters(in: .whitespacesAndNewlines).hasSuffix("/")
                if !isSelfClosing {
                    if isClosing {
                        depth -= 1
                        if depth == 0 {
                            endIdx = tagMatch.range.location
                            break
                        }
                    } else {
                        depth += 1
                    }
                }
                cursor = tagMatch.range.location + tagMatch.range.length
            }

            if endIdx >= contentStart {
                results.append(ns.substring(with: NSRange(location: contentStart, length: endIdx - contentStart)))
                searchLoc = max(contentStart + 1, endIdx + 6)
            } else {
                searchLoc = contentStart + 1
            }
        }
        return results
    }

    // MARK: - LRC & Title Cleaning

    func cleanTrackTitle(_ raw: String) -> String {
        var s = raw
        let patterns = [
            #"\s*\([^)]*(?:official|video|audio|lyric|lyrics|visualizer|hd|4k|remaster|version|live|slowed|reverb|full\s+song|music\s+video)[^)]*\)"#,
            #"\s*\[[^\]]*(?:official|video|audio|lyric|lyrics|visualizer|hd|4k|full\s+video)[^\]]*\]"#,
            #"\s*(?:feat\.?|ft\.?|featuring)\s+[^-|•(]+"#,
            #"\s*[|•]\s*.*$"#,
            #"\s+-\s+(?:Official|Lyric|Audio|Music Video|Full Song|Full Video).*$"#
        ]
        for p in patterns {
            s = s.replacingOccurrences(of: p, with: "", options: [.regularExpression, .caseInsensitive])
        }
        return s.replacingOccurrences(of: #"\s+"#, with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }

    func cleanArtistName(_ raw: String) -> String {
        var s = raw
            .replacingOccurrences(of: #"\s*-\s*Topic$"#, with: "", options: [.regularExpression, .caseInsensitive])
            .replacingOccurrences(of: #"\s*(?:feat\.?|ft\.?|featuring)\s+.*$"#, with: "", options: [.regularExpression, .caseInsensitive])
        for sep in [",", "&", " x ", " X ", "•", "·"] {
            if let first = s.components(separatedBy: sep).first {
                s = first
            }
        }
        let trimmed = s.replacingOccurrences(of: #"\s+"#, with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let generic: Set<String> = ["song", "video", "single", "ep", "album", "fm music", "fm music artist", "youtube music", "unknown artist"]
        return generic.contains(trimmed.lowercased()) ? "" : trimmed
    }

    func parseLrc(_ lrcText: String) -> [SyncedLyricLine] {
        guard let tsRegex = try? NSRegularExpression(pattern: #"\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?\]"#) else {
            return []
        }
        var out: [SyncedLyricLine] = []
        for rawLine in lrcText.components(separatedBy: .newlines) {
            let line = rawLine.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !line.isEmpty else { continue }
            let ns = line as NSString
            let matches = tsRegex.matches(in: line, range: NSRange(location: 0, length: ns.length))
            guard !matches.isEmpty else { continue }
            let afterTimestamps = ns.substring(from: matches.last!.range.location + matches.last!.range.length)
                .trimmingCharacters(in: .whitespacesAndNewlines)
            guard !afterTimestamps.isEmpty else { continue }
            for m in matches {
                let min = Int64(ns.substring(with: m.range(at: 1))) ?? 0
                let sec = Int64(ns.substring(with: m.range(at: 2))) ?? 0
                var ms: Int64 = 0
                if m.range(at: 3).location != NSNotFound {
                    let frac = ns.substring(with: m.range(at: 3))
                    if frac.count == 1 { ms = (Int64(frac) ?? 0) * 100 }
                    else if frac.count == 2 { ms = (Int64(frac) ?? 0) * 10 }
                    else { ms = Int64(frac.prefix(3)) ?? 0 }
                }
                out.append(SyncedLyricLine(timestampMs: min * 60_000 + sec * 1000 + ms, text: afterTimestamps))
            }
        }
        return out.sorted { $0.timestampMs < $1.timestampMs }
    }

    func timePlainLines(_ lines: [String], durationMs: Int64) -> [SyncedLyricLine] {
        guard !lines.isEmpty else { return [] }
        let usable = max(Double(durationMs) * 0.88, 30_000.0)
        let step = max(3200.0, usable / Double(lines.count))
        return lines.enumerated().map { idx, text in
            SyncedLyricLine(timestampMs: Int64(Double(idx) * step), text: text)
        }
    }

    // MARK: - Translation & Romanization

    private func transformLyricsLanguage(_ base: LyricsResult, mode: LyricsLanguageMode) async -> LyricsResult {
        guard base.found, mode != .original else {
            var copy = base
            copy.languageMode = mode
            return copy
        }
        let baseTexts = base.syncedLines.isEmpty ? base.plainLines : base.syncedLines.map(\.text)
        guard !baseTexts.isEmpty else { return base }

        let transformed: [String]
        switch mode {
        case .original:
            transformed = baseTexts
        case .hinglish:
            if let gtx = await googleGtxBatch(baseTexts, targetLang: "hi", wantRoman: true) {
                transformed = gtx.enumerated().map { idx, line in
                    Self.containsIndic(line) ? Self.romanizeIndicToHinglish(baseTexts[idx]) : line
                }
            } else {
                transformed = baseTexts.map(Self.romanizeIndicToHinglish)
            }
        case .hindi:
            transformed = await googleGtxBatch(baseTexts, targetLang: "hi", wantRoman: false) ?? baseTexts
        case .english:
            transformed = await googleGtxBatch(baseTexts, targetLang: "en", wantRoman: false) ?? baseTexts
        }

        let newSynced = base.syncedLines.enumerated().map { idx, line in
            SyncedLyricLine(timestampMs: line.timestampMs, text: idx < transformed.count ? transformed[idx] : line.text)
        }
        let newPlain = base.syncedLines.isEmpty
            ? base.plainLines.enumerated().map { idx, line in idx < transformed.count ? transformed[idx] : line }
            : newSynced.map(\.text)

        return LyricsResult(
            found: true,
            provider: "\(base.provider) • \(mode.label)",
            isTimeSynced: base.isTimeSynced,
            syncedLines: newSynced,
            plainLines: newPlain,
            languageMode: mode
        )
    }

    private func googleGtxBatch(_ lines: [String], targetLang: String, wantRoman: Bool) async -> [String]? {
        guard !lines.isEmpty else { return [] }
        let maxLinesPerChunk = 24
        let maxEncodedChars = 1400
        var chunks: [[String]] = []
        var cur: [String] = []
        var curPayload = ""

        for raw in lines {
            let cleaned = raw.replacingOccurrences(of: #"\r?\n"#, with: " ", options: .regularExpression)
                .trimmingCharacters(in: .whitespacesAndNewlines)
            let candidate = cur.isEmpty ? cleaned : "\(curPayload)\n\(cleaned)"
            let encLen = candidate.addingPercentEncoding(withAllowedCharacters: queryValueAllowed)?.count ?? candidate.count
            if !cur.isEmpty && (cur.count >= maxLinesPerChunk || encLen > maxEncodedChars) {
                chunks.append(cur)
                cur = [cleaned]
                curPayload = cleaned
            } else {
                cur.append(cleaned)
                curPayload = candidate
            }
        }
        if !cur.isEmpty { chunks.append(cur) }

        var results: [String] = []
        for chunk in chunks {
            let payload = chunk.joined(separator: "\n")
            guard let enc = payload.addingPercentEncoding(withAllowedCharacters: queryValueAllowed),
                  let url = URL(string: "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=\(targetLang)&dt=t\(wantRoman ? "&dt=rm" : "")&q=\(enc)") else {
                return nil
            }
            var req = URLRequest(url: url, timeoutInterval: 5.5)
            req.setValue(webUserAgent, forHTTPHeaderField: "User-Agent")
            guard let (data, resp) = try? await URLSession.shared.data(for: req),
                  (resp as? HTTPURLResponse)?.statusCode == 200,
                  let rootArr = (try? JSONSerialization.jsonObject(with: data)) as? [Any],
                  let segs = rootArr.first as? [[Any]] else {
                return nil
            }
            var combined = ""
            if wantRoman {
                combined = segs.compactMap { seg -> String? in
                    guard seg.count > 3, let s = seg[3] as? String, !s.isEmpty else { return nil }
                    return s
                }.joined()
            }
            if combined.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                combined = segs.compactMap { $0.first as? String }.joined()
            }
            let splitLines = combined.components(separatedBy: .newlines).map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            for i in 0..<chunk.count {
                let candidateLine = i < splitLines.count ? splitLines[i] : ""
                results.append(candidateLine.isEmpty ? chunk[i] : candidateLine)
            }
        }
        return results
    }

    static func containsIndic(_ text: String) -> Bool {
        text.unicodeScalars.contains { scalar in
            (0x0900...0x097F).contains(scalar.value) || (0x0A00...0x0A7F).contains(scalar.value)
        }
    }

    static func romanizeIndicToHinglish(_ input: String) -> String {
        guard containsIndic(input) else { return input }
        let devaCons: [String: String] = [
            "क": "k", "ख": "kh", "ग": "g", "घ": "gh", "ङ": "ng",
            "च": "ch", "छ": "chh", "ज": "j", "झ": "jh", "ञ": "ny",
            "ट": "t", "ठ": "th", "ड": "d", "ढ": "dh", "ण": "n",
            "त": "t", "थ": "th", "द": "d", "ध": "dh", "न": "n", "ऩ": "n",
            "प": "p", "फ": "ph", "ब": "b", "भ": "bh", "म": "m",
            "य": "y", "र": "r", "ऱ": "r", "ल": "l", "ळ": "l", "व": "v",
            "श": "sh", "ष": "sh", "स": "s", "ह": "h",
            "क़": "q", "ख़": "kh", "ग़": "gh", "ज़": "z", "ड़": "d", "ढ़": "dh", "फ़": "f", "य़": "y"
        ]
        let gurCons: [String: String] = [
            "ਕ": "k", "ਖ": "kh", "ਗ": "g", "ਘ": "gh", "ਙ": "ng",
            "ਚ": "ch", "ਛ": "chh", "ਜ": "j", "ਝ": "jh", "ਞ": "ny",
            "ਟ": "t", "ਠ": "th", "ਡ": "d", "ਢ": "dh", "ਣ": "n",
            "ਤ": "t", "ਥ": "th", "ਦ": "d", "ਧ": "dh", "ਨ": "n",
            "ਪ": "p", "ਫ": "ph", "ਬ": "b", "ਭ": "bh", "ਮ": "m",
            "ਯ": "y", "ਰ": "r", "ਲ": "l", "ਲ਼": "l", "ਵ": "v",
            "ਸ਼": "sh", "ਸ": "s", "ਹ": "h",
            "ਖ਼": "kh", "ਗ਼": "gh", "ਜ਼": "z", "ੜ": "r", "ਫ਼": "f",
            "ਸ\u{0A3C}": "sh", "ਖ\u{0A3C}": "kh", "ਗ\u{0A3C}": "gh", "ਜ\u{0A3C}": "z", "ਫ\u{0A3C}": "f", "ਲ\u{0A3C}": "l"
        ]
        let vowels: [String: String] = [
            "अ": "a", "आ": "aa", "इ": "i", "ई": "ee", "उ": "u", "ऊ": "oo", "ऋ": "ri", "ए": "e", "ऐ": "ai", "ओ": "o", "औ": "au",
            "ਅ": "a", "ਆ": "aa", "ਇ": "i", "ਈ": "ee", "ਉ": "u", "ਊ": "oo", "ਏ": "e", "ਐ": "ai", "ਓ": "o", "ਔ": "au"
        ]
        let matras: [String: String] = [
            "ा": "aa", "ि": "i", "ी": "ee", "ु": "u", "ू": "oo", "ृ": "ri", "े": "e", "ै": "ai", "ो": "o", "ौ": "au",
            "ਾ": "aa", "ਿ": "i", "ੀ": "ee", "ੁ": "u", "ੂ": "oo", "ੇ": "e", "ੈ": "ai", "ੋ": "o", "ੌ": "au"
        ]

        let chars = Array(input)
        var out = ""
        var i = 0
        while i < chars.count {
            let ch = String(chars[i])
            let next = (i + 1 < chars.count) ? String(chars[i + 1]) : ""
            if next == "\u{093C}", let base = devaCons[ch + next] ?? devaCons[ch] {
                out += base
                i += 2
                let after = i < chars.count ? String(chars[i]) : ""
                if after == "्" { i += 1 }
                else if let m = matras[after] { out += m; i += 1 }
                else if i < chars.count && (devaCons[after] != nil) { out += "a" }
                continue
            }
            if next == "\u{0A3C}", let base = gurCons[ch + next] ?? gurCons[ch] {
                out += base
                i += 2
                let after = i < chars.count ? String(chars[i]) : ""
                if after == "੍" || after == "ੱ" { i += 1 }
                else if let m = matras[after] { out += m; i += 1 }
                else if i < chars.count && (gurCons[after] != nil) { out += "a" }
                continue
            }
            if ch == "\u{093C}" || ch == "\u{0A3C}" {
                i += 1
                continue
            }
            if let v = vowels[ch] {
                out += v
                i += 1
                continue
            }
            if let base = devaCons[ch] ?? gurCons[ch] {
                out += base
                i += 1
                let after = i < chars.count ? String(chars[i]) : ""
                if after == "्" || after == "੍" || after == "ੱ" {
                    i += 1
                } else if let m = matras[after] {
                    out += m
                    i += 1
                } else if i < chars.count && (devaCons[after] != nil || gurCons[after] != nil) {
                    out += "a"
                }
                continue
            }
            if ch == "ं" || ch == "ँ" || ch == "ਂ" || ch == "ੰ" {
                out += "n"
                i += 1
                continue
            }
            out += ch
            i += 1
        }
        return out.replacingOccurrences(of: #"\s+"#, with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }
}
