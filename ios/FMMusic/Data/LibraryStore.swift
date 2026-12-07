import Foundation
import AVFoundation
import CoreMedia
import CryptoKit
import SwiftUI

@MainActor
final class LibraryStore: ObservableObject {
    static let shared = LibraryStore()

    @Published private(set) var favoriteTracks: [MusicTrack] = []
    @Published private(set) var playlists: [UserPlaylist] = []
    @Published private(set) var recentlyPlayed: [MusicTrack] = []
    @Published private(set) var downloadedTracks: [MusicTrack] = []
    @Published private(set) var localTracks: [MusicTrack] = []
    @Published private(set) var playCounts: [String: Int] = [:]

    @Published var selectedTheme: AppThemeId = .liquidGlass {
        didSet { persistTheme() }
    }
    @Published var dynamicColorEnabled: Bool = true {
        didSet { UserDefaults.standard.set(dynamicColorEnabled, forKey: Keys.dynamicColor) }
    }
    @Published var smartShuffleEnabled: Bool = true {
        didSet { UserDefaults.standard.set(smartShuffleEnabled, forKey: Keys.smartShuffle) }
    }
    @Published var equalizerConfig: EqualizerConfig = EqualizerConfig() {
        didSet { persistEqualizer() }
    }
    @Published var playbackSpeed: Double = 1.0 {
        didSet { UserDefaults.standard.set(playbackSpeed, forKey: Keys.playbackSpeed) }
    }
    @Published var loudnessNormalizationEnabled: Bool = true {
        didSet { UserDefaults.standard.set(loudnessNormalizationEnabled, forKey: Keys.loudnessNorm) }
    }
    @Published var chartsRegion: ChartsRegionOption = .global {
        didSet { UserDefaults.standard.set(chartsRegion.rawValue, forKey: Keys.chartsRegion) }
    }
    @Published var handoffPeerUrl: String = "" {
        didSet { UserDefaults.standard.set(handoffPeerUrl, forKey: Keys.handoffPeerUrl) }
    }
    @Published var manualAccentPreset: ManualAccentPreset = .themeDefault {
        didSet { UserDefaults.standard.set(manualAccentPreset.rawValue, forKey: Keys.manualAccent) }
    }
    @Published var artworkStyle: ArtworkStyleOption = .card {
        didSet { UserDefaults.standard.set(artworkStyle.rawValue, forKey: Keys.artworkStyle) }
    }
    @Published var hapticFeedbackEnabled: Bool = true {
        didSet { UserDefaults.standard.set(hapticFeedbackEnabled, forKey: Keys.hapticsEnabled) }
    }
    @Published var crossfadeSeconds: Int = 0 {
        didSet { UserDefaults.standard.set(crossfadeSeconds, forKey: Keys.crossfadeSeconds) }
    }
    @Published var lyricsFontSize: LyricsFontSizeOption = .large {
        didSet { UserDefaults.standard.set(lyricsFontSize.rawValue, forKey: Keys.lyricsFontSize) }
    }
    @Published var lyricsAlignment: LyricsAlignmentOption = .left {
        didSet { UserDefaults.standard.set(lyricsAlignment.rawValue, forKey: Keys.lyricsAlignment) }
    }
    @Published var lyricsOffsetMs: Int = 0 {
        didSet { UserDefaults.standard.set(lyricsOffsetMs, forKey: Keys.lyricsOffsetMs) }
    }
    @Published var startupTab: StartupTabOption = .home {
        didSet { UserDefaults.standard.set(startupTab.rawValue, forKey: Keys.startupTab) }
    }
    @Published var showContinueListening: Bool = true {
        didSet { UserDefaults.standard.set(showContinueListening, forKey: Keys.showContinue) }
    }
    @Published var showPersonalMixes: Bool = true {
        didSet { UserDefaults.standard.set(showPersonalMixes, forKey: Keys.showMixes) }
    }
    @Published var showRegionalCharts: Bool = true {
        didSet { UserDefaults.standard.set(showRegionalCharts, forKey: Keys.showCharts) }
    }
    @Published var showMoodStrip: Bool = true {
        didSet { UserDefaults.standard.set(showMoodStrip, forKey: Keys.showMoods) }
    }
    @Published private(set) var continueListening: [ResumeProgressEntry] = []

    @Published private(set) var downloadingTrackIds: Set<String> = []
    @Published private(set) var downloadProgress: [String: Double] = [:]
    @Published var lastStatusBanner: String?

