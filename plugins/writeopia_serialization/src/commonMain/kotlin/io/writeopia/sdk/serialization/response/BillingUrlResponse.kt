package io.writeopia.sdk.serialization.response

import kotlinx.serialization.Serializable

/**
 * A Stripe page to send the user to: the Checkout page to subscribe, or the Customer Portal to
 * manage the subscription. Valid for a short time: ask for a new one each time.
 */
@Serializable
data class BillingUrlResponse(val url: String)
