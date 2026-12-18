package io.writeopia.auth.core.token

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * Says when the backend ended the session: it refused the refresh token (revoked, expired or
 * already used), so no request can be authenticated until the person signs in again.
 * [TokenManager] has already signed out locally when this arrives; the app only has to leave
 * the screens of the account (back to the start, where the login state is read again).
 *
 * Kept until someone collects it, so an expiry noticed while no screen listens (the app
 * starting, a sync in the background) still takes the person to the start.
 */
object SessionEvents {
    private val expiredChannel = Channel<Unit>(Channel.CONFLATED)

    val expired: Flow<Unit> = expiredChannel.receiveAsFlow()

    internal fun sessionExpired() {
        expiredChannel.trySend(Unit)
    }
}
