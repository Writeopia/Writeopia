package io.writeopia.auth.apple

import androidx.compose.runtime.Composable
import io.writeopia.sdk.serialization.data.auth.AppleLoginRequest

/** What Apple's web flow hands back through the relay, ready for `/api/auth/login/apple`. */
data class AppleCredential(
    val identityToken: String,
    val authorizationCode: String,
    /** The raw nonce: Apple got its SHA-256, the backend checks the token carries it. */
    val nonce: String,
    /** Apple sends the name on the first authorization only. */
    val name: String?,
)

fun AppleCredential.toRequest(): AppleLoginRequest = AppleLoginRequest(
    identityToken = identityToken,
    authorizationCode = authorizationCode,
    nonce = nonce,
    name = name,
)

sealed interface AppleSignInResult {
    data class Success(val credential: AppleCredential) : AppleSignInResult

    /** The user closed Apple's page or came back without finishing; nothing to report. */
    data object Cancelled : AppleSignInResult

    data class Failure(val error: Throwable) : AppleSignInResult
}

/** Runs Apple's page for the current platform and returns a credential for the backend. */
interface AppleSignInLauncher {
    suspend fun signIn(): AppleSignInResult

    /**
     * True when a sign-in started by an earlier screen is still waiting for Apple's answer: on
     * Android, the activity may be recreated while the browser is open, which ends that screen's
     * [signIn] call but not the attempt.
     */
    val hasPendingSignIn: Boolean get() = false

    /** Finishes that earlier attempt with the answer that came in (or comes in shortly). */
    suspend fun resume(): AppleSignInResult? = null
}

/**
 * The launcher for the current platform, or null where the Compose app doesn't offer Sign in with
 * Apple: iOS (the native app owns it) and the web targets (`WriteopiaWebapp2` is the web client).
 * Callers hide the button when this returns null.
 */
@Composable
expect fun rememberAppleSignInLauncher(): AppleSignInLauncher?
