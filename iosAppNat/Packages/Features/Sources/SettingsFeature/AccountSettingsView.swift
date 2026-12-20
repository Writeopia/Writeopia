import Observation
import SwiftUI
import WrAnalytics
import WrDesign
import WrModels
import WrNetwork
import WrSession

@Observable
final class AccountSettingsViewModel {
    private(set) var isWorking = false
    var errorMessage: String?
    var passwordChanged = false
    private(set) var subscription: SubscriptionState = .hidden

    let session: AppSession

    init(session: AppSession) {
        self.session = session
    }

    func refreshUser() async {
        guard session.isOnline, let user = try? await session.authAPI.currentUser() else { return }
        session.updateUser(user)
    }

    func logout() async {
        isWorking = true
        defer { isWorking = false }
        await session.logout()
    }

    func deleteAccount() async {
        isWorking = true
        defer { isWorking = false }

        do {
            try await session.deleteAccount()
        } catch {
            errorMessage = error.userMessage
        }
    }

    /// Reads who pays the subscription, its end day written by the backend for the device
    /// languages and time zone.
    func loadSubscription() async {
        guard session.isOnline else {
            subscription = .hidden
            return
        }
        subscription = .loading
        do {
            let read = try await session.authAPI.billingSubscription(
                languages: Self.appLanguages,
                timeZone: TimeZone.current.identifier
            )
            subscription = Self.state(of: read)
        } catch {
            subscription = .loadFailed
        }
    }

    /// Stops the renewal of the Stripe subscription; premium stays until the end of the period.
    func cancelSubscription() async {
        guard case .shown(let current) = subscription, current.canCancel, !isWorking else { return }
        isWorking = true
        defer { isWorking = false }

        do {
            let after = try await session.authAPI.cancelSubscription(
                languages: Self.appLanguages,
                timeZone: TimeZone.current.identifier
            )
            subscription = Self.state(of: after)
        } catch {
            errorMessage = String(localized: "Could not cancel the subscription. Please try again.")
        }
    }

    /// The language the app's texts are shown in (the device language the bundle matched, with its
    /// region when the device gives one), so the backend writes the end day in the same language
    /// as the text around it rather than in a first device language the app has no texts for.
    static var appLanguages: [String] {
        let preferred = Locale.preferredLanguages
        guard let app = Bundle.main.preferredLocalizations.first(where: { $0 != "Base" }) else { return preferred }
        let appLanguage = Locale(identifier: app).language.languageCode?.identifier
        let match = preferred.first { Locale(identifier: $0).language.languageCode?.identifier == appLanguage }
        return [match ?? app]
    }

    private static func state(of subscription: BillingSubscription) -> SubscriptionState {
        subscription.source == nil ? .hidden : .shown(subscription)
    }

    func changePassword(_ password: String) async -> Bool {
        isWorking = true
        defer { isWorking = false }

        do {
            try await session.authAPI.changePassword(newPassword: password)
            passwordChanged = true
            return true
        } catch {
            errorMessage = error.userMessage
            return false
        }
    }
}

struct AccountSettingsView: View {
    @State private var viewModel: AccountSettingsViewModel
    @State private var showDeleteConfirmation = false
    @State private var showChangePassword = false
    @State private var showLogoutConfirmation = false

    init(session: AppSession) {
        _viewModel = State(initialValue: AccountSettingsViewModel(session: session))
    }

    private var session: AppSession { viewModel.session }

