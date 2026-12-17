@file:OptIn(ExperimentalTime::class)

package io.writeopia.auth.core.token

import io.writeopia.auth.core.data.AuthApi
import io.writeopia.auth.core.data.RefreshRejectedException
import io.writeopia.auth.core.manager.AuthRepository
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.network.oauth.BearerTokenHandler
import io.writeopia.sdk.network.oauth.TokenRefreshResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ExperimentalTime

/**
 * Renews the session when the backend refuses an access token.
 *
 * The backend rotates the refresh token on every refresh: once it answers, the token sent is
 * used up. So:
 * - One refresh at a time, shared by every caller that asks while it runs.
 * - It runs in [refreshScope], not in the caller's coroutine: a caller cancelled meanwhile (a
 *   screen closed, a sync stopped) no longer drops the answer, which left the app holding a
 *   used-up token and every later refresh refused.
 * - A request refused with a token a refresh has already replaced gets the stored tokens, not
 *   another rotation.
 * - When the backend refuses the refresh token itself, the session is over: the person is
 *   signed out here and [SessionEvents.expired] tells the app, instead of every request
 *   failing until the next sign-in.
 */
class TokenManager(
    private val authRepository: AuthRepository,
    private val authApiProvider: () -> AuthApi,
    private val refreshScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val refreshTimeout: Duration = REFRESH_TIMEOUT,
) : BearerTokenHandler {

    constructor(
        authRepository: AuthRepository,
        authApi: AuthApi
    ) : this(authRepository, { authApi })

    private val lock = Mutex()

    private var tokenRefresh: Deferred<TokenRefreshResult>? = null

    private var sessionRefresh: Deferred<Boolean>? = null

    private var lastSessionRefreshAt = 0L

    override suspend fun getIdToken(): String? =
        authRepository.getAccessToken()

    override suspend fun getRefreshToken(): String? =
        authRepository.getRefreshToken()

    /**
     * Web sessions live in HttpOnly cookies, so they're renewed by the backend rotating the
     * cookies instead of by handing tokens back. Same rules as [refreshTokens]: one at a time,
     * out of the caller's coroutine, and a caller that waited on a refresh finished meanwhile
     * reuses it instead of rotating again.
     */
    override suspend fun refreshSession(): Boolean {
        if (!authRepository.useWebLogin) return false

        val requestedAt = Clock.System.now().toEpochMilliseconds()

        val refresh = lock.withLock {
            if (lastSessionRefreshAt > requestedAt) return true

            sessionRefresh?.takeIf { it.isActive }
                ?: refreshScope.async { refreshSessionNow() }.also { sessionRefresh = it }
        }

        return refresh.await()
    }

    override suspend fun refreshTokens(): TokenRefreshResult = refreshTokens(staleAccessToken = null)

    override suspend fun refreshTokens(staleAccessToken: String?): TokenRefreshResult {
        val refresh = lock.withLock {
            val running = tokenRefresh?.takeIf { it.isActive }
            if (running != null) return@withLock running

            // Refused with a token already replaced: retry with the stored one.
            if (staleAccessToken != null) {
                val accessToken = authRepository.getAccessToken()
                val refreshToken = authRepository.getRefreshToken()
                if (accessToken != null && refreshToken != null && accessToken != staleAccessToken) {
                    return TokenRefreshResult.Success(accessToken, refreshToken)
                }
            }

            refreshScope.async { refreshTokensNow() }.also { tokenRefresh = it }
        }

        return refresh.await()
    }

    private suspend fun refreshTokensNow(): TokenRefreshResult {
        // The user whose refresh token is sent: the tokens that come back are theirs.
        val userId = authRepository.getUser().id
        val refreshToken = authRepository.getRefreshToken() ?: return TokenRefreshResult.NoRefreshToken

        val result = withTimeoutOrNull(refreshTimeout) { authApiProvider().refreshToken(refreshToken) }
            ?: return TokenRefreshResult.Failure

        // Signed out, or another account signed in, during the call: the answer belongs to an
        // account that is gone, and must not be stored nor end the new one's session.
        if (authRepository.getUser().id != userId) return TokenRefreshResult.Failure

        return when {
            result is ResultData.Complete -> {
                val tokenResponse = result.data

                // Calculate expiry time (15 minutes from now, with 1-minute buffer)
                val expiresAt = Clock.System.now().toEpochMilliseconds() + (14 * 60 * 1000L)

                authRepository.saveTokens(
                    userId = userId,
                    accessToken = tokenResponse.accessToken,
                    refreshToken = tokenResponse.refreshToken,
                    expiresAt = expiresAt
                )

                TokenRefreshResult.Success(
                    accessToken = tokenResponse.accessToken,
                    refreshToken = tokenResponse.refreshToken
                )
            }

            result.isRejection() -> {
                endSession()
                TokenRefreshResult.Rejected
            }

            // Offline, a timeout, a 5xx: the session may still be good, try again later.
            else -> TokenRefreshResult.Failure
        }
    }

    private suspend fun refreshSessionNow(): Boolean {
        val result = withTimeoutOrNull(refreshTimeout) { authApiProvider().refreshWeb() } ?: return false

        return when {
            result is ResultData.Complete -> {
                lock.withLock { lastSessionRefreshAt = Clock.System.now().toEpochMilliseconds() }
                true
            }

            result.isRejection() -> {
                endSession()
                false
            }

            else -> false
        }
    }

    private fun ResultData<*>.isRejection(): Boolean =
        this is ResultData.Error && exception is RefreshRejectedException

    /** Signs out here, like the sign-out of the settings, and tells the app. */
    private suspend fun endSession() {
        authRepository.unselectAllWorkspaces()
        authRepository.logout()
        SessionEvents.sessionExpired()
    }

    private companion object {
        /** Long enough for the auth service to start cold, short enough not to hang a sync. */
        val REFRESH_TIMEOUT = 60.seconds
    }
}