    private enum Keys {
        static let favorites = "fm_ios_favorites_v1"
        static let playlists = "fm_ios_playlists_v1"
        static let recent = "fm_ios_recent_v1"
        static let playCounts = "fm_ios_play_counts_v1"
        static let theme = "fm_ios_theme_v1"
        static let dynamicColor = "fm_ios_dynamic_color_v1"
        static let smartShuffle = "fm_ios_smart_shuffle_v1"
        static let equalizer = "fm_ios_eq_v1"
        static let playbackSpeed = "fm_ios_speed_v1"
        static let loudnessNorm = "fm_ios_loudness_norm_v1"
        static let chartsRegion = "fm_ios_charts_region_v1"
        static let handoffPeerUrl = "fm_ios_handoff_peer_v1"
        static let resumePositions = "fm_ios_resume_positions_v1"
        static let manualAccent = "fm_ios_manual_accent_v1"
        static let artworkStyle = "fm_ios_artwork_style_v1"
        static let hapticsEnabled = "fm_ios_haptics_v1"
        static let crossfadeSeconds = "fm_ios_crossfade_v1"
        static let lyricsFontSize = "fm_ios_lyrics_font_v1"
        static let lyricsAlignment = "fm_ios_lyrics_align_v1"
        static let lyricsOffsetMs = "fm_ios_lyrics_offset_v1"
        static let startupTab = "fm_ios_startup_tab_v1"
        static let showContinue = "fm_ios_show_continue_v1"
        static let showMixes = "fm_ios_show_mixes_v1"
        static let showCharts = "fm_ios_show_charts_v1"
        static let showMoods = "fm_ios_show_moods_v1"
    }

    private let decoder = JSONDecoder()
    private let encoder: JSONEncoder = {
        let enc = JSONEncoder()
        enc.outputFormatting = [.prettyPrinted]
        return enc
    }()

    private var favoriteIds: Set<String> = []
    private var downloadedIds: Set<String> = []

    let fmMusicDownloadsDir: URL
    let localMusicDir: URL
    private let downloadsIndexURL: URL
    private let localIndexURL: URL

    private init() {
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first!
        fmMusicDownloadsDir = docs.appendingPathComponent("FM Music", isDirectory: true)
        localMusicDir = docs.appendingPathComponent("LocalMusic", isDirectory: true)
        downloadsIndexURL = fmMusicDownloadsDir.appendingPathComponent("downloads.json")
        localIndexURL = localMusicDir.appendingPathComponent("local_tracks.json")

        ensureDirectories()
        loadAllState()
        Task {
            await scanLocalMusicDirectory()
        }
    }

    private func ensureDirectories() {
        let fm = FileManager.default
        try? fm.createDirectory(at: fmMusicDownloadsDir, withIntermediateDirectories: true)
        try? fm.createDirectory(at: localMusicDir, withIntermediateDirectories: true)
    }

    // MARK: - Persistence Load

    private func loadAllState() {
        let ud = UserDefaults.standard

        if let rawTheme = ud.string(forKey: Keys.theme), let parsed = AppThemeId(rawValue: rawTheme) {
            selectedTheme = parsed
        }
        if ud.object(forKey: Keys.dynamicColor) != nil {
            dynamicColorEnabled = ud.bool(forKey: Keys.dynamicColor)
        }
        if ud.object(forKey: Keys.smartShuffle) != nil {
            smartShuffleEnabled = ud.bool(forKey: Keys.smartShuffle)
        }
        if ud.object(forKey: Keys.playbackSpeed) != nil {
            let speed = ud.double(forKey: Keys.playbackSpeed)
            playbackSpeed = min(2.0, max(0.5, speed > 0 ? speed : 1.0))
        }
        if let eqData = ud.data(forKey: Keys.equalizer),
           let eq = try? decoder.decode(EqualizerConfig.self, from: eqData) {
            equalizerConfig = eq
        }

        if let favData = ud.data(forKey: Keys.favorites),
           let favs = try? decoder.decode([MusicTrack].self, from: favData) {
            favoriteTracks = favs.map { var t = $0; t.isFavorite = true; return t }
        }
        favoriteIds = Set(favoriteTracks.map(\.id))

        if let plData = ud.data(forKey: Keys.playlists),
           let pls = try? decoder.decode([UserPlaylist].self, from: plData) {
            playlists = pls
        }

        if let recData = ud.data(forKey: Keys.recent),
           let rec = try? decoder.decode([MusicTrack].self, from: recData) {
            recentlyPlayed = Array(rec.prefix(60))
        }

        if let countData = ud.data(forKey: Keys.playCounts),
           let counts = try? decoder.decode([String: Int].self, from: countData) {
            playCounts = counts
        }
        if ud.object(forKey: Keys.loudnessNorm) != nil {
            loudnessNormalizationEnabled = ud.bool(forKey: Keys.loudnessNorm)
        }
        if let regionRaw = ud.string(forKey: Keys.chartsRegion),
           let region = ChartsRegionOption(rawValue: regionRaw) {
            chartsRegion = region
        }
        if let savedPeer = ud.string(forKey: Keys.handoffPeerUrl) {
            handoffPeerUrl = savedPeer
        }
        if let rawAccent = ud.string(forKey: Keys.manualAccent),
           let parsedAccent = ManualAccentPreset(rawValue: rawAccent) {
            manualAccentPreset = parsedAccent
        }
        if let rawArt = ud.string(forKey: Keys.artworkStyle),
           let parsedArt = ArtworkStyleOption(rawValue: rawArt) {
            artworkStyle = parsedArt
        }
        if ud.object(forKey: Keys.hapticsEnabled) != nil {
            hapticFeedbackEnabled = ud.bool(forKey: Keys.hapticsEnabled)
        }
        if ud.object(forKey: Keys.crossfadeSeconds) != nil {
            crossfadeSeconds = max(0, min(6, ud.integer(forKey: Keys.crossfadeSeconds)))
        }
        if let rawFont = ud.string(forKey: Keys.lyricsFontSize),
           let parsedFont = LyricsFontSizeOption(rawValue: rawFont) {
            lyricsFontSize = parsedFont
        }
        if let rawAlign = ud.string(forKey: Keys.lyricsAlignment),
           let parsedAlign = LyricsAlignmentOption(rawValue: rawAlign) {
            lyricsAlignment = parsedAlign
        }
        if ud.object(forKey: Keys.lyricsOffsetMs) != nil {
            lyricsOffsetMs = max(-2000, min(2000, ud.integer(forKey: Keys.lyricsOffsetMs)))
        }
        if let rawTab = ud.string(forKey: Keys.startupTab),
           let parsedTab = StartupTabOption(rawValue: rawTab) {
            startupTab = parsedTab
        }
        if ud.object(forKey: Keys.showContinue) != nil { showContinueListening = ud.bool(forKey: Keys.showContinue) }
        if ud.object(forKey: Keys.showMixes) != nil { showPersonalMixes = ud.bool(forKey: Keys.showMixes) }
        if ud.object(forKey: Keys.showCharts) != nil { showRegionalCharts = ud.bool(forKey: Keys.showCharts) }
        if ud.object(forKey: Keys.showMoods) != nil { showMoodStrip = ud.bool(forKey: Keys.showMoods) }
        DynamicThemeManager.shared.manualAccentPreset = manualAccentPreset
        if let resumeData = ud.data(forKey: Keys.resumePositions),
           let savedResume = try? decoder.decode([ResumeProgressEntry].self, from: resumeData) {
            continueListening = savedResume.sorted { $0.updatedAtMs > $1.updatedAtMs }
        }

        loadDownloadsIndex()
        loadLocalIndex()
        reconcileTrackFlags()
    }

