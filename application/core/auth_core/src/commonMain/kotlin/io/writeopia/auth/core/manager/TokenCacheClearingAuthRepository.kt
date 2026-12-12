package io.writeopia.auth.core.manager

import io.writeopia.sdk.models.user.WriteopiaUser
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.network.injector.WriteopiaConnectionInjector

/**
 * Keeps the HTTP client's token in step with the stored one. The client's bearer plugin reads the
 * signed-in user's token once and keeps it until a 401, so without this a sign-out followed by
 * another account's sign-in went on sending the first account's token: the second account was
 * shown the first one's workspaces and documents, and its edits were saved there.
 *
 * Every change of the stored tokens or of the signed-in user empties the client's copy, whatever
 * screen made it (the sign-outs of the desktop, of the mobile settings and of the paywall, every
 * sign-in), so the next request reads the tokens of the user signed in now.
 */
class TokenCacheClearingAuthRepository(
    private val delegate: AuthRepository,
    private val clearCachedTokens: () -> Unit = WriteopiaConnectionInjector::clearCachedTokens,
) : AuthRepository by delegate {

    override suspend fun logout(): ResultData<Boolean> = delegate.logout().also { clearCachedTokens() }

    override suspend fun saveUser(user: WriteopiaUser, selected: Boolean) {
        delegate.saveUser(user, selected)
        if (selected) clearCachedTokens()
    }

    override suspend fun saveTokens(
        userId: String,
        accessToken: String,
        refreshToken: String?,
        expiresAt: Long?
    ) {
        delegate.saveTokens(userId, accessToken, refreshToken, expiresAt)
        clearCachedTokens()
    }

    override suspend fun clearTokens() {
        delegate.clearTokens()
        clearCachedTokens()
    }

    override suspend fun useOffline() {
        delegate.useOffline()
        clearCachedTokens()
    }

    override suspend fun unselectAllUsers() {
        delegate.unselectAllUsers()
        clearCachedTokens()
    }
}
