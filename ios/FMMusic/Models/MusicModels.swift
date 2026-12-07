import Foundation
import SwiftUI

struct SyncedLyricLine: Codable, Hashable, Identifiable {
    let timestampMs: Int64
    let text: String

    var id: String { "\(timestampMs)-\(text)" }
    var timeSeconds: TimeInterval { Double(timestampMs) / 1000.0 }
}

enum LyricsLanguageMode: String, Codable, CaseIterable, Identifiable {
    case original = "ORIGINAL"
    case hinglish = "HINGLISH"
    case hindi = "HINDI"
    case english = "ENGLISH"

    var id: String { rawValue }

    var label: String {
        switch self {
        case .original: return "Original"
        case .hinglish: return "Hinglish"
        case .hindi: return "Hindi"
        case .english: return "English"
        }
    }
}

struct LyricsResult: Codable, Hashable {
    let found: Bool
    let provider: String
    let isTimeSynced: Bool
    let syncedLines: [SyncedLyricLine]
    let plainLines: [String]
    var languageMode: LyricsLanguageMode = .original
}

struct MusicTrack: Codable, Identifiable, Hashable {
    var id: String
    var title: String
    var artist: String
    var album: String
    var durationSeconds: Int
    var vibe: String
    var youtubeId: String
    var streamUrl: String
    var lyrics: [String]
    var isFavorite: Bool
    var isDownloaded: Bool
    var thumbnailUrl: String
    var isPodcast: Bool
    var localFileName: String?

    init(
        id: String,
        title: String,
        artist: String,
        album: String = "FM Music",
        durationSeconds: Int = 210,
        vibe: String = "Top hits",
        youtubeId: String = "",
        streamUrl: String = "",
        lyrics: [String] = [],
        isFavorite: Bool = false,
        isDownloaded: Bool = false,
        thumbnailUrl: String = "",
        isPodcast: Bool = false,
        localFileName: String? = nil
    ) {
        self.id = id
        self.title = title
        self.artist = artist
        self.album = album
        self.durationSeconds = durationSeconds
        self.vibe = vibe
        self.youtubeId = youtubeId
        self.streamUrl = streamUrl
        self.lyrics = lyrics
        self.isFavorite = isFavorite
        self.isDownloaded = isDownloaded
        self.thumbnailUrl = thumbnailUrl
        self.isPodcast = isPodcast
        self.localFileName = localFileName
    }

    var isLocalTrack: Bool {
        id.hasPrefix("local_") || id.hasPrefix("uploaded_") || (youtubeId.isEmpty && localFileName != nil)
    }

    var durationFormatted: String {
        let total = max(0, durationSeconds)
        let mins = total / 60
        let secs = total % 60
        return String(format: "%d:%02d", mins, secs)
    }

    var resolvedThumbnailURL: URL? {
        var raw = thumbnailUrl.trimmingCharacters(in: .whitespacesAndNewlines)
        if raw.hasPrefix("//") {
            raw = "https:" + raw
        } else if raw.hasPrefix("http://") {
            raw = "https://" + raw.dropFirst(7)
        }
        if let regex = try? NSRegularExpression(pattern: "=w\\d+-h\\d+[^\"&\\s]*") {
            let range = NSRange(raw.startIndex..<raw.endIndex, in: raw)
            raw = regex.stringByReplacingMatches(in: raw, range: range, withTemplate: "=w544-h544-l90-rj")
        }
        if raw.hasPrefix("https://"), let url = URL(string: raw) {
            return url
        }
        let vid = (youtubeId.isEmpty ? id : youtubeId).trimmingCharacters(in: .whitespacesAndNewlines)
        if vid.count == 11, !vid.hasPrefix("dyn"),
           vid.range(of: "^[A-Za-z0-9_-]{11}$", options: .regularExpression) != nil {
            return URL(string: "https://i.ytimg.com/vi/\(vid)/hqdefault.jpg")
        }
        return nil
    }
}

enum RepeatMode: String, Codable, CaseIterable {
    case off
    case all
    case one
}

enum ShuffleMode: String, Codable, CaseIterable {
    case off
    case smart
    case standard
}

struct UserPlaylist: Codable, Identifiable, Hashable {
    var id: String
    var name: String
    var tracks: [MusicTrack]
    var createdAtMs: Int64
}