    private func loadDownloadsIndex() {
        guard let data = try? Data(contentsOf: downloadsIndexURL),
              let saved = try? decoder.decode([MusicTrack].self, from: data) else {
            downloadedTracks = []
            downloadedIds = []
            return
        }
        let valid = saved.filter { track in
            guard let name = track.localFileName, !name.isEmpty else { return false }
            let url = fmMusicDownloadsDir.appendingPathComponent(name)
            return FileManager.default.fileExists(atPath: url.path)
        }.map { track -> MusicTrack in
            var copy = track
            copy.isDownloaded = true
            return copy
        }
        downloadedTracks = valid
        downloadedIds = Set(valid.map(\.id))
    }

    private func loadLocalIndex() {
        guard let data = try? Data(contentsOf: localIndexURL),
              let saved = try? decoder.decode([MusicTrack].self, from: data) else {
            localTracks = []
            return
        }
        localTracks = saved.filter { track in
            guard let url = resolveStoredLocalFileURL(for: track) else { return false }
            return FileManager.default.fileExists(atPath: url.path)
        }
    }

    private func persistTheme() {
        UserDefaults.standard.set(selectedTheme.rawValue, forKey: Keys.theme)
    }

    private func persistEqualizer() {
        if let data = try? encoder.encode(equalizerConfig) {
            UserDefaults.standard.set(data, forKey: Keys.equalizer)
        }
    }

    private func persistFavorites() {
        if let data = try? encoder.encode(favoriteTracks) {
            UserDefaults.standard.set(data, forKey: Keys.favorites)
        }
    }

    private func persistPlaylists() {
        if let data = try? encoder.encode(playlists) {
            UserDefaults.standard.set(data, forKey: Keys.playlists)
        }
    }

    private func persistRecent() {
        if let data = try? encoder.encode(Array(recentlyPlayed.prefix(60))) {
            UserDefaults.standard.set(data, forKey: Keys.recent)
        }
    }

    private func persistPlayCounts() {
        if let data = try? encoder.encode(playCounts) {
            UserDefaults.standard.set(data, forKey: Keys.playCounts)
        }
    }

    private func persistDownloadsIndex() {
        ensureDirectories()
        if let data = try? encoder.encode(downloadedTracks) {
            try? data.write(to: downloadsIndexURL, options: [.atomic])
        }
    }

    private func persistLocalIndex() {
        ensureDirectories()
        if let data = try? encoder.encode(localTracks) {
            try? data.write(to: localIndexURL, options: [.atomic])
        }
    }

    private func reconcileTrackFlags() {
        favoriteIds = Set(favoriteTracks.map(\.id))
        downloadedIds = Set(downloadedTracks.map(\.id))
    }

    // MARK: - Helpers / Track Flags

    func isFavorite(_ trackId: String) -> Bool {
        favoriteIds.contains(trackId)
    }

    func isDownloaded(_ trackId: String) -> Bool {
        downloadedIds.contains(trackId)
    }

    func normalizedTrack(_ track: MusicTrack) -> MusicTrack {
        var copy = track
        copy.isFavorite = favoriteIds.contains(track.id)
        if !copy.isLocalTrack {
            copy.isDownloaded = downloadedIds.contains(track.id)
            if copy.localFileName == nil,
               let dl = downloadedTracks.first(where: { $0.id == track.id }) {
                copy.localFileName = dl.localFileName
            }
        }
        return copy
    }

