package io.writeopia.api.core.auth.models

import io.writeopia.api.core.auth.service.TokenPair

/** Claims of a verified Sign in with Apple identity token. */
data class AppleIdentity(
    /** Apple's stable user id for our team (`sub` claim): the only thing safe to key an identity on. */
    val subject: String,
    /** The Apple ID's email, or the private relay address the user chose; Apple verified either. */
    val email: String?,
    /** The `email_verified` claim: Apple vouches for [email]. Apple sets it on every token with an email. */
    val emailVerified: Boolean,
    /** True for an `@privaterelay.appleid.com` address that forwards to the real one. */
    val isPrivateEmail: Boolean,
    /** The `aud` claim: the client (bundle id) the token was minted for. */
    val audience: String,
    /** The `nonce` claim: the SHA-256, in hex, of the nonce the app generated. */
    val nonce: String?,
)

/** Thrown when an identity token, an authorization code or a sign-up token can't be used. */
class AppleTokenException(message: String, cause: Throwable? = null) : Exception(message, cause)

sealed class AppleLoginResult {
    data class Success(
        val user: WriteopiaBeUser,
        val tokenPair: TokenPair,
        /** True when this login created the account. */
        val created: Boolean,
    ) : AppleLoginResult()

    data object DeletionPending : AppleLoginResult()

    /** No account yet: the user must pick a username and agree to the Terms first. */
    data class SignUpRequired(
        val signUpToken: String,
        val email: String,
        val name: String,
        val suggestedUsername: String,
    ) : AppleLoginResult()

    data object UsernameTaken : AppleLoginResult()

    data class InvalidToken(val reason: String) : AppleLoginResult()

    data class BadRequest(val reason: String) : AppleLoginResult()

    /** The email is not on this environment's allowlist: no account, no token. */
    data object NotAllowed : AppleLoginResult()

    /** A system admin suspended the account. */
    data object Suspended : AppleLoginResult()
}
