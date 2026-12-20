import AuthFeature
import SwiftUI
import WrAnalytics
import WrDesign
import WrSession

/// Routes between the space choice, the auth flow and the main app based on the session phase.
struct RootView: View {
    @Environment(AppSession.self) private var session
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        Group {
            switch session.phase {
            case .spaceChoice:
                SpaceChoiceView()
            case .signedOut:
                AuthFlowView()
            case .emailConfirmation(let email):
                EmailConfirmationView(email: email, session: session)
            case .chooseWorkspace:
                ChooseWorkspaceView(session: session)
            case .paywall:
                PaywallView(session: session)
            case .syncingWorkspace:
                WorkspaceSyncView(session: session)
            case .offlineSetup(.localAi):
                LocalAiSetupView()
            case .offlineSetup(.localFolder):
                LocalFolderSetupView()
            case .ready:
                #if os(macOS)
                MacTabsView()
                #else
                MainTabView()
                #endif
            }
        }
        .tint(WrColors.accent)
        .animation(phaseAnimation, value: session.phase)
        // The usage-tracking opt-in, asked once per online user once the documents show. It has
        // no cancel: both answers weigh the same, and nothing is sent until "Allow".
        .alert("Help improve Writeopia", isPresented: consentAsked) {
            Button("Don't allow") { session.trackingConsent.decide(false) }
            Button("Allow") { session.trackingConsent.decide(true) }
        } message: {
            Text(Self.consentMessage)
        }
    }

    static let consentMessage: LocalizedStringKey = "Can Writeopia record how you use the app? These are usage events, such as creating a document or a folder or using an AI command, never what you write. They are sent to PostHog (servers in the EU), and only from the online space. You can change this at any time in the settings."

    private var consentAsked: Binding<Bool> {
        Binding(
            get: { session.phase == .ready && session.trackingConsent.isUndecided },
            // Dismissed only by one of the two buttons, which record the answer.
            set: { _ in }
        )
    }

    /// The crossfade between phases. On iOS it stays in dark mode, where it goes with the dark
    /// room of the space choice; in light mode the screens change without it, the standard way
    /// (M5). The Mac keeps it.
    private var phaseAnimation: Animation? {
        #if os(iOS)
        colorScheme == .dark ? .easeInOut(duration: 0.25) : nil
        #else
        .easeInOut(duration: 0.25)
        #endif
    }
}
