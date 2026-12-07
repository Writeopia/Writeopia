package io.writeopia.sdk.serialization.response

import kotlinx.serialization.Serializable

/**
 * The subscription of the signed-in user, asked by the apps right after signing in or signing up:
 * a user who is not [premium] sees the paywall. The price is in [BillingPricesResponse].
 *
 * @property premium Whether the user can use the cloud account.
 * @property tier "FREE" or "PREMIUM".
 */
@Serializable
data class SubscriptionResponse(
    val premium: Boolean,
    val tier: String,
)
