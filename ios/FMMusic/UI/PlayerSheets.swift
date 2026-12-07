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
    @State private var browseDestination: BrowseDestination? = nil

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

                if !track.artist.isEmpty {
                    Button {
                        browseDestination = .artist(name: track.artist)
                    } label: {
                        Label("Go to Artist", systemImage: "person.circle")
                    }
                }

                if !track.album.isEmpty &&
                    !["Single", "FM Music", "YouTube Music", "Up Next Radio", "Podcast", "Album"].contains(track.album) {
                    Button {
                        browseDestination = .album(title: track.album, artist: track.artist)
                    } label: {
                        Label("View Album", systemImage: "opticaldisc")
                    }
                }

                if !track.isLocalTrack {
                    Button {
                        Task {
                            var targetUrl = store.handoffPeerUrl.trimmingCharacters(in: .whitespacesAndNewlines)
                            if targetUrl.isEmpty {
                                let peers = await InnerTubeClientService.shared.discoverLanPeers()
                                if let first = peers.first {
                                    targetUrl = first.url
                                    store.handoffPeerUrl = first.url
                                }
                            }
                            guard !targetUrl.isEmpty else {
                                store.lastStatusBanner = "Open Settings -> Wi-Fi Handoff to connect your PC/Mac."
                                return
                            }
                            let ok = await InnerTubeClientService.shared.sendHandoffPlay(
                                peerUrl: targetUrl,
                                track: track,
                                queue: AudioPlaybackManager.shared.queue.isEmpty ? [track] : AudioPlaybackManager.shared.queue,
                                positionSeconds: 0
                            )
                            store.lastStatusBanner = ok ? "Sent '\(track.title)' to PC / Mac" : "Could not reach Desktop on Wi-Fi"
                        }
                    } label: {
                        Label("Beam to PC / Mac (Wi-Fi)", systemImage: "tv.and.mediabox")
                    }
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
        .sheet(item: $browseDestination) { dest in
            ArtistAlbumDetailSheet(destination: dest)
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

                Section("Radio Tuner") {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            ForEach(RadioTunerMode.allCases) { mode in
                                let active = audio.radioTuner == mode
                                Button {
                                    audio.setRadioTuner(mode)
                                } label: {
                                    Text(mode.displayName)
                                        .font(.caption.weight(.semibold))
                                        .padding(.horizontal, 12)
                                        .padding(.vertical, 7)
                                        .background(active ? theme.primaryAccent : Color.white.opacity(0.08), in: Capsule())
                                        .foregroundStyle(active ? .black : .white)
                                }
                                .buttonStyle(.plain)
                            }
                        }
                        .padding(.vertical, 2)
                    }
                    .listRowInsets(EdgeInsets(top: 6, leading: 16, bottom: 6, trailing: 16))
                }

                Section("Up Next (\(max(0, audio.queue.count - (audio.currentIndex + 1))))") {
                    let nextStart = min(audio.queue.count, max(0, audio.currentIndex + 1))
                    if nextStart >= audio.queue.count {
                        Text("Queue is clear. Tap Next or enable Radio for continuous discovery.")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    } else {
                        ForEach(Array(audio.queue.dropFirst(nextStart).enumerated()), id: \.element.id) { relIdx, item in
                            let idx = nextStart + relIdx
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
                        .onMove { source, destination in
                            audio.moveUpcomingQueueItems(fromOffsets: source, toOffset: destination)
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
                ToolbarItemGroup(placement: .topBarTrailing) {
                    if audio.queue.count - (audio.currentIndex + 1) > 1 {
                        EditButton()
                    }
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

    @State private var showSavePresetField = false
    @State private var customPresetName = ""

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
                        HStack {
                            Text("Presets")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(.secondary)
                            Spacer()
                            Button(showSavePresetField ? "Cancel" : "+ Save Preset") {
                                showSavePresetField.toggle()
                            }
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(theme.primaryAccent)
                        }

                        if showSavePresetField {
                            HStack(spacing: 8) {
                                TextField("Custom preset name", text: $customPresetName)
                                    .textFieldStyle(.roundedBorder)
                                Button("Save") {
                                    if store.saveCustomEqualizerPreset(name: customPresetName) {
                                        customPresetName = ""
                                        showSavePresetField = false
                                    }
                                }
                                .buttonStyle(.borderedProminent)
                                .tint(theme.primaryAccent)
                                .disabled(customPresetName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                            }
                        }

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
                            ForEach(store.equalizerConfig.customProfiles) { profile in
                                let active = store.equalizerConfig.activeProfileId == profile.id
                                HStack(spacing: 4) {
                                    Button {
                                        store.equalizerConfig.activeProfileId = profile.id
                                        store.equalizerConfig.bands = profile.bands
                                    } label: {
                                        Text(profile.name)
                                            .font(.caption.weight(.semibold))
                                            .foregroundStyle(active ? .black : .white)
                                            .lineLimit(1)
                                            .frame(maxWidth: .infinity)
                                    }
                                    Button {
                                        store.deleteCustomEqualizerPreset(id: profile.id)
                                    } label: {
                                        Image(systemName: "xmark.circle.fill")
                                            .font(.caption2)
                                            .foregroundStyle(active ? .black.opacity(0.7) : .white.opacity(0.55))
                                    }
                                }
                                .padding(.horizontal, 8)
                                .padding(.vertical, 10)
                                .background(active ? theme.primaryAccent : Color.white.opacity(0.08), in: RoundedRectangle(cornerRadius: 12))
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
    @State private var showSoundCapsule = false
    @State private var showWifiHandoff = false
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

                    Picker("Fallback / Manual Accent", selection: $store.manualAccentPreset) {
                        ForEach(ManualAccentPreset.allCases) { preset in
                            Text(preset.displayName).tag(preset)
                        }
                    }
                    .onChange(of: store.manualAccentPreset) { newPreset in
                        theme.manualAccentPreset = newPreset
                    }

                    Picker("Now Playing Artwork", selection: $store.artworkStyle) {
                        ForEach(ArtworkStyleOption.allCases) { style in
                            Text(style.displayName).tag(style)
                        }
                    }

                    Picker("Smooth Track Fade", selection: $store.crossfadeSeconds) {
                        Text("Off").tag(0)
                        Text("2s").tag(2)
                        Text("4s").tag(4)
                        Text("6s").tag(6)
                    }

                    Toggle("Tactile Haptics", isOn: $store.hapticFeedbackEnabled)

                    Toggle("Smart Shuffle (Favorites Priority)", isOn: $store.smartShuffleEnabled)

                    Toggle("Volume Normalization", isOn: $store.loudnessNormalizationEnabled)
                        .onChange(of: store.loudnessNormalizationEnabled) { _ in
                            AudioPlaybackManager.shared.applyEffectiveVolume()
                        }
                }

                Section("Home & Startup Layout") {
                    Picker("Default Startup Tab", selection: $store.startupTab) {
                        ForEach(StartupTabOption.allCases) { tab in
                            Text(tab.displayName).tag(tab)
                        }
                    }
                    Toggle("Show Continue Listening", isOn: $store.showContinueListening)
                    Toggle("Show Personal Mixes", isOn: $store.showPersonalMixes)
                    Toggle("Show Live Charts", isOn: $store.showRegionalCharts)
                    Toggle("Show Mood Filter Strip", isOn: $store.showMoodStrip)
                }

                Section("Insights & Multi-Device") {
                    Button {
                        showSoundCapsule = true
                    } label: {
                        HStack {
                            Label("Your Sound Capsule", systemImage: "chart.bar.xaxis")
                            Spacer()
                            Text("\(store.recentlyPlayed.count) tracks")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                    }

                    Button {
                        showWifiHandoff = true
                    } label: {
                        HStack {
                            Label("Wi-Fi Handoff (PC / Mac)", systemImage: "wifi.circle")
                            Spacer()
                            Text(store.handoffPeerUrl.isEmpty ? "Connect" : "Connected")
                                .font(.caption)
                                .foregroundStyle(store.handoffPeerUrl.isEmpty ? .secondary : theme.primaryAccent)
                        }
                    }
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
        .sheet(isPresented: $showSoundCapsule) {
            SoundCapsuleSheetView()
        }
        .sheet(isPresented: $showWifiHandoff) {
            WifiHandoffSheetView()
        }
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

// MARK: - Artist & Album Detail Sheet

struct ArtistAlbumDetailSheet: View {
    @Environment(\.dismiss) private var dismiss
    @ObservedObject private var innerTube = InnerTubeClientService.shared
    @ObservedObject private var audio = AudioPlaybackManager.shared
    @ObservedObject private var store = LibraryStore.shared
    @ObservedObject private var theme = DynamicThemeManager.shared

    let destination: BrowseDestination

    @State private var activeDestination: BrowseDestination
    @State private var isLoading = true
    @State private var artistDetail: ArtistDetailResult?
    @State private var albumDetail: AlbumDetailResult?

    init(destination: BrowseDestination) {
        self.destination = destination
        _activeDestination = State(initialValue: destination)
    }

    private var tracks: [MusicTrack] {
        switch activeDestination {
        case .artist: return artistDetail?.topSongs ?? []
        case .album: return albumDetail?.tracks ?? []
        }
    }

    private var headerTitle: String {
        switch activeDestination {
        case .artist(let name, _): return artistDetail?.name ?? name
        case .album(let title, _, _): return albumDetail?.title ?? title
        }
    }

    private var headerSubtitle: String {
        switch activeDestination {
        case .artist:
            if let sub = artistDetail?.subscriberCount, !sub.isEmpty { return sub }
            return "Artist"
        case .album(_, let artist, _):
            return albumDetail?.subtitle.isEmpty == false ? (albumDetail?.subtitle ?? artist) : artist
        }
    }

    private var heroURL: URL? {
        let raw: String
        switch activeDestination {
        case .artist: raw = artistDetail?.thumbnailUrl ?? ""
        case .album: raw = albumDetail?.thumbnailUrl ?? ""
        }
        return URL(string: raw)
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    HStack(spacing: 14) {
                        Group {
                            if let heroURL {
                                AsyncImage(url: heroURL) { phase in
                                    if let img = phase.image {
                                        img.resizable().scaledToFill()
                                    } else {
                                        Color.white.opacity(0.08)
                                    }
                                }
                            } else {
                                TrackArtworkView(track: tracks.first, size: 84, cornerRadius: 16)
                            }
                        }
                        .frame(width: 84, height: 84)
                        .clipShape(RoundedRectangle(cornerRadius: isArtistMode ? 42 : 16, style: .continuous))

                        VStack(alignment: .leading, spacing: 5) {
                            Text(isArtistMode ? "ARTIST" : "ALBUM")
                                .font(.caption2.weight(.bold))
                                .foregroundStyle(theme.primaryAccent)
                                .tracking(1.1)
                            Text(headerTitle)
                                .font(.title3.bold())
                                .foregroundStyle(.white)
                                .lineLimit(2)
                            Text(headerSubtitle)
                                .font(.subheadline)
                                .foregroundStyle(.white.opacity(0.65))
                                .lineLimit(1)
                        }
                    }

                    if !tracks.isEmpty {
                        let remainingCount = tracks.filter { !$0.isLocalTrack && !store.isDownloaded($0.id) }.count
                        let isBulkDl = tracks.contains { store.downloadingTrackIds.contains($0.id) }
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 10) {
                                Button {
                                    if let first = tracks.first {
                                        audio.playTrack(first, inQueue: tracks)
                                    }
                                } label: {
                                    Label("Play All", systemImage: "play.fill")
                                        .font(.subheadline.weight(.bold))
                                        .foregroundStyle(.black)
                                        .padding(.horizontal, 16)
                                        .padding(.vertical, 9)
                                        .background(theme.primaryAccent, in: Capsule())
                                }

                                Button {
                                    let mixed = tracks.shuffled()
                                    if let first = mixed.first {
                                        audio.playTrack(first, inQueue: mixed)
                                    }
                                } label: {
                                    Label("Shuffle", systemImage: "shuffle")
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundStyle(.white)
                                        .padding(.horizontal, 16)
                                        .padding(.vertical, 9)
                                        .background(Color.white.opacity(0.10), in: Capsule())
                                }

                                Button {
                                    Task { await store.downloadAllTracks(tracks) }
                                } label: {
                                    Label(
                                        remainingCount == 0 ? "Offline" : (isBulkDl ? "Downloading..." : "Download All (\(remainingCount))"),
                                        systemImage: remainingCount == 0 ? "checkmark.circle.fill" : "arrow.down.circle"
                                    )
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(remainingCount == 0 ? theme.primaryAccent : .white)
                                    .padding(.horizontal, 14)
                                    .padding(.vertical, 9)
                                    .background(Color.white.opacity(0.10), in: Capsule())
                                }
                                .disabled(remainingCount == 0 || isBulkDl)
                            }
                        }
                    }

                    if isLoading {
                        HStack(spacing: 10) {
                            ProgressView().tint(theme.primaryAccent)
                            Text("Loading from catalog...")
                                .font(.subheadline)
                                .foregroundStyle(.white.opacity(0.65))
                        }
                        .padding(.vertical, 24)
                    } else {
                        if let desc = (isArtistMode ? artistDetail?.description : albumDetail?.description), !desc.isEmpty {
                            Text(desc)
                                .font(.caption)
                                .foregroundStyle(.white.opacity(0.65))
                                .lineLimit(3)
                        }

                        if !tracks.isEmpty {
                            Text(isArtistMode ? "Top Songs" : "Tracklist (\(tracks.count))")
                                .font(.headline)
                                .foregroundStyle(.white)
                            LazyVStack(spacing: 2) {
                                ForEach(tracks) { track in
                                    TrackRowView(track: store.normalizedTrack(track), queueContext: tracks)
                                }
                            }
                        } else {
                            Text("No tracks found right now.")
                                .font(.subheadline)
                                .foregroundStyle(.white.opacity(0.6))
                        }

                        let releaseCards = (artistDetail?.albums ?? []) + (artistDetail?.singles ?? [])
                        if isArtistMode && !releaseCards.isEmpty {
                            Text("Albums & Singles")
                                .font(.headline)
                                .foregroundStyle(.white)
                                .padding(.top, 6)

                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(spacing: 12) {
                                    ForEach(releaseCards) { card in
                                        Button {
                                            activeDestination = .album(
                                                title: card.title,
                                                artist: headerTitle,
                                                browseId: card.browseId
                                            )
                                        } label: {
                                            VStack(alignment: .leading, spacing: 6) {
                                                AsyncImage(url: URL(string: card.thumbnailUrl)) { phase in
                                                    if let img = phase.image {
                                                        img.resizable().scaledToFill()
                                                    } else {
                                                        Color.white.opacity(0.08)
                                                    }
                                                }
                                                .frame(width: 128, height: 128)
                                                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                                                Text(card.title)
                                                    .font(.subheadline.weight(.semibold))
                                                    .foregroundStyle(.white)
                                                    .lineLimit(1)
                                                if !card.subtitle.isEmpty {
                                                    Text(card.subtitle)
                                                        .font(.caption)
                                                        .foregroundStyle(.white.opacity(0.6))
                                                        .lineLimit(1)
                                                }
                                            }
                                            .frame(width: 128)
                                        }
                                        .buttonStyle(.plain)
                                    }
                                }
                            }
                        }
                    }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 14)
            }
            .background(theme.canvasBackground.ignoresSafeArea())
            .navigationTitle(isArtistMode ? "Artist" : "Album")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if activeDestination != destination {
                    ToolbarItem(placement: .topBarLeading) {
                        Button("Back") {
                            activeDestination = destination
                        }
                    }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Done") { dismiss() }
                }
            }
            .task(id: activeDestination.id) {
                isLoading = true
                switch activeDestination {
                case .artist(let name, let browseId):
                    artistDetail = await innerTube.browseArtist(name: name, browseId: browseId)
                    albumDetail = nil
                case .album(let title, let artist, let browseId):
                    albumDetail = await innerTube.browseAlbum(title: title, artist: artist, browseId: browseId)
                    artistDetail = nil
                }
                isLoading = false
            }
        }
        .preferredColorScheme(.dark)
    }

    private var isArtistMode: Bool {
        if case .artist = activeDestination { return true }
        return false
    }
}

// MARK: - Your Sound Capsule Sheet

struct SoundCapsuleSheetView: View {
    @Environment(\.dismiss) private var dismiss
    @ObservedObject private var store = LibraryStore.shared
    @ObservedObject private var theme = DynamicThemeManager.shared
    @ObservedObject private var audio = AudioPlaybackManager.shared

    @State private var browseArtist: BrowseDestination?

    var body: some View {
        let capsule = store.computeSoundCapsule()
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible()), GridItem(.flexible())], spacing: 10) {
                        capsuleStatCard(value: "\(capsule.totalMinutes)", label: "Minutes")
                        capsuleStatCard(value: "\(capsule.totalPlays)", label: "Plays")
                        capsuleStatCard(value: "\(capsule.uniqueTracksCount)", label: "Tracks")
                    }

                    if !capsule.topVibes.isEmpty {
                        VStack(alignment: .leading, spacing: 8) {
                            Text("Top Vibes")
                                .font(.headline)
                                .foregroundStyle(.white)
                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(spacing: 8) {
                                    ForEach(capsule.topVibes, id: \.self) { vibe in
                                        Text(vibe)
                                            .font(.caption.weight(.semibold))
                                            .padding(.horizontal, 12)
                                            .padding(.vertical, 6)
                                            .background(theme.primaryAccent.opacity(0.18), in: Capsule())
                                            .foregroundStyle(theme.primaryAccent)
                                    }
                                }
                            }
                        }
                    }

                    VStack(alignment: .leading, spacing: 10) {
                        Text("Top Artists")
                            .font(.headline)
                            .foregroundStyle(.white)
                        if capsule.topArtists.isEmpty {
                            Text("Play a few songs to build your artist ranking.")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        } else {
                            ForEach(Array(capsule.topArtists.enumerated()), id: \.element.id) { idx, item in
                                Button {
                                    browseArtist = .artist(name: item.artist)
                                } label: {
                                    HStack(spacing: 12) {
                                        Text("\(idx + 1)")
                                            .font(.caption.monospacedDigit().weight(.bold))
                                            .foregroundStyle(theme.primaryAccent)
                                            .frame(width: 22)
                                        VStack(alignment: .leading, spacing: 2) {
                                            Text(item.artist)
                                                .font(.subheadline.weight(.semibold))
                                                .foregroundStyle(.white)
                                            Text("\(item.plays) plays")
                                                .font(.caption)
                                                .foregroundStyle(.secondary)
                                        }
                                        Spacer()
                                        Image(systemName: "chevron.right")
                                            .font(.caption)
                                            .foregroundStyle(.secondary)
                                    }
                                    .padding(12)
                                    .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 14))
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }

                    VStack(alignment: .leading, spacing: 10) {
                        Text("Top Tracks")
                            .font(.headline)
                            .foregroundStyle(.white)
                        if capsule.topTracks.isEmpty {
                            Text("No listening history yet.")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        } else {
                            ForEach(Array(capsule.topTracks.enumerated()), id: \.element.id) { idx, item in
                                Button {
                                    audio.playTrack(item.track, inQueue: capsule.topTracks.map(\.track))
                                    dismiss()
                                } label: {
                                    HStack(spacing: 12) {
                                        Text("\(idx + 1)")
                                            .font(.caption.monospacedDigit().weight(.bold))
                                            .foregroundStyle(theme.primaryAccent)
                                            .frame(width: 22)
                                        TrackArtworkView(track: item.track, size: 42, cornerRadius: 8)
                                        VStack(alignment: .leading, spacing: 2) {
                                            Text(item.track.title)
                                                .font(.subheadline.weight(.semibold))
                                                .foregroundStyle(.white)
                                                .lineLimit(1)
                                            Text("\(item.track.artist) • \(item.plays) plays")
                                                .font(.caption)
                                                .foregroundStyle(.secondary)
                                                .lineLimit(1)
                                        }
                                        Spacer()
                                    }
                                    .padding(10)
                                    .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 14))
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                }
                .padding(16)
            }
            .background(theme.canvasBackground.ignoresSafeArea())
            .navigationTitle("Your Sound Capsule")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Done") { dismiss() }
                }
            }
            .sheet(item: $browseArtist) { dest in
                ArtistAlbumDetailSheet(destination: dest)
            }
        }
        .preferredColorScheme(.dark)
    }

    private func capsuleStatCard(value: String, label: String) -> some View {
        VStack(spacing: 4) {
            Text(value)
                .font(.title3.bold().monospacedDigit())
                .foregroundStyle(theme.primaryAccent)
            Text(label)
                .font(.caption)
                .foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 14)
        .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 14))
    }
}

