package io.writeopia.api.core.billing

import io.writeopia.sdk.serialization.request.BillingCheckoutRequest

/** Where Stripe sends the browser after a Checkout page (`BillingCheckoutRequest.returnTo`). */
enum class CheckoutReturn(val metadata: String) {
    /** The paywall of the web app, signed in there. */
    WEB("web"),

    /**
     * An app that opened Checkout in the browser (the desktop app): the browser has no session,
     * so a page that needs none and sends the person back to the app, which sees the payment
     * itself.
     */
    APP("app");

    companion object {
        /** From the request; anything unknown is the web, as before the field existed. */
        fun fromRequest(value: String?): CheckoutReturn =
            if (value?.trim()?.lowercase() == BillingCheckoutRequest.RETURN_TO_APP) APP else WEB

        /** From the metadata of a page; pages made before it was recorded went to the web. */
        fun fromMetadata(value: String?): CheckoutReturn = entries.find { it.metadata == value } ?: WEB
    }
}