struct VisitorSessionState: Hashable {
    var isInitialized: Bool = false
    var visitorData: String? = nil
    var clientName: String = "WEB_REMIX"
    var clientVersion: String = "1.20260707.12.00"
    var isPublicBrowsingActive: Bool = false
    var statusMessage: String = "Ready"
}

struct PlayerStreamInfo: Hashable {
    let videoId: String
    let streamUrl: String
    let mimeType: String
    let bitrate: Int
    let contentLength: Int64
    let expiresInSeconds: Int64
    let source: String
    let headers: [String: String]
    let extractedAtDate: Date

    var isExpired: Bool {
        let usable = TimeInterval(max(60, expiresInSeconds - 120))
        return Date().timeIntervalSince(extractedAtDate) >= usable
    }

    var formatDescription: String {
        let kbps = max(64, bitrate / 1000)
        let codec = mimeType.split(separator: ";").first.map(String.init) ?? mimeType
        return "\(source) • \(kbps) kbps \(codec)"
    }
}

struct EqualizerBands: Codable, Hashable {
    var bass: Double // -12...12
    var mids: Double // -12...12
    var treble: Double // -12...12

    static let flat = EqualizerBands(bass: 0, mids: 0, treble: 0)
}

struct EqualizerProfile: Codable, Identifiable, Hashable {
    let id: String
    let name: String
    let bands: EqualizerBands

    static let builtInProfiles: [EqualizerProfile] = [
        EqualizerProfile(id: "flat", name: "Flat", bands: .flat),
        EqualizerProfile(id: "bass-boost", name: "Bass Boost", bands: EqualizerBands(bass: 7, mids: -1, treble: 1)),
        EqualizerProfile(id: "vocal", name: "Vocal Clarity", bands: EqualizerBands(bass: -2, mids: 5, treble: 3)),
        EqualizerProfile(id: "warm", name: "Acoustic Warmth", bands: EqualizerBands(bass: 3, mids: 2, treble: 1)),
        EqualizerProfile(id: "treble", name: "Treble Sparkle", bands: EqualizerBands(bass: 0, mids: 1, treble: 6)),
        EqualizerProfile(id: "late-night", name: "Late Night", bands: EqualizerBands(bass: 4, mids: -2, treble: -3))
    ]
}

struct EqualizerConfig: Codable, Hashable {
    var enabled: Bool = true
    var activeProfileId: String = "flat"
    var bands: EqualizerBands = .flat
    var customProfiles: [EqualizerProfile] = []

    init(
        enabled: Bool = true,
        activeProfileId: String = "flat",
        bands: EqualizerBands = .flat,
        customProfiles: [EqualizerProfile] = []
    ) {
        self.enabled = enabled
        self.activeProfileId = activeProfileId
        self.bands = bands
        self.customProfiles = customProfiles
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        enabled = try c.decodeIfPresent(Bool.self, forKey: .enabled) ?? true
        activeProfileId = try c.decodeIfPresent(String.self, forKey: .activeProfileId) ?? "flat"
        bands = try c.decodeIfPresent(EqualizerBands.self, forKey: .bands) ?? .flat
        customProfiles = try c.decodeIfPresent([EqualizerProfile].self, forKey: .customProfiles) ?? []
    }
}

enum AppThemeId: String, Codable, CaseIterable, Identifiable {
    case liquidGlass = "LIQUID_GLASS"
    case oledDynamic = "OLED_DYNAMIC"
    case obsidianRose = "OBSIDIAN_ROSE"
    case azureFrost = "AZURE_FROST"
    case midnightLime = "MIDNIGHT_LIME"
    case auroraCyan = "AURORA_CYAN"
    case amberVinyl = "AMBER_VINYL"

    var id: String { rawValue }

    var displayName: String {
        switch self {
        case .liquidGlass: return "Liquid Glass"
        case .oledDynamic: return "OLED Black"
        case .obsidianRose: return "Velvet Rose"
        case .azureFrost: return "Apple Azure"
        case .midnightLime: return "Midnight Lime"
        case .auroraCyan: return "Aurora Glass"
        case .amberVinyl: return "Amber Vinyl"
        }
    }

