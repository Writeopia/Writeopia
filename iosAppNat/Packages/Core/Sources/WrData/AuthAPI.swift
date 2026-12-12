import Foundation
import WrModels
import WrNetwork
import WrStorage

public struct AuthResponse: Decodable, Sendable {
    public let accessToken: String?
    public let refreshToken: String?
    public let writeopiaUser: User
    public let enabled: Bool

    enum CodingKeys: String, CodingKey {
        case accessToken, refreshToken, writeopiaUser, enabled
    }

    public init(accessToken: String?, refreshToken: String?, writeopiaUser: User, enabled: Bool) {
        self.accessToken = accessToken
        self.refreshToken = refreshToken
        self.writeopiaUser = writeopiaUser
        self.enabled = enabled
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        accessToken = try container.decodeIfPresent(String.self, forKey: .accessToken)
        refreshToken = try container.decodeIfPresent(String.self, forKey: .refreshToken)
        writeopiaUser = try container.decode(User.self, forKey: .writeopiaUser)
        enabled = try container.decodeIfPresent(Bool.self, forKey: .enabled) ?? true
    }
}

public struct RegisterResponse: Decodable, Sendable {
    public let writeopiaUser: User
    public let emailConfirmationRequired: Bool
    /// Present when the account was created for an already verified email, so it is signed in.
    public let accessToken: String?
    public let refreshToken: String?
}

/// The Terms of Service or the Privacy Policy, as served by the public, CDN-cached legal endpoint.
public struct LegalDocument: Decodable, Equatable, Sendable {
    /// `terms` or `privacy`.
    public let type: String
    /// Changes whenever users must accept the text again. Sent back when registering.
    public let version: String
    public let effectiveDate: String
    public let title: String
    public let sections: [LegalSection]

    public init(type: String, version: String, effectiveDate: String, title: String, sections: [LegalSection]) {
        self.type = type
        self.version = version
        self.effectiveDate = effectiveDate
        self.title = title
        self.sections = sections
    }
}

public struct LegalSection: Decodable, Equatable, Sendable {
    public let heading: String
    /// Plain text. Paragraphs are separated by a blank line; a line starting with `- ` is a bullet.
    public let body: String

    public init(heading: String, body: String) {
        self.heading = heading
        self.body = body
    }
}

struct StatusResponse: Decodable {
    let success: Bool
    let message: String?
}

public enum LoginResult: Equatable, Sendable {
    case loggedIn(User)
    /// The account exists but the email was never confirmed.
    case emailNotConfirmed(User)
}

/// The first sign-in of a Google account with no Writeopia account: the account is made once the
/// user picks a username and agrees to the Terms. `idToken` is sent back with them; it expires
/// within the hour.
public struct GoogleSignUp: Decodable, Equatable, Sendable {
    public let idToken: String
    public let email: String
    public let name: String
    public let suggestedUsername: String

    public init(idToken: String, email: String, name: String, suggestedUsername: String) {
        self.idToken = idToken
        self.email = email
        self.name = name
        self.suggestedUsername = suggestedUsername
    }
}

public enum GoogleLoginResult: Equatable, Sendable {
    case loggedIn(User)
    /// No Writeopia account for this Google account yet.
    case signUpRequired(GoogleSignUp)
}

public enum AuthError: Error, Equatable {
    case invalidCredentials
    case accountDeletionPending
    case invalidCode
    case usernameTaken
    case googleSignInFailed
    case server(String)

    public var userMessage: String {
        switch self {
        case .invalidCredentials: String(localized: "Wrong email or password.")
        case .accountDeletionPending: String(localized: "This account is being deleted.")
        case .invalidCode: String(localized: "The code is invalid or has expired.")
        case .usernameTaken: String(localized: "This username is already taken.")
        case .googleSignInFailed: String(localized: "Could not sign in with Google. Please try again.")
        case .server(let message): message
        }
    }
}

/// Calls to the Writeopia auth service.
public final class AuthAPI {
    private let client: APIClient
    private let tokenStore: TokenStore

    public init(client: APIClient, tokenStore: TokenStore) {
        self.client = client
        self.tokenStore = tokenStore
    }

    public func login(email: String, password: String) async throws -> LoginResult {
        struct Body: Encodable {
            let identifier: String
            let password: String
        }

        do {
            let response: AuthResponse = try await client.send(
                .post,
                "api/auth/login",
                body: Body(identifier: email.trimmingCharacters(in: .whitespaces), password: password),
                authenticated: false
            )
            return try handle(response)
        } catch APIError.unauthorized {
            throw AuthError.invalidCredentials
        } catch APIError.forbidden {
            throw AuthError.accountDeletionPending
        }
    }

