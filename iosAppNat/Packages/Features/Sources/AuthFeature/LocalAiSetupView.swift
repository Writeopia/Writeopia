import SetupFeature
import SwiftUI
import WrDesign
import WrSession

/// First setup step of the private space, on the v4 design: which AI answers in the editor,
/// Apple Intelligence or a local model, like `LocalAiSetupScreen` of the desktop app.
public struct LocalAiSetupView: View {
    @Environment(AppSession.self) private var session

    public init() {}

    public var body: some View {
        // The iPhone's way back is in a navigation bar (see `AdaptiveOnboardingScreen`).
        #if os(iOS)
        NavigationStack { screen }
        #else
        screen
        #endif
    }

    private var screen: some View {
        AdaptiveOnboardingScreen(
            width: WrTheme.Size.dialogMd,
            back: ("Choose space", session.retreatOfflineSetup),
            footerSpacing: WrTheme.Space.s300
        ) {
            VStack(alignment: .leading, spacing: WrTheme.Space.s300) {
                WrTitleBlock(eyebrow: Self.eyebrow, title: "Set up AI", subtitle: Self.subtitle)

                AiSetupContent()
            }
        } footer: {
            WrPrimaryButton(Self.continueTitle, action: proceed)
                // While the installed models load, whether the local AI is ready isn't known yet.
                .disabled(session.localAiConfig.wizard == .detecting || session.localAiConfig.models == .loading)
                .accessibilityIdentifier("setup.ai.continue")

            // Goes on without configuring anything now: the AI choice stays as it is
            // and can be changed in Settings.
            WrButton("Skip, set up later", kind: .ghost, size: .large, fillsWidth: true, action: skip)
                .accessibilityIdentifier("setup.ai.skip")
        }
    }

    // The Mac has a second step (the folder) and a choice of AI; iPhone and iPad only have
    // Apple Intelligence.
    #if os(macOS)
    private static let eyebrow: LocalizedStringKey = "Private space · Step 1 of 2"
    private static let subtitle: LocalizedStringKey = "Choose what runs AI on this computer. Your text never leaves the device, and you can change this later in Settings."
    private static let continueTitle: LocalizedStringKey = "Continue"
    #else
    private static let continueTitle: LocalizedStringKey = "Start writing"
    private static let eyebrow: LocalizedStringKey = "Private space"
    private static let subtitle: LocalizedStringKey = "Writeopia uses Apple Intelligence, which runs on this device. Your text never leaves it, and you can change this later in Settings."
    #endif

    /// Goes on, unless the local AI is chosen and has no model yet: then Continue opens
    /// "Configure local AI" instead. Only Skip leaves the step without a working AI.
    private func proceed() {
        let config = session.localAiConfig
        if session.aiProvider == .ollama, !config.isConfigured, !config.isDownloading {
            config.openWizard()
        } else {
            session.advanceOfflineSetup()
        }
    }

    private func skip() {
        session.localAiConfig.closeWizard()
        session.advanceOfflineSetup()
    }
}