    func toggleFavorite(_ track: MusicTrack) {
        if favoriteIds.contains(track.id) {
            favoriteTracks.removeAll { $0.id == track.id }
            favoriteIds.remove(track.id)
        } else {
            var copy = track
            copy.isFavorite = true
            copy.isDownloaded = downloadedIds.contains(track.id)
            favoriteTracks.insert(copy, at: 0)
            favoriteIds.insert(track.id)
        }
        persistFavorites()
    }

    func recordTrackPlayed(_ track: MusicTrack) {
        let count = (playCounts[track.id] ?? 0) + 1
        playCounts[track.id] = count
        persistPlayCounts()

        var updated = normalizedTrack(track)
        updated.streamUrl = "" // Avoid persisting expiring GoogleVideo URLs
        recentlyPlayed.removeAll { $0.id == updated.id }
        recentlyPlayed.insert(updated, at: 0)
        if recentlyPlayed.count > 60 {
            recentlyPlayed = Array(recentlyPlayed.prefix(60))
        }
        persistRecent()
    }

    func playCount(for trackId: String) -> Int {
        playCounts[trackId] ?? 0
    }

    // MARK: - Playlists

    @discardableResult
    func createPlaylist(name: String, initialTracks: [MusicTrack] = []) -> UserPlaylist {
        let cleaned = name.trimmingCharacters(in: .whitespacesAndNewlines)
        let title = cleaned.isEmpty ? "Untitled Playlist" : cleaned
        let normalized = initialTracks.map { normalizedTrack($0) }
        let playlist = UserPlaylist(
            id: "pl_\(UUID().uuidString.prefix(12).lowercased())",
            name: title,
            tracks: normalized,
            createdAtMs: Int64(Date().timeIntervalSince1970 * 1000)
        )
        playlists.insert(playlist, at: 0)
        persistPlaylists()
        return playlist
    }

    func deletePlaylist(id: String) {
        playlists.removeAll { $0.id == id }
        persistPlaylists()
    }

    func renamePlaylist(id: String, name: String) {
        let cleaned = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleaned.isEmpty, let idx = playlists.firstIndex(where: { $0.id == id }) else { return }
        playlists[idx].name = cleaned
        persistPlaylists()
    }

    func addTrack(_ track: MusicTrack, toPlaylist playlistId: String) {
        guard let idx = playlists.firstIndex(where: { $0.id == playlistId }) else { return }
        if !playlists[idx].tracks.contains(where: { $0.id == track.id }) {
            playlists[idx].tracks.append(normalizedTrack(track))
            persistPlaylists()
        }
    }

    func removeTrack(id trackId: String, fromPlaylist playlistId: String) {
        guard let idx = playlists.firstIndex(where: { $0.id == playlistId }) else { return }
        playlists[idx].tracks.removeAll { $0.id == trackId }
        persistPlaylists()
    }

    // MARK: - Offline Audio Resolution & Downloads

    func resolveStoredLocalFileURL(for track: MusicTrack) -> URL? {
        guard let name = track.localFileName, !name.isEmpty else { return nil }
        let safeName = (name as NSString).lastPathComponent
        let localCandidate = localMusicDir.appendingPathComponent(safeName)
        if FileManager.default.fileExists(atPath: localCandidate.path) {
            return localCandidate
        }
        let downloadCandidate = fmMusicDownloadsDir.appendingPathComponent(safeName)
        if FileManager.default.fileExists(atPath: downloadCandidate.path) {
            return downloadCandidate
        }
        return nil
    }

    func offlineAudioURL(for track: MusicTrack) -> URL? {
        if let direct = resolveStoredLocalFileURL(for: track) {
            return direct
        }
        if let dl = downloadedTracks.first(where: { $0.id == track.id }),
           let name = dl.localFileName {
            let safeName = (name as NSString).lastPathComponent
            let candidate = fmMusicDownloadsDir.appendingPathComponent(safeName)
            if FileManager.default.fileExists(atPath: candidate.path) {
                return candidate
            }
        }
        return nil
    }

    func downloadAllTracks(_ tracks: [MusicTrack]) async {
        var seen = Set<String>()
        let pending = tracks.filter { track in
            !track.isLocalTrack &&
            seen.insert(track.id).inserted &&
            offlineAudioURL(for: track) == nil &&
            !downloadingTrackIds.contains(track.id)
        }
        guard !pending.isEmpty else {
            lastStatusBanner = "All tracks are already saved offline."
            return
        }
        for track in pending {
            await downloadTrack(track)
        }
    }

