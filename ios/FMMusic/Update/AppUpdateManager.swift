import Foundation

@MainActor
final class AppUpdateManager: ObservableObject {
    static let shared = AppUpdateManager()
    static let officialGithubRepo = "AmRohanOnly/FM-Music-"

    @Published var isChecking = false
    @Published var latestRelease: ReleaseUpdateInfo?
    @Published var errorMessage: String?

    var currentAppVersion: String {
        (Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String) ?? "1.0.0"
    }

    private let skippedTagKey = "fm_ios_skipped_tag_v1"

    private init() {}

    func checkForUpdates(forceManual: Bool = false) async {
        guard !isChecking else { return }
        isChecking = true
        errorMessage = nil
        defer { isChecking = false }

        guard let apiUrl = URL(string: "https://api.github.com/repos/\(Self.officialGithubRepo)/releases?per_page=15") else {
            return
        }
        var req = URLRequest(url: apiUrl, timeoutInterval: 8.0)
        req.setValue("application/vnd.github+json", forHTTPHeaderField: "Accept")
        req.setValue("FM-Music-iOS/\(currentAppVersion)", forHTTPHeaderField: "User-Agent")

        do {
            let (data, resp) = try await URLSession.shared.data(for: req)
            guard let http = resp as? HTTPURLResponse, http.statusCode == 200 else {
                if forceManual { errorMessage = "GitHub Releases returned unexpected status." }
                return
            }
            guard let releases = try JSONSerialization.jsonObject(with: data) as? [[String: Any]] else {
                return
            }

            let iosRelease = releases.first { rel in
                if (rel["draft"] as? Bool) == true { return false }
                let tag = (rel["tag_name"] as? String ?? "").lowercased()
                let assets = (rel["assets"] as? [[String: Any]]) ?? []
                return tag.hasPrefix("ios-") || assets.contains { ($0["name"] as? String ?? "").lowercased().hasSuffix(".ipa") }
            }

            guard let release = iosRelease else {
                latestRelease = ReleaseUpdateInfo(
                    currentVersion: currentAppVersion,
                    latestVersion: currentAppVersion,
                    tagName: "",
                    updateAvailable: false,
                    releaseTitle: "Up to date",
                    releaseNotes: "",
                    downloadUrl: nil,
                    releasePageUrl: URL(string: "https://github.com/\(Self.officialGithubRepo)/releases")!,
                    sizeBytes: 0,
                    isMandatory: false
                )
                return
            }

            let tagName = (release["tag_name"] as? String) ?? ""
            let cleanLatest = stripTagPrefix(tagName)
            let isNewer = compareVersions(cleanLatest, currentAppVersion) > 0
            let assets = (release["assets"] as? [[String: Any]]) ?? []
            let ipaAsset = assets.first { ($0["name"] as? String ?? "").lowercased().hasSuffix(".ipa") }
            let dlUrl = (ipaAsset?["browser_download_url"] as? String).flatMap(URL.init(string:))
            let pageUrl = URL(string: (release["html_url"] as? String) ?? "https://github.com/\(Self.officialGithubRepo)/releases")!
            let size = Int64((ipaAsset?["size"] as? NSNumber)?.int64Value ?? 0)

            let skipped = UserDefaults.standard.string(forKey: skippedTagKey)
            if !forceManual && skipped == tagName {
                return
            }

            latestRelease = ReleaseUpdateInfo(
                currentVersion: currentAppVersion,
                latestVersion: cleanLatest.isEmpty ? currentAppVersion : cleanLatest,
                tagName: tagName,
                updateAvailable: isNewer,
                releaseTitle: (release["name"] as? String) ?? "FM Music iOS \(cleanLatest)",
                releaseNotes: ((release["body"] as? String) ?? "").trimmingCharacters(in: .whitespacesAndNewlines),
                downloadUrl: dlUrl,
                releasePageUrl: pageUrl,
                sizeBytes: size,
                isMandatory: false
            )
        } catch {
            if forceManual {
                errorMessage = error.localizedDescription
            }
        }
    }

    func skipRelease(tag: String) {
        UserDefaults.standard.set(tag, forKey: skippedTagKey)
    }

    private func stripTagPrefix(_ raw: String) -> String {
        var s = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        for prefix in ["ios-v", "ios-", "mac-v", "mac-", "win-v", "win-", "v", "V"] {
            if s.lowercased().hasPrefix(prefix.lowercased()) {
                s = String(s.dropFirst(prefix.count))
                break
            }
        }
        return s.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private func compareVersions(_ aRaw: String, _ bRaw: String) -> Int {
        func parse(_ v: String) -> [Int] {
            stripTagPrefix(v)
                .components(separatedBy: "-").first?
                .components(separatedBy: ".")
                .map { Int($0.prefix(while: { $0.isNumber })) ?? 0 } ?? [0]
        }
        let a = parse(aRaw)
        let b = parse(bRaw)
        let count = max(max(a.count, b.count), 3)
        for i in 0..<count {
            let av = i < a.count ? a[i] : 0
            let bv = i < b.count ? b[i] : 0
            if av > bv { return 1 }
            if av < bv { return -1 }
        }
        return 0
    }
}
