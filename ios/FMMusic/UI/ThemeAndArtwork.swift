import Foundation
import SwiftUI
import UIKit
import ImageIO
import CryptoKit

// MARK: - Bounded Artwork Memory + Disk Cache

final class ArtworkCacheManager {
    static let shared = ArtworkCacheManager()

    private let memoryCache: NSCache<NSString, UIImage> = {
        let cache = NSCache<NSString, UIImage>()
        cache.countLimit = 180
        cache.totalCostLimit = 48 * 1024 * 1024 // 48 MB decoded pixel budget
        return cache
    }()

    private let diskDirectory: URL
    private var inFlightTasks: [String: Task<UIImage?, Never>] = [:]
    private let taskLock = NSLock()
    private let maxDiskBytes: Int64 = 24 * 1024 * 1024

    private init() {
        let caches = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask).first!
        diskDirectory = caches.appendingPathComponent("artwork_thumbs", isDirectory: true)
        try? FileManager.default.createDirectory(at: diskDirectory, withIntermediateDirectories: true)
    }

    func cachedImage(for key: String) -> UIImage? {
        memoryCache.object(forKey: key as NSString)
    }

    func loadImage(for url: URL, maxPixelSize: Int = 240) async -> UIImage? {
        let cacheKey = "\(url.absoluteString)|\(maxPixelSize)"
        if let hit = memoryCache.object(forKey: cacheKey as NSString) {
            return hit
        }

        let existingTask: Task<UIImage?, Never>? = taskLock.withLock {
            inFlightTasks[cacheKey]
        }
        if let task = existingTask {
            return await task.value
        }

        let task = Task.detached(priority: .userInitiated) { [weak self] () -> UIImage? in
            guard let self else { return nil }
            let diskFile = self.diskFileURL(for: cacheKey)

            if let data = try? Data(contentsOf: diskFile),
               let decoded = Self.downsampleImage(data: data, maxPixelSize: maxPixelSize) {
                self.storeInMemory(decoded, key: cacheKey)
                return decoded
            }

            var req = URLRequest(url: url, timeoutInterval: 10)
            req.setValue("Mozilla/5.0 (iPhone; CPU iPhone OS 17_5 like Mac OS X)", forHTTPHeaderField: "User-Agent")
            do {
                let (data, resp) = try await URLSession.shared.data(for: req)
                guard let http = resp as? HTTPURLResponse,
                      (200...299).contains(http.statusCode),
                      data.count > 256,
                      let decoded = Self.downsampleImage(data: data, maxPixelSize: maxPixelSize) else {
                    return nil
                }
                try? data.write(to: diskFile, options: [.atomic])
                self.trimDiskCacheIfNeeded()
                self.storeInMemory(decoded, key: cacheKey)
                return decoded
            } catch {
                return nil
            }
        }

        taskLock.withLock {
            inFlightTasks[cacheKey] = task
        }
        let image = await task.value
        taskLock.withLock {
            _ = inFlightTasks.removeValue(forKey: cacheKey)
        }
        return image
    }

    func clearAll() {
        memoryCache.removeAllObjects()
        let fm = FileManager.default
        if let files = try? fm.contentsOfDirectory(at: diskDirectory, includingPropertiesForKeys: nil) {
            for file in files {
                try? fm.removeItem(at: file)
            }
        }
    }

    private func storeInMemory(_ image: UIImage, key: String) {
        let byteCost: Int
        if let cg = image.cgImage {
            byteCost = max(1, cg.bytesPerRow * cg.height)
        } else {
            byteCost = max(1, Int(image.size.width * image.size.height * 4))
        }
        memoryCache.setObject(image, forKey: key as NSString, cost: byteCost)
    }

    private func diskFileURL(for cacheKey: String) -> URL {
        let digest = SHA256.hash(data: Data(cacheKey.utf8))
        let name = digest.prefix(12).map { String(format: "%02x", $0) }.joined()
        return diskDirectory.appendingPathComponent("\(name).img")
    }

    private func trimDiskCacheIfNeeded() {
        let fm = FileManager.default
        guard let urls = try? fm.contentsOfDirectory(
            at: diskDirectory,
            includingPropertiesForKeys: [.fileSizeKey, .contentModificationDateKey],
            options: [.skipsHiddenFiles]
        ) else { return }

        var totalBytes: Int64 = 0
        var entries: [(url: URL, size: Int64, date: Date)] = []
        for url in urls {
            let vals = try? url.resourceValues(forKeys: [.fileSizeKey, .contentModificationDateKey])
            let sz = Int64(vals?.fileSize ?? 0)
            let dt = vals?.contentModificationDate ?? .distantPast
            totalBytes += sz
            entries.append((url, sz, dt))
        }

        guard totalBytes > maxDiskBytes else { return }
        entries.sort { $0.date < $1.date }
        for item in entries where totalBytes > maxDiskBytes {
            try? fm.removeItem(at: item.url)
            totalBytes -= item.size
        }
    }

    private static func downsampleImage(data: Data, maxPixelSize: Int) -> UIImage? {
        let options: [CFString: Any] = [kCGImageSourceShouldCache: false]
        guard let source = CGImageSourceCreateWithData(data as CFData, options as CFDictionary) else {
            return nil
        }
        let thumbOptions: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceShouldCacheImmediately: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: max(64, maxPixelSize)
        ]
        guard let cgImage = CGImageSourceCreateThumbnailAtIndex(source, 0, thumbOptions as CFDictionary) else {
            return UIImage(data: data)
        }
        return UIImage(cgImage: cgImage)
    }
}

