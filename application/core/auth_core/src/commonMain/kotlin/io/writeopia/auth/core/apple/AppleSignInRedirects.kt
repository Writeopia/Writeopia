package io.writeopia.auth.core.apple

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Hands the Android deep link of Sign in with Apple (`io.writeopia.auth:/apple?…`, sent by the
 * backend's relay) from the activity that receives it to the sign-in waiting for it. The sign-in
 * checks the `state` itself, so a stray link is simply ignored.
 */
object AppleSignInRedirects {
    private val _redirects = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** Every deep link received while the app runs. Only collectors present at the time get it. */
    val redirects: SharedFlow<String> = _redirects.asSharedFlow()

    fun deliver(uri: String) {
        _redirects.tryEmit(uri)
    }
}
