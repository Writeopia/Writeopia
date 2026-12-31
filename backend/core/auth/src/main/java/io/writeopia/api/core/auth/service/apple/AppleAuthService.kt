package io.writeopia.api.core.auth.service.apple

import io.writeopia.api.core.auth.legal.LegalDocuments
import io.writeopia.api.core.auth.models.AppleIdentity
import io.writeopia.api.core.auth.models.AppleLoginResult
import io.writeopia.api.core.auth.models.AppleTokenException
import io.writeopia.api.core.auth.models.UserStatus
import io.writeopia.api.core.auth.models.WriteopiaBeUser
import io.writeopia.api.core.auth.repository.PROVIDER_APPLE
import io.writeopia.api.core.auth.repository.clearConfirmationCode
import io.writeopia.api.core.auth.repository.enableUserByEmail
import io.writeopia.api.core.auth.repository.getUserByEmail
import io.writeopia.api.core.auth.repository.getUserById
import io.writeopia.api.core.auth.repository.getUserIdByExternalIdentity
import io.writeopia.api.core.auth.repository.hasExternalIdentityRefreshToken
import io.writeopia.api.core.auth.repository.insertExternalIdentity
import io.writeopia.api.core.auth.repository.setExternalIdentityRefreshTokenIfEmpty
import io.writeopia.api.core.auth.repository.usernameExists
import io.writeopia.api.core.auth.routing.validateUsername
import io.writeopia.api.core.auth.service.RefreshTokenService.generateAndStoreTokens
import io.writeopia.api.core.auth.service.external.ExternalAccounts
import io.writeopia.api.core.auth.service.external.UsernameGenerator
import io.writeopia.api.core.auth.utils.AccountAllowlist
import io.writeopia.api.core.auth.utils.AppleSignInEnv
import io.writeopia.api.core.auth.utils.isUniqueViolation
import io.writeopia.connection.logger
import io.writeopia.sdk.serialization.data.auth.AppleLoginRequest
import io.writeopia.sql.WriteopiaDbBackend
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import java.security.MessageDigest

/**
 * "Sign in with Apple" from the native iOS/macOS app: resolves the request to a verified Apple ID,
 * then finds or creates the Writeopia user and issues the regular token pair.
 *
 * Apple verified the email it gives (the Apple ID's address or a private relay one), so it is
 * trusted as it is: no confirmation email.
 *
 * Resolution order:
 * 1. An `external_identity` row for Apple's subject id: the normal repeat sign-in.
 * 2. A user with the same email: the Apple ID is linked to that account for good, and an account
 *    still waiting for email confirmation is activated. A relay address is unique to one Apple ID
 *    and forwards only to its owner, so an account registered with it is theirs too.
 * 3. Otherwise there is no account yet: the answer is [AppleLoginResult.SignUpRequired] with a
 *    sign-up token ([AppleSignUpTokens]). Sent back with a username and the current legal
 *    version, it creates an active account with a default workspace, in one transaction.
 *
 * The one-time authorization code is exchanged for Apple's refresh token whenever the identity
 * has none stored yet, so the link can be revoked when the account is deleted. Its grant must be
 * of the same Apple ID as the identity token. A failed exchange refuses a new account (it could
 * never be revoked) but not the sign-in of an existing one.
 */
object AppleAuthService {
    private const val REVOKE_TIMEOUT_MS = 10_000L

