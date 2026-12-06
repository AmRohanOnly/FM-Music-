import SwiftUI

struct SearchView: View {
    @ObservedObject private var innerTube = InnerTubeClientService.shared
    @ObservedObject private var store = LibraryStore.shared
    @ObservedObject private var theme = DynamicThemeManager.shared

    @State private var query = ""
    @State private var filter: SearchFilter = .all
    @State private var results: [MusicTrack] = []
    @State private var suggestions: [String] = []
    @State private var suppressSuggestionsForQuery: String? = nil
    @State private var isSearching = false
    @State private var recentQueries: [String] = []
    @State private var showImportSheet = false
    @State private var activeSearchTask: Task<Void, Never>?
    @State private var suggestionTask: Task<Void, Never>?

    private enum SearchFilter: String, CaseIterable, Identifiable {
        case all = "All"
        case songs = "Songs"
        case podcasts = "Podcasts"
        case offline = "Local & Offline"

        var id: String { rawValue }
    }

    private let recentKey = "fm_ios_recent_searches_v1"

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                Text("Search")
                    .font(.system(size: 30, weight: .bold, design: .rounded))
                    .foregroundStyle(.white)

                searchBar

                if filter != .offline &&
                    query.trimmingCharacters(in: .whitespacesAndNewlines).count >= 2 &&
                    !suggestions.isEmpty {
                    suggestionsCard
                }

                filterPills

                Button {
                    showImportSheet = true
                } label: {
                    HStack(spacing: 12) {
                        Image(systemName: "link.badge.plus")
                            .font(.system(size: 18, weight: .semibold))
                            .foregroundStyle(theme.primaryAccent)
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Import Playlist from URL or Text")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(.white)
                            Text("YouTube, Spotify, Apple Music, or M3U")
                                .font(.caption)
                                .foregroundStyle(.white.opacity(0.6))
                        }
                        Spacer()
                        Image(systemName: "chevron.right")
                            .font(.caption.weight(.bold))
                            .foregroundStyle(.white.opacity(0.4))
                    }
                    .padding(14)
                    .background(Color.white.opacity(0.07), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                }
                .buttonStyle(.plain)

