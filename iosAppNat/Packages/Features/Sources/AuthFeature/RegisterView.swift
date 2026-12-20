import Observation
import SwiftUI
import WrAnalytics
import WrData
import WrDesign
import WrNetwork
import WrSession

/// Sign-up verifies the email first. The account details are only asked for, and the account
/// only created, once the email is verified.
enum RegisterStep: Hashable {
    case email
    case code
    case details
}

/// Whether the username typed in the sign-up form can be used, as far as the app knows.
enum UsernameAvailability: Equatable {
    /// Not checked: empty, not a valid username yet, or the check failed.
    case unknown
    case checking
    case available
    case taken
}

@Observable
final class RegisterViewModel {
    var name = ""
    var username = ""
    var workspaceName = ""
    var email = ""
    var code = ""
    var password = ""
    private(set) var isLoading = false
    private(set) var errorMessage: String?
    private(set) var resendCooldown = 0
    private(set) var usernameAvailability = UsernameAvailability.unknown
    /// Whether the Terms of Service and the Privacy Policy were accepted.
    var termsAccepted = false
    /// The legal document being read, shown in a sheet.
    var legalDocument: LegalDocumentRoute?

    private let session: AppSession
    private let analytics: AnalyticsTracker
    private var cooldownTask: Task<Void, Never>?

    init(session: AppSession, analytics: AnalyticsTracker = Analytics.shared) {
        self.session = session
        self.analytics = analytics
    }

    var passwordValidation: PasswordValidation { PasswordValidator.validate(password) }

    var usernameHint: String? {
        if usernameAvailability == .taken {
            return String(localized: "This username is already taken.")
        }
        guard !username.isEmpty, !FieldValidator.isValidUsername(username) else { return nil }
        return String(localized: "3 to 30 letters, numbers, - or _")
    }

    /// Asks the backend whether the username is free, once the user stops typing for a moment.
    /// Run from `.task(id:)`, so a newer keystroke cancels it. A failed check leaves it unknown:
    /// registering still catches a taken username.
    func checkUsernameAvailability() async {
        let candidate = username

        guard FieldValidator.isValidUsername(candidate) else {
            usernameAvailability = .unknown
            return
        }

        usernameAvailability = .checking
        try? await Task.sleep(for: .milliseconds(400))
        if Task.isCancelled { return }

        do {
            let available = try await session.authAPI.isUsernameAvailable(candidate)
            if Task.isCancelled || candidate != username { return }
            usernameAvailability = available ? .available : .taken
        } catch {
            if candidate == username { usernameAvailability = .unknown }
        }
    }

    var workspaceHint: String? {
        guard !workspaceName.isEmpty, !FieldValidator.isValidWorkspaceName(workspaceName) else { return nil }
        return String(localized: "Between 3 and 30 characters")
    }

    var canSendCode: Bool { FieldValidator.isValidEmail(normalizedEmail) && !isLoading }
    var canVerifyCode: Bool { code.count == 6 && !isLoading }

    var canRegister: Bool {
        !name.trimmingCharacters(in: .whitespaces).isEmpty &&
            FieldValidator.isValidUsername(username) &&
            usernameAvailability != .taken &&
            usernameAvailability != .checking &&
            FieldValidator.isValidWorkspaceName(workspaceName) &&
            passwordValidation.isValid &&
            termsAccepted &&
            !isLoading
    }

    var normalizedEmail: String {
        email.trimmingCharacters(in: .whitespaces).lowercased()
    }

    func loadLegalDocument(_ type: String) async throws -> LegalDocument {
        try await session.authAPI.legalDocument(type)
    }

    /// Step 1: emails a verification code.
    func sendCode() async -> Bool {
        guard canSendCode else { return false }

        return await run {
            try await self.session.authAPI.sendRegisterCode(email: self.normalizedEmail)
            self.startCooldown()
        }
    }

    func resendCode() async {
        guard resendCooldown == 0 else { return }
        _ = await sendCode()
    }

