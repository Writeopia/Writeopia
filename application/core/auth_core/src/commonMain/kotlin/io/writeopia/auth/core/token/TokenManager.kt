@file:OptIn(ExperimentalTime::class)

package io.writeopia.auth.core.token

import io.writeopia.auth.core.data.AuthApi
import io.writeopia.auth.core.manager.AuthRepository
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.network.oauth.BearerTokenHandler
import io.writeopia.sdk.network.oauth.TokenRefreshResult
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

class TokenManager(
    private val authRepository: AuthRepository,
    private val authApiProvider: () -> AuthApi
) : BearerTokenHandler {

    constructor(
        authRepository: AuthRepository,
        authApi: AuthApi
    ) : this(authRepository, { authApi })

    private val refreshMutex = Mutex()

    private var lastSessionRefreshAt = 0L

    override suspend fun getIdToken(): String? =
        authRepository.getAccessToken()

    override suspend fun getRefreshToken(): String? =
        authRepository.getRefreshToken()

    /**
     * Web sessions live in HttpOnly cookies, so they're renewed by the backend rotating the
     * cookies instead of by handing tokens back. The backend rotates the refresh token on
     * every call, so concurrent 401s are serialized and a caller that waited on a refresh
     * finished meanwhile reuses it instead of rotating again.
     */
    override suspend fun refreshSession(): Boolean {
        if (!authRepository.useWebLogin) return false

        val requestedAt = Clock.System.now().toEpochMilliseconds()

        return refreshMutex.withLock {
            if (lastSessionRefreshAt > requestedAt) return@withLock true

            val refreshed = authApiProvider().refreshWeb() is ResultData.Complete<*>
            if (refreshed) lastSessionRefreshAt = Clock.System.now().toEpochMilliseconds()
            refreshed
        }
    }

    override suspend fun refreshTokens(): TokenRefreshResult =
        refreshMutex.withLock {
            // The user whose refresh token is sent: the tokens that come back are theirs.
            val userId = authRepository.getUser().id
            val refreshToken = authRepository.getRefreshToken()
                ?: return@withLock TokenRefreshResult.NoRefreshToken

            when (val result = authApiProvider().refreshToken(refreshToken)) {
                is ResultData.Complete -> {
                    val tokenResponse = result.data

                    // Signed out, or another account signed in, during the call: the tokens
                    // belong to an account that is gone, and must not be stored as the new one's.
                    if (authRepository.getUser().id != userId) {
                        return@withLock TokenRefreshResult.Failure
                    }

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
                is ResultData.Error -> TokenRefreshResult.Failure
                else -> TokenRefreshResult.Failure
            }
        }
}
