import SwiftUI
import UniformTypeIdentifiers

// MARK: - Shared Track Row Component

struct TrackRowView: View {
    let track: MusicTrack
    var queueContext: [MusicTrack]? = nil
    var onRemoveFromPlaylist: (() -> Void)? = nil

    @ObservedObject private var audio = AudioPlaybackManager.shared
    @ObservedObject private var store = LibraryStore.shared
    @ObservedObject private var theme = DynamicThemeManager.shared

    @State private var showPlaylistPicker = false

    private var isCurrent: Bool { audio.currentTrack?.id == track.id }
    private var isLiked: Bool { store.isFavorite(track.id) }
    private var isSavedOffline: Bool { store.isDownloaded(track.id) }
    private var isDownloading: Bool { store.downloadingTrackIds.contains(track.id) }

    var body: some View {
        HStack(spacing: 12) {
            Button {
                audio.playTrack(track, inQueue: queueContext)
            } label: {
                HStack(spacing: 12) {
                    ZStack {
                        TrackArtworkView(track: track, size: 52, cornerRadius: 10)
                        if isCurrent {
                            RoundedRectangle(cornerRadius: 10, style: .continuous)
                                .fill(Color.black.opacity(0.45))
                                .frame(width: 52, height: 52)
                            Image(systemName: audio.isPlaying ? "waveform" : "pause.fill")
                                .font(.system(size: 16, weight: .bold))
                                .foregroundStyle(theme.primaryAccent)
                        }
                    }

                    VStack(alignment: .leading, spacing: 3) {
                        HStack(spacing: 5) {
                            Text(track.title)
                                .font(.system(size: 15, weight: .semibold))
                                .foregroundStyle(isCurrent ? theme.primaryAccent : .white)
                                .lineLimit(1)
                            if track.isLocalTrack {
                                Image(systemName: "iphone")
                                    .font(.caption2)
                                    .foregroundStyle(theme.secondaryColor)
                            } else if isSavedOffline {
                                Image(systemName: "arrow.down.circle.fill")
                                    .font(.caption2)
                                    .foregroundStyle(theme.primaryAccent)
                            }
                        }

                        Text("\(track.artist) • \(track.durationFormatted)")
                            .font(.system(size: 13))
                            .foregroundStyle(.white.opacity(0.62))
                            .lineLimit(1)
                    }
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            Spacer()

            if isDownloading {
                ProgressView()
                    .scaleEffect(0.8)
                    .tint(theme.primaryAccent)
            }

            Button {
                store.toggleFavorite(track)
            } label: {
                Image(systemName: isLiked ? "heart.fill" : "heart")
                    .font(.system(size: 16))
                    .foregroundStyle(isLiked ? Color(red: 1.0, green: 0.34, blue: 0.50) : .white.opacity(0.55))
                    .frame(width: 32, height: 32)
            }
            .buttonStyle(.plain)

            Menu {
                Button {
                    audio.playTrack(track, inQueue: queueContext)
                } label: {
                    Label("Play Now", systemImage: "play.fill")
                }

                Button {
                    audio.insertNext(track)
                } label: {
                    Label("Play Next", systemImage: "text.insert")
                }

                Button {
                    audio.appendToQueue(track)
                } label: {
                    Label("Add to Queue", systemImage: "text.append")
                }

                if !track.isLocalTrack {
                    Button {
                        audio.playRadio(startingWith: track)
                    } label: {
                        Label("Start Song Radio", systemImage: "dot.radiowaves.left.and.right")
                    }
                }

                Button {
                    showPlaylistPicker = true
                } label: {
                    Label("Add to Playlist", systemImage: "text.badge.plus")
                }

                if !track.isLocalTrack {
                    if isSavedOffline {
                        Button(role: .destructive) {
                            store.removeDownload(track)
                        } label: {
                            Label("Remove Download", systemImage: "trash")
                        }
                    } else {
                        Button {
                            Task { await store.downloadTrack(track) }
                        } label: {
                            Label("Download Offline", systemImage: "arrow.down.circle")
                        }
                    }
                } else {
                    Button(role: .destructive) {
                        store.removeLocalTrack(track)
                    } label: {
                        Label("Delete Local Audio", systemImage: "trash")
                    }
                }

                if let onRemoveFromPlaylist {
                    Divider()
                    Button(role: .destructive, action: onRemoveFromPlaylist) {
                        Label("Remove from Playlist", systemImage: "minus.circle")
                    }
                }
            } label: {
                Image(systemName: "ellipsis")
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(.white.opacity(0.62))
                    .frame(width: 30, height: 32)
            }
        }
        .padding(.vertical, 6)
        .sheet(isPresented: $showPlaylistPicker) {
            PlaylistPickerSheet(track: track)
        }
    }
}

// MARK: - Queue Sheet

struct QueueSheetView: View {
    @Environment(\.dismiss) private var dismiss
    @ObservedObject private var audio = AudioPlaybackManager.shared
    @ObservedObject private var theme = DynamicThemeManager.shared

    var body: some View {
        NavigationStack {
            List {
                if let current = audio.currentTrack {
                    Section("Now Playing") {
                        HStack(spacing: 12) {
                            TrackArtworkView(track: current, size: 46, cornerRadius: 8)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(current.title)
                                    .font(.headline)
                                    .foregroundStyle(theme.primaryAccent)
                                    .lineLimit(1)
                                Text(current.artist)
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                    .lineLimit(1)
                            }
                        }
                    }
                }

                Section("Up Next (\(max(0, audio.queue.count - (audio.currentIndex + 1))))") {
                    let nextStart = min(audio.queue.count, max(0, audio.currentIndex + 1))
                    if nextStart >= audio.queue.count {
                        Text("Queue is clear. Tap Next or enable Radio for continuous discovery.")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    } else {
                        ForEach(nextStart..<audio.queue.count, id: \.self) { idx in
                            let item = audio.queue[idx]
                            Button {
                                audio.playTrack(item, inQueue: audio.queue)
                            } label: {
                                HStack(spacing: 12) {
                                    TrackArtworkView(track: item, size: 42, cornerRadius: 8)
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(item.title)
                                            .font(.subheadline.weight(.semibold))
                                            .foregroundStyle(.primary)
                                            .lineLimit(1)
                                        Text(item.artist)
                                            .font(.caption)
                                            .foregroundStyle(.secondary)
                                            .lineLimit(1)
                                    }
                                    Spacer()
                                    Text(item.durationFormatted)
                                        .font(.caption.monospacedDigit())
                                        .foregroundStyle(.secondary)
                                }
                            }
                            .swipeActions(edge: .trailing) {
                                Button(role: .destructive) {
                                    audio.removeFromQueue(at: idx)
                                } label: {
                                    Label("Remove", systemImage: "trash")
                                }
                            }
                        }
                    }
                }
            }
            .navigationTitle("Up Next Queue")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    if audio.queue.count > 1 {
                        Button("Clear") {
                            audio.clearUpcomingQueue()
                        }
                    }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Done") { dismiss() }
                }
            }
        }
        .preferredColorScheme(.dark)
    }
}