    suspend fun login(
        writeopiaDb: WriteopiaDbBackend,
        request: AppleLoginRequest,
        verifier: AppleTokenVerifier,
        authorization: AppleAuthorizationClient,
        signUpTokens: AppleSignUpTokens,
        provisionWorkspaceForNewUser: (
            writeopiaDb: WriteopiaDbBackend,
            workspaceId: String,
            workspaceName: String,
            userId: String
        ) -> Unit,
        onWorkspaceProvisioned: (userId: String, workspaceId: String) -> Unit,
        allowlist: AccountAllowlist = AccountAllowlist.OPEN,
    ): AppleLoginResult {
        val signUpToken = request.signUpToken?.takeIf { it.isNotBlank() }
        val identityToken = request.identityToken?.takeIf { it.isNotBlank() }

        val attempt: suspend () -> AppleLoginResult = when {
            signUpToken != null -> {
                val signUp = try {
                    signUpTokens.read(signUpToken)
                } catch (e: AppleTokenException) {
                    logger.info("Apple sign-up rejected: ${e.message}")
                    return AppleLoginResult.InvalidToken(e.message ?: "Invalid sign-up token")
                }
                if (!allowlist.allows(signUp.email)) return AppleLoginResult.NotAllowed

                ({
                    signUp(
                        writeopiaDb,
                        request,
                        signUp,
                        authorization,
                        provisionWorkspaceForNewUser,
                        onWorkspaceProvisioned,
                        allowlist
                    )
                })
            }

            identityToken != null -> {
                val identity = try {
                    verifier.verify(identityToken).also { checkNonce(it, request.nonce) }
                } catch (e: AppleTokenException) {
                    logger.info("Apple sign-in rejected: ${e.message}")
                    return AppleLoginResult.InvalidToken(e.message ?: "Invalid Apple identity token")
                }
                if (identity.email != null && !identity.emailVerified) {
                    return AppleLoginResult.InvalidToken("Apple account email is not verified")
                }
                if (identity.email != null && !allowlist.allows(identity.email)) return AppleLoginResult.NotAllowed

                ({ signIn(writeopiaDb, request, identity, authorization, signUpTokens, allowlist) })
            }

            else -> return AppleLoginResult.BadRequest("identityToken or signUpToken is required")
        }

        // Another request may make the same account, link or username meanwhile (two first
        // sign-ins racing). Once more, the login finds what the other one made, or says why not.
        return try {
            attempt()
        } catch (e: Exception) {
            if (!e.isUniqueViolation()) throw e
            logger.info("Apple login conflict, trying again: ${e.message}")
            attempt()
        }
    }

    /** The app put the SHA-256 of its nonce in the request; the token must carry the same. */
    private fun checkNonce(identity: AppleIdentity, nonce: String?) {
        val raw = nonce?.takeIf { it.isNotBlank() } ?: throw AppleTokenException("nonce is required")
        if (identity.nonce == null || !identity.nonce.equals(sha256Hex(raw), ignoreCase = true)) {
            throw AppleTokenException("nonce does not match the identity token")
        }
    }