private extension NSLock {
    func withLock<T>(_ body: () -> T) -> T {
        lock()
        defer { unlock() }
        return body()
    }
}

// MARK: - Dynamic Artwork Palette & Liquid Glass Theme Manager

struct ExtractedThemePalette {
    let accent: Color
    let secondary: Color
    let backgroundTint: Color
}

@MainActor
final class DynamicThemeManager: ObservableObject {
    static let shared = DynamicThemeManager()

    @Published var activeTheme: AppThemeId = .liquidGlass {
        didSet { applyFallbackPaletteIfNeeded() }
    }
    @Published var dynamicColorEnabled: Bool = true {
        didSet { applyFallbackPaletteIfNeeded() }
    }
    @Published var manualAccentPreset: ManualAccentPreset = .themeDefault {
        didSet { applyFallbackPaletteIfNeeded() }
    }

    @Published private(set) var accentColor: Color = AppThemeId.liquidGlass.defaultAccent
    @Published private(set) var secondaryColor: Color = Color(red: 0.45, green: 0.62, blue: 0.98)
    @Published private(set) var backgroundTint: Color = Color(red: 0.08, green: 0.11, blue: 0.19)

    private let paletteCache = BoundedMemoryCache<String, ExtractedThemePalette>(maxEntries: 120)
    private var activeTrackKey: String?

    private init() {
        applyFallbackPaletteIfNeeded()
    }

    var canvasBackground: Color {
        switch activeTheme {
        case .liquidGlass:
            return Color(red: 0.03, green: 0.035, blue: 0.055)
        case .oledDynamic:
            return Color.black
        case .obsidianRose:
            return Color(red: 0.055, green: 0.025, blue: 0.045)
        case .azureFrost:
            return Color(red: 0.02, green: 0.045, blue: 0.085)
        case .midnightLime:
            return Color(red: 0.043, green: 0.043, blue: 0.063)
        case .auroraCyan:
            return Color(red: 0.027, green: 0.063, blue: 0.122)
        case .amberVinyl:
            return Color(red: 0.071, green: 0.059, blue: 0.043)
        }
    }

    var cardSurface: Color {
        switch activeTheme {
        case .oledDynamic:
            return Color.white.opacity(0.06)
        default:
            return Color.white.opacity(0.08)
        }
    }

    var primaryAccent: Color {
        if dynamicColorEnabled {
            return accentColor
        }
        return manualAccentPreset.color ?? activeTheme.defaultAccent
    }

