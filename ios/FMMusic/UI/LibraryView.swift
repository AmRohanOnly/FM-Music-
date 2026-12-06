import SwiftUI
import UniformTypeIdentifiers

struct LibraryView: View {
    @ObservedObject private var store = LibraryStore.shared
    @ObservedObject private var audio = AudioPlaybackManager.shared
    @ObservedObject private var theme = DynamicThemeManager.shared

    @Binding var showSettings: Bool

    @State private var selectedSection: LibrarySection = .playlists
    @State private var showCreatePlaylistAlert = false
    @State private var newPlaylistName = ""
    @State private var showImportPlaylistSheet = false
    @State private var showAudioImporter = false

    private enum LibrarySection: String, CaseIterable, Identifiable {
        case playlists = "Playlists"
        case liked = "Liked"
        case offline = "Offline"
        case local = "Local"

        var id: String { rawValue }
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    headerRow
                    sectionTabs

                    switch selectedSection {
                    case .playlists:
                        playlistsContent
                    case .liked:
                        trackCollectionContent(
                            tracks: store.favoriteTracks,
                            emptyTitle: "No liked songs yet",
                            emptySubtitle: "Tap the heart button on any song to save it here."
                        )
                    case .offline:
                        trackCollectionContent(
                            tracks: store.downloadedTracks,
                            emptyTitle: "No offline downloads yet",
                            emptySubtitle: "Tap Download on any song to listen without internet."
                        )
                    case .local:
                        localAudioContent
                    }
                }
                .padding(.horizontal, 16)
                .padding(.top, 10)
                .padding(.bottom, 120)
            }
            .navigationBarHidden(true)
        }
        .alert("New Playlist", isPresented: $showCreatePlaylistAlert) {
            TextField("Playlist name", text: $newPlaylistName)
            Button("Create") {
                _ = store.createPlaylist(name: newPlaylistName)
                newPlaylistName = ""
            }
            Button("Cancel", role: .cancel) {
                newPlaylistName = ""
            }
        }
        .sheet(isPresented: $showImportPlaylistSheet) {
            ImportPlaylistSheet()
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
    }

    private var headerRow: some View {
        HStack {
            Text("Your Library")
                .font(.system(size: 30, weight: .bold, design: .rounded))
                .foregroundStyle(.white)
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

    private var sectionTabs: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(LibrarySection.allCases) { sec in
                    let selected = selectedSection == sec
                    Button {
                        selectedSection = sec
                    } label: {
                        Text(sec.rawValue)
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundStyle(selected ? .black : .white.opacity(0.88))
                            .padding(.horizontal, 15)
                            .padding(.vertical, 8)
                            .background(selected ? theme.primaryAccent : Color.white.opacity(0.09), in: Capsule())
                    }
                }
            }
        }
    }

    private var playlistsContent: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 10) {
                Button {
                    newPlaylistName = ""
                    showCreatePlaylistAlert = true
                } label: {
                    Label("New Playlist", systemImage: "plus")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(.black)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 10)
                        .background(theme.primaryAccent, in: Capsule())
                }

                Button {
                    showImportPlaylistSheet = true
                } label: {
                    Label("Import Link", systemImage: "link.badge.plus")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(.white)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 10)
                        .background(Color.white.opacity(0.10), in: Capsule())
                }
            }

            if store.playlists.isEmpty {
                emptyBox(
                    icon: "music.note.list",
                    title: "No playlists yet",
                    subtitle: "Create a custom playlist or import one from YouTube, Spotify, or Apple Music."
                )
            } else {
                LazyVStack(spacing: 10) {
                    ForEach(store.playlists) { playlist in
                        NavigationLink {
                            PlaylistDetailView(playlistId: playlist.id)
                        } label: {
                            HStack(spacing: 12) {
                                TrackArtworkView(track: playlist.tracks.first, size: 56, cornerRadius: 12)
                                VStack(alignment: .leading, spacing: 3) {
                                    Text(playlist.name)
                                        .font(.headline)
                                        .foregroundStyle(.white)
                                        .lineLimit(1)
                                    Text("\(playlist.tracks.count) song\(playlist.tracks.count == 1 ? "" : "s")")
                                        .font(.caption)
                                        .foregroundStyle(.white.opacity(0.62))
                                }
                                Spacer()
                                Image(systemName: "chevron.right")
                                    .font(.caption.weight(.bold))
                                    .foregroundStyle(.white.opacity(0.4))
                            }
                            .padding(12)
                            .background(Color.white.opacity(0.07), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
    }

    private func trackCollectionContent(tracks: [MusicTrack], emptyTitle: String, emptySubtitle: String) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            if !tracks.isEmpty {
                HStack(spacing: 10) {
                    Button {
                        if let first = tracks.first {
                            audio.playTrack(first, inQueue: tracks)
                        }
                    } label: {
                        Label("Play All", systemImage: "play.fill")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(.black)
                            .padding(.horizontal, 16)
                            .padding(.vertical, 9)
                            .background(theme.primaryAccent, in: Capsule())
                    }

                    Button {
                        let shuffled = tracks.shuffled()
                        if let first = shuffled.first {
                            audio.playTrack(first, inQueue: shuffled)
                        }
                    } label: {
                        Label("Shuffle", systemImage: "shuffle")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(.white)
                            .padding(.horizontal, 16)
                            .padding(.vertical, 9)
                            .background(Color.white.opacity(0.10), in: Capsule())
                    }

                    let downloadable = tracks.filter { !$0.isLocalTrack }
                    if !downloadable.isEmpty {
                        let remaining = downloadable.filter { !store.isDownloaded($0.id) }.count
                        let isBulkDl = downloadable.contains { store.downloadingTrackIds.contains($0.id) }
                        Button {
                            Task { await store.downloadAllTracks(downloadable) }
                        } label: {
                            Label(
                                remaining == 0 ? "Offline" : (isBulkDl ? "Downloading..." : "Download All"),
                                systemImage: remaining == 0 ? "checkmark.circle.fill" : "arrow.down.circle"
                            )
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(remaining == 0 ? theme.primaryAccent : .white)
                            .padding(.horizontal, 14)
                            .padding(.vertical, 9)
                            .background(Color.white.opacity(0.10), in: Capsule())
                        }
                        .disabled(remaining == 0 || isBulkDl)
                    }
                }

                LazyVStack(spacing: 2) {
                    ForEach(tracks) { track in
                        TrackRowView(track: track, queueContext: tracks)
                    }
                }
            } else {
                emptyBox(icon: "music.note", title: emptyTitle, subtitle: emptySubtitle)
            }
        }
    }

    private var localAudioContent: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 10) {
                Button {
                    showAudioImporter = true
                } label: {
                    Label("Import Audio Files", systemImage: "folder.badge.plus")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(.black)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 10)
                        .background(theme.primaryAccent, in: Capsule())
                }

                Button {
                    Task { await store.scanLocalMusicDirectory() }
                } label: {
                    Label("Scan Folder", systemImage: "arrow.clockwise")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(.white)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 10)
                        .background(Color.white.opacity(0.10), in: Capsule())
                }
            }

            Text("Files placed in Apple Files -> On My iPhone -> FM Music also appear here automatically.")
                .font(.caption)
                .foregroundStyle(.white.opacity(0.6))

            if store.localTracks.isEmpty {
                emptyBox(
                    icon: "iphone",
                    title: "No local songs on device",
                    subtitle: "Tap Import Audio Files above to pick MP3, M4A, FLAC, or WAV files from your iPhone."
                )
            } else {
                trackCollectionContent(
                    tracks: store.localTracks,
                    emptyTitle: "",
                    emptySubtitle: ""
                )
            }
        }
    }

    private func emptyBox(icon: String, title: String, subtitle: String) -> some View {
        VStack(spacing: 10) {
            Image(systemName: icon)
                .font(.system(size: 30))
                .foregroundStyle(.white.opacity(0.45))
            Text(title)
                .font(.headline)
                .foregroundStyle(.white)
            Text(subtitle)
                .font(.subheadline)
                .foregroundStyle(.white.opacity(0.62))
                .multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
        .padding(28)
        .background(Color.white.opacity(0.05), in: RoundedRectangle(cornerRadius: 18, style: .continuous))
    }
}

