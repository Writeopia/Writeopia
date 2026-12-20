package io.writeopia.auth.apple

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import io.writeopia.auth.core.apple.AppleSignInRedirects
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@Composable
actual fun rememberAppleSignInLauncher(): AppleSignInLauncher? {
    val activity = LocalActivity.current ?: return null
    val lifecycle = (activity as? LifecycleOwner)?.lifecycle ?: return null
    return remember(activity) {
        AndroidAppleSignInLauncher(
            openUrl = { url -> activity.openInBrowser(url) },
            redirects = AppleSignInRedirects.redirects,
            lifecycleState = lifecycle.currentStateFlow,
        )
    }
}

/**
 * Android Sign in with Apple: opens Apple's page in the browser; the backend's relay redirects it
 * to `io.writeopia.auth:/apple?…`, which the app's `AppleSignInRedirectActivity` hands over
 * through [AppleSignInRedirects].
 *
 * The browser gives no word when the user leaves it without finishing, so coming back to the app
 * with no answer within [returnGrace] counts as a cancellation (the redirect is delivered before
 * the app is back on screen).
 */
class AndroidAppleSignInLauncher(
    private val openUrl: (String) -> Unit,
    private val redirects: Flow<String>,
    private val lifecycleState: StateFlow<Lifecycle.State>,
    private val timeout: Duration = 10.minutes,
    private val returnGrace: Duration = 1.5.seconds,
    private val authorizationFor: (target: String) -> AppleAuthorization = AppleNonces::authorization,
) : AppleSignInLauncher {

    override suspend fun signIn(): AppleSignInResult {
        val authorization = authorizationFor(AppleAuthorization.ANDROID_TARGET)

        return coroutineScope {
            // Listening before the browser opens, so no answer can come in unheard.
            val answer = async(start = CoroutineStart.UNDISPATCHED) {
                redirects.first { authorization.isAnswer(it.substringAfter('?', "")) }
            }

            try {
                openUrl(authorization.url())
            } catch (e: Exception) {
                coroutineContext.cancelChildren()
                return@coroutineScope AppleSignInResult.Failure(e)
            }

            val cameBack = async {
                lifecycleState.first { !it.isAtLeast(Lifecycle.State.RESUMED) }
                lifecycleState.first { it.isAtLeast(Lifecycle.State.RESUMED) }
                delay(returnGrace)
            }

            val redirect = withTimeoutOrNull(timeout) {
                select {
                    answer.onAwait { it }
                    cameBack.onAwait { null }
                }
            }
            coroutineContext.cancelChildren()

            redirect?.let { authorization.result(it.substringAfter('?', "")) } ?: AppleSignInResult.Cancelled
        }
    }
}

private fun Activity.openInBrowser(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: ActivityNotFoundException) {
        throw IllegalStateException("No browser to open Apple's page", e)
    }
}