    /// Signs in with a Google ID token, which the backend verifies with Google. A Google account
    /// with no Writeopia account answers `.signUpRequired`; sent again with the token it carries,
    /// a `username` and the legal version, it creates the account (`AuthError.usernameTaken` when
    /// that name is taken).
    public func loginWithGoogle(
        idToken: String,
        username: String? = nil,
        acceptedLegalVersion: String? = nil
    ) async throws -> GoogleLoginResult {
        struct Body: Encodable {
            let idToken: String
            let username: String?
            let acceptedLegalVersion: String?
        }

        let (data, status) = try await client.sendReturningStatus(
            .post,
            "api/auth/login/google",
            body: Body(idToken: idToken, username: username, acceptedLegalVersion: acceptedLegalVersion)
        )

        switch status {
        case 200..<300:
            let response = try Self.decode(AuthResponse.self, data)
            switch try handle(response) {
            case .loggedIn(let user):
                return .loggedIn(user)
            case .emailNotConfirmed:
                // Google accounts are made active; a disabled one can't be signed in this way.
                throw AuthError.googleSignInFailed
            }
        case 403:
            throw AuthError.accountDeletionPending
        case 422:
            return .signUpRequired(try Self.decode(GoogleSignUp.self, data))
        case 409 where username != nil:
            throw AuthError.usernameTaken
        default:
            throw AuthError.googleSignInFailed
        }
    }

    private static func decode<T: Decodable>(_ type: T.Type, _ data: Data) throws -> T {
        do {
            return try APIClient.decoder.decode(type, from: data)
        } catch {
            throw APIError.decoding
        }
    }

    /// First step of sign-up: emails a verification code. The answer is the same whether or not
    /// the email already has an account.
    public func sendRegisterCode(email: String) async throws {
        struct Body: Encodable { let email: String }

        let response: StatusResponse = try await client.send(
            .post,
            "api/auth/register/email/send",
            body: Body(email: Self.normalized(email)),
            authenticated: false
        )
        if !response.success {
            throw AuthError.server(response.message ?? String(localized: "Could not send the verification code."))
        }
    }

    /// Second step of sign-up: checks the code. It is not consumed, `register` sends it again.
    public func verifyRegisterCode(email: String, code: String) async throws {
        struct Body: Encodable {
            let email: String
            let code: String
        }

        do {
            let _: StatusResponse = try await client.send(
                .post,
                "api/auth/register/email/verify",
                body: Body(email: Self.normalized(email), code: code),
                authenticated: false
            )
        } catch APIError.badRequest {
            throw AuthError.invalidCode
        }
    }

    /// Whether a new account can use `username`. False means it is taken.
    public func isUsernameAvailable(_ username: String) async throws -> Bool {
        struct Response: Decodable { let available: Bool }

        let response: Response = try await client.get(
            "api/auth/username/available",
            query: [URLQueryItem(name: "username", value: username)],
            authenticated: false
        )
        return response.available
    }

    /// The Terms of Service (`terms`) or the Privacy Policy (`privacy`).
    public func legalDocument(_ type: String) async throws -> LegalDocument {
        try await client.get("api/auth/legal/\(type)", authenticated: false)
    }

    /// Last step of sign-up: creates the account for the verified email and signs in.
    public func register(
        name: String,
        email: String,
        username: String,
        workspaceName: String,
        password: String,
        verificationCode: String,
        acceptedLegalVersion: String
    ) async throws -> LoginResult {
        struct Body: Encodable {
            let name: String
            let email: String
            let username: String
            let workspaceName: String
            let password: String
            let verificationCode: String
            let acceptedLegalVersion: String
        }

        let response: RegisterResponse
        do {
            response = try await client.send(
                .post,
                "api/auth/register",
                body: Body(
                    name: name,
                    email: Self.normalized(email),
                    username: username,
                    workspaceName: workspaceName,
                    password: password,
                    verificationCode: verificationCode,
                    acceptedLegalVersion: acceptedLegalVersion
                ),
                authenticated: false
            )
        } catch APIError.conflict {
            throw AuthError.server(String(localized: "An account with this email or username already exists."))
        }

        guard !response.emailConfirmationRequired, let accessToken = response.accessToken else {
            return .emailNotConfirmed(response.writeopiaUser)
        }

        tokenStore.save(accessToken: accessToken, refreshToken: response.refreshToken)
        return .loggedIn(response.writeopiaUser)
    }

    private static func normalized(_ email: String) -> String {
        email.trimmingCharacters(in: .whitespaces).lowercased()
    }

