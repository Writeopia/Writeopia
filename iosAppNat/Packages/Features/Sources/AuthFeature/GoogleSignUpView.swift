import Observation
import SwiftUI
import WrData
import WrDesign
import WrNetwork
import WrSession

/// The first sign-in of a Google account: the username of the new account (Google's suggestion
/// to start with) and the agreement to the Terms and the Privacy Policy.
@Observable
final class GoogleSignUpViewModel: Identifiable {
    let signUp: GoogleSignUp
    var username: String
    var termsAccepted = false
    var legalDocument: LegalDocumentRoute?
    private(set) var isLoading = false
    private(set) var errorMessage: String?
    private(set) var usernameTaken = false

    private let session: AppSession

    init(signUp: GoogleSignUp, session: AppSession) {
        self.signUp = signUp
        self.session = session
        username = signUp.suggestedUsername
    }

    var id: String { signUp.idToken }

    var usernameHint: String? {
        if usernameTaken {
            return String(localized: "This username is already taken.")
        }
        guard !username.isEmpty, !FieldValidator.isValidUsername(username) else { return nil }
        return String(localized: "3 to 30 letters, numbers, - or _")
    }

    var canCreate: Bool {
        FieldValidator.isValidUsername(trimmedUsername) && termsAccepted && !usernameTaken && !isLoading
    }

    private var trimmedUsername: String { username.trimmingCharacters(in: .whitespaces) }

    func usernameChanged() {
        usernameTaken = false
    }

    func loadLegalDocument(_ type: String) async throws -> LegalDocument {
        try await session.authAPI.legalDocument(type)
    }

    /// Creates the account with the chosen username and the Terms as served now. True once signed in.
    func create() async -> Bool {
        guard canCreate else { return false }

        isLoading = true
        errorMessage = nil
        defer { isLoading = false }

        do {
            // The version of the texts the user agreed to is the one served right now: the
            // backend refuses an older one.
            let legal = try await session.authAPI.legalDocument(LegalDocumentRoute.terms.type)

            let result = try await session.authAPI.loginWithGoogle(
                idToken: signUp.idToken,
                username: trimmedUsername,
                acceptedLegalVersion: legal.version
            )

            switch result {
            case .loggedIn(let user):
                await session.loggedIn(user)
                return true
            case .signUpRequired:
                // Sent with a username, the backend makes the account or says why not.
                errorMessage = AuthError.googleSignInFailed.userMessage
            }
        } catch AuthError.usernameTaken {
            usernameTaken = true
        } catch {
            errorMessage = error.userMessage
        }
        return false
    }
}

struct GoogleSignUpView: View {
    @Bindable var viewModel: GoogleSignUpViewModel
    let onDone: () -> Void

    @Environment(\.dismiss) private var dismiss
    @FocusState private var isFocused: Bool

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: WrTheme.Space.s200) {
                    WrBrandMark()
                        .padding(.bottom, WrTheme.Space.s50)

                    WrTitleBlock(
                        eyebrow: "Open space",
                        title: "Choose your username",
                        eyebrowColor: WrTheme.Colors.accent
                    )
                    Text("This is the first time \(viewModel.signUp.email) signs in to Writeopia. Pick a username to create your account.")
                        .wrTextStyle(.bodyMedium)
                        .foregroundStyle(WrTheme.Colors.textSecondary)
                        .fixedSize(horizontal: false, vertical: true)
                        .padding(.bottom, WrTheme.Space.s100)

                    AuthField("Username") {
                        VStack(alignment: .leading, spacing: WrTheme.Space.s50) {
                            WrTextField("Username", text: $viewModel.username, systemImage: "at", kind: .email)
                                .focused($isFocused)
                                .submitLabel(.done)
                                .onSubmit { isFocused = false }
                                .accessibilityIdentifier("googleSignUp.username")
                                .onChange(of: viewModel.username) { viewModel.usernameChanged() }
                            AuthFieldHint(text: viewModel.usernameHint)
                        }
                    }

                    TermsAgreementRow(
                        accepted: $viewModel.termsAccepted,
                        disabled: viewModel.isLoading,
                        open: { viewModel.legalDocument = $0 }
                    )

                    WrErrorText(viewModel.errorMessage)

                    // A tall sheet (iPad, Mac): the action right under the form, not across a
                    // gap at the foot of the sheet.
                    if !pinsAction {
                        createButton
                            .padding(.top, WrTheme.Space.s200)
                    }
                }
                .padding(.horizontal, WrTheme.Space.s300)
                .padding(.top, WrTheme.Space.s200)
                .frame(maxWidth: 520)
                .frame(maxWidth: .infinity)
            }
            .scrollDismissesKeyboard(.interactively)
            // The main action stays at the bottom, above the keyboard on the iPhone.
            .safeAreaInset(edge: .bottom, spacing: 0) {
                if pinsAction {
                    createButton
                        .padding(.horizontal, WrTheme.Space.s300)
                        .padding(.vertical, WrTheme.Space.s200)
                        .frame(maxWidth: 520)
                        .frame(maxWidth: .infinity)
                        .background(WrTheme.Colors.bgRaised)
                }
            }
            .background(WrTheme.Colors.bgRaised.ignoresSafeArea())
            .wrV4()
            .defaultFocus($isFocused, true)
            .animation(.default, value: viewModel.errorMessage)
            .toolbarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                        .disabled(viewModel.isLoading)
                }
            }
            .sheet(item: $viewModel.legalDocument) { route in
                LegalDocumentView(type: route.type) { type in
                    try await viewModel.loadLegalDocument(type)
                }
            }
        }
        // The sheet's own bar buttons in the v4 accent, not the app's older accent color.
        .tint(WrTheme.Colors.accent)
        .interactiveDismissDisabled(viewModel.isLoading)
        #if os(iOS)
        .presentationDetents([.large])
        #else
        .frame(minWidth: 440, minHeight: 420)
        #endif
    }

    private var createButton: some View {
        WrPrimaryButton("Create account", isLoading: viewModel.isLoading) {
            isFocused = false
            Task {
                if await viewModel.create() { onDone() }
            }
        }
        .disabled(!viewModel.canCreate)
        .accessibilityIdentifier("googleSignUp.create")
    }

    /// The iPhone: the action pinned at the bottom, above the keyboard. (The idiom, not the
    /// size class: a sheet on the iPad can report a compact width.)
    private var pinsAction: Bool {
        #if os(iOS)
        UIDevice.current.userInterfaceIdiom == .phone
        #else
        false
        #endif
    }
}