    func updateForTrack(_ track: MusicTrack?) {
        guard let track else {
            activeTrackKey = nil
            applyFallbackPaletteIfNeeded()
            return
        }
        guard dynamicColorEnabled, let thumbURL = track.resolvedThumbnailURL else {
            activeTrackKey = track.id
            applyFallbackPaletteIfNeeded()
            return
        }

        let cacheKey = "\(track.id)|\(thumbURL.absoluteString)"
        if activeTrackKey == cacheKey { return }
        activeTrackKey = cacheKey

        if let cached = paletteCache.get(cacheKey) {
            withAnimation(.easeInOut(duration: 0.4)) {
                accentColor = cached.accent
                secondaryColor = cached.secondary
                backgroundTint = cached.backgroundTint
            }
            return
        }

        Task { [weak self] in
            guard let image = await ArtworkCacheManager.shared.loadImage(for: thumbURL, maxPixelSize: 180) else {
                return
            }
            let extracted = await Task.detached(priority: .utility) {
                Self.extractVibrancePalette(from: image)
            }.value
            guard let self, self.activeTrackKey == cacheKey else { return }
            self.paletteCache.set(cacheKey, value: extracted)
            withAnimation(.easeInOut(duration: 0.45)) {
                self.accentColor = extracted.accent
                self.secondaryColor = extracted.secondary
                self.backgroundTint = extracted.backgroundTint
            }
        }
    }

    private func applyFallbackPaletteIfNeeded() {
        withAnimation(.easeInOut(duration: 0.3)) {
            accentColor = manualAccentPreset.color ?? activeTheme.defaultAccent
            switch activeTheme {
            case .liquidGlass:
                secondaryColor = Color(red: 0.48, green: 0.65, blue: 0.96)
                backgroundTint = Color(red: 0.10, green: 0.13, blue: 0.22)
            case .oledDynamic:
                secondaryColor = Color(red: 0.40, green: 0.50, blue: 0.75)
                backgroundTint = Color(red: 0.08, green: 0.10, blue: 0.16)
            case .obsidianRose:
                secondaryColor = Color(red: 0.85, green: 0.28, blue: 0.56)
                backgroundTint = Color(red: 0.22, green: 0.06, blue: 0.14)
            case .azureFrost:
                secondaryColor = Color(red: 0.24, green: 0.68, blue: 1.0)
                backgroundTint = Color(red: 0.05, green: 0.16, blue: 0.28)
            case .midnightLime:
                secondaryColor = Color(red: 0.37, green: 0.51, blue: 0.96)
                backgroundTint = Color(red: 0.08, green: 0.14, blue: 0.09)
            case .auroraCyan:
                secondaryColor = Color(red: 0.18, green: 0.83, blue: 0.75)
                backgroundTint = Color(red: 0.04, green: 0.14, blue: 0.24)
            case .amberVinyl:
                secondaryColor = Color(red: 0.96, green: 0.58, blue: 0.22)
                backgroundTint = Color(red: 0.18, green: 0.12, blue: 0.05)
            }
        }
    }