    public func confirmEmail(email: String, code: String) async throws -> LoginResult {
        struct Body: Encodable {
            let email: String
            let code: String
        }

        do {
            let response: AuthResponse = try await client.send(
                .post,
                "api/auth/email/confirm",
                body: Body(email: email, code: code),
                authenticated: false
            )
            return try handle(response)
        } catch APIError.badRequest {
            throw AuthError.invalidCode
        }
    }

    public func resendConfirmation(email: String) async throws {
        struct Body: Encodable { let email: String }
        let _: StatusResponse = try await client.send(
            .post, "api/auth/email/resend", body: Body(email: email), authenticated: false
        )
    }

    public func requestPasswordReset(email: String) async throws {
        struct Body: Encodable { let email: String }
        let response: StatusResponse = try await client.send(
            .post, "api/auth/password/forgot", body: Body(email: email), authenticated: false
        )
        if !response.success {
            throw AuthError.server(response.message ?? String(localized: "Could not send the reset code."))
        }
    }

    public func verifyResetCode(email: String, code: String) async throws {
        struct Body: Encodable {
            let email: String
            let code: String
        }

        do {
            let _: StatusResponse = try await client.send(
                .post, "api/auth/password/verify-code", body: Body(email: email, code: code), authenticated: false
            )
        } catch APIError.badRequest {
            throw AuthError.invalidCode
        }
    }

    public func resetPassword(email: String, code: String, newPassword: String) async throws {
        struct Body: Encodable {
            let email: String
            let code: String
            let newPassword: String
        }

        do {
            let _: StatusResponse = try await client.send(
                .post,
                "api/auth/password/reset-with-code",
                body: Body(email: email, code: code, newPassword: newPassword),
                authenticated: false
            )
        } catch APIError.badRequest {
            throw AuthError.invalidCode
        }
    }

    public func currentUser() async throws -> User {
        try await client.get("api/auth/user/current")
    }

    /// Whether the signed in user is premium. The source of truth for the paywall after signing
    /// in, rather than the tier of the login answer.
    public func subscription() async throws -> SubscriptionStatus {
        try await client.get("api/auth/subscription")
    }

    /// The price of the monthly subscription in each currency, as Stripe has it, and the currency
    /// to show for `languages` (the device languages, most preferred first, e.g. "pt-BR"): the
    /// server decides it, so every app shows the same one. Public.
    public func billingPrices(languages: [String]) async throws -> BillingPrices {
        let query = languages.isEmpty ? [] : [URLQueryItem(name: "languages", value: languages.joined(separator: ","))]
        return try await client.get("api/billing/prices", query: query, authenticated: false)
    }

    /// Who pays the signed-in user's subscription and whether it renews, its end day written by
    /// the backend for `languages` (most preferred first) in `timeZone` (an IANA id).
    public func billingSubscription(languages: [String], timeZone: String) async throws -> BillingSubscription {
        try await client.get("api/billing/subscription", query: Self.dayQuery(languages, timeZone))
    }

    /// Stops the renewal of the signed-in user's Stripe subscription: premium stays until the end
    /// of the period paid for. Answers the subscription after. `APIError.notFound` when no Stripe
    /// subscription pays (a Google Play one is cancelled in Google Play).
    public func cancelSubscription(languages: [String], timeZone: String) async throws -> BillingSubscription {
        try await client.send(.post, "api/billing/subscription/cancel", query: Self.dayQuery(languages, timeZone))
    }

    private static func dayQuery(_ languages: [String], _ timeZone: String) -> [URLQueryItem] {
        var query = [URLQueryItem(name: "timeZone", value: timeZone)]
        if !languages.isEmpty {
            query.insert(URLQueryItem(name: "languages", value: languages.joined(separator: ",")), at: 0)
        }
        return query
    }

    /// Revokes the refresh token on the server and forgets the local tokens. Local tokens are
    /// cleared even when the server can't be reached.
    public func logout() async {
        struct Body: Encodable { let refreshToken: String }

        if let refreshToken = tokenStore.refreshToken {
            try? await client.perform(.post, "api/auth/logout", body: Body(refreshToken: refreshToken))
        }
        tokenStore.clear()
    }

    /// Changes the password of the signed in user.
    public func changePassword(newPassword: String) async throws {
        struct Body: Encodable { let newPassword: String }
        try await client.perform(.put, "api/auth/password/reset", body: Body(newPassword: newPassword))
    }

    public func deleteAccount() async throws {
        try await client.perform(.delete, "api/auth/account")
        tokenStore.clear()
    }

    private func handle(_ response: AuthResponse) throws -> LoginResult {
        guard response.enabled, let accessToken = response.accessToken else {
            return .emailNotConfirmed(response.writeopiaUser)
        }

        tokenStore.save(accessToken: accessToken, refreshToken: response.refreshToken)
        return .loggedIn(response.writeopiaUser)
    }
}