    /** Lowercase hex, as the app sends it to Apple. */
    fun sha256Hex(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private suspend fun signIn(
        writeopiaDb: WriteopiaDbBackend,
        request: AppleLoginRequest,
        identity: AppleIdentity,
        authorization: AppleAuthorizationClient,
        signUpTokens: AppleSignUpTokens,
        allowlist: AccountAllowlist,
    ): AppleLoginResult {
        val email = identity.email?.lowercase()
        val code = request.authorizationCode?.takeIf { it.isNotBlank() }

        val existing = writeopiaDb.transactionWithResult { findAndLinkUser(writeopiaDb, identity.subject, email) }
        when (existing) {
            Existing.DeletionPending -> return AppleLoginResult.DeletionPending

            is Existing.Found -> {
                val userId = existing.user.id
                if (code != null && authorization.isConfigured &&
                    !writeopiaDb.hasExternalIdentityRefreshToken(PROVIDER_APPLE, identity.subject)
                ) {
                    val refreshToken = try {
                        exchange(authorization, code, identity)
                    } catch (e: AppleTokenException) {
                        logger.warn("Apple refresh token not stored for user $userId: ${e.message}")
                        null
                    }
                    if (refreshToken != null) {
                        // Stored first, so a failed revocation below stays for the next deletion
                        // request to try again, like any stored token. (A deleted account has no
                        // identity left to store it on: this request's revocation is the only try.)
                        // Another sign-in may have stored its own token during the exchange: that
                        // one is kept and this one, stored nowhere, is revoked now.
                        if (!writeopiaDb.setExternalIdentityRefreshTokenIfEmpty(
                                PROVIDER_APPLE,
                                identity.subject,
                                refreshToken,
                                identity.audience
                            )
                        ) {
                            revokeUnstored(userId, refreshToken, identity.audience, authorization)
                            return issueTokens(writeopiaDb, existing.user, created = false, allowlist)
                        }
                        // The account may have been put up for deletion, or deleted, during the
                        // exchange, whose revocation then didn't see this token: revoke it here.
                        if (isGone(writeopiaDb, userId)) {
                            AppleTokenRevocation.revoke(writeopiaDb, userId, identity.subject, refreshToken, identity.audience, authorization)
                            return AppleLoginResult.DeletionPending
                        }
                    }
                }
                return issueTokens(writeopiaDb, existing.user, created = false, allowlist)
            }

            Existing.None -> {
                // Apple shares the email on every sign-in once the app asked for it.
                if (email == null) return AppleLoginResult.BadRequest("The Apple ID shared no email")

                val refreshToken = when {
                    !authorization.isConfigured -> null
                    code == null -> return AppleLoginResult.BadRequest("authorizationCode is required")
                    else -> try {
                        exchange(authorization, code, identity)
                    } catch (e: AppleTokenException) {
                        return AppleLoginResult.InvalidToken(e.message ?: "Apple authorization failed")
                    }
                }

                val name = request.name?.trim()?.takeIf { it.isNotEmpty() }
                    ?: if (identity.isPrivateEmail) "" else email.substringBefore('@')
                // A relay address is random letters: the name makes a better username.
                val usernameSource = if (identity.isPrivateEmail && name.isNotEmpty()) name.replace(' ', '_') else email

                return AppleLoginResult.SignUpRequired(
                    signUpToken = signUpTokens.issue(
                        AppleSignUp(
                            subject = identity.subject,
                            email = email,
                            name = name,
                            isPrivateEmail = identity.isPrivateEmail,
                            refreshToken = refreshToken,
                            clientId = identity.audience,
                        )
                    ),
                    email = email,
                    name = name,
                    suggestedUsername = UsernameGenerator.generate(usernameSource, writeopiaDb::usernameExists),
                )
            }
        }
    }

    private suspend fun signUp(
        writeopiaDb: WriteopiaDbBackend,
        request: AppleLoginRequest,
        signUp: AppleSignUp,
        authorization: AppleAuthorizationClient,
        provisionWorkspaceForNewUser: (WriteopiaDbBackend, String, String, String) -> Unit,
        onWorkspaceProvisioned: (String, String) -> Unit,
        allowlist: AccountAllowlist,
    ): AppleLoginResult {
        /** Stores the sign-up's token unless the identity has one: false when it isn't stored. */
        fun storeRefreshToken(): Boolean =
            signUp.refreshToken == null ||
                writeopiaDb.setExternalIdentityRefreshTokenIfEmpty(
                    PROVIDER_APPLE,
                    signUp.subject,
                    signUp.refreshToken,
                    signUp.clientId
                )

        // The account may exist by now: the same sign-up sent twice, or made on another device.
        var stored = true
        val existing = writeopiaDb.transactionWithResult {
            findAndLinkUser(writeopiaDb, signUp.subject, signUp.email).also {
                if (it is Existing.Found) stored = storeRefreshToken()
            }
        }
        // The identity keeps the token it had; this one, stored nowhere, is revoked now.
        if (!stored && signUp.refreshToken != null) {
            revokeUnstored(signUp.subject, signUp.refreshToken, signUp.clientId, authorization)
        }
        when (existing) {
            Existing.DeletionPending -> return AppleLoginResult.DeletionPending
            is Existing.Found -> return issueTokens(writeopiaDb, existing.user, created = false, allowlist)
            Existing.None -> Unit
        }

        val username = request.username?.trim()?.takeIf { it.isNotEmpty() }
            ?: return AppleLoginResult.BadRequest("username is required")
        if (request.acceptedLegalVersion != LegalDocuments.VERSION) {
            return AppleLoginResult.BadRequest("Terms and Privacy Policy must be accepted")
        }
        try {
            validateUsername(username)
        } catch (e: IllegalArgumentException) {
            return AppleLoginResult.BadRequest(e.message ?: "Invalid username")
        }
        if (writeopiaDb.usernameExists(username)) return AppleLoginResult.UsernameTaken

        val user = writeopiaDb.transactionWithResult {
            ExternalAccounts.createUser(
                writeopiaDb,
                PROVIDER_APPLE,
                signUp.subject,
                signUp.email,
                signUp.name.ifBlank { username },
                username,
                provisionWorkspaceForNewUser,
                onWorkspaceProvisioned,
            ).also { storeRefreshToken() }
        }
        return issueTokens(writeopiaDb, user, created = true, allowlist)
    }

    private fun issueTokens(
        writeopiaDb: WriteopiaDbBackend,
        user: WriteopiaBeUser,
        created: Boolean,
        allowlist: AccountAllowlist,
    ): AppleLoginResult {
        // Read again right before the session is made: a deletion requested since the account was
        // found (during the code exchange) answers 403, as it would have before.
        // A user no longer there was deleted meanwhile: the same answer, never a session for it.
        val current = writeopiaDb.getUserById(user.id)
        if (current == null || current.status == UserStatus.DELETION_PENDING) return AppleLoginResult.DeletionPending
        // The account found by the Apple link may have another email than Apple's claim: the
        // stored one decides, as it does on refresh.
        if (!allowlist.allows(current.email)) {
            logger.info("Apple login refused, account ${user.id} not on the allowlist")
            return AppleLoginResult.NotAllowed
        }
        if (current.status == UserStatus.SUSPENDED) {
            logger.info("Apple login refused, account ${user.id} is suspended")
            return AppleLoginResult.Suspended
        }
        return AppleLoginResult.Success(current, writeopiaDb.generateAndStoreTokens(current.id), created)
    }

    /**
     * Revokes a token that couldn't be stored (the identity has another one), so no grant is ever
     * left that a deletion can't find. Best effort, like [AppleTokenRevocation].
     */
    private suspend fun revokeUnstored(
        owner: String,
        refreshToken: String,
        clientId: String?,
        authorization: AppleAuthorizationClient,
    ) {
        try {
            withTimeout(REVOKE_TIMEOUT_MS) { authorization.revoke(refreshToken, clientId ?: AppleSignInEnv.BUNDLE_ID) }
            logger.info("Apple token of $owner not stored (one is already) and revoked")
        } catch (e: AppleTokenException) {
            logger.warn("Apple token of $owner not stored (one is already) and not revoked: ${e.message}")
        } catch (e: TimeoutCancellationException) {
            logger.warn("Apple token of $owner not stored (one is already) and not revoked: timed out")
        }
    }

    /** Being deleted, or deleted already. */
    private fun isGone(writeopiaDb: WriteopiaDbBackend, userId: String): Boolean =
        writeopiaDb.getUserById(userId).let { it == null || it.status == UserStatus.DELETION_PENDING }

    /** Exchanges [code], and refuses a grant of another Apple ID than the identity token's. */
    private suspend fun exchange(authorization: AppleAuthorizationClient, code: String, identity: AppleIdentity): String {
        val grant = authorization.exchange(code, identity.audience)
        if (grant.subject != identity.subject) {
            throw AppleTokenException("The authorization code belongs to another Apple ID")
        }
        return grant.refreshToken
    }

    private sealed interface Existing {
        data class Found(val user: WriteopiaBeUser) : Existing
        data object DeletionPending : Existing
        data object None : Existing
    }

    /** The account of this Apple ID, by its link or by its email (then linked). */
    private fun findAndLinkUser(writeopiaDb: WriteopiaDbBackend, subject: String, email: String?): Existing {
        writeopiaDb.getUserIdByExternalIdentity(PROVIDER_APPLE, subject)
            ?.let(writeopiaDb::getUserById)
            ?.let { linked ->
                return if (linked.status == UserStatus.DELETION_PENDING) Existing.DeletionPending else Existing.Found(linked)
            }

        val existing = email?.let(writeopiaDb::getUserByEmail) ?: return Existing.None
        if (existing.status == UserStatus.DELETION_PENDING) return Existing.DeletionPending

        if (existing.status == UserStatus.EMAIL_CONFIRMATION_PENDING) {
            writeopiaDb.enableUserByEmail(existing.email)
            writeopiaDb.clearConfirmationCode(existing.email)
        }
        writeopiaDb.insertExternalIdentity(PROVIDER_APPLE, subject, existing.id)
        logger.info("Apple ID linked to existing user ${existing.id}")

        return Existing.Found(writeopiaDb.getUserById(existing.id) ?: existing)
    }
}
