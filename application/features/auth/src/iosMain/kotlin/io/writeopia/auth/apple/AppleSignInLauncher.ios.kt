package io.writeopia.auth.apple

import androidx.compose.runtime.Composable

/** The native Swift app (iosAppNat) owns Sign in with Apple on iOS; the Compose iOS target hides the button. */
@Composable
actual fun rememberAppleSignInLauncher(): AppleSignInLauncher? = null
