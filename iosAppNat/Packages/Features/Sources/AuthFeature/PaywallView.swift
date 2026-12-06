import Observation
import SwiftUI
import WrDesign
import WrModels
import WrNetwork
import WrSession

@Observable
final class PaywallViewModel {
    private(set) var isChecking = false
    private(set) var errorMessage: String?
    /// The user asked again and the backend still says the account isn't premium.
    private(set) var stillNotPremium = false
    private(set) var isLeaving = false
    /// The Stripe prices; nil until read, or when they can't be, which hides the price line.
    private(set) var prices: BillingPrices?

    private let session: AppSession
    /// Writes the price ("R$ 24,90").
    private let locale: Locale
    /// Sent to the server, which picks the currency from them.
    private let languages: [String]

    init(session: AppSession, locale: Locale = .current, languages: [String] = Locale.preferredLanguages) {
        self.session = session
        self.locale = locale
        self.languages = languages
    }

    /// The paywall waits for an answer of the backend before showing itself, so a premium user
    /// asked at launch only sees the check.
    var isWaitingForFirstAnswer: Bool { session.subscription == nil && errorMessage == nil }

    /// "R$ 24,90": the price in the currency the server suggested for the user's languages,
    /// written for their locale; nil while unknown, so the price line is hidden.
    var monthlyPrice: String? { prices?.suggestedPrice?.formatted(locale: locale) }

    /// Reads the prices, and asks the backend about the subscription when nothing is known yet:
    /// at launch, or after a failed check at login.
    func start() async {
        if session.subscription == nil, !isChecking {
            await check()
        }
        await loadPrices()
    }

    private func loadPrices() async {
        guard prices == nil else { return }
        prices = try? await session.authAPI.billingPrices(languages: languages)
    }

    /// "I've subscribed – check again". Premium: the session goes on past the paywall.
    func check() async {
        isChecking = true
        errorMessage = nil
        stillNotPremium = false
        defer { isChecking = false }

        do {
            let status = try await session.checkSubscription()
            stillNotPremium = !status.premium
        } catch {
            errorMessage = error.userMessage
        }
    }

    /// Signs out and goes back to the space choice, like signing out from the settings.
    func signOut() async {
        isLeaving = true
        defer { isLeaving = false }
        await session.logout()
    }
}

/// Shown after signing in, or at launch, while the backend doesn't say the user is premium: the
/// cloud account needs a subscription. Offers to check again, the private space, or another account.
public struct PaywallView: View {
    @State private var viewModel: PaywallViewModel

    public init(session: AppSession) {
        _viewModel = State(initialValue: PaywallViewModel(session: session))
    }

