import SwiftUI

@main
struct FMMusicApp: App {
    @StateObject private var store = LibraryStore.shared
    @StateObject private var audio = AudioPlaybackManager.shared
    @StateObject private var theme = DynamicThemeManager.shared
    @StateObject private var innerTube = InnerTubeClientService.shared
    @StateObject private var updater = AppUpdateManager.shared

    var body: some Scene {
        WindowGroup {
            MainTabView()
                .preferredColorScheme(.dark)
                .task {
                    theme.activeTheme = store.selectedTheme
                    theme.dynamicColorEnabled = store.dynamicColorEnabled
                    await updater.checkForUpdates(forceManual: false)
                }
        }
    }
}