// MARK: - Wi-Fi Handoff Sheet

struct WifiHandoffSheetView: View {
    @Environment(\.dismiss) private var dismiss
    @ObservedObject private var store = LibraryStore.shared
    @ObservedObject private var audio = AudioPlaybackManager.shared
    @ObservedObject private var innerTube = InnerTubeClientService.shared
    @ObservedObject private var theme = DynamicThemeManager.shared

    @State private var peers: [LanPeerDevice] = []
    @State private var isScanning = false
    @State private var isWorking = false
    @State private var manualHost: String = ""
    @State private var statusMessage: String?

    var body: some View {
        NavigationStack {
            List {
                Section {
                    HStack {
                        TextField("Desktop IP or URL (e.g. 192.168.1.42:41337)", text: $manualHost)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled(true)
                        Button("Connect") {
                            Task { await connectManualHost() }
                        }
                        .disabled(manualHost.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || isWorking)
                    }
                } header: {
                    Text("Manual PC / Mac Address")
                } footer: {
                    Text("Keep FM Music open on your Windows PC or Mac on the same Wi-Fi.")
                }

                Section {
                    HStack {
                        Button {
                            Task { await scanPeers() }
                        } label: {
                            Label(isScanning ? "Scanning Wi-Fi..." : "Scan Wi-Fi Devices", systemImage: "dot.radiowaves.left.and.right")
                        }
                        .disabled(isScanning)
                        Spacer()
                        if isScanning || isWorking {
                            ProgressView()
                        }
                    }

                    ForEach(peers) { peer in
                        let isSelected = store.handoffPeerUrl == peer.url
                        VStack(alignment: .leading, spacing: 8) {
                            HStack {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(peer.name)
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundStyle(.white)
                                    Text(peer.url)
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                    if let title = peer.currentTitle, !title.isEmpty {
                                        Text("\(peer.isPlaying ? "Playing" : "Paused"): \(title) — \(peer.currentArtist ?? "")")
                                            .font(.caption)
                                            .foregroundStyle(theme.primaryAccent)
                                            .lineLimit(1)
                                    }
                                }
                                Spacer()
                                Button(isSelected ? "Active" : "Select") {
                                    store.handoffPeerUrl = peer.url
                                    statusMessage = "Connected to \(peer.name)"
                                }
                                .buttonStyle(.bordered)
                                .tint(isSelected ? theme.primaryAccent : .gray)
                            }
                        }
                        .padding(.vertical, 4)
                    }
                } header: {
                    Text("Discovered Desktop Devices (\(peers.count))")
                }

                if !store.handoffPeerUrl.isEmpty {
                    Section("Handoff Actions (\(store.handoffPeerUrl))") {
                        Button {
                            Task { await sendNowPlaying() }
                        } label: {
                            Label("Send Current Track & Queue to Desktop", systemImage: "arrow.up.forward.app")
                        }
                        .disabled(audio.currentTrack == nil || isWorking)

                        Button {
                            Task { await pullFromDesktop() }
                        } label: {
                            Label("Pull Active Playback from Desktop", systemImage: "arrow.down.left.circle")
                        }
                        .disabled(isWorking)

                        Button {
                            Task { await pushPlaylistsToDesktop() }
                        } label: {
                            Label("Sync My Playlists to Desktop (\(store.playlists.count))", systemImage: "music.note.list")
                        }
                        .disabled(store.playlists.isEmpty || isWorking)
                    }
                }

                if let statusMessage {
                    Section("Status") {
                        Text(statusMessage)
                            .font(.caption)
                            .foregroundStyle(theme.primaryAccent)
                    }
                }
            }
            .navigationTitle("Wi-Fi Handoff")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Done") { dismiss() }
                }
            }
            .task {
                if manualHost.isEmpty {
                    manualHost = store.handoffPeerUrl
                }
                await scanPeers()
            }
        }
        .preferredColorScheme(.dark)
    }

    private func scanPeers() async {
        isScanning = true
        let found = await innerTube.discoverLanPeers()
        peers = found
        if store.handoffPeerUrl.isEmpty, let first = found.first {
            store.handoffPeerUrl = first.url
        }
        statusMessage = found.isEmpty ? "No desktop listeners found on Wi-Fi yet." : "Found \(found.count) FM Music desktop device(s)."
        isScanning = false
    }

    private func connectManualHost() async {
        isWorking = true
        if let peer = await innerTube.probeHandoffPeer(rawUrl: manualHost, timeout: 2.0) {
            store.handoffPeerUrl = peer.url
            if !peers.contains(where: { $0.url == peer.url }) {
                peers.insert(peer, at: 0)
            }
            statusMessage = "Connected to \(peer.name) (\(peer.url))"
        } else {
            statusMessage = "Could not reach FM Music at that IP/port."
        }
        isWorking = false
    }

    private func sendNowPlaying() async {
        guard let current = audio.currentTrack else { return }
        isWorking = true
        let ok = await innerTube.sendHandoffPlay(
            peerUrl: store.handoffPeerUrl,
            track: current,
            queue: audio.queue.isEmpty ? [current] : audio.queue,
            positionSeconds: audio.currentTime
        )
        statusMessage = ok ? "Sent '\(current.title)' to Desktop!" : "Failed to reach Desktop."
        isWorking = false
    }

    private func pullFromDesktop() async {
        isWorking = true
        if let pulled = await innerTube.pullHandoffState(peerUrl: store.handoffPeerUrl) {
            let mergedCount = store.mergeIncomingPlaylists(pulled.playlists)
            audio.playTrack(pulled.track, inQueue: pulled.queue, initialTimeSeconds: pulled.positionSeconds)
            let plSuffix = mergedCount > 0 ? " + synced \(mergedCount) playlists" : ""
            statusMessage = "Pulled '\(pulled.track.title)' from \(pulled.deviceName)\(plSuffix)."
        } else {
            statusMessage = "Nothing currently active on Desktop or unreachable."
        }
        isWorking = false
    }

    private func pushPlaylistsToDesktop() async {
        isWorking = true
        let ok = await innerTube.sendHandoffPlaylists(peerUrl: store.handoffPeerUrl, playlists: store.playlists)
        statusMessage = ok ? "Sent \(store.playlists.count) playlists to Desktop!" : "Failed to sync playlists."
        isWorking = false
    }
}
