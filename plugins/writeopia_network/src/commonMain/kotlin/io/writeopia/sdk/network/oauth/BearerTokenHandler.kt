package io.writeopia.sdk.network.oauth

interface BearerTokenHandler {
    suspend fun getIdToken(): String?

    suspend fun getRefreshToken(): String?

    suspend fun refreshTokens(): TokenRefreshResult

    /**
     * [refreshTokens] for a request refused with [staleAccessToken]. Refresh tokens are used
     * once, so a handler that already replaced that token (another request refreshed first)
     * should hand back the stored tokens instead of rotating again.
     */
    suspend fun refreshTokens(staleAccessToken: String?): TokenRefreshResult = refreshTokens()

    /**
     * Renews a session whose tokens the client can't read, like the web app's HttpOnly
     * cookies. Called when a request is rejected with 401; returning true retries that
     * request once. Clients holding their own tokens keep this default and refresh through
     * [refreshTokens] instead.
     */
    suspend fun refreshSession(): Boolean = false
}

sealed class TokenRefreshResult {
    data class Success(val accessToken: String, val refreshToken: String) : TokenRefreshResult()

    data object Failure : TokenRefreshResult()

    data object NoRefreshToken : TokenRefreshResult()

    /**
     * The backend refused the refresh token (401/403): it was revoked, expired or already
     * used. Trying again can't help; the session is over and the person must sign in again.
     */
    data object Rejected : TokenRefreshResult()
}