    public var body: some View {
        Group {
            if viewModel.isWaitingForFirstAnswer {
                PaywallCheckingView()
            } else {
                PaywallContent(viewModel: viewModel)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .task { await viewModel.start() }
    }
}

private struct PaywallCheckingView: View {
    var body: some View {
        VStack(spacing: WrTheme.Space.s200) {
            WrBrandMark()
            WrStatusBanner("Checking your subscription…")
                .fixedSize()
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(WrTheme.Colors.bgApp.ignoresSafeArea())
        .wrV4()
        .accessibilityIdentifier("paywall.checking")
    }
}

private struct PaywallContent: View {
    let viewModel: PaywallViewModel

    var body: some View {
        WrOnboardingScreen(width: 480, footerSpacing: WrTheme.Space.s300) {
            VStack(alignment: .leading, spacing: WrTheme.Space.s300) {
                VStack(alignment: .leading, spacing: WrTheme.Space.s200) {
                    WrBrandMark()
                        .padding(.bottom, WrTheme.Space.s50)
                    PaywallHeader(monthlyPrice: viewModel.monthlyPrice)
                }

                WrDivider()

                PaywallBenefits()

                PaywallMessages(viewModel: viewModel)
            }
        } footer: {
            WrPrimaryButton("I've subscribed – check again", isLoading: viewModel.isChecking) {
                Task { await viewModel.check() }
            }
            .disabled(viewModel.isChecking || viewModel.isLeaving)
            .accessibilityIdentifier("paywall.checkAgain")

            WrButton("Sign out", kind: .ghost, size: .large, fillsWidth: true, isLoading: viewModel.isLeaving) {
                Task { await viewModel.signOut() }
            }
            .disabled(viewModel.isLeaving)
            .accessibilityIdentifier("paywall.signOut")
        }
        .animation(.default, value: viewModel.errorMessage)
        .animation(.default, value: viewModel.stillNotPremium)
    }
}

private struct PaywallHeader: View {
    let monthlyPrice: String?

    var body: some View {
        VStack(alignment: .leading, spacing: WrTheme.Space.s150) {
            WrTitleBlock(
                eyebrow: "Open space",
                title: "Subscribe to use your cloud account",
                subtitle: "Your account is ready. Subscribe to get everything the Writeopia cloud offers:",
                eyebrowColor: WrTheme.Colors.accent
            )

            if let monthlyPrice {
                Text("\(monthlyPrice) per month")
                    .wrTextStyle(.headingMedium)
                    .foregroundStyle(WrTheme.Colors.accent)
                    .accessibilityIdentifier("paywall.price")
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// What the subscription brings: the reasons to subscribe.
private struct PaywallBenefits: View {
    var body: some View {
        VStack(alignment: .leading, spacing: WrTheme.Space.s200) {
            PaywallBenefit(
                systemImage: "arrow.triangle.2.circlepath",
                title: "Sync across all platforms",
                detail: "Write on your computer and keep going on your phone, tablet or the web. Your documents are always up to date, everywhere."
            )
            PaywallBenefit(
                systemImage: "sparkles",
                title: "Cloud AI",
                detail: "Writing suggestions, commands on your text, summaries and header pictures, with nothing to install."
            )
            PaywallBenefit(
                systemImage: "person.2",
                title: "Work as a team",
                detail: "Share workspaces and write together with your team."
            )
            PaywallBenefit(
                systemImage: "lock.icloud",
                title: "Safe in the cloud",
                detail: "Your documents are backed up, so nothing is lost with a device."
            )
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityIdentifier("paywall.benefits")
    }
}

private struct PaywallBenefit: View {
    let systemImage: String
    let title: LocalizedStringKey
    let detail: LocalizedStringKey

    var body: some View {
        HStack(alignment: .top, spacing: WrTheme.Space.s150) {
            Image(systemName: systemImage)
                .font(.system(size: 14, weight: .medium))
                .foregroundStyle(WrTheme.Colors.accent)
                .frame(width: 32, height: 32)
                .background(WrTheme.Colors.accentSubtle, in: RoundedRectangle(cornerRadius: WrTheme.Radius.md))
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: WrTheme.Space.s50) {
                Text(title)
                    .wrTextStyle(.labelLarge)
                    .foregroundStyle(WrTheme.Colors.textPrimary)
                Text(detail)
                    .wrTextStyle(.bodySmall)
                    .foregroundStyle(WrTheme.Colors.textSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .accessibilityElement(children: .combine)
    }
}

/// The error of the last check with a retry, or that the account still isn't premium.
private struct PaywallMessages: View {
    let viewModel: PaywallViewModel

    var body: some View {
        if let errorMessage = viewModel.errorMessage {
            VStack(alignment: .leading, spacing: WrTheme.Space.s100) {
                Text("We couldn't check your subscription.")
                    .wrTextStyle(.labelMedium)
                    .foregroundStyle(WrTheme.Colors.danger)
                WrErrorText(errorMessage)
                AuthLinkButton("Try again") {
                    Task { await viewModel.check() }
                }
                .disabled(viewModel.isChecking)
            }
            .padding(WrTheme.Space.s200)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(WrTheme.Colors.dangerSubtle, in: RoundedRectangle(cornerRadius: WrTheme.Radius.lg))
            .accessibilityIdentifier("paywall.error")
        } else if viewModel.stillNotPremium {
            Label("This account doesn't have a subscription yet.", systemImage: "info.circle")
                .wrTextStyle(.bodySmall)
                .foregroundStyle(WrTheme.Colors.textSecondary)
                .padding(WrTheme.Space.s200)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(WrTheme.Colors.infoSubtle, in: RoundedRectangle(cornerRadius: WrTheme.Radius.lg))
                .accessibilityIdentifier("paywall.stillFree")
        }
    }
}
