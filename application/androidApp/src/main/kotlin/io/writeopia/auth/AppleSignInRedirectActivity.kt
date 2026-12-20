package io.writeopia.auth

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import io.writeopia.auth.core.apple.AppleSignInRedirects
import io.writeopia.navigation.NavigationActivity

/**
 * Receives `io.writeopia.auth:/apple?…`, the redirect of the backend's Sign in with Apple relay,
 * hands it to the sign-in waiting in the app ([AppleSignInRedirects]) and brings the app back.
 * It draws nothing and finishes at once.
 */
class AppleSignInRedirectActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        intent?.dataString?.let(AppleSignInRedirects::deliver)
        // Back to the running app (its task, its state), not a new copy of it.
        startActivity(
            Intent(this, NavigationActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
        finish()
    }
}
