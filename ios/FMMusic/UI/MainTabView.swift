import SwiftUI

struct MainTabView: View {
    @ObservedObject private var audio = AudioPlaybackManager.shared
    @ObservedObject private var store = LibraryStore.shared
    @ObservedObject private var theme = DynamicThemeManager.shared
    @ObservedObject private var updater = AppUpdateManager.shared

    @Environment(\.openURL) private var openURL

    @State private var selectedTab: RootTab = .home
    @State private var showNowPlaying = false
    @State private var showSettings = false
    @State private var dismissedBanner: String?

    private enum RootTab: Hashable {
        case home
        case search
        case library

        init(startup: StartupTabOption) {
            switch startup {
            case .home: self = .home
            case .search: self = .search
            case .library: self = .library
            }
        }
    }

    init() {
        _selectedTab = State(initialValue: RootTab(startup: LibraryStore.shared.startupTab))
    }

    var body: some View {
        ZStack(alignment: .bottom) {
            theme.canvasBackground
                .ignoresSafeArea()

            TabView(selection: $selectedTab) {
                HomeView(showSettings: $showSettings)
                    .background(theme.canvasBackground)
                    .tabItem {
                        Label("Home", systemImage: "house.fill")
                    }
                    .tag(RootTab.home)

                SearchView()
                    .background(theme.canvasBackground)
                    .tabItem {
                        Label("Search", systemImage: "magnifyingglass")
                    }
                    .tag(RootTab.search)

                LibraryView(showSettings: $showSettings)
                    .background(theme.canvasBackground)
                    .tabItem {
                        Label("Library", systemImage: "books.vertical.fill")
                    }
                    .tag(RootTab.library)
            }
            .tint(theme.primaryAccent)

            VStack(spacing: 8) {
                if let banner = store.lastStatusBanner, banner != dismissedBanner {
                    HStack(spacing: 10) {
                        Text(banner)
                            .font(.caption.weight(.medium))
                            .foregroundStyle(.white)
                            .lineLimit(2)
                        Spacer()
                        Button {
                            dismissedBanner = banner
                            store.lastStatusBanner = nil
                        } label: {
                            Image(systemName: "xmark")
                                .font(.caption.weight(.bold))
                                .foregroundStyle(.white.opacity(0.75))
                        }
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 9)
                    .background(Color.black.opacity(0.86), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .strokeBorder(theme.primaryAccent.opacity(0.4), lineWidth: 0.8)
                    )
                    .padding(.horizontal, 14)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                }

                if audio.currentTrack != nil {
                    MiniPlayerView {
                        showNowPlaying = true
                    }
                    .padding(.bottom, 54)
                }
            }
            .animation(.easeInOut(duration: 0.25), value: audio.currentTrack?.id)
            .animation(.easeInOut(duration: 0.25), value: store.lastStatusBanner)
        }
        .fullScreenCover(isPresented: $showNowPlaying) {
            NowPlayingView()
        }
        .sheet(isPresented: $showSettings) {
            SettingsSheetView()
        }
        .alert("New iOS IPA Update", isPresented: Binding(
            get: { updater.latestRelease?.updateAvailable == true && !showSettings },
            set: { shown in
                if !shown, let tag = updater.latestRelease?.tagName, !tag.isEmpty {
                    updater.skipRelease(tag: tag)
                }
            }
        )) {
            if let rel = updater.latestRelease {
                Button("Download IPA") {
                    openURL(rel.downloadUrl ?? rel.releasePageUrl)
                }
                Button("Later", role: .cancel) {
                    updater.skipRelease(tag: rel.tagName)
                }
            }
        } message: {
            if let rel = updater.latestRelease {
                Text("\(rel.releaseTitle) (\(rel.sizeFormatted)) is available on GitHub Releases for SideStore / AltStore / Sideloadly.")
            }
        }
    }
}