    func downloadTrack(_ track: MusicTrack) async {
        guard !track.isLocalTrack, !downloadingTrackIds.contains(track.id) else { return }
        if offlineAudioURL(for: track) != nil {
            lastStatusBanner = "Already saved offline."
            return
        }

        let vid = track.youtubeId.isEmpty ? track.id : track.youtubeId
        guard !vid.isEmpty else {
            lastStatusBanner = "Missing video ID for download."
            return
        }

        downloadingTrackIds.insert(track.id)
        downloadProgress[track.id] = 0.05
        defer {
            downloadingTrackIds.remove(track.id)
            downloadProgress.removeValue(forKey: track.id)
        }

        guard let stream = await InnerTubeClientService.shared.extractPlayerStream(videoId: vid, forceRefresh: true),
              let url = URL(string: stream.streamUrl) else {
            lastStatusBanner = "Could not extract downloadable stream for \(track.title)."
            return
        }

        var req = URLRequest(url: url, timeoutInterval: 60)
        for (key, value) in stream.headers {
            req.setValue(value, forHTTPHeaderField: key)
        }
        if req.value(forHTTPHeaderField: "User-Agent") == nil {
            req.setValue(
                "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_6) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Safari/605.1.15",
                forHTTPHeaderField: "User-Agent"
            )
        }

        ensureDirectories()
        let ext: String
        let lowerMime = stream.mimeType.lowercased()
        if lowerMime.contains("webm") {
            ext = "webm"
        } else if lowerMime.contains("mpeg") || lowerMime.contains("mp3") {
            ext = "mp3"
        } else {
            ext = "m4a"
        }

        let sanitizedVid = sanitizeFilenameComponent(vid)
        let sanitizedTitle = sanitizeFilenameComponent(track.title)
        let finalFileName = "\(sanitizedVid)_\(String(sanitizedTitle.prefix(40))).\(ext)"
        let finalURL = fmMusicDownloadsDir.appendingPathComponent(finalFileName)
        let partURL = fmMusicDownloadsDir.appendingPathComponent(".\(finalFileName).part")

        do {
            try? FileManager.default.removeItem(at: partURL)
            let (tempURL, resp) = try await InnerTubeClientService.shared.urlSession.download(for: req)
            guard let http = resp as? HTTPURLResponse, (200...299).contains(http.statusCode) else {
                lastStatusBanner = "Download server rejected request."
                return
            }

            let attrs = try FileManager.default.attributesOfItem(atPath: tempURL.path)
            let fileSize = (attrs[.size] as? NSNumber)?.int64Value ?? 0
            guard fileSize >= 16 * 1024 else {
                try? FileManager.default.removeItem(at: tempURL)
                lastStatusBanner = "Downloaded file was incomplete."
                return
            }

            downloadProgress[track.id] = 0.9
            try FileManager.default.moveItem(at: tempURL, to: partURL)
            if FileManager.default.fileExists(atPath: finalURL.path) {
                try? FileManager.default.removeItem(at: finalURL)
            }
            try FileManager.default.moveItem(at: partURL, to: finalURL)

            var saved = track
            saved.isDownloaded = true
            saved.isFavorite = favoriteIds.contains(track.id)
            saved.localFileName = finalFileName
            saved.streamUrl = ""

            downloadedTracks.removeAll { $0.id == saved.id }
            downloadedTracks.insert(saved, at: 0)
            downloadedIds.insert(saved.id)
            persistDownloadsIndex()
            lastStatusBanner = "Saved offline: \(track.title)"
        } catch {
            try? FileManager.default.removeItem(at: partURL)
            lastStatusBanner = "Download failed: \(error.localizedDescription)"
        }
    }

    func removeDownload(_ track: MusicTrack) {
        if let name = track.localFileName ?? downloadedTracks.first(where: { $0.id == track.id })?.localFileName {
            let safeName = (name as NSString).lastPathComponent
            let target = fmMusicDownloadsDir.appendingPathComponent(safeName).standardizedFileURL
            let dir = fmMusicDownloadsDir.standardizedFileURL
            if target.path.hasPrefix(dir.path + "/") {
                try? FileManager.default.removeItem(at: target)
            }
        }
        downloadedTracks.removeAll { $0.id == track.id }
        downloadedIds.remove(track.id)
        persistDownloadsIndex()
    }

    // MARK: - Local Audio Files Import & Scan

    private static let supportedAudioExtensions: Set<String> = [
        "mp3", "m4a", "aac", "wav", "flac", "aiff", "aif", "caf", "alac"
    ]

    func importLocalAudioFiles(from urls: [URL]) async {
        ensureDirectories()
        var importedCount = 0

        for url in urls {
            let accessing = url.startAccessingSecurityScopedResource()
            defer {
                if accessing { url.stopAccessingSecurityScopedResource() }
            }

            let ext = url.pathExtension.lowercased()
            guard Self.supportedAudioExtensions.contains(ext) else { continue }

            let baseName = url.deletingPathExtension().lastPathComponent
            let cleanBase = sanitizeFilenameComponent(baseName)
            var destName = "\(cleanBase).\(ext)"
            var destURL = localMusicDir.appendingPathComponent(destName)
            if FileManager.default.fileExists(atPath: destURL.path) {
                let hash = shortSHA256(destName + "\(Date().timeIntervalSince1970)").prefix(6)
                destName = "\(cleanBase)_\(hash).\(ext)"
                destURL = localMusicDir.appendingPathComponent(destName)
            }

            do {
                try FileManager.default.copyItem(at: url, to: destURL)
                importedCount += 1
            } catch {
                continue
            }
        }

        if importedCount > 0 {
            await scanLocalMusicDirectory()
            lastStatusBanner = "Imported \(importedCount) local song\(importedCount == 1 ? "" : "s")."
        }
    }

