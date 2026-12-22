package io.writeopia.auth.paywall

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import io.writeopia.billing.store.PlayStoreBilling
import io.writeopia.billing.store.StoreBilling

@Composable
actual fun rememberStoreBilling(): StoreBilling? {
    val activity = LocalActivity.current ?: return null
    return remember(activity) { PlayStoreBilling(activity) }
}
