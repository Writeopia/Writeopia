package io.writeopia.sdk.serialization.request

import kotlinx.serialization.Serializable

/**
 * The body of `POST /api/billing/checkout`.
 *
 * @property currency ISO 4217 code of the price to pay, one of the currencies of
 * `GET /api/billing/prices`. Null: the default currency of the price.
 * @property returnTo Where Stripe sends the browser after the page: [RETURN_TO_APP] for an app
 * that opened Checkout in the browser (a page that needs no session and sends the person back to
 * the app); null or anything else: the paywall of the web app. The backend holds the addresses:
 * the client only picks one.
 */
@Serializable
data class BillingCheckoutRequest(
    val currency: String? = null,
    val returnTo: String? = null,
) {
    companion object {
        const val RETURN_TO_APP = "app"
    }
}
