import SwiftUI
import UIKit

struct NowPlayingView: View {
    @Environment(\.dismiss) private var dismiss
    @ObservedObject var audio = AudioPlaybackManager.shared
    @ObservedObject var store = LibraryStore.shared
    @ObservedObject var theme = DynamicThemeManager.shared

    @State private var showLyricsPanel = false
    @State private var artworkStageActive = false
    @State private var showQueueSheet = false
    @State private var showEqualizerSheet = false
    @State private var showSleepTimerSheet = false
    @State private var showPlaylistPicker = false
    @State private var browseDestination: BrowseDestination? = nil
    @State private var isScrubbing = false
    @State private var scrubTime: TimeInterval = 0
    @State private var dismissDragY: CGFloat = 0

    private var track: MusicTrack? { audio.currentTrack }
    private var displayedTime: TimeInterval { isScrubbing ? scrubTime : audio.currentTime }
    private var safeDuration: TimeInterval {
        max(1, audio.duration > 0 ? audio.duration : Double(track?.durationSeconds ?? 180))
    }

    private var swipeDownGesture: some Gesture {
        DragGesture(minimumDistance: 16, coordinateSpace: .global)
            .onChanged { value in
                guard !isScrubbing else { return }
                let dy = value.translation.height
                let dx = value.translation.width
                if dy > 0 && abs(dy) > abs(dx) * 1.15 {
                    dismissDragY = dy
                }
            }
            .onEnded { value in
                let dy = value.translation.height
                let predicted = value.predictedEndTranslation.height
                if dy > 120 || predicted > 190 {
                    dismiss()
                } else {
                    withAnimation(.spring(response: 0.32, dampingFraction: 0.84)) {
                        dismissDragY = 0
                    }
                }
            }
    }

    var body: some View {
        ZStack {
            backdropLayer
                .ignoresSafeArea()
                .gesture(swipeDownGesture)

            VStack(spacing: 12) {
                Capsule()
                    .fill(Color.white.opacity(0.28))
                    .frame(width: 38, height: 4)
                    .padding(.top, 2)

                topBar
                    .gesture(swipeDownGesture)

                if showLyricsPanel {
                    lyricsPanel
                        .transition(.opacity.combined(with: .scale(scale: 0.98)))
                } else {
                    artworkStagePanel
                        .contentShape(Rectangle())
                        .gesture(swipeDownGesture)
                        .transition(.opacity.combined(with: .scale(scale: 0.98)))
                }

                trackInfoRow
                    .gesture(swipeDownGesture)
                scrubberSection
                transportControls
                utilityStrip
            }
            .padding(.horizontal, 22)
            .padding(.top, 8)
            .padding(.bottom, 18)
        }
        .offset(y: max(0, dismissDragY))
        .scaleEffect(max(0.92, 1.0 - (max(0, dismissDragY) / 2600.0)))
        .clipShape(RoundedRectangle(cornerRadius: dismissDragY > 6 ? 28 : 0, style: .continuous))
        .preferredColorScheme(.dark)
        .sheet(isPresented: $showQueueSheet) {
            QueueSheetView()
        }
        .sheet(isPresented: $showEqualizerSheet) {
            EqualizerSheetView()
        }
        .sheet(isPresented: $showSleepTimerSheet) {
            SleepTimerSheetView()
        }
        .sheet(isPresented: $showPlaylistPicker) {
            if let track {
                PlaylistPickerSheet(track: track)
            }
        }
        .sheet(item: $browseDestination) { dest in
            ArtistAlbumDetailSheet(destination: dest)
        }
    }

    // MARK: - Backdrop

    private var backdropLayer: some View {
        ZStack {
            theme.canvasBackground
            RadialGradient(
                colors: [
                    theme.primaryAccent.opacity(artworkStageActive ? 0.42 : 0.28),
                    theme.secondaryColor.opacity(0.18),
                    theme.backgroundTint.opacity(0.6),
                    theme.canvasBackground
                ],
                center: .top,
                startRadius: 20,
                endRadius: 560
            )
            Rectangle()
                .fill(.ultraThinMaterial)
                .opacity(0.35)
        }
        .animation(.easeInOut(duration: 0.45), value: theme.primaryAccent)
    }

    // MARK: - Top Bar