    var defaultAccent: Color {
        switch self {
        case .liquidGlass: return Color(red: 0.96, green: 0.96, blue: 0.97)
        case .oledDynamic: return Color(red: 0.85, green: 0.87, blue: 0.96)
        case .obsidianRose: return Color(red: 1.0, green: 0.45, blue: 0.62)
        case .azureFrost: return Color(red: 0.0, green: 0.48, blue: 1.0)
        case .midnightLime: return Color(red: 0.73, green: 0.95, blue: 0.42)
        case .auroraCyan: return Color(red: 0.22, green: 0.74, blue: 0.97)
        case .amberVinyl: return Color(red: 0.98, green: 0.75, blue: 0.14)
        }
    }
}

enum ArtworkStyleOption: String, Codable, CaseIterable, Identifiable {
    case card = "CARD"
    case vinyl = "VINYL"
    case glow = "GLOW"

    var id: String { rawValue }
    var displayName: String {
        switch self {
        case .card: return "Card"
        case .vinyl: return "Vinyl"
        case .glow: return "Glow"
        }
    }
}

enum LyricsFontSizeOption: String, Codable, CaseIterable, Identifiable {
    case compact = "COMPACT"
    case large = "LARGE"
    case xlarge = "XLARGE"

    var id: String { rawValue }
    var displayName: String {
        switch self {
        case .compact: return "Small"
        case .large: return "Large"
        case .xlarge: return "XL"
        }
    }
}

enum LyricsAlignmentOption: String, Codable, CaseIterable, Identifiable {
    case left = "LEFT"
    case center = "CENTER"

    var id: String { rawValue }
    var displayName: String {
        switch self {
        case .left: return "Left"
        case .center: return "Center"
        }
    }
}

enum StartupTabOption: String, Codable, CaseIterable, Identifiable {
    case home = "HOME"
    case search = "SEARCH"
    case library = "LIBRARY"

    var id: String { rawValue }
    var displayName: String {
        switch self {
        case .home: return "Home"
        case .search: return "Search"
        case .library: return "Library"
        }
    }
}

enum ManualAccentPreset: String, Codable, CaseIterable, Identifiable {
    case themeDefault = "theme-default"
    case platinum = "platinum"
    case roseQuartz = "rose-quartz"
    case sageMint = "sage-mint"
    case youtubeRed = "yt-red"
    case electricLime = "electric-lime"
    case appleAzure = "apple-azure"
    case royalPurple = "royal-purple"
    case warmAmber = "warm-amber"

    var id: String { rawValue }

    var displayName: String {
        switch self {
        case .themeDefault: return "Theme Default"
        case .platinum: return "Platinum"
        case .roseQuartz: return "Rose"
        case .sageMint: return "Mint"
        case .youtubeRed: return "Red"
        case .electricLime: return "Lime"
        case .appleAzure: return "Azure"
        case .royalPurple: return "Purple"
        case .warmAmber: return "Amber"
        }
    }

    var color: Color? {
        switch self {
        case .themeDefault: return nil
        case .platinum: return Color(red: 0.96, green: 0.96, blue: 0.97)
        case .roseQuartz: return Color(red: 1.0, green: 0.71, blue: 0.78)
        case .sageMint: return Color(red: 0.62, green: 0.89, blue: 0.75)
        case .youtubeRed: return Color(red: 1.0, green: 0.16, blue: 0.16)
        case .electricLime: return Color(red: 0.73, green: 0.95, blue: 0.42)
        case .appleAzure: return Color(red: 0.0, green: 0.48, blue: 1.0)
        case .royalPurple: return Color(red: 0.55, green: 0.36, blue: 0.96)
        case .warmAmber: return Color(red: 0.98, green: 0.75, blue: 0.14)
        }
    }
}

struct ReleaseUpdateInfo: Hashable {
    let currentVersion: String
    let latestVersion: String
    let tagName: String
    let updateAvailable: Bool
    let releaseTitle: String
    let releaseNotes: String
    let downloadUrl: URL?
    let releasePageUrl: URL
    let sizeBytes: Int64
    let isMandatory: Bool

    var sizeFormatted: String {
        if sizeBytes <= 0 { return "iOS IPA" }
        let mb = Double(sizeBytes) / (1024.0 * 1024.0)
        return String(format: "%.1f MB", mb)
    }
}

struct FmMusicBackup: Codable {
    let version: Int
    let app: String
    let exportedAt: String
    let likedTracks: [MusicTrack]
    let playlists: [UserPlaylist]
}

final class BoundedMemoryCache<Key: Hashable, Value> {
    private struct Entry {
        let value: Value
        let insertedAt: Date
        var lastAccessTick: UInt64
    }