    nonisolated private static func extractVibrancePalette(from image: UIImage) -> ExtractedThemePalette {
        guard let cg = image.cgImage else {
            return ExtractedThemePalette(
                accent: AppThemeId.liquidGlass.defaultAccent,
                secondary: Color(red: 0.45, green: 0.62, blue: 0.98),
                backgroundTint: Color(red: 0.10, green: 0.13, blue: 0.22)
            )
        }

        let size = 24
        var pixels = [UInt8](repeating: 0, count: size * size * 4)
        let colorSpace = CGColorSpaceCreateDeviceRGB()
        guard let ctx = CGContext(
            data: &pixels,
            width: size,
            height: size,
            bitsPerComponent: 8,
            bytesPerRow: size * 4,
            space: colorSpace,
            bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
        ) else {
            return ExtractedThemePalette(
                accent: AppThemeId.liquidGlass.defaultAccent,
                secondary: Color(red: 0.45, green: 0.62, blue: 0.98),
                backgroundTint: Color(red: 0.10, green: 0.13, blue: 0.22)
            )
        }

        ctx.interpolationQuality = .medium
        ctx.draw(cg, in: CGRect(x: 0, y: 0, width: size, height: size))

        var bestScore = -1.0
        var secondScore = -1.0
        var bestRGB: (r: Double, g: Double, b: Double) = (0.45, 0.72, 1.0)
        var secondRGB: (r: Double, g: Double, b: Double) = (0.28, 0.46, 0.85)
        var avgR = 0.0, avgG = 0.0, avgB = 0.0
        var count = 0.0

        for idx in stride(from: 0, to: pixels.count, by: 4) {
            let r = Double(pixels[idx]) / 255.0
            let g = Double(pixels[idx + 1]) / 255.0
            let b = Double(pixels[idx + 2]) / 255.0
            let a = Double(pixels[idx + 3]) / 255.0
            if a < 0.5 { continue }

            avgR += r
            avgG += g
            avgB += b
            count += 1

            let maxC = max(r, g, b)
            let minC = min(r, g, b)
            let delta = maxC - minC
            let lum = (maxC + minC) * 0.5
            let sat = delta == 0 ? 0 : delta / (1.0 - abs(2.0 * lum - 1.0))

            // Prefer vibrant mid-bright colors rather than near-black or near-white pixels
            let lumWeight = 1.0 - abs(lum - 0.56) * 1.4
            let score = sat * 2.4 + max(0.0, lumWeight)

            if score > bestScore {
                secondScore = bestScore
                secondRGB = bestRGB
                bestScore = score
                bestRGB = (r, g, b)
            } else if score > secondScore && (abs(r - bestRGB.r) + abs(g - bestRGB.g) + abs(b - bestRGB.b)) > 0.35 {
                secondScore = score
                secondRGB = (r, g, b)
            }
        }

        let lift: (Double) -> Double = { v in min(0.95, max(0.28, v * 1.08)) }
        let accent = Color(red: lift(bestRGB.r), green: lift(bestRGB.g), blue: lift(bestRGB.b))
        let secondary = Color(red: lift(secondRGB.r), green: lift(secondRGB.g), blue: lift(secondRGB.b))
        let div = max(1.0, count)
        let tint = Color(
            red: min(0.32, (avgR / div) * 0.55 + 0.03),
            green: min(0.32, (avgG / div) * 0.55 + 0.03),
            blue: min(0.36, (avgB / div) * 0.55 + 0.05)
        )
        return ExtractedThemePalette(accent: accent, secondary: secondary, backgroundTint: tint)
    }
}

// MARK: - Cached Artwork View

struct TrackArtworkView: View {
    let track: MusicTrack?
    let size: CGFloat
    var cornerRadius: CGFloat = 10
    var highRes: Bool = false

    @State private var loadedImage: UIImage?
    @State private var loadedUrlKey: String = ""

    var body: some View {
        let pixelTarget = highRes ? 720 : max(180, Int(size * 2.2))
        let thumbUrl = track?.resolvedThumbnailURL
        let urlKey = "\(thumbUrl?.absoluteString ?? "none")|\(pixelTarget)"

        ZStack {
            if let image = loadedImage {
                Image(uiImage: image)
                    .resizable()
                    .scaledToFill()
                    .frame(width: size, height: size)
                    .transition(.opacity.animation(.easeOut(duration: 0.2)))
            } else {
                fallbackView
                    .frame(width: size, height: size)
            }
        }
        .frame(width: size, height: size)
        .clipShape(RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                .strokeBorder(Color.white.opacity(0.10), lineWidth: 0.75)
        )
        .task(id: urlKey) {
            if let thumbUrl {
                let quickKey = "\(thumbUrl.absoluteString)|\(pixelTarget)"
                if loadedUrlKey == quickKey && loadedImage != nil { return }
                if let cached = ArtworkCacheManager.shared.cachedImage(for: quickKey) {
                    loadedImage = cached
                    loadedUrlKey = quickKey
                    return
                }
                loadedImage = nil
                let fetched = await ArtworkCacheManager.shared.loadImage(for: thumbUrl, maxPixelSize: pixelTarget)
                loadedImage = fetched
                loadedUrlKey = quickKey
            } else {
                loadedImage = nil
                loadedUrlKey = urlKey
            }
        }
    }

    private var fallbackView: some View {
        let isLocal = track?.isLocalTrack ?? false
        return ZStack {
            LinearGradient(
                colors: isLocal
                    ? [Color(red: 0.14, green: 0.28, blue: 0.42), Color(red: 0.08, green: 0.12, blue: 0.22)]
                    : [Color(red: 0.18, green: 0.16, blue: 0.26), Color(red: 0.08, green: 0.08, blue: 0.12)],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )
            Image(systemName: isLocal ? "waveform.circle.fill" : "music.note")
                .font(.system(size: max(16, size * 0.34), weight: .semibold))
                .foregroundStyle(Color.white.opacity(0.62))
        }
    }
}