    var body: some View {
        WrForm {
            if session.isOnline {
                onlineSections
            } else {
                offlineSections
            }
        }
        .navigationTitle("Account")
        .disabled(viewModel.isWorking)
        .overlay {
            if viewModel.isWorking {
                ProgressView()
                    .controlSize(.large)
                    .padding(24)
                    .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 16))
            }
        }
        .task {
            await viewModel.refreshUser()
            await viewModel.loadSubscription()
        }
        .sheet(isPresented: $showDeleteConfirmation) {
            DeleteAccountSheet(email: session.user?.email ?? "") {
                showDeleteConfirmation = false
                Task { await viewModel.deleteAccount() }
            }
            .wrSheetSize(width: 440, height: 380)
        }
        .sheet(isPresented: $showChangePassword) {
            ChangePasswordSheet { password in
                Task {
                    if await viewModel.changePassword(password) {
                        showChangePassword = false
                    }
                }
            }
            .wrSheetSize(width: 440, height: 380)
        }
        .alert(
            "Something went wrong",
            isPresented: Binding(get: { viewModel.errorMessage != nil }, set: { if !$0 { viewModel.errorMessage = nil } })
        ) {
            Button("OK", role: .cancel) {}
        } message: {
            Text(viewModel.errorMessage ?? "")
        }
        .alert("Password changed", isPresented: $viewModel.passwordChanged) {
            Button("OK", role: .cancel) {}
        }
    }

    @ViewBuilder
    private var onlineSections: some View {
        Section("Signed in as") {
            LabeledContent("Name", value: session.user?.name ?? "—")
            LabeledContent("Email", value: session.user?.email ?? "—")
            LabeledContent("Plan") {
                PlanBadge(user: session.user)
            }
            .accessibilityIdentifier("account.plan")
        }

        SubscriptionSection(
            state: viewModel.subscription,
            retry: { Task { await viewModel.loadSubscription() } },
            cancel: { Task { await viewModel.cancelSubscription() } }
        )

        Section {
            LabeledContent("Workspace", value: session.workspace?.name ?? "—")
            WrSheetRow("Change workspace", systemImage: "arrow.left.arrow.right") {
                session.changeWorkspace()
            }
            WrSheetRow("Switch space", systemImage: "rectangle.2.swap") {
                session.switchSpace()
            }
            .accessibilityIdentifier("account.switchSpace")
        }

        Section {
            Toggle("Share usage data", isOn: Binding(
                get: { session.trackingConsent.isGranted },
                set: { session.trackingConsent.decide($0) }
            ))
            .accessibilityIdentifier("account.shareUsageData")
        } footer: {
            Text("Can Writeopia record how you use the app? These are usage events, such as creating a document or a folder or using an AI command, never what you write. They are sent to PostHog (servers in the EU), and only from the online space. You can change this at any time in the settings.")
        }

        Section {
            WrSheetRow("Change password", systemImage: "key") {
                showChangePassword = true
            }
            WrSheetRow("Sign out", systemImage: "rectangle.portrait.and.arrow.right") {
                showLogoutConfirmation = true
            }
            .confirmationDialog("Sign out of Writeopia?", isPresented: $showLogoutConfirmation, titleVisibility: .visible) {
                Button("Sign out", role: .destructive) {
                    Task { await viewModel.logout() }
                }
            }
        }

        Section {
            WrSheetRow("Delete account", systemImage: "trash", tint: .red) {
                showDeleteConfirmation = true
            }
        } header: {
            Text("Danger zone")
        } footer: {
            Text("All your documents in the open space will be deleted.")
        }
    }

    @ViewBuilder
    private var offlineSections: some View {
        Section {
            VStack(alignment: .leading, spacing: 6) {
                Label("You are offline", systemImage: "lock.shield")
                    .font(.headline)
                Text("You're using the private space. Your notes are stored only on this device.")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
            }
            .padding(.vertical, 4)
        }

        Section {
            WrSheetRow("Sign in", systemImage: "person.crop.circle.badge.checkmark", tint: WrColors.accent) {
                session.signIn()
            }
            .accessibilityIdentifier("account.signIn")

            WrSheetRow("Switch space", systemImage: "rectangle.2.swap") {
                session.switchSpace()
            }
            .accessibilityIdentifier("account.switchSpace")
        }
    }
}

private struct DeleteAccountSheet: View {
    let email: String
    let onConfirm: () -> Void
    @State private var typedEmail = ""
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            WrForm {
                Section {
                    Text("This can't be undone. Your account and all your notes in the open space will be deleted.")
                        .font(.callout.weight(.semibold))
                }
                Section {
                    TextField("Email", text: $typedEmail)
                        #if os(iOS)
                        .textInputAutocapitalization(.never)
                        .keyboardType(.emailAddress)
                        #endif
                        .autocorrectionDisabled()
                } footer: {
                    Text("Type \(email) to confirm.")
                }
                Section {
                    Button("Delete my account", role: .destructive, action: onConfirm)
                        .disabled(typedEmail.trimmingCharacters(in: .whitespaces).caseInsensitiveCompare(email) != .orderedSame)
                }
            }
            .navigationTitle("Are you sure?")
            .toolbarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
            }
        }
        .presentationDetents([.medium, .large])
    }
}

private struct ChangePasswordSheet: View {
    let onSave: (String) -> Void
    @State private var password = ""
    @State private var repeatPassword = ""
    @Environment(\.dismiss) private var dismiss

    private var isValid: Bool {
        password.count >= 8 && password == repeatPassword
    }

    var body: some View {
        NavigationStack {
            WrForm {
                Section {
                    SecureField("New password", text: $password)
                        .textContentType(.newPassword)
                    SecureField("Repeat password", text: $repeatPassword)
                        .textContentType(.newPassword)
                } footer: {
                    if !repeatPassword.isEmpty && password != repeatPassword {
                        Text("The passwords don't match.").foregroundStyle(.red)
                    } else {
                        Text("At least 8 characters.")
                    }
                }
            }
            .navigationTitle("Change password")
            .toolbarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") { onSave(password) }
                        .disabled(!isValid)
                }
            }
        }
        .presentationDetents([.medium])
    }
}

/// Premium or free, like the tier shown in the Compose account screen.
struct PlanBadge: View {
    let user: User?

    var body: some View {
        if let plan = user?.planName {
            let isPremium = user?.isPremium == true
            Label(plan, systemImage: isPremium ? "crown.fill" : "person")
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(isPremium ? WrColors.accent : .secondary)
                .padding(.horizontal, 10)
                .padding(.vertical, 4)
                .background(
                    (isPremium ? WrColors.accent.opacity(0.15) : Color.secondary.opacity(0.12)),
                    in: Capsule()
                )
        } else {
            Text("Unknown")
                .foregroundStyle(.secondary)
        }
    }
}