                if query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && filter != .offline {
                    recentQueriesSection
                } else {
                    resultsSection
                }
            }
            .padding(.horizontal, 16)
            .padding(.top, 10)
            .padding(.bottom, 120)
        }
        .onAppear {
            if recentQueries.isEmpty {
                recentQueries = UserDefaults.standard.stringArray(forKey: recentKey) ?? []
            }
        }
        .sheet(isPresented: $showImportSheet) {
            ImportPlaylistSheet()
        }
    }

    private var searchBar: some View {
        HStack(spacing: 10) {
            Image(systemName: "magnifyingglass")
                .foregroundStyle(.white.opacity(0.6))

            TextField("Songs, artists, podcasts, lyrics...", text: $query)
                .foregroundStyle(.white)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .submitLabel(.search)
                .onSubmit {
                    suppressSuggestionsForQuery = query.trimmingCharacters(in: .whitespacesAndNewlines)
                    suggestions = []
                    triggerSearch(immediate: true)
                }
                .onChange(of: query) { newValue in
                    let trimmed = newValue.trimmingCharacters(in: .whitespacesAndNewlines)
                    if trimmed != suppressSuggestionsForQuery {
                        suppressSuggestionsForQuery = nil
                        triggerSuggestions(for: trimmed)
                    } else {
                        suggestions = []
                    }
                    triggerSearch(immediate: false)
                }

            if !query.isEmpty {
                Button {
                    suppressSuggestionsForQuery = nil
                    suggestions = []
                    query = ""
                    results = []
                } label: {
                    Image(systemName: "xmark.circle.fill")
                        .foregroundStyle(.white.opacity(0.55))
                }
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 11)
        .background(Color.white.opacity(0.10), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
    }

    private var suggestionsCard: some View {
        VStack(spacing: 0) {
            ForEach(Array(suggestions.prefix(6).enumerated()), id: \.element) { idx, item in
                Button {
                    suppressSuggestionsForQuery = item
                    suggestions = []
                    query = item
                    triggerSearch(immediate: true)
                } label: {
                    HStack(spacing: 10) {
                        Image(systemName: "magnifyingglass")
                            .font(.system(size: 13))
                            .foregroundStyle(.white.opacity(0.55))
                        Text(item)
                            .font(.system(size: 14, weight: .medium))
                            .foregroundStyle(.white)
                            .lineLimit(1)
                        Spacer()
                        Image(systemName: "arrow.up.left")
                            .font(.caption2)
                            .foregroundStyle(.white.opacity(0.4))
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 10)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)

                if idx < min(suggestions.count, 6) - 1 {
                    Divider().background(Color.white.opacity(0.08))
                }
            }
        }
        .background(Color.white.opacity(0.07), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .strokeBorder(Color.white.opacity(0.10), lineWidth: 0.8)
        )
    }

    private func triggerSuggestions(for trimmed: String) {
        suggestionTask?.cancel()
        guard filter != .offline, trimmed.count >= 2 else {
            suggestions = []
            return
        }
        suggestionTask = Task {
            try? await Task.sleep(nanoseconds: 170_000_000)
            guard !Task.isCancelled else { return }
            let fetched = await innerTube.fetchSearchSuggestions(trimmed)
            guard !Task.isCancelled else { return }
            await MainActor.run {
                if self.query.trimmingCharacters(in: .whitespacesAndNewlines) == trimmed &&
                    self.suppressSuggestionsForQuery != trimmed {
                    self.suggestions = fetched
                }
            }
        }
    }

    private var filterPills: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(SearchFilter.allCases) { item in
                    let selected = filter == item
                    Button {
                        filter = item
                        triggerSearch(immediate: true)
                    } label: {
                        Text(item.rawValue)
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundStyle(selected ? .black : .white.opacity(0.85))
                            .padding(.horizontal, 14)
                            .padding(.vertical, 7)
                            .background(selected ? theme.primaryAccent : Color.white.opacity(0.09), in: Capsule())
                    }
                }
            }
        }
    }

    private var recentQueriesSection: some View {
        VStack(alignment: .leading, spacing: 12) {
            if !recentQueries.isEmpty {
                HStack {
                    Text("Recent Searches")
                        .font(.headline)
                        .foregroundStyle(.white)
                    Spacer()
                    Button("Clear") {
                        recentQueries = []
                        UserDefaults.standard.removeObject(forKey: recentKey)
                    }
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.white.opacity(0.6))
                }

                ForEach(recentQueries, id: \.self) { term in
                    Button {
                        query = term
                        triggerSearch(immediate: true)
                    } label: {
                        HStack {
                            Image(systemName: "clock.arrow.circlepath")
                                .foregroundStyle(.white.opacity(0.5))
                            Text(term)
                                .foregroundStyle(.white)
                            Spacer()
                            Image(systemName: "arrow.up.left")
                                .font(.caption)
                                .foregroundStyle(.white.opacity(0.4))
                        }
                        .padding(.vertical, 8)
                    }
                    .buttonStyle(.plain)
                }
            } else {
                VStack(alignment: .leading, spacing: 6) {
                    Text("Search anything")
                        .font(.headline)
                        .foregroundStyle(.white)
                    Text("Stream from YouTube Music catalog, filter offline downloads, or import an external playlist.")
                        .font(.subheadline)
                        .foregroundStyle(.white.opacity(0.62))
                }
                .padding(.top, 8)
            }
        }
    }

    private var filteredTracks: [MusicTrack] {
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if filter == .offline {
            let pool = store.downloadedTracks + store.localTracks
            if q.isEmpty { return pool }
            return pool.filter {
                $0.title.lowercased().contains(q) || $0.artist.lowercased().contains(q)
            }
        }
        if filter == .podcasts {
            return results.filter { $0.isPodcast }
        }
        if filter == .songs {
            return results.filter { !$0.isPodcast }
        }
        return results
    }

    private var resultsSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            if isSearching {
                HStack(spacing: 10) {
                    ProgressView().tint(theme.primaryAccent)
                    Text("Searching...")
                        .font(.subheadline)
                        .foregroundStyle(.white.opacity(0.7))
                }
                .padding(.vertical, 12)
            }

            let items = filteredTracks
            if items.isEmpty && !isSearching {
                Text("No matching tracks found.")
                    .font(.subheadline)
                    .foregroundStyle(.white.opacity(0.6))
                    .padding(.top, 8)
            } else {
                LazyVStack(spacing: 2) {
                    ForEach(items) { track in
                        TrackRowView(track: track, queueContext: items)
                    }
                }
            }
        }
    }

    private func triggerSearch(immediate: Bool) {
        activeSearchTask?.cancel()
        if filter == .offline {
            isSearching = false
            return
        }
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            results = []
            isSearching = false
            return
        }

        let effectiveQuery = filter == .podcasts && !trimmed.lowercased().contains("podcast")
            ? "\(trimmed) podcast"
            : trimmed

        activeSearchTask = Task {
            if !immediate {
                try? await Task.sleep(nanoseconds: 350_000_000)
            }
            guard !Task.isCancelled else { return }
            await MainActor.run { isSearching = true }
            let found = await innerTube.searchTracks(effectiveQuery)
            guard !Task.isCancelled else { return }
            await MainActor.run {
                self.results = found.map { store.normalizedTrack($0) }
                self.isSearching = false
                if immediate {
                    self.saveRecentQuery(trimmed)
                }
            }
        }
    }

    private func saveRecentQuery(_ term: String) {
        var updated = recentQueries.filter { $0.caseInsensitiveCompare(term) != .orderedSame }
        updated.insert(term, at: 0)
        if updated.count > 12 { updated = Array(updated.prefix(12)) }
        recentQueries = updated
        UserDefaults.standard.set(updated, forKey: recentKey)
    }
}
