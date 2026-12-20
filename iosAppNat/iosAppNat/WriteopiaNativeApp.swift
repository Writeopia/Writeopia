#if os(macOS)
import AppKit
#endif
import DocumentsFeature
import SwiftUI
import WrAnalytics
import WrDesign
import WrSession

@main
struct WriteopiaNativeApp: App {
    @State private var session = WriteopiaNativeApp.makeSession()

    init() {
        let token = Bundle.main.object(forInfoDictionaryKey: "POSTHOG_PROJECT_TOKEN") as? String ?? ""
        PostHogAnalyticsTracker.shared.setup(projectToken: token)
        #if os(macOS)
        // The tabs come back at the next launch. The system setting "Close windows when quitting
        // an application" is on by default and would drop them; registered as a default, this
        // only applies until the person picks otherwise for the app.
        UserDefaults.standard.register(defaults: ["NSQuitAlwaysKeepsWindows": true])
        // The tabs are drawn by the app (`MacTabsView`), inside each window: no AppKit window
        // tabs, which take the whole width and would show over the space choice and the setup.
        NSWindow.allowsAutomaticWindowTabbing = false
        #endif
    }

    var body: some Scene {
        #if os(macOS)
        // Each window has tabs of its own (`MacTabsView`) once the app is ready.
        WindowGroup(id: MainWindow.id) {
            RootView()
                .environment(session)
                .colorTheme(session.colorTheme)
                .frame(minWidth: 900, minHeight: 600)
        }
        .defaultSize(width: 1100, height: 800)
        .commands {
            SidebarCommands()
            TabCommands()
        }
        #else
        WindowGroup {
            RootView()
                .environment(session)
                .colorTheme(session.colorTheme)
        }
        #endif
    }

    /// The Mac app walks the first-run setup of the desktop app after choosing the private
    /// space (local AI, then the folder of the workspace). iPhone and iPad only set up the AI,
    /// which there is Apple Intelligence: no local server runs on them and the documents stay
    /// in the app's own folder.
    private static func makeSession() -> AppSession {
        #if os(macOS)
        AppSession(offlineSetupSteps: [.localAi, .localFolder])
        #else
        AppSession(offlineSetupSteps: [.localAi])
        #endif
    }
}