    /// Step 2: checks the code before the account details are asked for.
    func verifyCode() async -> Bool {
        guard canVerifyCode else { return false }

        return await run {
            try await self.session.authAPI.verifyRegisterCode(email: self.normalizedEmail, code: self.code)
        }
    }

    /// Step 3: creates the account for the verified email.
    func register() async {
        guard canRegister else { return }

        _ = await run {
            // The version of the texts the user agreed to is the one served right now: the
            // backend refuses an older one.
            let legal = try await self.session.authAPI.legalDocument(LegalDocumentRoute.terms.type)

            // The box could not be cleared by the user while this ran, but check it anyway.
            guard self.termsAccepted else { return }

            let result = try await self.session.authAPI.register(
                name: self.name.trimmingCharacters(in: .whitespaces),
                email: self.normalizedEmail,
                username: self.username,
                workspaceName: self.workspaceName.trimmingCharacters(in: .whitespaces),
                password: self.password,
                verificationCode: self.code,
                acceptedLegalVersion: legal.version
            )

            switch result {
            case .loggedIn(let user):
                await self.session.loggedIn(user)
                self.analytics.capture("user_signed_up")
            case .emailNotConfirmed(let user):
                self.session.needsEmailConfirmation(email: user.email)
            }
        }
    }

    private func run(_ operation: () async throws -> Void) async -> Bool {
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }

        do {
            try await operation()
            return true
        } catch let error as AuthError {
            errorMessage = error.userMessage
        } catch {
            errorMessage = error.userMessage
        }
        return false
    }

    private func startCooldown() {
        cooldownTask?.cancel()
        resendCooldown = 30
        cooldownTask = Task { [weak self] in
            while let self, self.resendCooldown > 0 {
                try? await Task.sleep(for: .seconds(1))
                if Task.isCancelled { return }
                self.resendCooldown -= 1
            }
        }
    }
}

struct RegisterEmailView: View {
    @Bindable var viewModel: RegisterViewModel
    let onCodeSent: () -> Void
    @FocusState private var isFocused: Bool

    var body: some View {
        AuthStepScreen(
            title: "Create your account",
            subtitle: Text("First, verify your email. We'll send you a code.")
        ) {
            AuthField("Email") {
                WrTextField("Email", text: $viewModel.email, systemImage: "envelope", kind: .email)
                    .focused($isFocused)
                    .submitLabel(.send)
                    .onSubmit(sendCode)
                    .accessibilityIdentifier("register.email")
            }

            WrErrorText(viewModel.errorMessage)
        } footer: {
            WrPrimaryButton("Send code", isLoading: viewModel.isLoading, action: sendCode)
                .disabled(!viewModel.canSendCode)
                .accessibilityIdentifier("register.sendCode")
        }
        .defaultFocus($isFocused, true)
        .animation(.default, value: viewModel.errorMessage)
    }

    private func sendCode() {
        guard viewModel.canSendCode else { return }
        Task {
            if await viewModel.sendCode() {
                onCodeSent()
            }
        }
    }
}

struct RegisterCodeView: View {
    @Bindable var viewModel: RegisterViewModel
    let onCodeVerified: () -> Void
    @FocusState private var isFocused: Bool

    var body: some View {
        AuthStepScreen(
            title: "Verify your email",
            subtitle: Text("If \(viewModel.normalizedEmail) can be used to register, we sent a code to it.")
        ) {
            AuthField("Code") {
                WrTextField("Code", text: $viewModel.code, systemImage: "number", kind: .code)
                    .focused($isFocused)
                    .submitLabel(.continue)
                    .onSubmit(verify)
                    .accessibilityIdentifier("register.code")
            } trailing: {
                ResendButton(cooldown: viewModel.resendCooldown) {
                    Task { await viewModel.resendCode() }
                }
            }

            WrErrorText(viewModel.errorMessage)
        } footer: {
            WrPrimaryButton("Verify code", isLoading: viewModel.isLoading, action: verify)
                .disabled(!viewModel.canVerifyCode)
                .accessibilityIdentifier("register.verifyCode")
        }
        .defaultFocus($isFocused, true)
        .animation(.default, value: viewModel.errorMessage)
    }