// MARK: - Equalizer & Speed Sheet

struct EqualizerSheetView: View {
    @Environment(\.dismiss) private var dismiss
    @ObservedObject private var store = LibraryStore.shared
    @ObservedObject private var audio = AudioPlaybackManager.shared
    @ObservedObject private var theme = DynamicThemeManager.shared

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 20) {
                    HStack {
                        VStack(alignment: .leading, spacing: 3) {
                            Text("Acoustic Profile")
                                .font(.headline)
                            Text("Saved across sessions for FM Music")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                        Spacer()
                        Toggle("", isOn: $store.equalizerConfig.enabled)
                            .labelsHidden()
                            .tint(theme.primaryAccent)
                    }
                    .padding()
                    .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 16))

                    frequencyCurveCard

                    VStack(alignment: .leading, spacing: 10) {
                        Text("Presets")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(.secondary)
                        LazyVGrid(columns: [GridItem(.adaptive(minimum: 110), spacing: 8)], spacing: 8) {
                            ForEach(EqualizerProfile.builtInProfiles) { profile in
                                let active = store.equalizerConfig.activeProfileId == profile.id
                                Button {
                                    store.equalizerConfig.activeProfileId = profile.id
                                    store.equalizerConfig.bands = profile.bands
                                } label: {
                                    Text(profile.name)
                                        .font(.caption.weight(.semibold))
                                        .foregroundStyle(active ? .black : .white)
                                        .frame(maxWidth: .infinity)
                                        .padding(.vertical, 10)
                                        .background(active ? theme.primaryAccent : Color.white.opacity(0.08), in: RoundedRectangle(cornerRadius: 12))
                                }
                            }
                        }
                    }

                    VStack(spacing: 14) {
                        eqSlider(title: "Bass (60 Hz)", value: Binding(
                            get: { store.equalizerConfig.bands.bass },
                            set: { val in
                                store.equalizerConfig.bands.bass = val
                                store.equalizerConfig.activeProfileId = "custom"
                            }
                        ))
                        eqSlider(title: "Mids (1 kHz)", value: Binding(
                            get: { store.equalizerConfig.bands.mids },
                            set: { val in
                                store.equalizerConfig.bands.mids = val
                                store.equalizerConfig.activeProfileId = "custom"
                            }
                        ))
                        eqSlider(title: "Treble (12 kHz)", value: Binding(
                            get: { store.equalizerConfig.bands.treble },
                            set: { val in
                                store.equalizerConfig.bands.treble = val
                                store.equalizerConfig.activeProfileId = "custom"
                            }
                        ))
                    }
                    .padding()
                    .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 16))

                    VStack(alignment: .leading, spacing: 10) {
                        HStack {
                            Text("Playback Speed")
                                .font(.headline)
                            Spacer()
                            Text(String(format: "%.2gx", audio.playbackSpeed))
                                .font(.subheadline.monospacedDigit().weight(.bold))
                                .foregroundStyle(theme.primaryAccent)
                        }
                        Slider(value: $audio.playbackSpeed, in: 0.5...2.0, step: 0.05)
                            .tint(theme.primaryAccent)
                        HStack {
                            ForEach([0.75, 1.0, 1.25, 1.5, 2.0], id: \.self) { speed in
                                Button {
                                    audio.playbackSpeed = speed
                                } label: {
                                    Text("\(speed, specifier: "%g")x")
                                        .font(.caption.weight(.semibold))
                                        .padding(.horizontal, 10)
                                        .padding(.vertical, 6)
                                        .background(abs(audio.playbackSpeed - speed) < 0.01 ? theme.primaryAccent : Color.white.opacity(0.08), in: Capsule())
                                        .foregroundStyle(abs(audio.playbackSpeed - speed) < 0.01 ? .black : .white)
                                }
                            }
                        }
                    }
                    .padding()
                    .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 16))
                }
                .padding()
            }
            .navigationTitle("Equalizer & Speed")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Done") { dismiss() }
                }
            }
        }
        .preferredColorScheme(.dark)
    }

    private var frequencyCurveCard: some View {
        let b = store.equalizerConfig.bands
        return Canvas { ctx, size in
            let midY = size.height / 2
            let scale = size.height * 0.36 / 12.0
            let points = [
                CGPoint(x: 0, y: midY - b.bass * scale),
                CGPoint(x: size.width * 0.28, y: midY - b.bass * 0.7 * scale),
                CGPoint(x: size.width * 0.5, y: midY - b.mids * scale),
                CGPoint(x: size.width * 0.75, y: midY - (b.mids + b.treble) * 0.45 * scale),
                CGPoint(x: size.width, y: midY - b.treble * scale)
            ]
            var path = Path()
            path.move(to: points[0])
            for i in 1..<points.count {
                let prev = points[i - 1]
                let cur = points[i]
                let mid = CGPoint(x: (prev.x + cur.x) / 2, y: prev.y)
                let mid2 = CGPoint(x: (prev.x + cur.x) / 2, y: cur.y)
                path.addCurve(to: cur, control1: mid, control2: mid2)
            }
            ctx.stroke(path, with: .color(theme.primaryAccent), lineWidth: 3)
        }
        .frame(height: 110)
        .padding()
        .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 16))
    }

    private func eqSlider(title: String, value: Binding<Double>) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                Text(title).font(.subheadline.weight(.medium))
                Spacer()
                Text(String(format: "%+.0f dB", value.wrappedValue))
                    .font(.caption.monospacedDigit())
                    .foregroundStyle(theme.primaryAccent)
            }
            Slider(value: value, in: -12...12, step: 1)
                .tint(theme.primaryAccent)
        }
    }
}

