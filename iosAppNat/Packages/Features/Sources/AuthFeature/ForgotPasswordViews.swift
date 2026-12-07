import Observation
import SwiftUI
import WrData
import WrDesign
import WrNetwork

@Observable
final class ForgotPasswordViewModel {
    var email = ""
    var code = ""
    var password = ""
    var repeatPassword = ""
    private(set) var isLoading = false
    private(set) var errorMessage: String?
    private(set) var resendCooldown = 0
    private(set) var didResetPassword = false

    private let authAPI: AuthAPI
    private var cooldownTask: Task<Void, Never>?

    init(authAPI: AuthAPI) {
        self.authAPI = authAPI
    }

    var canSendCode: Bool { FieldValidator.isValidEmail(email) && !isLoading }
    var canVerifyCode: Bool { code.count >= 4 && !isLoading }
    var passwordValidation: PasswordValidation { PasswordValidator.validate(password) }
    var passwordsMatch: Bool { password == repeatPassword }
    var canResetPassword: Bool {
        passwordValidation.isValid && passwordsMatch && !isLoading
    }

    func sendCode() async -> Bool {
        await run {
            try await self.authAPI.requestPasswordReset(email: self.email.trimmingCharacters(in: .whitespaces))
            self.startCooldown()
        }
    }

    func resendCode() async {
        guard resendCooldown == 0 else { return }
        _ = await sendCode()
    }

    func verifyCode() async -> Bool {
        await run {
            try await self.authAPI.verifyResetCode(email: self.normalizedEmail, code: self.code)
        }
    }

    func resetPassword() async -> Bool {
        await run {
            try await self.authAPI.resetPassword(email: self.normalizedEmail, code: self.code, newPassword: self.password)
            self.didResetPassword = true
        }
    }

    private var normalizedEmail: String {
        email.trimmingCharacters(in: .whitespaces).lowercased()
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
        resendCooldown = 60
        cooldownTask = Task { [weak self] in
            while let self, self.resendCooldown > 0 {
                try? await Task.sleep(for: .seconds(1))
                if Task.isCancelled { return }
                self.resendCooldown -= 1
            }
        }
    }
}

struct ForgotPasswordEmailView: View {
    @Bindable var viewModel: ForgotPasswordViewModel
    let onCodeSent: () -> Void
    @FocusState private var isFocused: Bool

    var body: some View {
        AuthStepScreen(
            title: "Reset your password",
            subtitle: Text("Enter the email of your account and we'll send you a code.")
        ) {
            AuthField("Email") {
                WrTextField("Email", text: $viewModel.email, systemImage: "envelope", kind: .email)
                    .focused($isFocused)
                    .submitLabel(.send)
                    .onSubmit(sendCode)
                    .accessibilityIdentifier("forgot.email")
            }

            WrErrorText(viewModel.errorMessage)
        } footer: {
            WrPrimaryButton("Send code", isLoading: viewModel.isLoading, action: sendCode)
                .disabled(!viewModel.canSendCode)
                .accessibilityIdentifier("forgot.sendCode")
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

struct ForgotPasswordCodeView: View {
    @Bindable var viewModel: ForgotPasswordViewModel
    let onCodeVerified: () -> Void
    @FocusState private var isFocused: Bool

    var body: some View {
        AuthStepScreen(
            title: "Check your inbox",
            subtitle: Text("If \(viewModel.email) has an account, we sent a code to it.")
        ) {
            AuthField("Code") {
                WrTextField("Code", text: $viewModel.code, systemImage: "number", kind: .code)
                    .focused($isFocused)
                    .submitLabel(.continue)
                    .onSubmit(verify)
                    .accessibilityIdentifier("forgot.code")
            } trailing: {
                ResendButton(cooldown: viewModel.resendCooldown) {
                    Task { await viewModel.resendCode() }
                }
            }

            WrErrorText(viewModel.errorMessage)
        } footer: {
            WrPrimaryButton("Verify code", isLoading: viewModel.isLoading, action: verify)
                .disabled(!viewModel.canVerifyCode)
                .accessibilityIdentifier("forgot.verifyCode")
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

struct ForgotPasswordNewPasswordView: View {
    @Bindable var viewModel: ForgotPasswordViewModel
    let onFinished: () -> Void
    @FocusState private var focusedField: Field?

    private enum Field {
        case password
        case repeatPassword
    }

    var body: some View {
        // Once changed, the screen says so in its own title and the only way on is signing in.
        AuthStepScreen(
            title: viewModel.didResetPassword ? "Password changed" : "Choose a new password",
            subtitle: viewModel.didResetPassword
                ? Text("You can now sign in with your new password.")
                : Text("For \(viewModel.email)."),
            hasBack: !viewModel.didResetPassword
        ) {
            if viewModel.didResetPassword {
                done
            } else {
                AuthField("New password") {
                    WrTextField("New password", text: $viewModel.password, systemImage: "lock", kind: .newPassword)
                        .focused($focusedField, equals: .password)
                        .submitLabel(.next)
                        .onSubmit { focusedField = .repeatPassword }
                        .accessibilityIdentifier("forgot.password")
                }
                PasswordStrengthView(validation: viewModel.passwordValidation)

                AuthField("Repeat password") {
                    WrTextField("Repeat password", text: $viewModel.repeatPassword, systemImage: "lock.rotation", kind: .newPassword)
                        .focused($focusedField, equals: .repeatPassword)
                        .submitLabel(.done)
                        .onSubmit(reset)
                        .accessibilityIdentifier("forgot.repeatPassword")
                }

                if !viewModel.repeatPassword.isEmpty && !viewModel.passwordsMatch {
                    WrErrorText(String(localized: "The passwords don't match."))
                }

                WrErrorText(viewModel.errorMessage)
            }
        } footer: {
            if viewModel.didResetPassword {
                WrPrimaryButton("Sign in", action: onFinished)
                    .accessibilityIdentifier("forgot.signIn")
            } else {
                WrPrimaryButton("Reset password", isLoading: viewModel.isLoading, action: reset)
                    .disabled(!viewModel.canResetPassword)
                    .accessibilityIdentifier("forgot.reset")
            }
        }
        .defaultFocus($focusedField, .password)
        .animation(.default, value: viewModel.errorMessage)
        .animation(.default, value: viewModel.didResetPassword)
    }

    /// "Password changed", in place of the form: the title and subtitle say it, this only
    /// marks it done. The way out is signing in again.
    private var done: some View {
        Image(systemName: "checkmark.circle.fill")
            .font(.system(size: 44))
            .foregroundStyle(WrTheme.Colors.success)
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityLabel(Text("Password changed"))
            .accessibilityIdentifier("forgot.done")
    }

    private func reset() {
        guard viewModel.canResetPassword else { return }
        focusedField = nil
        Task { _ = await viewModel.resetPassword() }
    }
}

/// "Resend code", counting down after each send.
struct ResendButton: View {
    let cooldown: Int
    let action: () -> Void

    var body: some View {
        // While counting down it is plain text, not a disabled button: the system dimmed the
        // disabled one below 4.5:1 (D12). textSecondary is 8.5:1 on bg/raised in light, 10.2:1 in
        // dark.
        Group {
            if cooldown > 0 {
                Text("Resend code in \(cooldown)s")
                    .wrTextStyle(.labelSmall)
                    .foregroundStyle(WrTheme.Colors.textSecondary)
                    .accessibilityAddTraits(.updatesFrequently)
            } else {
                AuthLinkButton("Resend code", action: action)
            }
        }
        .monospacedDigit()
        .accessibilityIdentifier("auth.resend")
    }
}
