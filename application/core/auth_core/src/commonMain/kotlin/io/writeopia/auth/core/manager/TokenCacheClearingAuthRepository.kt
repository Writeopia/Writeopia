package io.writeopia.auth.core.manager

import io.writeopia.sdk.models.user.WriteopiaUser
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.network.injector.WriteopiaConnectionInjector
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Keeps the HTTP client's token in step with the stored one. The client reads the signed-in
 * user's token once and keeps it, so without this a sign-out followed by another account's
 * sign-in went on sending the first account's token: the second account was shown the first
 * one's workspaces and documents, and its edits were saved there.
 *
 * Every change of the stored tokens or of the signed-in user empties the client's copy, whatever
 * screen made it (the sign-outs of the desktop, of the mobile settings and of the paywall, every
 * sign-in), so the next request reads the tokens of the user signed in now. The copy is emptied
 * even when the change fails or is cancelled halfway: part of it may already be stored.
 */
class TokenCacheClearingAuthRepository(
    private val delegate: AuthRepository,
    private val clearCachedTokens: suspend () -> Unit = WriteopiaConnectionInjector::clearCachedTokens,
) : AuthRepository by delegate {

    override suspend fun logout(): ResultData<Boolean> = clearingAfter { delegate.logout() }

    override suspend fun saveUser(user: WriteopiaUser, selected: Boolean) {
        if (selected) {
            clearingAfter { delegate.saveUser(user, selected) }
        } else {
            delegate.saveUser(user, selected)
        }
    }

    override suspend fun saveTokens(
        userId: String,
        accessToken: String,
        refreshToken: String?,
        expiresAt: Long?
    ) {
        clearingAfter { delegate.saveTokens(userId, accessToken, refreshToken, expiresAt) }
    }

    override suspend fun clearTokens() {
        clearingAfter { delegate.clearTokens() }
    }

    override suspend fun useOffline() {
        clearingAfter { delegate.useOffline() }
    }

    override suspend fun unselectAllUsers() {
        clearingAfter { delegate.unselectAllUsers() }
    }

    private suspend fun <T> clearingAfter(change: suspend () -> T): T =
        try {
            change()
        } finally {
            withContext(NonCancellable) { clearCachedTokens() }
        }
}
