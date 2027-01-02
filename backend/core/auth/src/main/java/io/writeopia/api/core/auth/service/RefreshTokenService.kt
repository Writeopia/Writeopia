@file:OptIn(ExperimentalTime::class)

package io.writeopia.api.core.auth.service

import io.writeopia.api.core.auth.hash.HashUtils
import io.writeopia.api.core.auth.hash.toBase64
import io.writeopia.api.core.auth.models.UserStatus
import io.writeopia.api.core.auth.repository.getUserById
import io.writeopia.api.core.auth.repository.getUserStatus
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

    fun WriteopiaDbBackend.generateAndStoreTokens(userId: String): TokenPair = storeTokens(userId, parentId = null)

    /** A new pair; [parentId] is the refresh token it was exchanged for, null for a sign-in. */
    private fun WriteopiaDbBackend.storeTokens(userId: String, parentId: String?): TokenPair {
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
            revoked = false,
            parent_id = parentId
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
        currentTime: Long = Clock.System.now().toEpochMilliseconds(),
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

        if (!allowlist.isOpen) {
            val email = getUserById(userId)?.email
            if (email == null || !allowlist.allows(email)) {
                logger.warn("Token refresh FAILED: user $userId is not on the allowlist")
                return null
            }
        }

        // Suspending revokes the tokens; this refuses one made by a request that ran meanwhile.
        if (getUserStatus(userId) == UserStatus.SUSPENDED) {
            logger.warn("Token refresh FAILED: user $userId is suspended")
            return null
        }

        // A refresh leaves `rotated_at` on the token it used up and a sign-out clears it: a parent
        // without it was signed out. That sign-out revokes the children too, except one stored by
        // a refresh running at the same time, which this refuses.
        val parent = storedToken.parent_id?.let { parentId ->
            refreshTokenEntityQueries.selectRefreshTokenByIdIncludingRevoked(parentId).executeAsOneOrNull()
        }
        if (parent != null && parent.rotated_at == null) {
            logger.warn("Token refresh FAILED: the token it was exchanged for was signed out (tokenId: $tokenId, userId: $userId)")
            return null
        }

        // Already used: a refresh whose answer never reached the app, or a replay.
        if (storedToken.revoked) return redeemAgainIfUnclaimed(tokenId, userId)

        logger.debug("Token refresh - all checks passed, rotating token...")

        // Revoke only if still active, and rotate only if this request is the one that revoked it:
        // a plain check-then-revoke lets two requests redeeming the same token at once both pass
        // the check and both get new tokens.
        val db = this
        val rotated = transactionWithResult {
            val redeemed = refreshTokenEntityQueries
                .redeemRefreshToken(now = currentTime, id = tokenId)
                .executeAsOneOrNull()

            if (redeemed == null) {
                logger.warn("Token refresh: token no longer valid in transaction (redeemed concurrently or just expired)")
                return@transactionWithResult null
            }

            logger.info("Token refresh SUCCESS: Rotating token for user $userId")
            db.storeTokens(userId, parentId = tokenId)
        }

        // Redeemed by a request running at the same time: the same rules as a used token, read
        // again now that the other request has committed.
        return rotated ?: redeemAgainIfUnclaimed(tokenId, userId)
    }

    /**
     * A refresh token used once more: the backend rotated it, but its answer may never have
     * reached the app (cancelled, timed out, the connection dropped, the computer slept), which
     * still holds it. Without this, that app could never refresh again and every request failed
     * until the next sign-in.
     *
     * The token stays redeemable until the app shows it has moved on, with no time limit (its
     * own expiry still applies, checked before):
     * - it was used up by a refresh: a sign-out clears `rotated_at`, so it is refused at once;
     * - none of the tokens it was exchanged for (its children) was used or revoked since: an app
     *   that got one would have used it, so a used child means this is a replay, and a revoked
     *   one means the person signed out.
     *
     * Each redemption makes one more child; the children already handed out stay valid, so two
     * refreshes racing with the same token both end with working tokens, whichever the app keeps.
     */
    private fun WriteopiaDbBackend.redeemAgainIfUnclaimed(tokenId: String, userId: String): TokenPair? {
        val stored = refreshTokenEntityQueries.selectRefreshTokenByIdIncludingRevoked(tokenId).executeAsOneOrNull()

        if (stored == null || stored.rotated_at == null) {
            logger.warn("Token refresh FAILED: Token was revoked by a sign-out (tokenId: $tokenId, userId: $userId)")
            return null
        }

        if (refreshTokenEntityQueries.countSpentChildren(tokenId).executeAsOne() > 0) {
            logger.warn("Token refresh FAILED: Token reused after the app used or revoked its successor, a replay (tokenId: $tokenId, userId: $userId)")
            return null
        }

        logger.info("Token refresh SUCCESS (again): its earlier answer never reached the app; new pair for user $userId")
        return storeTokens(userId, parentId = tokenId)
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
