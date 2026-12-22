package io.writeopia.api.core.auth.service.apple

import io.writeopia.api.core.auth.models.AppleTokenException
import io.writeopia.api.core.auth.repository.PROVIDER_APPLE
import io.writeopia.api.core.auth.repository.getExternalIdentityRefreshTokens
import io.writeopia.api.core.auth.repository.clearExternalIdentityRefreshToken
import io.writeopia.api.core.auth.utils.AppleSignInEnv
import io.writeopia.connection.logger
import io.writeopia.sql.WriteopiaDbBackend
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/**
 * Revokes the Apple tokens of an account being deleted, which the App Store requires of apps
 * with Sign in with Apple. Best effort: a failure is logged and never holds the deletion back;
 * the request to delete again (it is idempotent) tries once more, until the saga removes the row.
 */
object AppleTokenRevocation {
    private const val TIMEOUT_MS = 10_000L

    suspend fun revokeAll(writeopiaDb: WriteopiaDbBackend, userId: String, authorization: AppleAuthorizationClient) {
        val tokens = writeopiaDb.getExternalIdentityRefreshTokens(userId, PROVIDER_APPLE)
        if (tokens.isEmpty()) return
        if (!authorization.isConfigured) {
            logger.warn("Apple tokens of user $userId not revoked: no Sign in with Apple key")
            return
        }

        for (token in tokens) {
            revoke(writeopiaDb, userId, token.subject, token.refreshToken, token.clientId ?: AppleSignInEnv.BUNDLE_ID, authorization)
        }
    }

    /** Revokes one token, then clears it where it is stored, unless a newer one replaced it. */
    suspend fun revoke(
        writeopiaDb: WriteopiaDbBackend,
        userId: String,
        subject: String,
        refreshToken: String,
        clientId: String,
        authorization: AppleAuthorizationClient,
    ) {
        try {
            withTimeout(TIMEOUT_MS) { authorization.revoke(refreshToken, clientId) }
            writeopiaDb.clearExternalIdentityRefreshToken(PROVIDER_APPLE, subject, refreshToken)
            logger.info("Apple token of user $userId revoked")
        } catch (e: AppleTokenException) {
            logger.warn("Apple token of user $userId not revoked: ${e.message}")
        } catch (e: TimeoutCancellationException) {
            logger.warn("Apple token of user $userId not revoked: timed out")
        }
    }
}
