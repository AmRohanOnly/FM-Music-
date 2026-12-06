import SwiftUI

struct HomeView: View {
    @ObservedObject private var innerTube = InnerTubeClientService.shared
    @ObservedObject private var store = LibraryStore.shared
    @ObservedObject private var audio = AudioPlaybackManager.shared
    @ObservedObject private var theme = DynamicThemeManager.shared

    @Binding var showSettings: Bool

    @State private var selectedMood: String = "Top hits"
    @State private var discoveryTracks: [MusicTrack] = []
    @State private var moodTracks: [MusicTrack] = []
    @State private var isLoadingHome = false
    @State private var isLoadingMood = false

    private let moods = [
        "Top hits", "Chill", "Workout", "Focus", "Party",
        "Romantic", "Late Night", "Sad", "Hindi Hits", "Punjabi", "Podcasts"
    ]

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 22) {
                headerRow
                moodStrip

                if !store.recentlyPlayed.isEmpty {
                    jumpBackInSection
                }

                if selectedMood != "Top hits" || !moodTracks.isEmpty {
                    moodResultsSection
                }

                if !store.localTracks.isEmpty || !store.downloadedTracks.isEmpty {
                    offlineShelfSection
                }

                trendingSection
            }
            .padding(.horizontal, 16)
            .padding(.top, 10)
            .padding(.bottom, 120)
        }
        .refreshable {
            await loadDiscovery(force: true)
            if selectedMood != "Top hits" {
                await loadMood(selectedMood)
            }
        }
        .task {
            if discoveryTracks.isEmpty {
                await loadDiscovery(force: false)
            }
        }
    }

    private var headerRow: some View {
        HStack {
            VStack(alignment: .leading, spacing: 2) {
                Text("FM Music")
                    .font(.system(size: 30, weight: .bold, design: .rounded))
                    .foregroundStyle(.white)
                HStack(spacing: 6) {
                    Circle()
                        .fill(innerTube.sessionState.isInitialized ? Color.green : Color.orange)
                        .frame(width: 7, height: 7)
                    Text(innerTube.sessionState.statusMessage)
                        .font(.caption)
                        .foregroundStyle(.white.opacity(0.62))
                }
            }

            Spacer()

            Button {
                showSettings = true
            } label: {
                Image(systemName: "gearshape.fill")
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundStyle(.white)
                    .frame(width: 42, height: 42)
                    .background(Color.white.opacity(0.09), in: Circle())
            }
        }
    }

    private var moodStrip: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(moods, id: \.self) { mood in
                    let selected = selectedMood == mood
                    Button {
                        selectedMood = mood
                        if mood == "Top hits" {
                            moodTracks = []
                        } else {
                            Task { await loadMood(mood) }
                        }
                    } label: {
                        Text(mood)
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundStyle(selected ? .black : .white.opacity(0.88))
                            .padding(.horizontal, 14)
                            .padding(.vertical, 8)
                            .background(selected ? theme.primaryAccent : Color.white.opacity(0.09), in: Capsule())
                    }
                }
            }
        }
    }

    private var jumpBackInSection: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Jump Back In")
                .font(.title3.bold())
                .foregroundStyle(.white)

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 12) {
                    ForEach(store.recentlyPlayed.prefix(12)) { track in
                        Button {
                            audio.playTrack(track, inQueue: store.recentlyPlayed)
                        } label: {
                            VStack(alignment: .leading, spacing: 7) {
                                TrackArtworkView(track: track, size: 126, cornerRadius: 14)
                                Text(track.title)
                                    .font(.system(size: 13, weight: .semibold))
                                    .foregroundStyle(.white)
                                    .lineLimit(1)
                                Text(track.artist)
                                    .font(.caption)
                                    .foregroundStyle(.white.opacity(0.62))
                                    .lineLimit(1)
                            }
                            .frame(width: 126)
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
    }

    private var moodResultsSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("\(selectedMood) Mix")
                    .font(.title3.bold())
                    .foregroundStyle(.white)
                Spacer()
                if isLoadingMood {
                    ProgressView().tint(theme.primaryAccent)
                } else if !moodTracks.isEmpty {
                    Button("Play All") {
                        if let first = moodTracks.first {
                            audio.playTrack(first, inQueue: moodTracks)
                        }
                    }
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(theme.primaryAccent)
                }
            }

            if moodTracks.isEmpty && !isLoadingMood {
                Text("Pull to refresh or tap another mood.")
                    .font(.subheadline)
                    .foregroundStyle(.white.opacity(0.55))
            } else {
                LazyVStack(spacing: 2) {
                    ForEach(moodTracks) { track in
                        TrackRowView(track: track, queueContext: moodTracks)
                    }
                }
            }
        }
    }

    private var offlineShelfSection: some View {
        let combined = Array((store.downloadedTracks + store.localTracks).prefix(12))
        return VStack(alignment: .leading, spacing: 12) {
            Text("On Your iPhone")
                .font(.title3.bold())
                .foregroundStyle(.white)

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 12) {
                    ForEach(combined) { track in
                        Button {
                            audio.playTrack(track, inQueue: combined)
                        } label: {
                            VStack(alignment: .leading, spacing: 6) {
                                TrackArtworkView(track: track, size: 112, cornerRadius: 12)
                                Text(track.title)
                                    .font(.system(size: 13, weight: .semibold))
                                    .foregroundStyle(.white)
                                    .lineLimit(1)
                                Text(track.isLocalTrack ? "Local File" : "Offline")
                                    .font(.caption2)
                                    .foregroundStyle(theme.primaryAccent)
                                    .lineLimit(1)
                            }
                            .frame(width: 112)
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
    }

    private var trendingSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("Trending & Quick Picks")
                    .font(.title3.bold())
                    .foregroundStyle(.white)
                Spacer()
                if isLoadingHome {
                    ProgressView().tint(theme.primaryAccent)
                } else if !discoveryTracks.isEmpty {
                    Button("Play All") {
                        if let first = discoveryTracks.first {
                            audio.playTrack(first, inQueue: discoveryTracks)
                        }
                    }
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(theme.primaryAccent)
                }
            }

            if discoveryTracks.isEmpty && !isLoadingHome {
                VStack(alignment: .leading, spacing: 8) {
                    Text("Unable to load trending catalog right now.")
                        .font(.subheadline)
                        .foregroundStyle(.white.opacity(0.68))
                    Button("Retry") {
                        Task { await loadDiscovery(force: true) }
                    }
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(theme.primaryAccent)
                }
                .padding(.vertical, 12)
            } else {
                LazyVStack(spacing: 2) {
                    ForEach(discoveryTracks) { track in
                        TrackRowView(track: track, queueContext: discoveryTracks)
                    }
                }
            }
        }
    }

    private func loadDiscovery(force: Bool) async {
        isLoadingHome = true
        let tracks = await innerTube.fetchHomeDiscoveryTracks(forceRefresh: force)
        discoveryTracks = tracks.map { store.normalizedTrack($0) }
        isLoadingHome = false
    }

    private func loadMood(_ mood: String) async {
        isLoadingMood = true
        let tracks = await innerTube.fetchMoodTracks(mood: mood)
        moodTracks = tracks.map { store.normalizedTrack($0) }
        isLoadingMood = false
    }
}
