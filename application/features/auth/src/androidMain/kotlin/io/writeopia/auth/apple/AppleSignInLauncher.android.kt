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
 * The attempt waiting for Apple's answer, kept for the whole process rather than by the screen
 * that started it: Android may recreate the activity while the browser is open, and the new
 * screen then [AndroidAppleSignInLauncher.resume]s it (its state and nonce are only here).
 * Lost with the process, like any sign-in in progress.
 */
internal class PendingAppleSignIn {
    @Volatile
    var authorization: AppleAuthorization? = null

    /** Ends [attempt], unless a newer one replaced it. */
    fun finish(attempt: AppleAuthorization) {
        synchronized(this) { if (authorization === attempt) authorization = null }
    }

    companion object {
        val shared = PendingAppleSignIn()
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
class AndroidAppleSignInLauncher internal constructor(
    private val openUrl: (String) -> Unit,
    private val redirects: Flow<String>,
    private val lifecycleState: StateFlow<Lifecycle.State>,
    private val timeout: Duration,
    private val returnGrace: Duration,
    private val authorizationFor: (target: String) -> AppleAuthorization,
    private val pending: PendingAppleSignIn,
) : AppleSignInLauncher {

    constructor(
        openUrl: (String) -> Unit,
        redirects: Flow<String>,
        lifecycleState: StateFlow<Lifecycle.State>,
        timeout: Duration = 10.minutes,
        returnGrace: Duration = 1.5.seconds,
        authorizationFor: (target: String) -> AppleAuthorization = AppleNonces::authorization,
    ) : this(openUrl, redirects, lifecycleState, timeout, returnGrace, authorizationFor, PendingAppleSignIn.shared)

    override val hasPendingSignIn: Boolean get() = pending.authorization != null

    override suspend fun signIn(): AppleSignInResult {
        val authorization = authorizationFor(AppleAuthorization.ANDROID_TARGET)
        pending.authorization = authorization

        val result = coroutineScope {
            // Listening before the browser opens, so no answer can come in unheard.
            val answer = async(start = CoroutineStart.UNDISPATCHED) { answerTo(authorization) }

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

            redirect?.let { authorization.result(it.query()) } ?: AppleSignInResult.Cancelled
        }
        // Only once there is an outcome: a call cancelled because its screen went away (the
        // activity recreated) leaves the attempt for the next screen to resume.
        pending.finish(authorization)
        return result
    }

    override suspend fun resume(): AppleSignInResult? {
        val authorization = pending.authorization ?: return null
        // The activity is recreated as the app comes back with the answer, which is delivered
        // first (and replayed): no answer shortly means the user came back without one.
        val redirect = withTimeoutOrNull(returnGrace) { answerTo(authorization) }
        pending.finish(authorization)
        return redirect?.let { authorization.result(it.query()) } ?: AppleSignInResult.Cancelled
    }

    private suspend fun answerTo(authorization: AppleAuthorization): String =
        redirects.first { authorization.isAnswer(it.query()) }

    private fun String.query(): String = substringAfter('?', "")
}

private fun Activity.openInBrowser(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: ActivityNotFoundException) {
        throw IllegalStateException("No browser to open Apple's page", e)
    }
}
