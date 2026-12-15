@file:OptIn(ExperimentalTime::class)

package io.writeopia.api.core.auth.service

import io.writeopia.api.core.auth.hash.HashUtils
import io.writeopia.api.core.auth.hash.toBase64
import io.writeopia.api.core.auth.repository.getUserById
import io.writeopia.api.core.auth.utils.AccountAllowlist
import io.writeopia.api.core.auth.utils.JwtConfig
import io.writeopia.connection.logger
import io.writeopia.sql.WriteopiaDbBackend
import java.util.UUID
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

data class TokenPair(
    val accessToken: String,
    val refreshToken: String
)

object RefreshTokenService {

    fun WriteopiaDbBackend.generateAndStoreTokens(userId: String): TokenPair {
        val tokenId = UUID.randomUUID().toString()
        val accessToken = JwtConfig.generateAccessToken(userId)
        val refreshToken = JwtConfig.generateRefreshToken(userId, tokenId)

        val tokenHash = hashToken(refreshToken)
        val expiresAt = JwtConfig.getRefreshTokenExpiry().toEpochMilli()
        val createdAt = Clock.System.now().toEpochMilliseconds()

        refreshTokenEntityQueries.insertRefreshToken(
            id = tokenId,
            user_id = userId,
            token_hash = tokenHash,
            expires_at = expiresAt,
            created_at = createdAt,
            revoked = false
        )

        return TokenPair(accessToken, refreshToken)
    }

    /**
     * Redeems [refreshToken] for a new pair. A user [allowlist] no longer allows (or never did,
     * for an account made before it) gets null, like an invalid token, and is signed out.
     */
    fun WriteopiaDbBackend.validateAndRotate(
        refreshToken: String,
        allowlist: AccountAllowlist = AccountAllowlist.OPEN,
    ): TokenPair? {
        logger.debug("validateAndRotate called")

        val tokenId = JwtConfig.extractTokenId(refreshToken)
        if (tokenId == null) {
            logger.warn("Token refresh FAILED: Could not extract tokenId from JWT")
            return null
        }
        logger.debug("Token refresh - tokenId: $tokenId")

        val userId = JwtConfig.extractUserId(refreshToken, isRefreshToken = true)
        if (userId == null) {
            logger.warn("Token refresh FAILED: Could not extract userId from JWT")
            return null
        }
        logger.debug("Token refresh - userId: $userId")

        val currentTime = Clock.System.now().toEpochMilliseconds()

        // Validate outside transaction
        val storedToken = refreshTokenEntityQueries
            .selectRefreshTokenByIdIncludingRevoked(tokenId)
            .executeAsOneOrNull()

        if (storedToken == null) {
            logger.warn("Token refresh FAILED: Token not found in database (tokenId: $tokenId)")
            return null
        }
        logger.debug("Token refresh - found in DB: expires_at=${storedToken.expires_at}, revoked=${storedToken.revoked}")

        if (storedToken.user_id != userId) {
            logger.warn("Token refresh FAILED: User ID mismatch (JWT: $userId, DB: ${storedToken.user_id})")
            return null
        }

        val computedHash = hashToken(refreshToken)
        if (computedHash != storedToken.token_hash) {
            logger.warn("Token refresh FAILED: Token hash mismatch")
            return null
        }

        if (storedToken.expires_at <= currentTime) {
            val expiredAgo = currentTime - storedToken.expires_at
            logger.warn("Token refresh FAILED: Token expired ${expiredAgo}ms ago (expires_at: ${storedToken.expires_at}, now: $currentTime)")
            return null
        }
        logger.debug("Token refresh - expires in ${storedToken.expires_at - currentTime}ms")

        // If already revoked, the token was already used (possible race condition or replay)
        if (storedToken.revoked) {
            logger.warn("Token refresh FAILED: Token was already revoked (tokenId: $tokenId, userId: $userId). This may be a race condition from concurrent refresh attempts.")
            return null
        }

        if (!allowlist.isOpen) {
            val email = getUserById(userId)?.email
            if (email == null || !allowlist.allows(email)) {
                logger.warn("Token refresh FAILED: user $userId is not on the allowlist")
                return null
            }
        }

        logger.debug("Token refresh - all checks passed, rotating token...")

        // Revoke only if still active, and rotate only if this request is the one that revoked it:
        // a plain check-then-revoke lets two requests redeeming the same token at once both pass
        // the check and both get new tokens.
        val db = this
        return transactionWithResult {
            val redeemed = refreshTokenEntityQueries
                .redeemRefreshToken(tokenId, currentTime)
                .executeAsOneOrNull()

            if (redeemed == null) {
                logger.warn("Token refresh FAILED: Token no longer valid in transaction (redeemed concurrently or just expired)")
                return@transactionWithResult null
            }

            logger.info("Token refresh SUCCESS: Rotating token for user $userId")
            db.generateAndStoreTokens(userId)
        }
    }

    fun WriteopiaDbBackend.revokeAllUserTokens(userId: String) {
        refreshTokenEntityQueries.revokeAllUserRefreshTokens(userId)
    }

    fun WriteopiaDbBackend.revokeToken(refreshToken: String): Boolean {
        val tokenId = JwtConfig.extractTokenId(refreshToken) ?: return false
        refreshTokenEntityQueries.revokeRefreshToken(tokenId)
        return true
    }

    fun WriteopiaDbBackend.cleanupExpiredTokens() {
        val currentTime = Clock.System.now().toEpochMilliseconds()
        refreshTokenEntityQueries.deleteExpiredTokens(currentTime)
    }

    private fun hashToken(token: String): String {
        val salt = "writeopia-refresh-token-salt".toByteArray()
        return HashUtils.hashPassword(token, salt).toBase64()
    }
}