struct PlaylistDetailView: View {
    @Environment(\.dismiss) private var dismiss
    @ObservedObject private var store = LibraryStore.shared
    @ObservedObject private var audio = AudioPlaybackManager.shared
    @ObservedObject private var theme = DynamicThemeManager.shared

    let playlistId: String

    @State private var showDeleteConfirm = false
    @State private var showRenameAlert = false
    @State private var renameText = ""

    private var playlist: UserPlaylist? {
        store.playlists.first { $0.id == playlistId }
    }

    var body: some View {
        ScrollView {
            if let playlist {
                VStack(alignment: .leading, spacing: 18) {
                    HStack(spacing: 16) {
                        TrackArtworkView(track: playlist.tracks.first, size: 104, cornerRadius: 16)
                        VStack(alignment: .leading, spacing: 6) {
                            Text(playlist.name)
                                .font(.title2.bold())
                                .foregroundStyle(.white)
                            Text("\(playlist.tracks.count) track\(playlist.tracks.count == 1 ? "" : "s")")
                                .font(.subheadline)
                                .foregroundStyle(.white.opacity(0.65))
                            if !playlist.tracks.isEmpty {
                                let remaining = playlist.tracks.filter { !$0.isLocalTrack && !store.isDownloaded($0.id) }.count
                                let isBulkDl = playlist.tracks.contains { store.downloadingTrackIds.contains($0.id) }
                                ScrollView(.horizontal, showsIndicators: false) {
                                    HStack(spacing: 8) {
                                        Button("Play All") {
                                            if let first = playlist.tracks.first {
                                                audio.playTrack(first, inQueue: playlist.tracks)
                                            }
                                        }
                                        .font(.caption.weight(.bold))
                                        .foregroundStyle(.black)
                                        .padding(.horizontal, 14)
                                        .padding(.vertical, 7)
                                        .background(theme.primaryAccent, in: Capsule())

                                        Button("Shuffle") {
                                            let mixed = playlist.tracks.shuffled()
                                            if let first = mixed.first {
                                                audio.playTrack(first, inQueue: mixed)
                                            }
                                        }
                                        .font(.caption.weight(.semibold))
                                        .foregroundStyle(.white)
                                        .padding(.horizontal, 14)
                                        .padding(.vertical, 7)
                                        .background(Color.white.opacity(0.10), in: Capsule())

                                        Button {
                                            Task { await store.downloadAllTracks(playlist.tracks) }
                                        } label: {
                                            Label(
                                                remaining == 0 ? "Offline" : (isBulkDl ? "Downloading..." : "Download All (\(remaining))"),
                                                systemImage: remaining == 0 ? "checkmark.circle.fill" : "arrow.down.circle"
                                            )
                                            .font(.caption.weight(.semibold))
                                            .foregroundStyle(remaining == 0 ? theme.primaryAccent : .white)
                                            .padding(.horizontal, 12)
                                            .padding(.vertical, 7)
                                            .background(Color.white.opacity(0.10), in: Capsule())
                                        }
                                        .disabled(remaining == 0 || isBulkDl)
                                    }
                                }
                                .padding(.top, 4)
                            }
                        }
                    }

                    if playlist.tracks.isEmpty {
                        Text("This playlist is empty. Open any song's menu to add tracks here.")
                            .font(.subheadline)
                            .foregroundStyle(.white.opacity(0.6))
                            .padding(.top, 12)
                    } else {
                        LazyVStack(spacing: 2) {
                            ForEach(playlist.tracks) { track in
                                TrackRowView(
                                    track: track,
                                    queueContext: playlist.tracks,
                                    onRemoveFromPlaylist: {
                                        store.removeTrack(id: track.id, fromPlaylist: playlist.id)
                                    }
                                )
                            }
                        }
                    }
                }
                .padding(.horizontal, 16)
                .padding(.top, 12)
                .padding(.bottom, 120)
            } else {
                Text("Playlist removed.")
                    .foregroundStyle(.white.opacity(0.65))
                    .padding(30)
            }
        }
        .background(theme.canvasBackground.ignoresSafeArea())
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Menu {
                    Button {
                        renameText = playlist?.name ?? ""
                        showRenameAlert = true
                    } label: {
                        Label("Rename Playlist", systemImage: "pencil")
                    }
                    Button(role: .destructive) {
                        showDeleteConfirm = true
                    } label: {
                        Label("Delete Playlist", systemImage: "trash")
                    }
                } label: {
                    Image(systemName: "ellipsis.circle")
                }
            }
        }
        .alert("Rename Playlist", isPresented: $showRenameAlert) {
            TextField("New name", text: $renameText)
            Button("Save") {
                store.renamePlaylist(id: playlistId, name: renameText)
            }
            Button("Cancel", role: .cancel) {}
        }
        .confirmationDialog("Delete this playlist?", isPresented: $showDeleteConfirm, titleVisibility: .visible) {
            Button("Delete Playlist", role: .destructive) {
                store.deletePlaylist(id: playlistId)
                dismiss()
            }
            Button("Cancel", role: .cancel) {}
        }
    }
}
