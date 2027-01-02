package io.writeopia.api.core.auth.models

import io.writeopia.api.core.auth.service.TokenPair

/**
 * Result of validating login credentials, shared between the token-based and
 * cookie-based login routes. Callers decide how to turn [Success] into a response
 * (tokens in the body vs. HttpOnly cookies).
 */
sealed class LoginResult {
    data class Success(val user: WriteopiaBeUser, val tokenPair: TokenPair) : LoginResult()
    data class NotConfirmed(val user: WriteopiaBeUser) : LoginResult()
    object DeletionPending : LoginResult()
    object InvalidCredentials : LoginResult()

    /**
     * Right password, but the account is not on this environment's allowlist (AccountAllowlist).
     * Answered 401 like [InvalidCredentials]: the apps read a 403 on login as account deletion.
     */
    object NotAllowed : LoginResult()

    /** Right password, but a system admin suspended the account. Answered 401, like [NotAllowed]. */
    object Suspended : LoginResult()
}
