package io.writeopia.auth.apple

import io.ktor.http.Parameters
import io.ktor.http.encodeURLParameter
import io.ktor.http.parseQueryString

/**
 * One attempt of Apple's web flow: the authorization URL to open, and the reading of the relay's
 * answer. The state is `<target>.<random>`, where the target tells the relay where to send the
 * answer (`d<port>` for the desktop loopback server, `a` for the Android deep link); the nonce
 * stays here and only its SHA-256 goes to Apple.
 */
class AppleAuthorization(
    target: String,
    random: String,
    val nonce: String,
    private val hashedNonce: String,
    private val servicesId: String = AppleOAuthConfig.SERVICES_ID,
    private val redirectUri: String = AppleOAuthConfig.REDIRECT_URI,
    private val authorizeUrl: String = AppleOAuthConfig.AUTHORIZE_URL,
) {
    val state: String = "$target.$random"

    fun url(): String {
        val params = listOf(
            "client_id" to servicesId,
            "redirect_uri" to redirectUri,
            "response_type" to "code id_token",
            "response_mode" to "form_post",
            "scope" to "name email",
            "state" to state,
            "nonce" to hashedNonce,
        )
        return authorizeUrl + "?" + params.joinToString("&") { (key, value) -> "$key=${value.encodeURLParameter()}" }
    }

    /**
     * True when [query] (the relay's redirect query) is the answer to this attempt. A query that
     * can't be decoded (a link anyone can send to the app, like `state=%GG`) is no answer: it is
     * ignored and the sign-in goes on waiting.
     */
    fun isAnswer(query: String?): Boolean = parse(query)?.get("state") == state

    /** The outcome of the relay's redirect query, which must be [isAnswer]. */
    fun result(query: String?): AppleSignInResult {
        val params = parse(query)
            ?: return AppleSignInResult.Failure(IllegalStateException("Apple's answer can't be read"))
        val error = params["error"]
        val code = params["code"]
        val idToken = params["id_token"]

        return when {
            params["state"] != state ->
                AppleSignInResult.Failure(IllegalStateException("Apple's answer is for another sign-in"))

            error != null ->
                if (error == USER_CANCELLED) {
                    AppleSignInResult.Cancelled
                } else {
                    AppleSignInResult.Failure(IllegalStateException("Apple returned: $error"))
                }

            code.isNullOrBlank() || idToken.isNullOrBlank() ->
                AppleSignInResult.Failure(IllegalStateException("Apple's answer has no code or identity token"))

            else -> AppleSignInResult.Success(
                AppleCredential(
                    identityToken = idToken,
                    authorizationCode = code,
                    nonce = nonce,
                    name = params["name"]?.takeIf { it.isNotBlank() },
                )
            )
        }
    }

    private fun parse(query: String?): Parameters? =
        try {
            parseQueryString(query.orEmpty())
        } catch (e: Exception) {
            null
        }

    companion object {
        /** What Apple sends when the user closes its page. */
        const val USER_CANCELLED = "user_cancelled_authorize"
        const val ANDROID_TARGET = "a"

        fun desktopTarget(port: Int): String = "d$port"
    }
}