    private func verify() {
        guard viewModel.canVerifyCode else { return }
        Task {
            if await viewModel.verifyCode() {
                onCodeVerified()
            }
        }
    }
}

struct RegisterView: View {
    @Bindable var viewModel: RegisterViewModel
    @FocusState private var focusedField: Field?

    private enum Field: Hashable {
        case name
        case username
        case workspace
        case password
    }

    var body: some View {
        AuthStepScreen(
            title: "Create your account",
            subtitle: Text("Your account for \(viewModel.normalizedEmail) comes with a team workspace you can invite people to.")
        ) {
            AuthField("Name") {
                WrTextField("Name", text: $viewModel.name, systemImage: "person", kind: .name)
                    .focused($focusedField, equals: .name)
                    .submitLabel(.next)
                    .onSubmit { focusedField = .username }
                    .accessibilityIdentifier("register.name")
            }

            AuthField("Username") {
                VStack(alignment: .leading, spacing: WrTheme.Space.s50) {
                    WrTextField("Username", text: $viewModel.username, systemImage: "at", kind: .email)
                        .focused($focusedField, equals: .username)
                        .submitLabel(.next)
                        .onSubmit { focusedField = .workspace }
                        .accessibilityIdentifier("register.username")
                        .overlay(alignment: .trailing) {
                            if viewModel.usernameAvailability == .checking {
                                WrSpinner()
                                    .padding(.trailing, WrTheme.Space.s150)
                            }
                        }
                        .task(id: viewModel.username) {
                            await viewModel.checkUsernameAvailability()
                        }
                    AuthFieldHint(text: viewModel.usernameHint)
                }
            }

            AuthField("Team workspace name") {
                VStack(alignment: .leading, spacing: WrTheme.Space.s50) {
                    WrTextField("Team workspace name", text: $viewModel.workspaceName, systemImage: "person.3")
                        .focused($focusedField, equals: .workspace)
                        .submitLabel(.next)
                        .onSubmit { focusedField = .password }
                        .accessibilityIdentifier("register.workspace")
                    AuthFieldHint(text: viewModel.workspaceHint)
                }
            }

            AuthField("Password") {
                VStack(alignment: .leading, spacing: WrTheme.Space.s100) {
                    WrTextField("Password", text: $viewModel.password, systemImage: "lock", kind: .newPassword)
                        .focused($focusedField, equals: .password)
                        .submitLabel(.done)
                        .onSubmit { focusedField = nil }
                        .accessibilityIdentifier("register.password")
                    PasswordStrengthView(validation: viewModel.passwordValidation)
                }
            }

            TermsAgreementRow(
                accepted: $viewModel.termsAccepted,
                disabled: viewModel.isLoading,
                open: { viewModel.legalDocument = $0 }
            )

            WrErrorText(viewModel.errorMessage)
        } footer: {
            WrPrimaryButton("Create account", isLoading: viewModel.isLoading) {
                focusedField = nil
                Task { await viewModel.register() }
            }
            .disabled(!viewModel.canRegister)
            .accessibilityIdentifier("register.submit")
        }
        .defaultFocus($focusedField, .name)
        .animation(.default, value: viewModel.errorMessage)
        .sheet(item: $viewModel.legalDocument) { route in
            LegalDocumentView(type: route.type) { type in
                try await viewModel.loadLegalDocument(type)
            }
        }
    }
}

/// "I agree to the Terms of Service and the Privacy Policy", both names opening the document.
struct TermsAgreementRow: View {
    @Binding var accepted: Bool
    let disabled: Bool
    let open: (LegalDocumentRoute) -> Void

