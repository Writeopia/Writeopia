package io.writeopia.api.core.auth.service

import io.writeopia.api.core.auth.legal.LegalDocuments
import io.writeopia.api.core.auth.models.GoogleIdentity
import io.writeopia.api.core.auth.models.GoogleLoginResult
import io.writeopia.api.core.auth.models.GoogleTokenException
import io.writeopia.api.core.auth.models.UserStatus
import io.writeopia.api.core.auth.models.WriteopiaBeUser
import io.writeopia.api.core.auth.repository.PROVIDER_GOOGLE
import io.writeopia.api.core.auth.repository.clearConfirmationCode
import io.writeopia.api.core.auth.repository.enableUserByEmail
import io.writeopia.api.core.auth.repository.getUserByEmail
import io.writeopia.api.core.auth.repository.getUserById
import io.writeopia.api.core.auth.repository.getUserIdByExternalIdentity
import io.writeopia.api.core.auth.repository.insertExternalIdentity
import io.writeopia.api.core.auth.routing.validateUsername
import io.writeopia.api.core.auth.repository.usernameExists
import io.writeopia.api.core.auth.service.RefreshTokenService.generateAndStoreTokens
import io.writeopia.api.core.auth.utils.AccountAllowlist
import io.writeopia.api.core.auth.utils.isUniqueViolation
import io.writeopia.connection.logger
import io.writeopia.sdk.serialization.data.auth.GoogleLoginRequest
import io.writeopia.sql.WriteopiaDbBackend

/**
 * "Sign in with Google": resolves the request to a verified [GoogleIdentity], then finds or
 * creates the Writeopia user and issues the regular token pair.
 *
 * Resolution order:
 * 1. An `external_identity` row for Google's subject id - the normal repeat-login path.
 * 2. A user with the same (Google-verified) email - the identity is linked to that account for
 *    good, when Google is authoritative for the address (Gmail, or the account's Workspace
 *    domain); otherwise [GoogleLoginResult.EmailNotLinkable] and the user signs in with the
 *    password. An account still waiting for email confirmation is activated, since Google just
 *    verified the same address.
 * 3. Otherwise there is no account yet: without a username and the current legal version the
 *    answer is [GoogleLoginResult.SignUpRequired], carrying the verified ID token so the client
 *    can send it back with them. With both, a new, already-active account is created with a
 *    random unusable password, that username and a default workspace, in one transaction like
 *    registration, and the Terms and Privacy acceptance is recorded.
 */
object GoogleAuthService {
    suspend fun login(
        writeopiaDb: WriteopiaDbBackend,
        request: GoogleLoginRequest,
        verifier: GoogleTokenVerifier,
        exchanger: GoogleCodeExchanger,
        provisionWorkspaceForNewUser: (
            writeopiaDb: WriteopiaDbBackend,
            workspaceId: String,
            workspaceName: String,
            userId: String
        ) -> Unit,
        onWorkspaceProvisioned: (userId: String, workspaceId: String) -> Unit,
        allowlist: AccountAllowlist = AccountAllowlist.OPEN,
    ): GoogleLoginResult {
        val idToken: String
        val identity = try {
            idToken = resolveIdToken(request, exchanger)
                ?: return GoogleLoginResult.BadRequest("idToken or code is required")
            verifier.verify(idToken)
        } catch (e: GoogleTokenException) {
            logger.info("Google login rejected: ${e.message}")
            return GoogleLoginResult.InvalidToken(e.message ?: "Invalid Google token")
        }

        if (!identity.emailVerified) {
            return GoogleLoginResult.InvalidToken("Google account email is not verified")
        }

        // Before anything is looked up, linked or created.
        if (!allowlist.allows(identity.email)) {
            logger.info("Google login refused, email not on the allowlist")
            return GoogleLoginResult.NotAllowed
        }

        // Another request may make the same account, identity or username meanwhile (two first
        // sign-ins racing). Once more, the login finds what the other one made, or says why not
        // (the username is taken). The ID token is reused: a code can only be exchanged once.
        return try {
            loginVerified(writeopiaDb, request, idToken, identity, provisionWorkspaceForNewUser, onWorkspaceProvisioned, allowlist)
        } catch (e: Exception) {
            if (!e.isUniqueViolation()) throw e
            logger.info("Google login conflict, trying again: ${e.message}")
            loginVerified(writeopiaDb, request, idToken, identity, provisionWorkspaceForNewUser, onWorkspaceProvisioned, allowlist)
        }
    }