    private var topBar: some View {
        HStack {
            Button {
                dismiss()
            } label: {
                Image(systemName: "chevron.down")
                    .font(.system(size: 18, weight: .bold))
                    .foregroundStyle(.white)
                    .frame(width: 40, height: 40)
                    .background(Color.white.opacity(0.10), in: Circle())
            }

            Spacer()

            // Song / Lyrics Pill Switcher
            HStack(spacing: 2) {
                modeTabButton(title: "Song", isSelected: !showLyricsPanel) {
                    withAnimation(.spring(response: 0.3, dampingFraction: 0.85)) {
                        showLyricsPanel = false
                    }
                }
                modeTabButton(title: "Lyrics", isSelected: showLyricsPanel) {
                    withAnimation(.spring(response: 0.3, dampingFraction: 0.85)) {
                        showLyricsPanel = true
                    }
                }
            }
            .padding(4)
            .background(Color.white.opacity(0.09), in: Capsule())

            Spacer()

            HStack(spacing: 8) {
                Button {
                    showQueueSheet = true
                } label: {
                    Image(systemName: "list.bullet")
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(.white)
                        .frame(width: 40, height: 40)
                        .background(Color.white.opacity(0.10), in: Circle())
                }

                if let track {
                    Menu {
                        Button {
                            showPlaylistPicker = true
                        } label: {
                            Label("Add to Playlist", systemImage: "text.badge.plus")
                        }
                        if !track.isLocalTrack {
                            Button {
                                audio.playRadio(startingWith: track)
                            } label: {
                                Label("Start Song Radio", systemImage: "dot.radiowaves.left.and.right")
                            }
                            if store.isDownloaded(track.id) {
                                Button(role: .destructive) {
                                    store.removeDownload(track)
                                } label: {
                                    Label("Remove Offline Download", systemImage: "trash")
                                }
                            } else {
                                Button {
                                    Task { await store.downloadTrack(track) }
                                } label: {
                                    Label("Download Offline", systemImage: "arrow.down.circle")
                                }
                            }
                        }
                    } label: {
                        Image(systemName: "ellipsis")
                            .font(.system(size: 16, weight: .semibold))
                            .foregroundStyle(.white)
                            .frame(width: 40, height: 40)
                            .background(Color.white.opacity(0.10), in: Circle())
                    }
                }
            }
        }
    }