    func removeLocalTrack(_ track: MusicTrack) {
        if let fileURL = resolveStoredLocalFileURL(for: track) {
            let stdFile = fileURL.standardizedFileURL
            let stdLocal = localMusicDir.standardizedFileURL
            let stdDownloads = fmMusicDownloadsDir.standardizedFileURL
            if stdFile.path.hasPrefix(stdLocal.path + "/") || stdFile.path.hasPrefix(stdDownloads.path + "/") {
                try? FileManager.default.removeItem(at: stdFile)
            }
        }
        localTracks.removeAll { $0.id == track.id }
        persistLocalIndex()
    }

    func scanLocalMusicDirectory() async {
        ensureDirectories()
        let localDir = localMusicDir
        let downloadsDir = fmMusicDownloadsDir
        let existingDownloadedNames = Set(downloadedTracks.compactMap(\.localFileName))
        let existingLocalByFile: [String: MusicTrack] = Dictionary(
            uniqueKeysWithValues: localTracks.compactMap { track in
                guard let name = track.localFileName else { return nil }
                return (name, track)
            }
        )
        let allowed = Self.supportedAudioExtensions

        let scanned: [MusicTrack] = await Task.detached(priority: .utility) {
            let fm = FileManager.default
            var fileURLs: [URL] = []
            for dir in [localDir, downloadsDir] {
                if let items = try? fm.contentsOfDirectory(
                    at: dir,
                    includingPropertiesForKeys: [.isRegularFileKey, .contentModificationDateKey],
                    options: [.skipsHiddenFiles]
                ) {
                    fileURLs.append(contentsOf: items)
                }
            }

            var discovered: [MusicTrack] = []
            for fileURL in fileURLs {
                let ext = fileURL.pathExtension.lowercased()
                guard allowed.contains(ext) else { continue }
                let fileName = fileURL.lastPathComponent
                let inDownloads = fileURL.deletingLastPathComponent().standardizedFileURL == downloadsDir.standardizedFileURL
                if inDownloads && existingDownloadedNames.contains(fileName) {
                    continue
                }

                if let cached = existingLocalByFile[fileName] {
                    discovered.append(cached)
                    continue
                }

                let track = await Self.extractLocalTrackMetadata(fileURL: fileURL)
                discovered.append(track)
            }
            return discovered.sorted { $0.title.localizedCaseInsensitiveCompare($1.title) == .orderedAscending }
        }.value

        localTracks = scanned.map { normalizedTrack($0) }
        persistLocalIndex()
    }

    nonisolated private static func extractLocalTrackMetadata(fileURL: URL) async -> MusicTrack {
        let fileName = fileURL.lastPathComponent
        let baseName = fileURL.deletingPathExtension().lastPathComponent
        var title = baseName
        var artist = "Local Library"
        var album = "On This iPhone"
        var durationSeconds = 180

        if let dashRange = baseName.range(of: " - ") {
            let left = String(baseName[..<dashRange.lowerBound]).trimmingCharacters(in: .whitespacesAndNewlines)
            let right = String(baseName[dashRange.upperBound...]).trimmingCharacters(in: .whitespacesAndNewlines)
            if !left.isEmpty && !right.isEmpty {
                artist = left
                title = right
            }
        }

        let asset = AVURLAsset(url: fileURL)
        do {
            let durationTime = try await asset.load(.duration)
            let secs = CMTimeGetSeconds(durationTime)
            if secs.isFinite && secs > 1 {
                durationSeconds = Int(secs.rounded())
            }
            let metadata = try await asset.load(.commonMetadata)
            for item in metadata {
                guard let key = item.commonKey else { continue }
                if key == .commonKeyTitle, let val = try? await item.load(.stringValue), !val.isEmpty {
                    title = val
                } else if key == .commonKeyArtist, let val = try? await item.load(.stringValue), !val.isEmpty {
                    artist = val
                } else if key == .commonKeyAlbumName, let val = try? await item.load(.stringValue), !val.isEmpty {
                    album = val
                }
            }
        } catch {
            // Keep filename-derived fallback metadata
        }

        let digest = SHA256.hash(data: Data(fileName.utf8))
        let hexId = digest.prefix(8).map { String(format: "%02x", $0) }.joined()
        return MusicTrack(
            id: "local_\(hexId)",
            title: title,
            artist: artist,
            album: album,
            durationSeconds: durationSeconds,
            vibe: "Local File",
            youtubeId: "",
            streamUrl: "",
            lyrics: [],
            isFavorite: false,
            isDownloaded: true,
            thumbnailUrl: "",
            isPodcast: false,
            localFileName: fileName
        )
    }

    // MARK: - Backup Export / Import & Cache Maintenance

    func exportBackupData() throws -> Data {
        let backup = FmMusicBackup(
            version: 1,
            app: "FM Music iOS",
            exportedAt: ISO8601DateFormatter().string(from: Date()),
            likedTracks: favoriteTracks,
            playlists: playlists
        )
        return try encoder.encode(backup)
    }