// MARK: - Sleep Timer Sheet

struct SleepTimerSheetView: View {
    @Environment(\.dismiss) private var dismiss
    @ObservedObject private var audio = AudioPlaybackManager.shared

    private let options = [10, 15, 30, 45, 60, 90]

    var body: some View {
        NavigationStack {
            List {
                if let remaining = audio.sleepTimerRemainingSeconds {
                    Section("Active Timer") {
                        HStack {
                            Label("Pauses in \(remaining / 60)m \(remaining % 60)s", systemImage: "moon.zzz.fill")
                            Spacer()
                            Button("Turn Off", role: .destructive) {
                                audio.setSleepTimer(minutes: nil)
                                dismiss()
                            }
                        }
                    }
                }

                Section("Set Sleep Timer") {
                    ForEach(options, id: \.self) { mins in
                        Button {
                            audio.setSleepTimer(minutes: mins)
                            dismiss()
                        } label: {
                            Text("\(mins) minutes")
                        }
                    }
                }
            }
            .navigationTitle("Sleep Timer")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Close") { dismiss() }
                }
            }
        }
        .preferredColorScheme(.dark)
    }
}

// MARK: - Playlist Picker & Creator & Importer Sheets

struct PlaylistPickerSheet: View {
    @Environment(\.dismiss) private var dismiss
    @ObservedObject private var store = LibraryStore.shared
    let track: MusicTrack