    var body: some View {
        #if os(iOS)
        // iOS has no checkbox: the system's control for an on/off choice is the switch
        // (premise 6). Its label keeps the links to the two documents.
        Toggle(isOn: $accepted) {
            agreementText
        }
        .tint(WrTheme.Colors.accent)
        .disabled(disabled)
        .accessibilityIdentifier("register.terms")
        .padding(.top, WrTheme.Space.s50)
        #else
        HStack(alignment: .top, spacing: WrTheme.Space.s150) {
            Button {
                accepted.toggle()
            } label: {
                checkbox
                    // A 44 pt tap target around the 18 pt box.
                    .frame(width: 44, height: 44)
                    .contentShape(Rectangle())
                    .padding(-13)
            }
            .buttonStyle(.plain)
            .disabled(disabled)
            .accessibilityLabel("Accept the Terms of Service and the Privacy Policy")
            .accessibilityValue(accepted ? "On" : "Off")
            .accessibilityAddTraits(.isToggle)
            .accessibilityIdentifier("register.terms")

            agreementText
        }
        .padding(.top, WrTheme.Space.s50)
        #endif
    }

    /// The links are markdown inside the translated string, so each language orders the
    /// words as it needs. Tapping one is caught here and opens the sheet.
    private var agreementText: some View {
        Text("I agree to the [Terms of Service](writeopia://legal/terms) and the [Privacy Policy](writeopia://legal/privacy)")
            .wrTextStyle(.bodySmall)
            .foregroundStyle(WrTheme.Colors.textSecondary)
            .tint(WrTheme.Colors.textLink)
            .frame(maxWidth: .infinity, alignment: .leading)
            .environment(\.openURL, OpenURLAction { url in
                guard url.scheme == "writeopia", url.host == "legal",
                      let route = LegalDocumentRoute(type: url.lastPathComponent) else {
                    return .systemAction
                }
                open(route)
                return .handled
            })
    }

    #if os(macOS)
    private var checkbox: some View {
        RoundedRectangle(cornerRadius: WrTheme.Radius.sm)
            .fill(accepted ? WrTheme.Colors.accent : WrTheme.Colors.bgRaised)
            .overlay {
                RoundedRectangle(cornerRadius: WrTheme.Radius.sm)
                    .strokeBorder(accepted ? WrTheme.Colors.accent : WrTheme.Colors.borderStrong)
            }
            .overlay {
                if accepted {
                    Image(systemName: "checkmark")
                        .font(.system(size: 11, weight: .bold))
                        .foregroundStyle(WrTheme.Colors.textOnAccent)
                }
            }
            .frame(width: 18, height: 18)
            .animation(.easeOut(duration: 0.12), value: accepted)
    }
    #endif
}

struct PasswordStrengthView: View {
    let validation: PasswordValidation

    var body: some View {
        VStack(alignment: .leading, spacing: WrTheme.Space.s100) {
            HStack(spacing: WrTheme.Space.s50) {
                ForEach(1...3, id: \.self) { index in
                    Capsule()
                        .fill(index <= validation.strength.rawValue ? color : WrTheme.Colors.borderSubtle)
                        .frame(height: 4)
                }
            }

            requirement("At least \(PasswordValidator.minLength) characters", met: validation.hasMinLength)
            requirement("One special character", met: validation.hasSpecialChar)
        }
        .animation(.easeInOut, value: validation)
    }

    private var color: Color {
        switch validation.strength {
        case .none, .weak: WrTheme.Colors.danger
        case .medium: WrTheme.Colors.warning
        case .strong: WrTheme.Colors.success
        }
    }

    private func requirement(_ text: LocalizedStringKey, met: Bool) -> some View {
        Label {
            Text(text)
        } icon: {
            Image(systemName: met ? "checkmark.circle.fill" : "circle")
                .foregroundStyle(met ? WrTheme.Colors.success : WrTheme.Colors.iconTertiary)
        }
        .wrTextStyle(.bodySmall)
        .foregroundStyle(met ? WrTheme.Colors.textPrimary : WrTheme.Colors.textTertiary)
    }
}