    func importBackupData(_ data: Data) throws -> (likedCount: Int, playlistCount: Int) {
        let backup = try decoder.decode(FmMusicBackup.self, from: data)
        var addedLikes = 0
        for track in backup.likedTracks.reversed() where !favoriteIds.contains(track.id) {
            var copy = track
            copy.isFavorite = true
            favoriteTracks.insert(copy, at: 0)
            favoriteIds.insert(track.id)
            addedLikes += 1
        }
        persistFavorites()

        var addedPlaylists = 0
        let existingIds = Set(playlists.map(\.id))
        for pl in backup.playlists where !existingIds.contains(pl.id) {
            playlists.append(pl)
            addedPlaylists += 1
        }
        persistPlaylists()

        return (addedLikes, addedPlaylists)
    }

    // MARK: - Long-Mix / Podcast Resume Memory, Sound Capsule, Personal Mixes & Handoff Merge

    func saveResumePosition(for rawTrack: MusicTrack, positionSeconds: Double, durationSeconds: Double) {
        let totalDur = max(durationSeconds, Double(rawTrack.durationSeconds))
        guard rawTrack.isPodcast || totalDur >= 600 else { return }

        if positionSeconds < 8 || (totalDur > 20 && positionSeconds >= totalDur - 15) {
            dismissContinueListening(trackId: rawTrack.id)
            return
        }

        var track = normalizedTrack(rawTrack)
        track.streamUrl = ""
        let entry = ResumeProgressEntry(
            track: track,
            positionSeconds: positionSeconds,
            durationSeconds: totalDur,
            updatedAtMs: Int64(Date().timeIntervalSince1970 * 1000)
        )
        var list = continueListening.filter { $0.track.id != track.id }
        list.insert(entry, at: 0)
        if list.count > 12 {
            list = Array(list.prefix(12))
        }
        continueListening = list
        persistResumePositions()
    }

    func resumePositionSeconds(for trackId: String) -> Double? {
        continueListening.first(where: { $0.track.id == trackId })?.positionSeconds
    }

    func dismissContinueListening(trackId: String) {
        let next = continueListening.filter { $0.track.id != trackId }
        if next.count != continueListening.count {
            continueListening = next
            persistResumePositions()
        }
    }

    private func persistResumePositions() {
        if let data = try? encoder.encode(continueListening) {
            UserDefaults.standard.set(data, forKey: Keys.resumePositions)
        }
    }

    @discardableResult
    func mergeIncomingPlaylists(_ incoming: [UserPlaylist]) -> Int {
        var addedOrUpdated = 0
        for pl in incoming {
            let cleanName = pl.name.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !cleanName.isEmpty else { continue }
            let normalizedIncoming = pl.tracks.map { normalizedTrack($0) }
            if let idx = playlists.firstIndex(where: { $0.id == pl.id || $0.name.caseInsensitiveCompare(cleanName) == .orderedSame }) {
                var existingIds = Set(playlists[idx].tracks.map(\.id))
                var changed = false
                for t in normalizedIncoming where existingIds.insert(t.id).inserted {
                    playlists[idx].tracks.append(t)
                    changed = true
                }
                if changed { addedOrUpdated += 1 }
            } else {
                let copy = UserPlaylist(
                    id: pl.id.isEmpty ? "pl_\(UUID().uuidString.prefix(10).lowercased())" : pl.id,
                    name: cleanName,
                    tracks: normalizedIncoming,
                    createdAtMs: pl.createdAtMs > 0 ? pl.createdAtMs : Int64(Date().timeIntervalSince1970 * 1000)
                )
                playlists.append(copy)
                addedOrUpdated += 1
            }
        }
        if addedOrUpdated > 0 {
            persistPlaylists()
        }
        return addedOrUpdated
    }