    @State private var newName = ""

    var body: some View {
        NavigationStack {
            List {
                Section("Create New Playlist") {
                    HStack {
                        TextField("Playlist name", text: $newName)
                        Button("Create") {
                            _ = store.createPlaylist(name: newName, initialTracks: [track])
                            dismiss()
                        }
                        .disabled(newName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    }
                }

                Section("Existing Playlists") {
                    if store.playlists.isEmpty {
                        Text("No playlists yet")
                            .foregroundStyle(.secondary)
                    } else {
                        ForEach(store.playlists) { playlist in
                            Button {
                                store.addTrack(track, toPlaylist: playlist.id)
                                dismiss()
                            } label: {
                                HStack {
                                    Text(playlist.name)
                                    Spacer()
                                    Text("\(playlist.tracks.count) songs")
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                }
                            }
                        }
                    }
                }
            }
            .navigationTitle("Add to Playlist")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Cancel") { dismiss() }
                }
            }
        }
        .preferredColorScheme(.dark)
    }
}

struct ImportPlaylistSheet: View {
    @Environment(\.dismiss) private var dismiss
    @ObservedObject private var store = LibraryStore.shared

    @State private var rawInput = ""
    @State private var customName = ""
    @State private var isImporting = false
    @State private var statusText: String?

    var body: some View {
        NavigationStack {
            Form {
                Section("Paste Playlist URL, M3U, or Track List") {
                    TextField("Custom playlist name (optional)", text: $customName)
                    TextEditor(text: $rawInput)
                        .frame(minHeight: 150)
                        .font(.footnote.monospaced())
                }

                Section {
                    Button {
                        Task { await performImport() }
                    } label: {
                        HStack {
                            if isImporting {
                                ProgressView().padding(.trailing, 6)
                            }
                            Text(isImporting ? "Matching Tracks..." : "Import Playlist")
                                .fontWeight(.semibold)
                        }
                    }
                    .disabled(isImporting || rawInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }

                if let statusText {
                    Section("Result") {
                        Text(statusText)
                            .font(.footnote)
                    }
                }
            }
            .navigationTitle("Import Playlist")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Close") { dismiss() }
                }
            }
        }
        .preferredColorScheme(.dark)
    }

    private func performImport() async {
        isImporting = true
        statusText = nil
        do {
            let result = try await PlaylistImportRepository.shared.importPlaylist(
                rawInput: rawInput,
                customName: customName
            )
            store.createPlaylist(name: result.playlistName, initialTracks: result.tracks)
            statusText = "Imported \"\(result.playlistName)\" (\(result.matchedCount) songs from \(result.sourcePlatform))."
            isImporting = false
            dismiss()
        } catch {
            statusText = error.localizedDescription
            isImporting = false
        }
    }
}

