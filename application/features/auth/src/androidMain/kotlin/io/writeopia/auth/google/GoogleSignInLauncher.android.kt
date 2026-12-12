package io.writeopia.auth.google

import android.app.Activity
import android.util.Log
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException

@Composable
actual fun rememberGoogleSignInLauncher(): GoogleSignInLauncher? {
    if (!GoogleOAuthConfig.isConfigured) return null
    val activity = LocalActivity.current ?: return null
    return remember(activity) { AndroidGoogleSignInLauncher(activity) }
}

/**
 * Credential Manager based sign-in. The "Sign in with Google" option shows the full account
 * picker on a button tap. The web client ID is used as the server client ID so the returned
 * ID token has the web client as audience, which is what the backend verifies.
 */
class AndroidGoogleSignInLauncher(
    private val activity: Activity,
    private val serverClientId: String = GoogleOAuthConfig.WEB_CLIENT_ID,
) : GoogleSignInLauncher {

    override suspend fun signIn(): GoogleSignInResult {
        val option = GetSignInWithGoogleOption.Builder(serverClientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(option)
            .build()

        return try {
            val credential = CredentialManager.create(activity)
                .getCredential(activity, request)
                .credential

            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val idToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
                GoogleSignInResult.Success(GoogleCredential.IdToken(idToken))
            } else {
                GoogleSignInResult.Failure(
                    IllegalStateException("Unexpected credential type: ${credential.type}")
                )
            }
        } catch (e: GetCredentialCancellationException) {
            val message = e.errorMessage?.toString()
            if (isUserCancellation(message)) {
                GoogleSignInResult.Cancelled
            } else {
                // e.g. "[16] Account reauth failed." when no Android OAuth client matches this
                // package + signing SHA-1; Play services logs UNREGISTERED_ON_API_CONSOLE.
                Log.w(TAG, "Google refused the sign-in: $message", e)
                GoogleSignInResult.Failure(GoogleSignInUnavailableException(message))
            }
        } catch (e: GetCredentialException) {
            // Play services logs nothing useful: "[28444] Developer console is not set up
            // correctly" means no Android OAuth client matches this package name + signing SHA-1.
            Log.w(TAG, "Google sign-in failed: ${e.type}: ${e.errorMessage}", e)
            GoogleSignInResult.Failure(e)
        } catch (e: GoogleIdTokenParsingException) {
            Log.w(TAG, "Google ID token could not be parsed", e)
            GoogleSignInResult.Failure(e)
        }
    }
}

private const val TAG = "GoogleSignIn"
