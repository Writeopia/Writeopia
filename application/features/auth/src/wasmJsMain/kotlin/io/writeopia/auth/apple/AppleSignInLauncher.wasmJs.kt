package io.writeopia.auth.apple

import androidx.compose.runtime.Composable

/** WriteopiaWebapp2 is the web client and has its own Sign in with Apple; the Compose web targets hide the button. */
@Composable
actual fun rememberAppleSignInLauncher(): AppleSignInLauncher? = null