    private let maxEntries: Int
    private let ttlSeconds: TimeInterval
    private let lock = NSLock()
    private var storage: [Key: Entry] = [:]
    private var accessCounter: UInt64 = 0

    init(maxEntries: Int, ttlSeconds: TimeInterval = 0) {
        self.maxEntries = max(1, maxEntries)
        self.ttlSeconds = ttlSeconds
    }

    func get(_ key: Key) -> Value? {
        lock.lock()
        defer { lock.unlock() }
        guard var entry = storage[key] else { return nil }
        if ttlSeconds > 0, Date().timeIntervalSince(entry.insertedAt) > ttlSeconds {
            storage.removeValue(forKey: key)
            return nil
        }
        accessCounter &+= 1
        entry.lastAccessTick = accessCounter
        storage[key] = entry
        return entry.value
    }

    func set(_ key: Key, value: Value) {
        lock.lock()
        defer { lock.unlock() }
        accessCounter &+= 1
        if storage[key] == nil, storage.count >= maxEntries {
            if let oldest = storage.min(by: { $0.value.lastAccessTick < $1.value.lastAccessTick })?.key {
                storage.removeValue(forKey: oldest)
            }
        }
        storage[key] = Entry(value: value, insertedAt: Date(), lastAccessTick: accessCounter)
    }

    func remove(_ key: Key) {
        lock.lock()
        defer { lock.unlock() }
        storage.removeValue(forKey: key)
    }

    func clear() {
        lock.lock()
        defer { lock.unlock() }
        storage.removeAll()
    }
}

enum RadioTunerMode: String, Codable, CaseIterable, Identifiable {
    case all = "all"
    case familiar = "familiar"
    case discover = "discover"
    case deepCuts = "deep-cuts"
    case chill = "chill"
    case upbeat = "upbeat"

    var id: String { rawValue }

    var displayName: String {
        switch self {
        case .all: return "All"
        case .familiar: return "Familiar"
        case .discover: return "Discover"
        case .deepCuts: return "Deep Cuts"
        case .chill: return "Chill"
        case .upbeat: return "Upbeat"
        }
    }

    var searchHint: String {
        switch self {
        case .all: return ""
        case .familiar: return "top hits popular classics"
        case .discover: return "hidden gems new indie discoveries"
        case .deepCuts: return "album deep cuts b-sides acoustic"
        case .chill: return "chill lofi soft late night acoustic"
        case .upbeat: return "upbeat high energy dance tempo"
        }
    }
}

enum ChartsRegionOption: String, Codable, CaseIterable, Identifiable {
    case global = "ZZ"
    case india = "IN"
    case us = "US"
    case uk = "GB"

    var id: String { rawValue }

    var displayName: String {
        switch self {
        case .global: return "Global"
        case .india: return "India"
        case .us: return "US"
        case .uk: return "UK"
        }
    }
}

struct ResumeProgressEntry: Codable, Identifiable, Hashable {
    var id: String { track.id }
    let track: MusicTrack
    var positionSeconds: Double
    var durationSeconds: Double
    var updatedAtMs: Int64
}

struct RankedTrackPlay: Identifiable, Hashable {
    var id: String { track.id }
    let track: MusicTrack
    let plays: Int
}

struct RankedArtistPlay: Identifiable, Hashable {
    var id: String { artist }
    let artist: String
    let plays: Int
    let sampleThumbnailUrl: String
}

struct SoundCapsuleSummary: Hashable {
    let totalMinutes: Int
    let totalPlays: Int
    let uniqueTracksCount: Int
    let topArtists: [RankedArtistPlay]
    let topTracks: [RankedTrackPlay]
    let topVibes: [String]
}

struct PersonalMixesResult: Hashable {
    let onRepeat: [MusicTrack]
    let forgottenFavorites: [MusicTrack]
}

struct LanPeerDevice: Identifiable, Hashable {
    var id: String { url }
    let name: String
    let platform: String
    let url: String
    let version: String
    let currentTitle: String?
    let currentArtist: String?
    let isPlaying: Bool
}

struct HandoffPullResult: Hashable {
    let track: MusicTrack
    let queue: [MusicTrack]
    let positionSeconds: Double
    let isPlaying: Bool
    let deviceName: String
    let playlists: [UserPlaylist]
}
