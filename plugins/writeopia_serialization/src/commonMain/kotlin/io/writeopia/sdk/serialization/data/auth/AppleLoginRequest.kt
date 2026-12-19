package io.writeopia.sdk.serialization.data.auth

import kotlinx.serialization.Serializable

/**
 * Request body for `POST /api/auth/login/apple`, the native "Sign in with Apple" of the iOS and
 * macOS app.
 *
 * The first request carries what `ASAuthorizationAppleIDCredential` gives: the [identityToken],
 * the one-time [authorizationCode] (valid five minutes, exchanged by the backend for the refresh
 * token it revokes when the account is deleted), the raw [nonce] whose SHA-256 the app put in the
 * request, and the [name], which Apple hands the app only on the very first authorization.
 *
 * An Apple ID with no Writeopia account answers 422 with an [AppleSignUpRequiredResponse]; the app
 * asks for a username and the agreement to the Terms and Privacy Policy, then sends
 * [signUpToken], [username] and [acceptedLegalVersion], and nothing else.
 */
@Serializable
data class AppleLoginRequest(
    val identityToken: String? = null,
    val authorizationCode: String? = null,
    val nonce: String? = null,
    val name: String? = null,
    val signUpToken: String? = null,
    val username: String? = null,
    val acceptedLegalVersion: String? = null,
)

/**
 * Body of the 422 answer to a Sign in with Apple with no Writeopia account yet. [signUpToken] is
 * signed by the backend and stands for the verified Apple ID for 30 minutes: Apple's identity
 * token expires after ten and its code can be used once, so the app sends this back instead.
 * [email] may be a private relay address (`@privaterelay.appleid.com`).
 */
@Serializable
data class AppleSignUpRequiredResponse(
    val signUpToken: String,
    val email: String,
    val name: String,
    val suggestedUsername: String,
)
