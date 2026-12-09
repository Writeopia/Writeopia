package io.writeopia.auth.paywall

import androidx.compose.runtime.Composable
import io.writeopia.billing.store.StoreBilling

/**
 * The store's billing where the app must sell the subscription through it (Google Play on
 * Android), or null where the subscription is paid with Stripe on the web.
 */
@Composable
expect fun rememberStoreBilling(): StoreBilling?