    func computeSoundCapsule() -> SoundCapsuleSummary {
        var poolById: [String: MusicTrack] = [:]
        for list in [recentlyPlayed, favoriteTracks, downloadedTracks, localTracks] + playlists.map(\.tracks) {
            for t in list where poolById[t.id] == nil {
                poolById[t.id] = normalizedTrack(t)
            }
        }

        var rankedTracks: [RankedTrackPlay] = []
        var artistCounts: [String: (plays: Int, thumb: String)] = [:]
        var vibeCounts: [String: Int] = [:]
        var totalPlays = 0
        var totalSeconds = 0

        for (trackId, count) in playCounts where count > 0 {
            guard let track = poolById[trackId] else { continue }
            totalPlays += count
            totalSeconds += count * max(120, track.durationSeconds)
            rankedTracks.append(RankedTrackPlay(track: track, plays: count))

            let artistKey = track.artist.trimmingCharacters(in: .whitespacesAndNewlines)
            if !artistKey.isEmpty {
                let prev = artistCounts[artistKey]
                let thumb = prev?.thumb.isEmpty == false ? prev!.thumb : (track.resolvedThumbnailURL?.absoluteString ?? track.thumbnailUrl)
                artistCounts[artistKey] = (plays: (prev?.plays ?? 0) + count, thumb: thumb)
            }
            let vibe = track.vibe.trimmingCharacters(in: .whitespacesAndNewlines)
            if !vibe.isEmpty {
                vibeCounts[vibe, default: 0] += count
            }
        }

        if rankedTracks.isEmpty && !recentlyPlayed.isEmpty {
            for t in recentlyPlayed.prefix(15) {
                totalPlays += 1
                totalSeconds += max(120, t.durationSeconds)
                rankedTracks.append(RankedTrackPlay(track: t, plays: 1))
                let artistKey = t.artist.trimmingCharacters(in: .whitespacesAndNewlines)
                if !artistKey.isEmpty {
                    let prev = artistCounts[artistKey]
                    let thumb = prev?.thumb.isEmpty == false ? prev!.thumb : (t.resolvedThumbnailURL?.absoluteString ?? t.thumbnailUrl)
                    artistCounts[artistKey] = (plays: (prev?.plays ?? 0) + 1, thumb: thumb)
                }
            }
        }

        let topTracks = rankedTracks
            .sorted { $0.plays != $1.plays ? $0.plays > $1.plays : $0.track.title < $1.track.title }
            .prefix(5)
            .map { $0 }

        let topArtists = artistCounts
            .map { RankedArtistPlay(artist: $0.key, plays: $0.value.plays, sampleThumbnailUrl: $0.value.thumb) }
            .sorted { $0.plays != $1.plays ? $0.plays > $1.plays : $0.artist < $1.artist }
            .prefix(5)
            .map { $0 }

        let topVibes = vibeCounts
            .sorted { $0.value > $1.value }
            .prefix(4)
            .map(\.key)

        return SoundCapsuleSummary(
            totalMinutes: Int((Double(totalSeconds) / 60.0).rounded()),
            totalPlays: totalPlays,
            uniqueTracksCount: max(rankedTracks.count, recentlyPlayed.count),
            topArtists: topArtists,
            topTracks: topTracks,
            topVibes: topVibes
        )
    }

    func buildPersonalMixes() -> PersonalMixesResult {
        var pool: [MusicTrack] = []
        var seen = Set<String>()
        for t in (recentlyPlayed + favoriteTracks + playlists.flatMap(\.tracks) + downloadedTracks + localTracks) {
            if seen.insert(t.id).inserted {
                pool.append(normalizedTrack(t))
            }
        }

        let onRepeat = pool
            .sorted {
                let c1 = playCount(for: $0.id)
                let c2 = playCount(for: $1.id)
                if c1 != c2 { return c1 > c2 }
                return favoriteIds.contains($0.id) && !favoriteIds.contains($1.id)
            }
            .filter { playCount(for: $0.id) >= 1 || favoriteIds.contains($0.id) }
            .prefix(12)
            .map { $0 }

        let onRepeatHeadIds = Set(onRepeat.prefix(4).map(\.id))
        let forgottenPool = (favoriteTracks + Array(recentlyPlayed.reversed()) + playlists.flatMap(\.tracks))
        var forgottenSeen = Set<String>()
        var forgottenDeduped: [MusicTrack] = []
        for t in forgottenPool where !onRepeatHeadIds.contains(t.id) && forgottenSeen.insert(t.id).inserted {
            forgottenDeduped.append(normalizedTrack(t))
        }
        let forgottenFavorites = forgottenDeduped
            .sorted { playCount(for: $0.id) < playCount(for: $1.id) }
            .prefix(12)
            .map { $0 }

        return PersonalMixesResult(onRepeat: onRepeat, forgottenFavorites: forgottenFavorites)
    }

    func clearTransientCaches() {
        ArtworkCacheManager.shared.clearAll()
        URLCache.shared.removeAllCachedResponses()
        lastStatusBanner = "Artwork and network caches cleared."
    }

    @discardableResult
    func saveCustomEqualizerPreset(name rawName: String) -> Bool {
        let clean = rawName.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return false }
        let profile = EqualizerProfile(
            id: "custom_\(UUID().uuidString.prefix(8).lowercased())",
            name: clean,
            bands: equalizerConfig.bands
        )
        equalizerConfig.customProfiles.removeAll { $0.name.caseInsensitiveCompare(clean) == .orderedSame }
        equalizerConfig.customProfiles.append(profile)
        equalizerConfig.activeProfileId = profile.id
        equalizerConfig.enabled = true
        return true
    }

    func deleteCustomEqualizerPreset(id: String) {
        equalizerConfig.customProfiles.removeAll { $0.id == id }
        if equalizerConfig.activeProfileId == id {
            equalizerConfig.activeProfileId = "custom"
        }
    }

    private func sanitizeFilenameComponent(_ raw: String) -> String {
        let allowed = CharacterSet.alphanumerics.union(CharacterSet(charactersIn: "-_ "))
        let stripped = raw.unicodeScalars.map { allowed.contains($0) ? Character($0) : "_" }
        let collapsed = String(stripped).trimmingCharacters(in: .whitespacesAndNewlines)
        return collapsed.isEmpty ? "track" : collapsed
    }

    private func shortSHA256(_ raw: String) -> String {
        let digest = SHA256.hash(data: Data(raw.utf8))
        return digest.prefix(8).map { String(format: "%02x", $0) }.joined()
    }
}