// MARK: - Settings / Backup / Sideload Updates Sheet

struct SettingsSheetView: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @ObservedObject private var store = LibraryStore.shared
    @ObservedObject private var theme = DynamicThemeManager.shared
    @ObservedObject private var innerTube = InnerTubeClientService.shared
    @ObservedObject private var updater = AppUpdateManager.shared

    @State private var showAudioImporter = false
    @State private var showBackupImporter = false
    @State private var showBackupExporter = false
    @State private var backupDocument: JSONBackupDocument?
    @State private var alertMessage: String?

    var body: some View {
        NavigationStack {
            List {
                Section("Appearance & Behavior") {
                    Picker("Theme", selection: $store.selectedTheme) {
                        ForEach(AppThemeId.allCases) { item in
                            Text(item.displayName).tag(item)
                        }
                    }
                    .onChange(of: store.selectedTheme) { newTheme in
                        theme.activeTheme = newTheme
                    }

                    Toggle("Dynamic Artwork Color", isOn: $store.dynamicColorEnabled)
                        .onChange(of: store.dynamicColorEnabled) { enabled in
                            theme.dynamicColorEnabled = enabled
                            theme.updateForTrack(AudioPlaybackManager.shared.currentTrack)
                        }

                    Toggle("Smart Shuffle (Favorites Priority)", isOn: $store.smartShuffleEnabled)
                }

                Section("Local Music & Files App") {
                    Button {
                        showAudioImporter = true
                    } label: {
                        Label("Import Audio Files (MP3, M4A, FLAC, WAV)", systemImage: "folder.badge.plus")
                    }

                    Button {
                        Task {
                            await store.scanLocalMusicDirectory()
                            alertMessage = "Scanned On My iPhone -> FM Music folder (\(store.localTracks.count) local tracks)."
                        }
                    } label: {
                        Label("Rescan FM Music Folder", systemImage: "arrow.triangle.2.circlepath")
                    }

                    Text("Files placed in Files -> On My iPhone -> FM Music appear automatically in Library -> Local.")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }

                Section("Backup & Maintenance") {
                    Button {
                        do {
                            let data = try store.exportBackupData()
                            backupDocument = JSONBackupDocument(data: data)
                            showBackupExporter = true
                        } catch {
                            alertMessage = "Export failed: \(error.localizedDescription)"
                        }
                    } label: {
                        Label("Export Likes & Playlists Backup (.json)", systemImage: "square.and.arrow.up")
                    }

                    Button {
                        showBackupImporter = true
                    } label: {
                        Label("Restore Backup (.json)", systemImage: "square.and.arrow.down")
                    }

                    Button {
                        store.clearTransientCaches()
                        alertMessage = "Cleared artwork & HTTP caches."
                    } label: {
                        Label("Clear Artwork & Network Caches", systemImage: "sparkles")
                    }
                }

                Section("iOS Sideload & Updates") {
                    HStack {
                        Text("Version")
                        Spacer()
                        Text("v\(updater.currentAppVersion)")
                            .foregroundStyle(.secondary)
                    }

                    HStack {
                        Text("InnerTube Session")
                        Spacer()
                        Text(innerTube.sessionState.isInitialized ? "Active" : "Connecting")
                            .foregroundStyle(innerTube.sessionState.isInitialized ? .green : .secondary)
                    }

                    Button {
                        Task { await updater.checkForUpdates(forceManual: true) }
                    } label: {
                        HStack {
                            Label("Check for iOS IPA Update", systemImage: "arrow.down.app")
                            Spacer()
                            if updater.isChecking {
                                ProgressView()
                            }
                        }
                    }

                    if let rel = updater.latestRelease {
                        VStack(alignment: .leading, spacing: 6) {
                            Text(rel.updateAvailable ? "Update Available: \(rel.tagName) (\(rel.sizeFormatted))" : "You're up to date (v\(updater.currentAppVersion))")
                                .font(.subheadline.weight(.semibold))
                            if rel.updateAvailable {
                                Button("Open Release & Download IPA") {
                                    openURL(rel.downloadUrl ?? rel.releasePageUrl)
                                }
                                .font(.subheadline.weight(.bold))
                                Text("No Developer Account needed: install the unsigned .ipa via SideStore, AltStore, or Sideloadly.")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }
                        }
                    }

                    if let err = updater.errorMessage {
                        Text(err)
                            .font(.caption)
                            .foregroundStyle(.red)
                    }
                }
            }
            .navigationTitle("Settings")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Done") { dismiss() }
                }
            }
        }
        .preferredColorScheme(.dark)
        .fileImporter(
            isPresented: $showAudioImporter,
            allowedContentTypes: [.audio],
            allowsMultipleSelection: true
        ) { result in
            if case .success(let urls) = result {
                Task { await store.importLocalAudioFiles(from: urls) }
            }
        }
        .fileImporter(
            isPresented: $showBackupImporter,
            allowedContentTypes: [.json],
            allowsMultipleSelection: false
        ) { result in
            if case .success(let urls) = result, let url = urls.first {
                let accessing = url.startAccessingSecurityScopedResource()
                defer { if accessing { url.stopAccessingSecurityScopedResource() } }
                if let data = try? Data(contentsOf: url),
                   let counts = try? store.importBackupData(data) {
                    alertMessage = "Restored \(counts.likedCount) liked songs and \(counts.playlistCount) playlists."
                } else {
                    alertMessage = "Could not read FM Music backup JSON."
                }
            }
        }
        .fileExporter(
            isPresented: $showBackupExporter,
            document: backupDocument,
            contentType: .json,
            defaultFilename: "fm-music-backup.json"
        ) { result in
            if case .success = result {
                alertMessage = "Backup JSON exported."
            }
        }
        .alert("FM Music", isPresented: Binding(
            get: { alertMessage != nil },
            set: { if !$0 { alertMessage = nil } }
        )) {
            Button("OK", role: .cancel) {}
        } message: {
            Text(alertMessage ?? "")
        }
    }
}

struct JSONBackupDocument: FileDocument {
    static var readableContentTypes: [UTType] { [.json] }
    var data: Data

    init(data: Data = Data()) {
        self.data = data
    }

    init(configuration: ReadConfiguration) throws {
        data = configuration.file.regularFileContents ?? Data()
    }

    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
        FileWrapper(regularFileWithContents: data)
    }
}