    private suspend fun loginVerified(
        writeopiaDb: WriteopiaDbBackend,
        request: GoogleLoginRequest,
        idToken: String,
        identity: GoogleIdentity,
        provisionWorkspaceForNewUser: (
            writeopiaDb: WriteopiaDbBackend,
            workspaceId: String,
            workspaceName: String,
            userId: String
        ) -> Unit,
        onWorkspaceProvisioned: (userId: String, workspaceId: String) -> Unit,
        allowlist: AccountAllowlist,
    ): GoogleLoginResult {
        val email = identity.email.trim().lowercase()
        val name = identity.name?.trim()?.takeIf { it.isNotBlank() } ?: email.substringBefore('@')

        val existing = writeopiaDb.transactionWithResult { findAndLinkUser(writeopiaDb, identity, email) }
        val user = when (existing) {
            is Existing.Found -> existing.user
            Existing.DeletionPending -> return GoogleLoginResult.DeletionPending
            Existing.NotLinkable -> return GoogleLoginResult.EmailNotLinkable
            Existing.None -> {
                val username = request.username?.trim()?.takeIf { it.isNotEmpty() }
                    ?: return GoogleLoginResult.SignUpRequired(
                        idToken = idToken,
                        email = email,
                        name = name,
                        suggestedUsername = GoogleUsernameGenerator.generate(email, writeopiaDb::usernameExists),
                    )

                if (request.acceptedLegalVersion != LegalDocuments.VERSION) {
                    return GoogleLoginResult.BadRequest("Terms and Privacy Policy must be accepted")
                }
                try {
                    validateUsername(username)
                } catch (e: IllegalArgumentException) {
                    return GoogleLoginResult.BadRequest(e.message ?: "Invalid username")
                }
                if (writeopiaDb.usernameExists(username)) return GoogleLoginResult.UsernameTaken

                writeopiaDb.transactionWithResult {
                    ExternalAccounts.createUser(
                        writeopiaDb,
                        PROVIDER_GOOGLE,
                        identity.subject,
                        email,
                        name,
                        username,
                        provisionWorkspaceForNewUser,
                        onWorkspaceProvisioned,
                    )
                }
            }
        }

        // The account found by the Google link may have another email than Google's claim:
        // the stored one decides, as it does on refresh.
        if (!allowlist.allows(user.email)) {
            logger.info("Google login refused, account ${user.id} not on the allowlist")
            return GoogleLoginResult.NotAllowed
        }

        val tokenPair = writeopiaDb.generateAndStoreTokens(user.id)
        return GoogleLoginResult.Success(user, tokenPair, created = existing is Existing.None)
    }

    private suspend fun resolveIdToken(request: GoogleLoginRequest, exchanger: GoogleCodeExchanger): String? {
        request.idToken?.takeIf { it.isNotBlank() }?.let { return it }

        val code = request.code?.takeIf { it.isNotBlank() } ?: return null
        val redirectUri = request.redirectUri?.takeIf { it.isNotBlank() }
            ?: throw GoogleTokenException("redirectUri is required to exchange a code")
        val clientId = request.clientId?.takeIf { it.isNotBlank() }
            ?: throw GoogleTokenException("clientId is required to exchange a code")

        return exchanger.exchange(code, request.codeVerifier, redirectUri, clientId)
    }

    private sealed interface Existing {
        data class Found(val user: WriteopiaBeUser) : Existing
        data object DeletionPending : Existing
        data object NotLinkable : Existing
        data object None : Existing
    }

    /** The account of this Google identity, by its link or by its verified email (then linked). */
    private fun findAndLinkUser(
        writeopiaDb: WriteopiaDbBackend,
        identity: GoogleIdentity,
        email: String,
    ): Existing {
        writeopiaDb.getUserIdByExternalIdentity(PROVIDER_GOOGLE, identity.subject)
            ?.let(writeopiaDb::getUserById)
            ?.let { linked ->
                return if (linked.status == UserStatus.DELETION_PENDING) Existing.DeletionPending else Existing.Found(linked)
            }

        val existing = writeopiaDb.getUserByEmail(email) ?: return Existing.None
        if (existing.status == UserStatus.DELETION_PENDING) return Existing.DeletionPending
        // Linking hands the account to whoever holds this Google identity: only when Google
        // vouches for the address today, not for one it verified once (see isEmailAuthoritative).
        if (!identity.isEmailAuthoritative) {
            logger.info("Google identity not linked to user ${existing.id}: email not authoritative")
            return Existing.NotLinkable
        }

        if (existing.status == UserStatus.EMAIL_CONFIRMATION_PENDING) {
            writeopiaDb.enableUserByEmail(email)
            writeopiaDb.clearConfirmationCode(email)
        }
        writeopiaDb.insertExternalIdentity(PROVIDER_GOOGLE, identity.subject, existing.id)
        logger.info("Google identity linked to existing user ${existing.id}")

        return Existing.Found(writeopiaDb.getUserById(existing.id) ?: existing)
    }

    internal fun defaultWorkspaceName(name: String): String = ExternalAccounts.defaultWorkspaceName(name)
}
