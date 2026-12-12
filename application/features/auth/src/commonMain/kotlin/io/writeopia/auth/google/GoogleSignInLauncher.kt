package io.writeopia.auth.google

import androidx.compose.runtime.Composable

sealed interface GoogleSignInResult {
    data class Success(val credential: GoogleCredential) : GoogleSignInResult

    /** The user dismissed the Google UI; nothing to report. */
    data object Cancelled : GoogleSignInResult

    data class Failure(val error: Throwable) : GoogleSignInResult
}

/**
 * Google refused the sign-in before the user could finish it, most often because the app's
 * package and signing certificate aren't registered as an Android OAuth client
 * (`UNREGISTERED_ON_API_CONSOLE`). The login screen shows its own message for it.
 */
class GoogleSignInUnavailableException(message: String?) : Exception(message)

/**
 * Credential Manager reports both the user closing the Google sheet and Google refusing the
 * sign-in as a cancellation, told apart only by the message: "[16] Cancelled by user." for the
 * first, "[16] Account reauth failed." for an unregistered app. Anything that doesn't speak of
 * a cancellation is a failure, so a setup problem never looks like a button doing nothing.
 */
fun isUserCancellation(message: String?): Boolean =
    message.isNullOrBlank() || message.contains("cancel", ignoreCase = true)

/** Runs the platform specific Google UI and returns a credential for the backend. */
interface GoogleSignInLauncher {
    suspend fun signIn(): GoogleSignInResult
}

/**
 * Provides the launcher for the current platform, or null when Google sign-in is not available
 * here (platform without an implementation, or client IDs not configured). Callers hide the
 * button when this returns null.
 */
@Composable
expect fun rememberGoogleSignInLauncher(): GoogleSignInLauncher?
