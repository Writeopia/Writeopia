package io.writeopia.auth.apple

/**
 * Sign in with Apple in the Compose apps (Android, desktop). They have no Apple SDK, so they use
 * Apple's web flow with a Services ID of their own, [SERVICES_ID], whose only Return URL is the
 * auth service's relay, [REDIRECT_URI]: Apple posts its answer there and the relay sends it on to
 * the app. Both are public, and the backend accepts the Services ID as `APPLE_APP_SERVICES_ID`.
 *
 * The relay is the production one for every environment: it keeps nothing, and the backend that
 * signs the user in (production, staging or local) exchanges the code with this same URI.
 */
object AppleOAuthConfig {
    const val SERVICES_ID = "io.writeopia.apps"
    const val REDIRECT_URI = "https://writeopia.io/api/auth/login/apple/callback"
    const val AUTHORIZE_URL = "https://appleid.apple.com/auth/authorize"
}