    private func modeTabButton(title: String, isSelected: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(.system(size: 13, weight: .semibold))
                .foregroundStyle(isSelected ? .black : .white.opacity(0.75))
                .padding(.horizontal, 14)
                .padding(.vertical, 6)
                .background(isSelected ? Color.white : Color.clear, in: Capsule())
        }
    }

    // MARK: - Artwork Stage

    private var artworkStagePanel: some View {
        GeometryReader { geo in
            let side = min(geo.size.width - 8, max(210, geo.size.height - 36))
            VStack(spacing: 12) {
                Spacer(minLength: 0)
                ZStack {
                    RoundedRectangle(cornerRadius: 24, style: .continuous)
                        .fill(theme.primaryAccent.opacity(artworkStageActive ? 0.35 : 0.14))
                        .frame(width: side, height: side)
                        .blur(radius: artworkStageActive ? 28 : 16)
                        .offset(y: 10)

                    TrackArtworkView(
                        track: track,
                        size: side,
                        cornerRadius: 22,
                        highRes: true
                    )
                    .scaleEffect(audio.isPlaying ? 1.0 : 0.94)
                    .shadow(color: Color.black.opacity(0.55), radius: 24, x: 0, y: 14)
                    .animation(.spring(response: 0.45, dampingFraction: 0.78), value: audio.isPlaying)
                }

                Button {
                    withAnimation(.easeInOut(duration: 0.25)) {
                        artworkStageActive.toggle()
                    }
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: artworkStageActive ? "sparkles" : "photo.fill")
                            .font(.system(size: 11, weight: .semibold))
                        Text(artworkStageActive ? "ARTWORK STAGE • AUDIO" : "AUDIO • STATIC ARTWORK")
                            .font(.system(size: 10.5, weight: .bold, design: .rounded))
                            .tracking(1.1)
                    }
                    .foregroundStyle(artworkStageActive ? theme.primaryAccent : .white.opacity(0.68))
                    .padding(.horizontal, 12)
                    .padding(.vertical, 5)
                    .background(Color.white.opacity(0.08), in: Capsule())
                }
                Spacer(minLength: 0)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .frame(maxHeight: 370)
    }

    // MARK: - Time-Synced Lyrics Panel

    private var lyricsPanel: some View {
        VStack(spacing: 10) {
            HStack {
                Text(audio.lyricsResult?.provider ?? (audio.isLoadingLyrics ? "Loading lyrics..." : "Lyrics"))
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.white.opacity(0.62))

                Spacer()

                Menu {
                    Section("Language") {
                        ForEach(LyricsLanguageMode.allCases) { mode in
                            Button {
                                audio.lyricsLanguageMode = mode
                            } label: {
                                if audio.lyricsLanguageMode == mode {
                                    Label(mode.label, systemImage: "checkmark")
                                } else {
                                    Text(mode.label)
                                }
                            }
                        }
                    }

                    if let res = audio.lyricsResult, res.found {
                        Button {
                            let text = res.isTimeSynced && !res.syncedLines.isEmpty
                                ? res.syncedLines.map(\.text).joined(separator: "\n")
                                : res.plainLines.joined(separator: "\n")
                            UIPasteboard.general.string = text
                            store.lastStatusBanner = "Copied lyrics to clipboard"
                        } label: {
                            Label("Copy Lyrics", systemImage: "doc.on.doc")
                        }
                    }

                    Button {
                        audio.loadLyrics(for: track, forceRefresh: true)
                    } label: {
                        Label("Refetch Lyrics", systemImage: "arrow.clockwise")
                    }
                } label: {
                    Image(systemName: "ellipsis.circle")
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(audio.lyricsLanguageMode != .original ? theme.primaryAccent : .white.opacity(0.75))
                }
            }

            if audio.isLoadingLyrics {
                VStack(spacing: 12) {
                    ProgressView()
                        .tint(theme.primaryAccent)
                    Text("Fetching synchronized lyrics...")
                        .font(.subheadline)
                        .foregroundStyle(.white.opacity(0.65))
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else if let result = audio.lyricsResult, result.found {
                if result.isTimeSynced && !result.syncedLines.isEmpty {
                    syncedLyricsList(result.syncedLines, provider: result.provider)
                } else {
                    ScrollView {
                        LazyVStack(alignment: .leading, spacing: 14) {
                            ForEach(Array(result.plainLines.enumerated()), id: \.offset) { _, line in
                                Text(line)
                                    .font(.system(size: 19, weight: .semibold))
                                    .foregroundStyle(.white.opacity(0.9))
                                    .fixedSize(horizontal: false, vertical: true)
                            }
                            Text("Source: \(result.provider)")
                                .font(.caption)
                                .foregroundStyle(.white.opacity(0.45))
                                .padding(.top, 8)
                        }
                        .padding(.vertical, 10)
                    }
                }
            } else {
                VStack(spacing: 10) {
                    Image(systemName: "text.quote")
                        .font(.system(size: 32))
                        .foregroundStyle(.white.opacity(0.4))
                    Text("Lyrics unavailable for this track")
                        .font(.headline)
                        .foregroundStyle(.white.opacity(0.8))
                    Button("Retry Search") {
                        audio.loadLyrics(for: track, forceRefresh: true)
                    }
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(theme.primaryAccent)
                    .padding(.top, 4)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, maxHeight: 370)
        .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 22, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 22, style: .continuous)
                .strokeBorder(Color.white.opacity(0.10), lineWidth: 0.8)
        )
    }

    private func syncedLyricsList(_ lines: [SyncedLyricLine], provider: String) -> some View {
        let currentMs = Int64(displayedTime * 1000)
        let activeIdx = lines.lastIndex(where: { $0.timestampMs <= currentMs + 200 })

        return ScrollViewReader { proxy in
            ScrollView(showsIndicators: false) {
                LazyVStack(alignment: .leading, spacing: 14) {
                    ForEach(Array(lines.enumerated()), id: \.element.id) { idx, line in
                        let isActive = idx == activeIdx
                        Button {
                            audio.seek(to: line.timeSeconds)
                        } label: {
                            Text(line.text)
                                .font(.system(size: isActive ? 22 : 18, weight: isActive ? .bold : .semibold))
                                .foregroundStyle(isActive ? .white : .white.opacity(0.44))
                                .multilineTextAlignment(.leading)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .scaleEffect(isActive ? 1.0 : 0.97, anchor: .leading)
                                .animation(.easeOut(duration: 0.18), value: isActive)
                        }
                        .id(idx)
                    }

                    Text("Synced • \(provider) • Tap any line to seek")
                        .font(.caption2)
                        .foregroundStyle(.white.opacity(0.45))
                        .padding(.top, 8)
                }
                .padding(.vertical, 12)
            }
            .onChange(of: activeIdx) { newIdx in
                guard let newIdx else { return }
                withAnimation(.easeInOut(duration: 0.35)) {
                    proxy.scrollTo(newIdx, anchor: .center)
                }
            }
        }
    }

    // MARK: - Track Title & Action Buttons

    private var trackInfoRow: some View {
        HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 4) {
                Text(track?.title ?? "Nothing Playing")
                    .font(.system(size: 21, weight: .bold))
                    .foregroundStyle(.white)
                    .lineLimit(1)

                if let track, !track.artist.isEmpty {
                    Button {
                        browseDestination = .artist(name: track.artist)
                    } label: {
                        HStack(spacing: 4) {
                            Text(track.artist)
                                .font(.system(size: 15, weight: .medium))
                                .foregroundStyle(.white.opacity(0.78))
                                .lineLimit(1)
                            Image(systemName: "chevron.right")
                                .font(.system(size: 11, weight: .semibold))
                                .foregroundStyle(.white.opacity(0.45))
                        }
                    }
                    .buttonStyle(.plain)
                } else {
                    Text(track?.artist ?? "Select a song to start listening")
                        .font(.system(size: 15, weight: .medium))
                        .foregroundStyle(.white.opacity(0.70))
                        .lineLimit(1)
                }

                if let info = audio.activeStreamInfo {
                    Text(info.formatDescription)
                        .font(.system(size: 11, weight: .medium))
                        .foregroundStyle(theme.primaryAccent.opacity(0.9))
                        .lineLimit(1)
                }
                if let err = audio.errorMessage {
                    Text(err)
                        .font(.caption)
                        .foregroundStyle(Color(red: 1.0, green: 0.45, blue: 0.45))
                        .lineLimit(2)
                }
            }

            Spacer()

            if let track {
                if !track.isLocalTrack {
                    let isDownloading = store.downloadingTrackIds.contains(track.id)
                    let isSaved = store.isDownloaded(track.id)
                    Button {
                        if isSaved {
                            store.removeDownload(track)
                        } else if !isDownloading {
                            Task { await store.downloadTrack(track) }
                        }
                    } label: {
                        Group {
                            if isDownloading {
                                ProgressView()
                                    .tint(theme.primaryAccent)
                            } else {
                                Image(systemName: isSaved ? "arrow.down.circle.fill" : "arrow.down.circle")
                                    .font(.system(size: 22))
                                    .foregroundStyle(isSaved ? theme.primaryAccent : .white.opacity(0.8))
                            }
                        }
                        .frame(width: 40, height: 40)
                    }
                }

                let liked = store.isFavorite(track.id)
                Button {
                    store.toggleFavorite(track)
                } label: {
                    Image(systemName: liked ? "heart.fill" : "heart")
                        .font(.system(size: 22))
                        .foregroundStyle(liked ? Color(red: 1.0, green: 0.34, blue: 0.50) : .white.opacity(0.8))
                        .frame(width: 40, height: 40)
                }
            }
        }
    }

    // MARK: - Scrubber

    private var scrubberSection: some View {
        VStack(spacing: 4) {
            Slider(
                value: Binding(
                    get: { min(displayedTime, safeDuration) },
                    set: { val in
                        scrubTime = val
                    }
                ),
                in: 0...safeDuration,
                onEditingChanged: { editing in
                    if editing {
                        scrubTime = audio.currentTime
                        isScrubbing = true
                        audio.beginScrubbing()
                    } else {
                        isScrubbing = false
                        audio.endScrubbing(at: scrubTime)
                    }
                }
            )
            .tint(theme.primaryAccent)

            HStack {
                Text(formatDuration(displayedTime))
                    .font(.caption.monospacedDigit())
                    .foregroundStyle(.white.opacity(0.68))
                Spacer()
                Text(formatDuration(safeDuration))
                    .font(.caption.monospacedDigit())
                    .foregroundStyle(.white.opacity(0.68))
            }
        }
    }

    // MARK: - Transport Controls

    private var transportControls: some View {
        HStack(spacing: 22) {
            Button {
                audio.toggleShuffleMode()
            } label: {
                ZStack(alignment: .bottom) {
                    Image(systemName: audio.shuffleMode == .smart ? "sparkles" : "shuffle")
                        .font(.system(size: 19, weight: .semibold))
                        .foregroundStyle(audio.shuffleMode != .off ? theme.primaryAccent : .white.opacity(0.65))
                    if audio.shuffleMode != .off {
                        Circle()
                            .fill(theme.primaryAccent)
                            .frame(width: 4, height: 4)
                            .offset(y: 7)
                    }
                }
                .frame(width: 42, height: 42)
            }

            Button {
                audio.playPrevious()
            } label: {
                Image(systemName: "backward.fill")
                    .font(.system(size: 28, weight: .semibold))
                    .foregroundStyle(.white)
                    .frame(width: 52, height: 52)
            }

            Button {
                audio.togglePlayPause()
            } label: {
                ZStack {
                    Circle()
                        .fill(.white)
                        .frame(width: 72, height: 72)
                        .shadow(color: theme.primaryAccent.opacity(0.45), radius: 18, x: 0, y: 6)

                    if audio.isLoadingStream {
                        ProgressView()
                            .tint(.black)
                    } else {
                        Image(systemName: audio.isPlaying ? "pause.fill" : "play.fill")
                            .font(.system(size: 30, weight: .bold))
                            .foregroundStyle(.black)
                            .offset(x: audio.isPlaying ? 0 : 2)
                    }
                }
            }

            Button {
                audio.playNext()
            } label: {
                Image(systemName: "forward.fill")
                    .font(.system(size: 28, weight: .semibold))
                    .foregroundStyle(.white)
                    .frame(width: 52, height: 52)
            }

            Button {
                audio.cycleRepeatMode()
            } label: {
                ZStack(alignment: .bottom) {
                    Image(systemName: audio.repeatMode == .one ? "repeat.1" : "repeat")
                        .font(.system(size: 19, weight: .semibold))
                        .foregroundStyle(audio.repeatMode != .off ? theme.primaryAccent : .white.opacity(0.65))
                    if audio.repeatMode != .off {
                        Circle()
                            .fill(theme.primaryAccent)
                            .frame(width: 4, height: 4)
                            .offset(y: 7)
                    }
                }
                .frame(width: 42, height: 42)
            }
        }
    }

    // MARK: - Bottom Utility Strip

    private var utilityStrip: some View {
        HStack {
            utilityButton(icon: "slider.horizontal.3", label: "EQ & Speed", active: store.equalizerConfig.enabled || audio.playbackSpeed != 1.0) {
                showEqualizerSheet = true
            }

            Spacer()

            let timerLabel = audio.sleepTimerRemainingSeconds.map { "\($0 / 60)m" } ?? "Sleep"
            utilityButton(icon: "moon.zzz.fill", label: timerLabel, active: audio.sleepTimerRemainingSeconds != nil) {
                showSleepTimerSheet = true
            }

            Spacer()

            utilityButton(icon: "text.quote", label: "Lyrics", active: showLyricsPanel) {
                withAnimation(.spring(response: 0.3, dampingFraction: 0.85)) {
                    showLyricsPanel.toggle()
                }
            }

            Spacer()

            if let track, !track.isLocalTrack {
                let shareText = "\(track.title) — \(track.artist)\nhttps://music.youtube.com/watch?v=\(track.youtubeId.isEmpty ? track.id : track.youtubeId)"
                ShareLink(item: shareText) {
                    VStack(spacing: 4) {
                        Image(systemName: "square.and.arrow.up")
                            .font(.system(size: 16, weight: .semibold))
                        Text("Share")
                            .font(.caption2.weight(.medium))
                    }
                    .foregroundStyle(.white.opacity(0.78))
                    .frame(width: 68)
                }
            } else {
                utilityButton(icon: "list.bullet", label: "Up Next", active: false) {
                    showQueueSheet = true
                }
            }
        }
        .padding(.top, 4)
    }

    private func utilityButton(icon: String, label: String, active: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(spacing: 4) {
                Image(systemName: icon)
                    .font(.system(size: 16, weight: .semibold))
                Text(label)
                    .font(.caption2.weight(.medium))
            }
            .foregroundStyle(active ? theme.primaryAccent : .white.opacity(0.75))
            .frame(width: 72)
        }
    }

    private func formatDuration(_ seconds: TimeInterval) -> String {
        let total = max(0, Int(seconds.rounded(.down)))
        return String(format: "%d:%02d", total / 60, total % 60)
    }
}
