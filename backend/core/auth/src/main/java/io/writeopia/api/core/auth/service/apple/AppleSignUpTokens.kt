package io.writeopia.api.core.auth.service.apple

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.writeopia.api.core.auth.models.AppleTokenException
import io.writeopia.api.core.auth.utils.JwtConfig
import java.time.Duration
import java.time.Instant

/**
 * A verified Apple ID with no Writeopia account yet, carried by the sign-up token between the
 * first request and the one with the username: Apple's identity token expires after ten minutes
 * and its code can be used once, so the backend vouches for what it verified instead.
 *
 * [refreshToken] is Apple's, from the code exchange; it goes to the app inside the token, which is
 * harmless: using it needs the client secret only the backend can sign.
 */
data class AppleSignUp(
    val subject: String,
    val email: String,
    val name: String,
    val isPrivateEmail: Boolean,
    val refreshToken: String?,
    val clientId: String,
)

/** Signs and reads sign-up tokens. They are JWTs signed with the session keys, valid 30 minutes. */
class AppleSignUpTokens(
    private val algorithm: () -> Algorithm = JwtConfig::signingAlgorithm,
    private val validity: Duration = Duration.ofMinutes(30),
    private val now: () -> Instant = Instant::now,
) {
    fun issue(signUp: AppleSignUp): String =
        JWT.create()
            .withIssuer(ISSUER)
            .withAudience(AUDIENCE)
            .withClaim(TYPE_CLAIM, TYPE)
            .withSubject(signUp.subject)
            .withClaim("email", signUp.email)
            .withClaim("name", signUp.name)
            .withClaim("private_email", signUp.isPrivateEmail)
            .withClaim("refresh_token", signUp.refreshToken)
            .withClaim("client_id", signUp.clientId)
            .withIssuedAt(now())
            .withExpiresAt(now().plus(validity))
            .sign(algorithm())

    /** @throws AppleTokenException when the token is not one of ours, or has expired. */
    fun read(token: String): AppleSignUp {
        val jwt = try {
            JWT.require(algorithm())
                .withIssuer(ISSUER)
                .withAudience(AUDIENCE)
                .withClaim(TYPE_CLAIM, TYPE)
                .build()
                .verify(token)
        } catch (e: Exception) {
            throw AppleTokenException("Invalid sign-up token: ${e.message}", e)
        }
        if (jwt.expiresAtAsInstant?.isBefore(now()) != false) throw AppleTokenException("Sign-up token has expired")

        fun claim(name: String) = jwt.getClaim(name).asString()?.takeIf { it.isNotBlank() }

        return AppleSignUp(
            subject = jwt.subject?.takeIf { it.isNotBlank() } ?: throw AppleTokenException("Sign-up token has no subject"),
            email = claim("email") ?: throw AppleTokenException("Sign-up token has no email"),
            name = jwt.getClaim("name").asString().orEmpty(),
            isPrivateEmail = jwt.getClaim("private_email").asBoolean() ?: false,
            refreshToken = claim("refresh_token"),
            clientId = claim("client_id") ?: throw AppleTokenException("Sign-up token has no client"),
        )
    }

    private companion object {
        const val ISSUER = "writeopia"
        const val AUDIENCE = "writeopia-apple-sign-up"
        const val TYPE_CLAIM = "type"
        const val TYPE = "apple_sign_up"
    }
}
